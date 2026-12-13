package com.silexperience.widgetmineurs

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject

/**
 * Surveillance en tâche de fond : toutes les ~15 min, un réveil d'alarme interroge le parc et
 * notifie ce qui ne va pas. C'est la partie qui transforme un widget qu'on regarde en outil qui
 * prévient.
 *
 * Limite assumée : Android (Doze) ne garantit pas mieux que ~15 min pour une alarme inexacte, et
 * sur certains constructeurs bien moins. On ne promet donc jamais d'alerte instantanée.
 */
class Surveillance : BroadcastReceiver() {

    companion object {
        private const val CANAL = "mineurs_alertes"
        private const val CANAL_NOM = "Alertes du parc"
        private const val ACTION = "com.silexperience.widgetmineurs.SURVEILLER"
        private const val PERIODE_MS = 15L * 60L * 1000L
        private const val PREFS = "widget_mineurs"
        private const val REPETITION_S = 2L * 3600L   // une même alerte ne revient pas avant 2 h

        /** Seuils — volontairement prudents : mieux vaut un silence qu'une alerte à chaque relevé. */
        const val SILENCE_ALERTE_S = 600        // machine muette depuis 10 min

        /**
         * Le relais publie toutes les 30 s : 5 min sans message = 10 publications manquées.
         * Cette alerte-là ne parle PAS des machines : elle dit que le PC (ou son service) est
         * muet — le cas où le veilleur côté machine ne peut évidemment rien annoncer, puisqu'il
         * est lui-même éteint.
         */
        const val SILENCE_PUBLICATION_S = 300
        const val TEMP_ALERTE_C = 75.0
        const val REJET_ALERTE = 0.02           // plus de 2 % de shares rejetées

        fun actif(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("surveillance", true)

        /** Programme (ou reprogramme) le réveil périodique. Idempotent. */
        fun planifier(ctx: Context) {
            if (!actif(ctx)) { arreter(ctx); return }
            val mgr = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = intention(ctx)
            try {
                mgr.setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME,
                    android.os.SystemClock.elapsedRealtime() + PERIODE_MS,
                    PERIODE_MS,
                    pi
                )
            } catch (e: Exception) {
                // certains constructeurs refusent : l'alerte se limitera au rafraîchissement du widget
            }
        }

        fun arreter(ctx: Context) {
            val mgr = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            mgr.cancel(intention(ctx))
        }

        fun basculer(ctx: Context, actif: Boolean) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("surveillance", actif).apply()
            if (actif) planifier(ctx) else arreter(ctx)
        }

        private fun intention(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx, 42,
            Intent(ctx, Surveillance::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun notificationsAutorisees(ctx: Context): Boolean =
            if (Build.VERSION.SDK_INT >= 33)
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            else true

        private fun canal(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CANAL) != null) return
            mgr.createNotificationChannel(
                NotificationChannel(CANAL, CANAL_NOM, NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Machine muette, surchauffe, débit effondré"
                }
            )
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            planifier(ctx)          // les alarmes ne survivent pas à un redémarrage
            return
        }
        if (intent.action != ACTION) return
        val attente = goAsync()
        Thread {
            try {
                verifier(ctx)
            } catch (e: Throwable) {
                // une surveillance qui plante ne doit pas réveiller la personne avec une erreur
            } finally {
                attente.finish()
            }
        }.start()
    }

    private fun verifier(ctx: Context) {
        if (!actif(ctx) || !notificationsAutorisees(ctx)) return
        val json = Collecte.obtenir(ctx, permettreBalayage = false) ?: return
        Dialogue.charger(ctx)
        notifierRecords(ctx, json)
        val alertes = analyser(json, ctx)
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val maintenant = System.currentTimeMillis() / 1000L

        if (alertes.isEmpty()) {
            mgr.cancelAll()   // tout va bien : on efface les alertes en cours
            prefs.edit().remove("alertes_envoyees").apply()
            return
        }

        val deja = try {
            JSONObject(prefs.getString("alertes_envoyees", "{}") ?: "{}")
        } catch (e: Exception) { JSONObject() }

        val neuves = alertes.filter { a ->
            maintenant - deja.optLong(a.cle, 0L) > REPETITION_S
        }
        if (neuves.isEmpty()) return

        canal(ctx)
        val texte = neuves.joinToString("\n") { "${it.titre} — ${it.texte}" }
        val ouvrir = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, DetailActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (neuves.size == 1) neuves[0].titre else "${neuves.size} alertes sur le parc")
            .setContentText(texte.lineSequence().first())
            .setStyle(Notification.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        mgr.notify(7001, notif)

        val maj = JSONObject(deja.toString())
        for (a in neuves) maj.put(a.cle, maintenant)
        prefs.edit().putString("alertes_envoyees", maj.toString()).apply()
    }

    data class Alerte(val cle: String, val titre: String, val texte: String)

    /**
     * Le moment qui compte en solo : une machine bat sa meilleure share. Premier passage : on
     * mémorise sans notifier, pour ne pas annoncer un « record » au premier lancement.
     */
    private fun notifierRecords(ctx: Context, json: JSONObject) {
        if (!Reglages.notifierRecords(ctx) || !notificationsAutorisees(ctx)) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val connus = try { JSONObject(prefs.getString("records_vus", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val arr = json.optJSONArray("mineurs") ?: return
        val battus = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val rec = maxOf(m.optDouble("record", 0.0), m.optDouble("best_session", 0.0), m.optDouble("best_all", 0.0))
            if (rec <= 0) continue
            val ancien = connus.optDouble(id, 0.0)
            if (ancien > 0 && rec > ancien) {
                battus.add(m.optString("nom", id).uppercase() + " : " + MinersApi.diff(rec) +
                    " (avant " + MinersApi.diff(ancien) + ")")
            }
            if (rec > ancien) connus.put(id, rec)
        }
        prefs.edit().putString("records_vus", connus.toString()).apply()
        if (battus.isEmpty()) return
        canal(ctx)
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ouvrir = PendingIntent.getActivity(ctx, 0, Intent(ctx, DetailActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        mgr.notify(7002, Notification.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("🏆 Nouveau record")
            .setContentText(battus.first())
            .setStyle(Notification.BigTextStyle().bigText(battus.joinToString("\n")))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build())
    }

    /** Règles d'alerte, testées sur le JSON normalisé. */
    fun analyser(json: JSONObject, ctx: Context): List<Alerte> {
        val silenceS = Reglages.silenceAlerteS(ctx)
        val tempMax = Reglages.tempAlerte(ctx)
        val debitMin = Reglages.debitMin(ctx)
        val rejetMax = Reglages.rejetMax(ctx)
        val out = ArrayList<Alerte>()

        // ── le PC est-il encore en train de publier ? ──────────────────
        if (MinersApi.source(ctx) == "push") {
            val genere = json.optLong("genere", 0L)
            val age = System.currentTimeMillis() / 1000L - genere
            if (genere > 0 && age > SILENCE_PUBLICATION_S) {
                val minutes = (age / 60).toString()
                out.add(
                    Alerte(
                        "pc_muet",
                        if (Tr.anglais()) "the PC stopped publishing" else "le PC ne publie plus",
                        if (Tr.anglais()) "last pushed state $minutes min ago"
                        else "dernier état poussé il y a $minutes min"
                    )
                )
            }
        }

        val arr = json.optJSONArray("mineurs") ?: return out
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val nom = m.optString("nom", id).uppercase()
            val enLigne = m.optBoolean("online", false)
            val vu = m.optInt("vu_s", 0)
            if (!enLigne) {
                if (vu >= silenceS) out.add(
                    Alerte("muet_$id", "$nom ne répond plus", Dialogue.silence(vu))
                )
                continue
            }
            val temp = m.optDouble("temp_c", 0.0)
            if (temp >= tempMax) out.add(
                Alerte("chaud_$id", "$nom surchauffe", "${MinersApi.entier(temp)} °C")
            )
            val ths = m.optDouble("ths", 0.0)
            val attendu = m.optDouble("attendu_ths", 0.0)
            if (m.optString("pool_etat") == "mort") out.add(
                Alerte("poolmort_$id", "$nom : pool mort",
                    when (m.optString("secours")) {
                        "désactivé" -> "pool principal injoignable, secours désactivé"
                        "absent" -> "pool principal injoignable, aucun secours"
                        else -> "pool principal injoignable"
                    })
            ) else if (ths <= 0.0) out.add(
                Alerte("nul_$id", "$nom ne produit plus", "0 TH/s — pool ou chaîne ?")
            ) else if (attendu > 0 && ths < attendu * debitMin) out.add(
                Alerte("bas_$id", "$nom sous-performe",
                    "${MinersApi.deux(ths)} TH/s pour ${MinersApi.deux(attendu)} attendus")
            )
            val acc = m.optInt("acc", 0)
            val rej = m.optInt("rej", 0)
            if (acc + rej > 20 && rej.toDouble() / (acc + rej) > rejetMax) out.add(
                Alerte("rej_$id", "$nom rejette", "$rej sur ${acc + rej} shares")
            )
            if (m.has("fan_rpm") && m.optInt("fan_rpm", 0) == 0 && ths > 0.0) out.add(
                Alerte("fan_$id", "$nom sans ventilation", "ventilateur à 0 tr/min")
            )
        }
        return out
    }
}
