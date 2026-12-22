package com.vyra.core.push

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.vyra.core.data.Outbox
import com.vyra.core.data.Upload
import com.vyra.core.data.UploadScheduler
import com.vyra.core.data.UploadStatus
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** WorkManager keeps its own list on the phone, so uploads go on after the app is closed or the phone restarts. */
internal class WorkUploadScheduler @Inject constructor(@param:ApplicationContext private val context: Context) : UploadScheduler {
    private val work get() = WorkManager.getInstance(context)

    override fun schedule(id: String) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(workDataOf(UploadWorker.ID to id))
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, FIRST_WAIT_S, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        work.enqueueUniqueWork(name(id), ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel(id: String) {
        work.cancelUniqueWork(name(id))
    }

    override fun cancelAll() {
        work.cancelAllWorkByTag(TAG)
    }

    private fun name(id: String) = "upload-$id"

    private companion object {
        const val TAG = "upload"
        const val FIRST_WAIT_S = 20L
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface UploadEntryPoint {
    fun outbox(): Outbox
    fun tray(): AndroidNotificationTray
}

/** Sends one post, reel or story, with a notification while it does. */
internal class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = EntryPointAccessors.fromApplication(context, UploadEntryPoint::class.java)

    override suspend fun doWork(): Result = coroutineScope {
        val id = inputData.getString(ID) ?: return@coroutineScope Result.success()
        val outbox = app.outbox()
        val showing = launch { showProgress(id, outbox) }
        val done = try {
            outbox.send(id, lastTry = runAttemptCount >= MAX_TRIES)
        } finally {
            showing.cancel()
        }
        if (!done) return@coroutineScope Result.retry()
        val visible = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        // In the app, the bar above the tabs says so.
        if (!visible) outbox.uploads.first().find { it.creation.id == id && it.status == UploadStatus.FAILED }?.let { app.tray().showUploadFailed(it) }
        Result.success()
    }

    private suspend fun showProgress(id: String, outbox: Outbox) {
        outbox.uploads
            .mapNotNull { all -> all.find { it.creation.id == id } }
            .map { it to if (it.status == UploadStatus.SENDING) (it.progress * 100).toInt() else null }
            .distinctUntilChanged { old, new -> old.second == new.second && old.first.status == new.first.status }
            .conflate()
            .collect { (upload, percent) ->
                try {
                    setForeground(info(id, app.tray().uploading(upload, percent)))
                } catch (_: IllegalStateException) {
                    // Android doesn't let an app start this from the background. The upload goes on without it,
                    // in turns of up to ten minutes.
                    return@collect
                }
                // Android ignores notifications that change more often.
                delay(UPDATE_MS)
            }
    }

    private fun info(id: String, notification: Notification) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    } else {
        ForegroundInfo(id.hashCode(), notification)
    }

    companion object {
        const val ID = "id"
        private const val UPDATE_MS = 1_000L

        /** With growing waits in between, this is about ten minutes of a server that answers with errors. */
        private const val MAX_TRIES = 5
    }
}
