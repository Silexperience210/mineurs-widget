package com.silexperience.widgetmineurs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Coffre des identifiants de firmware (Braiins OS), sur le téléphone uniquement.
 *
 * Chiffrement AES-GCM avec une clé générée DANS le Keystore Android : la clé ne quitte jamais la
 * puce de sécurité, et un fichier de préférences copié ailleurs reste illisible. Pas d'androidx
 * (EncryptedSharedPreferences) : ce projet n'a aucune dépendance, et ces quelques lignes suffisent.
 */
object Coffre {

    private const val ALIAS = "mineurs-identifiants"
    private const val PREFS = "widget_mineurs_coffre"

    data class Identifiants(val utilisateur: String, val motDePasse: String)

    private fun cle(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun enregistrer(ctx: Context, ip: String, id: Identifiants) {
        val clair = JSONObject().put("u", id.utilisateur).put("p", id.motDePasse).toString()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, cle())
        val chiffre = c.doFinal(clair.toByteArray(Charsets.UTF_8))
        val valeur = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(chiffre, Base64.NO_WRAP)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ip, valeur).apply()
    }

    fun lire(ctx: Context, ip: String): Identifiants? {
        val valeur = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ip, null) ?: return null
        return try {
            val (iv, chiffre) = valeur.split(":").let {
                Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP)
            }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, cle(), GCMParameterSpec(128, iv))
            val o = JSONObject(String(c.doFinal(chiffre), Charsets.UTF_8))
            Identifiants(o.optString("u"), o.optString("p"))
        } catch (e: Exception) {
            null
        }
    }

    fun present(ctx: Context, ip: String): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(ip)

    fun oublier(ctx: Context, ip: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ip).apply()
    }
}
