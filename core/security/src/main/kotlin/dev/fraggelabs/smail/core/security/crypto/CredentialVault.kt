package dev.fraggelabs.smail.core.security.crypto

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dev.fraggelabs.smail.core.security.SmailLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.KeyStore

/**
 * Thrown when Android Keystore keys have been invalidated or Tink AEAD authentication fails.
 * Callers must catch this and surface a clean re-authentication prompt rather than crashing.
 */
class KeystoreRecoveryRequiredException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

@Serializable
data class AccountCredentials(
    val imapUsername: String,
    val imapPassword: String,
    val smtpUsername: String = imapUsername,
    val smtpPassword: String = imapPassword,
)

@Serializable
data class CredentialStorePayload(
    val accounts: Map<String, AccountCredentials> = emptyMap(),
)

sealed interface VaultState {
    data object Ready : VaultState
    data class RecoveryRequired(val reason: String) : VaultState
}

/**
 * Abstraction over Tink AEAD keyset lifecycle for Android Keystore integration and deterministic JVM testing.
 */
interface TinkAeadProvider {
    fun getOrCreateAead(): Aead
    fun clearKeyset()
}

/**
 * Hardware-backed Android Keystore + Tink AES256-GCM AEAD provider.
 */
class AndroidKeystoreAeadProvider(
    private val context: Context,
    private val prefFileName: String = DEFAULT_PREF_FILE,
    private val keysetName: String = DEFAULT_KEYSET_NAME,
    private val masterKeyUri: String = DEFAULT_MASTER_KEY_URI,
) : TinkAeadProvider {

    @Volatile
    private var cachedAead: Aead? = null
    private val lock = Any()

    override fun getOrCreateAead(): Aead {
        cachedAead?.let { return it }
        return synchronized(lock) {
            cachedAead?.let { return@synchronized it }
            AeadConfig.register()
            val handle = AndroidKeysetManager.Builder()
                .withSharedPref(context.applicationContext, keysetName, prefFileName)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(masterKeyUri)
                .build()
                .keysetHandle
            handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java).also {
                cachedAead = it
            }
        }
    }

    override fun clearKeyset() {
        synchronized(lock) {
            cachedAead = null
            context.applicationContext
                .getSharedPreferences(prefFileName, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            deleteMasterKeyAliasBestEffort()
        }
    }

    private fun deleteMasterKeyAliasBestEffort() {
        runCatching {
            val alias = masterKeyUri.removePrefix(ANDROID_KEYSTORE_URI_PREFIX)
            if (alias.isNotBlank()) {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
                if (keyStore.containsAlias(alias)) {
                    keyStore.deleteEntry(alias)
                }
            }
        }.onFailure { err ->
            SmailLogger.w(TAG, "Unable to delete AndroidKeyStore master key alias during reset", err)
        }
    }

    companion object {
        private const val TAG = "AndroidKeystoreAead"
        private const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val ANDROID_KEYSTORE_URI_PREFIX = "android-keystore://"
        const val DEFAULT_PREF_FILE: String = "smail_tink_keyset_prefs"
        const val DEFAULT_KEYSET_NAME: String = "smail_credentials_keyset_v1"
        const val DEFAULT_MASTER_KEY_URI: String = "android-keystore://smail_master_key_v1"
    }
}

/**
 * DataStore [Serializer] encrypting serialized payloads with Tink AEAD and explicit Associated Data (AAD).
 */
class TinkAeadSerializer<T>(
    private val aeadProvider: TinkAeadProvider,
    private val aad: ByteArray,
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : Serializer<T> {

    override suspend fun readFrom(input: InputStream): T {
        val ciphertext = input.readBytes()
        if (ciphertext.isEmpty()) return defaultValue
        return try {
            val plaintext = aeadProvider.getOrCreateAead().decrypt(ciphertext, aad)
            json.decodeFromString(serializer, plaintext.decodeToString())
        } catch (e: GeneralSecurityException) {
            throw KeystoreRecoveryRequiredException(
                "Encrypted credential vault cannot be decrypted with the current Keystore key.",
                e,
            )
        } catch (e: SerializationException) {
            throw CorruptionException("Corrupted credential vault payload.", e)
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        try {
            val plaintext = json.encodeToString(serializer, t).encodeToByteArray()
            val ciphertext = aeadProvider.getOrCreateAead().encrypt(plaintext, aad)
            output.write(ciphertext)
        } catch (e: GeneralSecurityException) {
            throw KeystoreRecoveryRequiredException(
                "Encrypted credential vault cannot encrypt with the current Keystore key.",
                e,
            )
        }
    }
}

/**
 * Encrypted credential vault backed by DataStore + Tink AES-256-GCM + Android Keystore.
 *
 * Handles Keystore invalidation (`AEADBadTagException`, `KeyPermanentlyInvalidatedException`)
 * gracefully via [vaultState] instead of crash-looping. Calling [resetCorruptedVault] wipes
 * both the corrupted Tink keyset preference entry and the encrypted DataStore file before
 * generating a clean keyset and DataStore instance.
 */
class CredentialVault(
    private val storageFileProvider: () -> File,
    private val aeadProvider: TinkAeadProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val mutex = Mutex()
    private val _vaultState = MutableStateFlow<VaultState>(VaultState.Ready)
    val vaultState: StateFlow<VaultState> = _vaultState.asStateFlow()

    private var dataStoreJob: Job = SupervisorJob()
    private var dataStore: DataStore<CredentialStorePayload> = createDataStore(dataStoreJob)

    private fun createDataStore(job: Job): DataStore<CredentialStorePayload> = DataStoreFactory.create(
        serializer = TinkAeadSerializer(
            aeadProvider = aeadProvider,
            aad = VAULT_AAD,
            serializer = CredentialStorePayload.serializer(),
            defaultValue = CredentialStorePayload(),
        ),
        scope = CoroutineScope(job + ioDispatcher),
        produceFile = storageFileProvider,
    )

    suspend fun saveCredentials(accountId: String, credentials: AccountCredentials) {
        require(accountId.isNotBlank()) { "accountId must not be blank" }
        mutex.withLock {
            runVaultOp {
                dataStore.updateData { current ->
                    current.copy(accounts = current.accounts + (accountId to credentials))
                }
            }
        }
    }

    suspend fun getCredentials(accountId: String): AccountCredentials? {
        require(accountId.isNotBlank()) { "accountId must not be blank" }
        return mutex.withLock {
            runVaultOp {
                dataStore.data.first().accounts[accountId]
            }
        }
    }

    suspend fun removeCredentials(accountId: String) {
        mutex.withLock {
            runVaultOp {
                dataStore.updateData { current ->
                    current.copy(accounts = current.accounts - accountId)
                }
            }
        }
    }

    suspend fun hasCredentials(accountId: String): Boolean = getCredentials(accountId) != null

    /**
     * Cleanly resets a corrupted credential vault:
     * 1. Clears the corrupted Tink keyset preference entry via [TinkAeadProvider.clearKeyset].
     * 2. Deletes the encrypted DataStore file on disk.
     * 3. Recreates a fresh DataStore & keyset and restores [VaultState.Ready].
     */
    suspend fun resetCorruptedVault() {
        mutex.withLock {
            // Release active DataStore file lock cleanly before deleting and recreating the file.
            dataStoreJob.cancelAndJoin()
            aeadProvider.clearKeyset()
            val file = storageFileProvider()
            if (file.exists() && !file.delete()) {
                SmailLogger.w(TAG, "Unable to delete corrupted credential vault file")
            }
            dataStoreJob = SupervisorJob()
            dataStore = createDataStore(dataStoreJob)
            // Touch keyset eagerly so a fresh keyset is generated cleanly before re-login writes.
            aeadProvider.getOrCreateAead()
            _vaultState.value = VaultState.Ready
        }
    }

    private suspend inline fun <R> runVaultOp(block: suspend () -> R): R {
        return try {
            val result = block()
            if (_vaultState.value !is VaultState.Ready) {
                _vaultState.value = VaultState.Ready
            }
            result
        } catch (e: CorruptionException) {
            SmailLogger.w(TAG, "Corrupted credential vault detected")
            _vaultState.value = VaultState.RecoveryRequired(
                reason = "Encrypted credential storage is corrupted.",
            )
            throw KeystoreRecoveryRequiredException("Encrypted credential storage is corrupted.", e)
        } catch (e: IOException) {
            // DataStore's FileDiagnostics may wrap Serializer IOExceptions inside a diagnostic IOException.
            val recoveryCause = findRecoveryCause(e)
            if (recoveryCause != null) {
                SmailLogger.w(TAG, "Keystore recovery required for credential vault")
                _vaultState.value = VaultState.RecoveryRequired(
                    reason = recoveryCause.message ?: "Device security keys changed.",
                )
                throw recoveryCause
            }
            throw e
        }
    }

    private fun findRecoveryCause(throwable: Throwable): KeystoreRecoveryRequiredException? {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (current is KeystoreRecoveryRequiredException) return current
            current = current.cause
            depth++
        }
        return null
    }

    companion object {
        private const val TAG = "CredentialVault"
        private const val MAX_CAUSE_DEPTH = 10
        private val VAULT_AAD: ByteArray = "smail:credentials:v1".encodeToByteArray()

        fun createAndroidDefault(context: Context): CredentialVault {
            val appContext = context.applicationContext
            return CredentialVault(
                storageFileProvider = { File(appContext.filesDir, "datastore/smail_credentials.enc") },
                aeadProvider = AndroidKeystoreAeadProvider(appContext),
            )
        }
    }
}
