package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.AltTextRequestDto
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AuriToolsApi
import com.vyra.core.network.CaptionRequestDto
import com.vyra.core.network.IdeasRequestDto
import java.util.Locale
import javax.inject.Inject

enum class CaptionTone(val value: String) { FRIENDLY("friendly"), PROFESSIONAL("professional"), FUNNY("funny"), INSPIRING("inspiring"), MINIMAL("minimal") }

data class CaptionSuggestions(val captions: List<String>, val hashtags: List<String>)

/** [format]: what AURI suggests making, such as "reel" or "carousel"; may be empty. */
data class PostIdea(val day: Int, val title: String, val description: String, val format: String)

/** AURI's helpers for making posts, in the app's language. Nothing is posted or saved by them. */
interface AuriTools {
    suspend fun captions(description: String, tone: CaptionTone): Outcome<CaptionSuggestions>

    suspend fun ideas(topic: String, days: Int): Outcome<List<PostIdea>>

    /** A description of one of this person's own uploads. */
    suspend fun altText(mediaId: String): Outcome<String>
}

internal class DefaultAuriTools @Inject constructor(
    private val api: AuriToolsApi,
    private val caller: ApiCaller,
) : AuriTools {
    private val language get() = Locale.getDefault().language.ifEmpty { "en" }

    override suspend fun captions(description: String, tone: CaptionTone) =
        caller.call { api.captions(CaptionRequestDto(description.trim(), tone.value, language)) }
            .map { dto -> CaptionSuggestions(dto.captions.filter { it.isNotBlank() }, dto.hashtags.map { it.removePrefix("#") }.filter { it.isNotBlank() }) }

    override suspend fun ideas(topic: String, days: Int) =
        caller.call { api.ideas(IdeasRequestDto(topic.trim(), days, language)) }
            .map { dto -> dto.ideas.map { PostIdea(it.day, it.title, it.description, it.format) } }

    override suspend fun altText(mediaId: String) =
        caller.call { api.altText(AltTextRequestDto(mediaId, language)) }.map { it.altText.trim() }
}
