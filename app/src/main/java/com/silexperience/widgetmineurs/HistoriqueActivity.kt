package com.silexperience.widgetmineurs

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Historique 24 h / 7 jours, servi par l'agrégateur (SQLite, une mesure par minute et par machine).
 * Les trous restent des trous : une machine muette n'est pas tracée à zéro, elle est absente — c'est
 * la seule façon de distinguer « elle minait moins » de « on ne l'entendait plus ».
 */
class HistoriqueActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var corps: LinearLayout
    private lateinit var sousTitre: TextView
    private var periode = "24h"

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        periode = intent.getStringExtra("periode") ?: "24h"
        val racine = Ui.colonne(this).apply {
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@HistoriqueActivity, 18f), Ui.dp(this@HistoriqueActivity, 32f),
                Ui.dp(this@HistoriqueActivity, 18f), Ui.dp(this@HistoriqueActivity, 24f))
        }
        racine.addView(Ui.etiquette(this, "Historique"))
        racine.addView(Ui.valeur(this, "Débit du parc", 24f, Ui.TEXTE, mono = false))
        sousTitre = Ui.texte(this, "…", 11f, Ui.TEXTE_3)
        racine.addView(sousTitre)

        val choix = Ui.ligne(this)
        choix.setPadding(0, Ui.dp(this, 14f), 0, Ui.dp(this, 14f))
        for ((cle, libelle) in listOf("6h" to "6 h", "24h" to "24 h", "7j" to "7 jours")) {
            choix.addView(Ui.bouton(this, libelle, principal = cle == periode) { periode = cle; recreate2() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = Ui.dp(this@HistoriqueActivity, 6f) })
        }
        racine.addView(choix)
        corps = Ui.colonne(this)
        racine.addView(corps)
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.FOND); addView(racine) })
        Ui.bordABord((findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0))
        window.decorView.post { Tr.arbre(window.decorView) }
        charger()
    }

    private fun recreate2() {
        intent.putExtra("periode", periode)
        recreate()
    }

    private fun charger() {
        val base = MinersApi.url(this)
        if (base.isBlank()) {
            corps.addView(Ui.carteBoite(this, contenu = Ui.colonne(this).apply {
                addView(Ui.texte(this@HistoriqueActivity, "L'historique long vient de l'agrégateur.", 13f, Ui.TEXTE))
                addView(Ui.texte(this@HistoriqueActivity,
                    "En découverte directe, le téléphone ne garde que ce qu'il a vu (30 dernières mesures). " +
                        "Déclare l'adresse d'un agrégateur sur le tableau de bord pour 7 jours d'historique.",
                    11.5f, Ui.TEXTE_3))
            }))
            sousTitre.text = Tr.t("aucun agrégateur déclaré")
            return
        }
        val url = base.substringBefore("/miners.json").trimEnd('/') + "/historique.json?periode=$periode&points=144"
        Thread {
            val d = try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 8000
                JSONObject(c.inputStream.bufferedReader().use { it.readText() }).also { c.disconnect() }
            } catch (e: Exception) { null }
            handler.post { afficher(d) }
        }.start()
    }

    private fun afficher(d: JSONObject?) {
        window.decorView.post { Tr.arbre(window.decorView) }
        corps.removeAllViews()
        if (d == null) {
            sousTitre.text = Tr.t("agrégateur injoignable")
            return
        }
        val total = serie(d.optJSONArray("total"))
        val valeurs = total.mapNotNull { it }
        sousTitre.text = if (valeurs.isEmpty()) Tr.t("pas encore de mesures sur cette période")
        else Tr.t("moyenne") + " " + MinersApi.deux(valeurs.average()) + " TH/s · " +
            Tr.t("min") + " " + MinersApi.deux(valeurs.min()) + " · " + Tr.t("max") + " " + MinersApi.deux(valeurs.max()) +
            " · " + Tr.t("couverture") + " " + (100 * valeurs.size / maxOf(1, total.size - maxOf(0, total.indexOfFirst { it != null }))) + " %" +
            (d.optJSONArray("total")?.let { arr ->
                val i = total.indexOfFirst { it != null }
                if (i > 0) " · " + Tr.t("historique depuis") + " " +
                    java.text.SimpleDateFormat("HH:mm", Tr.locale()).format(java.util.Date(arr.optJSONArray(i).optLong(0) * 1000))
                else ""
            } ?: "")

        corps.addView(Ui.carteBoite(this, contenu = Ui.colonne(this).apply {
            addView(Ui.etiquette(this@HistoriqueActivity, "Total du parc"))
            addView(Graphe(this@HistoriqueActivity, total, Ui.ORANGE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@HistoriqueActivity, 150f))
                    .apply { topMargin = Ui.dp(this@HistoriqueActivity, 10f) }
            })
        }))

        val noms = HashMap<String, String>()
        MinersApi.cached(this)?.optJSONArray("mineurs")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { noms[it.optString("id")] = it.optString("nom") }
        }
        val series = d.optJSONObject("series") ?: return
        val cles = series.keys()
        while (cles.hasNext()) {
            val id = cles.next()
            val s = serie(series.optJSONArray(id))
            val v = s.mapNotNull { it }
            // avant la première mesure, il n'y a pas « silence » mais absence d'historique
            val premiere = s.indexOfFirst { it != null }
            val trous = if (premiere < 0) 0 else s.drop(premiere).count { it == null }
            val couverte = if (premiere < 0) 0 else s.size - premiere
            corps.addView(Ui.carteBoite(this, contenu = Ui.colonne(this).apply {
                val tete = Ui.ligne(this@HistoriqueActivity)
                tete.addView(Ui.valeur(this@HistoriqueActivity, (noms[id] ?: id).uppercase(), 12.5f, Ui.TEXTE, mono = false),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                tete.addView(Ui.pilule(this@HistoriqueActivity,
                    if (v.isEmpty()) "—" else MinersApi.deux(v.average()) + " TH/s", Ui.TEXTE_2))
                addView(tete)
                if (trous > 0 && v.isNotEmpty()) addView(Ui.texte(this@HistoriqueActivity,
                    Tr.t("silences") + (if (Tr.anglais()) ": " else " : ") + (100 * trous / maxOf(1, couverte)) + " % " +
                        Tr.t("de la période"), 10.5f, Ui.AMBRE))
                addView(Graphe(this@HistoriqueActivity, s, Ui.ORANGE_PALE).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@HistoriqueActivity, 70f))
                        .apply { topMargin = Ui.dp(this@HistoriqueActivity, 8f) }
                })
            }))
        }
    }

    private fun serie(arr: org.json.JSONArray?): List<Double?> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val p = arr.optJSONArray(i)
            if (p == null || p.isNull(1)) null else p.optDouble(1)
        }
    }

    /** Courbe avec trous : une valeur nulle coupe le tracé au lieu de tomber à zéro. */
    private class Graphe(ctx: Context, val serie: List<Double?>, val teinte: Int) : View(ctx) {
        private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = resources.displayMetrics.density * 2f
            strokeJoin = Paint.Join.ROUND; color = teinte
        }
        private val grille = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x14FFFFFF; strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(6f, 8f), 0f)
        }
        private val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8290A0.toInt(); typeface = Typeface.MONOSPACE
            textSize = resources.displayMetrics.density * 9f
        }

        override fun onDraw(c: Canvas) {
            val v = serie.mapNotNull { it }
            if (v.isEmpty() || serie.size < 2) {
                c.drawLine(0f, height / 2f, width.toFloat(), height / 2f, grille); return
            }
            val maxi = (v.maxOrNull() ?: 1.0) * 1.08
            val h = height.toFloat(); val w = width.toFloat()
            for (k in 1..3) c.drawLine(0f, h * k / 4f, w, h * k / 4f, grille)
            c.drawText(MinersApi.deux(maxi), 4f, texte.textSize + 2f, texte)
            var chemin = Path(); var ouvert = false
            val aire = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, 0f, h, (teinte and 0x00FFFFFF) or 0x55000000, 0, Shader.TileMode.CLAMP)
            }
            var debutX = 0f; var dernierX = 0f
            fun fermer() {
                if (!ouvert) return
                c.drawPath(chemin, trait)
                val a = Path(chemin); a.lineTo(dernierX, h); a.lineTo(debutX, h); a.close(); c.drawPath(a, aire)
                chemin = Path(); ouvert = false
            }
            serie.forEachIndexed { i, x ->
                val px = w * i / (serie.size - 1)
                if (x == null) { fermer(); return@forEachIndexed }
                val py = h - (x / maxi * h).toFloat()
                if (!ouvert) { chemin.moveTo(px, py); debutX = px; ouvert = true } else chemin.lineTo(px, py)
                dernierX = px
            }
            fermer()
        }
    }
}
