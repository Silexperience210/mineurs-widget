package com.silexperience.widgetmineurs

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Fournisseur de fichiers minimal, pour la mise à jour intégrée.
 *
 * Depuis Android 7, on ne peut plus passer un `file://` à l'installeur : il faut une URI
 * `content://`. androidx fournirait `FileProvider`, mais ce projet n'a aucune dépendance — d'où ces
 * quelques lignes. Le fournisseur n'expose que le dossier privé de l'application, en lecture seule.
 */
class FournisseurApk : ContentProvider() {

    companion object {
        /** Autorité déclarée dans le manifeste. */
        const val AUTORITE = "com.silexperience.widgetmineurs.fichiers"

        fun uriDe(ctx: Context, nom: String): Uri =
            Uri.parse("content://$AUTORITE/$nom")

        fun fichier(ctx: Context, nom: String): File =
            File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, nom)
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val nom = uri.lastPathSegment?.takeIf { !it.contains('/') && !it.contains("..") } ?: return null
        val f = fichier(ctx, nom)
        if (!f.exists()) return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
    ): Int = 0
}
