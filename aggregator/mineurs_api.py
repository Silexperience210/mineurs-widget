#!/usr/bin/env python3
"""Agrégateur du parc de mineurs — sert un JSON unique au widget Android.

Écoute sur 8790+1 (LAN seulement), relève chaque machine toutes les 20 s et normalise
l'unité de débit de chaque firmware :
  - cgminer « MHS 5s »  (Braiins OS)      → MH/s
  - cgminer « GHS 5s »  (Vnish / stock)   → GH/s
  - AxeOS   « hashRate »                  → GH/s
Best share : cgminer « Best Share » (session) ; AxeOS « bestSessionDiff » (session).

Aucune dépendance hors bibliothèque standard. Lecture seule sur les mineurs.
"""
import base64
import json
import os
import socket
import threading
import time
import urllib.request
import collections
import concurrent.futures
import sqlite3
import urllib.parse
import urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("MINEURS_PORT", "8792"))
FICHIER_ETAT = os.environ.get("MINEURS_ETAT",
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "etat", "mineurs_etat.json"))
PERIODE = 20          # secondes entre deux relevés
HIST = 90             # points d'historique gardés par machine (~30 min à 20 s)

# La liste du parc vient d'un fichier de configuration, JAMAIS codée en dur :
# chaque installation a ses adresses, et un dépôt public ne doit pas publier les siennes.
# Priorité : $MINEURS_CONFIG, puis aggregator/mineurs.config.json, puis les valeurs d'exemple.
CONFIG = os.environ.get("MINEURS_CONFIG", os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                       "mineurs.config.json"))

EXEMPLE = [
    {"id": "s19pro",   "nom": "S19 Pro",      "type": "cgminer", "ip": "192.168.1.50", "port": 4028},
    {"id": "s19_88",   "nom": "S19 88 TH",    "type": "cgminer", "ip": "192.168.1.51", "port": 4028},
    {"id": "nerdqaxe", "nom": "NerdQAxe++",   "type": "axeos",   "ip": "192.168.1.52", "port": 80},
    {"id": "bitaxe",   "nom": "Bitaxe BM1368","type": "axeos",   "ip": "192.168.1.53", "port": 80},
]


def charger_parc():
    """[(id, nom, type, ip, port)] — depuis le fichier de configuration ou l'exemple."""
    try:
        with open(CONFIG) as f:
            brut = json.load(f)
        parc = [(m["id"], m["nom"], m["type"], m["ip"], int(m.get("port", 4028 if m["type"] == "cgminer" else 80)))
                for m in brut["mineurs"]]
        if parc:
            return parc
    except Exception:
        pass
    return [(m["id"], m["nom"], m["type"], m["ip"], m["port"]) for m in EXEMPLE]


MINEURS = charger_parc()


def charger_identifiants():
    """id -> chemin d'un fichier {"username","password"} (clé facultative « identifiants » de la config).

    Le mot de passe ne vit jamais dans la configuration : seulement le CHEMIN d'un fichier à part, à
    protéger en 600. Sans cette clé, rien ne change : lecture seule par le port 4028.
    """
    try:
        with open(CONFIG) as f:
            return {m["id"]: os.path.expanduser(m["identifiants"])
                    for m in json.load(f)["mineurs"] if m.get("identifiants")}
    except Exception:
        return {}


IDENTIFIANTS = charger_identifiants()
JETONS = {}        # id -> (jeton, expiration)

# Re-découverte : si une machine configurée se tait, elle a peut-être repris une autre adresse
# (bail DHCP). On balaie alors le /24 une fois, sans marteler le réseau.
REVEIL_S = int(os.environ.get("MINEURS_REVEIL_S", "300"))          # silence qui déclenche une recherche
ESPACEMENT_SCAN_S = int(os.environ.get("MINEURS_SCAN_S", "600"))   # au plus une recherche toutes les 10 min
DERNIER_SCAN = 0.0
DECOUVERTS = {}             # ip -> {"id", "nom", "type", "port"} trouvés hors configuration
PREMIER_SILENCE = {}        # id -> instant où la machine a été vue muette pour la première fois

# Historique long (SQLite, bibliothèque standard) : une mesure par minute et par machine, 8 jours.
FICHIER_HISTO = os.environ.get("MINEURS_HISTO",
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "etat", "historique.sqlite"))
HISTO_PAS_S = int(os.environ.get("MINEURS_HISTO_PAS_S", "60"))
HISTO_RETENTION_S = 8 * 86400
DERNIERE_MESURE = 0.0
RECORDS = {}       # id -> {"best": meilleure share jamais vue, "ts": quand}

# Journal d'événements RÉELS (écran « terminal » de l'app) : détectés en comparant deux relevés
EVENEMENTS = collections.deque(maxlen=400)


def noter(mid, nom, genre, texte, **valeurs):
    e = {"ts": round(time.time(), 1), "id": mid, "nom": nom, "type": genre, "texte": texte}
    e.update(valeurs)               # valeurs structurées : l'app aligne ses colonnes sans analyser du texte
    EVENEMENTS.append(e)


def comparer(precedent, entree):
    """Ce qui a changé entre deux relevés d'une machine → événements."""
    mid, nom = entree["id"], entree["nom"]
    if not precedent:
        return
    if precedent.get("online") and not entree.get("online"):
        noter(mid, nom, "muet", "ne répond plus")
    elif not precedent.get("online") and entree.get("online"):
        noter(mid, nom, "retour", "répond de nouveau")
    if not entree.get("online"):
        return
    u0, u1 = precedent.get("uptime_s"), entree.get("uptime_s")
    if isinstance(u0, (int, float)) and isinstance(u1, (int, float)) and u1 < u0 - 30:
        noter(mid, nom, "redemarrage", f"minage redémarré (en marche depuis {int(u1)} s)")
    if precedent.get("pool_etat") != entree.get("pool_etat") and entree.get("pool_etat"):
        noter(mid, nom, "pool", "pool " + entree["pool_etat"] + (" · secours " + entree["secours"] if entree.get("secours") else ""))
    a0, a1 = precedent.get("acc"), entree.get("acc")
    r0, r1 = precedent.get("rej"), entree.get("rej")
    if isinstance(a0, int) and isinstance(a1, int) and a1 > a0:
        rej = (r1 - r0) if isinstance(r0, int) and isinstance(r1, int) and r1 >= r0 else 0
        noter(mid, nom, "shares", f"+{a1 - a0} acceptées" + (f" · {rej} rejetée(s)" if rej else "")
              + f" · {entree.get('ths', 0):.2f} TH/s", acc=a1 - a0, rej=rej, ths=round(float(entree.get("ths") or 0), 2))
    elif isinstance(r0, int) and isinstance(r1, int) and r1 > r0:
        noter(mid, nom, "rejet", f"{r1 - r0} share(s) rejetée(s)")
    b0, b1 = nombre(precedent.get("record")), nombre(entree.get("record"))
    if b0 > 0 and b1 > b0:
        noter(mid, nom, "record", f"NOUVEAU RECORD · meilleure share {b1:,.0f}".replace(",", " "))


ETAT = {}          # id -> dernier état
DERNIERE_VUE = {}  # id -> horodatage du dernier relevé RÉUSSI (pour l'âge du silence)
HISTORIQUE = {}    # id -> [ths, ...]
VERROU = threading.Lock()
DEMARRE = int(time.time())


def cgminer(ip, port, commande, timeout=4.0, fusion=False):
    """Renvoie le premier objet de la réponse cgminer (4028), ou None.

    fusion=True : fusionne TOUTES les entrées de la section (Vnish met ses métadonnées dans
    STATS[0] et ses températures/ventilateurs dans STATS[1] — ne lire que la première rend
    « aucune sonde »).
    """
    try:
        s = socket.create_connection((ip, port), timeout=timeout)
        s.settimeout(timeout)
        s.sendall(json.dumps({"command": commande}).encode())
        data = b""
        while True:
            bloc = s.recv(8192)
            if not bloc:
                break
            data += bloc
            if data.rstrip().endswith(b"}"):
                break
        s.close()
        txt = data.decode("utf-8", "replace")
        d = json.loads(txt[:txt.rfind("}") + 1])
        for cle in ("SUMMARY", "STATS", "POOLS"):
            entrees = d.get(cle)
            if not entrees:
                continue
            if fusion:
                out = {}
                for e in entrees:
                    if isinstance(e, dict):
                        out.update(e)
                return out or None
            return entrees[0]
    except Exception:
        return None
    return None


def cgminer_pools(ip, port, timeout=4.0):
    """Liste complète des pools (la fonction cgminer() ne rend que la première entrée)."""
    try:
        s = socket.create_connection((ip, port), timeout=timeout)
        s.settimeout(timeout)
        s.sendall(b'{"command":"pools"}')
        data = b""
        while True:
            bloc = s.recv(8192)
            if not bloc:
                break
            data += bloc
            if data.rstrip().endswith(b"}"):
                break
        s.close()
        txt = data.decode("utf-8", "replace")
        return json.loads(txt[:txt.rfind("}") + 1]).get("POOLS") or []
    except Exception:
        return []


def etat_pools(pools):
    """(url du pool principal, « vivant »/« mort », « disponible »/« désactivé »/« absent »).

    Mesuré sur un S19 Braiins : pool principal « Dead » alors que le pool fonctionnait pour les autres
    machines, et secours « Disabled » — la machine ne produisait plus rien. C'est ce diagnostic que
    la tuile doit afficher, plutôt qu'un « 0 TH/s » sans explication.
    """
    vrais = [p for p in pools if "devfee" not in str(p.get("URL", "")).lower()]
    if not vrais:
        return None, None, None
    principal = vrais[0]
    url = str(principal.get("URL", "")).replace("stratum+tcp://", "").replace("stratum+ssl://", "")
    vivant = any(p.get("Status") == "Alive" and p.get("Stratum Active") for p in vrais) or \
        principal.get("Status") == "Alive"
    autres = vrais[1:]
    if not autres:
        secours = "absent"
    elif any(p.get("Status") == "Alive" for p in autres):
        secours = "disponible"
    else:
        secours = "désactivé"
    return url, ("vivant" if vivant else "mort"), secours


def braiins_rest(mid, ip, timeout=5.0):
    """Température, puissance estimée, ventilateurs et débit nominal via l'API REST de Braiins OS.

    Le port 4028 de Braiins n'expose ni température ni puissance (mesuré) ; l'API REST les donne, mais
    exige une authentification. Rend {} sans identifiants ou en cas d'échec — jamais d'exception.
    """
    chemin = IDENTIFIANTS.get(mid)
    if not chemin:
        return {}

    def appel(methode, route, corps=None, jeton=None):
        h = {"Content-Type": "application/json"}
        if jeton:
            h["Authorization"] = jeton
        r = urllib.request.Request(f"http://{ip}{route}", method=methode, headers=h,
                                   data=json.dumps(corps).encode() if corps is not None else None)
        with urllib.request.urlopen(r, timeout=timeout) as x:
            return json.loads(x.read().decode("utf-8", "replace"))

    try:
        jeton, expire = JETONS.get(mid, (None, 0))
        if not jeton or time.time() > expire:
            with open(chemin) as f:
                cred = json.load(f)
            rep = appel("POST", "/api/v1/auth/login",
                        {"username": cred.get("username"), "password": cred.get("password")})
            jeton = rep["token"]
            JETONS[mid] = (jeton, time.time() + max(60, int(rep.get("timeout_s") or 3600) - 120))
        stats = appel("GET", "/api/v1/miner/stats", jeton=jeton)
        froid = appel("GET", "/api/v1/cooling/state", jeton=jeton)
    except urllib.error.HTTPError as e:
        if e.code == 401:
            JETONS.pop(mid, None)          # jeton expiré : nouvelle connexion au prochain relevé
        return {}
    except Exception:
        return {}

    sortie = {}
    t = ((froid.get("highest_temperature") or {}).get("temperature") or {}).get("degree_c")
    if t:
        sortie["temp_c"] = round(float(t), 1)
    # Mesuré : deux sondes de ventilateur rendent ~900 000 tr/min quand les deux autres disent ~2 600.
    # Un ventilateur de S19 ne dépasse pas ~7 000 tr/min : tout au-delà est écarté, pas moyenné.
    vitesses = [int(f.get("rpm") or 0) for f in froid.get("fans") or []]
    plausibles = [v for v in vitesses if 0 < v <= 10000]
    if plausibles:
        sortie["fan_rpm"] = max(plausibles)
    elif vitesses and all(v == 0 for v in vitesses):
        sortie["fan_rpm"] = 0
    w = (((stats.get("power_stats") or {}).get("approximated_consumption") or {}).get("watt"))
    if w:
        sortie["watts"] = round(float(w), 1)
        sortie["watts_estime"] = True     # Braiins l'appelle « approximated » : à afficher avec ≈
    nominal = (((stats.get("miner_stats") or {}).get("nominal_hashrate") or {}).get("gigahash_per_second"))
    if nominal:
        sortie["attendu_ths"] = round(float(nominal) / 1e3, 2)
    return sortie


def axeos(ip, port, timeout=4.0):
    try:
        with urllib.request.urlopen(f"http://{ip}:{port}/api/system/info", timeout=timeout) as r:
            return json.loads(r.read())
    except Exception:
        return None


def nombre(v, defaut=0.0):
    try:
        if isinstance(v, str):
            v = v.strip()
            mult = {"k": 1e3, "K": 1e3, "M": 1e6, "G": 1e9, "T": 1e12}
            if v and v[-1] in mult:
                return float(v[:-1]) * mult[v[-1]]
            return float(v)
        return float(v)
    except Exception:
        return defaut


def relever():
    for mid, nom, typ, ip, port in MINEURS:
        # on repart de l'état précédent : une machine muette garde ses DERNIÈRES valeurs,
        # grisées côté widget, avec l'âge du silence — sinon l'écran se vide et on ne sait rien.
        precedent = dict(ETAT.get(mid) or {})
        entree = {"id": mid, "nom": nom, "ip": ip}
        if not precedent.get("online"):
            entree.pop("vu_s", None)
        else:
            for cle in ("ths", "temp_c", "watts", "acc", "rej", "best_session", "best_all",
                        "attendu_ths", "fan_rpm", "hw", "pool", "firmware", "pool_etat", "secours", "watts_estime"):
                if cle in precedent:
                    entree[cle] = precedent[cle]
        if typ == "cgminer":
            s = cgminer(ip, port, "summary")
            if not s:
                entree.update(online=False)
            else:
                mhs = s.get("MHS 5s")
                ghs = s.get("GHS 5s")
                if mhs is not None:
                    ths = nombre(mhs) / 1e6                 # MH/s → TH/s
                    entree["firmware"] = "Braiins OS"
                elif ghs is not None:
                    ths = nombre(ghs) / 1e3                 # GH/s → TH/s
                    entree["firmware"] = "Vnish"
                else:
                    ths = 0.0
                    entree["firmware"] = (s.get("Description") or "cgminer")[:18]
                entree.update(online=True, ths=round(ths, 2),
                              acc=s.get("Accepted"), rej=s.get("Rejected"),
                              best_session=nombre(s.get("Best Share")),
                              hw=s.get("Hardware Errors"),
                              uptime_s=s.get("Elapsed"))
                url, etat_pool, secours = etat_pools(cgminer_pools(ip, port))
                if url:
                    entree.update(pool=url, pool_etat=etat_pool, secours=secours)
                # Vnish publie les sondes de température et les ventilateurs dans « stats » ;
                # Braiins OS n'expose ni température ni puissance sur ce port (mesuré).
                st = cgminer(ip, port, "stats", fusion=True)
                if st:
                    chips = st.get("temp_chip1")
                    if isinstance(chips, str) and chips and chips != "-":
                        vals = [nombre(x) for x in chips.split("-") if x and x != "m"]
                        vals = [v for v in vals if v > 0]
                        if vals:
                            entree["temp_c"] = round(max(vals), 1)
                    elif nombre(st.get("temp1")) > 0:
                        entree["temp_c"] = round(nombre(st.get("temp1")), 1)
                    fans = [nombre(st.get(f"fan{i}")) for i in (1, 2, 3, 4)]
                    fans = [f for f in fans if f > 0]
                    if fans:
                        entree["fan_rpm"] = int(max(fans))
                    conso = sum(nombre(st.get(f"chain_consumption{i}")) for i in (1, 2, 3))
                    if conso > 0:
                        entree["watts"] = round(conso, 1)
                # Braiins OS avec identifiants : température, puissance estimée, ventilateurs (REST)
                entree.update(braiins_rest(mid, ip))
        else:
            d = axeos(ip, port)
            if not d:
                entree.update(online=False)
            else:
                entree.update(online=True,
                              ths=round(nombre(d.get("hashRate")) / 1e3, 2),   # GH/s → TH/s
                              temp_c=round(nombre(d.get("temp")), 1) or None,
                              watts=round(nombre(d.get("power")), 1) or None,
                              acc=d.get("sharesAccepted"), rej=d.get("sharesRejected"),
                              best_session=nombre(d.get("bestSessionDiff")),
                              best_all=nombre(d.get("bestDiff")),
                              attendu_ths=round(nombre(d.get("expectedHashrate")) / 1e3, 2) or None,
                              uptime_s=d.get("uptimeSeconds"),
                              firmware=(d.get("version") or "")[:18],
                              pool=d.get("stratumURL"),
                              pool_etat="secours" if d.get("isUsingFallbackStratum") else "vivant",
                              secours="disponible" if d.get("fallbackStratumURL") else "absent")
        if entree.get("online"):
            DERNIERE_VUE[mid] = time.time()
            entree["vu_s"] = 0
        else:
            entree["vu_s"] = int(time.time() - DERNIERE_VUE.get(mid, time.time()))
        # record : la meilleure share jamais vue par l'agrégateur, pour cette machine
        best = nombre(entree.get("best_session")) if entree.get("online") else 0.0
        if entree.get("best_all"):
            best = max(best, nombre(entree.get("best_all")))
        rec = RECORDS.get(mid) or {}
        if best > nombre(rec.get("best")):
            RECORDS[mid] = {"best": best, "ts": int(time.time())}
        if RECORDS.get(mid):
            entree["record"] = RECORDS[mid]["best"]
            entree["record_ts"] = RECORDS[mid]["ts"]
        try:
            comparer(precedent, entree)
        except Exception:
            pass
        with VERROU:
            ETAT[mid] = entree
            if entree.get("online"):
                h = HISTORIQUE.setdefault(mid, [])
                h.append(entree.get("ths") or 0.0)
                del h[:-HIST]


def histo_connexion():
    os.makedirs(os.path.dirname(FICHIER_HISTO), exist_ok=True)
    c = sqlite3.connect(FICHIER_HISTO, timeout=10)
    c.execute("CREATE TABLE IF NOT EXISTS mesures (ts INTEGER, id TEXT, ths REAL, temp REAL, watts REAL, best REAL)")
    c.execute("CREATE INDEX IF NOT EXISTS i_mesures ON mesures(id, ts)")
    return c


def enregistrer_historique():
    """Une ligne par machine et par minute ; purge au-delà de 8 jours."""
    global DERNIERE_MESURE
    maintenant = time.time()
    if maintenant - DERNIERE_MESURE < HISTO_PAS_S:
        return
    DERNIERE_MESURE = maintenant
    with VERROU:
        lignes = [(int(maintenant), mid, float(e.get("ths") or 0.0) if e.get("online") else None,
                   e.get("temp_c"), e.get("watts"), e.get("best_session"))
                  for mid, e in ETAT.items()]
    c = histo_connexion()
    try:
        c.executemany("INSERT INTO mesures VALUES (?,?,?,?,?,?)", lignes)
        c.execute("DELETE FROM mesures WHERE ts < ?", (int(maintenant - HISTO_RETENTION_S),))
        c.commit()
    finally:
        c.close()


def lire_historique(periode_s, points):
    """{id: [[ts, ths_moyen ou null], ...]} en `points` tranches régulières, plus le total."""
    fin = int(time.time())
    debut = fin - periode_s
    pas = max(60, periode_s // max(1, points))
    c = histo_connexion()
    try:
        rangs = c.execute(
            "SELECT id, (ts - ?) / ? AS t, AVG(ths), COUNT(ths) FROM mesures WHERE ts >= ? "
            "GROUP BY id, t ORDER BY t", (debut, pas, debut)).fetchall()
    finally:
        c.close()
    series = {}
    for mid, t, moyenne, n in rangs:
        series.setdefault(mid, {})[int(t)] = round(moyenne, 2) if n else None
    sortie = {}
    nb = periode_s // pas
    for mid, valeurs in series.items():
        sortie[mid] = [[debut + i * pas, valeurs.get(i)] for i in range(nb)]
    total = []
    for i in range(nb):
        vals = [v.get(i) for v in series.values() if v.get(i) is not None]
        total.append([debut + i * pas, round(sum(vals), 2) if vals else None])
    return {"periode_s": periode_s, "pas_s": pas, "series": sortie, "total": total}


def boucle():
    while True:
        try:
            relever()
            sauver_etat()
            enregistrer_historique()
            surveiller_decouverte()
            publier()
        except Exception:
            pass
        time.sleep(PERIODE)


def sauver_etat():
    """L'état survit à un redémarrage de l'agrégateur : le widget peut alors afficher les
    dernières valeurs connues d'une machine muette au lieu d'un tiret."""
    try:
        os.makedirs(os.path.dirname(FICHIER_ETAT), exist_ok=True)
        with VERROU:
            instantane = {"etat": dict(ETAT), "vue": dict(DERNIERE_VUE), "records": dict(RECORDS)}
        tmp = FICHIER_ETAT + ".tmp"
        with open(tmp, "w") as f:
            json.dump(instantane, f)
        os.replace(tmp, FICHIER_ETAT)
    except Exception:
        pass


def charger_etat():
    try:
        with open(FICHIER_ETAT) as f:
            d = json.load(f)
        ETAT.update(d.get("etat") or {})
        DERNIERE_VUE.update(d.get("vue") or {})
        RECORDS.update(d.get("records") or {})
    except Exception:
        pass


def sonde_cgminer(ip, delai=0.4):
    """Antminer : API cgminer sur 4028."""
    try:
        with socket.create_connection((ip, 4028), timeout=delai) as s:
            s.settimeout(delai + 0.4)
            s.sendall(b'{"command":"summary"}')
            brut = b""
            while True:
                bloc = s.recv(4096)
                if not bloc:
                    break
                brut += bloc
        d = json.loads(brut[:brut.rfind(b"}") + 1])
        if d.get("SUMMARY"):
            return {"id": f"auto_cg_{ip}", "nom": f"Antminer .{ip.split('.')[-1]}", "type": "cgminer", "port": 4028}
    except Exception:
        pass
    return None


def sonde_axeos(ip, delai=0.7):
    """AxeOS : Bitaxe, NerdQAxe, Octaxe…"""
    try:
        with urllib.request.urlopen(f"http://{ip}/api/system/info", timeout=delai) as r:
            d = json.loads(r.read())
        modele = d.get("boardVersion") or ""
        nom = ("NerdQAxe" if str(modele) == "" and d.get("frequency") else
               f"Bitaxe {modele}".strip() if modele else f"AxeOS .{ip.split('.')[-1]}")
        return {"id": f"auto_ax_{ip}", "nom": nom[:22], "type": "axeos", "port": 80}
    except Exception:
        return None


def scanner_reseau():
    """Balaie le /24 du serveur et rend {ip: description} pour ce qui n'est pas déjà configuré."""
    global DERNIER_SCAN
    prefixe = None
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("192.0.2.1", 9))       # aucune donnée envoyée : on lit juste l'adresse locale
            prefixe = ".".join(s.getsockname()[0].split(".")[:3])
    except Exception:
        return {}
    if not prefixe or prefixe.count(".") != 2:
        return {}
    connues = {m[3] for m in MINEURS}
    trouve = {}

    def travail(ip):
        if ip in connues:
            return
        m = sonde_cgminer(ip) or sonde_axeos(ip)
        if m:
            trouve[ip] = m

    with concurrent.futures.ThreadPoolExecutor(max_workers=48) as pool:
        list(pool.map(travail, [f"{prefixe}.{i}" for i in range(1, 255)]))
    DERNIER_SCAN = time.time()
    return trouve


def surveiller_decouverte():
    """Une machine configurée se tait depuis trop longtemps → on cherche qui répond sur le réseau."""
    global DECOUVERTS
    maintenant = time.time()
    silencieuses = []
    with VERROU:
        for m in MINEURS:
            etat = ETAT.get(m[0]) or {}
            if etat.get("online"):
                PREMIER_SILENCE.pop(m[0], None)
                continue
            # on horodate nous-mêmes le début du silence : ni « vu_s » ni l'état précédent ne
            # suffisent pour une machine jamais vue depuis le démarrage du service.
            debut = PREMIER_SILENCE.setdefault(m[0], maintenant)
            if maintenant - debut >= REVEIL_S:
                silencieuses.append(m)
    if not silencieuses:
        if DECOUVERTS:
            DECOUVERTS = {}          # tout est revenu : on oublie les trouvailles
        return
    if maintenant - DERNIER_SCAN < ESPACEMENT_SCAN_S:
        return
    trouve = scanner_reseau()
    if trouve:
        DECOUVERTS = trouve
        noms = ", ".join(f"{v['nom']} ({ip})" for ip, v in trouve.items())
        print(f"[découverte] {len(silencieuses)} machine(s) silencieuse(s) · nouveau(x) sur le réseau : {noms}", flush=True)
    else:
        print(f"[découverte] {len(silencieuses)} machine(s) silencieuse(s) · rien de nouveau sur le réseau", flush=True)



# ── instantané partagé ───────────────────────────────────────────────────
def corps_parc():
    """Le parc dans la forme EXACTE que sert /miners.json.

    Une seule construction pour le LAN et pour le relais : deux copies divergeraient, et le
    widget afficherait un jour deux vérités selon le chemin qui a répondu.
    """
    with VERROU:
        mineurs = [dict(v) for _, v in sorted(ETAT.items())]
        hist = {k: list(v) for k, v in HISTORIQUE.items()}
    en_ligne = [m for m in mineurs if m.get("online")]
    # les machines trouvées hors configuration (adresse changée, machine ajoutée au réseau)
    # apparaissent en fin de liste, marquées « auto », pour être visibles au lieu d'être muettes
    for ip, d in sorted(DECOUVERTS.items()):
        if any(m.get("ip") == ip for m in mineurs):
            continue
        mineurs.append({
            "id": d["id"], "nom": d["nom"], "ip": ip, "type": d["type"],
            "online": False, "auto": True, "vu_s": 0,
            "note": "trouvée sur le réseau mais absente de la configuration",
        })
    return {
        "genere": int(time.time()),
        "uptime_api_s": int(time.time()) - DEMARRE,
        "total_ths": round(sum(m.get("ths") or 0 for m in en_ligne), 2),
        "total_watts": round(sum(m.get("watts") or 0 for m in en_ligne), 0) or None,
        "en_ligne": len(en_ligne),
        "parc": len(MINEURS),
        "mineurs": mineurs,
        "historique": hist,
    }


# ── push sortant : consulter le parc hors du réseau local ────────────────
# Le relais est PUBLIC par construction (c'est ce qui permet de le joindre en 4G depuis
# n'importe quel téléphone). Donc on n'y publie AUCUNE adresse du foyer, et aucune adresse du
# tout : l'app ne peut pas piloter à distance par ce chemin, elle consulte. C'est le prix de
# « rien à installer sur le téléphone », et c'est écrit dans l'écran de l'app.
PUSH = {}
DERNIER_PUSH = [0.0]
POINTS_PUSH = 24          # historique tronqué : un message reste petit


def charger_push():
    """Bloc « push » facultatif de la configuration.

    Aucun secret dans la configuration elle-même : seulement le CHEMIN de fichiers en 600
    (même règle que les identifiants Braiins). Une configuration absente ou incomplète laisse
    simplement le push éteint — l'agrégateur ne doit jamais refuser de démarrer pour ça.
    """
    global PUSH
    PUSH = {}
    try:
        with open(CONFIG) as f:
            d = json.load(f)
    except Exception:
        return
    p = d.get("push") or {}
    url = (p.get("url") or "").rstrip("/")
    topic = p.get("topic") or ""
    if p.get("topic_fichier"):
        try:
            topic = open(os.path.expanduser(p["topic_fichier"])).read().strip()
        except Exception:
            print("[push] topic illisible : push désactivé", flush=True)
            return
    if not url or not topic:
        return
    mdp = ""
    if p.get("mdp_fichier"):
        try:
            mdp = open(os.path.expanduser(p["mdp_fichier"])).read().strip()
        except Exception:
            print("[push] mot de passe illisible : push désactivé", flush=True)
            return
    PUSH = {"url": url, "topic": topic, "user": p.get("user") or "", "mdp": mdp,
            "intervalle_s": int(p.get("intervalle_s") or 30)}
    print(f"[push] relais {url} · toutes les {PUSH['intervalle_s']} s", flush=True)


CACHE_RESUME_COUPES = {"t": 0.0, "valeur": None}


def resume_coupes():
    """Résumé des découpes pour le relais : de quoi voir QUIs se tait, même hors du foyer.

    L'analyse complète coûte 20 000 lignes ; on la garde 5 min, et on n'en publie que
    l'essentiel (épisodes, minutes cumulées, part du temps). L'écran détaillé, lui, ne
    s'ouvre qu'en réseau local.
    """
    maintenant = time.time()
    if CACHE_RESUME_COUPES["valeur"] is not None and maintenant - CACHE_RESUME_COUPES["t"] < 300:
        return CACHE_RESUME_COUPES["valeur"]
    try:
        analyse = analyser_coupes(4.0, 60)
    except Exception as e:
        print(f"[coupes] analyse impossible ({type(e).__name__})", flush=True)
        return None
    resume = {}
    for mid, m in analyse["machines"].items():
        resume[mid] = {"episodes": m["episodes"], "total_s": m["total_s"],
                       "plus_longue_s": m["plus_longue_s"], "part_pct": m["part_pct"]}
    resume["_trous"] = len(analyse["trous_agregateur"])
    CACHE_RESUME_COUPES.update({"t": maintenant, "valeur": resume})
    return resume


def message_leger(corps):
    """Ce qui part sur le relais : les chiffres, jamais le plan d'adressage."""
    mineurs = []
    for m in corps["mineurs"]:
        propre = {k: v for k, v in m.items() if k != "ip"}
        mineurs.append(propre)
    hist = {}
    for cle, serie in (corps.get("historique") or {}).items():
        hist[cle] = list(serie)[-POINTS_PUSH:]
    return {
        "genere": corps["genere"],
        "source": "push",
        "total_ths": corps["total_ths"],
        "total_watts": corps["total_watts"],
        "en_ligne": corps["en_ligne"],
        "parc": corps["parc"],
        "mineurs": mineurs,
        "historique": hist,
        "coupes": resume_coupes(),
    }


def publier():
    """Pousse l'état vers le relais, sans jamais bloquer ni casser le relevé."""
    if not PUSH:
        return
    maintenant = time.time()
    if maintenant - DERNIER_PUSH[0] < PUSH["intervalle_s"]:
        return
    DERNIER_PUSH[0] = maintenant
    try:
        corps = json.dumps(message_leger(corps_parc()), ensure_ascii=False).encode()
        requete = urllib.request.Request(f"{PUSH['url']}/{PUSH['topic']}", data=corps, method="POST")
        requete.add_header("Content-Type", "application/json")
        # Cloudflare bannit l'empreinte « Python-urllib » (403, error code 1010) : un agent
        # explicite est nécessaire, et il vaut mieux qu'il dise qui il est.
        requete.add_header("User-Agent", "mineurs-push/1.0")
        if PUSH["user"]:
            jeton = base64.b64encode(f"{PUSH['user']}:{PUSH['mdp']}".encode()).decode()
            requete.add_header("Authorization", "Basic " + jeton)
        with urllib.request.urlopen(requete, timeout=8) as r:
            if r.status not in (200, 202):
                print(f"[push] relais a répondu {r.status}", flush=True)
    except urllib.error.HTTPError as e:
        # le code et le corps disent POURQUOI (taille, authentification, droits) — sans eux,
        # « échec (HTTPError) » oblige à deviner, et on ne devine jamais un refus
        try:
            detail = e.read().decode()[:200]
        except Exception:
            detail = ""
        print(f"[push] refusé HTTP {e.code} : {detail} — le LAN continue", flush=True)
    except Exception as e:
        # un relais injoignable ne doit pas empêcher le parc d'être relevé et servi en LAN
        print(f"[push] échec ({type(e).__name__}: {e}) — le LAN continue", flush=True)



# ── découpes : quand une machine se tait, combien de temps, et dans quel état ────
CACHE_COUPES: dict = {"t": 0.0, "cle": None, "valeur": None}


def analyser_coupes(jours=4.0, min_s=60):
    """Épisodes de silence par machine, lus dans l'historique.

    Une ligne SANS débit veut dire que la machine n'a pas répondu au relevé de cette minute :
    c'est une découpe. On distingue soigneusement les **trous d'agrégateur** (aucune ligne du
    tout : le PC était arrêté) des découpes machines — les confondre ferait accuser le matériel
    pour une coupure de service, ce qui envoie chercher au mauvais endroit pendant des heures.

    La température AVANT la découpe est conservée : c'est elle qui sépare une mise en sécurité
    thermique d'un décrochage réseau, et c'est la question qu'on se pose en premier.
    """
    fin = int(time.time())
    debut = fin - int(jours * 86400)
    c = histo_connexion()
    try:
        lignes = c.execute(
            "SELECT id, ts, ths, temp FROM mesures WHERE ts >= ? ORDER BY id, ts", (debut,)).fetchall()
        horodatages = [r[0] for r in
                       c.execute("SELECT DISTINCT ts FROM mesures WHERE ts >= ? ORDER BY ts", (debut,))]
    finally:
        c.close()

    noms = {m[0]: m[1] for m in MINEURS}
    series = {}
    for mid, ts, ths, temp in lignes:
        series.setdefault(mid, []).append((ts, ths, temp))

    machines = {}
    for mid, serie in series.items():
        episodes = []
        debut_ep = None
        temp_avant = None
        for ts, ths, temp in serie:
            if ths is None:
                if debut_ep is None:
                    debut_ep = ts
                    temp_avant = temp
            elif debut_ep is not None:
                episodes.append((debut_ep, ts, ts - debut_ep, temp_avant))
                debut_ep = None
        if debut_ep is not None:
            episodes.append((debut_ep, serie[-1][0], serie[-1][0] - debut_ep, temp_avant))
        retenus = [e for e in episodes if e[2] >= min_s]
        total = sum(e[2] for e in retenus)
        span = (serie[-1][0] - serie[0][0]) if len(serie) > 1 else 1
        machines[mid] = {
            "nom": noms.get(mid, mid),
            "episodes": len(retenus),
            "total_s": int(total),
            "plus_longue_s": int(max((e[2] for e in retenus), default=0)),
            "part_pct": round(100.0 * total / span, 1) if span > 0 else 0.0,
            "derniers": [{"debut": int(e[0]), "duree_s": int(e[2]), "temp_avant": e[3]}
                         for e in retenus[-12:]][::-1],
        }

    trous = []
    for i in range(1, len(horodatages)):
        ecart = horodatages[i] - horodatages[i - 1]
        if ecart > 180:
            trous.append({"debut": int(horodatages[i - 1]), "duree_s": int(ecart)})

    return {
        "genere": fin,
        "debut": debut,
        "jours": jours,
        "min_s": min_s,
        "trous_agregateur": trous[-20:],
        "machines": machines,
    }


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _envoyer(self, corps, code=200, type_="application/json; charset=utf-8"):
        b = corps.encode() if isinstance(corps, str) else corps
        self.send_response(code)
        self.send_header("Content-Type", type_)
        self.send_header("Content-Length", str(len(b)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        if self.path.startswith("/miners.json"):
            self._envoyer(json.dumps(corps_parc(), ensure_ascii=False))
        elif self.path.startswith("/evenements.json"):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            try:
                depuis = float((q.get("depuis") or ["0"])[0])
            except ValueError:
                depuis = 0.0
            liste = [e for e in list(EVENEMENTS) if e["ts"] > depuis]
            self._envoyer(json.dumps({"maintenant": round(time.time(), 1), "evenements": liste[-200:]}, ensure_ascii=False))
        elif self.path.startswith("/historique.json"):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            periode = (q.get("periode") or ["24h"])[0]
            secondes = {"1h": 3600, "6h": 6 * 3600, "24h": 86400, "7j": 7 * 86400}.get(periode, 86400)
            try:
                points = max(12, min(400, int((q.get("points") or ["144"])[0])))
            except ValueError:
                points = 144
            try:
                self._envoyer(json.dumps(lire_historique(secondes, points), ensure_ascii=False))
            except Exception as e:
                self._envoyer(json.dumps({"erreur": type(e).__name__}), code=500)
        elif self.path.startswith("/coupes.json"):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            try:
                jours = max(0.25, min(8.0, float((q.get("jours") or ["4"])[0])))
            except ValueError:
                jours = 4.0
            try:
                min_s = max(0, min(3600, int((q.get("min_s") or ["60"])[0])))
            except ValueError:
                min_s = 60
            cle = (jours, min_s)
            # 20 000 lignes à parcourir : on ne le refait pas à chaque ouverture d'écran
            if CACHE_COUPES["cle"] == cle and time.time() - CACHE_COUPES["t"] < 60:
                self._envoyer(json.dumps(CACHE_COUPES["valeur"], ensure_ascii=False))
                return
            try:
                valeur = analyser_coupes(jours, min_s)
            except Exception as e:
                self._envoyer(json.dumps({"erreur": type(e).__name__}), code=500)
                return
            CACHE_COUPES.update({"t": time.time(), "cle": cle, "valeur": valeur})
            self._envoyer(json.dumps(valeur, ensure_ascii=False))
        elif self.path.startswith("/sante"):
            self._envoyer(json.dumps({"ok": True, "uptime_s": int(time.time()) - DEMARRE}))
        else:
            self._envoyer("mineurs-api : /miners.json", 200, "text/plain; charset=utf-8")


if __name__ == "__main__":
    charger_etat()
    charger_push()
    threading.Thread(target=boucle, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
