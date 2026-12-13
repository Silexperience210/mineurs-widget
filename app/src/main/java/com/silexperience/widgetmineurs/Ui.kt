package com.silexperience.widgetmineurs

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.content.res.ColorStateList

/**
 * Le système de design de l'application.
 *
 * Tout est construit ici — jetons de couleur, typographie, cartes, pilules, boutons, jauges — pour
 * qu'aucun écran n'utilise les composants gris par défaut d'Android. Pas d'androidx : les formes sont
 * des `GradientDrawable` et les états des `RippleDrawable`, ce qui donne le rendu Material sans la
 * dépendance.
 */
object Ui {

    // ── jetons ──────────────────────────────────────────────────────────
    const val FOND = 0xFF06080B.toInt()
    const val SURFACE = 0xFF0E1319.toInt()
    const val SURFACE_HAUT = 0xFF151C25.toInt()
    const val BORDURE = 0xFF1E2631.toInt()
    const val TEXTE = 0xFFE9EFF5.toInt()
    const val TEXTE_2 = 0xFF93A1B0.toInt()
    const val TEXTE_3 = 0xFF8290A0.toInt()
    const val ORANGE = 0xFFFF6A00.toInt()
    const val ORANGE_PALE = 0xFFFFB27A.toInt()
    const val VERT = 0xFF22C55E.toInt()
    const val AMBRE = 0xFFF59E0B.toInt()
    const val ROUGE = 0xFFEF4444.toInt()
    const val CYAN = 0xFF4EA8DE.toInt()

    private fun d(ctx: Context) = ctx.resources.displayMetrics.density
    fun dp(ctx: Context, v: Float): Int = (d(ctx) * v).toInt()

    fun mono(ctx: Context, gras: Boolean = false): Typeface =
        if (gras) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        else Typeface.MONOSPACE

    fun sans(ctx: Context, moyen: Boolean = false): Typeface =
        Typeface.create(if (moyen) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)

    // ── formes ──────────────────────────────────────────────────────────
    fun forme(ctx: Context, rayon: Float, fond: Int, bordure: Int? = null, bordureDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(ctx, rayon).toFloat()
            setColor(fond)
            if (bordure != null) setStroke(dp(ctx, bordureDp), bordure)
        }

    fun carte(ctx: Context, rayon: Float = 14f): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(SURFACE_HAUT, SURFACE)
    ).apply {
        cornerRadius = dp(ctx, rayon).toFloat()
        setStroke(dp(ctx, 1f), BORDURE)
    }

    private fun surfaceCliquable(ctx: Context, rayon: Float, fond: Int, bordure: Int?): android.graphics.drawable.Drawable {
        val normal = forme(ctx, rayon, fond, bordure)
        val appuye = forme(ctx, rayon, if (fond == ORANGE) 0xFFE05F00.toInt() else 0xFF1B232D.toInt(), bordure)
        val etats = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), appuye)
            addState(intArrayOf(), normal)
        }
        return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), etats, null)
    }

    // ── textes ──────────────────────────────────────────────────────────
    fun etiquette(ctx: Context, texte: String, couleur: Int = TEXTE_3): TextView = TextView(ctx).apply {
        text = Tr.t(texte).uppercase()
        setTextColor(couleur)
        textSize = 10f
        letterSpacing = 0.12f
        typeface = sans(ctx, moyen = true)
        includeFontPadding = false
    }

    fun valeur(ctx: Context, texte: String, taille: Float = 15f, couleur: Int = TEXTE, mono: Boolean = true): TextView =
        TextView(ctx).apply {
            text = Tr.t(texte)
            setTextColor(couleur)
            textSize = taille
            typeface = if (mono) mono(ctx, gras = taille >= 18f) else sans(ctx, moyen = true)
            includeFontPadding = false
        }

    fun texte(ctx: Context, texte: String, taille: Float = 12f, couleur: Int = TEXTE_2): TextView =
        TextView(ctx).apply {
            text = Tr.t(texte)
            setTextColor(couleur)
            textSize = taille
            typeface = sans(ctx)
            includeFontPadding = false
            setLineSpacing(dp(ctx, 3f).toFloat(), 1f)
        }

    /** Pilule d'état : petite, mono, fond teinté. */
    fun pilule(ctx: Context, texte: String, teinte: Int): TextView = TextView(ctx).apply {
        text = Tr.t(texte).uppercase()
        setTextColor(teinte)
        textSize = 10f
        letterSpacing = 0.06f
        typeface = mono(ctx, gras = true)
        gravity = Gravity.CENTER
        setPadding(dp(ctx, 9f), dp(ctx, 4f), dp(ctx, 9f), dp(ctx, 4f))
        background = forme(ctx, 999f, (teinte and 0x00FFFFFF) or 0x1F000000, (teinte and 0x00FFFFFF) or 0x66000000)
        includeFontPadding = false
    }

    /** Petit point d'état lumineux. */
    fun point(ctx: Context, teinte: Int): View = View(ctx).apply {
        val taille = dp(ctx, 8f)
        layoutParams = LinearLayout.LayoutParams(taille, taille)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(teinte)
            setStroke(dp(ctx, 1f), (teinte and 0x00FFFFFF) or 0x66000000)
        }
    }

    // ── boutons ─────────────────────────────────────────────────────────
    fun bouton(ctx: Context, libelle: String, principal: Boolean = false, action: () -> Unit): TextView =
        TextView(ctx).apply {
            text = Tr.t(libelle)
            textSize = 12.5f
            typeface = sans(ctx, moyen = true)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 16f), dp(ctx, 11f), dp(ctx, 16f), dp(ctx, 11f))
            includeFontPadding = false
            setTextColor(if (principal) 0xFF0A0A0A.toInt() else TEXTE)
            background = surfaceCliquable(ctx, 10f, if (principal) ORANGE else 0xFF1A222C.toInt(), if (principal) null else 0xFF2A3542.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    /** Bouton secondaire mais accentué : contour et texte orange, fond neutre. */
    fun boutonAccent(ctx: Context, libelle: String, action: () -> Unit): TextView =
        bouton(ctx, libelle, false, action).apply {
            setTextColor(ORANGE)
            background = forme(ctx, 10f, 0xFF1A1409.toInt(), 0x99FF6A00.toInt())
        }

    fun boutonPleinLargeur(ctx: Context, libelle: String, principal: Boolean = false, action: () -> Unit): TextView {
        val b = bouton(ctx, libelle, principal, action)
        b.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return b
    }

    // ── conteneurs ──────────────────────────────────────────────────────
    fun colonne(ctx: Context, espace: Float = 0f): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        if (espace > 0f) setPadding(0, dp(ctx, espace), 0, 0)
    }

    fun ligne(ctx: Context, espace: Float = 0f): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (espace > 0f) setPadding(0, dp(ctx, espace), 0, 0)
    }

    fun separateur(ctx: Context): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1f))
            .apply { topMargin = dp(ctx, 12f); bottomMargin = dp(ctx, 12f) }
        setBackgroundColor(BORDURE)
    }

    fun espace(ctx: Context, hauteur: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(ctx, hauteur))
    }

    /** Enveloppe une carte avec ses marges et son fond. */
    fun carteBoite(ctx: Context, espaceBas: Float = 12f, contenu: LinearLayout): LinearLayout {
        val boite = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = carte(ctx)
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, espaceBas) }
        }
        boite.addView(contenu)
        return boite
    }

    /** Ligne « étiquette à gauche, valeur à droite ». */
    fun ligneCleValeur(ctx: Context, cle: String, valeur: String, teinteValeur: Int = TEXTE): LinearLayout {
        val l = ligne(ctx)
        l.addView(etiquette(ctx, cle), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        l.addView(valeur(ctx, valeur, 12.5f, teinteValeur))
        return l
    }

    fun ellipsize(t: TextView): TextView = t.apply { ellipsize = TextUtils.TruncateAt.END; maxLines = 1 }

    /**
     * Android 15 impose l'affichage bord à bord (targetSdk 35+) : sans ces marges, le contenu passe
     * SOUS la barre d'état (l'horloge s'imprimait sur un débit : « 10:23,84 TH/s ») et sous la barre de
     * navigation (boutons du bas inaccessibles). Le clavier compte aussi, pour le champ « Source ».
     */
    fun bordABord(v: android.view.View) {
        if (v is android.view.ViewGroup) v.clipToPadding = false
        v.setOnApplyWindowInsetsListener { vue, ins ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val barres = ins.getInsets(android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout())
                val clavier = ins.getInsets(android.view.WindowInsets.Type.ime())
                vue.setPadding(barres.left, barres.top, barres.right, maxOf(barres.bottom, clavier.bottom))
            } else {
                @Suppress("DEPRECATION")
                vue.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop,
                    ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
        v.requestApplyInsets()
    }
}

/**
 * Jauge de loterie en échelle logarithmique.
 *
 * Une échelle linéaire serait inutile : la meilleure share vaut 1/431 000 de la difficulté, donc la
 * barre resterait vide à jamais. En log, on voit la progression réelle vers le bloc — et le repère
 * indique où l'on en est.
 */
class JaugeLoterie(ctx: android.content.Context) : View(ctx) {

    /** 0 = aucune share, 1 = share égale à la difficulté réseau. */
    var fraction: Double = 0.0
        set(valeur) { field = valeur.coerceIn(0.0, 1.0); invalidate() }

    private val peintureFond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF }
    private val peintureTrace = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0DFFFFFF }
    private val peintureRempli = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 1f, 0f, Ui.ORANGE, Ui.ORANGE_PALE, android.graphics.Shader.TileMode.CLAMP
        )
    }
    private val peintureTete = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ORANGE_PALE }
    private val peintureHalo = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val h = height.toFloat()
        val rayon = h / 2f
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), h), rayon, rayon, peintureFond)

        // graduations : 1/1000, 1/100, 1/10 de la difficulté
        for (i in 1..9) {
            val x = width * i / 10f
            canvas.drawLine(x, h * 0.25f, x, h * 0.75f, peintureTrace)
        }

        val largeur = (width * fraction).toFloat().coerceAtLeast(if (fraction > 0) rayon else 0f)
        if (largeur <= 0f) return
        val zone = RectF(0f, 0f, largeur, h)
        peintureRempli.shader = android.graphics.LinearGradient(
            0f, 0f, largeur.coerceAtLeast(1f), 0f, Ui.ORANGE, Ui.ORANGE_PALE,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(zone, rayon, rayon, peintureRempli)

        // tête lumineuse
        peintureHalo.shader = android.graphics.RadialGradient(
            largeur, h / 2f, d * 10f,
            intArrayOf((Ui.ORANGE and 0x00FFFFFF) or 0xBB000000.toInt(), 0x00000000), null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(largeur, h / 2f, d * 10f, peintureHalo)
        canvas.drawCircle(largeur, h / 2f, rayon * 0.75f, peintureTete)
    }
}

/** Arc de charge : débit réel sur débit attendu, dessiné en anneau. */
class AnneauCharge(ctx: android.content.Context) : View(ctx) {

    var ratio: Double = 0.0
        set(valeur) { field = valeur.coerceIn(0.0, 1.0); invalidate() }

    /** true = la valeur vient de dernières mesures connues, pas d'une mesure fraîche. */
    var perime: Boolean = false
        set(valeur) {
            field = valeur
            avant.color = if (valeur) 0xFF6E7C89.toInt() else Ui.ORANGE
            invalidate()
        }

    private val fond = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x1FFFFFFF
    }
    private val avant = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Ui.ORANGE
    }

    /** Pourcentage écrit au centre : un anneau sans chiffre ne dit rien. */
    var libelle: String = ""

    private val peintureTexte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE9EFF5.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val epaisseur = d * 4f
        fond.strokeWidth = epaisseur
        avant.strokeWidth = epaisseur
        val marge = epaisseur
        val cote = minOf(width, height).toFloat() - marge
        val zone = RectF(marge, marge, marge + cote, marge + cote)
        canvas.drawArc(zone, 0f, 360f, false, fond)
        if (ratio > 0) {
            canvas.drawArc(zone, -90f, (360.0 * ratio).toFloat(), false, avant)
        }
        if (libelle.isNotEmpty()) {
            peintureTexte.textSize = d * 10f
            canvas.drawText(libelle, width / 2f, height / 2f + d * 3.5f, peintureTexte)
        }
    }
}
