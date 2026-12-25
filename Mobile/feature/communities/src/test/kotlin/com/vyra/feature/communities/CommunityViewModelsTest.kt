package com.vyra.feature.communities

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.BannedMember
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityChanges
import com.vyra.core.data.CommunityComment
import com.vyra.core.data.CommunityMember
import com.vyra.core.data.CommunityPost
import com.vyra.core.data.CommunityRepository
import com.vyra.core.data.CommunityRole
import com.vyra.core.data.JoinRequest
import com.vyra.core.data.MembershipStatus
import com.vyra.core.data.ModLogEntry
import com.vyra.core.data.NewCommunity
import com.vyra.core.data.ProfileChanges
import com.vyra.core.data.User
import com.vyra.core.data.topicsOf
import com.vyra.core.data.topicsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

private val offline = Outcome.Failure(AppError.Offline)

private fun community(private: Boolean = false, status: MembershipStatus? = null) = Community(
    "c1", "runners", "Night runners", "", "", emptyList(), private, 3,
    status?.let { CommunityRole.MEMBER }, status,
)

private fun postOf(id: String, pinned: Boolean = false) =
    CommunityPost(id, "runners", "Night runners", User("u1", "ben", "Ben", null, false), "Hi", null, pinned, 1, Instant.EPOCH, false)

private class FakeCommunities : CommunityRepository {
    var current = community(private = true)
    var join: Outcome<Community> = Outcome.Success(community(private = true, status = MembershipStatus.PENDING))
    var decide: Outcome<Unit> = Outcome.Success(Unit)
    var created: NewCommunity? = null
    var postsLoaded = 0
    var comment: Outcome<CommunityComment> =
        Outcome.Success(CommunityComment("k1", "p1", User("u1", "ben", "Ben", null, false), "Nice", Instant.EPOCH))

    override fun discover(query: String): Flow<PagingData<Community>> = flowOf(PagingData.empty())
    override fun mine(): Flow<PagingData<Community>> = flowOf(PagingData.empty())
    override suspend fun community(slug: String) = Outcome.Success(current)
    override suspend fun create(community: NewCommunity) = Outcome.Success(current).also { created = community }
    override suspend fun join(slug: String) = join
    override suspend fun leave(slug: String) = Outcome.Success(community(private = true))
    override fun posts(slug: String): Flow<PagingData<CommunityPost>> = flowOf(PagingData.empty<CommunityPost>()).also { postsLoaded++ }
    override suspend fun pinned(slug: String) = Outcome.Success(listOf(postOf("pinned", pinned = true)))
    override suspend fun newPost(slug: String, body: String, link: String): Outcome<CommunityPost> = Outcome.Success(postOf("new"))
    override suspend fun post(id: String): Outcome<CommunityPost> = Outcome.Success(postOf(id))
    override suspend fun deletePost(id: String) = Outcome.Success(Unit)
    override suspend fun removePost(id: String, reason: String) = Outcome.Success(Unit)
    override suspend fun setPinned(id: String, pinned: Boolean) = Outcome.Success(postOf(id, pinned))
    override fun comments(postId: String): Flow<PagingData<CommunityComment>> = flowOf(PagingData.empty())
    override suspend fun comment(postId: String, body: String) = comment
    override suspend fun deleteComment(id: String) = Outcome.Success(Unit)
    override suspend fun removeComment(id: String, reason: String) = Outcome.Success(Unit)
    override fun requests(slug: String): Flow<PagingData<JoinRequest>> = flowOf(PagingData.empty())
    override suspend fun decide(slug: String, username: String, approve: Boolean) = decide
    override val changes = MutableStateFlow(0)
    var edit: Outcome<CommunityPost> = Outcome.Success(postOf("p1").copy(body = "Bye", isEdited = true))
    override suspend fun editPost(id: String, body: String, link: String) = edit
    override fun removedPosts(slug: String): Flow<PagingData<CommunityPost>> = flowOf(PagingData.empty())
    override suspend fun restorePost(id: String) = act
    var changed: CommunityChanges? = null
    var act: Outcome<Unit> = Outcome.Success(Unit)
    override fun members(slug: String, query: String, team: Boolean): Flow<PagingData<CommunityMember>> = flowOf(PagingData.empty())
    override suspend fun update(slug: String, changes: CommunityChanges) = Outcome.Success(current).also { changed = changes }
    override suspend fun delete(slug: String) = act
    override suspend fun setRole(slug: String, username: String, role: CommunityRole) = act
    override suspend fun removeMember(slug: String, username: String, ban: Boolean, reason: String) = act
    override fun banned(slug: String): Flow<PagingData<BannedMember>> = flowOf(PagingData.empty())
    override suspend fun unban(slug: String, username: String) = act
    override suspend fun transfer(slug: String, username: String): Outcome<Community> = when (val result = act) {
        is Outcome.Success -> Outcome.Success(current.copy(role = CommunityRole.ADMIN))
        is Outcome.Failure -> result
    }
    override fun log(slug: String): Flow<PagingData<ModLogEntry>> = flowOf(PagingData.empty())
}

private object NoAccount : AccountRepository {
    override val account: Flow<Account?> = flowOf(null)
    override suspend fun refresh() = Outcome.Success(Unit)
    override suspend fun update(changes: ProfileChanges) = Outcome.Success(Unit)
    override suspend fun setPhoto(jpeg: ByteArray) = Outcome.Success(Unit)
    override suspend fun removePhoto() = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CommunityViewModelsTest {
    private val communities = FakeCommunities()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `an address is made from the name until it's typed in`() {
        assertEquals("nairobi-night-runners", slugOf("Nairobi Night Runners!"))
        assertEquals("caf-au-lait", slugOf("  Café au lait  "))
        val vm = NewCommunityViewModel(communities)
        vm.onName("Night Runners")
        assertEquals("night-runners", vm.state.value.slug)
        vm.onSlug("Runners_KE")
        vm.onName("Night Runners Kenya")
        assertEquals("runnerske", vm.state.value.slug)
        assertTrue(vm.state.value.canSave)
        vm.onSlug("ab")
        assertFalse(vm.state.value.canSave)
    }

    @Test fun `creating a community opens it`() = runTest {
        val vm = NewCommunityViewModel(communities)
        vm.onName("Night Runners")
        vm.onPrivate(true)
        vm.save()
        assertEquals("runners", vm.state.value.created)
        assertTrue(communities.created!!.isPrivate)
    }

    @Test fun `a private community hides its posts until joining is approved`() = runTest {
        val vm = CommunityViewModel("runners", communities, NoAccount)
        assertFalse(vm.state.value.community!!.canRead)
        assertEquals(emptyList<CommunityPost>(), vm.state.value.pinned)
        vm.join()
        assertTrue(vm.state.value.community!!.isPending)
        assertFalse(vm.state.value.busy)
    }

    @Test fun `joining a public community shows pinned posts and failures say why`() = runTest {
        communities.current = community()
        val vm = CommunityViewModel("runners", communities, NoAccount)
        assertEquals(listOf("pinned"), vm.state.value.pinned.map { it.id })
        communities.join = offline
        vm.join()
        assertEquals(AppError.Offline, vm.state.value.error)
        vm.dismissError()
        assertNull(vm.state.value.error)
    }

    @Test fun `joining from the list shows the new state there, and failures say why`() = runTest {
        val vm = CommunitiesViewModel(communities)
        vm.join("runners")
        assertTrue(vm.joined.value.getValue("runners").isPending)
        assertEquals(emptySet<String>(), vm.joining.value)
        communities.join = offline
        vm.join("walkers")
        assertEquals(AppError.Offline, vm.error.value)
        assertFalse("walkers" in vm.joined.value)
        vm.errorShown()
        assertNull(vm.error.value)
    }

    @Test fun `only members can comment, and a sent comment is counted`() = runTest {
        val vm = CommunityPostViewModel("p1", communities, NoAccount)
        vm.onComment("Nice")
        assertFalse(vm.state.value.canSend)
        communities.current = community(status = MembershipStatus.ACTIVE)
        vm.load()
        vm.onComment("Nice")
        vm.send()
        assertEquals("", vm.state.value.comment)
        assertEquals(2, vm.state.value.post!!.commentCount)
    }

    @Test fun `topics are typed with commas, hashes or spaces between them`() {
        assertEquals(listOf("photography", "night-runs"), topicsOf(topicsText("Photography, #Night-runs  photography!")))
        val vm = NewCommunityViewModel(communities)
        vm.onName("Night Runners")
        vm.onTopics("a,b,c,d,e,f")
        assertFalse(vm.state.value.canSave)
        vm.onTopics("a,b,c,d,e")
        assertTrue(vm.state.value.canSave)
    }

    @Test fun `editing sends only what changed, and says when it opens to everyone`() = runTest {
        communities.current = community(private = true, status = MembershipStatus.ACTIVE).copy(topics = listOf("running"))
        val vm = EditCommunityViewModel("runners", communities)
        assertFalse(vm.state.value.canSave)
        vm.onName("Night runners ")
        assertNull(vm.state.value.changes)
        vm.onRules("Be kind")
        vm.onPrivate(false)
        assertTrue(vm.state.value.opensUp)
        vm.save()
        assertEquals(CommunityChanges(rules = "Be kind", isPrivate = false), communities.changed)
        assertTrue(vm.state.value.saved)
        vm.onName(" ")
        assertFalse(vm.state.value.canSave)
    }

    @Test fun `a new role or a removal shows at once, and failures change nothing`() = runTest {
        val vm = CommunityMembersViewModel("runners", handOver = false, communities, NoAccount)
        val ben = CommunityMember(User("u1", "ben", "Ben", null, false), CommunityRole.MEMBER, Instant.EPOCH)
        vm.setRole(ben, CommunityRole.MODERATOR)
        assertEquals(mapOf("ben" to CommunityRole.MODERATOR), vm.state.value.roles)
        communities.act = offline
        vm.remove(ben, ban = true, reason = "")
        assertEquals(emptySet<String>(), vm.state.value.gone)
        assertEquals(AppError.Offline, vm.state.value.error)
        vm.transfer(ben)
        assertFalse(vm.state.value.handedOver)
        communities.act = Outcome.Success(Unit)
        vm.transfer(ben)
        assertTrue(vm.state.value.handedOver)
        assertEquals(CommunityRole.OWNER, vm.state.value.roles["ben"])
        assertEquals(CommunityRole.ADMIN, vm.state.value.community!!.role)
        assertEquals(emptySet<String>(), vm.state.value.busy)
    }

    @Test fun `deleting closes the community, and a ban that couldn't be lifted stays`() = runTest {
        val manage = ManageCommunityViewModel("runners", communities)
        manage.load()
        communities.act = offline
        manage.delete()
        assertFalse(manage.state.value.deleted || manage.state.value.deleting)
        val banned = BannedMembersViewModel("runners", communities)
        banned.unban("dan")
        assertEquals(emptySet<String>(), banned.state.value.lifted)
        communities.act = Outcome.Success(Unit)
        manage.delete()
        banned.unban("dan")
        assertTrue(manage.state.value.deleted)
        assertEquals(setOf("dan"), banned.state.value.lifted)
    }

    @Test fun `an edited post shows at once, and a failure keeps what was typed`() = runTest {
        val vm = CommunityPostViewModel("p1", communities, NoAccount)
        val editor = vm.editor
        editor.start(vm.state.value.post!!)
        assertFalse(editor.edit.value!!.canSave)
        editor.onBody("Bye")
        val saved = communities.edit
        communities.edit = offline
        editor.save()
        assertEquals("Bye", editor.edit.value!!.form.body)
        assertEquals(AppError.Offline, editor.edit.value!!.form.error)
        communities.edit = saved
        editor.save()
        assertNull(editor.edit.value)
        assertEquals("Bye", vm.state.value.post!!.body)
        assertTrue(vm.state.value.post!!.isEdited)
    }

    @Test fun `a post that couldn't be restored can be tried again`() = runTest {
        val vm = RemovedPostsViewModel("runners", communities)
        communities.act = offline
        vm.restore("p1")
        assertEquals(emptySet<String>(), vm.state.value.restored)
        assertEquals(AppError.Offline, vm.state.value.error)
        communities.act = Outcome.Success(Unit)
        vm.restore("p1")
        assertEquals(setOf("p1"), vm.state.value.restored)
    }

    @Test fun `deleting the post closes it`() = runTest {
        val vm = CommunityPostViewModel("p1", communities, NoAccount)
        vm.deletePost()
        assertTrue(vm.state.value.gone)
    }

    @Test fun `a request that couldn't be answered can be tried again`() = runTest {
        val vm = JoinRequestsViewModel("runners", communities)
        vm.decide("cleo", approve = true)
        assertEquals(mapOf("cleo" to true), vm.state.value.decided)
        communities.decide = offline
        vm.decide("dan", approve = false)
        assertEquals(mapOf("cleo" to true), vm.state.value.decided)
        assertEquals(AppError.Offline, vm.state.value.error)
    }
}
