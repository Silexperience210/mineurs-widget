package com.silexperience.widgetmineurs

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Moments rares : nouveau record (onde orange + vibration brève, géré par le tableau de bord) et
 * BLOC TROUVÉ — plein écran, ⚡ en héros, onde blanche répétée, vibration longue. Un bloc n'est
 * annoncé qu'une fois (mémorisé) ; l'aperçu (appui long sur le héros) est marqué APERÇU.
 */
object Evenement {

    private const val PREFS = "widget_mineurs"

    fun vibrer(ctx: Context, longue: Boolean) {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
        if (v == null || !v.hasVibrator()) return
        val motif = if (longue) longArrayOf(0, 90, 60, 90, 60, 400) else longArrayOf(0, 35, 50, 35)
        val force = if (longue) intArrayOf(0, 255, 0, 255, 0, 200) else intArrayOf(0, 160, 0, 120)
        try {
            v.vibrate(VibrationEffect.createWaveform(motif, force, -1))
        } catch (e: Exception) { }
    }

    fun bloc(activite: Activity, apercu: Boolean) {
        if (!apercu) {
            // une seule annonce par bloc : on mémorise l'instant (un bloc est un événement de jamais)
            val p = activite.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val deja = p.getLong("bloc_annonce", 0L)
            if (System.currentTimeMillis() - deja < 7L * 86400_000L) return
            p.edit().putLong("bloc_annonce", System.currentTimeMillis()).apply()
        }
        val racine = activite.window.decorView as? ViewGroup ?: return
        val voile = FrameLayout(activite).apply {
            setBackgroundColor(0xF2000000.toInt())
            alpha = 0f
            isClickable = true
        }
        val trou = HorizonView(activite).apply { centreY = 0.42f }
        voile.addView(trou, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val texte = Ui.colonne(activite).apply { gravity = Gravity.CENTER_HORIZONTAL }
        // l'aperçu ne doit JAMAIS pouvoir être pris pour un vrai bloc
        if (apercu) texte.addView(Ui.pilule(activite, Tr.t("aperçu — aucun bloc trouvé"), Ui.AMBRE).apply {
            textSize = 12f
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(activite, 18f) })
        texte.addView(Ui.valeur(activite, "⚡", 64f, Ui.ORANGE).apply { gravity = Gravity.CENTER })
        texte.addView(Ui.valeur(activite, Tr.t("BLOC TROUVÉ"), 34f, 0xFFFFF4E0.toInt(), mono = false).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.12f
        })
        texte.addView(Ui.texte(activite, MinersApi.recompense() + " BTC " + Tr.t("+ frais · en solo, tout est à toi"),
            13f, Ui.TEXTE_2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(activite, 10f) })
        texte.addView(Ui.texte(activite, Tr.t("Touchez pour fermer"), 12f, Ui.TEXTE_2).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(activite, 28f) })
        voile.addView(texte, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply { bottomMargin = Ui.dp(activite, 120f) })

        voile.setOnClickListener {
            voile.animate().alpha(0f).setDuration(350).withEndAction { racine.removeView(voile) }.start()
        }
        racine.addView(voile, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        voile.animate().alpha(1f).setDuration(500).setInterpolator(DecelerateInterpolator()).start()
        texte.scaleX = 0.85f; texte.scaleY = 0.85f
        texte.animate().scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(900).setInterpolator(DecelerateInterpolator(2f)).start()

        // le trou noir s'emballe : rotation maximale, pluie de particules, ondes blanches répétées
        trou.alimenter(200.0, 1.0, 40, 0, 2.5f)
        for (k in 0 until 4) voile.postDelayed({ trou.onde(0xFFFFFFFF.toInt()) }, 300L + k * 1300L)
        vibrer(activite, longue = true)
        Tr.arbre(voile)
    }
}
