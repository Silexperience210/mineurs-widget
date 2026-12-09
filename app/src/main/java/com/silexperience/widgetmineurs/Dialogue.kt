package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Le diagnostic en français, pas en chiffres : c'est la différence entre un tableau de bord qu'on
 * interprète et un outil qui nomme la panne. Sert à la tuile du widget, à l'écran de détail et aux
 * notifications, pour qu'une même situation se lise partout pareil.
 */
object Dialogue {

    // Seuils en vigueur, rechargés depuis les réglages avant chaque rendu (voir [charger]).
    private var tempMax = Reglages.TEMP_DEFAUT.toDouble()
    private var debitMin = Reglages.DEBIT_DEFAUT_PCT / 100.0
    private var rejetMax = Reglages.REJET_DEFAUT_PCT / 100.0

    fun charger(ctx: Context) {
        tempMax = Reglages.tempAlerte(ctx)
        debitMin = Reglages.debitMin(ctx)
        rejetMax = Reglages.rejetMax(ctx)
    }

    fun silence(secondes: Int): String = when {
        secondes < 90 -> "muet depuis ${secondes} s"
        secondes < 5400 -> "muet depuis ${secondes / 60} min"
        secondes < 172800 -> "muet depuis ${secondes / 3600} h"
        else -> "muet depuis ${secondes / 86400} j"
    }

    /**
     * Phrase de diagnostic, ou null si tout va bien.
     * L'ordre des tests est celui de la gravité : silence, puis chaleur, puis débit, puis rejets.
     */
    fun diagnostic(m: JSONObject): String? {
        val enLigne = m.optBoolean("online", false)
        val vu = m.optInt("vu_s", 0)
        if (!enLigne) return if (vu > 0) silence(vu) else "injoignable"

        val temp = m.optDouble("temp_c", 0.0)
        if (temp >= tempMax) return "CHAUD ${MinersApi.entier(temp)} °C"

        // le pool d'abord : c'est la cause la plus fréquente d'un débit nul, et la machine la connaît
        if (m.optString("pool_etat") == "mort") {
            return when (m.optString("secours")) {
                "désactivé" -> "POOL MORT · SECOURS OFF"
                "absent" -> "POOL MORT · SANS SECOURS"
                else -> "POOL MORT"
            }
        }

        val ths = m.optDouble("ths", 0.0)
        if (ths <= 0.0) return "0 TH/S — POOL ?"

        val attendu = m.optDouble("attendu_ths", 0.0)
        if (attendu > 0 && ths < attendu * debitMin) {
            val pct = ((ths / attendu) * 100).toInt()
            return "$pct % DU DÉBIT ATTENDU"
        }

        val acc = m.optInt("acc", 0)
        val rej = m.optInt("rej", 0)
        if (acc + rej > 20 && rej.toDouble() / (acc + rej) > rejetMax) {
            return "$rej REJETÉES"
        }

        if (m.has("fan_rpm") && m.optInt("fan_rpm", 0) == 0) return "VENTILO À L'ARRÊT"

        return null
    }

    /** Couleur associée à l'état d'une machine (ambre dès qu'il y a quelque chose à dire). */
    fun teinte(m: JSONObject): Int = when {
        !m.optBoolean("online", false) -> 0xFFF59E0B.toInt()
        diagnostic(m) != null -> 0xFFF59E0B.toInt()
        else -> 0xFF22C55E.toInt()
    }

    /**
     * Envoie une commande à l'API cgminer (port 4028) et rend la réponse brute.
     * Sert aussi bien en lecture (`summary`, `pools`) qu'en écriture (`switchpool`, `restart`).
     */
    fun socketCgminer(ip: String, port: Int, payload: String, timeoutMs: Int = 2500): JSONObject? {
        var s: Socket? = null
        return try {
            s = Socket()
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            s.soTimeout = timeoutMs
            s.getOutputStream().write(payload.toByteArray())
            val texte = s.getInputStream().bufferedReader().readText()
            val fin = texte.lastIndexOf('}')
            if (fin < 0) null else JSONObject(texte.substring(0, fin + 1))
        } catch (e: Exception) {
            null
        } finally {
            try { s?.close() } catch (e: Exception) {}
        }
    }
}
