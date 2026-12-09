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
