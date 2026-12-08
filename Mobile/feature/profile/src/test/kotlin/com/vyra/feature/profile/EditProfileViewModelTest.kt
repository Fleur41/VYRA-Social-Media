package com.vyra.feature.profile

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.ProfileChanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAccounts : AccountRepository {
    override val account = MutableStateFlow<Account?>(
        Account("1", "amina", "a@example.com", true, "Amina", null, false, "Hi", "", "Nairobi", false, 0, 0, 0),
    )
    var answer: Outcome<Unit> = Outcome.Success(Unit)
    var sent: ProfileChanges? = null

    override suspend fun refresh() = answer
    override suspend fun update(changes: ProfileChanges) = answer.also { sent = changes }
    override suspend fun setPhoto(jpeg: ByteArray) = answer.also {
        account.update { it?.copy(avatarUrl = "http://localhost/new.jpg") }
    }
    override suspend fun removePhoto() = answer
}

private val encoder = object : PhotoEncoder {
    override suspend fun encode(uri: String, maxSide: Int) = if (uri == "broken") null else ByteArray(1)
}

@OptIn(ExperimentalCoroutinesApi::class)
class EditProfileViewModelTest {
    private val accounts = FakeAccounts()
    private val model by lazy { EditProfileViewModel(accounts, encoder) }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `nothing to save until something changes`() {
        assertFalse(model.state.value.canSave)
        model.edit { it.copy(bio = "New") }
        assertTrue(model.state.value.canSave)
        model.edit { it.copy(bio = "Hi ") }
        assertFalse(model.state.value.canSave)
    }

    @Test fun `sends only what changed and completes a web address`() {
        model.edit { it.copy(website = "example.com", location = "") }
        model.save()
        assertEquals(ProfileChanges(website = "https://example.com", location = ""), accounts.sent)
        assertTrue(model.state.value.done)
    }

    @Test fun `a refused username keeps the form and shows why`() {
        accounts.answer = Outcome.Failure(
            AppError.Api(400, "validation_error", "Invalid", mapOf("username" to "This username is taken.")),
        )
        model.edit { it.copy(username = "Ben Taken") }
        model.save()
        val state = model.state.value
        assertEquals("bentaken", state.form.username)
        assertEquals("This username is taken.", state.fieldError("username"))
        assertFalse(state.done)
    }

    @Test fun `a new photo keeps what is being typed`() {
        model.edit { it.copy(bio = "Typing") }
        model.setPhoto("photo")
        assertEquals("http://localhost/new.jpg", model.state.value.saved?.avatarUrl)
        assertEquals("Typing", model.state.value.form.bio)
    }

    @Test fun `an unreadable photo says so and changes nothing`() {
        model.setPhoto("broken")
        assertTrue(model.state.value.unreadablePhoto)
        assertNull(model.state.value.saved?.avatarUrl)
        assertFalse(model.state.value.changingPhoto)
    }
}
