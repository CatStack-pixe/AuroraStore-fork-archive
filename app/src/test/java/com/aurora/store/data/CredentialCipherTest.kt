/*
 * SPDX-FileCopyrightText: 2026 CatStack-pixe
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data

import com.google.common.truth.Truth.assertThat
import javax.crypto.KeyGenerator
import org.junit.Test

class CredentialCipherTest {
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val cipher = CredentialCipher { key }

    @Test
    fun encryptedFieldsRoundTripWithIndependentNonces() {
        val value = "test session / 会话"
        val first = cipher.encrypt(value, "one:session")
        val second = cipher.encrypt(value, "one:session")
        assertThat(first).doesNotContain(value)
        assertThat(first).isNotEqualTo(second)
        assertThat(cipher.decrypt(first, "one:session")).isEqualTo(value)
    }

    @Test
    fun migrationNeverDoubleEncryptsOrFallsBackToPlaintext() {
        val encrypted = cipher.migrate("previous token", "one:auth")
        assertThat(encrypted).isNotEqualTo("previous token")
        assertThat(cipher.migrate(encrypted, "one:auth")).isEqualTo(encrypted)
        assertThat(cipher.decrypt(encrypted, "one:auth")).isEqualTo("previous token")
        val locked = CredentialCipher { error("Key unavailable") }
        assertThat(runCatching { locked.migrate("token", "one:auth") }.isFailure).isTrue()
    }

    @Test
    fun rejectsWrongAccountFieldAndKey() {
        val token = cipher.encrypt("test", "one:aas")
        val otherKey = KeyGenerator.getInstance("AES").generateKey()
        val other = CredentialCipher { otherKey }
        assertThat(runCatching { cipher.decrypt(token, "two:aas") }.isFailure).isTrue()
        assertThat(runCatching { cipher.decrypt(token, "one:auth") }.isFailure).isTrue()
        assertThat(runCatching { other.decrypt(token, "one:aas") }.isFailure).isTrue()
    }

    @Test
    fun rejectsUnprotectedTruncatedAndTamperedSessions() {
        val token = cipher.encrypt("example", "one:session")
        val index = CredentialCipher.PREFIX.length + 17
        val replacement = if (token[index] == 'A') "B" else "A"
        val modified = token.replaceRange(index, index + 1, replacement)
        for (value in listOf("example", token.take(15), modified)) {
            assertThat(runCatching { cipher.decrypt(value, "one:session") }.isFailure).isTrue()
        }
    }
}
