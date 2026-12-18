package com.vyra.feature.settings

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountPreferences
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.AllowedPeople
import com.vyra.core.data.Language
import com.vyra.core.data.OnboardingRepository
import com.vyra.core.data.PreferenceChanges
import com.vyra.core.data.PreferencesRepository
import com.vyra.core.data.ProfileChanges
import com.vyra.core.data.User
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal val ACCOUNT = Account(
    id = "me", username = "me", email = "me@vyra.example", emailVerified = true, displayName = "Me", avatarUrl = null, isVerified = false,
    bio = "", website = "", location = "", isPrivate = false, postsCount = 0, followersCount = 0, followingCount = 0,
)

private class FakePreferences(var saved: AccountPreferences = AccountPreferences()) : PreferencesRepository {
    var error: AppError? = null
    var gate: CompletableDeferred<Unit>? = null
    val sent = mutableListOf<PreferenceChanges>()

    override suspend fun load() = Outcome.Success(saved)
    override suspend fun update(changes: PreferenceChanges): Outcome<AccountPreferences> {
        sent += changes
        gate?.await()
        error?.let { return Outcome.Failure(it) }
        saved = saved.copy(
            interests = changes.interests ?: saved.interests,
            personalization = changes.personalization ?: saved.personalization,
        )
        return Outcome.Success(saved)
    }
    override suspend fun languages() = Outcome.Success(listOf(Language("en", "English"), Language("sw", "Kiswahili")))
}

internal class FakeAccounts(private val stored: Account) : AccountRepository {
    val changes = mutableListOf<ProfileChanges>()
    override val account = MutableStateFlow<Account?>(stored)
    var refreshed = 0
    override suspend fun refresh() = Outcome.Success(Unit).also { refreshed++ }
    override suspend fun update(changes: ProfileChanges): Outcome<Unit> {
        this.changes += changes
        account.value = stored.copy(isPrivate = changes.isPrivate ?: stored.isPrivate)
        return Outcome.Success(Unit)
    }
    override suspend fun setPhoto(jpeg: ByteArray) = Outcome.Success(Unit)
    override suspend fun removePhoto() = Outcome.Success(Unit)
}

private object Trending : OnboardingRepository {
    override val account = flowOf("me")
    override suspend fun isNeeded() = false
    override suspend fun trendingInterests() = listOf("safari", "art")
    override suspend fun suggestedPeople() = emptyList<User>()
    override suspend fun finish(interests: List<String>, personalization: Boolean) = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class PreferenceViewModelsTest {
    private val preferences = FakePreferences()
    private val accounts = FakeAccounts(ACCOUNT)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a switch changes at once and goes back when it can't be saved`() {
        val viewModel = PrivacyViewModel(preferences, accounts)
        val gate = CompletableDeferred<Unit>()
        preferences.gate = gate
        preferences.error = AppError.Offline
        viewModel.setReadReceipts(false)
        assertEquals(false, viewModel.state.value.preferences?.readReceipts)
        // Another tap waits its turn rather than racing the first.
        viewModel.setMentions(AllowedPeople.NOBODY)
        assertEquals(listOf(PreferenceChanges(readReceipts = false)), preferences.sent)

        gate.complete(Unit)
        val state = viewModel.state.value
        assertEquals(true, state.preferences?.readReceipts)
        assertEquals(AppError.Offline, state.error)
        assertFalse(state.saving)
    }

    @Test fun `going private is saved on the profile`() {
        val viewModel = PrivacyViewModel(preferences, accounts)
        viewModel.setPrivate(true)
        assertEquals(listOf(ProfileChanges(isPrivate = true)), accounts.changes)
        assertEquals(true, viewModel.state.value.isPrivate)
    }

    @Test fun `saved interests are offered first and can all be taken off`() {
        preferences.saved = AccountPreferences(interests = listOf("pottery", "art"))
        val viewModel = InterestsViewModel(preferences, Trending)
        assertEquals(listOf("pottery", "art", "safari"), viewModel.state.value.extra)
        assertFalse(viewModel.state.value.canSave)

        viewModel.toggle("pottery")
        viewModel.toggle("art")
        assertTrue(viewModel.state.value.canSave)
        viewModel.save()
        assertEquals(emptyList<String>(), preferences.saved.interests)
        assertTrue(viewModel.state.value.done)
    }

    @Test fun `the translation language goes back when it can't be saved`() {
        val viewModel = LanguageViewModel(preferences)
        assertEquals("en", viewModel.state.value.translateTo)
        viewModel.setTranslateTo("sw")
        assertEquals("sw", viewModel.state.value.translateTo)

        preferences.error = AppError.Offline
        viewModel.setTranslateTo("en")
        assertEquals("sw", viewModel.state.value.translateTo)
        assertEquals(AppError.Offline, viewModel.state.value.error)
    }
}
