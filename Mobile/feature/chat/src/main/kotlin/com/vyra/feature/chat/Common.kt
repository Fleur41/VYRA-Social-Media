package com.vyra.feature.chat

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vyra.core.data.AttachmentKind
import com.vyra.core.data.Chat
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.MessageKind
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.VyraColors
import java.time.Instant

@Composable
internal fun Chat.name(): String = when {
    isGroup -> title
    else -> person?.name ?: stringResource(R.string.deleted_account)
}

@Composable
internal fun ChatAvatar(chat: Chat, size: Dp) {
    if (chat.isGroup) {
        Box(Modifier.size(size).background(VyraColors.Action, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Group, contentDescription = null, tint = Color.White, modifier = Modifier.size(size / 2))
        }
    } else {
        Avatar(chat.person?.avatarUrl, chat.name(), size)
    }
}

/** What a message says in one line. */
@Composable
internal fun ChatMessage.summary(): String {
    if (isUnsent) return stringResource(R.string.message_unsent)
    return when (kind) {
        MessageKind.ATTACHMENT -> text.ifBlank { stringResource(attachment?.kind.label) }
        MessageKind.POST -> text.ifBlank { stringResource(R.string.a_post) }
        MessageKind.STORY_REPLY -> stringResource(R.string.a_story_reply, text)
        MessageKind.TEXT, MessageKind.SYSTEM -> text
    }
}

internal val AttachmentKind?.label
    get() = when (this) {
        AttachmentKind.PHOTO -> R.string.a_photo
        AttachmentKind.VIDEO -> R.string.a_video
        AttachmentKind.VOICE -> R.string.a_voice_note
        AttachmentKind.FILE, null -> R.string.a_file
    }

/** A filled, rounded search box, as on Instagram. */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp),
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) }
                }
            }
        },
    )
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
}

/** "9:12 PM", as the phone is set. */
@Composable
internal fun clockTime(time: Instant): String {
    val context = LocalContext.current
    val locale = LocalLocale.current
    return remember(time, locale) {
        DateUtils.formatDateTime(context, time.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME)
    }
}
