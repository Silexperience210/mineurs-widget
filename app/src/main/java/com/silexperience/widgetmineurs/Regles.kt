package com.silexperience.widgetmineurs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Le moteur de règles : ce que l'app fait sans qu'on la regarde.
 *
 * Quatre règles, quatre décisions de conception :
 *
 *  1. **Une règle ne contourne jamais [Controles].** Tout passe par `appliquerReglages` /
 *     `redemarrerCgminer`, donc par le mode à blanc, les plafonds lus sur la machine, le journal
 *     horodaté et le retour arrière déjà éprouvés. Une règle qui écrirait en direct rendrait ces
 *     garde-fous décoratifs.
 *  2. **Une règle dit ce qu'elle ne sait pas faire.** L'éco nuit et la garde température n'agissent
 *     que sur les machines AxeOS (Bitaxe, NerdQAxe) : ce sont les seules dont la fréquence est
 *     lisible ET inscriptible sans mot de passe. Vnish est en lecture seule, Braiins OS passe par
 *     son API REST ; l'écran l'affiche au lieu de laisser croire que « tout est piloté ».
 *  3. **La garde température n'arme PAS le retour arrière de [Controles]** : ce retour restaure
 *     l'état précédent, c'est-à-dire la fréquence *plus élevée* qui a fait chauffer la machine.
 *     Elle gère donc sa propre hystérésis : elle redescend, attend que la machine refroidisse de
 *     4 °C pendant 10 min, puis restaure.
 *  4. **Aucun débit ne justifie de couper une machine.** La règle de puissance est une ALERTE, pas
 *     une écriture : l'écran le dit, pour que personne ne croie avoir armé un coupe-circuit.
 *
 * Anti-rebond : chaque condition à durée mémorise l'instant où elle a commencé, et chaque action
 * mémorise son dernier déclenchement. Un relevé toutes les 5 min ne doit pas produire 12 écritures
 * par heure sur la même machine.
 */
object Regles {

    private const val PREFS = "widget_mineurs"
    private const val CLE_JOURNAL = "r_journal"
    private const val TAILLE_JOURNAL = 60

    const val ECO_NUIT = "eco_nuit"
    const val GARDE_TEMP = "garde_temp"
    const val POOL_MORT = "pool_mort"
    const val PLAFOND_WATT = "plafond_watt"

    // valeurs par défaut, réglables dans l'écran
    const val ECO_DEBUT_H = 22
    const val ECO_FIN_H = 7
    const val ECO_FACTEUR_PCT = 70
    const val GARDE_SEUIL_C = 74
    const val GARDE_DUREE_MIN = 5
    const val GARDE_PAS_MHZ = 50
    const val GARDE_ANTIREBOND_MIN = 15
    const val GARDE_REFROIDI_C = 4.0
    const val GARDE_REFROIDI_S = 600L
    const val POOL_DUREE_MIN = 10
    const val POOL_ANTIREBOND_MIN = 30
    const val PLAFOND_W_DEFAUT = 800
    const val PLAFOND_ANTIREBOND_MIN = 60

    /** Une règle telle que l'écran la présente. Les libellés passent par [Tr.t] à l'affichage. */
    data class Desc(
        val id: String,
        val nom: String,
        val icone: String,
        val condition: String,
        val action: String,
        val actifParDefaut: Boolean,
        val ecritMateriel: Boolean
    )

    fun descriptions(): List<Desc> = listOf(
        Desc(
            ECO_NUIT, "Éco nuit", "🌙",
            "22:00 → 07:00 · AxeOS seulement",
            "fréquence à 70 %, restaurée au matin",
            true, true
        ),
        Desc(
            GARDE_TEMP, "Garde température", "🌡",
            "≥ 74 °C pendant 5 min",
            "−50 MHz, puis retour au refroidissement",
            true, true
        ),
        Desc(
            POOL_MORT, "Pool mort", "⛔",
            "0 TH/s et pool mort pendant 10 min",
            "relance le minage",
            true, true
        ),
        Desc(
            PLAFOND_WATT, "Plafond de puissance", "⚡",
            "parc au-dessus du plafond",
            "alerte seulement — aucune écriture",
            false, false
        )
    )

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun maintenant() = System.currentTimeMillis() / 1000L

    // ── état des interrupteurs et seuils ────────────────────────────────
    fun actif(ctx: Context, id: String): Boolean {
        val defaut = descriptions().firstOrNull { it.id == id }?.actifParDefaut ?: false
        return p(ctx).getBoolean("r_on_$id", defaut)
    }

    fun basculer(ctx: Context, id: String, actif: Boolean) {
        p(ctx).edit().putBoolean("r_on_$id", actif).apply()
        journaliser(ctx, id, if (actif) "armée" else "désarmée", "")
    }

    fun toutDesarmer(ctx: Context) {
        val e = p(ctx).edit()
        for (d in descriptions()) e.putBoolean("r_on_" + d.id, false)
        e.apply()
        journaliser(ctx, "regles", "tout désarmé", "")
    }

    fun nbArmes(ctx: Context): Int = descriptions().count { actif(ctx, it.id) }

    fun seuilTemp(ctx: Context): Int = p(ctx).getInt("r_temp", GARDE_SEUIL_C)
    fun facteurEco(ctx: Context): Int = p(ctx).getInt("r_facteur", ECO_FACTEUR_PCT)
    fun plafondWatt(ctx: Context): Int = p(ctx).getInt("r_plafond", PLAFOND_W_DEFAUT)
    fun debutNuit(ctx: Context): Int = p(ctx).getInt("r_debut", ECO_DEBUT_H)
    fun finNuit(ctx: Context): Int = p(ctx).getInt("r_fin", ECO_FIN_H)

    fun enregistrerSeuils(ctx: Context, temp: Int, facteur: Int, plafond: Int, debutH: Int, finH: Int) {
        p(ctx).edit()
            .putInt("r_temp", temp).putInt("r_facteur", facteur).putInt("r_plafond", plafond)
            .putInt("r_debut", debutH).putInt("r_fin", finH).apply()
    }

    fun seuils(ctx: Context): IntArray =
        intArrayOf(seuilTemp(ctx), facteurEco(ctx), plafondWatt(ctx), debutNuit(ctx), finNuit(ctx))

    // ── évaluation ──────────────────────────────────────────────────────
    /**
     * Appelée à chaque relevé frais (jamais sur le cache : une règle qui agit sur des chiffres
     * périmés écrit dans le vide). Renvoie les messages des règles qui ont déclenché quelque chose.
     */
    fun evaluer(ctx: Context, json: JSONObject?): List<String> {
        if (json == null) return emptyList()
        val messages = ArrayList<String>()
        for (etape in listOf<(Context, JSONObject) -> List<String>>(
            ::ecoNuit, ::gardeTemp, ::poolMort, ::plafondWatt
        )) {
            try {
                messages.addAll(etape(ctx, json))
            } catch (e: Throwable) {
                // une règle qui casse ne doit pas emporter le relevé ni les autres règles
                journaliser(ctx, "moteur", "erreur " + e.javaClass.simpleName, e.message ?: "")
            }
        }
        return messages
    }

    // ── 1. éco nuit ─────────────────────────────────────────────────────
    private fun dansPlageNuit(ctx: Context): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val debut = debutNuit(ctx)
        val fin = finNuit(ctx)
        return if (debut > fin) h >= debut || h < fin else h in debut until fin
    }

    private fun ecoNuit(ctx: Context, json: JSONObject): List<String> {
        if (!actif(ctx, ECO_NUIT)) return emptyList()
        val prefs = p(ctx)
        val dansPlage = dansPlageNuit(ctx)
        val applique = prefs.getBoolean("r_eco_applique", false)
        val out = ArrayList<String>()

        if (dansPlage && !applique) {
            val avant = JSONObject()
            var faites = 0
            var ignorees = 0
            for (m in machinesEnLigne(json)) {
                val freq = lireFreq(m.ip)
                if (freq == null || freq <= 400) { ignorees++; continue }
                val cible = maxOf(400, freq * facteurEco(ctx) / 100)
                if (cible >= freq) { ignorees++; continue }
                val champs = JSONObject().put("frequency", cible)
                val av = JSONObject().apply {
                    put("ip", m.ip); put("nom", m.nom); put("frequency", freq)
                }
                val r = Controles.appliquerReglages(ctx, m.ip, m.nom, champs, av, false)
                if (r.ok) {
                    avant.put(m.ip, freq)
                    faites++
                    out.add(m.nom + " : " + freq + " → " + cible + " MHz")
                } else {
                    out.add(m.nom + " : " + r.message)
                }
            }
            prefs.edit().putBoolean("r_eco_applique", true).putString("r_eco_avant", avant.toString()).apply()
            journaliser(ctx, ECO_NUIT, "appliquée à $faites machine(s)" + if (ignorees > 0) ", $ignorees ignorée(s)" else "", "")
            if (faites == 0) out.add(Tr.t("aucune machine AxeOS à régler"))

        } else if (!dansPlage && applique) {
            val avant = try { JSONObject(prefs.getString("r_eco_avant", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
            val cles = avant.keys()
            var rendues = 0
            while (cles.hasNext()) {
                val ip = cles.next()
                val freq = avant.optInt(ip, 0)
                if (freq <= 0) continue
                val nom = nomDe(json, ip) ?: ip
                val courante = lireFreq(ip)
                if (courante != null && courante == freq) { rendues++; continue }
                val champs = JSONObject().put("frequency", freq)
                val av = JSONObject().apply {
                    put("ip", ip); put("nom", nom); put("frequency", courante ?: 0)
                }
                val r = Controles.appliquerReglages(ctx, ip, nom, champs, av, false)
                if (r.ok) rendues++
            }
            prefs.edit().putBoolean("r_eco_applique", false).remove("r_eco_avant").apply()
            journaliser(ctx, ECO_NUIT, "fin de plage", "$rendues machine(s) rendue(s) à leur fréquence")
            if (rendues > 0) out.add(Tr.t("fin de la plage éco — fréquences d'origine restaurées"))
        }
        return out
    }

    // ── 2. garde température ────────────────────────────────────────────
    private fun gardeTemp(ctx: Context, json: JSONObject): List<String> {
        if (!actif(ctx, GARDE_TEMP)) return emptyList()
        val prefs = p(ctx)
        val seuil = seuilTemp(ctx).toDouble()
        val now = maintenant()
        val out = ArrayList<String>()

        for (m in machinesEnLigne(json)) {
            val temp = m.json.optDouble("temp_c", 0.0)
            if (temp <= 0) continue
            val cleCond = "r_cond_garde_" + m.ip
            val cleOrig = "r_orig_garde_" + m.ip

            if (temp >= seuil) {
                val debut = prefs.getLong(cleCond, 0L)
                if (debut == 0L) {
                    prefs.edit().putLong(cleCond, now).apply()
                    continue
                }
                if (now - debut < GARDE_DUREE_MIN * 60L) continue
                val dernier = prefs.getLong("r_der_garde_" + m.ip, 0L)
                if (now - dernier < GARDE_ANTIREBOND_MIN * 60L) continue

                val freq = lireFreq(m.ip) ?: continue
                val cible = maxOf(400, freq - GARDE_PAS_MHZ)
                if (cible >= freq) continue
                val champs = JSONObject().put("frequency", cible)
                val av = JSONObject().apply { put("ip", m.ip); put("nom", m.nom); put("frequency", freq) }
                val r = Controles.appliquerReglages(ctx, m.ip, m.nom, champs, av, false)
                if (r.ok) {
                    prefs.edit().putInt(cleOrig, freq).putLong("r_der_garde_" + m.ip, now).apply()
                    journaliser(ctx, GARDE_TEMP,
                        m.nom + " " + MinersApi.entier(temp) + " °C",
                        freq.toString() + " → " + cible.toString() + " MHz")
                    out.add(m.nom + " : " + MinersApi.entier(temp) + " °C → −" +
                        GARDE_PAS_MHZ.toString() + " MHz")
                }
            } else if (temp <= seuil - GARDE_REFROIDI_C) {
                val orig = prefs.getInt(cleOrig, 0)
                if (orig > 400) {
                    val cleFroid = "r_cond_froid_" + m.ip
                    val debut = prefs.getLong(cleFroid, 0L)
                    if (debut == 0L) {
                        prefs.edit().putLong(cleFroid, now).apply()
                    } else if (now - debut >= GARDE_REFROIDI_S) {
                        val courante = lireFreq(m.ip)
                        val champs = JSONObject().put("frequency", orig)
                        val av = JSONObject().apply {
                            put("ip", m.ip); put("nom", m.nom); put("frequency", courante ?: 0)
                        }
                        val r = Controles.appliquerReglages(ctx, m.ip, m.nom, champs, av, false)
                        if (r.ok) {
                            prefs.edit().remove(cleOrig).remove(cleFroid).remove(cleCond).apply()
                            journaliser(ctx, GARDE_TEMP, m.nom + " refroidie",
                                "retour à " + orig.toString() + " MHz")
                            out.add(m.nom + " : refroidie, fréquence d'origine restaurée")
                        }
                    }
                } else {
                    prefs.edit().remove(cleCond).remove("r_cond_froid_" + m.ip).apply()
                }
            } else {
                // entre (seuil − 4 °C) et le seuil : on ne rend pas la main, mais on réarme la durée
                prefs.edit().remove(cleCond).apply()
            }
        }
        return out
    }

    // ── 3. pool mort ────────────────────────────────────────────────────
    private fun poolMort(ctx: Context, json: JSONObject): List<String> {
        if (!actif(ctx, POOL_MORT)) return emptyList()
        val prefs = p(ctx)
        val now = maintenant()
        val arr = json.optJSONArray("mineurs") ?: return emptyList()
        val out = ArrayList<String>()

        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (!m.optBoolean("online", true)) continue
            val cle = "r_cond_pool_" + m.optString("ip")
            val ths = m.optDouble("ths", 0.0)
            val poolMort = m.optString("pool_etat") == "mort"
            val muet = ths <= 0.05 && poolMort

            if (!muet) { prefs.edit().remove(cle).apply(); continue }

            val debut = prefs.getLong(cle, 0L)
            if (debut == 0L) { prefs.edit().putLong(cle, now).apply(); continue }
            if (now - debut < POOL_DUREE_MIN * 60L) continue
            val ip = m.optString("ip")
            val dernier = prefs.getLong("r_der_pool_" + ip, 0L)
            if (now - dernier < POOL_ANTIREBOND_MIN * 60L) continue

            val nom = m.optString("nom", ip)
            val r = Controles.redemarrerCgminer(ctx, ip)
            prefs.edit().putLong("r_der_pool_" + ip, now).remove(cle).apply()
            journaliser(ctx, POOL_MORT, nom + " à 0 TH/s, pool mort", r.message)
            out.add(nom + " : " + r.message)
        }
        return out
    }

    // ── 4. plafond de puissance (alerte, jamais d'écriture) ─────────────
    private fun plafondWatt(ctx: Context, json: JSONObject): List<String> {
        if (!actif(ctx, PLAFOND_WATT)) return emptyList()
        val prefs = p(ctx)
        val plafond = plafondWatt(ctx)
        val total = json.optDouble("total_watts", 0.0)
        if (total <= 0.0) return emptyList()
        if (total <= plafond) {
            if (prefs.getBoolean("r_plafond_depasse", false)) {
                prefs.edit().putBoolean("r_plafond_depasse", false).apply()
                journaliser(ctx, PLAFOND_WATT, "retour sous le plafond", MinersApi.entier(total) + " W")
                return listOf(Tr.t("parc repassé sous le plafond de puissance"))
            }
            return emptyList()
        }
        val now = maintenant()
        if (now - prefs.getLong("r_der_plafond", 0L) < PLAFOND_ANTIREBOND_MIN * 60L) return emptyList()
        prefs.edit().putLong("r_der_plafond", now).putBoolean("r_plafond_depasse", true).apply()
        val msg = Tr.t("parc à ") + MinersApi.entier(total) + " W, plafond " +
            MinersApi.entier(plafond.toDouble()) + " W"
        journaliser(ctx, PLAFOND_WATT, msg, Tr.t("alerte seule — rien n'a été écrit"))
        return listOf(msg)
    }

    // ── aide ────────────────────────────────────────────────────────────
    private data class Cible(val ip: String, val nom: String, val json: JSONObject)

    /**
     * Les machines en ligne, SANS filtrer sur un type.
     *
     * Piège payé : filtrer sur `type == "axeos"` marchait en mode direct (où [Collecte] ajoute ce
     * champ) et rendait les deux règles d'écriture **totalement inertes** dès que les chiffres
     * venaient de l'agrégateur — son JSON ne porte pas de champ `type`. L'écran affichait
     * « PILOTABLES 0/4 » avec deux AxeOS sur le réseau. La capacité se teste donc par la ROUTE :
     * une machine est pilotable si `/api/system/info` répond avec une fréquence plausible, et c'est
     * [lireFreq] qui tranche, appel par appel.
     */
    private fun machinesEnLigne(json: JSONObject): List<Cible> {
        val arr = json.optJSONArray("mineurs") ?: return emptyList()
        val out = ArrayList<Cible>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (!m.optBoolean("online", true)) continue
            val ip = m.optString("ip")
            if (ip.isBlank()) continue
            out.add(Cible(ip, m.optString("nom", ip), m))
        }
        return out
    }

    /** Combien de machines acceptent réellement une écriture de fréquence — mesuré, pas supposé. */
    fun compterPilotables(json: JSONObject?): Pair<Int, Int> {
        if (json == null) return 0 to 0
        val arr = json.optJSONArray("mineurs") ?: return 0 to 0
        var total = 0
        var pilotables = 0
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            total++
            if (!m.optBoolean("online", true)) continue
            val ip = m.optString("ip")
            if (ip.isBlank()) continue
            if (lireFreq(ip) != null) pilotables++
        }
        return pilotables to total
    }

    /** Fréquence actuelle lue sur la machine — jamais supposée. null si illisible. */
    private fun lireFreq(ip: String): Int? {
        val r = Http.envoyer(ip, "GET", "/api/system/info", null, 80, 1500) ?: return null
        if (r.code != 200) return null
        return try {
            val d = JSONObject(r.corps)
            val f = d.optInt("frequency", 0)
            if (f in 100..1600) f else null
        } catch (e: Exception) {
            null
        }
    }

    private fun nomDe(json: JSONObject, ip: String): String? {
        val arr = json.optJSONArray("mineurs") ?: return null
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (m.optString("ip") == ip) return m.optString("nom", ip)
        }
        return null
    }

    // ── journal ─────────────────────────────────────────────────────────
    fun journaliser(ctx: Context, regle: String, quoi: String, resultat: String) {
        val prefs = p(ctx)
        val arr = try { JSONArray(prefs.getString(CLE_JOURNAL, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        val entree = JSONObject().apply {
            put("t", maintenant()); put("regle", regle); put("quoi", quoi)
            if (resultat.isNotBlank()) put("res", resultat)
        }
        val neuf = JSONArray()
        neuf.put(entree)
        for (i in 0 until minOf(arr.length(), TAILLE_JOURNAL - 1)) neuf.put(arr.optJSONObject(i))
        prefs.edit().putString(CLE_JOURNAL, neuf.toString()).apply()
    }

    fun journal(ctx: Context): List<JSONObject> {
        val brut = p(ctx).getString(CLE_JOURNAL, "[]") ?: "[]"
        return try {
            val arr = JSONArray(brut)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Ce que l'écran affiche en tête : la règle qui agit en ce moment, ou l'état neutre. */
    fun etatCourant(ctx: Context): String {
        if (actif(ctx, ECO_NUIT) && dansPlageNuit(ctx) && p(ctx).getBoolean("r_eco_applique", false))
            return Tr.t("Éco nuit")
        if (actif(ctx, ECO_NUIT) && dansPlageNuit(ctx)) return Tr.t("Éco nuit")
        if (actif(ctx, ECO_NUIT)) return Tr.t("Jour")
        return Tr.t("Aucune règle active")
    }
}
