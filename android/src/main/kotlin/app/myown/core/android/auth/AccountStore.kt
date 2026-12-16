package app.myown.core.android.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.myown.core.dav.DavClient
import app.myown.core.dav.NcAccount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Compte Nextcloud de l'appli. Le mot de passe d'application est chiffré par une clé AES du
 * Keystore Android (jamais exportable) ; seul le texte chiffré est stocké, et les sauvegardes
 * Android sont exclues par le manifeste de chaque appli.
 */
class AccountStore(context: Context, private val userAgent: String) {

    data class Stored(val account: NcAccount, val displayName: String, val userId: String)

    private val prefs = context.applicationContext.getSharedPreferences("myown_account", Context.MODE_PRIVATE)
    private val _current = MutableStateFlow(load())
    val current: StateFlow<Stored?> = _current

    private var clientCache: Pair<NcAccount, DavClient>? = null

    /** Client DAV du compte courant (réutilisé tant que le compte ne change pas). */
    fun client(): DavClient? {
        val acc = _current.value?.account ?: return null
        clientCache?.let { (a, c) -> if (a == acc) return c }
        return DavClient(acc, userAgent).also { clientCache = acc to it }
    }

    fun save(account: NcAccount, displayName: String, userId: String) {
        prefs.edit()
            .putString("server", account.serverUrl)
            .putString("login", account.loginName)
            .putString("password", encrypt(account.appPassword))
            .putString("display", displayName)
            .putString("userId", userId)
            .apply()
        _current.value = Stored(account, displayName, userId)
    }

    fun clear() {
        prefs.edit().clear().apply()
        clientCache = null
        _current.value = null
    }

    private fun load(): Stored? {
        val server = prefs.getString("server", null) ?: return null
        val login = prefs.getString("login", null) ?: return null
        val pw = prefs.getString("password", null)?.let { runCatching { decrypt(it) }.getOrNull() } ?: return null
        return Stored(NcAccount(server, login, pw), prefs.getString("display", login)!!, prefs.getString("userId", login)!!)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = c.doFinal(plain.toByteArray())
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
    }

    private fun decrypt(s: String): String {
        val (iv, data) = s.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return String(c.doFinal(data))
    }

    private companion object { const val ALIAS = "myown_account_key" }
}
