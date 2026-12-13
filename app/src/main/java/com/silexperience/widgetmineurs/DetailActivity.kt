package com.silexperience.widgetmineurs

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Le tableau de bord : état du parc, jauge de loterie, alertes, accès au pilotage. */
class DetailActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var corps: LinearLayout
    private lateinit var total: TextView
    private lateinit var sousTitre: TextView
    private lateinit var piluleEtat: TextView
    private lateinit var anneau: AnneauCharge
    private lateinit var loterieTitre: TextView
    private lateinit var loterieSous: TextView
    private lateinit var jauge: JaugeLoterie
    private lateinit var jaugeLegende: TextView
    private lateinit var loteriePied: TextView
    private lateinit var coutReel: TextView
    private lateinit var boutonVeille: TextView
    private var vivant = false
    private lateinit var horizon: HorizonView
    // dernier compteur de shares vu par machine : les particules sont les shares RÉELLEMENT apparues
    private val accPrecedent = HashMap<String, Int>()
    private val rejPrecedent = HashMap<String, Int>()
    private val bestPrecedent = HashMap<String, Double>()
    private var dernierRelevePresente = 0L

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
            setBackgroundColor(Ui.FOND)
            setPadding(Ui.dp(this@DetailActivity, 18f), Ui.dp(this@DetailActivity, 32f),
                       Ui.dp(this@DetailActivity, 18f), Ui.dp(this@DetailActivity, 24f))
        }
        racine.addView(heros())
        racine.addView(carteLoterie())
        racine.addView(actionsRapides())

        corps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        racine.addView(corps)
        racine.addView(piedDePage())

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.FOND)
            addView(racine)
        })
        Ui.bordABord((findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0))
        window.decorView.post { Tr.arbre(window.decorView) }
        Surveillance.planifier(this)
    }

    // ── héros : l'horizon des événements, en pleine largeur derrière l'entête ──
    private fun heros(): android.widget.FrameLayout {
        val bord = Ui.dp(this, 18f)
        val cadre = android.widget.FrameLayout(this)
        horizon = HorizonView(this).apply { centreY = 0.61f }
        cadre.addView(horizon, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val e = entete()
        e.setPadding(bord, Ui.dp(this, 14f), bord, 0)
        cadre.addView(e, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // appui long : aperçu de l'événement « bloc trouvé » (clairement marqué APERÇU)
        cadre.setOnLongClickListener { Evenement.bloc(this, apercu = true); true }
        cadre.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 330f))
            .apply { leftMargin = -bord; rightMargin = -bord; topMargin = -Ui.dp(this@DetailActivity, 32f); bottomMargin = Ui.dp(this@DetailActivity, 14f) }
        return cadre
    }

    // ── entête ──────────────────────────────────────────────────────────
    private fun entete(): LinearLayout {
        val l = Ui.ligne(this)
        val gauche = Ui.colonne(this)
        gauche.addView(Ui.etiquette(this, "Parc de mineurs"))
        total = Ui.valeur(this, "—", 34f, Ui.TEXTE)
        gauche.addView(total, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 8f) })
        sousTitre = Ui.texte(this, "…", 11.5f, Ui.TEXTE_2)
        gauche.addView(sousTitre, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 4f) })
        l.addView(gauche, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val droite = Ui.colonne(this)
        droite.gravity = Gravity.END
        piluleEtat = Ui.pilule(this, "—/—", Ui.TEXTE_2)
        droite.addView(piluleEtat, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.END })
        anneau = AnneauCharge(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@DetailActivity, 44f), Ui.dp(this@DetailActivity, 44f))
                .apply { gravity = Gravity.END; topMargin = Ui.dp(this@DetailActivity, 12f) }
        }
        droite.addView(anneau)
        droite.addView(Ui.texte(this, "du débit attendu", 9.5f, Ui.TEXTE_2), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.END; topMargin = Ui.dp(this@DetailActivity, 4f) })
        l.addView(droite)
        return l
    }

    // ── jauge de loterie ────────────────────────────────────────────────
    private fun carteLoterie(): LinearLayout {
        val c = Ui.colonne(this)
        val tete = Ui.ligne(this)
        tete.addView(Ui.etiquette(this, "Loterie · espérance d'un bloc"))
        tete.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        tete.addView(Ui.pilule(this, "solo", Ui.ORANGE))
        c.addView(tete)

        loterieTitre = Ui.valeur(this, "—", 20f, Ui.ORANGE)
        c.addView(loterieTitre, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 10f) })

        loterieSous = Ui.texte(this, "—", 12f, Ui.TEXTE_2)
        c.addView(loterieSous, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 3f) })

        jauge = JaugeLoterie(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@DetailActivity, 9f))
                .apply { topMargin = Ui.dp(this@DetailActivity, 16f) }
        }
        c.addView(jauge)

        jaugeLegende = Ui.texte(this, "échelle log · de ta première share à la difficulté réseau", 10f, Ui.TEXTE_3)
        c.addView(jaugeLegende, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 6f) })

        loteriePied = Ui.texte(this, "—", 11f, Ui.TEXTE_3)
        c.addView(loteriePied, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 12f) })

        // ce que ça coûte, à côté de ce que ça rapporte — et le fait que ça chauffe
        coutReel = Ui.texte(this, "", 10.5f, Ui.AMBRE)
        c.addView(coutReel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 6f) })

        return Ui.carteBoite(this, contenu = c)
    }

    // ── actions rapides ─────────────────────────────────────────────────
    private fun actionsRapides(): LinearLayout {
        val l = Ui.ligne(this)
        boutonVeille = Ui.bouton(this, libelleVeille()) { basculerVeille() }
        l.addView(boutonVeille, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = Ui.dp(this@DetailActivity, 8f) })
        l.addView(Ui.bouton(this, "Rechercher") { rechercher() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = Ui.dp(this@DetailActivity, 8f) })
        l.addView(Ui.bouton(this, "Pilotage", principal = true) {
            startActivity(Intent(this@DetailActivity, PilotageActivity::class.java))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        l.setPadding(0, 0, 0, Ui.dp(this@DetailActivity, 18f))
        return l
    }

    private fun libelleVeille(): String = Tr.t(if (Surveillance.actif(this)) "⚡ Veille active" else "Activer la veille")

    private fun piedDePage(): LinearLayout {
        val c = Ui.colonne(this)
        c.setPadding(0, Ui.dp(this, 6f), 0, 0)
        c.addView(Ui.separateur(this))

        val l = Ui.ligne(this)
        l.addView(Ui.etiquette(this, "Source"))
        val champ = EditText(this).apply {
            setText(MinersApi.url(this@DetailActivity))
            hint = "facultatif : " + MinersApi.EXEMPLE_URL
            setTextColor(Ui.TEXTE)
            setHintTextColor(Ui.TEXTE_3)
            textSize = 11.5f
            setSingleLine(true)
            typeface = Ui.mono(this@DetailActivity)
            background = Ui.forme(this@DetailActivity, 8f, 0xFF10161D.toInt(), Ui.BORDURE)
            setPadding(Ui.dp(this@DetailActivity, 10f), Ui.dp(this@DetailActivity, 9f),
                       Ui.dp(this@DetailActivity, 10f), Ui.dp(this@DetailActivity, 9f))
        }
        l.addView(champ, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginStart = Ui.dp(this@DetailActivity, 10f) })
        l.addView(Ui.bouton(this, "OK") {
            MinersApi.setUrl(this@DetailActivity, champ.text.toString())
            relancerWidget(); charger(); toast("Adresse enregistrée")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = Ui.dp(this@DetailActivity, 8f) })
        c.addView(l)

        // ── second chemin : joindre le parc hors du réseau local ──
        val l2 = Ui.ligne(this)
        l2.setPadding(0, Ui.dp(this, 10f), 0, 0)
        l2.addView(Ui.etiquette(this, "Hors wifi"))
        val distante = MinersApi.urlDistante(this)
        val champD = EditText(this).apply {
            setText(distante)
            hint = if (MinersApi.pushDefini(this@DetailActivity) || MinersApi.urlDistante(this@DetailActivity).isNotBlank())
                "parc distant accroché — colle un nouveau code pour changer"
            else "code d'appairage (ntfy:… ou https://…)"
            setTextColor(Ui.TEXTE)
            setHintTextColor(Ui.TEXTE_3)
            textSize = 11.5f
            setSingleLine(true)
            typeface = Ui.mono(this@DetailActivity)
            background = Ui.forme(this@DetailActivity, 8f, 0xFF10161D.toInt(), Ui.BORDURE)
            setPadding(Ui.dp(this@DetailActivity, 10f), Ui.dp(this@DetailActivity, 9f),
                       Ui.dp(this@DetailActivity, 10f), Ui.dp(this@DetailActivity, 9f))
        }
        l2.addView(champD, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginStart = Ui.dp(this@DetailActivity, 10f) })
        l2.addView(Ui.bouton(this, "OK") {
            if (MinersApi.appairer(this@DetailActivity, champD.text.toString())) {
                relancerWidget(); charger()
                toast(if (champD.text.toString().isBlank()) "Parc distant détaché" else "Parc accroché — plus rien à faire")
            } else {
                toast("Code non reconnu : attendu http(s)://… ou http(s)://…#jeton")
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = Ui.dp(this@DetailActivity, 8f) })
        c.addView(l2)
        c.addView(Ui.texte(this,
            "Une seule saisie : ensuite l'app interroge le réseau local d'abord, puis l'adresse " +
                "distante, et retient celle qui répond. Champ vide = parc distant détaché.",
            10f, Ui.TEXTE_3), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@DetailActivity, 5f) })

        c.addView(Ui.texte(this,
            "MAX = meilleure share de la session (k = milliers, M = millions, G = milliards de difficulté). " +
                "La difficulté réseau, elle, se compte en centaines de milliards de milliards.",
            10f, Ui.TEXTE_3), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@DetailActivity, 14f) })

        val actions = Ui.ligne(this)
        actions.setPadding(0, Ui.dp(this, 10f), 0, 0)
        actions.addView(Ui.bouton(this, "Ajouter le widget") { demanderAjoutWidget() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = Ui.dp(this@DetailActivity, 8f) })
        actions.addView(Ui.bouton(this, "↻ Actualiser") { relancerWidget(); charger(); toast("Actualisé") },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(Ui.bouton(this, "Mettre à jour", principal = true) { verifierMiseAJour(manuel = true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = Ui.dp(this@DetailActivity, 8f) })
        c.addView(actions)

        // seconde rangée : historique long et seuils d'alerte
        val ecrans = Ui.ligne(this)
        ecrans.setPadding(0, Ui.dp(this, 8f), 0, 0)
        ecrans.addView(Ui.bouton(this, "Historique") {
            startActivity(Intent(this, HistoriqueActivity::class.java))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = Ui.dp(this@DetailActivity, 8f) })
        ecrans.addView(Ui.bouton(this, "Découpes") {
            startActivity(Intent(this, CoupesActivity::class.java))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = Ui.dp(this@DetailActivity, 8f) })
        ecrans.addView(Ui.bouton(this, "Seuils d'alerte") {
            startActivity(Intent(this, ReglagesActivity::class.java))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(ecrans)
        c.addView(Ui.bouton(this, "⚙ Règles") {
            startActivity(Intent(this, ReglesActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@DetailActivity, 8f) })
        c.addView(Ui.bouton(this, "Journal en direct") {
            startActivity(Intent(this, JournalActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@DetailActivity, 8f) })
        c.addView(Ui.bouton(this, "Fond d'écran animé") {
            try {
                startActivity(Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    android.content.ComponentName(this, FondAnime::class.java)))
            } catch (e: Exception) {
                startActivity(Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = Ui.dp(this@DetailActivity, 8f) })
        return c
    }

    // ── actions ─────────────────────────────────────────────────────────
    private fun basculerVeille() {
        val actif = !Surveillance.actif(this)
        Surveillance.basculer(this, actif)
        boutonVeille.text = libelleVeille()
        toast(if (actif) "Veille activée — alerte si un mineur décroche" else "Veille désactivée")
        if (actif) demanderNotifications()
    }

    /**
     * Mise à jour depuis la release GitHub. Rien ne s'installe sans un geste : on télécharge, puis
     * on ouvre l'installeur système (Android impose sa propre confirmation).
     */
    private fun verifierMiseAJour(manuel: Boolean) {
        if (manuel) toast("Recherche d'une nouvelle version…")
        Thread {
            val derniere = MiseAJour.derniere()
            if (derniere == null || !MiseAJour.plusRécente(derniere.tag)) {
                if (manuel) handler.post { toast("Tu es déjà sur la dernière version (" + BuildConfig.VERSION_NAME + ")") }
                return@Thread
            }
            if (!manuel) {
                handler.post { toast("Version " + derniere.tag + " disponible") }
            }
            val fichier = MiseAJour.telecharger(this, derniere)
            handler.post {
                if (fichier == null) {
                    toast("Téléchargement impossible — ouvre la release sur GitHub")
                    return@post
                }
                if (!MiseAJour.peutInstaller(this)) {
                    toast("Autorise « installer des applis inconnues » pour Mineurs, puis relance")
                    MiseAJour.demanderPermissionInstallation(this)
                    return@post
                }
                val lance = MiseAJour.installer(this, fichier)
                toast(if (lance) "Confirme l'installation de la " + derniere.tag else "Lanceur d'installation indisponible")
            }
        }.start()
    }

    private fun rechercher() {
        toast("Recherche sur le réseau local…")
        Thread {
            val trouve = Decouverte.scanner()
            if (trouve.isNotEmpty()) Decouverte.enregistrer(this, trouve)
            handler.post {
                toast(if (trouve.isEmpty()) "Aucun mineur trouvé" else "${trouve.size} mineur(s) trouvé(s)")
                relancerWidget(); charger()
            }
        }.start()
    }

    private fun demanderNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !Surveillance.notificationsAutorisees(this)) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun demanderAjoutWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && mgr.isRequestPinAppWidgetSupported) {
            val ok = mgr.requestPinAppWidget(ComponentName(this, MinersWidget::class.java), null, null)
            toast(if (ok) "Confirme l'ajout sur l'écran d'accueil" else "Appui long sur le bureau → Widgets → Mineurs")
        } else toast("Appui long sur le bureau → Widgets → Mineurs")
    }

    override fun onResume() {
        super.onResume()
        vivant = true
        boutonVeille.text = libelleVeille()
        handler.post(rafraichisseur)
        // au plus une vérification de version toutes les 6 heures
        val prefs = getSharedPreferences("widget_mineurs", MODE_PRIVATE)
        val dernier = prefs.getLong("maj_verifiee", 0L)
        if (System.currentTimeMillis() / 1000L - dernier > 6 * 3600) {
            prefs.edit().putLong("maj_verifiee", System.currentTimeMillis() / 1000L).apply()
            verifierMiseAJour(manuel = false)
        }
    }

    override fun onPause() {
        vivant = false
        handler.removeCallbacks(rafraichisseur)
        super.onPause()
    }

    private fun charger() {
        Dialogue.charger(this)
        Thread {
            val json = Collecte.obtenir(this)
            if (json != null) {
                MinersApi.cache(this, json)
                val declenchees = Regles.evaluer(this, json)
                if (declenchees.isNotEmpty()) {
                    val avis = declenchees.first()
                    handler.post { toast(avis) }
                }
            }
            val aAfficher = json ?: MinersApi.cached(this)
            Controles.verifierRetourAuto(this, aAfficher ?: JSONObject())?.let { avis ->
                handler.post { toast(avis) }
            }
            val reseau = Reseau.obtenir(this, forcer = true)
            handler.post { afficher(aAfficher, reseau) }
        }.start()
    }

    private fun afficher(json: JSONObject?, reseau: Reseau.Chiffres?) {
        window.decorView.post { Tr.arbre(window.decorView) }
        corps.removeAllViews()
        if (json == null) {
            total.text = "—"
            sousTitre.text = "aucun mineur connu"
            piluleEtat.text = "HORS LIGNE"
            piluleEtat.setTextColor(Ui.AMBRE)
            anneau.ratio = 0.0
            anneau.perime = false
            loterieTitre.text = "—"
            loterieSous.text = "lance une recherche pour trouver ton parc"
            loteriePied.text = ""
            coutReel.text = ""
            jauge.fraction = 0.0
            val c = Ui.colonne(this)
            c.addView(Ui.texte(this, "Aucune machine pour l'instant.", 13f, Ui.TEXTE))
            c.addView(Ui.texte(this,
                "Appuie sur « Rechercher » : le téléphone balaie le réseau local et garde la liste. " +
                    "Un agrégateur n'est utile que pour l'historique long, il se déclare en bas.",
                11.5f, Ui.TEXTE_3), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@DetailActivity, 6f) })
            corps.addView(Ui.carteBoite(this, contenu = c))
            return
        }

        val parc = json.optInt("parc", 0)
        val enLigne = json.optInt("en_ligne", 0)
        val age = (System.currentTimeMillis() / 1000L) - json.optLong("genere", 0L)
        val direct = json.optString("source", "") == "direct"

        // Le total doit être la somme de CE QUI EST AFFICHÉ : une machine muette garde sa dernière
        // valeur sur sa carte, donc elle compte. Sinon le grand chiffre annonce « 0 TH/s » au-dessus
        // de tuiles qui montrent 20 TH/s — un zéro est une affirmation, et elle est fausse.
        val arrMachines = json.optJSONArray("mineurs")
        val nbMuettes = MinersApi.muettes(arrMachines)
        val totalThs = if (nbMuettes > 0) MinersApi.totalConnu(arrMachines)
                       else json.optDouble("total_ths", 0.0)
        val perime = nbMuettes > 0

        // l'unité plus petite que le nombre : le chiffre domine
        total.text = android.text.SpannableString(MinersApi.deux(totalThs) + " TH/s").apply {
            val i = MinersApi.deux(totalThs).length
            setSpan(android.text.style.RelativeSizeSpan(0.42f), i, length, 0)
            setSpan(android.text.style.ForegroundColorSpan(Ui.TEXTE_2), i, length, 0)
        }
        // ce qui n'est plus frais est dit AVANT la source : c'est l'information qui manquait
        val fraicheur = when {
            enLigne == 0 && parc > 0 -> if (Tr.anglais()) "no miner online · last known values"
                                       else "aucun mineur en ligne · dernières valeurs connues"
            perime -> if (Tr.anglais()) "$nbMuettes silent · last known values"
                      else "$nbMuettes muettes · dernières valeurs connues"
            else -> if (age >= 0) MinersApi.age(age) else ""
        }
        sousTitre.text = fraicheur + when {
            direct -> " · découverte directe"
            MinersApi.source(this) == "push" -> " · ⇄ push"
            MinersApi.source(this) == "distant" -> " · ⇄ distant"
            else -> " · agrégateur"
        }
        if (perime) total.setTextColor(Ui.TEXTE_2) else total.setTextColor(Ui.TEXTE)
        piluleEtat.text = "$enLigne/$parc en ligne"
        piluleEtat.setTextColor(if (enLigne == parc && parc > 0) Ui.VERT else Ui.AMBRE)

        var attendu = 0.0
        var meilleure = 0.0
        val arr = json.optJSONArray("mineurs")
        if (arr != null) for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            attendu += m.optDouble("attendu_ths", 0.0)
            if (m.optDouble("best_session", 0.0) > meilleure) meilleure = m.optDouble("best_session", 0.0)
        }
        anneau.ratio = MinersApi.chargeParc(arr, parc, enLigne, inclureMuettes = perime)
        anneau.perime = perime
        anneau.libelle = MinersApi.entier(anneau.ratio * 100) + "%"

        // trou noir : particules = shares apparues depuis le relevé précédent (jamais inventées)
        val genere = json.optLong("genere", 0L)
        if (genere != dernierRelevePresente) {
            var dAcc = 0; var dRej = 0; var record = false
            if (arr != null) for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val id = m.optString("id")
                val acc = m.optInt("acc", -1); val rej = m.optInt("rej", -1); val best = m.optDouble("best_session", 0.0)
                accPrecedent[id]?.let { if (acc >= it) dAcc += acc - it }      // compteur remis à zéro = redémarrage
                rejPrecedent[id]?.let { if (rej >= it) dRej += rej - it }
                bestPrecedent[id]?.let { if (best > it && it > 0) record = true }
                if (acc >= 0) accPrecedent[id] = acc
                if (rej >= 0) rejPrecedent[id] = rej
                if (best > 0) bestPrecedent[id] = maxOf(best, bestPrecedent[id] ?: 0.0)
            }
            horizon.alimenter(totalThs, anneau.ratio, dAcc, dRej)
            if (record) { horizon.onde(Ui.ORANGE); Evenement.vibrer(this, longue = false) }
            if (reseau != null && reseau.difficulte > 0 && meilleure >= reseau.difficulte) Evenement.bloc(this, apercu = false)
            dernierRelevePresente = genere
        }

        if (reseau != null && reseau.difficulte > 0 && totalThs > 0) {
            val spb = Reseau.secondesParBloc(reseau.difficulte, totalThs)
            val chance = Reseau.chanceParAn(spb)
            loterieTitre.text = "1 BLOC / " + Reseau.duree(spb)
            loterieSous.text = String.format(Tr.locale(), "%.2f", chance) +
                " % de chance par an · ≈" + MinersApi.entier(Reseau.satsParJour(spb)) + " sats/jour attendus"
            val jackpot = if (reseau.prixUsd > 0)
                "JACKPOT ${MinersApi.recompense()} BTC ≈ " + MinersApi.entier(3.125 * reseau.prixUsd) + " $"
            else "JACKPOT ${MinersApi.recompense()} BTC"
            val facteur = Reseau.facteur(reseau.difficulte, meilleure)
            loteriePied.text = jackpot + "  ·  meilleure share = 1/" +
                (if (facteur > 0) MinersApi.entier(facteur) else "—") + " de la difficulté"

            val wattsParc = json.optDouble("total_watts", 0.0)
            val bilan = Cout.bilan(this, wattsParc, Reseau.satsParJour(spb), reseau.prixUsd)
            coutReel.text = if (bilan != null) Cout.phrase(this, bilan) else ""
            coutReel.visibility = if (bilan != null) android.view.View.VISIBLE else android.view.View.GONE
            jauge.fraction = if (meilleure > 0) {
                val log = Math.log10(meilleure / reseau.difficulte)
                ((log + 12.0) / 12.0).coerceIn(0.02, 1.0)
            } else 0.0
        } else {
            loterieTitre.text = "RÉSEAU INCONNU"
            loterieSous.text = "difficulté indisponible — pas de connexion Internet"
            loteriePied.text = "meilleure share : " + MinersApi.diff(meilleure)
            jauge.fraction = 0.0
        }

        if (arr != null) for (i in 0 until arr.length()) {
            corps.addView(carteMachine(arr.optJSONObject(i) ?: continue, json.optJSONObject("historique")))
        }
    }

    // ── carte d'une machine ─────────────────────────────────────────────
    private fun carteMachine(m: JSONObject, historique: JSONObject?): LinearLayout {
        val c = Ui.colonne(this)
        val enLigne = m.optBoolean("online", false)
        val nom = m.optString("nom", m.optString("id")).uppercase()

        val tete = Ui.ligne(this)
        tete.addView(Ui.point(this, Dialogue.teinte(m)))
        tete.addView(Ui.valeur(this, nom, 12.5f, Ui.TEXTE, mono = false), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = Ui.dp(this@DetailActivity, 8f) })
        tete.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        val souci = Dialogue.diagnostic(m)
        tete.addView(Ui.pilule(this, if (souci == null && enLigne) "ok" else if (!enLigne) "muet" else "à voir",
            if (souci == null && enLigne) Ui.VERT else Ui.AMBRE))
        c.addView(tete)

        val chiffres = Ui.ligne(this)
        chiffres.setPadding(0, Ui.dp(this, 12f), 0, 0)
        chiffres.addView(Ui.valeur(this, MinersApi.deux(m.optDouble("ths", 0.0)), 24f,
            if (enLigne) Ui.TEXTE else Ui.TEXTE_3))
        chiffres.addView(Ui.texte(this, " TH/s", 11f, Ui.TEXTE_3), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = Ui.dp(this@DetailActivity, 5f) })
        chiffres.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        chiffres.addView(Ui.pilule(this, "MAX " + MinersApi.diff(m.optDouble("best_session", 0.0)),
            if (m.optDouble("best_session", 0.0) >= 1e9) Ui.ORANGE else Ui.TEXTE_2))
        c.addView(chiffres)

        val mesures = Ui.ligne(this)
        mesures.setPadding(0, Ui.dp(this, 14f), 0, 0)
        fun mesure(cle: String, valeur: String) {
            val b = Ui.colonne(this)
            b.addView(Ui.etiquette(this, cle))
            b.addView(Ui.valeur(this, valeur, 12f, Ui.TEXTE_2), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@DetailActivity, 4f) })
            mesures.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        mesure("acceptées", m.optInt("acc").toString())
        mesure("rejetées", m.optInt("rej").toString())
        val t = m.optDouble("temp_c", 0.0)
        mesure("temp.", if (t > 0) MinersApi.entier(t) + " °C" else "—")
        val w = m.optDouble("watts", 0.0)
        mesure("puissance", if (w > 0) MinersApi.watts(m) else "—")
        mesure("erreurs", if (m.has("hw")) m.optInt("hw").toString() else "—")
        c.addView(mesures)

        // le pool sur sa propre ligne : une colonne de 5 est trop étroite pour un nom de domaine
        val lignePool = Ui.ligne(this)
        lignePool.setPadding(0, Ui.dp(this, 10f), 0, 0)
        lignePool.addView(Ui.etiquette(this, "pool"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val nomPool = Ui.texte(this, m.optString("pool", "—").ifBlank { "—" }, 11f, Ui.TEXTE_2)
        nomPool.maxLines = 1
        nomPool.ellipsize = android.text.TextUtils.TruncateAt.END
        lignePool.addView(nomPool, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginStart = Ui.dp(this@DetailActivity, 10f) })
        c.addView(lignePool)

        val serie = ArrayList<Double>()
        historique?.optJSONArray(m.optString("id"))?.let { h ->
            for (k in 0 until h.length()) serie.add(h.optDouble(k, 0.0))
        }
        c.addView(ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@DetailActivity, 32f))
                .apply { topMargin = Ui.dp(this@DetailActivity, 14f) }
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(Effets.courbe(this@DetailActivity, serie, enLigne && m.optDouble("ths", 0.0) > 0.0))
        })

        if (souci != null) {
            c.addView(Ui.texte(this, "⚠ " + souci, 11.5f, Ui.AMBRE), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@DetailActivity, 10f) })
        }

        val versPilotage = {
            startActivity(Intent(this@DetailActivity, PilotageActivity::class.java)
                .putExtra("machine", m.optString("id"))
                .putExtra("ip", m.optString("ip")))
        }
        tete.addView(Ui.valeur(this, "›", 18f, Ui.TEXTE_3), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = Ui.dp(this@DetailActivity, 8f) })
        c.isClickable = true
        // retour visuel au toucher, sans écraser le fond de la carte
        c.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x1FFFFFFF), null, null)
        c.setOnClickListener { versPilotage() }

        return Ui.carteBoite(this, contenu = c)
    }

    private fun relancerWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        val ids = mgr.getAppWidgetIds(ComponentName(this, MinersWidget::class.java))
        if (ids.isNotEmpty()) sendBroadcast(
            Intent(this, MinersWidget::class.java).setAction(MinersWidget.ACTION_REFRESH)
        )
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, Tr.t(msg), android.widget.Toast.LENGTH_SHORT).show()
    }
}
