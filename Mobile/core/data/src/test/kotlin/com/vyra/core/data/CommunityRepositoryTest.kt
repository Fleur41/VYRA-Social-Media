package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommunityApi
import com.vyra.core.network.CommunityChangesDto
import com.vyra.core.network.CommunityCommentBodyDto
import com.vyra.core.network.CommunityCommentDto
import com.vyra.core.network.CommunityDto
import com.vyra.core.network.CommunityMemberDto
import com.vyra.core.network.CommunityPostDto
import com.vyra.core.network.CommunityRefDto
import com.vyra.core.network.CommunityRoleDto
import com.vyra.core.network.ModLogEntryDto
import com.vyra.core.network.NewCommunityDto
import com.vyra.core.network.NewCommunityPostDto
import com.vyra.core.network.NewOwnerDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ReasonDto
import com.vyra.core.network.RemoveMemberDto
import com.vyra.core.network.UserDto
import com.vyra.core.network.ViewerMembershipDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ben = UserDto("u1", "ben", "Ben", null, false)

private fun community(visibility: String = "public", role: String? = null, status: String? = null) = CommunityDto(
    "c1", "runners", "Night runners", "We run at night", "Be kind", listOf("running"), visibility, 12, ben,
    "2026-12-10T09:00:00Z", role?.let { ViewerMembershipDto(it, status ?: "active") },
)

private fun post(pinned: Boolean = false, link: String = "") = CommunityPostDto(
    "p1", CommunityRefDto("c1", "runners", "Night runners", "public"), ben, "Hello", link, pinned, 2,
    "2026-12-10T09:00:00Z", null, false, "",
)

private class FakeCommunityApi : CommunityApi {
    var created: NewCommunityDto? = null
    var changed: CommunityChangesDto? = null
    val calls = mutableListOf<String>()

    override suspend fun communities(path: String) = PageDto(null, listOf(community())).also { calls += path }
    override suspend fun community(slug: String) = community()
    override suspend fun create(body: NewCommunityDto) = community().also { created = body }
    override suspend fun join(slug: String) = community(role = "member")
    override suspend fun leave(slug: String) = community()
    override suspend fun posts(path: String) = PageDto(null, listOf(post()))
    override suspend fun pinned(slug: String) = listOf(post(pinned = true))
    override suspend fun newPost(slug: String, body: NewCommunityPostDto) = post()
    override suspend fun post(id: String) = post()
    override suspend fun deletePost(id: String) = Unit
    override suspend fun editPost(id: String, body: NewCommunityPostDto) = post().also { calls += "edit:${body.body}:${body.linkUrl}" }
    override suspend fun restorePost(id: String) = post().also { calls += "restore:$id" }
    override suspend fun removePost(id: String, body: ReasonDto) = post().also { calls += "remove:${body.reason}" }
    override suspend fun pin(id: String) = post(pinned = true).also { calls += "pin" }
    override suspend fun unpin(id: String) = post().also { calls += "unpin" }
    override suspend fun comments(path: String) = PageDto<CommunityCommentDto>(null, emptyList())
    override suspend fun comment(postId: String, body: CommunityCommentBodyDto) =
        CommunityCommentDto("k1", postId, ben, body.body, "2026-12-10T09:00:00Z")
    override suspend fun deleteComment(id: String) = Unit
    override suspend fun removeComment(id: String, body: ReasonDto) = Unit
    override suspend fun members(path: String) = PageDto<CommunityMemberDto>(null, emptyList())
    override suspend fun approve(slug: String, username: String) = Unit.also { calls += "approve:$username" }
    override suspend fun decline(slug: String, username: String) = Unit.also { calls += "decline:$username" }
    override suspend fun update(slug: String, body: CommunityChangesDto) = community(role = "admin").also { changed = body }
    override suspend fun delete(slug: String) = Unit
    override suspend fun setRole(slug: String, username: String, body: CommunityRoleDto) =
        CommunityMemberDto(ben, body.role, "active", "2026-12-10T09:00:00Z").also { calls += "$username:${body.role}" }
    override suspend fun removeMember(slug: String, username: String, body: RemoveMemberDto) =
        Unit.also { calls += "$username:ban=${body.ban}:${body.reason}" }
    override suspend fun unban(slug: String, username: String) = Unit
    override suspend fun transfer(slug: String, body: NewOwnerDto) = community(role = "admin")
    override suspend fun log(path: String) = PageDto<ModLogEntryDto>(null, emptyList())
}

class CommunityRepositoryTest {
    private val api = FakeCommunityApi()
    private val repository = DefaultCommunityRepository(api, ApiCaller(Moshi.Builder().build()))

    @Test fun `who can read, moderate and leave follows the membership`() {
        val visitor = community(visibility = "private").toCommunity()
        assertFalse(visitor.canRead)
        assertFalse(visitor.canLeave)
        val pending = community(visibility = "private", role = "member", status = "pending").toCommunity()
        assertTrue(pending.isPending && pending.canLeave && !pending.canRead)
        val moderator = community(role = "moderator").toCommunity()
        assertTrue(moderator.canModerate && moderator.canLeave)
        val owner = community(role = "owner").toCommunity()
        assertTrue(owner.canModerate)
        // Owners hand the community over first.
        assertFalse(owner.canLeave)
        val banned = community(role = "admin", status = "banned").toCommunity()
        assertFalse(banned.canModerate)
    }

    @Test fun `a new community is sent tidy, and private when asked`() = runTest {
        repository.create(NewCommunity(" Runners ", " Night runners ", "", "", emptyList(), isPrivate = true))
        assertEquals(NewCommunityDto("runners", "Night runners", "", "", emptyList(), "private"), api.created)
    }

    @Test fun `searching asks for the words, encoded`() {
        assertEquals("api/v1/communities/", Paths.communities())
        assertEquals("api/v1/communities/?q=night+runs%26more", Paths.communities(" night runs&more "))
        assertEquals("api/v1/communities/?mine=1", Paths.communities(mine = true))
    }

    @Test fun `pinning, removing and answering requests call the right endpoint`() = runTest {
        assertTrue((repository.setPinned("p1", true) as Outcome.Success).data.isPinned)
        repository.setPinned("p1", false)
        repository.removePost("p1", " spam ")
        repository.decide("runners", "cleo", approve = true)
        repository.decide("runners", "dan", approve = false)
        assertEquals(listOf("pin", "unpin", "remove:spam", "approve:cleo", "decline:dan"), api.calls)
    }

    @Test fun `people manage those below them, and give roles below their own`() {
        fun member(role: CommunityRole) = CommunityMember(User("u2", "cleo", "Cleo", null, false), role, instant("2026-12-10T09:00:00Z"))
        val owner = community(role = "owner").toCommunity()
        assertEquals(listOf(CommunityRole.MODERATOR, CommunityRole.ADMIN), owner.rolesFor(member(CommunityRole.MEMBER)))
        assertFalse(owner.canManage(member(CommunityRole.OWNER)))
        val admin = community(role = "admin").toCommunity()
        assertTrue(admin.canEdit && !admin.isOwner)
        assertEquals(listOf(CommunityRole.MEMBER), admin.rolesFor(member(CommunityRole.MODERATOR)))
        assertFalse(admin.canManage(member(CommunityRole.ADMIN)))
        val moderator = community(role = "moderator").toCommunity()
        assertTrue(moderator.canManage(member(CommunityRole.MEMBER)) && !moderator.canEdit)
        assertEquals(emptyList<CommunityRole>(), moderator.rolesFor(member(CommunityRole.MEMBER)))
        assertFalse(community(role = "member").toCommunity().canManage(member(CommunityRole.MEMBER)))
        assertFalse(community(role = "admin", status = "banned").toCommunity().canManage(member(CommunityRole.MEMBER)))
    }

    @Test fun `only what changed is sent`() = runTest {
        repository.update("runners", CommunityChanges(name = " Day runners ", isPrivate = false))
        assertEquals(CommunityChangesDto("Day runners", null, null, null, "public"), api.changed)
        val json = Moshi.Builder().build().adapter(CommunityChangesDto::class.java).toJson(api.changed!!)
        assertEquals("""{"name":"Day runners","visibility":"public"}""", json)
        assertEquals(1, repository.changes.value)
    }

    @Test fun `roles, removals and the member list ask for the right thing`() = runTest {
        repository.setRole("runners", "cleo", CommunityRole.MODERATOR)
        repository.removeMember("runners", "dan", ban = true, reason = " spam ")
        assertEquals(listOf("cleo:moderator", "dan:ban=true:spam"), api.calls)
        assertEquals("api/v1/communities/runners/members/", Paths.communityMembers("runners"))
        assertEquals("api/v1/communities/runners/members/?q=a+b&role=team", Paths.communityMembers("runners", " a b ", team = true))
    }

    @Test fun `the log says what happened, also when it's something new`() {
        fun entry(action: String, details: Map<String, Any?>) =
            ModLogEntryDto("l1", action, null, ben, "", details, "2026-12-10T09:00:00Z").toModLogEntry()
        assertEquals(CommunityRole.ADMIN, entry("change_role", mapOf("from" to "member", "to" to "admin")).newRole)
        assertEquals(listOf("name", "rules"), entry("update_settings", mapOf("fields" to listOf("name", "rules"))).fields)
        assertNull(entry("something_new", emptyMap()).action)
    }

    @Test fun `editing a post can take its link away, and a removed one can come back`() = runTest {
        repository.editPost("p1", " Hello ", " ")
        repository.restorePost("p1")
        assertEquals(listOf("edit:Hello:", "restore:p1"), api.calls)
    }

    @Test fun `an empty link is no link`() {
        assertNull(post().toCommunityPost().link)
        assertEquals("https://vyra.app", post(link = "https://vyra.app").toCommunityPost().link)
    }
}
