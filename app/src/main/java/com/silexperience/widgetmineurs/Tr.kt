package com.silexperience.widgetmineurs

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RemoteViews
import android.widget.TextView
import java.util.Locale

/**
 * Traduction à l'affichage. Le français est la langue source ; tout téléphone qui n'est pas en
 * français reçoit l'anglais. Pas de strings.xml : l'interface est construite en code (aucune
 * dépendance), donc la traduction se branche aux points de sortie — fonctions de [Ui], toasts,
 * dialogues, widget — et une chaîne inconnue passe telle quelle plutôt que de disparaître.
 *
 * 1. correspondance exacte (insensible à la casse, la casse d'origine est reproduite) ;
 * 2. sinon remplacement par fragments, du plus long au plus court, pour les chaînes composées
 *    (« 62 % DU DÉBIT ATTENDU », « MUET DEPUIS 12 MIN »).
 */
object Tr {

    @Volatile var forcer: String? = null   // "fr" / "en" pour les tests ; null = langue du téléphone

    fun anglais(): Boolean = (forcer ?: Locale.getDefault().language) != "fr"

    /** Format des nombres assorti à la langue : 37,60 et 1 629 en français, 37.60 et 1,629 en anglais. */
    fun locale(): Locale = if (anglais()) Locale.US else Locale.FRANCE

    private val exact: Map<String, String> = mapOf(
        // ── tableau de bord ──
        "Parc de mineurs" to "Mining fleet",
        "Alertes du parc" to "Fleet alerts",
        "Activer la veille" to "Enable watch",
        "⚡ Veille active" to "⚡ Watch on",
        "Veille activée — alerte si un mineur décroche" to "Watch on — alert if a miner drops",
        "Veille désactivée" to "Watch off",
        "Ajouter le widget" to "Add the widget",
        "Confirme l'ajout sur l'écran d'accueil" to "Confirm on the home screen",
        "Appui long sur le bureau → Widgets → Mineurs" to "Long-press the home screen → Widgets → Miners",
        "Actualisé" to "Refreshed",
        "↻ Actualiser" to "↻ Refresh",
        "Adresse enregistrée" to "Address saved",
        "Rechercher" to "Scan",
        "Recherche sur le réseau local…" to "Scanning the local network…",
        "Aucun mineur trouvé" to "No miner found",
        "Aucune machine connue." to "No known machine.",
        "Aucune machine pour l'instant." to "No machine yet.",
        "Lance une recherche depuis le tableau de bord." to "Start a scan from the dashboard.",
        "Appuie sur « Rechercher » : le téléphone balaie le réseau local et garde la liste." to
            "Tap “Scan”: the phone sweeps the local network and keeps the list.",
        "Un agrégateur n'est utile que pour l'historique long, il se déclare en bas." to
            "An aggregator is only needed for long history; set it at the bottom.",
        "Ouvrir l'app → Rechercher mes mineurs" to "Open the app → Scan for my miners",
        "lance une recherche pour trouver ton parc" to "run a scan to find your fleet",
        "aucun mineur" to "no miner",
        "aucun mineur connu" to "no known miner",
        "puissance" to "power",
        "erreurs" to "errors",
        "aucune donnée" to "no data",
        "Mineurs" to "Miners",
        "Pilotage" to "Control",
        "Historique" to "History",
        "Réglages" to "Settings",
        "découverte directe" to "direct discovery",
        "agrégateur" to "aggregator",
        "MAX = meilleure share de la session (k = milliers, M = millions, G = milliards de difficulté)." to
            "MAX = best share this session (k = thousand, M = million, G = billion difficulty).",
        "La difficulté réseau, elle, se compte en centaines de milliards de milliards." to
            "Network difficulty is counted in hundreds of billions of billions.",
        "Loterie · espérance d'un bloc" to "Lottery · expected time to a block",
        "échelle log · de ta première share à la difficulté réseau" to "log scale · from your first share to network difficulty",
        "loterie indisponible hors ligne" to "lottery unavailable offline",
        "difficulté indisponible — pas de connexion Internet" to "difficulty unavailable — no Internet connection",
        "Machine muette, surchauffe, débit effondré" to "Silent machine, overheating, collapsed hashrate",
        "Débit du parc" to "Fleet hashrate",
        "Total du parc" to "Fleet total",
        // ── mesures ──
        "acceptées" to "accepted",
        "rejetées" to "rejected",
        "REJETÉES" to "REJECTED",
        "température" to "temperature",
        "temp." to "temp.",
        "débit th/s" to "th/s",
        "ventilo t/min" to "fan rpm",
        "du débit attendu" to "of expected hashrate",
        "meilleure share" to "best share",
        "◆ best session" to "◆ session best",
        "HORS LIGNE" to "OFFLINE",
        "à voir" to "check",
        "RÉSEAU INCONNU" to "UNKNOWN NETWORK",
        // ── pilotage ──
        "Réglages fins" to "Fine tuning",
        "Affiner : fréquence · tension · ventilation" to "Tune: frequency · voltage · fan",
        "fréquence" to "frequency",
        "tension" to "voltage",
        "Ventilation automatique" to "Automatic fan",
        "Overclock activé" to "Overclock enabled",
        "Appliquer" to "Apply",
        "Annuler" to "Cancel",
        "Basculer" to "Switch",
        "Basculer de pool" to "Switch pool",
        "Basculer de pool ?" to "Switch pool?",
        "À utiliser quand le pool principal ne répond plus." to "Use when the main pool stops responding.",
        "La machine passe sur son pool de secours, et le principal devient le secours." to
            "The machine moves to its backup pool, and the main pool becomes the backup.",
        "Le minage s'arrête une trentaine de secondes puis reprend. Aucun risque pour le matériel." to
            "Mining stops for about thirty seconds, then resumes. No risk to the hardware.",
        "Passer en mode réel" to "Switch to live mode",
        "Passer en mode réel ?" to "Switch to live mode?",
        "Oui, mode réel" to "Yes, live mode",
        "Mode réel activé" to "Live mode on",
        "Repasser en mode à blanc" to "Back to dry-run mode",
        "Retour au mode à blanc" to "Back to dry-run",
        "MODE RÉEL ACTIVÉ" to "LIVE MODE ON",
        "MODE À BLANC ACTIVÉ" to "DRY-RUN MODE ON",
        "RÉEL" to "LIVE",
        "À BLANC" to "DRY RUN",
        "RÉGLAGES" to "SETTINGS",
        "À partir de maintenant, les réglages appliqués seront écrits sur tes machines." to
            "From now on, applied settings will be written to your machines.",
        "Les garde-fous restent : bornes constructeur, retour arrière automatique si" to
            "Safeguards stay on: vendor limits, automatic rollback if",
        "ça chauffe ou si le débit s'effondre, et journal complet." to "it overheats or hashrate collapses, and a full log.",
        "Bornes constructeur appliquées. Si la température atteint 80 °C ou si le débit passe" to
            "Vendor limits applied. If temperature reaches 80 °C or hashrate drops",
        "sous 70 % de l'attendu dans les 10 minutes, l'app restaure l'état précédent." to
            "below 70 % of expected within 10 minutes, the app restores the previous state.",
        "Réglages fins non câblés sur ce firmware : fréquence et tension passent par" to
            "Fine tuning isn't wired for this firmware: frequency and voltage go through",
        "l'API du constructeur, qui exige un mot de passe ou un jeton." to "the vendor API, which requires a password or token.",
        "Braiins : Miner → Restart ; Vnish : Mining → Restart" to "Braiins: Miner → Restart; Vnish: Mining → Restart",
        "Journal des écritures" to "Write log",
        "Rien pour l'instant : aucune écriture n'a été tentée." to "Nothing yet: no write has been attempted.",
        "↩  Annuler la dernière modification" to "↩  Undo last change",
        "aucun réglage à annuler" to "nothing to undo",
        "Machine introuvable dans le parc actuel." to "Machine not found in the current fleet.",
        "Lecture des réglages impossible" to "Could not read settings",
        "Rien n'a changé" to "Nothing changed",
        "rien à changer" to "nothing to change",
        "Identifiants Braiins" to "Braiins credentials",
        "Identifiants ✓" to "Credentials ✓",
        "Identifiants supprimés" to "Credentials removed",
        "Identifiants Braiins enregistrés sur ce téléphone (chiffrés) : redémarrage et diagnostic actifs." to
            "Braiins credentials stored on this phone (encrypted): restart and diagnostics enabled.",
        "Braiins OS refuse les écritures sur le port 4028. Enregistre ses identifiants pour redémarrer le minage et lire la cause d'un arrêt." to
            "Braiins OS refuses writes on port 4028. Save its credentials to restart mining and read why it stopped.",
        "Chiffré par le Keystore du téléphone, jamais envoyé ailleurs qu'à la machine." to
            "Encrypted by the phone's Keystore, never sent anywhere but the machine.",
        "Tester et enregistrer" to "Test and save",
        "Oublier" to "Forget",
        "utilisateur" to "username",
        "mot de passe" to "password",
        "Accepté par la machine — enregistré" to "Accepted by the machine — saved",
        "Pourquoi il s'arrête ?" to "Why did it stop?",
        "Lecture du journal de la machine…" to "Reading the machine log…",
        "Aucune erreur signalée par la machine." to "No error reported by the machine.",
        "identifiants acceptés" to "credentials accepted",
        "identifiants refusés" to "credentials rejected",
        "machine injoignable" to "machine unreachable",
        "minage relancé" to "mining restarted",
        "redémarrage lancé" to "restart sent",
        "redémarrage accepté par la machine" to "restart accepted by the machine",
        "pool de secours activé" to "backup pool enabled",
        "aucun pool de secours configuré" to "no backup pool configured",
        "à blanc — rien n'a été envoyé" to "dry run — nothing was sent",
        "à blanc — restart non envoyé" to "dry run — restart not sent",
        "à blanc — redémarrage non envoyé" to "dry run — restart not sent",
        "à blanc — switchpool non envoyé" to "dry run — switchpool not sent",
        "à blanc — PUT /api/v1/actions/restart non envoyé" to "dry run — PUT /api/v1/actions/restart not sent",
        "ce firmware n'accepte pas d'écriture sur le port 4028 — passe par son interface web" to
            "this firmware accepts no writes on port 4028 — use its web interface",
        "API REST absente (Braiins OS trop ancien ?)" to "REST API missing (Braiins OS too old?)",
        // ── réglages / historique ──
        "Seuils d'alerte" to "Alert thresholds",
        "Seuils enregistrés" to "Thresholds saved",
        "Température d'alerte" to "Alert temperature",
        "Machine muette après" to "Machine silent after",
        "Débit minimum" to "Minimum hashrate",
        "Rejets tolérés" to "Tolerated rejects",
        "Valeurs par défaut" to "Defaults",
        "Enregistrer" to "Save",
        "Notifier les nouveaux records de meilleure share" to "Notify new best-share records",
        "Ces seuils colorent les tuiles du widget et déclenchent les notifications de veille." to
            "These thresholds color the widget tiles and trigger watch notifications.",
        "Le veilleur côté machine (Telegram) garde ses propres valeurs." to "The server-side watcher (Telegram) keeps its own values.",
        "% de l'attendu" to "% of expected",
        "°C" to "°C", "min" to "min", "%" to "%",
        "7 jours" to "7 days",
        "aucun agrégateur déclaré" to "no aggregator set",
        "agrégateur injoignable" to "aggregator unreachable",
        "pas encore de mesures sur cette période" to "no data for this period yet",
        "L'historique long vient de l'agrégateur." to "Long history comes from the aggregator.",
        "En découverte directe, le téléphone ne garde que ce qu'il a vu (30 dernières mesures). " +
            "Déclare l'adresse d'un agrégateur sur le tableau de bord pour 7 jours d'historique." to
            "In direct discovery the phone only keeps what it has seen (last 30 readings). " +
            "Set an aggregator address on the dashboard for 7 days of history.",
        "moyenne" to "average",
        "couverture" to "coverage",
        "silences" to "silent",
        "de la période" to "of the period",
        // phrases isolées des messages concaténés (traduction phrase par phrase)
        "Bornes constructeur appliquées." to "Vendor limits applied.",
        "Si la température atteint 80 °C ou si le débit passe sous 70 % de l'attendu dans les 10 minutes, l'app restaure l'état précédent." to
            "If temperature reaches 80 °C or hashrate drops below 70 % of expected within 10 minutes, the app restores the previous state.",
        "Réglages fins non câblés sur ce firmware : fréquence et tension passent par l'API du constructeur, qui exige un mot de passe ou un jeton." to
            "Fine tuning isn't wired for this firmware: frequency and voltage go through the vendor API, which requires a password or token.",
        "À partir de maintenant, les réglages appliqués seront écrits sur tes machines." to
            "From now on, applied settings will be written to your machines.",
        "Les garde-fous restent : bornes constructeur, retour arrière automatique si ça chauffe ou si le débit s'effondre, et journal complet." to
            "Safeguards stay on: vendor limits, automatic rollback if it overheats or hashrate collapses, and a full log.",
        "En découverte directe, le téléphone ne garde que ce qu'il a vu (30 dernières mesures)." to
            "In direct discovery the phone only keeps what it has seen (last 30 readings).",
        "Déclare l'adresse d'un agrégateur sur le tableau de bord pour 7 jours d'historique." to
            "Set an aggregator address on the dashboard for 7 days of history.",
        "Ces seuils colorent les tuiles du widget et déclenchent les notifications de veille." to
            "These thresholds color the widget tiles and trigger watch notifications.",
        "Appuie sur « Rechercher » : le téléphone balaie le réseau local et garde la liste." to
            "Tap “Scan”: the phone sweeps the local network and keeps the list.",
        "La machine passe sur son pool de secours, et le principal devient le secours." to
            "The machine moves to its backup pool, and the main pool becomes the backup.",
        "historique depuis" to "history since",
        // ── mises à jour ──
        "Mettre à jour" to "Update",
        "Recherche d'une nouvelle version…" to "Checking for a new version…",
        "Téléchargement impossible — ouvre la release sur GitHub" to "Download failed — open the release on GitHub",
        "Lanceur d'installation indisponible" to "Installer unavailable",
        "Autorise « installer des applis inconnues » pour Mineurs, puis relance" to
            "Allow “install unknown apps” for Miners, then retry",
        // ── notifications ──
        "🏆 Nouveau record" to "🏆 New record",
        "BLOC TROUVÉ" to "BLOCK FOUND",
        "+ frais · en solo, tout est à toi" to "+ fees · solo, it's all yours",
        "Touchez pour fermer" to "Tap to close",
        "aperçu" to "preview",
        "aperçu — aucun bloc trouvé" to "preview — no block found",
        "erreur d'affichage" to "display error",
        "aucun mineur connu" to "no known miner",
        "puissance" to "power",
        "erreurs" to "errors",
        "HORS LIGNE" to "OFFLINE",
        "Activer la veille" to "Enable watch",
        "SOURCE" to "SOURCE",
        "OK" to "OK",
        // ── écran Règles (automatisation) ──
        "Automatisation" to "Automation",
        "Règles" to "Rules",
        "aucune armée" to "none armed",
        "1 armée" to "1 armed",
        "2 armées" to "2 armed",
        "3 armées" to "3 armed",
        "4 armées" to "4 armed",
        "Maintenant" to "Now",
        "Pilotables" to "Controllable",
        "Heures EDF" to "EDF hours",
        "Heures pleines — réduit" to "Peak hours — reduced",
        "Heures creuses — à fond" to "Off-peak — full",
        "Aucune règle active" to "No rule active",
        "Week-end et jours fériés à fond · réduit en semaine" to
            "Full on weekends and public holidays · reduced on weekdays",
        "réduit à 70 % en heures pleines, pleine fréquence en heures creuses" to
            "70% in peak hours, full frequency in off-peak hours",
        "Facteur heures pleines" to "Peak-hours factor",
        "Début heures creuses" to "Off-peak start",
        "Fin heures creuses" to "Off-peak end",
        "Heures creuses en semaine (Option Heures Creuses + Week-end)" to
            "Off-peak hours on weekdays (Off-Peak + Week-End option)",
        "Il est" to "It is",
        "heures pleines — fréquence réduite" to "peak hours — reduced frequency",
        "heures creuses — pleine fréquence" to "off-peak — full frequency",
        "Heures Creuses + Week-end" to "Off-Peak + Week-End",
        "Week-end seul" to "Week-End only",
        "Le facteur heures pleines s'applique à la fréquence pleine de chaque machine AxeOS (mémorisée dès qu'elle est lue, jamais sous 400 MHz). Option Week-end seule : réduit du lundi au vendredi, à fond le week-end et les jours fériés. Heures Creuses + Week-end : les nuits creuses de semaine restent à fond. Le plafond de puissance alerte seulement ; le prix du kWh ne déclenche rien." to
            "The peak-hours factor applies to each AxeOS machine's full frequency (remembered as soon as it is read, never below 400 MHz). Week-End only: reduced Monday to Friday, full on weekends and public holidays. Off-Peak + Week-End: weekday off-peak nights also stay full. The power cap only alerts; the kWh price triggers nothing.",
        "Garde température" to "Temperature guard",
        "Pool mort" to "Dead pool",
        "Plafond de puissance" to "Power cap",
        "Température de garde" to "Guard temperature",
        "Facteur éco nuit" to "Night eco factor",
        "22:00 → 07:00 · AxeOS seulement" to "22:00 → 07:00 · AxeOS only",
        "fréquence à 70 %, restaurée au matin" to "frequency to 70%, restored in the morning",
        "≥ 74 °C pendant 5 min" to "≥ 74 °C for 5 min",
        "−50 MHz, puis retour au refroidissement" to "−50 MHz, then restored once cool",
        "0 TH/s et pool mort pendant 10 min" to "0 TH/s and dead pool for 10 min",
        "relance le minage" to "restarts mining",
        "parc au-dessus du plafond" to "fleet above the cap",
        "alerte seulement — aucune écriture" to "alert only — nothing written",
        "Journal des déclenchements" to "Trigger log",
        "Tout désarmer" to "Disarm all",
        "Rien pour l'instant. Une règle qui se déclenche s'inscrit ici." to
            "Nothing yet. A rule that fires is logged here.",
        "aucune machine AxeOS à régler" to "no AxeOS machine to tune",
        "fin de la plage éco — fréquences d'origine restaurées" to
            "eco window over — original frequencies restored",
        "parc repassé sous le plafond de puissance" to "fleet back under the power cap",
        "alerte seule — rien n'a été écrit" to "alert only — nothing was written",
        "Plage éco" to "Eco window",
        "il est" to "it is now",
        "armée" to "armed",
        "désarmée" to "disarmed",
        "tout désarmé" to "all disarmed",
        "appliquée à" to "applied to",
        "machine(s)" to "machine(s)",
        "ignorée(s)" to "skipped",
        "fin de plage" to "window over",
        "rendue(s) à leur fréquence" to "restored to their frequency",
        "refroidie" to "cooled down",
        "retour à" to "back to",
        "à 0 TH/s, pool mort" to "at 0 TH/s, dead pool",
        "retour sous le plafond" to "back under the cap",
        "parc à" to "fleet at",
        "plafond" to "cap",
        "moteur" to "engine",
        "Chaque règle se déclenche seule et laisse une trace. Toute écriture passe par le mode réel, reste bornée par les plafonds lus sur la machine, et revient en arrière si le débit chute sous 70 % de l'attendu en 10 min." to
            "Each rule fires on its own and leaves a trace. Every write goes through real mode, stays within the caps read from the machine, and rolls back if hashrate drops below 70% of expected within 10 min.",
        "Le facteur éco s'applique à la fréquence actuelle de chaque machine AxeOS, jamais sous 400 MHz. Le plafond de puissance ne coupe rien : il alerte." to
            "The eco factor applies to each AxeOS machine's current frequency, never below 400 MHz. The power cap cuts nothing: it only alerts.",
        "Une seule saisie : ensuite l'app interroge le réseau local d'abord, puis l'adresse distante, et retient celle qui répond. Champ vide = parc distant détaché." to
            "One entry only: after that the app tries the local network first, then the remote address, and keeps whichever answers. Empty field = remote fleet detached.",
        "Hors wifi" to "Off wifi",
        "Seuils" to "Thresholds",
        "Découpes" to "Dropouts",
        "Un épisode = une suite de relevés où la machine n'a pas répondu. La température indiquée est celle d'AVANT la découpe." to
            "An episode is a run of polls the machine did not answer. The temperature shown is the one BEFORE the dropout.",
        "Découpe" to "Dropout",
        "aucune découpe sur la période" to "no dropout in the period",
        "aucune" to "none",
        "aucune donnée de découpe" to "no dropout data",
        "le détail demande le réseau local : hors du foyer, seul le résumé poussé est disponible" to
            "the details need the local network: away from home only the pushed summary is available",
        "hors du réseau local — résumé poussé par le relais, 4 derniers jours" to
            "away from the local network — summary pushed by the relay, last 4 days",
        "trous d'agrégateur" to "aggregator gaps",
        "Trous d'agrégateur" to "Aggregator gaps",
        "le service ne relevait pas" to "the service was not polling",
        "lecture…" to "reading…",
        "Prix du kWh" to "Price per kWh",
        "Taux euro-dollar" to "EUR/USD rate",
        "Début plage éco" to "Eco window start",
        "Fin plage éco" to "Eco window end",
    )

    /** Fragments des chaînes composées, appliqués du plus long au plus court. */
    private val fragments: List<Pair<String, String>> = listOf(
        "POOL MORT · SECOURS OFF" to "POOL DEAD · BACKUP OFF",
        "POOL MORT · SANS SECOURS" to "POOL DEAD · NO BACKUP",
        "pool principal injoignable, secours désactivé" to "main pool unreachable, backup disabled",
        "pool principal injoignable, aucun secours" to "main pool unreachable, no backup",
        "pool principal injoignable" to "main pool unreachable",
        "0 TH/s — pool ou chaîne ?" to "0 TH/s — pool or hashboard?",
        "0 TH/S — POOL ?" to "0 TH/S — POOL?",
        "% DU DÉBIT ATTENDU" to "% OF EXPECTED",
        "% de chance par an · ≈" to "% chance per year · ≈",
        "sats/jour attendus" to "sats/day expected",
        "SATS/J" to "SATS/DAY",
        "%/AN" to "%/YR",
        "NOUVEAU RECORD · meilleure share" to "NEW RECORD · best share",
        "minage redémarré (en marche depuis" to "mining restarted (running for",
        "share(s) rejetée(s)" to "share(s) rejected",
        "rejetée(s)" to "rejected",
        "acceptées" to "accepted",
        "répond de nouveau" to "responding again",
        "pool vivant" to "pool alive",
        "secours disponible" to "backup available",
        "secours désactivé" to "backup disabled",
        "secours absent" to "no backup",
        "JOURNAL · EN DIRECT" to "LOG · LIVE",
        "HEURE" to "TIME",
        "DÉBIT" to "RATE",
        "connexion à l'agrégateur…" to "connecting to aggregator…",
        "le journal vient de l'agrégateur — aucun agrégateur déclaré" to "the log comes from the aggregator — none set",
        "relevé toutes les 20 s · " to "polled every 20 s · ",
        "Journal en direct" to "Live log",
        "Ordre actuel :" to "Current order:",
        "Après bascule :" to "After switch:",
        "Le minage redémarre (environ une minute)." to "Mining restarts (about a minute).",
        "désactivé" to "disabled",
        "pool basculé" to "pool switched",
        "aucun groupe de pools" to "no pool group",
        "aucun pool" to "no pool",
        "⚡ veille" to "⚡ watch",
        "Fond d'écran animé" to "Live wallpaper",
        "Activer le secours" to "Enable backup pool",
        "Le pool de secours est désactivé : la machine s'arrête si le principal tombe." to "Backup pool disabled: the machine stops if the main pool fails.",
        "secours activé" to "backup pool enabled",
        "1 BLOC /" to "1 BLOCK /",
        "DE LA DIFF" to "OF DIFF",
        "de la difficulté" to "of difficulty",
        "meilleure share = 1/" to "best share = 1/",
        "difficulté indisponible (pas de réseau) · best" to "difficulty unavailable (offline) · best",
        "VENTILO À L'ARRÊT" to "FAN STOPPED",
        "ventilateur à 0 tr/min" to "fan at 0 rpm",
        "POOL BASCULÉ" to "POOL SWITCHED",
        "RETOUR AUTOMATIQUE" to "AUTO ROLLBACK",
        "Retour arrière appliqué sur" to "Rollback applied on",
        "REDÉMARRAGE" to "RESTART",
        "pool mort" to "pool dead",
        "POOL MORT" to "POOL DEAD",
        "MUET DEPUIS" to "SILENT FOR",
        "muet depuis" to "silent for",
        "ne produit plus" to "stopped hashing",
        "ne répond plus" to "not responding",
        "sous-performe" to "underperforming",
        "débit sous 70 %" to "hashrate below 70 %",
        "sans ventilation" to "no cooling",
        "CHAUD" to "HOT",
        "Nouveau record" to "New record",
        "mineur(s) trouvé(s)" to "miner(s) found",
        "alertes sur le parc" to "fleet alerts",
        "Tu es déjà sur la dernière version" to "You already have the latest version",
        "Confirme l'installation de la" to "Confirm installation of",
        "facultatif :" to "optional:",
        "découverte directe" to "direct discovery",
        "agrégateur" to "aggregator",
        "plafond annoncé par la machine" to "limit reported by the machine",
        "plafond" to "limit",
        "non pris en charge" to "not supported",
        "connexion refusée (identifiants ?)" to "login refused (credentials?)",
        "refusé (HTTP" to "refused (HTTP",
        "appliqué (HTTP" to "applied (HTTP",
        "réponse HTTP" to "HTTP response",
        "réponse illisible" to "unreadable response",
        "lecture impossible" to "read failed",
        "état précédent illisible" to "previous state unreadable",
        "entrée sans état précédent" to "entry without previous state",
        "adresse absente de l'entrée" to "entry has no address",
        "TH/s pour" to "TH/s for",
        "Affiner" to "Tune",
        "(avant " to "(was ",
        "Redémarrer " to "Restart ",
        "Identifiants ·" to "Credentials ·",
        "ANS" to "YRS",
        "ans" to "yrs",
        " j" to " d",
        "à l'instant" to "just now",
        "Dernières erreurs" to "Latest errors",
        "Redémarrer" to "Restart",
        "en ligne" to "online",
    ).sortedByDescending { it.first.length }

    private val exactMinuscule: Map<String, String> by lazy {
        exact.entries.associate { it.key.lowercase(Locale.ROOT) to it.value }
    }

    fun t(source: CharSequence?): String {
        val s = source?.toString() ?: return ""
        if (s.isEmpty() || !anglais()) return s
        return brut(s).replace(Regex("(\\d) %"), "$1%")
    }

    private fun brut(s: String): String {
        exact[s]?.let { return it }
        exactMinuscule[s.lowercase(Locale.ROOT)]?.let { return calquerCasse(s, it) }
        // message fait de plusieurs phrases connues : traduire phrase par phrase
        val phrases = s.split(Regex("(?<=[.?!])\\s+"))
        if (phrases.size > 1) return phrases.joinToString(" ") { brut(it) }
        var r = s
        for ((fr, en) in fragments) {
            if (fr.length < 3 && fr != " j") continue
            r = remplacer(r, fr, en)
        }
        return r
    }

    /** Remplacement insensible à la casse, la casse du texte d'origine étant reproduite. */
    private fun remplacer(texte: String, fr: String, en: String): String {
        var i = texte.indexOf(fr, ignoreCase = true)
        if (i < 0) return texte
        val sb = StringBuilder()
        var debut = 0
        while (i >= 0) {
            // « ans » ou « j » ne se remplacent qu'en mot entier
            val avantOk = i == 0 || !texte[i - 1].isLetter()
            val apres = i + fr.length
            val apresOk = apres >= texte.length || !texte[apres].isLetter()
            sb.append(texte, debut, i)
            if (avantOk && apresOk || fr.length > 4) sb.append(calquerCasse(texte.substring(i, apres), en))
            else sb.append(texte, i, apres)
            debut = apres
            i = texte.indexOf(fr, debut, ignoreCase = true)
        }
        sb.append(texte, debut, texte.length)
        return sb.toString()
    }

    private fun calquerCasse(origine: String, cible: String): String {
        val lettres = origine.filter { it.isLetter() }
        return if (lettres.length > 1 && lettres.all { it.isUpperCase() }) cible.uppercase(Locale.ROOT) else cible
    }

    /**
     * Traduit tout un écran après rendu : attrape les textes affectés directement (`.text = …`),
     * qui ne passent pas par [Ui]. Sans effet en français ; le texte saisi d'un champ n'est jamais touché.
     */
    fun arbre(v: View?) {
        if (v == null || !anglais()) return
        when (v) {
            is EditText -> v.hint?.let { v.hint = t(it) }
            is TextView -> v.text?.let { if (it.isNotEmpty()) { val tr = t(it); if (tr != it.toString()) v.text = tr } }
            is ViewGroup -> for (i in 0 until v.childCount) arbre(v.getChildAt(i))
        }
    }

    /** Pour les RemoteViews du widget. */
    fun RemoteViews.texteTr(id: Int, s: CharSequence?) = setTextViewText(id, t(s))
}
