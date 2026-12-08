package com.silexperience.widgetmineurs

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mise à jour de l'application, sans magasin.
 *
 * Deux principes :
 *  - la source de vérité est la **release GitHub** du dépôt : on lit `tag_name`, on le compare à la
 *    version installée, et on propose le fichier `.apk` joint ;
 *  - l'installation reste **une action de la personne** : Android exige une confirmation système,
 *    et c'est très bien ainsi. On prépare le fichier, on ouvre l'installeur, on ne force rien.
 *
 * Prérequis de fond : toutes les versions doivent porter la **même signature**. C'est pour ça que la
 * clé de production existe — une mise à jour signée d'une autre clé est refusée par le système.
 */
object MiseAJour {

    private const val DEPOT = "Silexperience210/mineurs-widget"
    private const val API = "https://api.github.com/repos/$DEPOT/releases/latest"
    private const val NOM_FICHIER = "mineurs-maj.apk"

    data class Version(val tag: String, val notes: String, val urlApk: String, val taille: Long)

    /** Dernière release publiée, ou null si le réseau refuse. */
    fun derniere(): Version? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "widget-mineurs")
            }
            if (c.responseCode != 200) return null
            val d = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = d.optString("tag_name", "")
            val notes = d.optString("body", "")
            val apk = d.optJSONArray("assets")?.let { arr ->
                (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk", true) }
            } ?: return null
            Version(tag, notes, apk.optString("browser_download_url"), apk.optLong("size"))
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    /** Vrai si `tag` est plus récent que la version installée. */
    fun plusRécente(tag: String): Boolean {
        val a = nombres(tag)
        val b = nombres(BuildConfig.VERSION_NAME)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun nombres(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '+')
            .mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }

    /** Télécharge l'APK dans le dossier privé. Rend le fichier, ou null. */
    fun telecharger(ctx: Context, version: Version): File? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(version.urlApk).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "widget-mineurs")
            }
            if (c.responseCode != 200) return null
            val f = FournisseurApk.fichier(ctx, NOM_FICHIER)
            c.inputStream.use { entree -> f.outputStream().use { sortie -> entree.copyTo(sortie) } }
            // un fichier tronqué vaut une installation refusée : on contrôle la taille annoncée
            if (version.taille > 0 && f.length() != version.taille) null else f
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    /** Vrai si l'application a le droit de lancer l'installeur (Android 8+). */
    fun peutInstaller(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ctx.packageManager.canRequestPackageInstalls()
        else true

    /** Ouvre le réglage système qui autorise l'installation depuis cette application. */
    fun demanderPermissionInstallation(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                // certains constructeurs renomment cet écran : l'installeur le demandera lui-même
            }
        }
    }

    /** Lance l'installeur système sur le fichier téléchargé. */
    fun installer(ctx: Context, fichier: File): Boolean {
        val uri = FournisseurApk.uriDe(ctx, fichier.name)
        val intention = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.startActivity(intention)
            true
        } catch (e: Exception) {
            false
        }
    }
}
