package com.silexperience.widgetmineurs

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Tuile des réglages rapides : le total du parc dans le volet de notifications, depuis n'importe
 * quelle application. Affiche d'abord le cache, puis relève en arrière-plan et se met à jour.
 */
class TuileRapide : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        afficher(MinersApi.cached(this))
        Thread {
            val json = Collecte.obtenir(this, permettreBalayage = false)
            if (json != null) MinersApi.cache(this, json)
            afficher(json ?: MinersApi.cached(this))
        }.start()
    }

    private fun afficher(json: org.json.JSONObject?) {
        val tuile = qsTile ?: return
        tuile.icon = Icon.createWithResource(this, R.drawable.ic_notif)
        if (json == null) {
            tuile.label = Tr.t("Mineurs")
            if (Build.VERSION.SDK_INT >= 29) tuile.subtitle = Tr.t("aucune donnée")
            tuile.state = Tile.STATE_UNAVAILABLE
        } else {
            val enLigne = json.optInt("en_ligne"); val parc = json.optInt("parc")
            tuile.label = MinersApi.deux(json.optDouble("total_ths", 0.0)) + " TH/s"
            if (Build.VERSION.SDK_INT >= 29) tuile.subtitle = "$enLigne/$parc " + Tr.t("en ligne")
            tuile.state = if (enLigne == parc && parc > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        }
        tuile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intention = Intent(this, DetailActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intention,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intention)
        }
    }
}
