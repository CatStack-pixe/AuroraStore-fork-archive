/*
 * SPDX-FileCopyrightText: 2026 CatStack-pixe
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64

// The key stays in Android Keystore. Only the version, random IV and authenticated
// ciphertext go into the existing Room text columns.
internal class CredentialCipher(private val getKey: () -> SecretKey = ::accountKey) {
    fun encrypt(value: String, owner: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        cipher.updateAAD(owner.toByteArray())
        check(cipher.iv.size == IV_SIZE)
        return PREFIX + Base64.encode(cipher.iv + cipher.doFinal(value.toByteArray()))
    }

    fun decrypt(value: String, owner: String): String {
        require(value.startsWith(PREFIX))
        val bytes = Base64.decode(value.removePrefix(PREFIX))
        require(bytes.size >= IV_SIZE + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        cipher.updateAAD(owner.toByteArray())
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
    }

    // Only the legacy import path can turn an existing plaintext column into ciphertext.
    fun migrate(value: String, owner: String): String =
        if (value.startsWith(PREFIX)) value else encrypt(value, owner)

    companion object {
        internal const val PREFIX = "aurora:v1:"
        private const val IV_SIZE = 12
    }
}

private const val KEY_ALIAS = "aurora.account.v1"

@Synchronized
private fun accountKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

    val spec = KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        .apply { init(spec) }
        .generateKey()
}
