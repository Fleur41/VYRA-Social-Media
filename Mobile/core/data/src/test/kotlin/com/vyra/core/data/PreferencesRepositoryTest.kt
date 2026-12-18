package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.LanguageDto
import com.vyra.core.network.PreferencesApi
import com.vyra.core.network.PreferencesDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private class FakePreferencesApi : PreferencesApi {
    var sent: PreferencesDto? = null
    override suspend fun preferences() =
        PreferencesDto(allowMentionsFrom = "following", allowTagsFrom = "something new", interests = listOf("art"), translationLanguage = "sw")
    override suspend fun update(body: PreferencesDto) = preferences().also { sent = body }
    override suspend fun languages() = listOf(LanguageDto("sw", "Kiswahili"))
}

class PreferencesRepositoryTest {
    private val api = FakePreferencesApi()
    private val repository = DefaultPreferencesRepository(api, ApiCaller(Moshi.Builder().build()))

    @Test fun `what the server doesn't say keeps its default`() = runTest {
        val loaded = (repository.load() as Outcome.Success).data
        assertEquals(
            AccountPreferences(mentions = AllowedPeople.FOLLOWING, tags = AllowedPeople.EVERYONE, interests = listOf("art"), translateTo = "sw"),
            loaded,
        )
    }

    @Test fun `only what changed is sent, and interests can be emptied`() = runTest {
        repository.update(PreferenceChanges(readReceipts = false))
        assertEquals(PreferencesDto(readReceiptsEnabled = false), api.sent)
        repository.update(PreferenceChanges(interests = emptyList()))
        assertEquals(PreferencesDto(interests = emptyList()), api.sent)
    }
}
