package com.vyra.feature.create

import com.vyra.core.data.CreationMedia
import com.vyra.core.data.CreationTag
import com.vyra.core.data.Kept

/** How far the phone is with keeping what's on a form, to share it or as a draft. */
enum class Keeping {
    NO,
    TO_SHARE,
    AS_DRAFT,

    /** It's safe, so the form can close. */
    DONE,
}

/** Why the phone couldn't keep it. */
enum class KeepProblem { UNREADABLE, NO_ROOM }

internal val Kept.problem
    get() = when (this) {
        Kept.Done -> null
        is Kept.Unreadable -> KeepProblem.UNREADABLE
        Kept.NoRoom -> KeepProblem.NO_ROOM
    }

internal fun Photo.toMedia() = CreationMedia(uri, isVideo = false, altText, mediaId, savedAltText, byAuri)

internal fun CreationMedia.toPhoto() = Photo(uri, altText, mediaId, savedAltText, byAuri)

internal fun TaggedPerson.toCreationTag() = CreationTag(user, photo, x, y)

internal fun CreationTag.toTaggedPerson() = TaggedPerson(user, photo, x, y)
