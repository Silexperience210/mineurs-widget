package com.silexperience.widgetmineurs

import android.app.Activity
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject
import java.util.Calendar

/**
 * Écran « Règles » — la variante liste dense : une ligne par règle, sa condition, son action, son
 * interrupteur, et le journal de ce qui a réellement déclenché.
 *
 * Deux choses que l'écran doit dire plutôt que laisser deviner :
 *  - quelles machines sont réellement pilotables (AxeOS) et lesquelles ne le sont pas ;
 *  - que le plafond de puissance n'écrit RIEN (c'est une alerte), pour que personne ne croie
 *    avoir armé un coupe-circuit.
 */
class ReglesActivity : Activity() {

    private lateinit var compteur: TextView

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.FOND); addView(construire()) })
        Ui.bordABord((findViewById<ViewGroup>(android.R.id.content)).getChildAt(0))
        window.decorView.post { Tr.arbre(window.decorView) }
    }

    private fun construire(): LinearLayout {
        val racine = Ui.colonne(this).apply {
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@ReglesActivity, 18f), Ui.dp(this@ReglesActivity, 32f),
                Ui.dp(this@ReglesActivity, 18f), Ui.dp(this@ReglesActivity, 28f))
        }

        // ── en-tête ──
        val tete = Ui.ligne(this)
        val titres = Ui.colonne(this)
        titres.addView(Ui.etiquette(this, "Automatisation"))
        titres.addView(Ui.valeur(this, "Règles", 26f, Ui.TEXTE, mono = false))
        tete.addView(titres, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        compteur = Ui.pilule(this, armees(), if (Regles.nbArmes(this) > 0) Ui.VERT else Ui.TEXTE_3)
        tete.addView(compteur)
        racine.addView(tete)

        racine.addView(Ui.texte(this,
            "Chaque règle se déclenche seule et laisse une trace. Toute écriture passe par le mode " +
                "réel, reste bornée par les plafonds lus sur la machine, et revient en arrière si le " +
                "débit chute sous 70 % de l'attendu en 10 min.", 11f, Ui.TEXTE_3),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@ReglesActivity, 8f); bottomMargin = Ui.dp(this@ReglesActivity, 16f) })

        // ── état courant ──
        val cache = MinersApi.cached(this)
        racine.addView(carteEtat(cache))

        // ── les règles ──
        racine.addView(titreSection(Tr.t("Règles") + " · " + Regles.descriptions().size))
        val boite = Ui.colonne(this)
        for (d in Regles.descriptions()) boite.addView(ligneRegle(d))
        racine.addView(Ui.carteBoite(this, contenu = boite))

        // ── seuils ──
        racine.addView(titreSection("Seuils"))
        val s = Regles.seuils(this)
        val temp = curseur("Température de garde", "°C", 60, 90, s[0])
        val facteur = curseur("Facteur heures pleines", "%", 40, 95, s[1])
        val plafond = curseur("Plafond de puissance", "W", 300, 2000, s[2])
        val debut = curseur("Début heures creuses", "h", 0, 23, s[3])
        val fin = curseur("Fin heures creuses", "h", 0, 23, s[4])
        // le coût réel : deux valeurs qui périment vite, donc réglables plutôt que codées
        val tarif = curseur("Prix du kWh", "c€", 5, 60, Reglages.tarifKwhCent(this))
        val taux = curseur("Taux euro-dollar", "c$", 80, 110, Reglages.tauxEuroCent(this))
        val optionHc = CheckBox(this).apply {
            text = Tr.t("Heures creuses en semaine (Option Heures Creuses + Week-end)")
            isChecked = Regles.heuresCreusesSemaine(this@ReglesActivity)
            buttonTintList = android.content.res.ColorStateList.valueOf(
                if (isChecked) Ui.VERT else Ui.TEXTE_3)
            setTextColor(Ui.TEXTE_2)
            textSize = 11.5f
            setOnCheckedChangeListener { _, coche ->
                buttonTintList = android.content.res.ColorStateList.valueOf(
                    if (coche) Ui.VERT else Ui.TEXTE_3)
            }
        }
        val carteSeuils = Ui.colonne(this)
        carteSeuils.addView(temp.vue)
        carteSeuils.addView(facteur.vue)
        carteSeuils.addView(plafond.vue)
        carteSeuils.addView(optionHc)
        carteSeuils.addView(debut.vue)
        carteSeuils.addView(fin.vue)
        carteSeuils.addView(tarif.vue)
        carteSeuils.addView(taux.vue)
        carteSeuils.addView(Ui.texte(this,
            "Le facteur heures pleines s'applique à la fréquence pleine de chaque machine AxeOS " +
                "(mémorisée dès qu'elle est lue, jamais sous 400 MHz). Option Week-end seule : " +
                "réduit du lundi au vendredi, à fond le week-end et les jours fériés. " +
                "Heures Creuses + Week-end : les nuits creuses de semaine restent à fond. " +
                "Le plafond de puissance alerte seulement ; le prix du kWh ne déclenche rien.", 10f, Ui.TEXTE_3))
        racine.addView(Ui.carteBoite(this, contenu = carteSeuils))

        val actions = Ui.ligne(this)
        actions.addView(Ui.bouton(this, "Tout désarmer") {
            Regles.toutDesarmer(this)
            recreate()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = Ui.dp(this@ReglesActivity, 8f) })
        actions.addView(Ui.bouton(this, "Enregistrer", principal = true) {
            Regles.enregistrerSeuils(this, temp.valeur(), facteur.valeur(), plafond.valeur(),
                debut.valeur(), fin.valeur(), optionHc.isChecked)
            Reglages.enregistrerCout(this, tarif.valeur(), taux.valeur())
            Regles.journaliser(this, "seuils", "temp ${temp.valeur()} °C · éco ${facteur.valeur()} % · plafond ${plafond.valeur()} W", "")
            android.widget.Toast.makeText(this, Tr.t("Seuils enregistrés"), android.widget.Toast.LENGTH_SHORT).show()
            recreate()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        racine.addView(actions)

        // dans la plage éco ?
        val cal = Calendar.getInstance()
        val maintenant = heure(cal.get(Calendar.HOUR_OF_DAY))
        val reduit = Regles.estJourReduit(this)
        val option = if (Regles.heuresCreusesSemaine(this)) "Heures Creuses + Week-end" else "Week-end seul"
        val phrasePlage = if (Tr.anglais())
            "Now " + maintenant + " · " + (if (reduit) "peak hours — reduced" else "off-peak — full") +
                " · option: " + option + "."
        else
            "Il est " + maintenant + " · " + (if (reduit) "heures pleines — fréquence réduite" else "heures creuses — pleine fréquence") +
                " · option : " + option + "."
        racine.addView(Ui.texte(this, phrasePlage, 10.5f, Ui.TEXTE_3),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@ReglesActivity, 10f) })

        // ── journal ──
        racine.addView(titreSection("Journal des déclenchements"))
        val j = Regles.journal(this)
        val boiteJ = Ui.colonne(this)
        if (j.isEmpty()) {
            boiteJ.addView(Ui.texte(this, "Rien pour l'instant. Une règle qui se déclenche s'inscrit ici.", 11f, Ui.TEXTE_3))
        } else {
            for (e in j.take(12)) {
                val l = Ui.ligne(this)
                val gauche = Ui.colonne(this)
                val heureTxt = heureMinute(e.optLong("t", 0))
                gauche.addView(Ui.texte(this, heureTxt + " · " + nomRegle(e.optString("regle")), 11.5f, Ui.TEXTE_2))
                val quoi = e.optString("quoi")
                if (quoi.isNotBlank()) gauche.addView(Ui.texte(this, quoi, 10.5f, Ui.TEXTE_3))
                l.addView(gauche, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val res = e.optString("res")
                if (res.isNotBlank()) {
                    l.addView(Ui.ellipsize(Ui.texte(this, res, 10f, Ui.AMBRE)),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            .apply { marginStart = Ui.dp(this@ReglesActivity, 8f) })
                }
                boiteJ.addView(l)
            }
        }
        racine.addView(Ui.carteBoite(this, contenu = boiteJ))

        return racine
    }

    // ── blocs ───────────────────────────────────────────────────────────
    private fun carteEtat(cache: JSONObject?): LinearLayout {
        val c = Ui.colonne(this)
        val tete = Ui.ligne(this)
        tete.addView(Ui.etiquette(this, Tr.t("Maintenant")))
        tete.addView(Ui.pilule(this, MinersApi.sourceLabel(this), Ui.CYAN))
        c.addView(tete)
        c.addView(Ui.valeur(this, Regles.etatCourant(this), 17f, Ui.TEXTE, mono = false),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@ReglesActivity, 3f) })

        val metr = Ui.ligne(this)
        metr.setPadding(0, Ui.dp(this, 12f), 0, 0)
        val total = cache?.optDouble("total_ths", 0.0) ?: 0.0
        val watts = cache?.optDouble("total_watts", 0.0) ?: 0.0
        metr.addView(metrique("TH/S", MinersApi.deux(total)), poidsAvecMarge(true))
        metr.addView(metrique("Puissance",
            if (watts > 0) MinersApi.entier(watts) + " / " + MinersApi.entier(Regles.plafondWatt(this).toDouble()) + " W"
            else "—"), poidsAvecMarge(true))
        // mesuré par la route, en tâche de fond : 4 requêtes valent mieux qu'un « 0/4 » faux
        val vuePilotables = metrique("Pilotables", "…")
        metr.addView(vuePilotables, poidsAvecMarge(false))
        Thread {
            val (ok, total) = Regles.compterPilotables(cache)
            runOnUiThread {
                (vuePilotables.getChildAt(1) as? TextView)?.text = "$ok/$total"
            }
        }.start()
        c.addView(metr)
        return Ui.carteBoite(this, contenu = c)
    }

    private fun metrique(libelle: String, valeur: String): LinearLayout {
        val c = Ui.colonne(this)
        c.addView(Ui.etiquette(this, Tr.t(libelle)))
        c.addView(Ui.valeur(this, valeur, 14f), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@ReglesActivity, 3f) })
        return c
    }

    private fun poidsAvecMarge(avecMarge: Boolean): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (avecMarge) marginEnd = Ui.dp(this@ReglesActivity, 10f)
        }

    private fun ligneRegle(d: Regles.Desc): LinearLayout {
        val l = Ui.ligne(this)
        l.setPadding(0, Ui.dp(this, 10f), 0, Ui.dp(this, 10f))

        val icone = TextView(this).apply {
            text = d.icone
            textSize = 14f
            gravity = Gravity.CENTER
            background = Ui.forme(this@ReglesActivity, 8f, Ui.SURFACE_HAUT, Ui.BORDURE)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@ReglesActivity, 28f), Ui.dp(this@ReglesActivity, 28f))
        }
        l.addView(icone)

        val txt = Ui.colonne(this)
        txt.setPadding(Ui.dp(this, 10f), 0, Ui.dp(this, 8f), 0)
        txt.addView(Ui.valeur(this, d.nom, 13f, Ui.TEXTE, mono = false))
        txt.addView(Ui.texte(this, d.condition, 10.5f, Ui.TEXTE_2))
        if (!d.ecritMateriel) {
            txt.addView(Ui.texte(this, Tr.t(d.action), 10f, Ui.AMBRE))
        } else {
            txt.addView(Ui.texte(this, "→ " + Tr.t(d.action), 10f, Ui.TEXTE_3))
        }
        l.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val case = CheckBox(this).apply {
            isChecked = Regles.actif(this@ReglesActivity, d.id)
            buttonTintList = android.content.res.ColorStateList.valueOf(
                if (isChecked) Ui.VERT else Ui.TEXTE_3)
            contentDescription = d.nom
            setOnCheckedChangeListener { _, coche ->
                Regles.basculer(this@ReglesActivity, d.id, coche)
                buttonTintList = android.content.res.ColorStateList.valueOf(
                    if (coche) Ui.VERT else Ui.TEXTE_3)
                compteur.text = Tr.t(armees())
                compteur.setTextColor(if (Regles.nbArmes(this@ReglesActivity) > 0) Ui.VERT else Ui.TEXTE_3)
            }
        }
        l.addView(case)
        return l
    }

    private fun armees(): String {
        val n = Regles.nbArmes(this)
        return when {
            n == 0 -> "aucune armée"
            n == 1 -> "1 armée"
            else -> "$n armées"
        }
    }

    private fun titreSection(t: String): TextView = Ui.etiquette(this, Tr.t(t)).apply {
        setPadding(0, Ui.dp(this@ReglesActivity, 6f), 0, Ui.dp(this@ReglesActivity, 9f))
    }

    private fun nomRegle(id: String): String =
        Regles.descriptions().firstOrNull { it.id == id }?.nom ?: id

    private fun heure(h: Int): String = (if (h < 10) "0" else "") + h.toString() + ":00"

    private fun heureMinute(ts: Long): String {
        if (ts <= 0L) return "—"
        val c = Calendar.getInstance()
        c.timeInMillis = ts * 1000L
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        return (if (h < 10) "0" else "") + h.toString() + ":" + (if (m < 10) "0" else "") + m.toString()
    }

    // ── curseurs (même facture que l'écran des seuils d'alerte) ─────────
    private class Curseur(val vue: LinearLayout, val barre: SeekBar, val min: Int) {
        fun valeur() = min + barre.progress
    }

    private fun curseur(titre: String, unite: String, min: Int, max: Int, actuel: Int): Curseur {
        val bloc = Ui.colonne(this)
        bloc.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 10f))
        val tete = Ui.ligne(this)
        tete.addView(Ui.etiquette(this, titre), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lbl: TextView = Ui.valeur(this, "$actuel $unite", 13f, Ui.ORANGE)
        tete.addView(lbl)
        bloc.addView(tete)
        val barre = SeekBar(this).apply {
            this.max = max - min
            progress = (actuel - min).coerceIn(0, max - min)
            progressDrawable = LayerDrawable(arrayOf(
                Ui.forme(this@ReglesActivity, 4f, 0x1AFFFFFF),
                ClipDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Ui.ORANGE, Ui.ORANGE_PALE)).apply {
                    cornerRadius = Ui.dp(this@ReglesActivity, 4f).toFloat()
                }, Gravity.LEFT, ClipDrawable.HORIZONTAL)
            )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
            thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Ui.ORANGE_PALE)
                setSize(Ui.dp(this@ReglesActivity, 16f), Ui.dp(this@ReglesActivity, 16f))
            }
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { lbl.text = (min + p).toString() + " " + unite }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        bloc.addView(barre, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@ReglesActivity, 8f) })
        return Curseur(bloc, barre, min)
    }
}
