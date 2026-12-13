package com.silexperience.widgetmineurs

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Calendar

/**
 * Écran « Découpes » : la réponse à « pourquoi le parc retombe muet ? ».
 *
 * Le tableau de bord dit « muet depuis 12 min » — un constat. Ici on montre **les épisodes** : quand,
 * combien de temps, à quelle température la machine était juste avant. C'est ce qui sépare une mise
 * en sécurité thermique d'un décrochage réseau, et c'est la question qu'on se pose en premier.
 *
 * Deux distinctions que l'écran ne mélange jamais :
 *  - une **machine muette** (l'agrégateur l'a interrogée, elle n'a pas répondu) ;
 *  - un **trou d'agrégateur** (aucune ligne du tout : le PC ou le service était arrêté), qui
 *    n'accuse évidemment pas le matériel.
 *
 * Hors du réseau local, seul le **résumé poussé** est disponible : l'écran le dit au lieu de rester
 * vide, et l'analyse détaillée (20 000 lignes) reste là où sont les données.
 */
class CoupesActivity : Activity() {

    private lateinit var corps: LinearLayout

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        val racine = Ui.colonne(this).apply {
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@CoupesActivity, 18f), Ui.dp(this@CoupesActivity, 32f),
                Ui.dp(this@CoupesActivity, 18f), Ui.dp(this@CoupesActivity, 28f))
        }
        racine.addView(Ui.etiquette(this, "Diagnostic"))
        racine.addView(Ui.valeur(this, "Découpes", 26f, Ui.TEXTE, mono = false))
        racine.addView(Ui.texte(this,
            "Un épisode = une suite de relevés où la machine n'a pas répondu. " +
                "La température indiquée est celle d'AVANT la découpe.", 11f, Ui.TEXTE_3),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@CoupesActivity, 8f); bottomMargin = Ui.dp(this@CoupesActivity, 16f) })

        corps = Ui.colonne(this)
        racine.addView(corps)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.FOND)
            addView(racine)
        })
        Ui.bordABord((findViewById<ViewGroup>(android.R.id.content)).getChildAt(0))
        charger()
    }

    private fun charger() {
        corps.removeAllViews()
        corps.addView(Ui.texte(this, Tr.t("lecture…"), 12f, Ui.TEXTE_3))
        Thread {
            val detail = MinersApi.fetchCoupes(this)
            val resume = if (detail == null) MinersApi.coupesResume(this) else null
            runOnUiThread {
                corps.removeAllViews()
                if (detail != null) afficherDetail(detail) else afficherResume(resume)
                window.decorView.post { Tr.arbre(window.decorView) }
            }
        }.start()
    }

    // ── détail (réseau local) ───────────────────────────────────────────
    private fun afficherDetail(d: JSONObject) {
        val jours = d.optDouble("jours", 4.0)
        val trous = d.optJSONArray("trous_agregateur")
        val nbTrous = trous?.length() ?: 0
        val entete = if (Tr.anglais())
            "over " + MinersApi.entier(jours) + " days · " + nbTrous + " aggregator gap(s)"
        else
            "sur " + MinersApi.entier(jours) + " jours · " + nbTrous + " trou(s) d'agrégateur"
        corps.addView(Ui.texte(this, entete, 10.5f, Ui.TEXTE_2),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = Ui.dp(this@CoupesActivity, 12f) })

        val machines = d.optJSONObject("machines") ?: return
        val cles = machines.keys()
        val liste = ArrayList<Pair<String, JSONObject>>()
        while (cles.hasNext()) {
            val k = cles.next()
            machines.optJSONObject(k)?.let { liste.add(k to it) }
        }
        liste.sortByDescending { it.second.optInt("total_s", 0) }

        for ((_, m) in liste) {
            corps.addView(carteMachine(m))
        }

        // les trous d'agrégateur, séparés : ils n'accusent pas les machines
        if ((trous?.length() ?: 0) > 0) {
            corps.addView(Ui.etiquette(this, Tr.t("Trous d'agrégateur")).apply {
                setPadding(0, Ui.dp(this@CoupesActivity, 10f), 0, Ui.dp(this@CoupesActivity, 8f))
            })
            val c = Ui.colonne(this)
            for (i in 0 until trous!!.length()) {
                val t = trous.optJSONObject(i) ?: continue
                c.addView(Ui.texte(this,
                    heure(t.optLong("debut")) + " · " + duree(t.optInt("duree_s")) +
                        " — " + Tr.t("le service ne relevait pas"), 11f, Ui.TEXTE_2))
            }
            corps.addView(Ui.carteBoite(this, contenu = c))
        }
    }

    private fun carteMachine(m: JSONObject): LinearLayout {
        val c = Ui.colonne(this)
        val episodes = m.optInt("episodes", 0)
        val totalS = m.optInt("total_s", 0)
        val teinte = when {
            episodes == 0 -> Ui.VERT
            m.optDouble("part_pct", 0.0) >= 2.0 -> Ui.ROUGE
            m.optDouble("part_pct", 0.0) >= 0.5 -> Ui.AMBRE
            else -> Ui.TEXTE_2
        }

        val tete = Ui.ligne(this)
        tete.addView(Ui.valeur(this, m.optString("nom", "—"), 14f, Ui.TEXTE, mono = false),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tete.addView(Ui.pilule(this,
            if (episodes == 0) Tr.t("aucune") else "$episodes", teinte))
        c.addView(tete)

        if (episodes == 0) {
            c.addView(Ui.texte(this, Tr.t("aucune découpe sur la période"), 11f, Ui.TEXTE_3))
            return Ui.carteBoite(this, contenu = c)
        }

        val pct = String.format(Tr.locale(), "%.1f", m.optDouble("part_pct", 0.0))
        val resumeMachine = if (Tr.anglais())
            duree(totalS) + " in total · " + pct + "% of the time · longest " + duree(m.optInt("plus_longue_s", 0))
        else
            duree(totalS) + " cumulées · " + pct + " % du temps · plus longue " + duree(m.optInt("plus_longue_s", 0))
        c.addView(Ui.texte(this, resumeMachine, 11f, teinte),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@CoupesActivity, 4f) })

        // les derniers épisodes : heure, durée, température d'avant
        val derniers = m.optJSONArray("derniers")
        if (derniers != null) {
            for (i in 0 until minOf(derniers.length(), 6)) {
                val e = derniers.optJSONObject(i) ?: continue
                val l = Ui.ligne(this)
                l.setPadding(0, Ui.dp(this, 5f), 0, Ui.dp(this, 5f))
                l.addView(Ui.texte(this, heure(e.optLong("debut")), 11f, Ui.TEXTE_2),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                l.addView(Ui.texte(this, duree(e.optInt("duree_s")), 11f, Ui.TEXTE),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val temp = if (e.has("temp_avant") && !e.isNull("temp_avant"))
                    MinersApi.entier(e.optDouble("temp_avant", 0.0)) + " °C"
                else "—"
                l.addView(Ui.texte(this, temp, 11f, Ui.TEXTE_3))
                c.addView(l)
            }
            // une liste de six lignes sur soixante-dix-neuf doit le DIRE, sinon elle se lit
            // comme un total et les durées affichées ne se réconcilient avec rien
            if (episodes > minOf(derniers.length(), 6)) {
                val montres = minOf(derniers.length(), 6)
                c.addView(Ui.texte(this,
                    if (Tr.anglais()) "last $montres of $episodes episodes"
                    else "les $montres derniers sur $episodes épisodes", 10f, Ui.TEXTE_3),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = Ui.dp(this@CoupesActivity, 6f) })
            }
        }
        return Ui.carteBoite(this, contenu = c)
    }

    // ── résumé poussé (hors du foyer) ──────────────────────────────────
    private fun afficherResume(resume: JSONObject?) {
        if (resume == null) {
            corps.addView(Ui.texte(this, Tr.t("aucune donnée de découpe"), 12f, Ui.TEXTE_2))
            corps.addView(Ui.texte(this,
                Tr.t("le détail demande le réseau local : hors du foyer, seul le résumé poussé est disponible"),
                10.5f, Ui.TEXTE_3))
            return
        }
        corps.addView(Ui.texte(this,
            Tr.t("hors du réseau local — résumé poussé par le relais, 4 derniers jours"), 10.5f, Ui.AMBRE),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = Ui.dp(this@CoupesActivity, 12f) })

        val cles = resume.keys()
        val lignes = ArrayList<Pair<String, JSONObject>>()
        while (cles.hasNext()) {
            val k = cles.next()
            if (k.startsWith("_")) continue
            resume.optJSONObject(k)?.let { lignes.add(k to it) }
        }
        lignes.sortByDescending { it.second.optInt("total_s", 0) }
        val c = Ui.colonne(this)
        for ((id, v) in lignes) {
            val l = Ui.ligne(this)
            l.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 6f))
            l.addView(Ui.texte(this, id, 12f, Ui.TEXTE),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            l.addView(Ui.texte(this, v.optInt("episodes", 0).toString() +
                (if (Tr.anglais()) " ep." else " ép."), 11f, Ui.TEXTE_2),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.6f))
            l.addView(Ui.texte(this, duree(v.optInt("total_s", 0)), 11f, Ui.AMBRE))
            c.addView(l)
        }
        corps.addView(Ui.carteBoite(this, contenu = c))
        val trous = resume.optInt("_trous", 0)
        val phraseTrous = if (Tr.anglais())
            trous.toString() + " aggregator gap(s) over the period"
        else
            trous.toString() + " trou(s) d'agrégateur sur la période"
        corps.addView(Ui.texte(this, phraseTrous, 10.5f, Ui.TEXTE_3),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@CoupesActivity, 8f) })
    }

    // ── aide ────────────────────────────────────────────────────────────
    private fun heure(ts: Long): String {
        if (ts <= 0L) return "—"
        val c = Calendar.getInstance()
        c.timeInMillis = ts * 1000L
        val j = c.get(Calendar.DAY_OF_MONTH)
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        fun deux(v: Int) = (if (v < 10) "0" else "") + v.toString()
        return deux(j) + "/" + deux(c.get(Calendar.MONTH) + 1) + " " + deux(h) + ":" + deux(m)
    }

    private fun duree(s: Int): String = when {
        s < 60 -> s.toString() + " s"
        s < 3600 -> (s / 60).toString() + " min"
        else -> (s / 3600).toString() + " h " + ((s % 3600) / 60).toString() + " min"
    }
}
