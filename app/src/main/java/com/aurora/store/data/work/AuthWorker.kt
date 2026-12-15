/*
 * SPDX-FileCopyrightText: 2026 Aurora OSS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.data.work

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aurora.extensions.TAG
import com.aurora.store.data.providers.AccountProvider
import com.aurora.store.data.providers.AuthProvider
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException

/**
 * Worker to refresh the active session in background
 * @see UpdateWorker
 */
@HiltWorker
open class AuthWorker @AssistedInject constructor(
    private val authProvider: AuthProvider,
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        if (!AccountProvider.isLoggedIn(context)) {
            Log.i(TAG, "User has logged out!")
            return Result.failure()
        }

        val isValid = try {
            authProvider.isSavedAuthDataValid()
        } catch (exception: IOException) {
            Log.e(TAG, "Couldn't reach Play to validate AuthData")
            return Result.failure()
        }

        if (isValid) {
            Log.i(TAG, "Saved AuthData is valid")
            return Result.success()
        }

        val account = authProvider.defaultAccount() ?: return Result.failure()
        // Refresh only that row. A concurrent account switch must not change the default back.
        return if (authProvider.refresh(account.id).isSuccess) {
            Result.success()
        } else {
            Log.w(TAG, "Could not refresh saved session")
            Result.failure()
        }
    }
}
