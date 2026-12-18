package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.PreferencesApi
import com.vyra.core.network.PreferencesDto
import javax.inject.Inject

/** Who may mention or tag the person. */
enum class AllowedPeople(internal val api: String) {
    EVERYONE("everyone"),

    /** People they follow. */
    FOLLOWING("following"),
    NOBODY("nobody"),
    ;

    internal companion object {
        fun of(value: String?) = entries.find { it.api == value } ?: EVERYONE
    }
}

/** Settings that belong to the account, so they're the same on every device. */
data class AccountPreferences(
    val mentions: AllowedPeople = AllowedPeople.EVERYONE,
    val tags: AllowedPeople = AllowedPeople.EVERYONE,
    /** On: nobody sees a new tag until the person approves it. */
    val reviewTags: Boolean = false,
    /** Off: only people the person follows can message them. */
    val messageRequests: Boolean = true,
    /** Off: neither side sees when messages were read. */
    val readReceipts: Boolean = true,
    /** Hashtags without '#'. They count only with [personalization] on. */
    val interests: List<String> = emptyList(),
    val personalization: Boolean = false,
    /** The code of one of [PreferencesRepository.languages]. */
    val translateTo: String = "en",
)

/** `null` leaves a setting as it is. */
data class PreferenceChanges(
    val mentions: AllowedPeople? = null,
    val tags: AllowedPeople? = null,
    val reviewTags: Boolean? = null,
    val messageRequests: Boolean? = null,
    val readReceipts: Boolean? = null,
    val interests: List<String>? = null,
    val personalization: Boolean? = null,
    /** The language the app is shown in, which AURI is told. */
    val appLanguage: String? = null,
    val translateTo: String? = null,
)

data class Language(val code: String, val name: String)

interface PreferencesRepository {
    suspend fun load(): Outcome<AccountPreferences>
    suspend fun update(changes: PreferenceChanges): Outcome<AccountPreferences>

    /** What text can be translated into. */
    suspend fun languages(): Outcome<List<Language>>
}

internal class DefaultPreferencesRepository @Inject constructor(
    private val api: PreferencesApi,
    private val caller: ApiCaller,
) : PreferencesRepository {

    override suspend fun load() = caller.call { api.preferences() }.map { it.toPreferences() }

    override suspend fun update(changes: PreferenceChanges) = caller.call {
        api.update(
            PreferencesDto(
                allowMentionsFrom = changes.mentions?.api,
                allowTagsFrom = changes.tags?.api,
                reviewTags = changes.reviewTags,
                allowMessageRequests = changes.messageRequests,
                readReceiptsEnabled = changes.readReceipts,
                interests = changes.interests?.take(OnboardingRepository.MAX_INTERESTS),
                personalizationEnabled = changes.personalization,
                appLanguage = changes.appLanguage,
                translationLanguage = changes.translateTo,
            ),
        )
    }.map { it.toPreferences() }

    override suspend fun languages() = caller.call { api.languages() }.map { all -> all.map { Language(it.code, it.name) } }
}

private fun PreferencesDto.toPreferences() = AccountPreferences(
    mentions = AllowedPeople.of(allowMentionsFrom),
    tags = AllowedPeople.of(allowTagsFrom),
    reviewTags = reviewTags ?: false,
    messageRequests = allowMessageRequests ?: true,
    readReceipts = readReceiptsEnabled ?: true,
    interests = interests.orEmpty(),
    personalization = personalizationEnabled ?: false,
    translateTo = translationLanguage ?: "en",
)
