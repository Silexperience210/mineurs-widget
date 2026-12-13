# Consulter le parc hors du Wi-Fi — le relais de push

Le widget ne sert à rien dehors si le téléphone ne peut pas joindre l'agrégateur. Ce document
décrit le chemin **push** : l'agrégateur publie son état vers un relais, l'app le lit. Aucun port
n'est ouvert sur la box, aucune adresse du foyer ne part sur le relais.

## Vue d'ensemble

```
mineurs-api.service ──POST toutes les 30 s──▶ ntfy (127.0.0.1:2588)
                                                   │
                                        cloudflared (tunnel dédié)
                                                   │
                                    https://mineurs-push.<domaine>/<topic>
                                                   │
                                                  app (lecture seule)
```

L'app essaie **LAN → adresse distante → relais**, et retient le chemin qui a répondu.

## 1. Le relais (ntfy, service utilisateur — aucun root)

Binaire officiel, empreinte vérifiée contre `checksums.txt` de la release GitHub :

```bash
curl -sSLO https://github.com/binwiederhier/ntfy/releases/download/v<X>/ntfy_<X>_linux_amd64.tar.gz
curl -sSLO https://github.com/binwiederhier/ntfy/releases/download/v<X>/checksums.txt
sha256sum -c <(grep 'linux_amd64.tar.gz$' checksums.txt)
install -m 755 ntfy_<X>_linux_amd64/ntfy ~/.local/bin/ntfy
```

Configuration (`~/.hermes/ntfy/server.yml`, `600`) — points qui comptent :

- `listen-http: 127.0.0.1:<port>` : le relais n'écoute **qu'en boucle locale**, le tunnel est le seul
  chemin entrant ;
- `auth-default-access: deny-all` + `enable-signup: false` : aucun accès anonyme ;
- `message-size-limit: "32k"` : l'instantané du parc fait quelques Ko, la limite par défaut de 4 Ko
  est trop basse ;
- `visitor-request-limit-burst` : à relever (300 / recharge 2 s), sinon l'app se prend un **429** dès
  qu'on ouvre deux écrans et croit à une panne.

**Démarrer le serveur une fois** avant de créer les comptes : `ntfy user add` échoue avec
`auth-file does not exist; please start the server at least once`.

Deux comptes, deux rôles :

| compte | rôle | usage |
|---|---|---|
| `mineurs` | `rw` sur le topic | l'agrégateur publie |
| `lecture` | `ro` sur le topic | le téléphone lit |

Le compte du téléphone est **en lecture seule** : un code d'appairage qui fuiterait ne permet pas
d'injecter de fausses valeurs.

```bash
NTFY_PASSWORD="$(cat ~/.hermes/ntfy/user.pass)" ntfy user add --role=user mineurs
ntfy access mineurs "<topic>" rw
NTFY_PASSWORD="$(cat ~/.hermes/ntfy/lecture.pass)" ntfy user add --role=user lecture
ntfy access lecture "<topic>" ro
```

Le mot de passe passe par la **variable d'environnement**, jamais en argument de commande.

## 2. Le tunnel (dédié, jamais une entrée de plus dans un tunnel de production)

Un `PUT` d'ingress **remplace la liste entière** : étendre le tunnel qui porte la boutique ou un
wallet, c'est risquer de les casser pour un simple ajout d'hôte.

1. `POST /accounts/{acc}/cfd_tunnel {"name": "...", "config_src": "cloudflare"}`
2. `GET  /accounts/{acc}/cfd_tunnel/{id}/token` → fichier `600`
3. `PUT  /accounts/{acc}/cfd_tunnel/{id}/configurations` → l'hôte, **puis** `http_status:404` en dernier
4. `POST /zones/{zone}/dns_records` → CNAME proxifié vers `<id>.cfargotunnel.com`
5. Unité utilisateur avec `EnvironmentFile=%h/.hermes/ntfy/tunnel.env` (le jeton n'apparaît ni dans
   l'unité, lisible par tous, ni dans `ps`)

## 3. La publication (agrégateur)

Bloc facultatif de `mineurs.config.json` — **des chemins, jamais des secrets** :

```json
"push": {
  "url": "https://mineurs-push.<domaine>",
  "topic_fichier": "/home/<user>/.hermes/ntfy/topic",
  "user": "mineurs",
  "mdp_fichier": "/home/<user>/.hermes/ntfy/user.pass",
  "intervalle_s": 30
}
```

`publier()` ne bloque jamais le relevé : un relais injoignable laisse le LAN intact et laisse une
ligne dans le journal du service.

Deux pièges payés :

- **Cloudflare refuse l'empreinte `Python-urllib`** : `403 error code: 1010`. Poser un agent
  explicite (`User-Agent: mineurs-push/1.0`), sinon l'échec ressemble à un service absent. Le même
  piège vaut pour le client Android, dont l'agent par défaut est celui de la JVM.
- Les messages sont **tronqués** (`historique` à 24 points) : un instantané complet dépasse la
  limite de taille et alourdit chaque lecture.

## 4. Vérifier, de bout en bout

```bash
# anonyme : doit être refusé
curl -sS -o /dev/null -w "%{http_code}\n" "https://<hôte>/<topic>/json?poll=1"
# mauvais mot de passe : 401
# compte lecture : 200 + dernier message
curl -sS -u "lecture:<mdp>" -A "mineurs-verif/1.0" "https://<hôte>/<topic>/json?poll=1&since=5m" | tail -1
# le compte lecture ne doit PAS pouvoir écrire
curl -sS -o /dev/null -w "%{http_code}\n" -u "lecture:<mdp>" -A "mineurs-verif/1.0" -X POST -d '{}' "https://<hôte>/<topic>"
```

Puis, sur l'appareil : les préférences doivent porter `source_donnees = push` et l'écran afficher
`⇄ push`.

## Ce que le relais ne fait pas

- Il ne transporte **aucune adresse IP** : on ne peut donc pas piloter à distance par ce chemin.
  C'est un choix, pas une limite technique oubliée.
- Il ne remplace pas la veille côté machine : les alertes Telegram du veilleur continuent de partir
  de l'agrégateur, indépendamment de ce que le téléphone regarde.
