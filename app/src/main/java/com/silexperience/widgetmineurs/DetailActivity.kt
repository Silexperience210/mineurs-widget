package com.silexperience.widgetmineurs

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import org.json.JSONObject

/** Vue détaillée du parc : ouverte depuis le widget, rafraîchie toutes les 10 s tant qu'elle est visible. */
class DetailActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var corps: LinearLayout
    private lateinit var header: TextView
    private var vivant = false

    private val rafraichisseur = object : Runnable {
        override fun run() {
            if (!vivant) return
            charger()
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#07090B"))
            setPadding(36, 48, 36, 36)
        }

        header = TextView(this).apply {
            text = "Parc de mineurs"
            setTextColor(Color.parseColor("#FF6A00"))
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        racine.addView(header)

        val sousTitre = TextView(this).apply {
            text = "double-tap sur ↻ du widget ou reviens ici pour actualiser"
            setTextColor(Color.parseColor("#5C6875"))
            textSize = 11f
        }
        racine.addView(sousTitre)

        // Ajout du widget : Android interdit de le poser à distance, mais le lanceur peut le
        // demander (API 26+). Sans support, on explique le geste manuel.
        val boutonWidget = Button(this).apply {
            text = "➕  Ajouter le widget à l'écran d'accueil"
            setOnClickListener { demanderAjoutWidget() }
        }
        racine.addView(boutonWidget, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 20 })

        // Découverte : c'est ce qui remplace toute configuration manuelle chez un nouvel
        // utilisateur. Balayage du /24 local, sondes cgminer (4028) et AxeOS (80).
        val boutonScan = Button(this).apply {
            text = "🔍  Rechercher mes mineurs sur le réseau"
            setOnClickListener {
                isEnabled = false
                text = "Recherche…"
                Thread {
                    val trouve = Decouverte.scanner { fait ->
                        handler.post { text = "Recherche… $fait/254" }
                    }
                    if (trouve.isNotEmpty()) Decouverte.enregistrer(this@DetailActivity, trouve)
                    handler.post {
                        isEnabled = true
                        text = "🔍  Rechercher mes mineurs sur le réseau"
                        toast(
                            when {
                                trouve.isEmpty() -> "Aucun mineur trouvé — même Wi-Fi ? câble/routeur ?"
                                else -> "${trouve.size} mineur(s) trouvé(s)"
                            }
                        )
                        relancerWidget()
                        charger()
                    }
                }.start()
            }
        }
        racine.addView(boutonScan)

        val boutonRefresh = Button(this).apply {
            text = "↻  Actualiser le widget"
            setOnClickListener {
                relancerWidget()
                toast("Widget actualisé")
            }
        }
        racine.addView(boutonRefresh)

        corps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 28, 0, 28)
        }
        racine.addView(corps, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val ligneUrl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val champ = EditText(this).apply {
            setText(MinersApi.url(this@DetailActivity))
            setTextColor(Color.parseColor("#E7EDF3"))
            textSize = 12f
            setSingleLine(true)
            hint = "facultatif : " + MinersApi.EXEMPLE_URL
            setHintTextColor(Color.parseColor("#5C6875"))
        }
        ligneUrl.addView(champ, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val bouton = Button(this).apply {
            text = "OK"
            setOnClickListener {
                MinersApi.setUrl(this@DetailActivity, champ.text.toString())
                relancerWidget()
                charger()
                toast("Adresse enregistrée — widget actualisé")
            }
        }
        ligneUrl.addView(bouton)
        racine.addView(ligneUrl)

        setContentView(ScrollView(this).apply { addView(racine) })
    }

    private fun demanderAjoutWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            mgr.isRequestPinAppWidgetSupported
        ) {
            val fournisseur = ComponentName(this, MinersWidget::class.java)
            val demande = mgr.requestPinAppWidget(fournisseur, null, null)
            toast(if (demande) "Confirme l'ajout sur l'écran d'accueil" else "Appui long sur le bureau → Widgets → Mineurs")
        } else {
            toast("Appui long sur le bureau → Widgets → Mineurs")
        }
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        vivant = true
        handler.post(rafraichisseur)
    }

    override fun onPause() {
        vivant = false
        handler.removeCallbacks(rafraichisseur)
        super.onPause()
    }

    private fun charger() {
        Thread {
            val json = Collecte.obtenir(this)
            if (json != null) MinersApi.cache(this, json)
            val aAfficher = json ?: MinersApi.cached(this)
            handler.post { afficher(aAfficher, json == null) }
        }.start()
    }

    private fun afficher(json: JSONObject?, horsLigne: Boolean) {
        corps.removeAllViews()
        if (json == null) {
            ajouter("Aucun mineur pour l'instant", "#EF4444", 15f, gras = true)
            ajouter(
                "Appuie sur « Rechercher mes mineurs » : le téléphone balaie le réseau local et " +
                    "garde la liste. Un agrégateur n'est utile que pour l'historique long, il se " +
                    "déclare dans le champ du bas.",
                "#8A97A6", 12f
            )
            return
        }
        val age = (System.currentTimeMillis() / 1000L) - json.optLong("genere", 0L)
        ajouter(
            "${MinersApi.deux(json.optDouble("total_ths", 0.0))} TH/s · " +
                "${json.optInt("en_ligne")}/${json.optInt("parc")} en ligne · relevé ${MinersApi.age(age)}" +
                if (horsLigne) " · API injoignable" else "",
            "#E7EDF3", 13f, gras = true
        )

        val direct = json.optString("source", "") == "direct"
        ajouter(
            if (direct) {
                val parc = Decouverte.charger(this).size
                "Source : découverte directe du réseau ($parc machine(s) connue(s))"
            } else {
                "Source : agrégateur " + MinersApi.url(this)
            },
            "#5C6875", 11f
        )

        val arr = json.optJSONArray("mineurs")
        if (arr != null) for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val online = m.optBoolean("online", false)
            val titre = "${m.optString("nom")}   ${if (online) MinersApi.deux(m.optDouble("ths", 0.0)) + " TH/s" else "hors ligne"}"
            ajouter(titre, if (online) "#FF6A00" else "#F59E0B", 15f, gras = true)

            val lignes = mutableListOf<String>()
            lignes.add("${m.optString("ip")} · ${m.optString("firmware", "?")}")
            if (online) {
                val t = m.optDouble("temp_c", 0.0)
                val w = m.optDouble("watts", 0.0)
                val att = m.optDouble("attendu_ths", 0.0)
                lignes.add(
                    buildString {
                        append("shares ${m.optInt("acc")} acc / ${m.optInt("rej")} rej")
                        if (m.has("hw")) append(" · ${m.optInt("hw")} err. matérielles")
                        if (t > 0) append(" · ${MinersApi.entier(t)} °C")
                        if (w > 0) append(" · ${MinersApi.entier(w)} W")
                        if (att > 0) append(" · attendu ${MinersApi.deux(att)} TH/s")
                    }
                )
                lignes.add(
                    "best share session ${MinersApi.diff(m.optDouble("best_session", 0.0))}" +
                        if (m.has("best_all")) " · record ${MinersApi.diff(m.optDouble("best_all", 0.0))}" else ""
                )
                val up = m.optLong("uptime_s", 0L)
                if (up > 0) lignes.add("en marche depuis ${up / 3600} h ${(up % 3600) / 60} min")
                val pool = m.optString("pool", "")
                if (pool.isNotEmpty()) lignes.add("pool $pool")
            }
            for (l in lignes) ajouter(l, "#8A97A6", 12f)
            ajouter("", "#000000", 8f)
        }
    }

    private fun ajouter(txt: String, couleur: String, taille: Float, gras: Boolean = false) {
        val t = TextView(this).apply {
            text = txt
            setTextColor(Color.parseColor(couleur))
            textSize = taille
            if (gras) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.START
        }
        corps.addView(t)
    }

    private fun relancerWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        val ids = mgr.getAppWidgetIds(ComponentName(this, MinersWidget::class.java))
        if (ids.isNotEmpty()) sendBroadcast(
            Intent(this, MinersWidget::class.java).setAction(MinersWidget.ACTION_REFRESH)
        )
    }
}
