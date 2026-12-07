package com.vyra.core.data

import com.vyra.core.database.AccountEntity
import com.vyra.core.network.MeDto

internal fun MeDto.toEntity() = AccountEntity(
    id = id,
    username = username,
    email = email,
    emailVerified = emailVerified,
    displayName = displayName,
    avatarUrl = avatarUrl,
    isVerified = isVerified,
    bio = bio,
    website = website,
    location = location,
    isPrivate = isPrivate,
    postsCount = postsCount,
    followersCount = followersCount,
    followingCount = followingCount,
)

internal fun AccountEntity.toAccount() = Account(
    id = id,
    username = username,
    email = email,
    emailVerified = emailVerified,
    displayName = displayName,
    avatarUrl = avatarUrl,
    isVerified = isVerified,
    bio = bio,
    website = website,
    location = location,
    isPrivate = isPrivate,
    postsCount = postsCount,
    followersCount = followersCount,
    followingCount = followingCount,
)
