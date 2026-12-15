/*
 * SPDX-FileCopyrightText: 2021 Aurora OSS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.viewmodel.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aurora.extensions.TAG
import com.aurora.gplayapi.session.AuthenticatedSession
import com.aurora.gplayapi.session.TokenType
import com.aurora.store.R
import com.aurora.store.data.model.AccountType
import com.aurora.store.data.model.AuthState
import com.aurora.store.data.providers.AccountProvider
import com.aurora.store.data.providers.AuthProvider
import com.aurora.store.data.providers.GoogleAccountTokenProvider
import com.aurora.store.util.AC2DMTask
import com.aurora.store.util.PackageUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@HiltViewModel
class AuthViewModel @Inject constructor(
    val authProvider: AuthProvider,
    @ApplicationContext private val context: Context,
    private val aC2DMTask: AC2DMTask,
    private val tokenProvider: GoogleAccountTokenProvider
) : ViewModel() {

    private val _authState: MutableStateFlow<AuthState> = MutableStateFlow(AuthState.Init)
    val authState = _authState.asStateFlow()

    /** Emits null once a Google account (non-default) is added, otherwise the error to show. */
    private val _accountAdded = MutableSharedFlow<String?>()
    val accountAdded = _accountAdded.asSharedFlow()

    private var sessionChecked = false

    /** Only the splash screen should call this: a failed check rebuilds the default session. */
    fun checkSession() {
        if (sessionChecked) return
        sessionChecked = true
        updateAuthState()
        viewModelScope.launch {
            authProvider.sessionRejections.drop(1).collect { updateAuthState() }
        }
    }

    fun refreshDeviceAccount(id: String, activity: Activity?) {
        viewModelScope.launch {
            _authState.value = AuthState.Fetching
            _authState.value = if (authProvider.refresh(id, activity).isSuccess) {
                AuthState.Valid
            } else {
                AuthState.Failed(context.getString(R.string.failed_to_generate_session))
            }
        }
    }

    fun buildMicroGAuthData(
        email: String,
        activity: Activity?,
        onError: () -> Unit
    ) {
        viewModelScope.launch {
            try {
                val token = tokenProvider.fetchAuthToken(email, activity = activity)
                buildGoogleAuthData(email, token, TokenType.AUTH)
            } catch (exception: Exception) {
                Log.e(TAG, "Failed to get authToken for Google login")
                _authState.value =
                    AuthState.Failed(context.getString(R.string.failed_to_generate_session))
                onError()
            }
        }
    }

    fun buildGoogleAuthData(email: String, token: String, tokenType: TokenType) {
        _authState.value = AuthState.Fetching
        viewModelScope.launch(Dispatchers.IO) {
            try {
                verifyAndSaveAuth(
                    authProvider.buildGoogleAuthData(email, token, tokenType).getOrThrow(),
                    AccountType.GOOGLE
                )
            } catch (exception: Exception) {
                _authState.value =
                    AuthState.Failed(context.getString(R.string.failed_to_generate_session))
                Log.e(TAG, "Failed to generate Session")
            }
        }
    }

    /**
     * Adds a Google account WITHOUT changing the active default (used by the account screen's
     * "add account" flow). Does not touch [authState], so the current session/UI is unaffected.
     */
    private fun addGoogleAuthData(email: String, token: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val authData = authProvider
                    .buildGoogleAuthData(email, token, TokenType.AAS)
                    .getOrThrow()
                require(authData.authToken.isNotEmpty() && authData.deviceConfigToken.isNotEmpty())
                authProvider.persistAccount(
                    authData = authData,
                    accountType = AccountType.GOOGLE,
                    authViaMicroG = false,
                    makeDefault = false
                )
            }
            _accountAdded.emit(
                result.exceptionOrNull()?.let {
                    googleLoginError(it, R.string.failed_to_generate_session)
                }
            )
        }
    }

    fun buildAnonymousAuthData() {
        _authState.value = AuthState.Fetching
        viewModelScope.launch(Dispatchers.IO) {
            try {
                verifyAndSaveAuth(
                    authProvider.buildAnonymousAuthData().getOrThrow(),
                    AccountType.ANONYMOUS
                )
            } catch (exception: Exception) {
                Log.e(TAG, "Failed to generate Session")
                val message = when (exception) {
                    is UnknownHostException -> context.getString(R.string.check_connectivity)
                    else -> exception.message.toString()
                }

                _authState.value = AuthState.Failed(message)
            }
        }
    }

    // Keep the exchange local to this screen. Never publish tokens on the global event bus.
    fun buildAuthData(email: String, oauthToken: String, addAccount: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = aC2DMTask.getAC2DMResponse(email, oauthToken)
                val token = requireNotNull(response["Token"]?.takeIf { it.isNotBlank() })
                val accountEmail = response["Email"]?.takeIf { it.isNotBlank() } ?: email
                require(accountEmail.isNotBlank())
                if (addAccount) {
                    addGoogleAuthData(accountEmail, token)
                } else {
                    buildGoogleAuthData(accountEmail, token, TokenType.AAS)
                }
            } catch (exception: Exception) {
                val error = googleLoginError(exception, R.string.toast_aas_token_failed)
                if (addAccount) _accountAdded.emit(error) else _authState.value = AuthState.Failed(error)
            }
        }
    }

    private fun googleLoginError(exception: Throwable, @StringRes fallback: Int): String =
        context.getString(
            when (exception) {
                is SocketTimeoutException -> R.string.google_login_timeout
                is UnknownHostException, is ConnectException -> R.string.check_connectivity
                else -> fallback
            }
        )

    fun retry() = updateAuthState()

    private fun updateAuthState() {
        if (_authState.value != AuthState.Fetching) {
            if (authProvider.isSessionRepeatedlyRejected) {
                Log.w(TAG, "Session rejected again right after re-validation, not retrying")
                _authState.value = AuthState.Failed(context.getString(R.string.session_rejected))
            } else if (AccountProvider.isLoggedIn(context)) {
                _authState.value = AuthState.Available
                buildSavedAuthData()
            } else {
                _authState.value = AuthState.Unavailable
            }
        }
    }

    private fun buildSavedAuthData() = viewModelScope.launch(Dispatchers.IO) {
        try {
            if (authProvider.isSavedAuthDataValid()) {
                _authState.value = AuthState.Valid
            } else {
                val account = checkNotNull(authProvider.defaultAccount())
                if (!account.isAnonymous && account.tokenType == TokenType.AUTH) {
                    _authState.value = AuthState.PendingAccountManager(account.id)
                } else {
                    authProvider.refresh(account.id).getOrThrow()
                    _authState.value = AuthState.Valid
                }
            }
        } catch (exception: Exception) {
            val error = when (exception) {
                is UnknownHostException -> context.getString(R.string.title_no_network)
                is IOException -> context.getString(R.string.server_unreachable)
                else -> context.getString(R.string.bad_request)
            }
            _authState.value = AuthState.Failed(error)
        }
    }

    private suspend fun verifyAndSaveAuth(
        authData: AuthenticatedSession,
        accountType: AccountType
    ) {
        _authState.value = AuthState.Verifying
        if (authData.authToken.isNotEmpty() && authData.deviceConfigToken.isNotEmpty()) {
            authProvider.persistAccount(
                authData = authData,
                accountType = accountType,
                authViaMicroG = accountType == AccountType.GOOGLE &&
                    authData.aasToken.isNullOrBlank() &&
                    PackageUtil.hasSupportedMicroGVariant(context)
            )
            _authState.value = AuthState.SignedIn
        } else {
            _authState.value =
                AuthState.Failed(context.getString(R.string.failed_to_generate_session))
        }
    }
}
