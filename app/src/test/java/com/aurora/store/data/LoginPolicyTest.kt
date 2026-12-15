/*
 * SPDX-FileCopyrightText: 2026 CatStack-pixe
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data

import com.aurora.store.compose.ui.accounts.isGoogleLoginUrl
import com.aurora.store.data.providers.isDispenserUrl
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LoginPolicyTest {
    @Test
    fun acceptsOnlyGoogleAccountsOverHttps() {
        assertThat(isGoogleLoginUrl("https://accounts.google.com/EmbeddedSetup")).isTrue()
        assertThat(isGoogleLoginUrl("https://accounts.google.com:443/signin")).isTrue()
        for (url in listOf(
            "http://accounts.google.com/",
            "https://accounts.google.com:8080/",
            "https://accounts.google.com.example.org/",
            "https://example.org@accounts.google.com/",
            "https://example.org/?next=https://accounts.google.com/",
            "about:blank",
            "invalid url"
        )) {
            assertThat(isGoogleLoginUrl(url)).isFalse()
        }
    }

    @Test
    fun dispenserRequiresHttpsAndNoEmbeddedCredentials() {
        assertThat(isDispenserUrl("https://example.org/api/auth")).isTrue()
        assertThat(isDispenserUrl("http://example.org/api/auth")).isFalse()
        assertThat(isDispenserUrl("https://name:pass@example.org/auth")).isFalse()
        assertThat(isDispenserUrl("not a URL")).isFalse()
    }
}
