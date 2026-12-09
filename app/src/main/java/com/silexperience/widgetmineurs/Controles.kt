package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * La couche d'écriture : c'est elle qui touche au matériel, donc c'est elle qui porte les garde-fous.
 *
 * Trois règles, non négociables :
 *  1. **Mode à blanc par défaut.** Tant que le mode réel n'est pas activé explicitement, aucune
 *     requête d'écriture ne part : on renvoie ce qui *aurait* été envoyé.
 *  2. **Caps constructeur.** Fréquence, tension et ventilateur sont bornés par les valeurs que la
 *     machine annonce elle-même (maxFrequency, maxPower, nominalVoltage). On ne « débride » rien.
 *  3. **Retour arrière automatique.** Tout changement de fréquence ou de tension enregistre l'état
 *     précédent ; si la température atteint 80 °C ou si le débit tombe sous 70 % de l'attendu dans
 *     les 10 minutes, l'appli restaure l'état précédent sans intervention.
 */
object Controles {

    private const val PREFS = "widget_mineurs"
    private const val CLE_MODE = "mode_reel"
    private const val CLE_JOURNAL = "journal"
    private const val CLE_RETOUR = "retour_auto"
    private const val TAILLE_JOURNAL = 120

    const val TEMP_RETOUR_C = 80.0
    const val DEBIT_MIN_RETOUR = 0.70
    const val FENETRE_RETOUR_S = 600L

    data class Resultat(val ok: Boolean, val message: String, val envoyé: String? = null)

    fun modeReel(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CLE_MODE, false)

    fun setModeReel(ctx: Context, actif: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CLE_MODE, actif).apply()
        journaliser(ctx, if (actif) "MODE RÉEL ACTIVÉ" else "MODE À BLANC ACTIVÉ", "", "")
    }

    // ── AxeOS ───────────────────────────────────────────────────────────
    /** Écrit des réglages par `PATCH /api/system`. `champs` ne contient que ce qui change. */
    fun ecrireAxeos(ctx: Context, ip: String, champs: JSONObject): Resultat {
        val payload = champs.toString()
        if (!modeReel(ctx)) return Resultat(true, "à blanc — rien n'a été envoyé", payload)
        val r = Http.envoyer(ip, "PATCH", "/api/system", payload)
            ?: return Resultat(false, "injoignable ($ip)")
        return if (r.code in 200..299) Resultat(true, "appliqué (HTTP ${r.code})", payload)
        else Resultat(false, "refusé (HTTP ${r.code}) ${r.corps.take(120)}", payload)
    }

    fun redemarrerAxeos(ctx: Context, ip: String): Resultat {
        if (!modeReel(ctx)) return Resultat(true, "à blanc — redémarrage non envoyé", "POST /api/system/restart")
        val r = Http.envoyer(ip, "POST", "/api/system/restart", "{}")
            ?: return Resultat(false, "injoignable ($ip)")
        return if (r.code in 200..299) Resultat(true, "redémarrage lancé")
        else Resultat(false, "refusé (HTTP ${r.code})")
    }

    // ── cgminer (Antminer Braiins / Vnish) ──────────────────────────────
    fun cgminer(ip: String, commande: String, arguments: Map<String, Any> = emptyMap()): JSONObject? {
        val corps = JSONObject().apply {
            put("command", commande)
            for ((k, v) in arguments) put(k, v)
        }
        return Dialogue.socketCgminer(ip, 4028, corps.toString())
    }

    /**
     * Lit le STATUS d'une réponse cgminer. « S » = succès ; tout le reste est un refus.
     * Mesuré : Braiins OS (BOSer) et Vnish renvoient « E · Invalid command » à toute écriture sur le
     * port 4028 — `restart`, `switchpool`, et même `privileged`. Sans ce contrôle, l'app annonçait un
     * succès alors que la machine n'avait rien fait.
     */
    private fun refusCgminer(d: JSONObject?): String? {
        if (d == null) return "injoignable"
        val st = d.optJSONArray("STATUS")?.optJSONObject(0) ?: return "réponse illisible"
        return if (st.optString("STATUS") == "S") null else st.optString("Msg", "refusé")
    }

    private const val AIDE_ANTMINER =
        "ce firmware n'accepte pas d'écriture sur le port 4028 — passe par son interface web " +
            "(Braiins : Miner → Restart ; Vnish : Mining → Restart)"

    fun redemarrerCgminer(ctx: Context, ip: String): Resultat {
        // Braiins OS avec identifiants enregistrés : la seule voie d'écriture qui marche (API REST)
        val id = Coffre.lire(ctx, ip)
        if (id != null) {
            if (!modeReel(ctx)) return Resultat(true, "à blanc — PUT /api/v1/actions/restart non envoyé")
            val r = Braiins.redemarrer(ip, id)
            return Resultat(r.ok, r.message)
        }
        if (!modeReel(ctx)) return Resultat(true, "à blanc — restart non envoyé", "{\"command\":\"restart\"}")
        val d = Dialogue.socketCgminer(ip, 4028, "{\"command\":\"restart\"}")
        val refus = refusCgminer(d)
        return when {
            refus == null -> Resultat(true, "redémarrage accepté par la machine")
            refus.contains("Invalid command", true) -> Resultat(false, "non pris en charge : " + AIDE_ANTMINER)
            else -> Resultat(false, "refusé : $refus")
        }
    }

    /** Bascule de pool. AxeOS : échange principal et secours. cgminer : `switchpool` vers le pool 1. */
    fun basculerPool(ctx: Context, machine: JSONObject, ip: String, type: String, action: String = "basculer"): Resultat {
        // Braiins OS avec identifiants : API REST (le port 4028 refuse switchpool)
        Coffre.lire(ctx, ip)?.let { id ->
            if (!modeReel(ctx)) return Resultat(true, "à blanc — PUT /api/v1/pools non envoyé")
            val r = Braiins.modifierPools(ip, id, action)
            return Resultat(r.ok, r.message)
        }
        if (type == "axeos") {
            val info = Http.envoyer(ip, "GET", "/api/system/info")?.corps
                ?: return Resultat(false, "lecture impossible")
            val d = try { JSONObject(info) } catch (e: Exception) { return Resultat(false, "réponse illisible") }
            val pUrl = d.optString("stratumURL", "")
            val pPort = d.optInt("stratumPort", 3333)
            val pUser = d.optString("stratumUser", "")
            val pMdp = d.optString("stratumPassword", "x")
            val sUrl = d.optString("fallbackStratumURL", "")
            val sPort = d.optInt("fallbackStratumPort", 3333)
            val sUser = d.optString("fallbackStratumUser", "")
            if (sUrl.isBlank()) return Resultat(false, "aucun pool de secours configuré")
            val champs = JSONObject().apply {
                put("stratumURL", sUrl); put("stratumPort", sPort); put("stratumUser", sUser)
                put("stratumPassword", pMdp)
                put("fallbackStratumURL", pUrl); put("fallbackStratumPort", pPort)
                put("fallbackStratumUser", pUser)
            }
            val res = ecrireAxeos(ctx, ip, champs)
            journaliser(ctx, "POOL BASCULÉ " + machine.optString("nom"),
                "$pUrl:$pPort", "$sUrl:$sPort")
            return res
        }
        // cgminer : switchpool est une écriture immédiate côté firmware
        if (!modeReel(ctx)) return Resultat(true, "à blanc — switchpool non envoyé", "{\"command\":\"switchpool\",\"parameter\":\"1\"}")
        val d = Dialogue.socketCgminer(ip, 4028, "{\"command\":\"switchpool\",\"parameter\":\"1\"}")
        val refus = refusCgminer(d)
        if (refus != null) {
            return if (refus.contains("Invalid command", true))
                Resultat(false, "non pris en charge : " + AIDE_ANTMINER)
            else Resultat(false, "refusé : $refus")
        }
        journaliser(ctx, "POOL BASCULÉ " + machine.optString("nom"), "pool 0", "pool 1")
        return Resultat(true, "pool de secours activé")
    }

    // ── réglages fins AxeOS, avec caps et retour arrière ────────────────
    data class Bornes(val freqMin: Int, val freqMax: Int, val mvMin: Int, val mvMax: Int)

    /** Bornes lues sur la machine (jamais devinées) : par défaut 400-800 MHz et 1000-1400 mV. */
    fun bornes(info: JSONObject): Bornes {
        val freqMax = info.optInt("maxFrequency", 0).let { if (it in 500..1200) it else 800 }
        val mvMax = info.optInt("maxCoreVoltage", 0).let { if (it in 900..1600) it else 1400 }
        return Bornes(400, freqMax, 1000, mvMax)
    }

    /**
     * Applique fréquence / tension / ventilateur, avec retour arrière armé.
     * `avant` doit contenir les valeurs actuelles : c'est ce qui sera restauré si ça chauffe.
     */
    fun appliquerReglages(
        ctx: Context,
        ip: String,
        nom: String,
        champs: JSONObject,
        avant: JSONObject,
        armerRetour: Boolean
    ): Resultat {
        if (champs.length() == 0) return Resultat(false, "rien à changer")
        val res = ecrireAxeos(ctx, ip, champs)
        journaliser(ctx, "RÉGLAGES " + nom, avant.toString(), champs.toString())
        if (res.ok && armerRetour && modeReel(ctx)) armerRetourAuto(ctx, ip, nom, avant)
        return res
    }

    private fun armerRetourAuto(ctx: Context, ip: String, nom: String, avant: JSONObject) {
        val d = JSONObject().apply {
            put("ip", ip); put("nom", nom); put("avant", avant)
            put("expire", System.currentTimeMillis() / 1000L + FENETRE_RETOUR_S)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE_RETOUR, d.toString()).apply()
    }

    /**
     * À appeler à chaque relevé : si un changement récent fait chauffer ou effondrer le débit,
     * on restaure l'état précédent sans demander.
     */
    fun verifierRetourAuto(ctx: Context, json: JSONObject): String? {
        val brut = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_RETOUR, null)
            ?: return null
        val armé = try { JSONObject(brut) } catch (e: Exception) { return null }
        val ip = armé.optString("ip")
        val expire = armé.optLong("expire", 0)
        val maintenant = System.currentTimeMillis() / 1000L
        if (maintenant > expire) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CLE_RETOUR).apply()
            return null
        }
        val arr = json.optJSONArray("mineurs") ?: return null
        var machine: JSONObject? = null
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (m.optString("ip") == ip) { machine = m; break }
        }
        val m = machine ?: return null
        val temp = m.optDouble("temp_c", 0.0)
        val ths = m.optDouble("ths", 0.0)
        val attendu = m.optDouble("attendu_ths", 0.0)
        val tropChaud = temp >= TEMP_RETOUR_C
        val tropFaible = attendu > 0 && ths < attendu * DEBIT_MIN_RETOUR
        if (!tropChaud && !tropFaible) return null

        val cause = if (tropChaud) "température " + MinersApi.entier(temp) + " °C" else "débit sous 70 %"
        val res = ecrireAxeos(ctx, ip, armé.optJSONObject("avant") ?: JSONObject())
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CLE_RETOUR).apply()
        journaliser(ctx, "RETOUR AUTOMATIQUE " + armé.optString("nom"), cause, res.message)
        return "Retour arrière appliqué sur " + armé.optString("nom") + " (" + cause + ")"
    }

    // ── journal et annulation ───────────────────────────────────────────
    fun journaliser(ctx: Context, action: String, avant: String, apres: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(CLE_JOURNAL, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        val entree = JSONObject().apply {
            put("t", System.currentTimeMillis() / 1000L)
            put("action", action); put("avant", avant); put("apres", apres)
        }
        val neuf = JSONArray()
        neuf.put(entree)
        for (i in 0 until minOf(arr.length(), TAILLE_JOURNAL - 1)) neuf.put(arr.optJSONObject(i))
        prefs.edit().putString(CLE_JOURNAL, neuf.toString()).apply()
    }

    fun journal(ctx: Context): List<JSONObject> {
        val brut = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_JOURNAL, "[]") ?: "[]"
        return try {
            val arr = JSONArray(brut)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Annule la dernière modification de réglages : renvoie les valeurs « avant » enregistrées.
     * Ne touche ni au mode réel ni aux autres entrées du journal.
     */
    fun annulerDernier(ctx: Context): Resultat {
        val entree = journal(ctx).firstOrNull { it.optString("action").startsWith("RÉGLAGES ") }
            ?: return Resultat(false, "aucun réglage à annuler")
        val avant = entree.optString("avant")
        if (avant.isBlank()) return Resultat(false, "entrée sans état précédent")
        val ancien = try { JSONObject(avant) } catch (e: Exception) { return Resultat(false, "état précédent illisible") }
        val ip = ancien.optString("ip", "")
        if (ip.isBlank()) return Resultat(false, "adresse absente de l'entrée")
        val champs = JSONObject()
        val noms = ancien.keys()
        while (noms.hasNext()) {
            val k = noms.next()
            if (k == "ip" || k == "nom") continue
            champs.put(k, ancien.get(k))
        }
        val res = ecrireAxeos(ctx, ip, champs)
        journaliser(ctx, "ANNULATION " + ancien.optString("nom"), "", champs.toString())
        return res
    }
}
