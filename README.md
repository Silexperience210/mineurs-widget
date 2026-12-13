# Mineurs — widget Android pour un parc de minage hétérogène

Un widget d'écran d'accueil **Android** qui affiche en un coup d'œil l'état de plusieurs mineurs
Bitcoin qui ne parlent pas la même langue : Antminer (Braiins OS, Vnish), Bitaxe, NerdQAxe, Octaxe…

L'application elle-même, sur un parc de quatre machines (données réelles) :

| Tableau de bord | Pilotage |
|---|---|
| ![Tableau de bord](docs/ecran-tableau-de-bord.png) | ![Pilotage](docs/ecran-pilotage.png) |

Capture réelle, widget 4 × 4 sur l'écran d'accueil (quatre machines : Antminer S19 Pro sous
Braiins OS, Antminer S19 sous Vnish, NerdQAxe++, Bitaxe BM1368) :

![Le widget sur l'écran d'accueil](docs/widget-reel.jpg)

> **EN** — A native Android home-screen widget for a mixed Bitcoin mining fleet (Antminer/Braiins/Vnish,
> Bitaxe/NerdQAxe/AxeOS). The app speaks English on any non-French phone. **[English README →](README.en.md)**

> La maquette d'origine, qui a servi à valider la mise en page avant de coder, est dans
> `docs/apercu-widget.jpg`.

## Correctif 5.3.1 — le total ne dit plus « 0 » quand il ne sait pas

Signalé sur pièce : un parc dont **les quatre machines étaient muettes** affichait **`0,00 TH/s`** en
haut, au-dessus de tuiles montrant encore 20,57 et 5,26 TH/s. Le grand chiffre venait de `total_ths`,
que l'agrégateur calcule **sur les seules machines en ligne** — donc zéro dès que tout se tait. C'est
exactement le « zéro trompeur » que l'app évite sur les tuiles, mais qu'elle commettait sur le total.

Désormais le grand chiffre **somme ce qui est affiché** (une machine muette garde sa dernière valeur
sur sa carte) et **il dit sa fraîcheur** : `aucun mineur en ligne · dernières valeurs connues`. Même
règle dans le widget : `aucun en ligne · dernier connu`, chiffre atténué, pied qui compte les muettes.
L'anneau de charge suit la même décision — sinon « 41 TH/s » et « 0 % » se contredisaient dans le même
écran — et passe en gris quand la valeur n'est pas fraîche.

Vérifié sur un faux agrégateur qui renvoie le parc réel **entièrement muet** : `40,78 TH/s` +
`aucun mineur en ligne · dernières valeurs connues` + anneau gris à 100 %, au lieu de `0,00 TH/s`.

## Nouveautés 5.3 — le parc explique son silence, et son coût

- **Écran Découpes** : la réponse à « pourquoi ça retombe muet ? ». Chaque épisode de silence est
  daté, chronométré, avec la **température d'AVANT** la découpe — de quoi séparer une mise en
  sécurité thermique d'un décrochage réseau. L'agrégateur expose `/coupes.json` (analyse de
  l'historique SQLite) et un **résumé part dans le message poussé**, donc l'écran sert aussi hors du
  foyer, où seul le résumé existe.
  Mesure sur le parc de référence, 4 jours : **79 épisodes sur le NerdQAxe** (3 h 02 cumulées, 3,4 %
  du temps, plus longue 21 min, à 49-50 °C donc rien de thermique), 3 sur le S19 88, 1 sur le
  S19j88, **0 sur le Bitaxe** — et 0 trou d'agrégateur, donc le service n'est pas en cause.
- **La distinction qui évite d'accuser le matériel** : « machine muette » (l'agrégateur l'a
  interrogée, elle n'a pas répondu) et « trou d'agrégateur » (aucune ligne : le PC était arrêté) ne
  sont jamais mélangés — le second est affiché à part, et n'accuse personne.
- **Le coût réel, sans flatterie** : sous la jauge de loterie, `électricité 4,44 €/jour
  (1 621 €/an) · espérance 0,88 €/jour · l'électricité coûte 5,0× l'espérance · ces watts chauffent
  la maison`. Le prix du kWh et le taux €/$ sont réglables dans l'écran Règles : un tarif codé en
  dur serait faux dès la prochaine facture. La dernière phrase compte — la chaleur n'est pas perdue,
  et un chiffre présenté sans elle décourage au lieu d'informer.
- **L'alerte que le veilleur ne pouvait pas donner** : quand le PC cesse de publier, le veilleur
  côté machine est éteint avec lui. L'app surveille maintenant l'âge du dernier message poussé et
  prévient elle-même (« le PC ne publie plus »).
- **Widget** : le pied annonce les machines muettes et les découpes récurrentes (`✂79 nerdqaxe`), en
  ambre quand ça compte. Le pool mort était déjà signalé (`POOL MORT · SECOURS OFF`) — vérifié dans
  le code, pas supposé.

## Nouveautés 5.2 — consulter son parc n'importe où, sans rien installer

Le widget d'écran d'accueil ne sert à rien hors du Wi-Fi si le téléphone ne peut pas joindre
l'agrégateur. Trois chemins, essayés **automatiquement**, dans cet ordre :

1. **LAN** — rien à configurer, temps réel.
2. **adresse distante** — l'agrégateur exposé (tunnel HTTPS, tailnet…), avec un jeton d'appareil.
3. **relais de push** — l'agrégateur **publie** son état vers un relais, l'app le lit. Aucun port à
   ouvrir, aucune surface exposée du foyer, marche en 4G comme à la maison. C'est le chemin qui
   demande **une seule saisie** puis plus rien.

L'app retient le chemin qui a répondu et le dit en clair : `26s ago · ⇄ push`. Elle ne fait jamais
semblant : une valeur venue du relais, du LAN ou du cache ne se lit pas pareil.

Ce que le relais transporte, et ce qu'il ne transporte pas : **les chiffres, jamais le plan
d'adressage**. Aucune adresse IP ne part sur le relais, donc le relais ne permet pas de *piloter* —
seulement de consulter. Le téléphone reçoit un compte **en lecture seule** : même si le code
d'appairage fuitait, il ne pourrait rien publier sur le canal.

Côté serveur, la recette complète (ntfy en service utilisateur, tunnel dédié, compte lecture seule,
publication depuis l'agrégateur) est dans `aggregator/README-push.md`. Deux pièges payés :
Cloudflare **bannit l'empreinte `Python-urllib`** (403 « error code: 1010 » — poser un agent
explicite), et l'app doit **regrouper ses relevés** (plusieurs écrans demandent l'état en même temps,
et le relais répond 429).

## Nouveautés 5.1 — les règles, et le parc joignable hors du réseau local

- **Écran Règles** (liste dense) : quatre règles — Éco nuit, Garde température, Pool mort, Plafond de
  puissance — chacune avec son interrupteur, ses seuils et le **journal de ce qui a réellement
  déclenché**. Aucune ne contourne la couche d'écriture : mode à blanc par défaut, plafonds lus sur la
  machine, journal horodaté, annulation de la dernière modification.
- **La capacité se mesure, elle ne se suppose pas.** Une machine est dite pilotable si sa route
  `/api/system/info` répond avec une fréquence plausible — pas parce qu'un champ `type` la déclare.
  L'écran affiche le rapport mesuré (`2/4` sur le parc de référence). Piège payé : filtrer sur `type`
  marchait en mode direct mais **rendait les deux règles d'écriture totalement inertes** dès que les
  chiffres venaient de l'agrégateur, dont le JSON ne porte pas ce champ.
- **Hors du réseau local, une seule saisie.** Un second chemin facultatif (adresse distante) et un
  **code d'appairage** (`https://…/miners.json#jeton`). L'app interroge le réseau local, puis l'adresse
  distante, **retient celle qui répond** et l'affiche (`⇄ distant` sur le widget). Rien à installer sur
  le téléphone, aucun VPN à configurer : le chemin distant est fourni par celui qui héberge
  l'agrégateur.
- **La garde température n'arme pas le retour arrière de `Controles`.** Ce retour restaure l'état
  *précédent*, donc la fréquence la plus haute — celle qui a fait chauffer la machine. La règle gère sa
  propre hystérésis : −50 MHz, puis restauration quand la machine a refroidi de 4 °C pendant 10 min.
- **Le plafond de puissance n'écrit rien** : c'est une alerte, et l'écran le dit — pour que personne ne
  croie avoir armé un coupe-circuit.

Vérifié sur un parc réel, en mode à blanc : le journal a enregistré « appliquée à 2 machine(s),
2 ignorée(s) » avec les fréquences lues (525 et 650 MHz), puis « fin de plage · 2 machine(s) rendue(s) »,
et les deux cartes AxeOS étaient **inchangées** après coup (525 / 650 MHz relus par leur propre API).

## Nouveautés 5.0 — « Horizon des événements »

![Horizon des événements](docs/horizon.jpg)

- **Un vrai trou noir, pas un dessin.** En tête du tableau de bord, un shader AGSL (Android 13+) fait un
  **lancer de rayons relativiste** : chaque pixel suit un photon courbé par la gravité (géodésique nulle de
  Schwarzschild, `a = −1,5·h²·x/r⁵`). Le disque suit la physique — bord intérieur à l'ISCO (r = 3),
  température de Shakura-Sunyaev, rotation képlérienne, Doppler relativiste et rougissement gravitationnel.
  L'arc au-dessus de l'ombre, l'image secondaire dessous et l'asymétrie gauche/droite **émergent du
  calcul**. Le bord de l'ombre vient du critère analytique de capture (`b < 3√3/2`), net et continu.
- **Branché sur le parc** : rotation ∝ débit réel, éclat ∝ charge du parc, **une particule par share
  réellement acceptée** (spirale jusqu'à l'ISCO puis plongée), une étincelle rouge par rejet, onde de choc
  et vibration au nouveau record. Rien n'est simulé.
- **Pièges résolus et documentés** : « program is too large » (le compilateur déroule les boucles : le bruit
  sort de la boucle de rayons) ; sillons de vinyle dus à l'enroulement képlérien du bruit (corrigé par un
  *flow map* à deux couches) ; rendu en demi-résolution dans une couche GPU (¼ des pixels) ; repli en
  dégradés si le shader est refusé, jamais de plantage.
- **BLOC TROUVÉ** : plein écran, ⚡ en héros, ondes blanches, vibration longue — une seule fois par bloc.
  Appui long sur le trou noir : aperçu marqué « aperçu — aucun bloc trouvé ».
- **Widget animé** : emblème pré-calculé par le même lancer de rayons (`docs/rendu_embleme.py`, numpy),
  16 images d'un cycle du flow map (boucle sans raccord) dans un `ViewFlipper` ; rythme = débit réel,
  figé si le parc est muet.
- **Fond d'écran animé** « Mineurs · Horizon » : le même shader, 20 images/s, rien quand il n'est pas visible.
- **Journal en direct** (terminal) : événements réels détectés par l'agrégateur entre deux relevés
  (`GET /evenements.json?depuis=<ts>`) — shares, rejets, records, pool mort/vivant, silences, redémarrages.
- **Braiins : pools** — basculer de pool et activer le secours via l'API REST, avec confirmation qui
  affiche les **vraies adresses** (un secours peut être un pool mutualisé quand on mine en solo).

Démonstration (émulateur, rendu CPU — saccadé ; sur téléphone le shader tourne sur GPU) :
[`docs/demo-horizon.mp4`](docs/demo-horizon.mp4)

## Nouveautés 4.1

- **Braiins OS : température, puissance et ventilateurs** lus par l'API REST (le port 4028 ne les donne
  pas). La puissance est une **estimation** du firmware (`approximated_consumption`) : affichée `≈504 W`.
  Deux sondes de ventilateur du S19 rendent ~900 000 tr/min quand les deux autres disent ~2 600 : tout
  ce qui dépasse 10 000 tr/min est écarté. Côté agrégateur, clé facultative `"identifiants"` (le
  **chemin** d'un fichier en 600, jamais le mot de passe dans la config).
- **Charge du parc corrigée** : chaque machine est comparée à son propre débit attendu. L'ancien calcul
  divisait le débit de tout le parc par l'attendu des seules machines qui en annoncent un (177 % mesuré).
- **Puissance du parc honnête** : `≈735 W · 3/4` quand elle est estimée ou partielle.

## Nouveautés 4.0

- **Braiins OS piloté pour de vrai** : le port 4028 de Braiins refuse toute écriture (mesuré). L'app
  passe donc par son API REST : redémarrage du minage et lecture du journal d'erreurs de la machine
  (« Pourquoi il s'arrête ? »). Les identifiants sont **testés auprès de la machine avant d'être
  enregistrés**, puis chiffrés en AES-GCM par une clé du **Keystore Android** qui ne quitte jamais la
  puce de sécurité. Aucune dépendance (pas d'androidx).
- **Pool mort affiché comme tel** : la machine sait que son pool est mort ; la tuile le dit
  (`POOL MORT · SECOURS OFF`) au lieu d'un `0 TH/s` sans explication. Lu sur `pools` (cgminer) et
  `isUsingFallbackStratum` (AxeOS), en direct comme via l'agrégateur.
- **Nouveau record** : notification quand une machine bat sa meilleure share. Au premier passage,
  l'app mémorise sans notifier, pour ne pas annoncer de faux records.
- **Historique 6 h / 24 h / 7 jours** : l'agrégateur écrit une mesure par minute et par machine dans
  un SQLite (bibliothèque standard), purgé à 8 jours, servi par `/historique.json`. Les trous restent
  des trous, jamais tracés à zéro, et la période antérieure à la première mesure n'est pas comptée
  comme du silence.
- **Seuils d'alerte réglables** : température, délai de silence, débit minimum, rejets tolérés. Une
  seule source pour la teinte des tuiles et pour les notifications.
- **Tuile de réglages rapides** : total du parc et machines en ligne dans le volet de notifications.
- **Anglais** sur tout téléphone non francophone, nombres compris (`37.60` / `1,629`). Métadonnées
  F-Droid/IzzyOnDroid dans `fastlane/`.

## Une seule surface de design

L'app n'utilise aucun composant par défaut d'Android : tout est construit dans `Ui.kt` — jetons de
couleur, échelle typographique, cartes, pilules, boutons à états, séparateurs, jauges dessinées en
`Canvas` — pour que les deux écrans se ressemblent. Toujours zéro dépendance : les formes sont des
`GradientDrawable` et les retours au toucher des `RippleDrawable`, ce qui donne un rendu Material
sans androidx.

## Le problème résolu

Un parc de minage à la maison finit toujours par être hétérogène. Chaque firmware expose ses chiffres
différemment — et surtout **dans des unités différentes**, ce qui est la première cause de tableau de
bord faux :

| Firmware | Où | Champ de débit | Unité réelle | Conversion |
|---|---|---|---|---|
| Braiins OS (BOSer) | API cgminer `:4028` | `MHS 5s` | MH/s | ÷ 10⁶ → TH/s |
| Vnish | API cgminer `:4028` | `GHS 5s` | GH/s | ÷ 10³ → TH/s |
| AxeOS (Bitaxe, NerdQAxe) | REST `/api/system/info` | `hashRate` | GH/s | ÷ 10³ → TH/s |
| *(stock Bitmain)* | API cgminer `:4028` | `GHS 5s` / `MHS av` | variable | selon le champ |

Et les **best shares** ne veulent pas dire la même chose : `Best Share` chez cgminer est celle **de la
session**, alors qu'AxeOS publie deux valeurs — `bestDiff` (record absolu) et `bestSessionDiff`
(session). Prendre l'une pour l'autre donne un chiffre dix fois faux.

Ce dépôt règle ça une fois pour toutes : **un agrégateur** côté serveur normalise, **un widget** côté
téléphone affiche.

## Ce qu'on voit dans le widget

**La jauge de loterie.** C'est le chiffre qui compte en solo, et personne ne l'affiche : avec la
difficulté réseau **en direct** (mempool.space, cache d'une heure), le widget calcule l'espérance de
bloc `T = D × 2³² / H` et l'annonce sans flatterie. Mesuré le 8 décembre 2026 (difficulté
1,4509 × 10¹⁴, bloc 979 277, BTC 47 950 $) pour un parc de 40,33 TH/s :

- `1 BLOC / 490 ANS · 0,20 %/AN · ≈1 747 SATS/J`
- `JACKPOT 3,125 BTC ≈ 149 844 $ · BEST = 1/431 620 DE LA DIFF`

La dernière ligne est la plus utile : ta meilleure share de session est encore **431 620 fois trop
petite** pour valoir un bloc. C'est une mesure, pas une prédiction — et elle vaut mieux qu'un
« rendement » qui n'existe pas.

**Les alertes.** Un réveil `AlarmManager` toutes les ~15 min interroge le parc et notifie : machine
muette (10 min), surchauffe (≥ 75 °C), débit nul, débit sous la moitié de l'attendu, plus de 2 % de
shares rejetées, ventilateur à l'arrêt. Une même alerte ne revient pas avant 2 h. Limite assumée :
Android (Doze) ne garantit pas mieux que ~15 min, et certains constructeurs font pire — aucune alerte
instantanée n'est promise.

**Le diagnostic en phrases.** Une tuile n'affiche plus seulement des chiffres : quand quelque chose
cloche, la phrase remplace la ligne technique (`MUET DEPUIS 12 MIN`, `CHAUD 78 °C`, `0 TH/S — POOL ?`,
`62 % DU DÉBIT ATTENDU`, `4 REJETÉES`, `VENTILO À L'ARRÊT`), et le voyant passe à l'ambre.


- **Total du parc** en TH/s, avec `4/4 en ligne` et l'âge du dernier relevé
- **Une tuile par machine** : débit, shares acceptées / rejetées, température, consommation quand le
  firmware la publie
- **Mini-courbe** du débit (30 dernières minutes, dessinée depuis l'historique réel)
- **Meilleure difficulté de la SESSION sur chaque tuile** (à droite du débit), mise en orange
  au-delà d'1 G — en solo, c'est la share à haute difficulté qui rapproche d'un bloc. Le pied du
  widget garde la meilleure des machines
- **Machine muette** : ses dernières valeurs connues restent affichées, **grisées**, avec l'âge du
  silence (« muet depuis 12 min ») — on distingue « ça mine moins » de « je ne l'entends plus »
- Bouton **↻** pour rafraîchir à la demande, appui sur le widget pour le détail complet

## Les effets, et pourquoi ils sont dessinés en bitmap

Un widget d'écran d'accueil (`RemoteViews`) **n'anime rien** et ne sait dessiner que des images.
Tout ce qui brille ici est donc rendu en `Bitmap` : aire remplie sous la courbe en dégradé, tracé en
trois passes (halo large, halo moyen, trait net), tête lumineuse en dégradé radial, voyants d'état
avec halo, et barre de charge du parc (débit réel sur débit attendu) éclairée par un flou de masque.
Les fonds de tuiles et de carte sont des dégradés XML, avec un liseré orange à 15 % sur la carte.

## Architecture


```
   ┌──────────────┐   :4028 (cgminer)   ┌────────────────────┐        ┌──────────────────┐
   │ Antminer .50 │────────────────────▶│                    │        │  Téléphone       │
   ├──────────────┤                     │  agrégateur (LAN)  │  JSON  │  widget Android  │
   │ Antminer .51 │────────────────────▶│  mineurs_api.py    │───────▶│  (RemoteViews)   │
   ├──────────────┤   :80 (AxeOS REST)  │  port 8792         │        └──────────────────┘
   │ Bitaxe   .52 │────────────────────▶│  normalise unités  │
   ├──────────────┤                     │  garde 30 min      │
   │ NerdQAxe .53 │────────────────────▶│  d'historique      │
   └──────────────┘                     └────────────────────┘
```

L'agrégateur est en **bibliothèque standard Python** (aucune dépendance), en lecture seule sur les
mineurs, et n'écoute que sur le LAN.

## Zéro configuration : la découverte

L'APK n'a besoin d'aucun serveur. Au premier lancement, **« Rechercher mes mineurs »** balaie le
`/24` du téléphone et sonde les deux seules signatures qui existent dans ce petit monde :

- **TCP 4028** — commande cgminer `summary` → Antminer (Braiins OS, Vnish, stock)
- **HTTP `/api/system/info`** → AxeOS (Bitaxe, NerdQAxe, Octaxe…)

Mesuré sur un vrai `/24` peuplé de quatre machines : **6,8 s** pour 254 adresses (48 sondes en
parallèle, 420 ms de délai par hôte). Le résultat est mémorisé : les rafraîchissements suivants
n'interrogent que les adresses connues.

Ce que la découverte ne peut pas faire : mDNS seul ne suffit pas, car les Antminer n'annoncent rien
— d'où le balayage. Un pare-feu qui bloque le 4028 ou le 80, ou un VLAN séparé, rendra la recherche
muette : dans ce cas, l'agrégateur ci-dessous reste la solution.

## Installation

### 1. L'agrégateur — **facultatif** (pour l'historique long et les courbes)

```bash
cp aggregator/mineurs.config.exemple.json aggregator/mineurs.config.json
# éditer les id / nom / type / ip / port de votre parc
python3 aggregator/mineurs_api.py          # écoute sur :8792
curl http://127.0.0.1:8792/miners.json     # doit renvoyer votre parc
```

Variables d'environnement : `MINEURS_CONFIG` (chemin du fichier de config), `MINEURS_PORT`
(par défaut 8792).

### 2. L'application (sur le téléphone)

```bash
export JAVA_HOME=/chemin/vers/jdk21        # JDK 17 ou 21
./gradlew assembleDebug                    # app/build/outputs/apk/debug/app-debug.apk
```

Installer l'APK, l'ouvrir une fois, puis **« ➕ Ajouter le widget à l'écran d'accueil »** — ou appui
long sur le bureau → Widgets → **Mineurs**. Redimensionner en **4 × 4** pour que les quatre tuiles et
leurs courbes respirent.

L'adresse de l'agrégateur se règle dans l'app (champ en bas), par défaut
`http://192.168.1.10:8792/miners.json` (adresse de votre agrégateur — à saisir dans l'app).

## Historique long

`GET /historique.json?periode=6h|24h|7j&points=144` (agrégateur) :

```json
{"periode_s": 86400, "pas_s": 600,
 "total":  [[1765300000, 39.4], [1765300600, null], ...],
 "series": {"s19pro": [[1765300000, 17.9], ...], "bitaxe": [...]}}
```

`null` = aucune mesure dans la tranche (machine muette ou agrégateur arrêté). Variables :
`MINEURS_HISTO` (chemin du SQLite), `MINEURS_HISTO_PAS_S` (pas d'écriture, 60 s par défaut).

## Contrat de l'API

`GET /miners.json`

```json
{
  "genere": 1796713165,
  "total_ths": 39.61,
  "total_watts": 230.0,
  "en_ligne": 4,
  "parc": 4,
  "mineurs": [
    {
      "id": "bitaxe", "nom": "Bitaxe BM1368", "ip": "192.168.1.53",
      "online": true, "ths": 3.46, "temp_c": 43.0, "watts": 108.5,
      "acc": 214, "rej": 0, "best_session": 592650, "best_all": 33990000000,
      "attendu_ths": 4.02, "uptime_s": 6854,
      "firmware": "2.9.0", "pool": "pool.exemple.org", "vu_s": 0
    }
  ],
  "historique": { "bitaxe": [3.4, 3.46, 3.51] }
}
```

`vu_s` = secondes depuis le dernier relevé réussi (0 = à l'instant) ; il sert à afficher l'âge du
silence d'une machine muette.

## Écriture éprouvée sur le matériel

Les deux écritures ont été testées pour de vrai sur un Bitaxe BM1368 (AxeOS 2.9.0) :

| Action | Requête | Mesure |
|---|---|---|
| réécriture des réglages identiques | `PATCH /api/system` | **HTTP 200 en 0,05 s**, valeurs inchangées, aucun redémarrage (uptime 100002 → 100007 s) |
| redémarrage du minage | `POST /api/system/restart` | **HTTP 200**, coupure mesurée **4,3 s**, uptime remis à 7 s, débit revenue à 2,05 puis 5,07 TH/s |

Piège découvert au passage : **une lecture en socket brut vers ces cartes n'aboutit pas** — l'ESP32
répond mais ne ferme jamais la connexion, donc une lecture qui attend la fin du flux expire alors que
la réponse est complète. Le client HTTP du projet garde désormais les octets reçus au lieu de tout
jeter (mesuré : 1856 octets, HTTP 200, JSON exploitable en 1,55 s). C'est ce qui fait fonctionner
l'écran « Affiner », qui lit les réglages de la machine avant de les modifier.

## Pilotage : ce que l'app sait écrire (et ce qu'elle refuse)

Le widget est la sentinelle ; l'écran **Pilotage** est le poste de commande. Chaque tuile du widget
ouvre directement le pilotage de sa machine. Le chemin d'écriture n'est pas deviné : il est prouvé par
le firmware lui-même, dont l'interface contient

```js
updateSystem(e="", i) { return this.httpClient.patch(`${e}/api/system`, i) }
restart(e="")         { return this.httpClient.post(`${e}/api/system/restart`, {}) }
```

**AxeOS (Bitaxe, NerdQAxe)** — fréquence, tension, overclock, ventilation (auto ou %), pool principal
et de secours, redémarrage du minage.
**Antminer (Braiins OS, Vnish)** — bascule de pool (`switchpool`) et redémarrage du minage par l'API
cgminer du port 4028 ; le tuning passe par l'API du constructeur, qui exige mot de passe ou jeton.

**Trois garde-fous, non désactivables :**

1. **Mode à blanc par défaut.** Tant que le mode réel n'est pas activé explicitement, aucune requête
   d'écriture ne part : l'app affiche ce qui *aurait* été envoyé. Le passage en mode réel demande une
   confirmation qui rappelle les risques.
2. **Bornes constructeur.** Fréquence et tension sont plafonnées par les valeurs que la machine annonce
   elle-même (`maxFrequency`, `maxCoreVoltage`) : rien n'est « débridé ».
3. **Retour arrière automatique.** Tout changement de fréquence, de tension ou d'overclock enregistre
   l'état précédent ; si la température atteint **80 °C** ou si le débit tombe sous **70 %** de
   l'attendu dans les **10 minutes**, l'app restaure l'état précédent et le note au journal. Un bouton
   « Annuler la dernière modification » permet de revenir en arrière à la main.

**Refusé, volontairement** : le flash de firmware (`/api/system/OTA` existe sur ces machines), la
réinitialisation d'usine, et tout réglage au-delà des plafonds constructeur. Il n'y a pas de retour en
arrière pour ces trois-là.

## Mises à jour, sans magasin

L'application vérifie la dernière **release GitHub** au lancement (au plus une fois toutes les
6 heures) et propose le téléchargement ; le bouton « Mettre à jour » le fait à la demande. Android
impose ensuite sa propre confirmation d'installation — c'est une action de la personne, pas une
écriture silencieuse.

Le point critique est la **signature**. Android refuse d'installer une mise à jour signée d'une autre
clé : toutes les versions doivent donc porter la même. La clé de production (RSA 4096, 10 000 jours)
vit **hors du dépôt**, son mot de passe dans un fichier en `600`, et la CI la reçoit par secrets
(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`). Empreinte du certificat :
`EC:A3:5E:2A:8B:FB:52:75:C3:FA:11:83:4E:37:28:A3:73:26:10:49:E4:21:6A:E3:2A:5F:D8:18:95:9A:E8:D5`.

```bash
./gradlew assembleRelease     # APK signée, installable et remplaçable
~/.cache/vh-tools/sdk/build-tools/35.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

Si tu préfères déléguer les mises à jour : **Obtainium** sait suivre un dépôt GitHub et installer les
nouvelles releases automatiquement, sans code de notre côté.

## Re-découverte automatique

Quand une machine configurée se tait, elle a peut-être simplement repris **une autre adresse** (bail
DHCP après un redémarrage). L'agrégateur horodate le début du silence ; au bout de 5 minutes il
balaie une fois le réseau local (sondes cgminer 4028 et AxeOS) et ajoute ce qu'il trouve **hors
configuration** à la liste servie, marqué `"auto": true` avec une note explicite. Au plus une
recherche toutes les 10 minutes, et rien n'est écrit dans la configuration.

Éprouvé sur une instance séparée, avec une configuration où une machine pointait vers une adresse
inexistante et où une autre était volontairement absente :

```
[découverte] 1 machine(s) silencieuse(s) · nouveau(x) sur le réseau : Antminer .83 (192.168.1.83)
```

## Alerte hors du réseau local

Le téléphone n'est pas toujours sur le Wi-Fi de la maison, alors que la machine qui fait tourner
l'agrégateur voit les mineurs en permanence. La veille vit donc des deux côtés :

- **côté machine** (`scripts/veilleur_mineurs.py`, planifié toutes les 5 min) : lit le JSON de
  l'agrégateur, applique les mêmes règles d'alerte et pousse un message **Telegram** — sans ouvrir un
  seul port sur la box, donc valable depuis n'importe où. Anti-spam de 2 h par alerte, et un message
  de rétablissement quand ça revient ;
- **côté téléphone** (`Surveillance.kt`) : la notification Android, utile quand on est à la maison et
  qu'on veut un signal immédiat.

Pour **consulter les chiffres à distance** (et pas seulement recevoir les alertes), il faut un chemin
réseau vers l'agrégateur : VPN WireGuard ou Tailscale côté box, jamais une redirection de port en
clair. Le widget, lui, garde ses dernières valeurs connues avec l'âge du silence quand il ne peut pas
joindre l'agrégateur.

## Permissions, et ce qu'elles servent

| Permission | Pourquoi |
|---|---|
| `INTERNET` | joindre les mineurs du LAN, l'agrégateur, et la difficulté réseau |
| `ACCESS_NETWORK_STATE` | savoir si le téléphone est sur un réseau |
| `POST_NOTIFICATIONS` | les alertes (demandée au moment où on active la veille) |
| `RECEIVE_BOOT_COMPLETED` | reprogrammer la veille après un redémarrage |

Aucune autre. Pas de localisation, pas de stockage, pas de compte, aucune analytique, aucune requête
vers un service tiers en dehors de mempool.space pour les chiffres publics du réseau.

## Ce que ce dépôt ne fait pas

- **Il n'écrit rien sur les mineurs** : lecture seule, aucun réglage de fréquence, de tension ou de pool.
- **La puissance des Antminer n'est pas lue** : ni Braiins OS ni Vnish ne publient de watts sur le port
  4028 (`chain_consumption` reste à 0 même quand la consommation est réelle). Les watts affichés sont
  ceux des AxeOS, qui les mesurent vraiment. Pour les Antminer il faut une prise connectée.
- **Le rafraîchissement automatique d'un widget Android est plafonné à 30 minutes** par le système
  (`updatePeriodMillis`). Le bouton ↻ donne l'instantané. Un temps réel permanent exigerait un service
  de premier plan, avec une notification fixe et son coût en batterie.
- **La jauge de loterie n'est pas un conseil financier** : à cette échelle, l'espérance d'un parc de
  40 TH/s (~1 747 sats/jour) reste très en dessous de son électricité (~4,25 €/jour). Le widget
  affiche cette espérance parce qu'elle est vraie, pas pour la vendre.
- **Le mode direct ne garde pas d'historique long** : les courbes ne montrent que ce que le
  téléphone a vu (90 points), parce qu'il ne collecte qu'au moment où le widget se rafraîchit.
- **Rien n'est exposé sur Internet** : l'agrégateur est fait pour le LAN. Pour un accès distant, passez
  par un tunnel et une authentification, pas par une redirection de port.

## Compatibilité testée

| Machine | Firmware | Ce qui est lu |
|---|---|---|
| Antminer S19 Pro | Braiins OS (BOSer) | débit, shares, best share — **ni température ni watts** |
| Antminer S19 | Vnish 1.2.6 | débit, shares, températures par puce, ventilateurs |
| NerdQAxe++ | AxeOS v1.1.3 | débit, températures, watts, best share |
| Bitaxe BM1368 | AxeOS 2.9.0-TCH | débit, températures, watts, ventilateur, best share |

Le parseur cgminer lit **toutes** les entrées de `STATS` : Vnish met ses métadonnées dans `STATS[0]`
et ses températures dans `STATS[1]`, donc ne lire que la première rend « aucune sonde ».

## Licence

MIT — voir [LICENSE](LICENSE).
