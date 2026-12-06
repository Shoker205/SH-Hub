package com.example.data.security

import java.security.KeyStore

/**
 * Contract for secure secret storage backed by Android Keystore in future stages.
 * SQLite/Room stores ONLY metadata and [SecretReferenceEntity.keystoreAliasRef].
 */
interface SecretVaultContract {
    suspend fun hasKeystoreEntry(alias: String): Boolean
    suspend fun deleteKeystoreEntry(alias: String): Boolean
}

object SecretSanitizer {
    private val SENSITIVE_KEY_TOKENS = listOf(
        "TOKEN",
        "SECRET",
        "PASSWORD",
        "PASSWD",
        "PRIVATE_KEY",
        "API_KEY",
        "AUTH",
        "CREDENTIAL",
        "BEARER",
        "COOKIE",
    )

    fun isSensitiveEnvKey(key: String): Boolean {
        val upper = key.uppercase()
        return SENSITIVE_KEY_TOKENS.any { token -> upper.contains(token) }
    }

    /**
     * Removes any environment entries whose keys look like raw secrets so they can never
     * be persisted in plaintext inside Room columns.
     */
    fun filterNonSecretEnvVars(rawEnv: Map<String, String>): Map<String, String> =
        rawEnv.filterKeys { key -> !isSensitiveEnvKey(key) }

    fun buildKeystoreAlias(secretId: String): String = "sthub_secret_$secretId"
}

class AndroidKeystoreVaultInspector : SecretVaultContract {

    override suspend fun hasKeystoreEntry(alias: String): Boolean = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        keyStore.containsAlias(alias)
    }.getOrDefault(false)

    override suspend fun deleteKeystoreEntry(alias: String): Boolean = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
        true
    }.getOrDefault(false)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
