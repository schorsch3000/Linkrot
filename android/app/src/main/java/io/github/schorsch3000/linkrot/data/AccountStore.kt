package io.github.schorsch3000.linkrot.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import io.github.schorsch3000.linkrot.api.Account
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The account of this device. The token is encrypted with a key of the Android Keystore that never leaves it; the file
 * is left out of backups (res/xml/backup_rules.xml), so a restored phone asks for a new token instead of carrying the
 * old one somewhere else.
 */
class AccountStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())

    val account: StateFlow<Account?> = state.asStateFlow()

    fun save(account: Account) {
        prefs.edit {
            putString(SERVER, account.server)
            putString(NAME, account.name)
            putString(TOKEN, encrypt(account.token))
        }
        state.value = account
    }

    fun clear() {
        prefs.edit { clear() }
        state.value = null
    }

    private fun load(): Account? {
        val server = prefs.getString(SERVER, null) ?: return null
        val token = prefs.getString(TOKEN, null)?.let { runCatching { decrypt(it) }.getOrNull() } ?: return null
        return Account(server, token, prefs.getString(NAME, null).orEmpty())
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        val sealed = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_LENGTH))
        }
        return String(cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH), Charsets.UTF_8)
    }

    companion object {
        private const val FILE = "account"
        private const val SERVER = "server"
        private const val NAME = "name"
        private const val TOKEN = "token"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "linkrot-token"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12

        @Volatile
        private var instance: AccountStore? = null

        fun get(context: Context): AccountStore = instance ?: synchronized(this) {
            instance ?: AccountStore(context.applicationContext).also { instance = it }
        }
    }
}
