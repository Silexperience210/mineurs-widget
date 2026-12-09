package com.silexperience.widgetmineurs

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject

/**
 * Le poste de pilotage : seule surface d'écriture de l'application.
 *
 * Le widget regarde et prévient ; ici on règle. Trois garde-fous portent la couche d'écriture :
 * mode à blanc par défaut, bornes constructeur, retour arrière automatique (voir [Controles]).
 */
class PilotageActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var corps: LinearLayout
    private lateinit var piluleMode: TextView
    private lateinit var boutonMode: TextView
    private var vivant = false
    private var filtre: String? = null

    private val rafraichisseur = object : Runnable {
        override fun run() {
            if (!vivant) return
            charger()
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        filtre = intent.getStringExtra("machine")

        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@PilotageActivity, 18f), Ui.dp(this@PilotageActivity, 32f),
                       Ui.dp(this@PilotageActivity, 18f), Ui.dp(this@PilotageActivity, 24f))
        }

        val tete = Ui.ligne(this)
        val g = Ui.colonne(this)
        g.addView(Ui.etiquette(this, "Pilotage"))
        g.addView(Ui.valeur(this, "Réglages fins", 24f, Ui.TEXTE, mono = false))
        tete.addView(g, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        piluleMode = Ui.pilule(this, "…", Ui.VERT)
        tete.addView(piluleMode)
        racine.addView(tete)

        boutonMode = Ui.bouton(this, "…") { basculerMode() }
        racine.addView(boutonMode, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@PilotageActivity, 14f) })

        racine.addView(Ui.texte(this,
            "Bornes constructeur appliquées. Si la température atteint 80 °C ou si le débit passe " +
                "sous 70 % de l'attendu dans les 10 minutes, l'app restaure l'état précédent.",
            11f, Ui.TEXTE_3), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@PilotageActivity, 10f) })

        corps = Ui.colonne(this)
        corps.setPadding(0, Ui.dp(this, 18f), 0, 0)
        racine.addView(corps)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.FOND)
            addView(racine)
        })
        Ui.bordABord((findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0))
        window.decorView.post { Tr.arbre(window.decorView) }
        majMode()
    }

    private fun majMode() {
        val reel = Controles.modeReel(this)
        piluleMode.text = if (reel) "RÉEL" else "À BLANC"
        piluleMode.setTextColor(if (reel) Ui.ROUGE else Ui.VERT)
        piluleMode.background = Ui.forme(this, 999f,
            (if (reel) Ui.ROUGE else Ui.VERT) and 0x00FFFFFF or 0x1F000000,
            (if (reel) Ui.ROUGE else Ui.VERT) and 0x00FFFFFF or 0x66000000)
        boutonMode.text = if (reel) "Repasser en mode à blanc" else "Passer en mode réel"
    }

    private fun basculerMode() {
        if (!Controles.modeReel(this)) {
            AlertDialog.Builder(this)
                .setTitle(Tr.t("Passer en mode réel ?"))
                .setMessage(Tr.t(
                    "À partir de maintenant, les réglages appliqués seront écrits sur tes machines. " +
                        "Les garde-fous restent : bornes constructeur, retour arrière automatique si " +
                        "ça chauffe ou si le débit s'effondre, et journal complet."
                ))
                .setPositiveButton(Tr.t("Oui, mode réel")) { _, _ ->
                    Controles.setModeReel(this, true); majMode(); toast("Mode réel activé")
                }
                .setNegativeButton(Tr.t("Annuler"), null)
                .show()
        } else {
            Controles.setModeReel(this, false); majMode(); toast("Retour au mode à blanc")
        }
    }

    override fun onResume() {
        super.onResume(); vivant = true; majMode(); handler.post(rafraichisseur)
    }

    override fun onPause() {
        vivant = false; handler.removeCallbacks(rafraichisseur); super.onPause()
    }

    private fun charger() {
        Dialogue.charger(this)
        Thread {
            val json = Collecte.obtenir(this)
            if (json != null) MinersApi.cache(this, json)
            val aAfficher = json ?: MinersApi.cached(this)
            Controles.verifierRetourAuto(this, aAfficher ?: JSONObject())?.let { avis ->
                handler.post { toast(avis) }
            }
            handler.post { afficher(aAfficher) }
        }.start()
    }

    private fun afficher(json: JSONObject?) {
        window.decorView.post { Tr.arbre(window.decorView) }
        corps.removeAllViews()
        if (json == null) {
            corps.addView(Ui.carteBoite(this, contenu = Ui.colonne(this).apply {
                addView(Ui.texte(this@PilotageActivity, "Aucune machine connue.", 13f, Ui.TEXTE))
                addView(Ui.texte(this@PilotageActivity, "Lance une recherche depuis le tableau de bord.", 11.5f, Ui.TEXTE_3))
            }))
            return
        }
        val arr = json.optJSONArray("mineurs")
        if (arr != null) for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (filtre != null && m.optString("id") != filtre && m.optString("ip") != filtre) continue
            corps.addView(carte(m))
        }
        if (corps.childCount == 0 && arr != null) {
            corps.addView(Ui.texte(this, "Machine introuvable dans le parc actuel.", 12f, Ui.AMBRE))
        }
        corps.addView(carteJournal())
    }

    // ── carte machine ───────────────────────────────────────────────────
    private fun carte(m: JSONObject): LinearLayout {
        val c = Ui.colonne(this)
        val enLigne = m.optBoolean("online", false)
        val axeos = estAxeos(m)

        val tete = Ui.ligne(this)
        tete.addView(Ui.point(this, Dialogue.teinte(m)))
        tete.addView(Ui.valeur(this, m.optString("nom").uppercase(), 13f, Ui.TEXTE, mono = false),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = Ui.dp(this@PilotageActivity, 8f) })
        tete.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        tete.addView(Ui.pilule(this, if (axeos) "axeos" else "cgminer", Ui.TEXTE_2))
        c.addView(tete)

        val infoMachine = Ui.texte(this, m.optString("ip") + "  ·  " + m.optString("firmware", "?"),
            11f, Ui.TEXTE_3).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        c.addView(infoMachine, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@PilotageActivity, 6f) })

        val mesures = Ui.ligne(this)
        mesures.setPadding(0, Ui.dp(this, 14f), 0, 0)
        fun mesure(cle: String, valeur: String, teinte: Int = Ui.TEXTE_2) {
            val b = Ui.colonne(this)
            b.addView(Ui.etiquette(this, cle))
            b.addView(Ui.valeur(this, valeur, 12f, teinte), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@PilotageActivity, 4f) })
            mesures.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        mesure("débit th/s", MinersApi.deux(m.optDouble("ths", 0.0)), if (enLigne) Ui.TEXTE else Ui.TEXTE_3)
        val temp = m.optDouble("temp_c", 0.0)
        mesure("temp", if (temp > 0) MinersApi.entier(temp) + " °C" else "—",
            if (temp >= 75) Ui.AMBRE else Ui.TEXTE_2)
        val watt = m.optDouble("watts", 0.0)
        mesure("puissance", if (watt > 0) MinersApi.watts(m) else "—")
        mesure("ventilo t/min", if (m.has("fan_rpm")) m.optInt("fan_rpm").toString() else "—")
        c.addView(mesures)

        if (axeos) {
            c.addView(Ui.boutonAccent(this, "Affiner : fréquence · tension · ventilation") {
                dialogueAffinage(m)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@PilotageActivity, 16f) })
        } else {
            // pas de bouton fantôme : on dit pourquoi l'affinage n'est pas là
            c.addView(Ui.texte(this,
                "Réglages fins non câblés sur ce firmware : fréquence et tension passent par " +
                    "l'API du constructeur, qui exige un mot de passe ou un jeton.",
                10.5f, Ui.TEXTE_3), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@PilotageActivity, 14f) })
        }

        if (m.optString("firmware").contains("Braiins", true)) {
            val ip = m.optString("ip")
            val connu = Coffre.present(this, ip)
            c.addView(Ui.texte(this,
                if (connu) "Identifiants Braiins enregistrés sur ce téléphone (chiffrés) : redémarrage et diagnostic actifs."
                else "Braiins OS refuse les écritures sur le port 4028. Enregistre ses identifiants pour redémarrer le minage et lire la cause d'un arrêt.",
                10.5f, if (connu) Ui.VERT else Ui.TEXTE_3), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@PilotageActivity, 14f) })
            val ligneBraiins = Ui.ligne(this)
            ligneBraiins.setPadding(0, Ui.dp(this, 10f), 0, 0)
            ligneBraiins.addView(Ui.boutonAccent(this, if (connu) "Identifiants ✓" else "Identifiants Braiins") {
                dialogueIdentifiants(ip, m.optString("nom"))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = Ui.dp(this@PilotageActivity, 8f) })
            if (connu) ligneBraiins.addView(Ui.bouton(this, "Pourquoi il s'arrête ?") {
                afficherErreursBraiins(ip, m.optString("nom"))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            c.addView(ligneBraiins)
        }

        val seconde = Ui.ligne(this)
        seconde.setPadding(0, Ui.dp(this, 10f), 0, 0)
        seconde.addView(Ui.bouton(this, "Redémarrer") { confirmerRedemarrage(m) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = Ui.dp(this@PilotageActivity, 8f) })
        seconde.addView(Ui.bouton(this, "Basculer de pool") { confirmerBascule(m) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(seconde)

        return Ui.carteBoite(this, contenu = c)
    }

    private fun carteJournal(): LinearLayout {
        val c = Ui.colonne(this)
        c.addView(Ui.etiquette(this, "Journal des écritures"))
        val entrees = Controles.journal(this).take(8)
        if (entrees.isEmpty()) {
            c.addView(Ui.texte(this, "Rien pour l'instant : aucune écriture n'a été tentée.", 11.5f, Ui.TEXTE_3),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = Ui.dp(this@PilotageActivity, 8f) })
        } else {
            for (e in entrees) {
                val quand = android.text.format.DateFormat.format("dd/MM HH:mm", e.optLong("t") * 1000L)
                val l = Ui.ligne(this)
                l.setPadding(0, Ui.dp(this, 8f), 0, 0)
                l.addView(Ui.valeur(this, quand.toString(), 10.5f, Ui.TEXTE_3))
                l.addView(Ui.texte(this, "  " + e.optString("action"), 11f, Ui.TEXTE_2), LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@PilotageActivity, 8f) })
                c.addView(l)
            }
        }
        c.addView(Ui.bouton(this, "↩  Annuler la dernière modification") {
            Thread {
                val res = Controles.annulerDernier(this)
                handler.post { toast(res.message); charger() }
            }.start()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@PilotageActivity, 16f) })
        return Ui.carteBoite(this, contenu = c)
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
        val axeos = estAxeos(m)
        AlertDialog.Builder(this)
            .setTitle(Tr.t("Redémarrer " + m.optString("nom") + " ?"))
            .setMessage(Tr.t("Le minage s'arrête une trentaine de secondes puis reprend. Aucun risque pour le matériel."))
            .setPositiveButton(Tr.t("Redémarrer")) { _, _ ->
                Thread {
                    val res = if (axeos) Controles.redemarrerAxeos(this, ip) else Controles.redemarrerCgminer(this, ip)
                    Controles.journaliser(this, "REDÉMARRAGE " + m.optString("nom"), "", res.message)
                    handler.post { toast(res.message); charger() }
                }.start()
            }
            .setNegativeButton(Tr.t("Annuler"), null)
            .show()
    }

    private fun confirmerBascule(m: JSONObject) {
        val ip = m.optString("ip")
        val type = if (estAxeos(m)) "axeos" else "cgminer"
        // Braiins avec identifiants : montrer les VRAIES adresses avant d'écrire (un secours peut être
        // un pool mutualisé alors qu'on mine en solo)
        val id = Coffre.lire(this, ip)
        if (id != null) {
            Thread {
                val pools = Braiins.pools(ip, id)
                handler.post { confirmerBasculeBraiins(m, ip, pools) }
            }.start()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(Tr.t("Basculer de pool ?"))
            .setMessage(Tr.t("La machine passe sur son pool de secours, et le principal devient le secours. " +
                "À utiliser quand le pool principal ne répond plus."))
            .setPositiveButton(Tr.t("Basculer")) { _, _ ->
                Thread {
                    val res = Controles.basculerPool(this, m, ip, type)
                    handler.post { toast(res.message); charger() }
                }.start()
            }
            .setNegativeButton(Tr.t("Annuler"), null)
            .show()
    }

    private fun confirmerBasculeBraiins(m: JSONObject, ip: String, pools: List<Braiins.Pool>?) {
        if (pools == null) { toast("machine injoignable"); return }
        if (pools.size < 2) { toast("aucun pool de secours configuré"); return }
        val etat = pools.mapIndexed { i, p -> "${i + 1}. ${p.url}" + (if (p.actif) "" else "  (" + Tr.t("désactivé") + ")") }
            .joinToString("\n")
        val apres = (pools.drop(1) + pools.first()).mapIndexed { i, p -> "${i + 1}. ${p.url}" }.joinToString("\n")
        val secoursCoupe = pools.drop(1).any { !it.actif }
        val dlg = AlertDialog.Builder(this)
            .setTitle(Tr.t("Basculer de pool ?"))
            .setMessage(Tr.t("Ordre actuel :") + "\n" + etat + "\n\n" + Tr.t("Après bascule :") + "\n" + apres +
                "\n\n" + Tr.t("Le minage redémarre (environ une minute)."))
            .setPositiveButton(Tr.t("Basculer")) { _, _ -> appliquerPools(m, ip, "basculer") }
            .setNegativeButton(Tr.t("Annuler"), null)
        if (secoursCoupe) dlg.setNeutralButton(Tr.t("Activer le secours")) { _, _ -> appliquerPools(m, ip, "secours") }
        dlg.show()
    }

    private fun appliquerPools(m: JSONObject, ip: String, action: String) {
        Thread {
            val res = Controles.basculerPool(this, m, ip, "cgminer", action)
            Controles.journaliser(this, if (action == "basculer") "POOL BASCULÉ " + m.optString("nom")
                else "SECOURS ACTIVÉ " + m.optString("nom"), "", res.message)
            handler.post { toast(res.message); charger() }
        }.start()
    }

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

                val vue = Ui.colonne(this)
                vue.setPadding(Ui.dp(this, 20f), Ui.dp(this, 14f), Ui.dp(this, 20f), Ui.dp(this, 4f))

                val lblFreq = Ui.valeur(this, freqActuelle.toString() + " MHz", 16f, Ui.ORANGE)
                vue.addView(Ui.etiquette(this, "fréquence"))
                vue.addView(lblFreq)
                val barreFreq = slider().apply {
                    max = bornes.freqMax - bornes.freqMin
                    progress = (freqActuelle - bornes.freqMin).coerceIn(0, max)
                    setOnSeekBarChangeListener(ecoute { lblFreq.text = (bornes.freqMin + progress).toString() + " MHz" })
                }
                vue.addView(barreFreq)
                vue.addView(Ui.texte(this, "plafond annoncé par la machine : " + bornes.freqMax + " MHz", 10f, Ui.TEXTE_3))

                val lblMv = Ui.valeur(this, mvActuel.toString() + " mV", 16f, Ui.ORANGE)
                vue.addView(Ui.etiquette(this, "tension"), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(this@PilotageActivity, 12f) })
                vue.addView(lblMv)
                val barreMv = slider().apply {
                    max = bornes.mvMax - bornes.mvMin
                    progress = (mvActuel - bornes.mvMin).coerceIn(0, max)
                    setOnSeekBarChangeListener(ecoute { lblMv.text = (bornes.mvMin + progress).toString() + " mV" })
                }
                vue.addView(barreMv)
                vue.addView(Ui.texte(this, "plafond : " + bornes.mvMax + " mV", 10f, Ui.TEXTE_3))

                val lblVent = Ui.valeur(this, ventiloActuel.toString() + " %", 16f, Ui.ORANGE)
                vue.addView(Ui.etiquette(this, "ventilateur"), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(this@PilotageActivity, 12f) })
                vue.addView(lblVent)
                val barreVent = slider().apply {
                    max = 100
                    progress = ventiloActuel
                    setOnSeekBarChangeListener(ecoute { lblVent.text = progress.toString() + " %" })
                }
                vue.addView(barreVent)
                val caseAuto = CheckBox(this).apply {
                    text = "Ventilation automatique"; isChecked = auto; textSize = 12f
                    setTextColor(Ui.TEXTE_2); buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ORANGE)
                }
                vue.addView(caseAuto)
                val caseOc = CheckBox(this).apply {
                    text = "Overclock activé"; isChecked = overclock; textSize = 12f
                    setTextColor(Ui.TEXTE_2); buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ORANGE)
                }
                vue.addView(caseOc)

                AlertDialog.Builder(this)
                    .setTitle(Tr.t("Affiner " + nom))
                    .setView(ScrollView(this).apply { addView(vue) })
                    .setPositiveButton(Tr.t("Appliquer")) { _, _ ->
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
                        Thread {
                            val res = Controles.appliquerReglages(this, ip, nom, champs, avant, armer)
                            handler.post {
                                toast(res.message + if (res.envoyé != null) "\n" + res.envoyé else "")
                                charger()
                            }
                        }.start()
                    }
                    .setNegativeButton(Tr.t("Annuler"), null)
                    .show()
            }
        }.start()
    }

    /** Saisie des identifiants Braiins : testés auprès de la machine AVANT d'être enregistrés. */
    private fun dialogueIdentifiants(ip: String, nom: String) {
        val vue = Ui.colonne(this)
        vue.setPadding(Ui.dp(this, 20f), Ui.dp(this, 12f), Ui.dp(this, 20f), 0)
        fun champ(indice: String, secret: Boolean, valeur: String) = android.widget.EditText(this).apply {
            hint = Tr.t(indice)
            setText(valeur)
            setSingleLine(true)
            inputType = if (secret)
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            else android.text.InputType.TYPE_CLASS_TEXT
        }
        val existant = Coffre.lire(this, ip)
        val utilisateur = champ("utilisateur", false, existant?.utilisateur ?: "root")
        val motDePasse = champ("mot de passe", true, "")
        vue.addView(Ui.etiquette(this, "utilisateur")); vue.addView(utilisateur)
        vue.addView(Ui.etiquette(this, "mot de passe")); vue.addView(motDePasse)
        vue.addView(Ui.texte(this, "Chiffré par le Keystore du téléphone, jamais envoyé ailleurs qu'à la machine.", 10f, Ui.TEXTE_3))
        val dlg = AlertDialog.Builder(this)
            .setTitle(Tr.t("Identifiants · $nom"))
            .setView(vue)
            .setPositiveButton(Tr.t("Tester et enregistrer"), null)
            .setNegativeButton(Tr.t("Annuler"), null)
        if (existant != null) dlg.setNeutralButton(Tr.t("Oublier")) { _, _ ->
            Coffre.oublier(this, ip); toast("Identifiants supprimés"); charger()
        }
        val boite = dlg.create()
        boite.setOnShowListener {
            boite.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val id = Coffre.Identifiants(utilisateur.text.toString().trim(), motDePasse.text.toString())
                Thread {
                    val r = Braiins.tester(ip, id)
                    handler.post {
                        if (r.ok) {
                            Coffre.enregistrer(this, ip, id)
                            toast("Accepté par la machine — enregistré")
                            boite.dismiss(); charger()
                        } else toast(r.message)
                    }
                }.start()
            }
        }
        boite.show()
    }

    private fun afficherErreursBraiins(ip: String, nom: String) {
        val id = Coffre.lire(this, ip) ?: return
        toast("Lecture du journal de la machine…")
        Thread {
            val e = Braiins.erreurs(ip, id, 5)
            handler.post {
                AlertDialog.Builder(this)
                    .setTitle(Tr.t("Dernières erreurs · $nom"))
                    .setMessage(Tr.t(if (e.isEmpty()) "Aucune erreur signalée par la machine." else e.joinToString("\n\n")))
                    .setPositiveButton(Tr.t("OK"), null)
                    .show()
            }
        }.start()
    }

    /** SeekBar au style maison : rail sombre, remplissage dégradé, curseur orange. */
    private fun slider(): SeekBar = SeekBar(this).apply {
        val rail = Ui.forme(this@PilotageActivity, 4f, 0x1AFFFFFF)
        val rempli = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Ui.ORANGE, Ui.ORANGE_PALE)).apply {
            cornerRadius = Ui.dp(this@PilotageActivity, 4f).toFloat()
        }
        val couches = LayerDrawable(arrayOf(rail, ClipDrawable(rempli, Gravity.LEFT, ClipDrawable.HORIZONTAL)))
        couches.setId(0, android.R.id.background)
        couches.setId(1, android.R.id.progress)
        progressDrawable = couches
        thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Ui.ORANGE_PALE)
            setStroke(Ui.dp(this@PilotageActivity, 2f), 0xFF0A0A0A.toInt())
            setSize(Ui.dp(this@PilotageActivity, 16f), Ui.dp(this@PilotageActivity, 16f))
        }
        splitTrack = false
    }

    private fun ecoute(apres: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) = apres()
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, Tr.t(msg), android.widget.Toast.LENGTH_LONG).show()
    }
}
