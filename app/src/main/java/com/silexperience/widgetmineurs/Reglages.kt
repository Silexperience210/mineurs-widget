package com.silexperience.widgetmineurs

import android.content.Context

/**
 * Seuils d'alerte réglables. Une seule source : le diagnostic des tuiles, les notifications et
 * l'écran de réglages lisent tous ces valeurs, pour qu'une machine ne soit jamais « à voir » sur le
 * widget sans l'être dans l'alerte (ou l'inverse).
 */
object Reglages {

    private const val PREFS = "widget_mineurs"

    // valeurs par défaut — celles qui étaient figées jusqu'en 3.6
    const val TEMP_DEFAUT = 75
    const val SILENCE_DEFAUT_MIN = 10
    const val DEBIT_DEFAUT_PCT = 50
    const val REJET_DEFAUT_PCT = 2

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun tempAlerte(ctx: Context): Double = p(ctx).getInt("seuil_temp", TEMP_DEFAUT).toDouble()
    fun silenceAlerteS(ctx: Context): Int = p(ctx).getInt("seuil_silence_min", SILENCE_DEFAUT_MIN) * 60
    fun debitMin(ctx: Context): Double = p(ctx).getInt("seuil_debit_pct", DEBIT_DEFAUT_PCT) / 100.0
    fun rejetMax(ctx: Context): Double = p(ctx).getInt("seuil_rejet_pct", REJET_DEFAUT_PCT) / 100.0
    fun notifierRecords(ctx: Context): Boolean = p(ctx).getBoolean("notif_records", true)

    fun enregistrer(ctx: Context, temp: Int, silenceMin: Int, debitPct: Int, rejetPct: Int, records: Boolean) {
        p(ctx).edit()
            .putInt("seuil_temp", temp)
            .putInt("seuil_silence_min", silenceMin)
            .putInt("seuil_debit_pct", debitPct)
            .putInt("seuil_rejet_pct", rejetPct)
            .putBoolean("notif_records", records)
            .apply()
    }

    fun brut(ctx: Context): IntArray = intArrayOf(
        p(ctx).getInt("seuil_temp", TEMP_DEFAUT),
        p(ctx).getInt("seuil_silence_min", SILENCE_DEFAUT_MIN),
        p(ctx).getInt("seuil_debit_pct", DEBIT_DEFAUT_PCT),
        p(ctx).getInt("seuil_rejet_pct", REJET_DEFAUT_PCT)
    )
}
