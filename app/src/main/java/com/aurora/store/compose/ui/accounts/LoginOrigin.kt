/*
 * SPDX-FileCopyrightText: 2026 CatStack-pixe
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.compose.ui.accounts

import java.net.URI
import java.net.URISyntaxException

internal fun isGoogleLoginUrl(url: String): Boolean = try {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals("accounts.google.com", ignoreCase = true) &&
        uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443)
} catch (_: URISyntaxException) {
    false
}
