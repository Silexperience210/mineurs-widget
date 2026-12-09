package com.silexperience.widgetmineurs

import java.net.InetSocketAddress
import java.net.Socket

/**
 * Client HTTP minimal sur socket brut.
 *
 * Pourquoi pas `HttpURLConnection` : Android refuse la méthode `PATCH` (ProtocolException), et
 * AxeOS écrit ses réglages avec `PATCH /api/system`. Plutôt que d'ajouter OkHttp — donc une
 * dépendance à un projet qui n'en a aucune — on parle HTTP directement.
 */
object Http {

    data class Reponse(val code: Int, val corps: String)

    fun envoyer(
        ip: String,
        methode: String,
        chemin: String,
        corps: String? = null,
        port: Int = 80,
        timeoutMs: Int = 4000,
        entetes: Map<String, String> = emptyMap()
    ): Reponse? {
        var s: Socket? = null
        return try {
            s = Socket()
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            s.soTimeout = timeoutMs
            val donnees = corps?.toByteArray() ?: ByteArray(0)
            val entete = buildString {
                append("$methode $chemin HTTP/1.1\r\n")
                append("Host: $ip\r\n")
                append("User-Agent: mineurs-app\r\n")
                append("Accept: application/json\r\n")
                append("Accept-Encoding: identity\r\n")
                append("Connection: close\r\n")
                for ((cle, valeur) in entetes) append("$cle: $valeur\r\n")
                if (corps != null) {
                    append("Content-Type: application/json\r\n")
                    append("Content-Length: ${donnees.size}\r\n")
                }
                append("\r\n")
            }
            s.getOutputStream().apply {
                write(entete.toByteArray())
                if (donnees.isNotEmpty()) write(donnees)
                flush()
            }
            // Certaines cartes (ESP32 d'AxeOS) ne ferment jamais la connexion : une lecture qui
            // attend la fin du flux expire alors que la réponse est déjà complète. On garde donc
            // les octets reçus au lieu de tout jeter.
            val cumul = java.io.ByteArrayOutputStream()
            try {
                val tampon = ByteArray(8192)
                while (true) {
                    val n = s.getInputStream().read(tampon)
                    if (n <= 0) break
                    cumul.write(tampon, 0, n)
                }
            } catch (e: java.net.SocketTimeoutException) {
                // réponse probablement complète : on continue avec ce qu'on a
            }
            val brut = cumul.toByteArray()
            if (brut.isEmpty()) return null
            val coupure = indexDe(brut, byteArrayOf(13, 10, 13, 10))
            if (coupure < 0) return null
            val enteteReponse = String(brut.copyOfRange(0, coupure), Charsets.ISO_8859_1)
            val corpsBrut = brut.copyOfRange(coupure + 4, brut.size)
            val code = enteteReponse.lineSequence().firstOrNull()
                ?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
            val texte = if (enteteReponse.contains("chunked", ignoreCase = true))
                dechunk(corpsBrut) else String(corpsBrut, Charsets.UTF_8)
            Reponse(code, texte)
        } catch (e: Exception) {
            null
        } finally {
            try { s?.close() } catch (e: Exception) {}
        }
    }

    private fun indexDe(foin: ByteArray, aiguille: ByteArray): Int {
        if (aiguille.isEmpty() || foin.size < aiguille.size) return -1
        for (i in 0..foin.size - aiguille.size) {
            var ok = true
            for (j in aiguille.indices) {
                if (foin[i + j] != aiguille[j]) { ok = false; break }
            }
            if (ok) return i
        }
        return -1
    }

    private fun dechunk(brut: ByteArray): String {
        val sortie = StringBuilder()
        var i = 0
        while (i < brut.size) {
            var fin = i
            while (fin + 1 < brut.size && !(brut[fin] == 13.toByte() && brut[fin + 1] == 10.toByte())) fin++
            val taille = String(brut.copyOfRange(i, fin), Charsets.ISO_8859_1)
                .trim().substringBefore(';').toIntOrNull(16) ?: break
            if (taille == 0) break
            val debut = fin + 2
            if (debut + taille > brut.size) break
            sortie.append(String(brut.copyOfRange(debut, debut + taille), Charsets.UTF_8))
            i = debut + taille + 2
        }
        return sortie.toString()
    }
}
