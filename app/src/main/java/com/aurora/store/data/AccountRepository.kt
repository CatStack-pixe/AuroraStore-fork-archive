/*
 * SPDX-FileCopyrightText: 2026 Aurora OSS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data

import androidx.room.withTransaction
import com.aurora.store.data.room.AuroraDatabase
import com.aurora.store.data.room.account.Account
import com.aurora.store.data.room.account.AccountDao
import com.aurora.store.data.room.account.AppAccountBinding
import com.aurora.store.data.room.account.AppAccountBindingDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class AccountRepository @Inject constructor(
    private val database: AuroraDatabase,
    private val accountDao: AccountDao,
    private val bindingDao: AppAccountBindingDao
) {
    private val cipher = CredentialCipher()

    // Account pickers need only display metadata. Keep tokens out of UI state.
    val accounts: Flow<List<Account>> = accountDao.accounts()
        .map { rows -> rows.map { it.redacted() } }

    suspend fun getAll(): List<Account> = accountDao.getAll().map { it.redacted() }

    suspend fun getDefault(): Account? = accountDao.getDefault()?.unseal()

    suspend fun getById(id: String): Account? = accountDao.getById(id)?.unseal()

    private fun Account.redacted() = copy(aasToken = null, authToken = null, authDataJson = null)

    private fun Account.mapSecrets(transform: (String, String) -> String) = copy(
        aasToken = aasToken?.let { transform(it, "$id:aas") },
        authToken = authToken?.let { transform(it, "$id:auth") },
        authDataJson = authDataJson?.let { transform(it, "$id:session") }
    )

    private fun Account.unseal(): Account = try {
        mapSecrets(cipher::decrypt)
    } catch (_: Exception) {
        // Missing key or invalid authentication tag. Never use ciphertext as a token.
        redacted()
    }

    suspend fun protectLegacyAccounts() = database.withTransaction {
        for (row in accountDao.getAll()) {
            val migrated = row.mapSecrets(cipher::migrate)
            if (migrated != row) accountDao.upsert(migrated)
        }
    }

    suspend fun upsertAccount(account: Account, makeDefault: Boolean) = database.withTransaction {
        val id = if (account.isAnonymous) Account.ANONYMOUS_ID else account.id
        // Re-adding the selected account must not silently clear its default flag.
        val selected = makeDefault || accountDao.getById(id)?.isDefault == true
        val row = account.copy(id = id, isDefault = selected)
        accountDao.upsert(row.mapSecrets(cipher::encrypt))
        if (makeDefault) accountDao.replaceDefault(id)
    }

    // A network refresh must not resurrect a removed account or change the selected one.
    suspend fun updateSession(account: Account) = database.withTransaction {
        val current = checkNotNull(accountDao.getById(account.id))
        check(current.addedAt == account.addedAt)
        val refreshed = account.copy(isDefault = current.isDefault)
        accountDao.upsert(refreshed.mapSecrets(cipher::encrypt))
    }

    suspend fun setDefault(id: String) = database.withTransaction {
        checkNotNull(accountDao.getById(id))
        accountDao.replaceDefault(id)
    }

    /**
     * Removes an account and its bindings. If it was the default, promotes a new default
     * (anonymous preferred, else the oldest remaining). The default promotion is atomic.
     */
    suspend fun removeAccount(id: String) {
        bindingDao.deleteByAccountId(id)
        accountDao.deleteAndEnsureDefault(id)
    }

    /**
     * The account [packageName] was explicitly bound to, or null when it simply uses whichever
     * account is default — or no account at all, which gplayapi answers anonymously. This
     * replaced a `resolveAccountId` that fell back to the default account's id (and to
     * [Account.ANONYMOUS_ID] when there was none): a caller needs to know *whether* an app is
     * pinned to a particular account, and that fallback could not say.
     */
    suspend fun boundAccountId(packageName: String): String? =
        bindingDao.getForPackage(packageName)?.accountId

    /**
     * Records the account an app was installed with. Binding to the current default clears any
     * existing binding (default-account installs are never tagged).
     */
    suspend fun bindApp(packageName: String, accountId: String) {
        val defaultId = accountDao.getDefault()?.id
        if (accountId == defaultId) {
            bindingDao.delete(packageName)
        } else {
            bindingDao.upsert(AppAccountBinding(packageName, accountId))
        }
    }

    suspend fun unbindApp(packageName: String) = bindingDao.delete(packageName)
}
