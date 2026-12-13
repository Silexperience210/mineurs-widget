package com.silexperience.widgetmineurs

import com.silexperience.widgetmineurs.Tr.texteTr

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import org.json.JSONObject

/**
 * Widget d'écran d'accueil : une tuile par machine, dans l'ordre où le parc les annonce.
 *
 * Aucun identifiant de machine n'est codé en dur : que la source soit l'agrégateur ou la
 * découverte directe du LAN, ce sont les entrées du JSON qui décident des tuiles. Une
 * installation neuve affiche donc n'importe quel parc, sans recompilation.
 */
class MinersWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH = "com.silexperience.widgetmineurs.REFRESH"
        private const val TUILES = 4

        private fun idDot(i: Int) = when (i) {
            1 -> R.id.t1_dot; 2 -> R.id.t2_dot; 3 -> R.id.t3_dot; else -> R.id.t4_dot
        }
        private fun idNom(i: Int) = when (i) {
            1 -> R.id.t1_name; 2 -> R.id.t2_name; 3 -> R.id.t3_name; else -> R.id.t4_name
        }
        private fun idBig(i: Int) = when (i) {
            1 -> R.id.t1_big; 2 -> R.id.t2_big; 3 -> R.id.t3_big; else -> R.id.t4_big
        }
        private fun idMeta(i: Int) = when (i) {
            1 -> R.id.t1_meta; 2 -> R.id.t2_meta; 3 -> R.id.t3_meta; else -> R.id.t4_meta
        }
        private fun idSpark(i: Int) = when (i) {
            1 -> R.id.t1_spark; 2 -> R.id.t2_spark; 3 -> R.id.t3_spark; else -> R.id.t4_spark
        }
        private fun idBest(i: Int) = when (i) {
            1 -> R.id.t1_best; 2 -> R.id.t2_best; 3 -> R.id.t3_best; else -> R.id.t4_best
        }

        private const val PERIODE_REVEIL_MS = 5L * 60L * 1000L
        private val VERT = Color.parseColor("#22C55E")
        private val AMBRE = Color.parseColor("#F59E0B")
    }

    /**
     * Réveil auto-enchaîné : `updatePeriodMillis` ne descend pas sous 30 min, ce qui donne
     * l'impression d'un widget figé. On programme donc un rafraîchissement toutes les 5 min, et
     * chaque passage reprogramme le suivant. Doze peut l'espacer — jamais le garantir.
     */
    private fun programmerReveil(ctx: Context) {
        val mgr = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            ctx, 7,
            Intent(ctx, MinersWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            mgr.set(AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + PERIODE_REVEIL_MS, pi)
        } catch (e: Exception) {
            // refusé par certains constructeurs : le widget restera au rythme d'Android
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Surveillance.planifier(ctx)      // poser le widget arme la veille
        programmerReveil(ctx)
        val cache = MinersApi.cached(ctx)
        for (id in ids) dessiner(ctx, mgr, id, cache)
        rafraichir(ctx, ids)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, MinersWidget::class.java))
            rafraichir(ctx, ids)
        }
    }

    /** Aller-retour réseau hors du fil principal, puis redessin des widgets. */
    private fun rafraichir(ctx: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val attente = goAsync()
        val mgr = AppWidgetManager.getInstance(ctx)
        Thread {
            try {
                val json = Collecte.obtenir(ctx)
                if (json != null) {
                    MinersApi.cache(ctx, json)
                    // les règles n'agissent QUE sur un relevé frais : jamais sur le cache périmé
                    Regles.evaluer(ctx, json)
                }
                val aAfficher = json ?: MinersApi.cached(ctx)
                for (id in ids) dessiner(ctx, mgr, id, aAfficher)
            } finally {
                programmerReveil(ctx)     // le prochain réveil s'arme après chaque passage
                attente.finish()
            }
        }.start()
    }

    private fun dessiner(ctx: Context, mgr: AppWidgetManager, widgetId: Int, json: JSONObject?) {
        Dialogue.charger(ctx)
        val v = RemoteViews(ctx.packageName, R.layout.widget_miners)

        if (json == null) {
            v.texteTr(R.id.total_ths, "—")
            v.texteTr(R.id.online_txt, "aucun mineur")
            v.texteTr(R.id.maj_txt, "")
            v.texteTr(R.id.foot_txt, "Ouvrir l'app → Rechercher mes mineurs")
            v.setImageViewBitmap(R.id.barre_parc, Effets.barreParc(ctx, 0.0))
            v.texteTr(R.id.loterie1, "RÉSEAU INCONNU")
            v.texteTr(R.id.loterie2, "loterie indisponible hors ligne")
            for (i in 1..TUILES) {
                v.texteTr(idNom(i), "—")
                v.texteTr(idBig(i), "—")
                v.texteTr(idMeta(i), "")
                v.texteTr(idBest(i), "—")
                v.setInt(idBest(i), "setBackgroundResource", 0)
                v.setImageViewBitmap(idDot(i), Effets.voyant(ctx, 0))
                v.setImageViewBitmap(idSpark(i), Effets.courbe(ctx, emptyList(), false))
            }
        } else {
            // même règle que le tableau de bord : le grand chiffre somme CE QUI EST AFFICHÉ.
            // Une machine muette garde sa dernière valeur sur sa tuile, donc elle compte — sinon
            // le widget annonce « 0,00 TH/s » au-dessus de tuiles qui affichent 20 TH/s.
            val arrW = json.optJSONArray("mineurs")
            val muettesW = MinersApi.muettes(arrW)
            val total = if (muettesW > 0) MinersApi.totalConnu(arrW)
                        else json.optDouble("total_ths", 0.0)
            val parc = json.optInt("parc", 0)
            val enLigne = json.optInt("en_ligne", 0)
            val genere = json.optLong("genere", 0L)
            val age = (System.currentTimeMillis() / 1000L) - genere
            val direct = json.optString("source", "") == "direct"

            v.texteTr(R.id.total_ths, MinersApi.deux(total))
            v.texteTr(R.id.online_txt, when {
                enLigne == 0 && parc > 0 -> if (Tr.anglais()) "none online · last known" else "aucun en ligne · dernier connu"
                muettesW > 0 -> if (Tr.anglais()) "$enLigne/$parc online · $muettesW silent"
                               else "$enLigne/$parc en ligne · $muettesW muettes"
                else -> "$enLigne/$parc en ligne"
            })
            if (muettesW > 0) v.setInt(R.id.total_ths, "setTextColor", Color.parseColor("#93A1B0"))
            // la source est dite en clair : une valeur venue du réseau mobile ne se lit pas
            // comme une valeur du réseau local, et une valeur du cache ne se lit pas comme du direct
            val origine = when {
                direct -> " · direct"
                MinersApi.source(ctx) == "distant" -> " · ⇄ distant"
                MinersApi.source(ctx) == "push" -> " · ⇄ push"
                else -> ""
            }
            v.texteTr(R.id.maj_txt, (if (age >= 0) MinersApi.age(age) else "") + origine)

            // liste des machines, dans l'ordre annoncé par la source
            val machines = ArrayList<JSONObject>()
            val historique = json.optJSONObject("historique")
            val arr = json.optJSONArray("mineurs")
            if (arr != null) for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { machines.add(it) }
            }

            // charge du parc : débit réel sur débit attendu si les firmwares l'annoncent,
            // sinon simplement la part de machines qui répondent
            var attendu = 0.0
            var watts = 0.0
            var meilleure = 0.0
            for (m in machines) {
                attendu += m.optDouble("attendu_ths", 0.0)
                watts += m.optDouble("watts", 0.0)
                val b = m.optDouble("best_session", 0.0)
                if (b > meilleure) meilleure = b
            }
            val ratio = MinersApi.chargeParc(json.optJSONArray("mineurs"), parc, enLigne)
            // emblème : le disque tourne au rythme du débit réel ; parc muet = disque figé
            val totalThs = json.optDouble("total_ths", 0.0)
            val intervalle = if (enLigne == 0 || totalThs <= 0.0) 3_600_000
                else (440.0 * (1.0 + 20.0 / (totalThs + 20.0)) / 1.5).toInt().coerceIn(220, 900)
            v.setInt(R.id.embleme, "setFlipInterval", intervalle)
            v.setImageViewBitmap(R.id.barre_parc, Effets.barreParc(ctx, ratio))

            // ── jauge de loterie : la vérité du solo mineur, pas un rendement ──
            val reseau = Reseau.obtenir(ctx)
            val meilleureShare = machines.maxOfOrNull { it.optDouble("best_session", 0.0) } ?: 0.0
            if (reseau == null || reseau.difficulte <= 0) {
                v.texteTr(R.id.loterie1, "RÉSEAU INCONNU")
                v.texteTr(R.id.loterie2, "difficulté indisponible (pas de réseau) · best " + MinersApi.diff(meilleureShare))
            } else {
                val spb = Reseau.secondesParBloc(reseau.difficulte, total)
                val chance = Reseau.chanceParAn(spb)
                val sats = Reseau.satsParJour(spb)
                val chanceTxt = if (chance >= 1) String.format(Tr.locale(), "%.1f", chance)
                                else String.format(Tr.locale(), "%.2f", chance)
                v.texteTr(
                    R.id.loterie1,
                    "1 BLOC / " + Reseau.duree(spb) + " · " + chanceTxt + " %/AN · ≈" +
                        MinersApi.entier(sats) + " SATS/J"
                )
                val jackpot = if (reseau.prixUsd > 0)
                    "${MinersApi.recompense()} BTC ≈ " + MinersApi.entier(3.125 * reseau.prixUsd) + " $"
                else "${MinersApi.recompense()} BTC"
                val facteur = Reseau.facteur(reseau.difficulte, meilleureShare)
                val best = if (facteur > 0)
                    "BEST = 1/" + MinersApi.entier(facteur) + " DE LA DIFF"
                else "BEST " + MinersApi.diff(meilleureShare)
                v.texteTr(R.id.loterie2, "JACKPOT " + jackpot + " · " + best)
            }

            for (rang in 1..TUILES) {
                val m = machines.getOrNull(rang - 1)
                if (m == null) {
                    v.texteTr(idNom(rang), "—")
                    v.texteTr(idBig(rang), "—")
                    v.texteTr(idMeta(rang), if (rang - 1 == machines.size && machines.isNotEmpty()) "libre" else "")
                    v.setInt(idMeta(rang), "setTextColor", Color.parseColor("#5C6875"))
                    v.texteTr(idBest(rang), "—")
                    v.setInt(idBest(rang), "setBackgroundResource", 0)
                    v.setImageViewBitmap(idDot(rang), Effets.voyant(ctx, 0))
                    v.setImageViewBitmap(idSpark(rang), Effets.courbe(ctx, emptyList(), false))
                    continue
                }

                val id = m.optString("id")
                val enMarche = m.optBoolean("online", false)
                val ths = m.optDouble("ths", 0.0)
                val best = m.optDouble("best_session", 0.0)
                val muetDepuis = m.optInt("vu_s", 0)

                v.texteTr(idNom(rang), m.optString("nom", id).uppercase())

                val souci = Dialogue.diagnostic(m)
                if (!enMarche && ths > 0.0) {
                    v.texteTr(idBig(rang), MinersApi.deux(ths))
                    v.setInt(idBig(rang), "setTextColor", Color.parseColor("#6E7C89"))
                    v.texteTr(idMeta(rang), souci ?: Dialogue.silence(muetDepuis))
                    v.setInt(idMeta(rang), "setTextColor", AMBRE)
                } else {
                    v.texteTr(idBig(rang), if (enMarche) MinersApi.deux(ths) else "—")
                    v.setInt(idBig(rang), "setTextColor", Color.parseColor("#E7EDF3"))
                    if (souci != null) {
                        // une anomalie remplace les chiffres : c'est elle qu'il faut lire
                        v.texteTr(idMeta(rang), souci)
                        v.setInt(idMeta(rang), "setTextColor", AMBRE)
                    } else {
                        v.texteTr(idMeta(rang), meta(m, enMarche))
                        v.setInt(idMeta(rang), "setTextColor", Color.parseColor("#8A97A6"))
                    }
                }

                v.setImageViewBitmap(idDot(rang), Effets.voyant(ctx, Dialogue.teinte(m)))

                // meilleure difficulté de la SESSION — en solo, c'est le ticket qui compte
                v.texteTr(idBest(rang), if (best > 0) "◆ " + MinersApi.diff(best) else "—")
                val haut = best >= 1e9
                v.setInt(idBest(rang), "setTextColor", Color.parseColor(if (haut) "#FF6A00" else "#8A97A6"))
                v.setInt(idBest(rang), "setBackgroundResource", if (haut) R.drawable.pill_best else 0)

                val serie = ArrayList<Double>()
                historique?.optJSONArray(id)?.let { h ->
                    for (k in 0 until h.length()) serie.add(h.optDouble(k, 0.0))
                }
                v.setImageViewBitmap(idSpark(rang), Effets.courbe(ctx, serie, enMarche && ths > 0.0))
            }

            // Le pied porte ce qui ne tient pas sur une tuile, par ordre d'urgence : des
            // machines muettes d'abord, puis les découpes récurrentes (le diagnostic que
            // l'app sait maintenant produire), puis le repère habituel.
            var muettes = 0
            for (i in 0 until machines.size) if (!machines[i].optBoolean("online", true)) muettes++
            val coupes = json.optJSONObject("coupes")
            var pireEpisodes = 0
            var pireNom = ""
            coupes?.let { c ->
                val cles = c.keys()
                while (cles.hasNext()) {
                    val k = cles.next()
                    if (k.startsWith("_")) continue
                    val v2 = c.optJSONObject(k) ?: continue
                    val n = v2.optInt("episodes", 0)
                    if (n > pireEpisodes) { pireEpisodes = n; pireNom = k }
                }
            }
            val pied = StringBuilder()
            if (muettes > 0) pied.append(if (Tr.anglais()) "$muettes silent · " else "$muettes muettes · ")
            if (machines.size > TUILES) pied.append("+${machines.size - TUILES} · ")
            pied.append("◆ " + MinersApi.diff(meilleure))
            MinersApi.wattsParc(json.optJSONArray("mineurs"))?.let { pied.append(" · $it") }
            if (pireEpisodes >= 5) pied.append(if (Tr.anglais()) " · ✂$pireEpisodes $pireNom" else " · ✂$pireEpisodes $pireNom")
            if (Surveillance.actif(ctx) && pied.length < 46) pied.append(" · ⚡")
            v.texteTr(R.id.foot_txt, pied.toString())
            if (muettes > 0 || pireEpisodes >= 20) v.setInt(R.id.foot_txt, "setTextColor", AMBRE)
        }

        val ouvrir = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, DetailActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.total_ths, ouvrir)
        v.setOnClickPendingIntent(R.id.online_txt, ouvrir)

        // une tuile = un accès direct au pilotage de CETTE machine
        if (json != null) {
            val arrIds = json.optJSONArray("mineurs")
            for (rang in 1..TUILES) {
                val machine = arrIds?.optJSONObject(rang - 1) ?: continue
                val versPilotage = PendingIntent.getActivity(
                    ctx, 100 + rang,
                    Intent(ctx, PilotageActivity::class.java)
                        .putExtra("machine", machine.optString("id"))
                        .putExtra("ip", machine.optString("ip")),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                v.setOnClickPendingIntent(idNom(rang), versPilotage)
                v.setOnClickPendingIntent(idBig(rang), versPilotage)
                v.setOnClickPendingIntent(idDot(rang), versPilotage)
            }
        }

        val refresh = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, MinersWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.btn_refresh, refresh)

        try {
            mgr.updateAppWidget(widgetId, v)
        } catch (e: Throwable) {
            // une mise en page refusée par le launcher ne doit pas condamner le widget :
            // on retombe sur un rendu minimal, qui n'utilise que du texte.
            val secours = RemoteViews(ctx.packageName, R.layout.widget_miners)
            secours.texteTr(R.id.total_ths, "—")
            secours.texteTr(R.id.online_txt, "erreur d'affichage")
            secours.texteTr(R.id.foot_txt, e.javaClass.simpleName)
            try { mgr.updateAppWidget(widgetId, secours) } catch (e2: Throwable) { }
        }
    }

    private fun silence(secondes: Int): String = when {
        secondes < 90 -> "${secondes}s"
        secondes < 5400 -> "${secondes / 60} min"
        secondes < 172800 -> "${secondes / 3600} h"
        else -> "${secondes / 86400} j"
    }

    private fun meta(m: JSONObject, online: Boolean): String {
        if (!online) return "injoignable · " + m.optString("ip", "")
        val p = mutableListOf<String>()
        p.add("${m.optInt("acc")} acc")
        val rej = m.optInt("rej", 0)
        p.add(if (rej == 0) "0 rej" else "$rej rej")
        val t = m.optDouble("temp_c", 0.0)
        if (t > 0) p.add("${MinersApi.entier(t)} °C")
        val w = m.optDouble("watts", 0.0)
        if (w > 0) p.add(MinersApi.watts(m))
        return p.joinToString(" · ")
    }
}
