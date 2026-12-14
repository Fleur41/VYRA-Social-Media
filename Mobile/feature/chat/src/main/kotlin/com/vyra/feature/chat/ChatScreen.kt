package com.vyra.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.data.AttachmentKind
import com.vyra.core.data.Chat
import com.vyra.core.data.ChatAttachment
import com.vyra.core.data.ChatFile
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.ChatStatus
import com.vyra.core.data.ChatThread
import com.vyra.core.data.User
import com.vyra.core.network.CHAT_FILE_TYPES
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.R as UiR

@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onReport: (ChatMessage) -> Unit,
    onGroupInfo: (String) -> Unit,
    onCall: (chatId: String, video: Boolean) -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val input = remember { FocusRequester() }
    var open by remember { mutableStateOf<ChatAttachment?>(null) }
    var selected by remember { mutableStateOf<ChatMessage?>(null) }
    LaunchedEffect(state.closed) { if (state.closed) onBack() }
    LaunchedEffect(draft.quoted) { if (draft.quoted != null) input.requestFocus() }
    val message = state.actionError?.text()
    LaunchedEffect(state.actionError) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.errorShown()
        }
    }
    val fileProblem = state.fileProblem?.text()
    LaunchedEffect(state.fileProblem) {
        if (fileProblem != null) {
            snackbar.showSnackbar(fileProblem)
            viewModel.fileProblemShown()
        }
    }
    val recorder = rememberVoiceRecorder()
    val voices = rememberVoicePlayer()
    val tooShort = stringResource(R.string.voice_too_short)
    LaunchedEffect(recorder.wasTooShort) { if (recorder.wasTooShort) snackbar.showSnackbar(tooShort) }
    val files = rememberFileOpener(snackbar)
    ReadWhileVisible(thread, viewModel::markRead)

    val chat = thread.chat
    val error = state.loadError
    val isGone = (error as? AppError.Api)?.status == 404
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { ChatBar(thread, state.changing, viewModel, onBack, onUser, onGroupInfo, onCall) },
        bottomBar = {
            when {
                chat == null || isGone -> Unit
                chat.status == ChatStatus.REQUEST -> RequestBar(chat, state.changing, viewModel)
                else -> Composer(draft, viewModel, input, recorder, snackbar)
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                isGone -> ScreenMessage(stringResource(R.string.chat_gone_title), stringResource(R.string.chat_gone_body))
                thread.isLoaded || thread.messages.isNotEmpty() -> Messages(
                    thread = thread,
                    error = error,
                    viewModel = viewModel,
                    onSelect = { selected = it },
                    onOpen = { open = it },
                    onUser = onUser,
                    onPost = onPost,
                    voices = voices,
                    files = files,
                )
                error != null -> RetryRow(error, viewModel::retry)
                else -> LoadingRow()
            }
        }
    }
    selected?.let { chosen ->
        // As it is now: someone may react to it or take it back meanwhile.
        val current = thread.messages.firstOrNull { it.key == chosen.key }
        if (current == null || current.isUnsent && !chosen.isUnsent) {
            selected = null
        } else {
            MessageSheet(
                message = current,
                canAnswer = chat?.status == ChatStatus.ACTIVE,
                viewModel = viewModel,
                onReport = onReport,
                onDismiss = { selected = null },
            )
        }
    }
    open?.let { MediaViewer(it) { open = null } }
}

/** Tells the server when the newest message from someone else is really on screen. */
@Composable
private fun ReadWhileVisible(thread: ChatThread, onRead: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        visible = true
        onPauseOrDispose { visible = false }
    }
    val newest = thread.messages.firstOrNull { it.isSent && !it.isOwn }?.id
    val canRead = visible && thread.isLoaded && thread.chat?.status == ChatStatus.ACTIVE && newest != null
    LaunchedEffect(canRead, newest) { if (canRead) onRead() }
}

@Composable
private fun Messages(
    thread: ChatThread,
    error: AppError?,
    viewModel: ChatViewModel,
    onSelect: (ChatMessage) -> Unit,
    onOpen: (ChatAttachment) -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    voices: VoicePlayer,
    files: FileOpener,
) {
    val messages = thread.messages
    val list = rememberLazyListState()
    val newest = messages.firstOrNull()
    // Follows the conversation, but doesn't pull someone away who is reading older messages.
    LaunchedEffect(newest?.key) {
        if (newest != null && (newest.isOwn && !newest.isSent || list.firstVisibleItemIndex <= 2)) list.scrollToItem(0)
    }
    val seen = lastSeen(thread)
    LazyColumn(state = list, reverseLayout = true, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(messages, key = { _, message -> message.key }) { index, message ->
            val older = messages.getOrNull(index + 1)
            Column(Modifier.fillMaxWidth()) {
                if (older == null && !thread.hasMore || older != null && older.createdAt.day() != message.createdAt.day()) {
                    Day(message)
                }
                MessageRow(
                    message = message,
                    showSender = thread.chat?.isGroup == true && older?.sender?.id != message.sender?.id,
                    onSelect = { onSelect(message) },
                    onOpen = onOpen,
                    onUser = onUser,
                    onPost = onPost,
                    onRetry = { viewModel.sendAgain(message) },
                    onDiscard = { viewModel.discard(message) },
                    voices = voices,
                    files = files,
                )
                if (message.key == seen?.first) Seen(thread, seen.second)
            }
        }
        if (thread.hasMore) {
            item(key = "older") {
                LaunchedEffect(messages.size) { viewModel.loadOlder() }
                LoadingRow()
            }
        }
        if (error != null) item(key = "error") { RetryRow(error, viewModel::retry) }
        if (messages.isEmpty()) item(key = "empty") { Hint(stringResource(R.string.say_hello)) }
    }
}

/** Your newest message that someone has read, and by how many. Nothing if they answered since. */
private fun lastSeen(thread: ChatThread): Pair<String, Int>? {
    val mine = thread.messages.firstOrNull { it.isSent }?.takeIf { it.isOwn && !it.isUnsent } ?: return null
    val readers = thread.chat?.others.orEmpty().count { member -> member.lastRead?.let { it >= mine.createdAt } == true }
    return if (readers > 0) mine.key to readers else null
}

@Composable
private fun Seen(thread: ChatThread, readers: Int) {
    Text(
        if (thread.chat?.isGroup == true) {
            pluralStringResource(R.plurals.seen_by, readers, readers)
        } else {
            stringResource(R.string.seen)
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.fillMaxWidth().padding(end = 16.dp, bottom = 8.dp),
        textAlign = TextAlign.End,
    )
}

@Composable
private fun Day(message: ChatMessage) {
    Text(
        dayName(message.createdAt),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatBar(
    thread: ChatThread,
    changing: Boolean,
    viewModel: ChatViewModel,
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onGroupInfo: (String) -> Unit,
    onCall: (chatId: String, video: Boolean) -> Unit,
) {
    val chat = thread.chat
    TopAppBar(
        navigationIcon = { BackButton(onBack) },
        title = {
            if (chat == null) return@TopAppBar
            val person = chat.person
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = when {
                    person != null -> Modifier.clickable { onUser(person.username) }
                    chat.isGroup && chat.status == ChatStatus.ACTIVE ->
                        Modifier.clickable(onClickLabel = stringResource(R.string.group_info)) { onGroupInfo(chat.id) }
                    else -> Modifier
                },
            ) {
                ChatAvatar(chat, 40.dp)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            chat.name(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (person?.isVerified == true) VerifiedBadge()
                    }
                    val about = when {
                        thread.typing.size > 1 -> stringResource(R.string.typing_many)
                        thread.typing.size == 1 -> stringResource(R.string.typing_one, thread.typing.single().name)
                        chat.isGroup ->
                            (chat.others.size + 1).let { pluralStringResource(R.plurals.group_people, it, it) }
                        else -> person?.let { "@${it.username}" }.orEmpty()
                    }
                    Text(
                        about,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        actions = {
            if (chat?.status == ChatStatus.ACTIVE) {
                // Nobody to call once the other person's account is gone.
                if (chat.isGroup || chat.person != null) {
                    IconButton(onClick = { onCall(chat.id, false) }) {
                        Icon(Icons.Outlined.Call, contentDescription = stringResource(R.string.start_voice_call))
                    }
                    IconButton(onClick = { onCall(chat.id, true) }) {
                        Icon(Icons.Outlined.Videocam, contentDescription = stringResource(R.string.start_video_call))
                    }
                }
                ChatMenu(chat, changing, viewModel) { onGroupInfo(chat.id) }
            }
        },
    )
}

private enum class Question { LEAVE, BLOCK }

@Composable
private fun ChatMenu(chat: Chat, changing: Boolean, viewModel: ChatViewModel, onGroupInfo: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf<Question?>(null) }
    val person = chat.person
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(UiR.string.more_options)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (chat.isGroup) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.group_info)) },
                onClick = {
                    open = false
                    onGroupInfo()
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(if (chat.isMuted) R.string.unmute_chat else R.string.mute_chat)) },
            onClick = {
                open = false
                viewModel.setMuted(!chat.isMuted)
            },
        )
        if (person != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.block)) },
                enabled = !changing,
                onClick = {
                    open = false
                    question = Question.BLOCK
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(if (chat.isGroup) R.string.leave_group else R.string.delete_chat)) },
            enabled = !changing,
            onClick = {
                open = false
                question = Question.LEAVE
            },
        )
    }
    when (question) {
        Question.LEAVE -> Confirm(
            title = stringResource(if (chat.isGroup) R.string.leave_group_question else R.string.delete_chat_question),
            body = stringResource(if (chat.isGroup) R.string.leave_group_body else R.string.delete_chat_body),
            action = stringResource(if (chat.isGroup) R.string.leave else R.string.delete),
            onConfirm = viewModel::leave,
            onDismiss = { question = null },
        )
        Question.BLOCK -> if (person != null) BlockQuestion(person, viewModel) { question = null }
        null -> Unit
    }
}

@Composable
private fun BlockQuestion(person: User, viewModel: ChatViewModel, onDismiss: () -> Unit) = Confirm(
    title = stringResource(R.string.block_question, person.username),
    body = stringResource(R.string.block_body),
    action = stringResource(R.string.block),
    onConfirm = { viewModel.block(person) },
    onDismiss = onDismiss,
)

@Composable
private fun Confirm(title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RequestBar(chat: Chat, changing: Boolean, viewModel: ChatViewModel) {
    var blocking by rememberSaveable { mutableStateOf(false) }
    val person = chat.person
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        ) {
            Text(
                if (chat.isGroup) {
                    stringResource(R.string.group_request_explained)
                } else {
                    stringResource(R.string.request_explained, chat.name())
                },
            )
            VyraButton(stringResource(R.string.accept), viewModel::accept, loading = changing)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(viewModel::decline, Modifier.weight(1f), enabled = !changing) {
                    Text(stringResource(R.string.delete))
                }
                if (person != null) {
                    FilledTonalButton({ blocking = true }, Modifier.weight(1f), enabled = !changing) {
                        Text(stringResource(R.string.block), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (blocking && person != null) BlockQuestion(person, viewModel) { blocking = false }
}

@Composable
private fun Composer(
    draft: ChatDraft,
    viewModel: ChatViewModel,
    focus: FocusRequester,
    recorder: VoiceRecorder,
    snackbar: SnackbarHostState,
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        uri?.let { viewModel.onPicked(it.toString()) }
    }
    val documents = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        uri?.let { viewModel.onPickedFile(it.toString()) }
    }
    var micRefused by remember { mutableStateOf(false) }
    val micProblem = stringResource(R.string.voice_needs_microphone)
    LaunchedEffect(micRefused) {
        if (micRefused) {
            snackbar.showSnackbar(micProblem)
            micRefused = false
        }
    }
    val record = { if (!recorder.start(viewModel.newRecording())) micRefused = true }
    val askMic = rememberLauncherForActivityResult(RequestPermission()) { granted -> if (granted) record() else micRefused = true }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(8.dp)) {
            draft.quoted?.let { quoted ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        val name = if (quoted.isOwn) stringResource(R.string.yourself) else quoted.sender?.name.orEmpty()
                        Text(
                            stringResource(R.string.replying_to, name),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            quoted.summary(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { viewModel.quote(null) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.cancel_reply))
                    }
                }
            }
            val recording = recorder.recording
            if (recording != null) {
                RecordingBar(recording, recorder.elapsed, onCancel = recorder::cancel) {
                    recorder.stop()
                    recorder.take()?.let { viewModel.sendVoice(it.file, it.seconds) }
                }
                return@Column
            }
            draft.file?.let { FileToSend(it, viewModel::removeFile) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }) {
                    Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.add_photo_or_video))
                }
                IconButton(onClick = { documents.launch(CHAT_FILE_TYPES.toTypedArray()) }) {
                    Icon(Icons.Outlined.AttachFile, stringResource(R.string.add_file))
                }
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = viewModel::onText,
                    placeholder = { Text(stringResource(R.string.write_message)) },
                    maxLines = 5,
                    shape = MaterialTheme.shapes.large,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                if (draft.canSend) {
                    IconButton(onClick = viewModel::send) {
                        Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send))
                    }
                } else {
                    IconButton(
                        onClick = {
                            val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (allowed) record() else askMic.launch(Manifest.permission.RECORD_AUDIO)
                        },
                    ) { Icon(Icons.Outlined.Mic, stringResource(R.string.record_voice)) }
                }
            }
        }
    }
}

/** While recording, and once it stopped by itself: throw it away or send it. */
@Composable
private fun RecordingBar(recording: Recording, elapsed: Long, onCancel: () -> Unit, onSend: () -> Unit) {
    val seconds = when (recording) {
        is Recording.Running -> elapsed
        is Recording.Done -> recording.seconds.toLong()
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onCancel) { Icon(Icons.Outlined.Delete, stringResource(R.string.voice_discard)) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            if (recording is Recording.Running) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
            }
            Text(
                stringResource(
                    if (recording is Recording.Running) R.string.voice_recording else R.string.voice_ready,
                    duration(seconds),
                ),
            )
        }
        IconButton(onClick = onSend) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.voice_send)) }
    }
}

@Composable
private fun FileToSend(file: ChatFile, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
    ) {
        when (file.kind) {
            AttachmentKind.VIDEO -> Icon(Icons.Outlined.Videocam, contentDescription = null, Modifier.size(40.dp))
            AttachmentKind.PHOTO ->
                RemoteImage(file.uri, null, Modifier.size(56.dp).clip(MaterialTheme.shapes.small), save = false)
            AttachmentKind.FILE, AttachmentKind.VOICE ->
                Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, contentDescription = null, Modifier.size(40.dp))
        }
        Text(
            when (file.kind) {
                AttachmentKind.VIDEO -> stringResource(R.string.ready_to_send_video)
                AttachmentKind.PHOTO -> stringResource(R.string.ready_to_send_photo)
                AttachmentKind.FILE, AttachmentKind.VOICE -> file.name
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, stringResource(R.string.remove_attachment)) }
    }
}
