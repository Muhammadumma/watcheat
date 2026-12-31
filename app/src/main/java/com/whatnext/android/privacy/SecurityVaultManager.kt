package com.whatnext.android.privacy

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Metadata for a file encrypted inside P Life's local Private Vault. */
data class VaultFileEntry(
    val encryptedFile: File,
    val displayName: String,
    val sizeBytes: Long,
    val addedAtMs: Long,
)

/**
 * Provides genuine hardware-backed Android Keystore AES-256-GCM encryption for the local
 * Private Media Vault and BiometricPrompt authentication helpers.
 */
object SecurityVaultManager {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "plife_private_vault_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_LENGTH = 12
    private const val VAULT_DIR = "private_vault"

    fun vaultDir(context: Context): File =
        File(context.filesDir, VAULT_DIR).apply { mkdirs() }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    /** Encrypts a source file into `filesDir/private_vault/` with a fresh 12-byte GCM IV prefix. */
    fun encryptIntoVault(context: Context, sourceFile: File, displayName: String = sourceFile.name): Result<VaultFileEntry> = runCatching {
        require(sourceFile.exists() && sourceFile.length() > 0L) { "Source file is missing or empty" }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)
        val outFile = File(vaultDir(context), "${System.currentTimeMillis()}_${safeName}.plv")
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        }
        val iv = cipher.iv
        require(iv.size == IV_LENGTH) { "Unexpected IV length" }
        val plainBytes = FileInputStream(sourceFile).use { it.readBytes() }
        val cipherBytes = cipher.doFinal(plainBytes)
        FileOutputStream(outFile).use { out ->
            out.write(iv)
            out.write(cipherBytes)
        }
        VaultFileEntry(outFile, displayName, outFile.length(), outFile.lastModified())
    }

    /** Decrypts a vault entry into a temporary cache file (`cacheDir/vault_tmp/`) for viewing/export. */
    fun decryptToTempFile(context: Context, entry: VaultFileEntry): Result<File> = runCatching {
        val raw = entry.encryptedFile.readBytes()
        require(raw.size > IV_LENGTH) { "Encrypted vault file is corrupted" }
        val iv = raw.copyOfRange(0, IV_LENGTH)
        val cipherBytes = raw.copyOfRange(IV_LENGTH, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val plain = cipher.doFinal(cipherBytes)
        val tempDir = File(context.cacheDir, "vault_tmp").apply { mkdirs() }
        val outFile = File(tempDir, entry.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        outFile.writeBytes(plain)
        outFile
    }

    fun listVaultEntries(context: Context): List<VaultFileEntry> {
        return vaultDir(context)
            .listFiles()
            ?.filter { it.isFile && it.extension.equals("plv", true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val rawName = f.nameWithoutExtension
                val cleanDisplay = rawName.substringAfter('_', rawName)
                VaultFileEntry(f, cleanDisplay, f.length(), f.lastModified())
            }.orEmpty()
    }

    fun deleteVaultEntry(entry: VaultFileEntry): Boolean =
        runCatching { entry.encryptedFile.exists() && entry.encryptedFile.delete() }.getOrDefault(false)

    fun isBiometricAvailable(context: Context): Boolean {
        val mgr = BiometricManager.from(context)
        val result = mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun promptBiometric(
        activity: FragmentActivity,
        title: String = "Unlock P Life",
        subtitle: String = "Verify your identity to continue",
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errString.toString())
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }
}
