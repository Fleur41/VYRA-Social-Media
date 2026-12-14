package com.vyra.feature.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.vyra.core.data.ChatAttachment
import com.vyra.core.data.FileProblem
import com.vyra.core.data.LocalDocument
import com.vyra.core.data.MediaCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Opens a file from a chat in another app. It's downloaded to the app's cache first, because other
 * apps can't use the signed-in address, and removed again soon after (see [MediaCache.chatFile]).
 */
@Stable
class FileOpener internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onProblem: suspend (Boolean) -> Unit,
) {
    /** The attachment being downloaded. */
    var opening: String? by mutableStateOf(null)
        private set

    fun open(attachment: ChatAttachment) {
        if (opening != null || attachment.id.isEmpty()) return
        opening = attachment.id
        scope.launch {
            val file = MediaCache.of(context).chatFile(attachment.id, attachment.url, attachment.name)
            opening = null
            if (file == null) return@launch onProblem(false)
            val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY, file)
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, attachment.mimeType.ifEmpty { "application/octet-stream" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(Intent.createChooser(view, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                onProblem(true)
            }
        }
    }

    private companion object {
        /** As in this module's manifest. */
        const val AUTHORITY = ".chatfiles"
    }
}

@Composable
internal fun rememberFileOpener(snackbar: SnackbarHostState): FileOpener {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.file_download_failed)
    val noApp = stringResource(R.string.file_no_app)
    return remember(snackbar) {
        FileOpener(context.applicationContext, scope) { appMissing -> snackbar.showSnackbar(if (appMissing) noApp else failed) }
    }
}

@Composable
internal fun FileProblem.text(): String = when (this) {
    FileProblem.UNREADABLE -> stringResource(R.string.file_unreadable)
    FileProblem.FORMAT -> stringResource(R.string.file_wrong_type)
    FileProblem.TOO_LARGE -> stringResource(R.string.file_too_large, LocalDocument.MAX_FILE_MEGABYTES)
}
