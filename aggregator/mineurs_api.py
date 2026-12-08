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
import json
import os
import socket
import threading
import time
import urllib.request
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
                        "attendu_ths", "fan_rpm", "hw", "pool", "firmware"):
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
                              pool=d.get("stratumURL"))
        if entree.get("online"):
            DERNIERE_VUE[mid] = time.time()
            entree["vu_s"] = 0
        else:
            entree["vu_s"] = int(time.time() - DERNIERE_VUE.get(mid, time.time()))
        with VERROU:
            ETAT[mid] = entree
            if entree.get("online"):
                h = HISTORIQUE.setdefault(mid, [])
                h.append(entree.get("ths") or 0.0)
                del h[:-HIST]


def boucle():
    while True:
        try:
            relever()
            sauver_etat()
        except Exception:
            pass
        time.sleep(PERIODE)


def sauver_etat():
    """L'état survit à un redémarrage de l'agrégateur : le widget peut alors afficher les
    dernières valeurs connues d'une machine muette au lieu d'un tiret."""
    try:
        os.makedirs(os.path.dirname(FICHIER_ETAT), exist_ok=True)
        with VERROU:
            instantane = {"etat": dict(ETAT), "vue": dict(DERNIERE_VUE)}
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
    except Exception:
        pass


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
        with VERROU:
            mineurs = [dict(v) for _, v in sorted(ETAT.items())]
            hist = {k: list(v) for k, v in HISTORIQUE.items()}
        if self.path.startswith("/miners.json"):
            en_ligne = [m for m in mineurs if m.get("online")]
            corps = {
                "genere": int(time.time()),
                "uptime_api_s": int(time.time()) - DEMARRE,
                "total_ths": round(sum(m.get("ths") or 0 for m in en_ligne), 2),
                "total_watts": round(sum(m.get("watts") or 0 for m in en_ligne), 0) or None,
                "en_ligne": len(en_ligne),
                "parc": len(MINEURS),
                "mineurs": mineurs,
                "historique": hist,
            }
            self._envoyer(json.dumps(corps, ensure_ascii=False))
        elif self.path.startswith("/sante"):
            self._envoyer(json.dumps({"ok": True, "uptime_s": int(time.time()) - DEMARRE}))
        else:
            self._envoyer("mineurs-api : /miners.json", 200, "text/plain; charset=utf-8")


if __name__ == "__main__":
    charger_etat()
    threading.Thread(target=boucle, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
