package com.vyra.feature.create

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** What to make. Live video joins the list when it's built. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateSheet(
    onPost: () -> Unit,
    onStory: () -> Unit,
    onReel: () -> Unit,
    onDrafts: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: DraftsViewModel = hiltViewModel(),
) {
    val drafts = viewModel.drafts.collectAsStateWithLifecycle().value.orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Choice(Icons.Outlined.Image, R.string.create_choice_post, onPost)
            Choice(Icons.Outlined.AddCircleOutline, R.string.create_choice_story, onStory)
            Choice(Icons.Outlined.VideoLibrary, R.string.create_choice_reel, onReel)
            if (drafts.isNotEmpty()) Choice(Icons.Outlined.Drafts, R.string.creation_drafts, onDrafts, "${drafts.size}")
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, @StringRes label: Int, onClick: () -> Unit, count: String? = null) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = count?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
    )
}
