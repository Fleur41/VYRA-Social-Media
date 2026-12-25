package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommunityApi
import com.vyra.core.network.CommunityChangesDto
import com.vyra.core.network.CommunityCommentBodyDto
import com.vyra.core.network.CommunityCommentDto
import com.vyra.core.network.CommunityDto
import com.vyra.core.network.CommunityMemberDto
import com.vyra.core.network.CommunityPostDto
import com.vyra.core.network.CommunityRoleDto
import com.vyra.core.network.ModLogEntryDto
import com.vyra.core.network.NewCommunityDto
import com.vyra.core.network.NewCommunityPostDto
import com.vyra.core.network.NewOwnerDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ReasonDto
import com.vyra.core.network.RemoveMemberDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Higher roles can do everything lower ones can. */
enum class CommunityRole(internal val api: String) {
    MEMBER("member"),
    MODERATOR("moderator"),
    ADMIN("admin"),
    OWNER("owner"),
    ;

    internal companion object {
        fun of(value: String?) = entries.find { it.api == value }
    }
}

enum class MembershipStatus(internal val api: String) {
    ACTIVE("active"),
    PENDING("pending"),
    BANNED("banned"),
    ;

    internal companion object {
        fun of(value: String?) = entries.find { it.api == value }
    }
}

data class Community(
    val id: String,
    val slug: String,
    val name: String,
    val description: String,
    val rules: String,
    val topics: List<String>,
    /** Anyone can find it, but only members see its posts, and joining is a request. */
    val isPrivate: Boolean,
    val memberCount: Int,
    /** `null` when the viewer has never joined or asked to. */
    val role: CommunityRole?,
    val status: MembershipStatus?,
) {
    val isMember get() = status == MembershipStatus.ACTIVE
    val isPending get() = status == MembershipStatus.PENDING
    val canRead get() = !isPrivate || isMember
    val canModerate get() = isMember && role != null && role >= CommunityRole.MODERATOR
    val canEdit get() = isMember && role != null && role >= CommunityRole.ADMIN
    val isOwner get() = isMember && role == CommunityRole.OWNER

    /** Moderators and up, over anyone below them. */
    fun canManage(member: CommunityMember) = canModerate && role!! > member.role

    /** What this person may make [member]: admins choose moderators, the owner admins too. */
    fun rolesFor(member: CommunityMember): List<CommunityRole> =
        if (canEdit && canManage(member)) CommunityRole.entries.filter { it < role!! && it != member.role } else emptyList()

    /** Owners hand the community over before leaving. */
    val canLeave get() = (isMember && role != CommunityRole.OWNER) || isPending
}

data class CommunityPost(
    val id: String,
    val communitySlug: String,
    val communityName: String,
    val author: User,
    val body: String,
    /** Only https links pass the server's checks. */
    val link: String?,
    val isPinned: Boolean,
    val commentCount: Int,
    val createdAt: Instant,
    val isEdited: Boolean,
    /** Why a moderator removed it, if they said. */
    val removalReason: String = "",
)

data class CommunityComment(val id: String, val postId: String, val author: User, val body: String, val createdAt: Instant)

data class JoinRequest(val user: User, val requestedAt: Instant)

data class CommunityMember(val user: User, val role: CommunityRole, val joinedAt: Instant)

data class BannedMember(val user: User, val reason: String)

/** `null` leaves something as it is. */
data class CommunityChanges(
    val name: String? = null,
    val description: String? = null,
    val rules: String? = null,
    val topics: List<String>? = null,
    val isPrivate: Boolean? = null,
)

enum class ModAction(internal val api: String) {
    APPROVED("approve_member"),
    DECLINED("decline_member"),
    REMOVED("remove_member"),
    BANNED("ban_member"),
    UNBANNED("unban_member"),
    ROLE("change_role"),
    NEW_OWNER("transfer_ownership"),
    POST_REMOVED("remove_post"),
    POST_RESTORED("restore_post"),
    PINNED("pin_post"),
    UNPINNED("unpin_post"),
    COMMENT_REMOVED("remove_comment"),
    SETTINGS("update_settings"),
}

/** One line of a community's moderation log. */
data class ModLogEntry(
    val id: String,
    /** `null` for something newer than this version of the app. */
    val action: ModAction?,
    /** `null` once that account is deleted. */
    val actor: User?,
    val target: User?,
    val reason: String,
    /** The role given, for [ModAction.ROLE]. */
    val newRole: CommunityRole?,
    /** What was edited, by the API's names, for [ModAction.SETTINGS]. */
    val fields: List<String>,
    val createdAt: Instant,
)

data class NewCommunity(
    val slug: String,
    val name: String,
    val description: String,
    val rules: String,
    val topics: List<String>,
    val isPrivate: Boolean,
)

interface CommunityRepository {
    /** Counts communities edited or deleted here, so lists know to load again. */
    val changes: StateFlow<Int>

    /** Every community the person can find, or those matching [query]. */
    fun discover(query: String): Flow<PagingData<Community>>

    /** Those the person is a member of. */
    fun mine(): Flow<PagingData<Community>>
    suspend fun community(slug: String): Outcome<Community>
    suspend fun create(community: NewCommunity): Outcome<Community>

    /** Joins a public community, or asks to join a private one. */
    suspend fun join(slug: String): Outcome<Community>

    /** Leaves, or withdraws a request. */
    suspend fun leave(slug: String): Outcome<Community>

    /** Newest first, pinned ones included. */
    fun posts(slug: String): Flow<PagingData<CommunityPost>>
    suspend fun pinned(slug: String): Outcome<List<CommunityPost>>
    suspend fun newPost(slug: String, body: String, link: String): Outcome<CommunityPost>
    suspend fun post(id: String): Outcome<CommunityPost>
    suspend fun editPost(id: String, body: String, link: String): Outcome<CommunityPost>
    suspend fun deletePost(id: String): Outcome<Unit>

    /** Moderators: hides a post. It stays in the community's mod log. */
    suspend fun removePost(id: String, reason: String): Outcome<Unit>

    /** Moderators: what was removed, newest first. */
    fun removedPosts(slug: String): Flow<PagingData<CommunityPost>>
    suspend fun restorePost(id: String): Outcome<Unit>
    suspend fun setPinned(id: String, pinned: Boolean): Outcome<CommunityPost>

    /** Oldest first. */
    fun comments(postId: String): Flow<PagingData<CommunityComment>>
    suspend fun comment(postId: String, body: String): Outcome<CommunityComment>
    suspend fun deleteComment(id: String): Outcome<Unit>
    suspend fun removeComment(id: String, reason: String): Outcome<Unit>

    /** Moderators of a private community. */
    fun requests(slug: String): Flow<PagingData<JoinRequest>>
    suspend fun decide(slug: String, username: String, approve: Boolean): Outcome<Unit>

    /** Newest first; [team] is only those who run it. */
    fun members(slug: String, query: String, team: Boolean): Flow<PagingData<CommunityMember>>

    /** Admins. Opening a private community lets in everyone waiting. */
    suspend fun update(slug: String, changes: CommunityChanges): Outcome<Community>

    /** The owner: every post goes with it. */
    suspend fun delete(slug: String): Outcome<Unit>
    suspend fun setRole(slug: String, username: String, role: CommunityRole): Outcome<Unit>

    /** With [ban] they can't come back until it's lifted. */
    suspend fun removeMember(slug: String, username: String, ban: Boolean, reason: String): Outcome<Unit>
    fun banned(slug: String): Flow<PagingData<BannedMember>>

    /** They aren't a member again, but can join. */
    suspend fun unban(slug: String, username: String): Outcome<Unit>

    /** The owner hands it to another member and stays as an admin. */
    suspend fun transfer(slug: String, username: String): Outcome<Community>
    fun log(slug: String): Flow<PagingData<ModLogEntry>>
}

@Singleton
internal class DefaultCommunityRepository @Inject constructor(
    private val api: CommunityApi,
    private val caller: ApiCaller,
) : CommunityRepository {
    private val _changes = MutableStateFlow(0)
    override val changes = _changes.asStateFlow()

    override fun discover(query: String) =
        apiPager(caller, Paths.communities(query), api::communities, CommunityDto::toCommunity)

    override fun mine() = apiPager(caller, Paths.communities(mine = true), api::communities, CommunityDto::toCommunity)

    override suspend fun community(slug: String) = caller.call { api.community(slug) }.map { it.toCommunity() }

    override suspend fun create(community: NewCommunity) = caller.call {
        api.create(
            NewCommunityDto(
                slug = community.slug.trim().lowercase(),
                name = community.name.trim(),
                description = community.description.trim(),
                rules = community.rules.trim(),
                topics = community.topics,
                visibility = if (community.isPrivate) "private" else "public",
            ),
        )
    }.map { it.toCommunity() }

    override suspend fun join(slug: String) = caller.call { api.join(slug) }.map { it.toCommunity() }

    override suspend fun leave(slug: String) = caller.call { api.leave(slug) }.map { it.toCommunity() }

    override fun posts(slug: String) =
        apiPager(caller, Paths.communityPosts(slug), api::posts, CommunityPostDto::toCommunityPost)

    override suspend fun pinned(slug: String) =
        caller.call { api.pinned(slug) }.map { list -> list.map { it.toCommunityPost() } }

    override suspend fun newPost(slug: String, body: String, link: String) =
        caller.call { api.newPost(slug, NewCommunityPostDto(body.trim(), link.trim())) }.map { it.toCommunityPost() }

    override suspend fun post(id: String) = caller.call { api.post(id) }.map { it.toCommunityPost() }

    override suspend fun editPost(id: String, body: String, link: String) =
        caller.call { api.editPost(id, NewCommunityPostDto(body.trim(), link.trim())) }.map { it.toCommunityPost() }

    override suspend fun deletePost(id: String) = caller.call { api.deletePost(id) }

    override fun removedPosts(slug: String) =
        apiPager(caller, Paths.removedCommunityPosts(slug), api::posts, CommunityPostDto::toCommunityPost)

    override suspend fun restorePost(id: String) = caller.call { api.restorePost(id) }.map { }

    override suspend fun removePost(id: String, reason: String) =
        caller.call { api.removePost(id, ReasonDto(reason.trim())) }.map { }

    override suspend fun setPinned(id: String, pinned: Boolean) =
        caller.call { if (pinned) api.pin(id) else api.unpin(id) }.map { it.toCommunityPost() }

    override fun comments(postId: String) =
        apiPager(caller, Paths.communityComments(postId), api::comments, CommunityCommentDto::toCommunityComment)

    override suspend fun comment(postId: String, body: String) =
        caller.call { api.comment(postId, CommunityCommentBodyDto(body.trim())) }.map { it.toCommunityComment() }

    override suspend fun deleteComment(id: String) = caller.call { api.deleteComment(id) }

    override suspend fun removeComment(id: String, reason: String) =
        caller.call { api.removeComment(id, ReasonDto(reason.trim())) }

    override fun requests(slug: String) = apiPager(caller, Paths.joinRequests(slug), api::members) { member: CommunityMemberDto ->
        JoinRequest(member.user.toUser(), instant(member.joinedAt))
    }

    override suspend fun decide(slug: String, username: String, approve: Boolean) =
        caller.call { if (approve) api.approve(slug, username) else api.decline(slug, username) }

    override fun members(slug: String, query: String, team: Boolean) =
        apiPager(caller, Paths.communityMembers(slug, query, team), api::members) { member: CommunityMemberDto ->
            CommunityMember(member.user.toUser(), CommunityRole.of(member.role) ?: CommunityRole.MEMBER, instant(member.joinedAt))
        }

    override suspend fun update(slug: String, changes: CommunityChanges) = caller.call {
        api.update(
            slug,
            CommunityChangesDto(
                name = changes.name?.trim(),
                description = changes.description?.trim(),
                rules = changes.rules?.trim(),
                topics = changes.topics,
                visibility = changes.isPrivate?.let { if (it) "private" else "public" },
            ),
        )
    }.map { community -> community.toCommunity().also { _changes.update { it + 1 } } }

    override suspend fun delete(slug: String) = caller.call { api.delete(slug) }.map { _changes.update { it + 1 } }

    override suspend fun setRole(slug: String, username: String, role: CommunityRole) =
        caller.call { api.setRole(slug, username, CommunityRoleDto(role.api)) }.map { }

    override suspend fun removeMember(slug: String, username: String, ban: Boolean, reason: String) =
        caller.call { api.removeMember(slug, username, RemoveMemberDto(ban, reason.trim())) }

    override fun banned(slug: String) = apiPager(caller, Paths.communityBans(slug), api::members) { member: CommunityMemberDto ->
        BannedMember(member.user.toUser(), member.banReason.orEmpty())
    }

    override suspend fun unban(slug: String, username: String) = caller.call { api.unban(slug, username) }

    override suspend fun transfer(slug: String, username: String) =
        caller.call { api.transfer(slug, NewOwnerDto(username)) }.map { it.toCommunity() }

    override fun log(slug: String) = apiPager(caller, Paths.communityLog(slug), api::log, ModLogEntryDto::toModLogEntry)
}

internal fun ModLogEntryDto.toModLogEntry() = ModLogEntry(
    id = id,
    action = ModAction.entries.find { it.api == action },
    actor = actor?.toUser(),
    target = targetUser?.toUser(),
    reason = reason,
    newRole = CommunityRole.of(details["to"] as? String),
    fields = (details["fields"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
    createdAt = instant(createdAt),
)

internal fun CommunityDto.toCommunity() = Community(
    id = id,
    slug = slug,
    name = name,
    description = description,
    rules = rules,
    topics = topics,
    isPrivate = visibility == "private",
    memberCount = memberCount,
    role = CommunityRole.of(viewerMembership?.role),
    status = MembershipStatus.of(viewerMembership?.status),
)

internal fun CommunityPostDto.toCommunityPost() = CommunityPost(
    id = id,
    communitySlug = community.slug,
    communityName = community.name,
    author = author.toUser(),
    body = body,
    link = linkUrl.ifBlank { null },
    isPinned = isPinned,
    commentCount = commentCount,
    createdAt = instant(createdAt),
    isEdited = editedAt != null,
    removalReason = removalReason,
)

internal fun CommunityCommentDto.toCommunityComment() =
    CommunityComment(id, postId, author.toUser(), body, instant(createdAt))
