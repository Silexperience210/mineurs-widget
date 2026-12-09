package com.silexperience.widgetmineurs

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * Fond d'écran animé : le trou noir de l'app (même shader relativiste), piloté par le parc.
 * Rotation ∝ débit réel, éclat ∝ charge du parc ; lu dans le cache du dernier relevé (aucun réseau ici).
 * Économie : 20 images/s, et RIEN quand le fond n'est pas visible (appli plein écran, écran éteint).
 * Android < 13 ou shader refusé : image fixe sombre plutôt qu'un service qui plante.
 */
class FondAnime : WallpaperService() {

    override fun onCreateEngine(): Engine = Moteur()

    inner class Moteur : Engine() {
        private val main = Handler(Looper.getMainLooper())
        private val shader: RuntimeShader? = if (Build.VERSION.SDK_INT >= 33) {
            try { RuntimeShader(HorizonView.AGSL) } catch (e: Throwable) { null }
        } else null
        private val peinture = Paint()
        private var noeud: android.graphics.RenderNode? = null
        private var visible = false
        private val debut = SystemClock.elapsedRealtime()
        private var vitesse = 0.6f
        private var eclat = 1f
        private var derniereLecture = 0L

        private val image = object : Runnable {
            override fun run() {
                if (!visible) return
                dessiner()
                main.postDelayed(this, 50L)          // 20 images/s
            }
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            main.removeCallbacks(image)
            if (v) main.post(image)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            main.removeCallbacks(image)
            super.onSurfaceDestroyed(holder)
        }

        private fun lireParc() {
            val maintenant = SystemClock.elapsedRealtime()
            if (maintenant - derniereLecture < 30_000L && derniereLecture > 0) return
            derniereLecture = maintenant
            val json = MinersApi.cached(this@FondAnime) ?: return
            val ths = json.optDouble("total_ths", 0.0)
            val parc = json.optInt("parc", 0); val enLigne = json.optInt("en_ligne", 0)
            vitesse = if (enLigne == 0) 0.08f else (0.35 + 0.9 * (ths / (ths + 20.0))).toFloat()
            eclat = MinersApi.chargeParc(json.optJSONArray("mineurs"), parc, enLigne).coerceIn(0.15, 1.0).toFloat()
        }

        private fun dessiner() {
            val holder = surfaceHolder
            val c = try {
                if (Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()
            } catch (e: Exception) { null } ?: return
            try {
                lireParc()
                val w = c.width.toFloat(); val h = c.height.toFloat()
                val s = shader
                if (s != null && Build.VERSION.SDK_INT >= 33) {
                    val t = (SystemClock.elapsedRealtime() - debut) / 1000f
                    // le shader est cadré sur la hauteur : on lui donne un cadre carré centré
                    // (largeur d'écran) pour que le trou noir garde sa taille en portrait
                    val e = HorizonView.ECHELLE
                    s.setFloatUniform("res", w / e, w * 1.15f / e)
                    s.setFloatUniform("t", t)
                    s.setFloatUniform("vitesse", vitesse)
                    s.setFloatUniform("eclat", eclat)
                    s.setFloatUniform("onde", 0f)
                    s.setFloatUniform("cy", (h * 0.46f) / (w * 1.15f))
                    s.setFloatUniform("el", 0.10f + 0.02f * kotlin.math.sin(t * 0.07f))
                    peinture.shader = s
                    c.drawColor(0xFF000000.toInt())
                    // demi-résolution : couche GPU agrandie (¼ des pixels calculés)
                    val n = noeud ?: android.graphics.RenderNode("fond").also { noeud = it }
                    n.setPosition(0, 0, (w / e).toInt(), (h / e).toInt())
                    n.pivotX = 0f; n.pivotY = 0f; n.scaleX = e; n.scaleY = e
                    n.setUseCompositingLayer(true, null)
                    val rc = n.beginRecording()
                    rc.drawRect(0f, 0f, w / e, h / e, peinture)
                    n.endRecording()
                    c.drawRenderNode(n)
                } else {
                    c.drawColor(0xFF020304.toInt())
                }
            } finally {
                holder.unlockCanvasAndPost(c)
            }
        }
    }
}
