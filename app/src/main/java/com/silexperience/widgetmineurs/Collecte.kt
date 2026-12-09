package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * Collecte des chiffres, sans serveur : soit via l'agrégateur s'il est configuré et joignable,
 * soit en interrogeant directement les mineurs découverts sur le LAN.
 *
 * Le résultat a EXACTEMENT la forme du JSON de l'agrégateur, pour que le widget n'ait qu'un seul
 * format à connaître. Les trois unités de débit sont converties ici :
 *   Braiins  « MHS 5s » (MH/s) → ÷ 10^6   ·  Vnish « GHS 5s » (GH/s) → ÷ 10^3
 *   AxeOS    « hashRate » (GH/s) → ÷ 10^3
 */
object Collecte {

    private const val PREFS = "widget_mineurs"
    private const val CLE_ETAT = "etat_direct"
    private const val CLE_HIST = "hist_direct"
    private const val TAILLE_HIST = 90

    fun obtenir(ctx: Context, forcerBalayage: Boolean = false, permettreBalayage: Boolean = true): JSONObject? {
        // 1) agrégateur déclaré et joignable → il fait foi (il garde l'historique long)
        MinersApi.fetch(ctx, 3500)?.let { return it }

        // 2) sinon, on travaille en direct sur le parc local
        var parc = Decouverte.charger(ctx)
        if (permettreBalayage && (parc.isEmpty() || forcerBalayage)) {
            val trouve = Decouverte.scanner()
            if (trouve.isNotEmpty()) {
                parc = trouve
                Decouverte.enregistrer(ctx, parc)
            }
        }
        if (parc.isEmpty()) return null
        return interroger(ctx, parc)
    }

    // ── interrogation directe ───────────────────────────────────────────
    private fun interroger(ctx: Context, parc: List<Decouverte.Mineur>): JSONObject {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val etatPrecedent = try { JSONObject(prefs.getString(CLE_ETAT, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val hist = try { JSONObject(prefs.getString(CLE_HIST, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

        val mineurs = JSONArray()
        val nouvelEtat = JSONObject()
        var total = 0.0
        var watts = 0.0
        var enLigne = 0
        val maintenant = System.currentTimeMillis() / 1000L

        for (m in parc) {
            val mesure = when (m.type) {
                "cgminer" -> cgminer(m)?.also { mes ->
                    // Braiins OS + identifiants enregistrés : température, puissance, ventilateurs (REST)
                    if (mes.optString("firmware") == "Braiins OS") Coffre.lire(ctx, m.ip)?.let { id ->
                        val rest = Braiins.mesures(m.ip, id)
                        val cles = rest.keys()
                        while (cles.hasNext()) { val k = cles.next(); mes.put(k, rest.get(k)) }
                    }
                }
                else -> axeos(m)
            }
            val entree = JSONObject().apply {
                put("id", m.id); put("nom", m.nom); put("ip", m.ip); put("type", m.type)
            }
            if (mesure != null) {
                entree.put("online", true)
                val cles = mesure.keys()
                while (cles.hasNext()) { val k = cles.next(); entree.put(k, mesure.get(k)) }
                entree.put("vu_s", 0)
                total += mesure.optDouble("ths", 0.0)
                watts += mesure.optDouble("watts", 0.0)
                enLigne++
                // historique local pour la courbe
                val serie = hist.optJSONArray(m.id) ?: JSONArray()
                serie.put(mesure.optDouble("ths", 0.0))
                val debut = maxOf(0, serie.length() - TAILLE_HIST)
                val reduite = JSONArray()
                for (i in debut until serie.length()) reduite.put(serie.optDouble(i))
                hist.put(m.id, reduite)
            } else {
                // muette : on reprend les dernières valeurs connues et on date le silence
                val old = etatPrecedent.optJSONObject(m.id)
                entree.put("online", false)
                if (old != null) {
                    for (k in listOf("ths", "temp_c", "watts", "acc", "rej", "best_session", "best_all")) {
                        if (old.has(k)) entree.put(k, old.get(k))
                    }
                    entree.put("vu_s", (maintenant - old.optLong("vu_a", maintenant)).toInt())
                } else {
                    entree.put("vu_s", 0)
                }
            }
            val memorise = JSONObject(entree.toString())
            memorise.put("vu_a", maintenant)
            nouvelEtat.put(m.id, memorise)
            mineurs.put(entree)
        }

        prefs.edit()
            .putString(CLE_ETAT, nouvelEtat.toString())
            .putString(CLE_HIST, hist.toString())
            .apply()

        return JSONObject().apply {
            put("genere", maintenant)
            put("source", "direct")
            put("total_ths", Math.round(total * 100.0) / 100.0)
            put("total_watts", if (watts > 0) Math.round(watts) else JSONObject.NULL)
            put("en_ligne", enLigne)
            put("parc", parc.size)
            put("mineurs", mineurs)
            put("historique", hist)
        }
    }

    // ── cgminer (port 4028) ─────────────────────────────────────────────
    private fun cgminer(m: Decouverte.Mineur): JSONObject? {
        fun requete(commande: String, fusion: Boolean): JSONObject? {
            var s: Socket? = null
            return try {
                s = Socket()
                s.connect(InetSocketAddress(m.ip, m.port), 900)
                s.soTimeout = 1200
                s.getOutputStream().write("{\"command\":\"$commande\"}".toByteArray())
                val texte = s.getInputStream().bufferedReader().readText()
                val fin = texte.lastIndexOf('}')
                if (fin < 0) return null
                val d = JSONObject(texte.substring(0, fin + 1))
                val cle = listOf("SUMMARY", "STATS", "POOLS").firstOrNull { d.has(it) } ?: return null
                val entrees = d.optJSONArray(cle) ?: return null
                if (fusion) {
                    val out = JSONObject()
                    for (i in 0 until entrees.length()) {
                        val o = entrees.optJSONObject(i) ?: continue
                        o.keys().forEach { k -> out.put(k, o.get(k)) }
                    }
                    out
                } else {
                    entrees.optJSONObject(0)
                }
            } catch (e: Exception) {
                null
            } finally {
                try { s?.close() } catch (e: Exception) {}
            }
        }

        val summ = requete("summary", false) ?: return null
        val mhs = if (summ.has("MHS 5s")) summ.optDouble("MHS 5s") else null
        val ghs = if (summ.has("GHS 5s")) summ.optDouble("GHS 5s") else null
        val ths = when {
            mhs != null -> mhs / 1e6     // MH/s → TH/s  (Braiins)
            ghs != null -> ghs / 1e3     // GH/s → TH/s  (Vnish / stock)
            else -> 0.0
        }
        val out = JSONObject().apply {
            put("ths", Math.round(ths * 100.0) / 100.0)
            put("acc", summ.optInt("Accepted"))
            put("rej", summ.optInt("Rejected"))
            put("hw", summ.optInt("Hardware Errors"))
            put("best_session", summ.optDouble("Best Share", 0.0))
            put("uptime_s", summ.optLong("Elapsed"))
            put("firmware", if (mhs != null) "Braiins OS" else "Vnish")
        }
        // Vnish expose températures et ventilateurs dans « stats » (entrées fusionnées)
        val st = requete("stats", true)
        if (st != null) {
            val chips = st.optString("temp_chip1", "")
            if (chips.isNotBlank() && chips != "-") {
                val maxi = chips.split("-").mapNotNull { it.toDoubleOrNull() }.maxOrNull()
                if (maxi != null && maxi > 0) out.put("temp_c", Math.round(maxi * 10.0) / 10.0)
            } else if (st.optDouble("temp1", 0.0) > 0) {
                out.put("temp_c", st.optDouble("temp1"))
            }
            val ventilateurs = listOf("fan1", "fan2", "fan3", "fan4")
                .map { st.optDouble(it, 0.0) }.filter { it > 0 }
            if (ventilateurs.isNotEmpty()) out.put("fan_rpm", ventilateurs.max().toInt())
            val conso = (1..3).sumOf { st.optDouble("chain_consumption$it", 0.0) }
            if (conso > 0) out.put("watts", Math.round(conso * 10.0) / 10.0)
            val pool = st.optString("URL", "")
            if (pool.isNotBlank()) out.put("pool", pool)
        }
        // état du pool : la machine sait si son pool est mort, c'est la meilleure explication d'un 0 TH/s
        Dialogue.socketCgminer(m.ip, m.port, "{\"command\":\"pools\"}")?.optJSONArray("POOLS")?.let { arr ->
            val vrais = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { !it.optString("URL").contains("devfee", true) }
            if (vrais.isNotEmpty()) {
                val principal = vrais.first()
                out.put("pool", principal.optString("URL").removePrefix("stratum+tcp://").removePrefix("stratum+ssl://"))
                val vivant = vrais.any { it.optString("Status") == "Alive" && it.optBoolean("Stratum Active") } ||
                    principal.optString("Status") == "Alive"
                out.put("pool_etat", if (vivant) "vivant" else "mort")
                val autres = vrais.drop(1)
                out.put("secours", when {
                    autres.isEmpty() -> "absent"
                    autres.any { it.optString("Status") == "Alive" } -> "disponible"
                    else -> "désactivé"
                })
            }
        }
        return out
    }

    // ── AxeOS (/api/system/info) ────────────────────────────────────────
    private fun axeos(m: Decouverte.Mineur): JSONObject? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL("http://${m.ip}/api/system/info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 1200
                requestMethod = "GET"
            }
            if (c.responseCode != 200) return null
            val d = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            JSONObject().apply {
                put("ths", Math.round(d.optDouble("hashRate", 0.0) / 1e3 * 100.0) / 100.0)  // GH/s → TH/s
                put("temp_c", Math.round(d.optDouble("temp", 0.0) * 10.0) / 10.0)
                put("watts", Math.round(d.optDouble("power", 0.0) * 10.0) / 10.0)
                put("acc", d.optInt("sharesAccepted"))
                put("rej", d.optInt("sharesRejected"))
                put("best_session", nombre(d.opt("bestSessionDiff")))
                put("best_all", nombre(d.opt("bestDiff")))
                put("attendu_ths", Math.round(d.optDouble("expectedHashrate", 0.0) / 1e3 * 100.0) / 100.0)
                put("uptime_s", d.optLong("uptimeSeconds"))
                put("firmware", d.optString("version", "").take(18))
                put("pool", d.optString("stratumURL", ""))
            }
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    /** « 33.99G », « 592.65k », 1478745899 → nombre */
    private fun nombre(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        is String -> {
            val t = v.trim()
            val mult = when (t.lastOrNull()) {
                'k', 'K' -> 1e3; 'M' -> 1e6; 'G' -> 1e9; 'T' -> 1e12; else -> 1.0
            }
            if (mult == 1.0) t.toDoubleOrNull() ?: 0.0
            else t.dropLast(1).toDoubleOrNull()?.times(mult) ?: 0.0
        }
        else -> 0.0
    }
}
