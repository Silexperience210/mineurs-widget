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

/** Seuils d'alerte : ce qui déclenche l'ambre sur le widget ET la notification. */
class ReglagesActivity : Activity() {

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        val racine = Ui.colonne(this).apply {
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@ReglagesActivity, 18f), Ui.dp(this@ReglagesActivity, 32f),
                Ui.dp(this@ReglagesActivity, 18f), Ui.dp(this@ReglagesActivity, 24f))
        }
        racine.addView(Ui.etiquette(this, "Réglages"))
        racine.addView(Ui.valeur(this, "Seuils d'alerte", 24f, Ui.TEXTE, mono = false))
        racine.addView(Ui.texte(this,
            "Ces seuils colorent les tuiles du widget et déclenchent les notifications de veille. " +
                "Le veilleur côté machine (Telegram) garde ses propres valeurs.", 11f, Ui.TEXTE_3),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@ReglagesActivity, 8f); bottomMargin = Ui.dp(this@ReglagesActivity, 16f) })

        val v = Reglages.brut(this)
        val temp = curseur("Température d'alerte", "°C", 55, 95, v[0])
        val silence = curseur("Machine muette après", "min", 2, 60, v[1])
        val debit = curseur("Débit minimum", "% de l'attendu", 10, 95, v[2])
        val rejet = curseur("Rejets tolérés", "%", 1, 20, v[3])
        val carte = Ui.colonne(this)
        for (b in listOf(temp, silence, debit, rejet)) carte.addView(b.vue)
        val records = CheckBox(this).apply {
            text = "Notifier les nouveaux records de meilleure share"
            isChecked = Reglages.notifierRecords(this@ReglagesActivity)
            setTextColor(Ui.TEXTE_2); textSize = 12.5f
            buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ORANGE)
        }
        carte.addView(records)
        racine.addView(Ui.carteBoite(this, contenu = carte))

        val actions = Ui.ligne(this)
        actions.addView(Ui.bouton(this, "Valeurs par défaut") {
            Reglages.enregistrer(this, Reglages.TEMP_DEFAUT, Reglages.SILENCE_DEFAUT_MIN,
                Reglages.DEBIT_DEFAUT_PCT, Reglages.REJET_DEFAUT_PCT, true)
            recreate()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = Ui.dp(this@ReglagesActivity, 8f) })
        actions.addView(Ui.bouton(this, "Enregistrer", principal = true) {
            Reglages.enregistrer(this, temp.valeur(), silence.valeur(), debit.valeur(), rejet.valeur(), records.isChecked)
            android.widget.Toast.makeText(this, Tr.t("Seuils enregistrés"), android.widget.Toast.LENGTH_SHORT).show()
            sendBroadcast(android.content.Intent(this, MinersWidget::class.java).setAction(MinersWidget.ACTION_REFRESH))
            finish()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        racine.addView(actions)

        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.FOND); addView(racine) })
        Ui.bordABord((findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0))
        window.decorView.post { Tr.arbre(window.decorView) }
    }

    private class Curseur(val vue: LinearLayout, val barre: SeekBar, val min: Int) {
        fun valeur() = min + barre.progress
    }

    private fun curseur(titre: String, unite: String, min: Int, max: Int, actuel: Int): Curseur {
        val bloc = Ui.colonne(this)
        bloc.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 10f))
        val tete = Ui.ligne(this)
        tete.addView(Ui.etiquette(this, titre), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lbl: TextView = Ui.valeur(this, "$actuel ${Tr.t(unite)}", 14f, Ui.ORANGE)
        tete.addView(lbl)
        bloc.addView(tete)
        val barre = SeekBar(this).apply {
            this.max = max - min
            progress = (actuel - min).coerceIn(0, max - min)
            progressDrawable = LayerDrawable(arrayOf(
                Ui.forme(this@ReglagesActivity, 4f, 0x1AFFFFFF),
                ClipDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Ui.ORANGE, Ui.ORANGE_PALE)).apply { cornerRadius = Ui.dp(this@ReglagesActivity, 4f).toFloat() },
                    Gravity.LEFT, ClipDrawable.HORIZONTAL)
            )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
            thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Ui.ORANGE_PALE)
                setSize(Ui.dp(this@ReglagesActivity, 16f), Ui.dp(this@ReglagesActivity, 16f))
            }
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { lbl.text = "${min + p} ${Tr.t(unite)}" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        bloc.addView(barre, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@ReglagesActivity, 8f) })
        return Curseur(bloc, barre, min)
    }
}
