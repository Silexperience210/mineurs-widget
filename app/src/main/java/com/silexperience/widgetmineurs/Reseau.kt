package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Les chiffres du réseau Bitcoin : difficulté, hauteur de bloc, prix.
 *
 * Ils ne servent qu'à une chose : dire la vérité au solo mineur. Avec la difficulté D et un débit
 * H (en H/s), l'espérance d'un bloc vaut T = D × 2³² / H secondes. C'est cette valeur, et non un
 * « rendement », que le widget affiche.
 *
 * Le cache dure une heure : la difficulté ne bouge que tous les 2016 blocs (~2 semaines) et le
 * prix n'a pas besoin d'être à la seconde. Aucune requête si le cache est frais.
 */
object Reseau {

    private const val PREFS = "widget_mineurs"
    private const val CLE = "reseau_cache"
    private const val FRAICHEUR_S = 3600L

    data class Chiffres(val difficulte: Double, val prixUsd: Double, val hauteur: Long, val quand: Long)

    fun cache(ctx: Context): Chiffres? = lire(ctx)

    private fun lire(ctx: Context): Chiffres? = try {
        val brut = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLE, null)
        if (brut.isNullOrBlank()) null else {
            val o = JSONObject(brut)
            val d = o.optDouble("difficulte", 0.0)
            if (d <= 0) null
            else Chiffres(d, o.optDouble("prix", 0.0), o.optLong("hauteur", 0), o.optLong("quand", 0))
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Rend les chiffres du réseau, du cache s'il est frais, sinon en interrogeant mempool.space.
     * `forcer = false` par défaut : un widget ne doit pas taper le réseau pour rien.
     */
    fun obtenir(ctx: Context, forcer: Boolean = false): Chiffres? {
        val c = lire(ctx)
        val maintenant = System.currentTimeMillis() / 1000L
        if (!forcer && c != null && maintenant - c.quand < FRAICHEUR_S) return c
        return try {
            val difficulte = nombre(texte("https://mempool.space/api/v1/mining/hashrate/3d")?.let {
                JSONObject(it).optDouble("currentDifficulty", 0.0)
            } ?: 0.0)
            val hauteur = texte("https://mempool.space/api/blocks/tip/height")?.trim()?.toLongOrNull() ?: 0L
            val prix = try {
                JSONObject(texte("https://mempool.space/api/v1/prices") ?: "{}").optDouble("USD", 0.0)
            } catch (e: Exception) {
                0.0
            }
            if (difficulte <= 0) return c
            val neuf = Chiffres(difficulte, prix, hauteur, maintenant)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(
                CLE,
                JSONObject().apply {
                    put("difficulte", neuf.difficulte); put("prix", neuf.prixUsd)
                    put("hauteur", neuf.hauteur); put("quand", neuf.quand)
                }.toString()
            ).apply()
            neuf
        } catch (e: Exception) {
            c   // réseau coupé : on garde les derniers chiffres connus, même périmés
        }
    }

    private fun nombre(v: Double) = v

    private fun texte(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 3500
                requestMethod = "GET"
                setRequestProperty("User-Agent", "widget-mineurs")
            }
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    // ── calculs de loterie ──────────────────────────────────────────────
    /** Secondes espérées entre deux blocs pour un débit donné (TH/s). */
    fun secondesParBloc(difficulte: Double, ths: Double): Double =
        if (ths <= 0.01 || difficulte <= 0) 0.0 else difficulte * 4294967296.0 / (ths * 1e12)

    /** « 494 ans », « 37 j », « 4,2 h » */
    fun duree(secondes: Double): String {
        if (secondes <= 0) return "—"
        val ans = secondes / (365.25 * 86400)
        return when {
            ans >= 1000 -> MinersApi.entier(ans) + " ANS"
            ans >= 10 -> MinersApi.entier(ans) + " ANS"
            ans >= 1 -> String.format(java.util.Locale.FRANCE, "%.1f ANS", ans)
            secondes >= 86400 -> MinersApi.entier(secondes / 86400) + " J"
            secondes >= 3600 -> String.format(java.util.Locale.FRANCE, "%.1f H", secondes / 3600)
            else -> MinersApi.entier(secondes / 60) + " MIN"
        }
    }

    /** Probabilité de trouver au moins un bloc sur un an, en %. */
    fun chanceParAn(secondesParBloc: Double): Double =
        if (secondesParBloc <= 0) 0.0 else 100.0 * (365.25 * 86400) / secondesParBloc

    /** Espérance de sats par jour (récompense 3,125 BTC, hors frais). */
    fun satsParJour(secondesParBloc: Double): Double =
        if (secondesParBloc <= 0) 0.0 else 3.125e8 * 86400 / secondesParBloc

    /** Combien de fois la meilleure share est plus petite que la difficulté réseau. */
    fun facteur(difficulte: Double, best: Double): Double =
        if (best <= 0 || difficulte <= 0) 0.0 else difficulte / best
}
