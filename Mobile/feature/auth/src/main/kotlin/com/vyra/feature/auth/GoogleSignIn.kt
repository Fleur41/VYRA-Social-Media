package com.vyra.feature.auth

import android.annotation.SuppressLint
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.vyra.core.common.AppConfig
import com.vyra.core.data.GoogleCredential
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject

sealed interface GoogleResult {
    data class Success(val credential: GoogleCredential) : GoogleResult
    data object Cancelled : GoogleResult
    data object Failed : GoogleResult
}

/** Shows Google's account picker and returns an ID token tied to a one-time nonce. */
class GoogleSignIn @Inject constructor(private val config: AppConfig) {

    val isConfigured get() = config.googleClientId.isNotBlank()

    /** [activity] must be an Activity: the picker opens on top of it. */
    @SuppressLint("CredentialManagerMisuse") // NoCredentialException is a GetCredentialException, handled below.
    suspend fun request(activity: Context): GoogleResult {
        val nonce = ByteArray(32).also(SecureRandom()::nextBytes)
            .let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
        val option = GetSignInWithGoogleOption.Builder(config.googleClientId).setNonce(nonce).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                GoogleResult.Success(GoogleCredential(token, nonce))
            } else {
                GoogleResult.Failed
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleResult.Cancelled
        } catch (_: GetCredentialException) {
            GoogleResult.Failed
        } catch (_: GoogleIdTokenParsingException) {
            GoogleResult.Failed
        }
    }
}
