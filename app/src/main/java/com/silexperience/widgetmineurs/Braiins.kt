package com.silexperience.widgetmineurs

import org.json.JSONObject

/**
 * API publique REST de Braiins OS (servie par la machine elle-même, version 1.1.0 mesurée).
 *
 * Le port 4028 de Braiins OS refuse toute écriture (mesuré : `Invalid command`) ; c'est donc ici que
 * passent le redémarrage du minage et la lecture de la cause d'un arrêt. Authentification :
 * `POST /api/v1/auth/login` → jeton, à placer dans l'en-tête `Authorization`.
 */
object Braiins {

    data class Resultat(val ok: Boolean, val message: String)

    private fun jeton(ip: String, id: Coffre.Identifiants): String? {
        val corps = JSONObject().put("username", id.utilisateur).put("password", id.motDePasse).toString()
        val r = Http.envoyer(ip, "POST", "/api/v1/auth/login", corps, timeoutMs = 6000) ?: return null
        if (r.code != 200) return null
        return try { JSONObject(r.corps).optString("token").ifBlank { null } } catch (e: Exception) { null }
    }

    /** Vérifie des identifiants sans rien modifier sur la machine. */
    fun tester(ip: String, id: Coffre.Identifiants): Resultat {
        val r = Http.envoyer(ip, "POST", "/api/v1/auth/login",
            JSONObject().put("username", id.utilisateur).put("password", id.motDePasse).toString(),
            timeoutMs = 6000) ?: return Resultat(false, "machine injoignable")
        return when (r.code) {
            200 -> Resultat(true, "identifiants acceptés")
            401, 403 -> Resultat(false, "identifiants refusés")
            404 -> Resultat(false, "API REST absente (Braiins OS trop ancien ?)")
            else -> Resultat(false, "réponse HTTP ${r.code}")
        }
    }

    /** Redémarre le minage (pas la machine) : `PUT /api/v1/actions/restart`. */
    fun redemarrer(ip: String, id: Coffre.Identifiants): Resultat {
        val j = jeton(ip, id) ?: return Resultat(false, "connexion refusée (identifiants ?)")
        val r = Http.envoyer(ip, "PUT", "/api/v1/actions/restart", "",
            timeoutMs = 15000, entetes = mapOf("Authorization" to j))
            ?: return Resultat(false, "machine injoignable")
        return if (r.code == 200) Resultat(true, "minage relancé")
        else Resultat(false, "refusé (HTTP ${r.code})")
    }

    /**
     * Température, puissance ESTIMÉE (Braiins dit « approximated »), ventilateurs et débit nominal.
     * Mesuré : deux sondes de ventilateur rendent ~900 000 tr/min quand les deux autres disent ~2 600 ;
     * tout ce qui dépasse 10 000 tr/min est écarté au lieu d'être moyenné.
     */
    fun mesures(ip: String, id: Coffre.Identifiants): JSONObject {
        val sortie = JSONObject()
        val j = jeton(ip, id) ?: return sortie
        fun lire(route: String): JSONObject? = Http.envoyer(ip, "GET", route, null, timeoutMs = 6000,
            entetes = mapOf("Authorization" to j))?.takeIf { it.code == 200 }
            ?.let { try { JSONObject(it.corps) } catch (e: Exception) { null } }
        lire("/api/v1/cooling/state")?.let { f ->
            val t = f.optJSONObject("highest_temperature")?.optJSONObject("temperature")?.optDouble("degree_c", 0.0) ?: 0.0
            if (t > 0) sortie.put("temp_c", t)
            val fans = f.optJSONArray("fans")
            if (fans != null) {
                val v = (0 until fans.length()).map { fans.optJSONObject(it)?.optInt("rpm", 0) ?: 0 }
                val plausibles = v.filter { it in 1..10000 }
                if (plausibles.isNotEmpty()) sortie.put("fan_rpm", plausibles.max())
                else if (v.isNotEmpty() && v.all { it == 0 }) sortie.put("fan_rpm", 0)
            }
        }
        lire("/api/v1/miner/stats")?.let { s ->
            val w = s.optJSONObject("power_stats")?.optJSONObject("approximated_consumption")?.optDouble("watt", 0.0) ?: 0.0
            if (w > 0) { sortie.put("watts", w); sortie.put("watts_estime", true) }
            val n = s.optJSONObject("miner_stats")?.optJSONObject("nominal_hashrate")?.optDouble("gigahash_per_second", 0.0) ?: 0.0
            if (n > 0) sortie.put("attendu_ths", Math.round(n / 10.0) / 100.0)
        }
        return sortie
    }

    /** La machine horodate en UTC (« …Z ») : on affiche l'heure du téléphone. */
    private fun heureLocale(iso: String): String = try {
        val entree = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(entree.parse(iso.take(19))!!)
    } catch (e: Exception) {
        iso.take(16).replace('T', ' ')
    }

    /** Dernières erreurs signalées par la machine (la raison d'un arrêt de minage). */
    fun erreurs(ip: String, id: Coffre.Identifiants, combien: Int = 3): List<String> {
        val j = jeton(ip, id) ?: return emptyList()
        val r = Http.envoyer(ip, "GET", "/api/v1/miner/errors", null,
            timeoutMs = 8000, entetes = mapOf("Authorization" to j)) ?: return emptyList()
        return try {
            val arr = JSONObject(r.corps).optJSONArray("errors") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .sortedByDescending { it.optString("timestamp") }
                .take(combien)
                .map { heureLocale(it.optString("timestamp")) + " · " + it.optString("message").let { m ->
                    if (m.length > 180) m.take(177) + "…" else m } }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
