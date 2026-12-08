package com.silexperience.widgetmineurs

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject

/**
 * Le poste de pilotage : c'est ici qu'on affine, machine par machine.
 *
 * Le widget reste la sentinelle (il regarde et prévient) ; cet écran est le seul endroit d'où l'on
 * écrit sur le matériel, parce qu'il peut montrer un avant/après et demander confirmation.
 */
class ControlesActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var corps: LinearLayout
    private lateinit var bandeauMode: TextView
    private lateinit var resume: TextView
    private var vivant = false
    private var jsonCourant: JSONObject? = null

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
            setBackgroundColor(Color.parseColor("#06080B"))
            setPadding(28, 40, 28, 28)
        }

        racine.addView(TextView(this).apply {
            text = "PILOTAGE"
            setTextColor(Color.parseColor("#FF6A00"))
            textSize = 22f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        })

        bandeauMode = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding(0, 10, 0, 0)
        }
        racine.addView(bandeauMode)

        // Le mode réel est un choix explicite : on ne touche pas au matériel par accident.
        val boutonMode = Button(this).apply {
            text = "Passer en mode RÉEL"
            setOnClickListener { basculerMode() }
        }
        racine.addView(boutonMode)

        resume = TextView(this).apply {
            setTextColor(Color.parseColor("#E7EDF3"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 16, 0, 0)
        }
        racine.addView(resume)

        corps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 14, 0, 14)
        }
        racine.addView(corps, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val boutonAnnuler = Button(this).apply {
            text = "↩  Annuler la dernière modification"
            setOnClickListener {
                Thread {
                    val res = Controles.annulerDernier(this@ControlesActivity)
                    handler.post {
                        toast(res.message)
                        charger()
                        afficherJournal()
                    }
                }.start()
            }
        }
        racine.addView(boutonAnnuler)

        setContentView(ScrollView(this).apply { addView(racine) })
        majMode()
    }

    private fun majMode() {
        val reel = Controles.modeReel(this@ControlesActivity)
        bandeauMode.text = if (reel)
            "MODE RÉEL — les écritures partent sur les machines"
        else
            "MODE À BLANC — rien n'est envoyé, tu vois seulement ce qui partirait"
        bandeauMode.setTextColor(Color.parseColor(if (reel) "#EF4444" else "#22C55E"))
    }

    private fun basculerMode() {
        val reel = Controles.modeReel(this@ControlesActivity)
        if (!reel) {
            AlertDialog.Builder(this)
                .setTitle("Passer en mode réel ?")
                .setMessage(
                    "À partir de maintenant, les réglages que tu appliques seront écrits sur tes " +
                        "machines. Les garde-fous restent : bornes constructeur, retour arrière " +
                        "automatique si ça chauffe ou si le débit s'effondre, et journal complet."
                )
                .setPositiveButton("Oui, mode réel") { _, _ ->
                    Controles.setModeReel(this@ControlesActivity, true); majMode(); toast("Mode réel activé")
                }
                .setNegativeButton("Annuler", null)
                .show()
        } else {
            Controles.setModeReel(this@ControlesActivity, false); majMode(); toast("Retour au mode à blanc")
        }
    }

    override fun onResume() {
        super.onResume(); vivant = true; handler.post(rafraichisseur)
    }

    override fun onPause() {
        vivant = false; handler.removeCallbacks(rafraichisseur); super.onPause()
    }

    private fun charger() {
        Thread {
            val json = Collecte.obtenir(this@ControlesActivity)
            if (json != null) MinersApi.cache(this@ControlesActivity, json)
            val aAfficher = json ?: MinersApi.cached(this)
            Controles.verifierRetourAuto(this@ControlesActivity, aAfficher ?: JSONObject())?.let { avis ->
                handler.post { toast(avis) }
            }
            handler.post { afficher(aAfficher) }
        }.start()
    }

    private fun afficher(json: JSONObject?) {
        jsonCourant = json
        corps.removeAllViews()
        if (json == null) {
            corps.addView(texte("Aucun mineur connu — lance une recherche dans l'app", "#F59E0B", 13f))
            return
        }
        resume.text = "PAR C. PARK — " + MinersApi.deux(json.optDouble("total_ths", 0.0)) + " TH/S · " +
            json.optInt("en_ligne") + "/" + json.optInt("parc") + " EN LIGNE"

        val arr = json.optJSONArray("mineurs") ?: return
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            corps.addView(carte(m))
        }
        afficherJournal()
    }

    // ── une carte par machine ───────────────────────────────────────────
    private fun carte(m: JSONObject): LinearLayout {
        val enLigne = m.optBoolean("online", false)
        val axeos = estAxeos(m)
        val bloc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_tile)
            setPadding(20, 16, 20, 16)
            val p = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            p.bottomMargin = 14
            layoutParams = p
        }

        val titre = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titre.addView(texte("●", if (enLigne) "#22C55E" else "#F59E0B", 12f))
        titre.addView(texte("  " + m.optString("nom").uppercase(), "#E7EDF3", 14f, gras = true))
        titre.addView(texte("   " + m.optString("ip") + " · " + m.optString("firmware", "?"), "#5C6875", 10f))
        bloc.addView(titre)

        val mesures = mutableListOf<String>()
        if (enLigne) {
            mesures.add(MinersApi.deux(m.optDouble("ths", 0.0)) + " TH/s")
            val t = m.optDouble("temp_c", 0.0); if (t > 0) mesures.add(MinersApi.entier(t) + " °C")
            val w = m.optDouble("watts", 0.0); if (w > 0) mesures.add(MinersApi.entier(w) + " W")
            if (m.has("fan_rpm")) mesures.add(m.optInt("fan_rpm").toString() + " tr/min")
            mesures.add("◆ " + MinersApi.diff(m.optDouble("best_session", 0.0)))
        } else {
            mesures.add("hors ligne")
        }
        bloc.addView(texte(mesures.joinToString(" · "), "#8A97A6", 12f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }
        actions.addView(bouton("Redémarrer") { confirmerRedemarrage(m) })
        actions.addView(bouton("Basculer de pool") { confirmerBascule(m) })
        if (axeos) actions.addView(bouton("Affiner") { dialogueAffinage(m) })
        bloc.addView(actions)
        return bloc
    }

    private fun bouton(libelle: String, action: () -> Unit): Button = Button(this).apply {
        text = libelle
        textSize = 11f
        isAllCaps = false
        setOnClickListener { action() }
        val p = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        p.marginEnd = 12
        layoutParams = p
    }

    private fun estAxeos(m: JSONObject): Boolean {
        if (m.optString("type") == "axeos") return true
        if (m.optString("type") == "cgminer") return false
        val fw = m.optString("firmware", "")
        return fw.isNotEmpty() && !fw.contains("Braiins", true) && !fw.contains("Vnish", true)
    }

    // ── actions ─────────────────────────────────────────────────────────
    private fun confirmerRedemarrage(m: JSONObject) {
        val ip = m.optString("ip")
        AlertDialog.Builder(this)
            .setTitle("Redémarrer " + m.optString("nom") + " ?")
            .setMessage("Le minage s'arrête une trentaine de secondes, puis reprend. Réversible, sans risque pour le matériel.")
            .setPositiveButton("Redémarrer") { _, _ ->
                Thread {
                    val res = if (estAxeos(m)) Controles.redemarrerAxeos(this@ControlesActivity, ip)
                              else Controles.redemarrerCgminer(this@ControlesActivity, ip)
                    Controles.journaliser(this@ControlesActivity, "REDÉMARRAGE " + m.optString("nom"), "", res.message)
                    handler.post { toast(res.message) }
                }.start()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun confirmerBascule(m: JSONObject) {
        val ip = m.optString("ip")
        val type = if (estAxeos(m)) "axeos" else "cgminer"
        AlertDialog.Builder(this)
            .setTitle("Basculer de pool ?")
            .setMessage(
                "La machine passe sur son pool de secours. Utile quand le principal ne répond plus. " +
                    "Le réglage reste en place jusqu'à la prochaine bascule."
            )
            .setPositiveButton("Basculer") { _, _ ->
                Thread {
                    val res = Controles.basculerPool(this@ControlesActivity, m, ip, type)
                    handler.post { toast(res.message) }
                }.start()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Affinage AxeOS : fréquence, tension, overclock, ventilateur — bornés, avec retour armé. */
    private fun dialogueAffinage(m: JSONObject) {
        val ip = m.optString("ip")
        val nom = m.optString("nom")
        Thread {
            val info = Http.envoyer(ip, "GET", "/api/system/info")?.corps
            val d = try { if (info != null) JSONObject(info) else null } catch (e: Exception) { null }
            handler.post {
                if (d == null) { toast("Lecture des réglages impossible"); return@post }
                val bornes = Controles.bornes(d)
                val freqActuelle = d.optInt("frequency", bornes.freqMin)
                val mvActuel = d.optInt("coreVoltage", bornes.mvMin)
                val ventiloActuel = d.optInt("fanspeed", 100)
                val auto = d.optInt("autofanspeed", 1) == 1
                val overclock = d.optInt("overclockEnabled", 0) == 1

                val vue = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 24, 40, 8)
                }
                val lblFreq = texte("Fréquence : " + freqActuelle + " MHz", "#E7EDF3", 13f, gras = true)
                val barreFreq = SeekBar(this).apply {
                    max = bornes.freqMax - bornes.freqMin
                    progress = (freqActuelle - bornes.freqMin).coerceAtLeast(0)
                    setOnSeekBarChangeListener(ecoute { lblFreq.text = "Fréquence : " + (bornes.freqMin + progress) + " MHz" })
                }
                vue.addView(lblFreq); vue.addView(barreFreq)
                vue.addView(texte("plafond annoncé par la machine : " + bornes.freqMax + " MHz", "#5C6875", 10f))

                val lblMv = texte("Tension : " + mvActuel + " mV", "#E7EDF3", 13f, gras = true)
                val barreMv = SeekBar(this).apply {
                    max = bornes.mvMax - bornes.mvMin
                    progress = (mvActuel - bornes.mvMin).coerceAtLeast(0)
                    setOnSeekBarChangeListener(ecoute { lblMv.text = "Tension : " + (bornes.mvMin + progress) + " mV" })
                }
                vue.addView(lblMv); vue.addView(barreMv)
                vue.addView(texte("plafond : " + bornes.mvMax + " mV", "#5C6875", 10f))

                val lblVent = texte("Ventilateur : " + ventiloActuel + " %", "#E7EDF3", 13f, gras = true)
                val barreVent = SeekBar(this).apply {
                    max = 100
                    progress = ventiloActuel
                    setOnSeekBarChangeListener(ecoute { lblVent.text = "Ventilateur : " + progress + " %" })
                }
                vue.addView(lblVent); vue.addView(barreVent)
                val caseAuto = CheckBox(this).apply {
                    text = "Ventilation automatique"; isChecked = auto; textSize = 12f
                }
                vue.addView(caseAuto)
                val caseOc = CheckBox(this).apply {
                    text = "Overclock activé"; isChecked = overclock; textSize = 12f
                }
                vue.addView(caseOc)

                AlertDialog.Builder(this)
                    .setTitle("Affiner " + nom)
                    .setView(vue)
                    .setPositiveButton("Appliquer") { _, _ ->
                        val freq = bornes.freqMin + barreFreq.progress
                        val mv = bornes.mvMin + barreMv.progress
                        val vent = barreVent.progress
                        val champs = JSONObject()
                        val avant = JSONObject().apply {
                            put("ip", ip); put("nom", nom)
                            put("frequency", freqActuelle); put("coreVoltage", mvActuel)
                            put("fanspeed", ventiloActuel); put("autofanspeed", if (auto) 1 else 0)
                            put("overclockEnabled", if (overclock) 1 else 0)
                        }
                        if (freq != freqActuelle) champs.put("frequency", freq)
                        if (mv != mvActuel) champs.put("coreVoltage", mv)
                        if (vent != ventiloActuel) champs.put("fanspeed", vent)
                        if (auto != caseAuto.isChecked) champs.put("autofanspeed", if (caseAuto.isChecked) 1 else 0)
                        if (overclock != caseOc.isChecked) champs.put("overclockEnabled", if (caseOc.isChecked) 1 else 0)
                        if (champs.length() == 0) { toast("Rien n'a changé"); return@setPositiveButton }
                        val armer = champs.has("frequency") || champs.has("coreVoltage") || champs.has("overclockEnabled")
                        appliquer(ip, nom, champs, avant, armer)
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
            }
        }.start()
    }

    private fun appliquer(ip: String, nom: String, champs: JSONObject, avant: JSONObject, armer: Boolean) {
        Thread {
            val res = Controles.appliquerReglages(this@ControlesActivity, ip, nom, champs, avant, armer)
            val texte = if (res.msg() != null) res.message + "\n" + res.msg() else res.message
            handler.post {
                toast(texte)
                charger()
            }
        }.start()
    }

    private fun ecoute(apres: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) = apres()
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    }

    private fun afficherJournal() {
        val entrees = Controles.journal(this@ControlesActivity).take(6)
        if (entrees.isEmpty()) return
        corps.addView(texte("JOURNAL", "#5C6875", 10f, gras = true))
        for (e in entrees) {
            val quand = android.text.format.DateFormat.format("dd/MM HH:mm", e.optLong("t") * 1000L)
            corps.addView(texte("$quand  " + e.optString("action"), "#8A97A6", 11f))
        }
    }

    private fun texte(t: String, couleur: String, taille: Float, gras: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            setTextColor(Color.parseColor(couleur))
            textSize = taille
            if (gras) typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            else typeface = Typeface.MONOSPACE
        }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
    }
}

/** Petit utilitaire : le corps envoyé, quand il y en a un. */
private fun Controles.Resultat.msg(): String? = envoyé
