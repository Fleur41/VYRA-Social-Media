package com.vyra.feature.notifications

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.data.AppNotification
import com.vyra.core.data.NotificationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

private class FakeNotifications(count: Int) : NotificationRepository {
    override val unread = MutableStateFlow(count)
    var markedAll = 0

    override suspend fun refreshUnread() = Outcome.Success(Unit)
    override fun notifications(): Flow<PagingData<AppNotification>> = flowOf(PagingData.empty())
    override suspend fun markRead(id: String) = Outcome.Success(Unit)
    override suspend fun markAllRead() = Outcome.Success(Unit).also { markedAll++ }
    override fun clear() {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `an older new notification below a read one is still marked read`() {
        val repository = FakeNotifications(count = 0)
        NotificationsViewModel(repository).onSeen(anyUnreadShown = true)
        assertEquals(1, repository.markedAll)
    }

    @Test fun `the badge counts too, for new ones further down than the first page`() {
        val repository = FakeNotifications(count = 1)
        NotificationsViewModel(repository).onSeen(anyUnreadShown = false)
        assertEquals(1, repository.markedAll)
    }

    @Test fun `nothing is sent when everything was already read`() {
        val repository = FakeNotifications(count = 0)
        NotificationsViewModel(repository).onSeen(anyUnreadShown = false)
        assertEquals(0, repository.markedAll)
    }
}
