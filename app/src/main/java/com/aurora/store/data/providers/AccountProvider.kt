/*
 * SPDX-FileCopyrightText: 2021 Aurora OSS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data.providers

import android.content.Context
import androidx.core.content.edit
import com.aurora.Constants
import com.aurora.store.data.model.AccountType
import com.aurora.store.data.room.account.Account
import com.aurora.store.util.Preferences
import com.aurora.store.util.Preferences.PREFERENCE_AUTH_DATA

object AccountProvider {

    fun getAccountType(context: Context): AccountType {
        val rawType = Preferences.getString(context, Constants.ACCOUNT_TYPE)
        return when (rawType) {
            "GOOGLE" -> AccountType.GOOGLE
            else -> AccountType.ANONYMOUS
        }
    }

    fun isLoggedIn(context: Context): Boolean =
        Preferences.getBoolean(context, Constants.ACCOUNT_SIGNED_IN, false)

    // Keep the synchronous navigation gates, never a second copy of credentials.
    fun sync(context: Context, account: Account?) {
        Preferences.getPrefs(context).edit {
            remove(PREFERENCE_AUTH_DATA)
            remove(Constants.ACCOUNT_EMAIL_PLAIN)
            remove(Constants.ACCOUNT_AAS_PLAIN)
            remove(Constants.ACCOUNT_AUTH_PLAIN)
            putBoolean(Constants.ACCOUNT_SIGNED_IN, account != null)
            putString(Constants.ACCOUNT_TYPE, account?.type?.name)
            putBoolean(Preferences.PREFERENCE_AUTH_VIA_MICROG, account?.authViaMicroG == true)
        }
    }
}
