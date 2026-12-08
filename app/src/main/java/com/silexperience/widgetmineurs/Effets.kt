package com.silexperience.widgetmineurs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/**
 * Les effets visuels du widget, dessinés en bitmap.
 *
 * Contrainte de fond : un widget d'écran d'accueil (RemoteViews) n'anime rien et ne sait dessiner
 * que des images. Tout ce qui « brille » ici est donc rendu dans un Bitmap, avec des dégradés et
 * des passes de flou simulé (traits larges et translucides empilés).
 */
object Effets {

    private const val ORANGE = 0xFFFF6A00.toInt()
    private const val ORANGE_CLAIR = 0xFFFFB27A.toInt()

    /**
     * Courbe de débit : grille discrète, aire remplie en dégradé, trait lumineux et tête brillante.
     * `allumee = false` → simple ligne pointillée (aucune donnée à montrer).
     */
    fun courbe(ctx: Context, serie: List<Double>, allumee: Boolean, accent: Int = ORANGE): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = (d * 112f).toInt().coerceAtLeast(240)
        val h = (d * 26f).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // grille : deux horizontales très sourdes, pour la profondeur
        val grille = Paint().apply {
            color = 0x14FFFFFF
            strokeWidth = 1f
            isAntiAlias = true
        }
        c.drawLine(0f, h * 0.34f, w.toFloat(), h * 0.34f, grille)
        c.drawLine(0f, h * 0.68f, w.toFloat(), h * 0.68f, grille)

        if (!allumee || serie.size < 2) {
            val plat = Paint().apply {
                color = 0x3A5C6875
                strokeWidth = 3f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
                isAntiAlias = true
            }
            c.drawLine(0f, h / 2f, w.toFloat(), h / 2f, plat)
            return bmp
        }

        var mini = Double.MAX_VALUE
        var maxi = -Double.MAX_VALUE
        for (v in serie) { if (v < mini) mini = v; if (v > maxi) maxi = v }
        val etendue = if (maxi - mini > 0.05) maxi - mini else 1.0
        val marge = h * 0.16f
        val pts = serie.mapIndexed { i, v ->
            val x = 2f + i * (w - 16f) / (serie.size - 1).toFloat()
            val y = (h - marge) - ((v - mini) / etendue * (h - 2 * marge)).toFloat()
            x to y
        }

        // 1) aire remplie, dégradé vers le transparent
        val aire = Path().apply {
            moveTo(pts.first().first, h.toFloat())
            pts.forEach { (x, y) -> lineTo(x, y) }
            lineTo(pts.last().first, h.toFloat())
            close()
        }
        val peintureAire = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf((accent and 0x00FFFFFF) or 0x66000000.toInt(), 0x00000000),
                null, Shader.TileMode.CLAMP
            )
            isAntiAlias = true
        }
        c.drawPath(aire, peintureAire)

        // 2) tracé, en trois passes : halo large, halo moyen, trait net
        val trait = Path().apply {
            moveTo(pts.first().first, pts.first().second)
            pts.drop(1).forEach { (x, y) -> lineTo(x, y) }
        }
        val passes = listOf(
            10f to ((accent and 0x00FFFFFF) or 0x22000000.toInt()),
            5f to ((accent and 0x00FFFFFF) or 0x55000000.toInt()),
            2.2f to accent
        )
        for ((epaisseur, couleur) in passes) {
            c.drawPath(trait, Paint().apply {
                color = couleur
                strokeWidth = epaisseur
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                isAntiAlias = true
            })
        }

        // 3) tête lumineuse : point net + halo radial
        val (tx, ty) = pts.last()
        val halo = Paint().apply {
            shader = RadialGradient(
                tx, ty, d * 9f,
                intArrayOf((accent and 0x00FFFFFF) or 0xBB000000.toInt(), 0x00000000),
                null, Shader.TileMode.CLAMP
            )
            isAntiAlias = true
        }
        c.drawCircle(tx, ty, d * 9f, halo)
        c.drawCircle(tx, ty, d * 2.1f, Paint().apply { color = ORANGE_CLAIR; isAntiAlias = true })
        return bmp
    }

    /** Voyant d'état : pastille avec halo (vert = mine, orange = muet, gris = inconnu). */
    fun voyant(ctx: Context, teinte: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val taille = (d * 14f).toInt().coerceAtLeast(28)
        val bmp = Bitmap.createBitmap(taille, taille, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = taille / 2f
        val rayon = taille * 0.22f
        if (teinte != 0) {
            val halo = Paint().apply {
                shader = RadialGradient(
                    cx, cx, taille / 2f,
                    intArrayOf((teinte and 0x00FFFFFF) or 0x99000000.toInt(), 0x00000000),
                    null, Shader.TileMode.CLAMP
                )
                isAntiAlias = true
            }
            c.drawCircle(cx, cx, taille / 2f, halo)
        }
        val base = if (teinte == 0) 0xFF3A4550.toInt() else teinte
        c.drawCircle(cx, cx, rayon, Paint().apply { color = base; isAntiAlias = true })
        // reflet en haut à gauche
        c.drawCircle(cx - rayon * 0.3f, cx - rayon * 0.35f, rayon * 0.34f, Paint().apply {
            color = 0x66FFFFFF; isAntiAlias = true
        })
        return bmp
    }

    /**
     * Barre de charge du parc : part du débit réel sur le débit attendu (quand les firmwares
     * l'annoncent), avec un halo orange sur la partie remplie.
     */
    fun barreParc(ctx: Context, ratio: Double): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = (d * 300f).toInt().coerceAtLeast(300)
        val h = (d * 7f).toInt().coerceAtLeast(14)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = h / 2f

        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r,
            Paint().apply { color = 0x1AFFFFFF; isAntiAlias = true })

        val part = ratio.coerceIn(0.0, 1.0).toFloat()
        if (part <= 0.001f) return bmp
        val largeur = (w * part).coerceAtLeast(h.toFloat())
        val zone = RectF(0f, 0f, largeur, h.toFloat())

        // halo diffus autour de la barre
        c.drawRoundRect(zone, r, r, Paint().apply {
            color = 0x33FF6A00
            maskFilter = android.graphics.BlurMaskFilter(d * 3f, android.graphics.BlurMaskFilter.Blur.NORMAL)
            isAntiAlias = true
        })
        c.drawRoundRect(zone, r, r, Paint().apply {
            shader = LinearGradient(0f, 0f, largeur, 0f,
                intArrayOf(0xFFFF6A00.toInt(), 0xFFFFB27A.toInt()), null, Shader.TileMode.CLAMP)
            isAntiAlias = true
        })
        return bmp
    }
}
