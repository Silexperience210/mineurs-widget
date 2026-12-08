package com.silexperience.widgetmineurs

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.widget.RemoteViews
import org.json.JSONObject

/** Widget 2 × 2 : une tuile par machine (débit, shares, température, courbe) + total en tête. */
class MinersWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH = "com.silexperience.widgetmineurs.REFRESH"
        private val ORDRE = listOf("s19pro", "s19_88", "nerdqaxe", "bitaxe")

        private fun idDot(i: Int) = when (i) {
            1 -> R.id.t1_dot; 2 -> R.id.t2_dot; 3 -> R.id.t3_dot; else -> R.id.t4_dot
        }
        private fun idNom(i: Int) = when (i) {
            1 -> R.id.t1_name; 2 -> R.id.t2_name; 3 -> R.id.t3_name; else -> R.id.t4_name
        }
        private fun idBig(i: Int) = when (i) {
            1 -> R.id.t1_big; 2 -> R.id.t2_big; 3 -> R.id.t3_big; else -> R.id.t4_big
        }
        private fun idMeta(i: Int) = when (i) {
            1 -> R.id.t1_meta; 2 -> R.id.t2_meta; 3 -> R.id.t3_meta; else -> R.id.t4_meta
        }
        private fun idSpark(i: Int) = when (i) {
            1 -> R.id.t1_spark; 2 -> R.id.t2_spark; 3 -> R.id.t3_spark; else -> R.id.t4_spark
        }
        private fun idBest(i: Int) = when (i) {
            1 -> R.id.t1_best; 2 -> R.id.t2_best; 3 -> R.id.t3_best; else -> R.id.t4_best
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val cache = MinersApi.cached(ctx)
        for (id in ids) dessiner(ctx, mgr, id, cache, horsLigne = cache == null)
        rafraichir(ctx, ids)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, MinersWidget::class.java))
            rafraichir(ctx, ids)
        }
    }

    /** Aller-retour réseau hors du fil principal, puis redessin des widgets. */
    private fun rafraichir(ctx: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val attente = goAsync()
        val mgr = AppWidgetManager.getInstance(ctx)
        Thread {
            try {
                val json = MinersApi.fetch(ctx)
                if (json != null) MinersApi.cache(ctx, json)
                val aAfficher = json ?: MinersApi.cached(ctx)
                for (id in ids) dessiner(ctx, mgr, id, aAfficher, horsLigne = json == null)
            } finally {
                attente.finish()
            }
        }.start()
    }

    private fun dessiner(
        ctx: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        json: JSONObject?,
        horsLigne: Boolean
    ) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_miners)

        if (json == null) {
            v.setTextViewText(R.id.total_ths, "—")
            v.setTextViewText(R.id.online_txt, "hors réseau")
            v.setTextViewText(R.id.maj_txt, "")
            v.setTextViewText(R.id.foot_txt, "Ouvrir l'app : adresse de l'agrégateur")
            for (i in 1..4) {
                v.setTextViewText(idNom(i), "—")
                v.setTextViewText(idBig(i), "—")
                v.setTextViewText(idMeta(i), "")
                v.setTextViewText(idBest(i), "—")
                v.setImageViewResource(idDot(i), R.drawable.dot_idle)
                v.setImageViewBitmap(idSpark(i), sparkline(ctx, emptyList(), false))
            }
        } else {
            val total = json.optDouble("total_ths", 0.0)
            val genere = json.optLong("genere", 0L)
            val age = (System.currentTimeMillis() / 1000L) - genere

            v.setTextViewText(R.id.total_ths, MinersApi.deux(total))
            v.setTextViewText(R.id.online_txt, "${json.optInt("en_ligne")}/${json.optInt("parc")} en ligne")
            v.setTextViewText(R.id.maj_txt, if (age >= 0) MinersApi.age(age) else "")

            val mineurs = HashMap<String, JSONObject>()
            val arr = json.optJSONArray("mineurs")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                mineurs[o.optString("id")] = o
            }
            val historique = json.optJSONObject("historique")

            var meilleure = 0.0
            var watts = 0.0
            for ((index, mid) in ORDRE.withIndex()) {
                val rang = index + 1
                val m = mineurs[mid]
                if (m == null) {
                    v.setTextViewText(idNom(rang), mid.uppercase())
                    v.setTextViewText(idBig(rang), "—")
                    v.setTextViewText(idMeta(rang), "absent")
                    v.setTextViewText(idBest(rang), "—")
                    v.setImageViewResource(idDot(rang), R.drawable.dot_idle)
                    v.setImageViewBitmap(idSpark(rang), sparkline(ctx, emptyList(), false))
                    continue
                }
                val machineEnLigne = m.optBoolean("online", false)
                val ths = m.optDouble("ths", 0.0)
                val best = m.optDouble("best_session", 0.0)
                if (best > meilleure) meilleure = best
                watts += m.optDouble("watts", 0.0)

                v.setTextViewText(idNom(rang), m.optString("nom", mid).uppercase())
                val muetDepuis = m.optInt("vu_s", 0)
                if (!machineEnLigne && ths > 0.0) {
                    // machine muette : dernières valeurs connues, grisées + âge du silence
                    v.setTextViewText(idBig(rang), MinersApi.deux(ths))
                    v.setInt(idBig(rang), "setTextColor", Color.parseColor("#7A8A97"))
                    v.setTextViewText(idMeta(rang), "muet depuis " + silence(muetDepuis))
                } else {
                    v.setTextViewText(idBig(rang), if (machineEnLigne) MinersApi.deux(ths) else "—")
                    v.setInt(idBig(rang), "setTextColor", Color.parseColor("#E7EDF3"))
                    v.setTextViewText(idMeta(rang), meta(m, machineEnLigne))
                }
                v.setImageViewResource(
                    idDot(rang),
                    when {
                        !machineEnLigne -> R.drawable.dot_warn
                        ths <= 0.0 -> R.drawable.dot_warn
                        else -> R.drawable.dot_ok
                    }
                )
                // meilleure difficulté de la SESSION de cette machine (solo : c'est le ticket)
                v.setTextViewText(idBest(rang), if (best > 0) MinersApi.diff(best) else "—")
                v.setInt(
                    idBest(rang), "setTextColor",
                    Color.parseColor(if (best >= 1e9) "#FF6A00" else "#8A97A6")
                )

                val serie = ArrayList<Double>()
                historique?.optJSONArray(mid)?.let { h ->
                    for (k in 0 until h.length()) serie.add(h.optDouble(k, 0.0))
                }
                v.setImageViewBitmap(idSpark(rang), sparkline(ctx, serie, machineEnLigne && ths > 0.0))
            }

            val pied = StringBuilder()
            if (horsLigne) pied.append("API injoignable · ")
            pied.append("best ${MinersApi.diff(meilleure)}")
            if (watts > 0) pied.append(" · ${MinersApi.entier(watts)} W (AxeOS)")
            v.setTextViewText(R.id.foot_txt, pied.toString())
        }

        // clic sur le widget → application ; bouton ↻ → rafraîchissement immédiat
        val ouvrir = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, DetailActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.total_ths, ouvrir)
        v.setOnClickPendingIntent(R.id.online_txt, ouvrir)

        val refresh = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, MinersWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.btn_refresh, refresh)

        mgr.apply {
            updateAppWidget(widgetId, v)
        }
    }

    private fun silence(secondes: Int): String = when {
        secondes < 90 -> "${secondes}s"
        secondes < 5400 -> "${secondes / 60} min"
        secondes < 172800 -> "${secondes / 3600} h"
        else -> "${secondes / 86400} j"
    }

    private fun meta(m: JSONObject, online: Boolean): String {
        if (!online) return "injoignable · " + m.optString("ip", "")
        val p = mutableListOf<String>()
        p.add("${m.optInt("acc")} acc")
        val rej = m.optInt("rej", 0)
        p.add(if (rej == 0) "0 rej" else "$rej rej")
        val t = m.optDouble("temp_c", 0.0)
        if (t > 0) p.add("${MinersApi.entier(t)} °C")
        val w = m.optDouble("watts", 0.0)
        if (w > 0) p.add("${MinersApi.entier(w)} W")
        return p.joinToString(" · ")
    }

    /** Mini-courbe réelle du débit (historique de l'agrégateur). Trait pointillé si pas de données. */
    private fun sparkline(ctx: Context, serie: List<Double>, trace: Boolean): Bitmap {
        val densite = ctx.resources.displayMetrics.density
        val w = (densite * 110f).toInt().coerceAtLeast(200)
        val h = (densite * 20f).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (!trace || serie.size < 2) {
            val plat = Paint().apply {
                color = Color.parseColor("#3A5C6875")
                strokeWidth = 3f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
            }
            c.drawLine(0f, h / 2f, w.toFloat(), h / 2f, plat)
            return bmp
        }
        var mini = Double.MAX_VALUE
        var maxi = -Double.MAX_VALUE
        for (v in serie) {
            if (v < mini) mini = v
            if (v > maxi) maxi = v
        }
        val etendue = if (maxi - mini > 0.05) maxi - mini else 1.0
        val p = Paint().apply {
            color = Color.parseColor("#FF6A00")
            strokeWidth = 4f
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        val chemin = Path()
        serie.forEachIndexed { i, v ->
            val x = 2f + i * (w - 4f) / (serie.size - 1).toFloat()
            val y = (h - 6f) - ((v - mini) / etendue * (h - 12f)).toFloat()
            if (i == 0) chemin.moveTo(x, y) else chemin.lineTo(x, y)
        }
        c.drawPath(chemin, p)
        return bmp
    }
}
