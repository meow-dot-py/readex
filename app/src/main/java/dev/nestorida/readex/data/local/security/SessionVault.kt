package dev.nestorida.readex.data.local.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class StoredOAuthSession(
    val ownerId: String,
    val username: String,
    val clientId: String,
    val clientSecret: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
)

sealed interface VaultReadResult {
    data object Empty : VaultReadResult
    data class Loaded(val session: StoredOAuthSession) : VaultReadResult
    data class Corrupted(val reason: String) : VaultReadResult
}

interface SessionStore {
    fun read(): VaultReadResult
    fun save(session: StoredOAuthSession)
    fun clear()
}

class KeystoreSessionVault(
    context: Context,
    prefsName: String = "readex_oauth_vault",
    private val keyAlias: String = "dev.nestorida.readex.oauth.v1",
) : SessionStore {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    override fun read(): VaultReadResult {
        val ciphertext = prefs.getString(KEY_BLOB, null) ?: return VaultReadResult.Empty
        val iv = prefs.getString(KEY_IV, null) ?: return VaultReadResult.Empty
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_BITS, Base64.decode(iv, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
            val plaintext = cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)).toString(Charsets.UTF_8)
            VaultReadResult.Loaded(json.decodeFromString(plaintext))
        } catch (e: GeneralSecurityException) {
            clearAndResetKey()
            VaultReadResult.Corrupted("Saved session could not be decrypted. Please reconnect MangaDex.")
        } catch (e: ProviderException) {
            clearAndResetKey()
            VaultReadResult.Corrupted("Device keystore error while reading session. Please reconnect MangaDex.")
        } catch (e: IllegalArgumentException) {
            clear()
            VaultReadResult.Corrupted("Saved session data was invalid. Please reconnect MangaDex.")
        }
    }

    override fun save(session: StoredOAuthSession) {
        val payload = json.encodeToString(session).toByteArray(Charsets.UTF_8)
        val encryptedPair = try {
            encryptPayload(payload)
        } catch (e: GeneralSecurityException) {
            deleteKeyAlias()
            tryEncryptOrThrow(payload)
        } catch (e: ProviderException) {
            deleteKeyAlias()
            tryEncryptOrThrow(payload)
        }
        val ok = prefs.edit()
            .putString(KEY_BLOB, Base64.encodeToString(encryptedPair.first, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(encryptedPair.second, Base64.NO_WRAP))
            .commit()
        if (!ok) throw IOException("Failed to persist encrypted OAuth session.")
    }

    override fun clear() {
        prefs.edit().clear().commit()
    }

    private fun clearAndResetKey() {
        clear()
        deleteKeyAlias()
    }

    private fun deleteKeyAlias() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    private fun encryptPayload(payload: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.doFinal(payload) to cipher.iv
    }

    private fun tryEncryptOrThrow(payload: ByteArray): Pair<ByteArray, ByteArray> = try {
        encryptPayload(payload)
    } catch (e: GeneralSecurityException) {
        throw IOException("Device keystore could not encrypt session.", e)
    } catch (e: ProviderException) {
        throw IOException("Device keystore error while saving session.", e)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val KEY_BLOB = "blob"
        private const val KEY_IV = "iv"
    }
}
