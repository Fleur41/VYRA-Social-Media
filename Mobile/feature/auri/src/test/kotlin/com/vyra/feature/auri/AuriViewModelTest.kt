package com.vyra.feature.auri

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.AuriContext
import com.vyra.core.data.AuriDraft
import com.vyra.core.data.AuriDraftKind
import com.vyra.core.data.AuriDraftStatus
import com.vyra.core.data.AuriFeedback
import com.vyra.core.data.AuriMessage
import com.vyra.core.data.AuriPage
import com.vyra.core.data.AuriReplyEvent
import com.vyra.core.data.AuriReplyStatus
import com.vyra.core.data.AuriRepository
import com.vyra.core.data.AuriSession
import com.vyra.core.data.AuriSettings
import com.vyra.core.data.AuriStatus
import com.vyra.core.data.Destination
import com.vyra.core.data.MissionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant

private val ok = Outcome.Success(Unit)

private fun auriStatus(left: Int = 10, enabled: Boolean = true) =
    AuriStatus(isAvailable = true, isEnabled = enabled, isAgeRestricted = false, isDemo = true, requestsLeft = left, requestsLimit = 50, resetsAt = Instant.EPOCH)

private fun message(id: String, own: Boolean, text: String, drafts: List<AuriDraft> = emptyList()) =
    AuriMessage(id, own, text, AuriReplyStatus.COMPLETE, AuriFeedback.NONE, drafts, Instant.EPOCH)

private fun draft(kind: AuriDraftKind, status: AuriDraftStatus = AuriDraftStatus.PROPOSED, opens: Destination? = null) =
    AuriDraft("d1", kind, "", "", "", "", "", status, "", opens, Instant.EPOCH)

private inline fun <reified T> stub(crossinline answer: (String) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

private class FakeAuri : AuriRepository {
    var status = auriStatus()
    var latest: AuriSession? = null
    var saved = listOf(message("r0", false, "Earlier reply"), message("q0", true, "Earlier question"))
    var stream = Channel<AuriReplyEvent>(Channel.UNLIMITED)
    var streamStopped = false
    val sent = mutableListOf<String>()
    var confirmed: AuriDraft = draft(AuriDraftKind.JOIN_MISSION, AuriDraftStatus.CONFIRMED, Destination.Mission("e1"))
    var reloads = 0

    override suspend fun status() = Outcome.Success(status)
    override suspend fun context() = Outcome.Success(AuriContext("", emptyList()))
    override suspend fun settings() = Outcome.Success(AuriSettings(true, true, false))
    override suspend fun updateSettings(enabled: Boolean?, saveHistory: Boolean?, personalization: Boolean?) = settings()
    override fun sessions(): Flow<PagingData<AuriSession>> = flowOf(PagingData.empty())
    override suspend fun latestSession() = Outcome.Success(latest)
    override suspend fun newSession() = Outcome.Success(AuriSession("new", "", null))
    override suspend fun deleteSession(id: String) = ok
    override suspend fun deleteHistory() = ok
    override suspend fun messages(sessionId: String, next: String?): Outcome<AuriPage> {
        reloads++
        return Outcome.Success(AuriPage(saved, null))
    }
    override fun send(sessionId: String, text: String): Flow<AuriReplyEvent> {
        sent += "$sessionId:$text"
        return stream.consumeAsFlow().onCompletion { streamStopped = true }
    }
    override suspend fun retry(replyId: String) = Outcome.Success(message("r2", false, "Again"))
    override suspend fun feedback(replyId: String, feedback: AuriFeedback, note: String) = ok
    override suspend fun editDraft(draft: AuriDraft, text: String) = Outcome.Success(draft)
    override suspend fun confirm(draftId: String) = Outcome.Success(confirmed)
    override suspend fun cancel(draftId: String) = Outcome.Success(draft(AuriDraftKind.FOLLOW_USER, AuriDraftStatus.CANCELLED))
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuriViewModelTest {
    private val auri = FakeAuri()
    private val refreshes = mutableListOf<String>()
    private val missions = stub<MissionRepository> { name ->
        if (name == "refreshMine") ok.also { refreshes += name } else error(name)
    }
    private val account = stub<AccountRepository> { MutableStateFlow<Account?>(null) }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): AuriViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return AuriViewModel(auri, missions, account)
    }

    @Test fun `opens the latest conversation`() = runTest {
        auri.latest = AuriSession("s1", "Ideas", null)
        val state = viewModel().state.value
        assertEquals("s1", state.sessionId)
        assertEquals(listOf("r0", "q0"), state.messages.map { it.id })
    }

    @Test fun `text streams into the reply, which the saved one then replaces`() = runTest {
        val vm = viewModel()
        vm.onInput("  Plan my week  ")
        vm.send()
        assertEquals(listOf("new:Plan my week"), auri.sent) // a new conversation started first
        assertEquals("", vm.state.value.input)
        assertTrue(vm.state.value.writing)

        auri.stream.send(AuriReplyEvent.Text("Mon"))
        auri.stream.send(AuriReplyEvent.Text("day"))
        auri.stream.send(AuriReplyEvent.Draft(draft(AuriDraftKind.CREATE_POST)))
        val writing = vm.state.value.messages.first()
        assertEquals("Monday" to AuriReplyStatus.STREAMING, writing.text to writing.status)
        assertEquals(1, writing.drafts.size)

        auri.stream.send(AuriReplyEvent.Done("q1", message("r1", false, "Monday is free")))
        val state = vm.state.value
        assertFalse(state.writing)
        assertEquals(listOf("r1", "q1"), state.messages.map { it.id })
        assertEquals("Plan my week", state.messages[1].text)
    }

    @Test fun `when nothing was saved, the question goes back into the box`() = runTest {
        val vm = viewModel()
        vm.send("Hello")
        auri.stream.send(AuriReplyEvent.Failed(AppError.Offline))
        val state = vm.state.value
        assertTrue(state.messages.isEmpty())
        assertEquals("Hello", state.input)
        assertEquals(AppError.Offline, state.error)
    }

    @Test fun `stop keeps what was written, then shows what the server saved`() = runTest {
        auri.latest = AuriSession("s1", "", null)
        val vm = viewModel()
        vm.send("Write a long story")
        auri.stream.send(AuriReplyEvent.Text("Once upon"))
        vm.stop()
        assertTrue(auri.streamStopped)
        val stopped = vm.state.value.messages.first()
        assertEquals("Once upon" to AuriReplyStatus.STOPPED, stopped.text to stopped.status)
        assertFalse(vm.state.value.writing)

        val before = auri.reloads
        advanceTimeBy(1_100)
        assertEquals(before + 1, auri.reloads)
        assertEquals("r0", vm.state.value.messages.first().id)
    }

    @Test fun `nothing is sent once today's requests are used`() = runTest {
        auri.status = auriStatus(left = 0)
        val vm = viewModel()
        vm.onInput("Hi")
        assertFalse(vm.state.value.canSend)
        vm.send()
        assertTrue(auri.sent.isEmpty())
    }

    @Test fun `AURI turned off doesn't load any conversation`() = runTest {
        auri.status = auriStatus(enabled = false)
        auri.latest = AuriSession("s1", "", null)
        val vm = viewModel()
        assertEquals(null, vm.state.value.sessionId)
        assertEquals(0, auri.reloads)
    }

    @Test fun `a confirmed mission shows on the missions card too`() = runTest {
        auri.latest = AuriSession("s1", "", null)
        val proposed = draft(AuriDraftKind.JOIN_MISSION)
        auri.saved = listOf(message("r0", false, "Try this", listOf(proposed)))
        val vm = viewModel()
        vm.confirm(proposed)
        assertEquals(AuriDraftStatus.CONFIRMED, vm.state.value.messages.first().drafts.single().status)
        assertEquals(listOf("refreshMine"), refreshes)
        assertTrue(vm.state.value.busyDrafts.isEmpty())
    }
}
