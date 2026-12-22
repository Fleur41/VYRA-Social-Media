package com.vyra.core.data

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.database.PostDao
import com.vyra.core.network.AccountApi
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AuthResponse
import com.vyra.core.network.EmailConfirm
import com.vyra.core.network.LoginRequest
import com.vyra.core.network.PasswordResetConfirm
import com.vyra.core.network.PasswordResetRequest
import com.vyra.core.network.PublicApi
import com.vyra.core.network.RefreshRequest
import com.vyra.core.network.RegisterRequest
import com.vyra.core.network.SocialSignInRequest
import com.vyra.core.network.TwoFactorRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

interface AuthRepository {
    /** Also turns false when the server ends the session, for example from another device. */
    val isSignedIn: Flow<Boolean>

    suspend fun signIn(login: String, password: String): Outcome<SignInResult>
    suspend fun verifyTwoFactor(challenge: String, code: String): Outcome<SignInResult>
    suspend fun signInWithGoogle(credential: GoogleCredential, details: SignUpDetails? = null): Outcome<SignInResult>
    suspend fun signUp(email: String, password: String, details: SignUpDetails): Outcome<SignInResult>
    suspend fun requestPasswordReset(email: String): Outcome<Unit>
    suspend fun setNewPassword(uid: String, token: String, password: String): Outcome<Unit>
    suspend fun confirmEmail(token: String): Outcome<Unit>
    suspend fun isGoogleAvailable(): Outcome<Boolean>
    suspend fun legalDocuments(): Outcome<List<LegalDocument>>
    suspend fun signOut()

    /** Removes the person's cached data from this device. */
    suspend fun clearLocalData()
}

@Singleton
internal class DefaultAuthRepository @Inject constructor(
    private val publicApi: PublicApi,
    private val accountApi: AccountApi,
    private val caller: ApiCaller,
    private val tokenStore: TokenStore,
    private val accountDao: AccountDao,
    private val postDao: PostDao,
    private val stories: StoryRepository,
    private val chats: ChatRepository,
    private val notifications: NotificationRepository,
    private val push: PushRepository,
    private val missions: MissionRepository,
    private val media: MediaCache,
    private val search: SearchRepository,
    private val screenTime: ScreenTimeRepository,
    private val outbox: Outbox,
) : AuthRepository {

    override val isSignedIn = tokenStore.tokens.map { it != null }.distinctUntilChanged()

    override suspend fun signIn(login: String, password: String) =
        authenticate { publicApi.login(LoginRequest(login.trim(), password)) }

    override suspend fun verifyTwoFactor(challenge: String, code: String) =
        authenticate { publicApi.verifyTwoFactor(TwoFactorRequest(challenge, code.trim())) }

    override suspend fun signInWithGoogle(credential: GoogleCredential, details: SignUpDetails?) = authenticate {
        publicApi.googleSignIn(
            SocialSignInRequest(
                idToken = credential.idToken,
                nonce = credential.nonce,
                username = details?.username?.trim(),
                displayName = details?.displayName?.trim(),
                birthDate = details?.birthDate?.toString(),
                acceptTerms = details?.acceptTerms,
            ),
        )
    }

    override suspend fun signUp(email: String, password: String, details: SignUpDetails) = authenticate {
        publicApi.register(
            RegisterRequest(
                username = details.username.trim(),
                email = email.trim(),
                password = password,
                displayName = details.displayName.trim(),
                birthDate = details.birthDate.toString(),
                acceptTerms = details.acceptTerms,
            ),
        )
    }

    override suspend fun requestPasswordReset(email: String) =
        caller.call { publicApi.requestPasswordReset(PasswordResetRequest(email.trim())) }

    override suspend fun setNewPassword(uid: String, token: String, password: String) =
        caller.call { publicApi.confirmPasswordReset(PasswordResetConfirm(uid, token, password)) }

    override suspend fun confirmEmail(token: String) = caller.call { publicApi.confirmEmail(EmailConfirm(token)) }

    override suspend fun isGoogleAvailable() = caller.call { publicApi.socialProviders() }.map { it.google }

    override suspend fun legalDocuments() = caller.call { publicApi.legalDocuments() }
        .map { documents -> documents.map { LegalDocument(it.title, it.url) } }

    override suspend fun signOut() {
        // Signing out always works on the device; telling the server is best effort.
        tokenStore.current()?.let { tokens ->
            withTimeoutOrNull(SIGN_OUT_TIMEOUT_MS) {
                caller.call { accountApi.logout(RefreshRequest(tokens.refresh)) }
            }
        }
        tokenStore.clear()
        clearLocalData()
    }

    override suspend fun clearLocalData() {
        // First, so nothing is sent for whoever signs in next.
        outbox.clear()
        accountDao.clear()
        postDao.clearAll()
        stories.clear()
        chats.clear()
        notifications.clear()
        push.clear()
        missions.clear()
        media.clear()
        search.clear()
        screenTime.clear()
    }

    private suspend fun authenticate(request: suspend () -> AuthResponse): Outcome<SignInResult> =
        when (val result = caller.call(request)) {
            is Outcome.Success -> {
                // The profile first: the app opens as soon as the tokens are saved.
                clearLocalData()
                accountDao.replace(result.data.user.toEntity())
                tokenStore.save(Tokens(result.data.tokens.access, result.data.tokens.refresh))
                Outcome.Success(SignInResult.SignedIn)
            }
            is Outcome.Failure -> nextStep(result.error)?.let { Outcome.Success(it) } ?: result
        }

    /** Some "errors" only mean that the server needs one more thing. */
    private fun nextStep(error: AppError): SignInResult? {
        if (error !is AppError.Api) return null
        return when (error.code) {
            "two_factor_required" ->
                (error.details["challenge"] as? String)?.let { SignInResult.TwoFactorNeeded(it) }
            "account_suspended" -> (error.details["suspension_token"] as? String)?.let { SignInResult.Suspended(it) }
            "signup_required" -> SignInResult.SignUpNeeded(
                suggestedUsername = error.details["suggested_username"] as? String ?: "",
                displayName = error.details["display_name"] as? String ?: "",
                email = error.details["email"] as? String ?: "",
            )
            else -> null
        }
    }

    private companion object {
        const val SIGN_OUT_TIMEOUT_MS = 5_000L
    }
}
