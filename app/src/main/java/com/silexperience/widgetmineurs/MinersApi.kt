package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Accès à l'agrégateur des mineurs (LAN) + petit cache local pour afficher sans réseau. */
object MinersApi {

    /** Adresse proposée à titre d'exemple dans l'écran de réglage (jamais utilisée par défaut). */
    const val EXEMPLE_URL = "http://192.168.1.10:8792/miners.json"

    /** Exemple d'adresse distante, jamais utilisée comme valeur par défaut. */
    const val EXEMPLE_DISTANT = "https://mineurs.exemple.fr/miners.json#jeton"
    private const val PREFS = "widget_mineurs"
    private const val CLE_URL = "url"
    private const val CLE_CACHE = "cache"
    private const val CLE_URL_DISTANT = "url_distante"
    private const val CLE_JETON = "jeton"
    private const val CLE_SOURCE = "source_donnees"
    private const val CLE_SOURCE_T = "source_donnees_t"

    fun url(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_URL, "") ?: ""

    /** Vrai si un agrégateur a été déclaré : sinon l'appli travaille en direct sur le LAN. */
    fun urlDefinie(ctx: Context): Boolean = url(ctx).isNotBlank()

    fun setUrl(ctx: Context, u: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE_URL, u.trim()).apply()
    }

    // ── second chemin : joindre le parc hors du réseau local ────────────
    /**
     * Adresse DISTANTE de l'agrégateur (tunnel HTTPS, adresse de tailnet, agrégateur d'un tiers…).
     * Facultative : sans elle, l'app se comporte exactement comme avant. Elle est rangée à part de
     * l'adresse locale pour que les deux puissent coexister — c'est ce qui permet à l'app de
     * basculer toute seule du canapé au réseau mobile sans que personne ne saisisse rien.
     */
    fun urlDistante(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_URL_DISTANT, "") ?: ""

    fun setUrlDistante(ctx: Context, u: String) {
        val propre = u.trim()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLE_URL_DISTANT, propre)
            .putString(CLE_SOURCE, "")     // nouvelle adresse : on ne présume pas qu'elle répond
            .apply()
    }

    /** Jeton d'appareil envoyé en en-tête sur le chemin distant. Vide = aucun en-tête. */
    fun jeton(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_JETON, "") ?: ""

    fun setJeton(ctx: Context, j: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE_JETON, j.trim()).apply()
    }

    /**
     * Code d'appairage : `URL#JETON` (ou l'URL seule). Une seule saisie, puis l'app n'a plus rien
     * à demander — c'est le geste « je m'accroche à mes mineurs » et ensuite je consulte partout.
     * Renvoie true si un code exploitable a été reconnu.
     */
    fun appairer(ctx: Context, code: String): Boolean {
        val c = code.trim()
        if (c.isBlank()) {
            // champ vidé = on détache le parc distant, l'app retombe sur le LAN puis le direct
            setUrlDistante(ctx, "")
            setJeton(ctx, "")
            return true
        }
        val url = c.substringBefore('#').trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        setUrlDistante(ctx, url)
        // un code qui ne porte que l'URL ne doit pas effacer un jeton déjà enregistré
        if (c.contains('#')) setJeton(ctx, c.substringAfter('#').trim())
        return true
    }

    /** Quelle source a RÉELLEMENT répondu en dernier : « lan », « distant », « direct », « ». */
    fun source(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_SOURCE, "") ?: ""

    private fun enregistrerSource(ctx: Context, s: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLE_SOURCE, s).putLong(CLE_SOURCE_T, System.currentTimeMillis() / 1000L).apply()
    }

    /** Libellé court pour l'écran et le widget — dit d'où viennent les chiffres. */
    fun sourceLabel(ctx: Context): String = when (source(ctx)) {
        "distant" -> "⇄ DISTANT"
        "lan" -> "LAN"
        "direct" -> "DIRECT"
        else -> if (urlDistante(ctx).isNotBlank() || urlDefinie(ctx)) "HORS LIGNE" else "—"
    }

    /** Chemins à essayer, celui qui a marché en dernier d'abord (hors Wi-Fi, on ne perd pas 2 s). */
    private fun chemins(ctx: Context): List<Pair<String, String>> {
        val lan = url(ctx)
        val dist = urlDistante(ctx)
        val l = ArrayList<Pair<String, String>>()
        if (source(ctx) == "distant" && dist.isNotBlank()) {
            l.add("distant" to dist)
            if (lan.isNotBlank()) l.add("lan" to lan)
        } else {
            if (lan.isNotBlank()) l.add("lan" to lan)
            if (dist.isNotBlank()) l.add("distant" to dist)
        }
        return l
    }

    fun cache(ctx: Context, json: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLE_CACHE, json.toString()).apply()
    }

    fun cached(ctx: Context): JSONObject? = try {
        val s = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_CACHE, null)
        if (s.isNullOrBlank()) null else JSONObject(s)
    } catch (e: Exception) {
        null
    }

    /**
     * Requête bloquante — à appeler hors du fil principal.
     *
     * Essaie les chemins dans l'ordre (LAN d'abord, puis distant) et retient celui qui a répondu :
     * au relevé suivant il passe en tête, donc hors du Wi-Fi l'app ne reperd pas le délai du LAN.
     * Le premier essai est volontairement court : un LAN absent doit se traduire par un basculement
     * rapide, pas par une attente de 5 s sur chaque réveil du widget.
     */
    fun fetch(ctx: Context, timeoutMs: Int = 5000): JSONObject? {
        for ((nom, adresse) in chemins(ctx)) {
            val delai = if (nom == "lan") minOf(timeoutMs, 2500) else timeoutMs
            val js = lire(ctx, adresse, delai) ?: continue
            enregistrerSource(ctx, nom)
            return js
        }
        return null
    }

    private fun lire(ctx: Context, adresse: String, timeoutMs: Int): JSONObject? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(adresse).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                val j = jeton(ctx)
                if (j.isNotBlank()) setRequestProperty("X-Jeton", j)
            }
            if (c.responseCode !in 200..299) return null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body)
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    // ── formatage ────────────────────────────────────────────────────────
    fun deux(v: Double): String = String.format(Tr.locale(), "%.2f", v)

    /** 148628 → « 148 628 » : les grands nombres restent lisibles. */
    fun entier(v: Double): String =
        String.format(Tr.locale(), "%,.0f", v).replace('\u00A0', ' ').replace('\u202F', ' ')

    /** 592650 → « 593 k » · 68343854 → « 68,3 M » · 1.48e9 → « 1,48 G » */
    fun diff(v: Double): String {
        if (v <= 0.0) return "—"
        val u = listOf(1e12 to "T", 1e9 to "G", 1e6 to "M", 1e3 to "k")
        for ((seuil, suffixe) in u) {
            if (v >= seuil) {
                val x = v / seuil
                val txt = if (x >= 100) String.format(Tr.locale(), "%.0f", x)
                else if (x >= 10) String.format(Tr.locale(), "%.1f", x)
                else String.format(Tr.locale(), "%.2f", x)
                return "$txt $suffixe"
            }
        }
        return entier(v)
    }

    /**
     * Charge du parc : chaque machine comparée à SON attendu. Additionner le débit de tout le parc et
     * le diviser par l'attendu des seules machines qui en annoncent un gonflait le ratio (167 % mesuré,
     * affiché 100 %). Sans aucun attendu : part des machines qui répondent.
     */
    fun chargeParc(arr: org.json.JSONArray?, parc: Int, enLigne: Int): Double {
        var reel = 0.0; var attendu = 0.0
        if (arr != null) for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val a = m.optDouble("attendu_ths", 0.0)
            if (a > 0) { attendu += a; if (m.optBoolean("online", true)) reel += m.optDouble("ths", 0.0) }
        }
        return when {
            attendu > 0.1 -> reel / attendu
            parc > 0 -> enLigne.toDouble() / parc
            else -> 0.0
        }
    }

    /**
     * Puissance du parc, honnête : « ≈ » si une valeur est estimée, « · 3/4 » si des machines en ligne
     * n'en donnent aucune (S19 Vnish). null si personne ne la mesure.
     */
    fun wattsParc(arr: org.json.JSONArray?): String? {
        var w = 0.0; var avec = 0; var enLigne = 0; var estime = false
        if (arr != null) for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (!m.optBoolean("online", true)) continue
            enLigne++
            val x = m.optDouble("watts", 0.0)
            if (x > 0) { w += x; avec++; if (m.optBoolean("watts_estime")) estime = true }
        }
        if (avec == 0) return null
        return (if (estime) "≈" else "") + entier(w) + " W" + (if (avec < enLigne) " ($avec/$enLigne)" else "")
    }

    /** Récompense de bloc actuelle (3,125 BTC depuis avril 2024), au format de la langue. */
    fun recompense(): String = String.format(Tr.locale(), "%.3f", 3.125)

    /** « 109 W » mesuré, « ≈504 W » quand le firmware ne fait qu'estimer (Braiins). */
    fun watts(m: JSONObject): String =
        (if (m.optBoolean("watts_estime")) "≈" else "") + entier(m.optDouble("watts", 0.0)) + " W"

    fun age(secondes: Long): String = when {
        secondes < 90 -> if (Tr.anglais()) "${secondes}s ago" else "il y a ${secondes}s"
        secondes < 5400 -> if (Tr.anglais()) "${secondes / 60} min ago" else "il y a ${secondes / 60} min"
        secondes < 172800 -> if (Tr.anglais()) "${secondes / 3600} h ago" else "il y a ${secondes / 3600} h"
        else -> if (Tr.anglais()) "${secondes / 86400} d ago" else "il y a ${secondes / 86400} j"
    }

    /** Délai de silence à partir duquel une machine est « muette » (3 relevés manqués). */
    const val SILENCE_S = 90L
}
