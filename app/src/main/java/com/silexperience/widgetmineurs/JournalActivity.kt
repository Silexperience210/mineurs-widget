package com.silexperience.widgetmineurs

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Journal en direct, façon terminal : les événements RÉELS détectés par l'agrégateur entre deux
 * relevés (shares, rejets, records, pool mort/vivant, silences, redémarrages). Rien n'est simulé :
 * sans agrégateur, l'écran le dit au lieu d'inventer un flux.
 * Effets : frappe machine à écrire des nouvelles lignes, curseur, glitch bref de l'en-tête — seulement
 * sur un événement d'alerte (record, pool, silence, redémarrage, rejet).
 */
class JournalActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var texte: TextView
    private lateinit var defile: ScrollView
    private lateinit var entete: TextView
    private lateinit var etat: TextView
    private val contenu = SpannableStringBuilder()
    private val aEcrire = ArrayDeque<Pair<String, Int>>()
    private var depuis = 0.0
    private var vivant = false
    private var curseur = true
    private val heure = SimpleDateFormat("HH:mm:ss", Tr.locale())

    private val releve = object : Runnable {
        override fun run() {
            if (!vivant) return
            charger()
            handler.postDelayed(this, 5_000)
        }
    }

    private val frappe = object : Runnable {
        override fun run() {
            if (!vivant) return
            ecrireUnPeu()
            handler.postDelayed(this, 16)
        }
    }

    private val clignote = object : Runnable {
        override fun run() {
            if (!vivant) return
            curseur = !curseur
            afficher()
            handler.postDelayed(this, 530)
        }
    }

    override fun onCreate(etatSauve: Bundle?) {
        super.onCreate(etatSauve)
        val noir = 0xFF000000.toInt()
        val racine = Ui.colonne(this).apply {
            setBackgroundColor(noir)
            setPadding(Ui.dp(this@JournalActivity, 16f), Ui.dp(this@JournalActivity, 18f),
                Ui.dp(this@JournalActivity, 16f), Ui.dp(this@JournalActivity, 12f))
        }
        entete = TextView(this).apply {
            text = Tr.t("JOURNAL · EN DIRECT")
            typeface = Typeface.MONOSPACE
            textSize = 13f
            letterSpacing = 0.18f
            setTextColor(Ui.ORANGE)
        }
        racine.addView(entete)
        etat = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 10.5f; setTextColor(Ui.TEXTE_3)
            text = Tr.t("connexion à l'agrégateur…")
        }
        racine.addView(etat, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@JournalActivity, 4f); bottomMargin = Ui.dp(this@JournalActivity, 12f) })
        // en-têtes de colonnes, alignés sur le format des lignes de shares
        racine.addView(TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 9.5f; letterSpacing = 0.04f; setTextColor(Ui.TEXTE_3)
            text = Tr.t("HEURE").padEnd(10) + Tr.t("MACHINE").padEnd(17) + Tr.t("SHARES").padStart(4) + "      " + Tr.t("DÉBIT")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = Ui.dp(this@JournalActivity, 6f) })
        texte = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setLineSpacing(0f, 1.3f)
            setPadding(0, 0, 0, Ui.dp(this@JournalActivity, 24f))
            setTextColor(Ui.TEXTE_2)
            setTextIsSelectable(true)
        }
        defile = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(texte)
        }
        racine.addView(defile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(racine)
        Ui.bordABord(racine)
        window.statusBarColor = noir
    }

    override fun onResume() {
        super.onResume()
        vivant = true
        handler.post(releve); handler.post(frappe); handler.post(clignote)
    }

    override fun onPause() {
        vivant = false
        handler.removeCallbacks(releve); handler.removeCallbacks(frappe); handler.removeCallbacks(clignote)
        super.onPause()
    }

    private fun charger() {
        val base = MinersApi.url(this)
        if (base.isBlank()) {
            etat.text = Tr.t("le journal vient de l'agrégateur — aucun agrégateur déclaré")
            return
        }
        val url = base.substringBefore("/miners.json").trimEnd('/') + "/evenements.json?depuis=$depuis"
        Thread {
            val d = try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 6000
                JSONObject(c.inputStream.bufferedReader().use { it.readText() }).also { c.disconnect() }
            } catch (e: Exception) { null }
            handler.post { recevoir(d) }
        }.start()
    }

    private fun recevoir(d: JSONObject?) {
        if (d == null) { etat.text = Tr.t("agrégateur injoignable"); return }
        etat.text = Tr.t("relevé toutes les 20 s · ") + heure.format(Date())
        val arr = d.optJSONArray("evenements") ?: return
        var alerte = false
        // premier chargement : l'historique s'affiche d'un bloc, seules les nouveautés sont « frappées »
        val premier = depuis == 0.0
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            depuis = maxOf(depuis, e.optDouble("ts"))
            val type = e.optString("type")
            val couleur = when (type) {
                "shares" -> Ui.TEXTE_2
                "rejet" -> 0xFFFF453A.toInt()
                "record" -> Ui.ORANGE
                "retour" -> Ui.VERT
                else -> Ui.AMBRE                                   // pool, muet, redémarrage
            }
            if (type != "shares" && type != "retour") alerte = true
            val h = heure.format(Date((e.optDouble("ts") * 1000).toLong()))
            val nom = e.optString("nom").uppercase().take(16).padEnd(16)
            val segments: List<Pair<String, Int>> = if (type == "shares" && e.has("acc")) {
                // colonnes : heure │ machine │ +shares (à droite) │ rejets │ débit (décimales alignées)
                val acc = "+" + e.optInt("acc").toString().padStart(3)
                val rej = e.optInt("rej")
                listOf(
                    "$h  " to Ui.TEXTE_3,
                    "$nom " to Ui.TEXTE_2,
                    acc to Ui.VERT,
                    (if (rej > 0) "  ✕$rej" else "    ") to 0xFFFF453A.toInt(),
                    "  " + String.format(Tr.locale(), "%6.2f", e.optDouble("ths")) + " TH/s\n" to Ui.TEXTE_3)
            } else listOf("$h  " to Ui.TEXTE_3, "$nom " to Ui.TEXTE_2, Tr.t(e.optString("texte")) + "\n" to couleur)
            if (premier) segments.forEach { ajouter(it.first, it.second) } else segments.forEach { aEcrire.addLast(it) }
        }
        if (premier) afficher()
        if (alerte && !premier) glitch()
    }

    private fun ajouter(ligne: String, couleur: Int) {
        val debut = contenu.length
        contenu.append(ligne)
        contenu.setSpan(ForegroundColorSpan(couleur), debut, contenu.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // 300 lignes au plus (on ne coupe qu'à une fin de ligne)
        while (contenu.count { it == '\n' } > 300) {
            val fin = contenu.indexOf('\n')
            contenu.delete(0, fin + 1)
        }
    }

    /** Machine à écrire : quelques caractères par image, la ligne garde sa couleur. */
    private var enCours: Pair<String, Int>? = null
    private var position = 0
    private fun ecrireUnPeu() {
        val ligne = enCours ?: aEcrire.removeFirstOrNull()?.also { enCours = it; position = 0 } ?: return
        val pas = if (aEcrire.size > 6) ligne.first.length else 3          // rattrape si ça s'accumule
        val fin = minOf(ligne.first.length, position + pas)
        val debut = contenu.length
        contenu.append(ligne.first, position, fin)
        contenu.setSpan(ForegroundColorSpan(ligne.second), debut, contenu.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        position = fin
        if (position >= ligne.first.length) enCours = null
        afficher()
    }

    private fun afficher() {
        val vue = SpannableStringBuilder(contenu)
        // invite permanente : le curseur clignote toujours, même quand rien n'arrive
        if (vue.isNotEmpty() && vue[vue.length - 1] != '\n') vue.append("\n")
        val d = vue.length
        vue.append("› " + if (curseur) "█" else " ")
        vue.setSpan(ForegroundColorSpan(Ui.ORANGE), d, vue.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val enBas = !defile.canScrollVertically(1)
        texte.text = vue
        if (enBas || aEcrire.isNotEmpty()) defile.postDelayed({ defile.fullScroll(ScrollView.FOCUS_DOWN) }, 30)
    }

    /** Glitch bref de l'en-tête : décalages et caractères brouillés pendant ~400 ms, puis net. */
    private fun glitch() {
        val propre = Tr.t("JOURNAL · EN DIRECT")
        val signes = "▓▒░#%&@$01"
        for (k in 0 until 8) {
            handler.postDelayed({
                entete.translationX = ((k % 3) - 1) * Ui.dp(this, 2f).toFloat()
                entete.text = propre.map { if (Math.random() < 0.25) signes.random() else it }.joinToString("")
                entete.setTextColor(if (k % 2 == 0) 0xFFFF453A.toInt() else Ui.ORANGE)
            }, k * 50L)
        }
        handler.postDelayed({ entete.translationX = 0f; entete.text = propre; entete.setTextColor(Ui.ORANGE) }, 420L)
        Evenement.vibrer(this, longue = false)
    }
}
