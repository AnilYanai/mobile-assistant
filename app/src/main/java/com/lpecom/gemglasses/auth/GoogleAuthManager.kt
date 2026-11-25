package com.lpecom.gemglasses.auth

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class GoogleUser(
    val email: String,
    val displayName: String,
    val account: Account,
)

/**
 * Manages multi-user Google OAuth 2.0 Sign-In for Gemini Live and Google Drive.
 * Uses `play-services-auth` + `GoogleAuthUtil` so users can sign in with any
 * authorized Google account or switch accounts without pasting API keys.
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val gso: GoogleSignInOptions = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestEmail()
        .requestScopes(Scope(SCOPE_GEMINI), Scope(SCOPE_DRIVE))
        .build()

    private val client: GoogleSignInClient = GoogleSignIn.getClient(context, gso)

    private val _user = MutableStateFlow(readLastSignedInUser())
    val user: StateFlow<GoogleUser?> = _user

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError

    private val _consentRecoveryIntent = MutableStateFlow<Intent?>(null)
    val consentRecoveryIntent: StateFlow<Intent?> = _consentRecoveryIntent

    fun signInIntent(): Intent {
        _authError.value = null
        return client.signInIntent
    }

    fun handleSignInResult(data: Intent?): Boolean {
        return try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val acct = task.getResult(ApiException::class.java)
            updateFromAccount(acct)
            _authError.value = null
            true
        } catch (e: ApiException) {
            val hint = when (e.statusCode) {
                10 -> "OAuth Client ID not configured yet in Google Cloud Console for package ${context.packageName} (Error 10: DEVELOPER_ERROR)."
                12501 -> "Sign-in cancelled."
                else -> "Google Sign-In failed (code ${e.statusCode})."
            }
            Log.w(TAG, hint, e)
            _authError.value = hint
            false
        }
    }

    fun signOut(onDone: () -> Unit = {}) {
        client.signOut().addOnCompleteListener {
            _user.value = null
            _authError.value = null
            _consentRecoveryIntent.value = null
            onDone()
        }
    }

    fun clearConsentIntent() {
        _consentRecoveryIntent.value = null
    }

    /** Returns a fresh `ya29...` OAuth access token for Gemini Live, or null if not signed in. */
    suspend fun fetchGeminiAccessToken(): String? = fetchScopeToken(SCOPE_GEMINI)

    /** Returns a fresh `ya29...` OAuth access token for Google Drive read-only search. */
    suspend fun fetchDriveAccessToken(): String? = fetchScopeToken(SCOPE_DRIVE)

    private suspend fun fetchScopeToken(scope: String): String? = withContext(Dispatchers.IO) {
        val current = _user.value ?: readLastSignedInUser()?.also { _user.value = it } ?: return@withContext null
        try {
            val token = GoogleAuthUtil.getToken(context, current.account, "oauth2:$scope")
            _consentRecoveryIntent.value = null
            _authError.value = null
            token
        } catch (recoverable: UserRecoverableAuthException) {
            Log.w(TAG, "OAuth consent recovery required for $scope")
            _consentRecoveryIntent.value = recoverable.intent
            _authError.value = "Additional Google permission required — tap 'Grant Consent' in Settings."
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to mint OAuth token for $scope: ${e.message}", e)
            _authError.value = "OAuth token error: ${e.message}"
            null
        }
    }

    private fun updateFromAccount(acct: GoogleSignInAccount?) {
        val email = acct?.email
        val account = acct?.account ?: email?.let { Account(it, "com.google") }
        _user.value = if (email != null && account != null) {
            GoogleUser(
                email = email,
                displayName = acct?.displayName ?: email.substringBefore("@"),
                account = account,
            )
        } else null
    }

    private fun readLastSignedInUser(): GoogleUser? {
        val acct = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        val email = acct.email ?: return null
        val account = acct.account ?: Account(email, "com.google")
        return GoogleUser(
            email = email,
            displayName = acct.displayName ?: email.substringBefore("@"),
            account = account,
        )
    }

    companion object {
        private const val TAG = "GoogleAuthManager"
        const val SCOPE_GEMINI = "https://www.googleapis.com/auth/generative-language"
        const val SCOPE_DRIVE = "https://www.googleapis.com/auth/drive.readonly"
    }
}
