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
    private const val PREFS = "widget_mineurs"
    private const val CLE_URL = "url"
    private const val CLE_CACHE = "cache"

    fun url(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE_URL, "") ?: ""

    /** Vrai si un agrégateur a été déclaré : sinon l'appli travaille en direct sur le LAN. */
    fun urlDefinie(ctx: Context): Boolean = url(ctx).isNotBlank()

    fun setUrl(ctx: Context, u: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLE_URL, u.trim()).apply()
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

    /** Requête bloquante — à appeler hors du fil principal. */
    fun fetch(ctx: Context, timeoutMs: Int = 5000): JSONObject? {
        if (!urlDefinie(ctx)) return null
        return try {
            val c = URL(url(ctx)).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.requestMethod = "GET"
            val body = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            JSONObject(body)
        } catch (e: Exception) {
            null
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
        return (if (estime) "≈" else "") + entier(w) + " W" + (if (avec < enLigne) " · $avec/$enLigne" else "")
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
