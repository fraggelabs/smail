package dev.fraggelabs.smail.core.security.crypto

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CredentialVaultTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeRotatableAeadProvider : TinkAeadProvider {
        var clearCount: Int = 0
            private set

        private var currentAead: Aead = newAead()

        override fun getOrCreateAead(): Aead = currentAead

        override fun clearKeyset() {
            clearCount++
            currentAead = newAead()
        }

        fun simulateKeystoreInvalidation() {
            // Rotating key without migrating ciphertext causes real AEADBadTagException on decrypt.
            currentAead = newAead()
        }

        private fun newAead(): Aead {
            AeadConfig.register()
            return KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM"))
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }
    }

    @Test
    fun `encrypts credentials at rest and supports multi-account storage`() = runTest {
        val vaultFile = File(tempFolder.root, "vault.enc")
        val aeadProvider = FakeRotatableAeadProvider()
        val vault = CredentialVault(
            storageFileProvider = { vaultFile },
            aeadProvider = aeadProvider,
            ioDispatcher = Dispatchers.IO,
        )

        val credsA = AccountCredentials("alice@example.org", "super-secret-pass-A")
        val credsB = AccountCredentials("bob@custom.dev", "super-secret-pass-B", "bob-smtp", "smtp-secret")
        vault.saveCredentials("acct-1", credsA)
        vault.saveCredentials("acct-2", credsB)

        // Ciphertext on disk must never contain plaintext passwords or usernames.
        val rawDiskText = vaultFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(rawDiskText.contains("super-secret-pass-A"))
        assertFalse(rawDiskText.contains("alice@example.org"))

        assertEquals(credsA, vault.getCredentials("acct-1"))
        assertEquals(credsB, vault.getCredentials("acct-2"))

        vault.removeCredentials("acct-1")
        assertNull(vault.getCredentials("acct-1"))
        assertEquals(credsB, vault.getCredentials("acct-2"))
    }

    @Test
    fun `handles keystore invalidation gracefully and resets both keyset and datastore file`() = runTest {
        val vaultFile = File(tempFolder.root, "vault_recovery.enc")
        val aeadProvider = FakeRotatableAeadProvider()

        val initialVault = CredentialVault(
            storageFileProvider = { vaultFile },
            aeadProvider = aeadProvider,
            ioDispatcher = Dispatchers.IO,
        )
        initialVault.saveCredentials("acct-1", AccountCredentials("alice@example.org", "old-password"))
        assertTrue(vaultFile.exists())

        // Simulate Keystore invalidation + fresh app launch reading the old ciphertext.
        aeadProvider.simulateKeystoreInvalidation()
        val restartFile = File(tempFolder.root, "vault_recovery_restart.enc")
        vaultFile.copyTo(restartFile, overwrite = true)
        val restartedVault = CredentialVault(
            storageFileProvider = { restartFile },
            aeadProvider = aeadProvider,
            ioDispatcher = Dispatchers.IO,
        )

        var caughtRecovery = false
        try {
            restartedVault.getCredentials("acct-1")
        } catch (_: KeystoreRecoveryRequiredException) {
            caughtRecovery = true
        }
        assertTrue("Expected KeystoreRecoveryRequiredException", caughtRecovery)
        assertTrue(restartedVault.vaultState.value is VaultState.RecoveryRequired)

        // Clean recovery must clear keyset AND delete corrupted DataStore file before fresh writes.
        assertTrue(restartFile.exists())

        restartedVault.resetCorruptedVault()
        assertEquals(1, aeadProvider.clearCount)
        assertFalse(restartFile.exists())
        assertEquals(VaultState.Ready, restartedVault.vaultState.value)

        // User re-authenticates and saves fresh credentials cleanly.
        val newCreds = AccountCredentials("alice@example.org", "fresh-password")
        restartedVault.saveCredentials("acct-1", newCreds)
        assertEquals(newCreds, restartedVault.getCredentials("acct-1"))
    }
}
