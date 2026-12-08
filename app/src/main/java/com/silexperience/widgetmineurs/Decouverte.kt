package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Découverte du parc depuis le téléphone, sans serveur.
 *
 * mDNS ne suffit pas : les Antminer n'annoncent rien. On balaie donc le /24 local et on sonde
 * les deux seules signatures qui existent dans ce petit monde :
 *   - TCP 4028, commande cgminer « summary » → Antminer (Braiins OS, Vnish, stock)
 *   - HTTP  /api/system/info             → AxeOS (Bitaxe, NerdQAxe, Octaxe…)
 */
object Decouverte {

    data class Mineur(val id: String, val nom: String, val type: String, val ip: String, val port: Int)

    private const val PREFS = "widget_mineurs"
    private const val CLE_PARC = "parc_decouvert"

    // ── réseau local ────────────────────────────────────────────────────
    /** Préfixe /24 du téléphone (ex. « 192.168.1 »), ou null si aucune IPv4 privée. */
    fun sousReseau(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (adresse in iface.inetAddresses) {
                    val a = adresse as? Inet4Address ?: continue
                    if (a.isLoopbackAddress) continue
                    val ip = a.hostAddress ?: continue
                    if (ip.startsWith("192.168.") || ip.startsWith("10.") ||
                        ip.matches(Regex("""172\.(1[6-9]|2\d|3[01])\..*"""))
                    ) {
                        val parties = ip.split(".")
                        if (parties.size == 4) return parties.take(3).joinToString(".")
                    }
                }
            }
        } catch (e: Exception) {
            // réseau indisponible : on rend null, l'appelant explique
        }
        return null
    }

    // ── sondes ──────────────────────────────────────────────────────────
    private fun suffixe(ip: String): String = " ." + ip.substringAfterLast('.')

    private fun sondeCgminer(ip: String): Mineur? {
        var s: Socket? = null
        return try {
            s = Socket()
            s.connect(InetSocketAddress(ip, 4028), 420)
            s.soTimeout = 700
            s.getOutputStream().write("{\"command\":\"summary\"}".toByteArray())
            val texte = s.getInputStream().bufferedReader().readText()
            val fin = texte.lastIndexOf('}')
            if (fin < 0) return null
            val d = JSONObject(texte.substring(0, fin + 1))
            val summ = d.optJSONArray("SUMMARY")?.optJSONObject(0) ?: return null
            val desc = summ.optString("Description", "")
            val nom = when {
                desc.contains("BOSer", true) || desc.contains("braiins", true) -> "Antminer · Braiins"
                desc.contains("Vnish", true) -> "Antminer · Vnish"
                desc.isNotBlank() -> desc.take(22)
                else -> "Antminer" + suffixe(ip)
            }
            Mineur("cg_$ip", nom, "cgminer", ip, 4028)
        } catch (e: Exception) {
            null
        } finally {
            try { s?.close() } catch (e: Exception) {}
        }
    }

    private fun sondeAxeos(ip: String): Mineur? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL("http://$ip/api/system/info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 420
                readTimeout = 700
                requestMethod = "GET"
            }
            if (c.responseCode != 200) return null
            val d = JSONObject(c.inputStream.bufferedReader().use(BufferedReader::readText))
            val modele = d.optString("boardVersion", "")
            val fw = d.optString("version", "")
            val nom = when {
                modele.contains("nerd", true) || d.has("hashRate_10m") -> "NerdQAxe"
                modele.isNotBlank() -> "Bitaxe $modele"
                else -> "AxeOS" + suffixe(ip)
            }
            Mineur("ax_$ip", nom.take(22), "axeos", ip, 80)
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    // ── balayage ────────────────────────────────────────────────────────
    /** Parcourt le /24 en parallèle. Rend la liste trouvée (vide si réseau absent). */
    fun scanner(progression: ((avancement: Int) -> Unit)? = null): List<Mineur> {
        val prefixe = sousReseau() ?: return emptyList()
        val trouvees = java.util.Collections.synchronizedList(ArrayList<Mineur>())
        val pool = Executors.newFixedThreadPool(48)
        val taches = ArrayList<Callable<Unit>>(254)
        var faites = java.util.concurrent.atomic.AtomicInteger(0)

        for (hote in 1..254) {
            val ip = "$prefixe.$hote"
            taches.add(Callable {
                try {
                    val m = sondeCgminer(ip) ?: sondeAxeos(ip)
                    if (m != null) trouvees.add(m)
                } finally {
                    val n = faites.incrementAndGet()
                    if (n % 16 == 0) progression?.invoke(n)
                }
            })
        }
        try {
            pool.invokeAll(taches)
        } catch (e: Exception) {
            // balayage interrompu : on rend ce qu'on a
        } finally {
            pool.shutdownNow()
        }
        return trouvees.sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 999 }
    }

    // ── cache local ─────────────────────────────────────────────────────
    fun charger(ctx: Context): List<Mineur> {
        val brut = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(CLE_PARC, null) ?: return emptyList()
        return try {
            val arr = JSONArray(brut)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Mineur(o.optString("id"), o.optString("nom"), o.optString("type"),
                       o.optString("ip"), o.optInt("port"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun enregistrer(ctx: Context, parc: List<Mineur>) {
        val arr = JSONArray()
        for (m in parc) {
            arr.put(JSONObject().apply {
                put("id", m.id); put("nom", m.nom); put("type", m.type)
                put("ip", m.ip); put("port", m.port)
            })
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(CLE_PARC, arr.toString()).putLong("parc_maj", System.currentTimeMillis() / 1000L).apply()
    }
}
