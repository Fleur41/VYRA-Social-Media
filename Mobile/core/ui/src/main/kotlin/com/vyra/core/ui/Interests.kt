package com.vyra.core.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vyra.core.designsystem.VyraColors

/** Hashtags people often follow, each saved in English and shown in the app's language. */
private enum class Interest(val tag: String, @StringRes val label: Int) {
    MUSIC("music", R.string.interest_music),
    FOOTBALL("football", R.string.interest_football),
    ART("art", R.string.interest_art),
    FASHION("fashion", R.string.interest_fashion),
    FOOD("food", R.string.interest_food),
    TRAVEL("travel", R.string.interest_travel),
    PHOTOGRAPHY("photography", R.string.interest_photography),
    TECH("tech", R.string.interest_tech),
    GAMING("gaming", R.string.interest_gaming),
    DANCE("dance", R.string.interest_dance),
    FITNESS("fitness", R.string.interest_fitness),
    COMEDY("comedy", R.string.interest_comedy),
    BOOKS("books", R.string.interest_books),
    FILM("film", R.string.interest_film),
    NATURE("nature", R.string.interest_nature),
    BUSINESS("business", R.string.interest_business),
    EDUCATION("education", R.string.interest_education),
    BEAUTY("beauty", R.string.interest_beauty),
}

/** Topics to pick, and whether they count: shown after signing up and in Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InterestPicker(
    /** Hashtags without '#' to offer before the built-in ones. */
    extra: List<String>,
    chosen: List<String>,
    personalization: Boolean,
    onToggle: (String) -> Unit,
    onPersonalization: (Boolean) -> Unit,
) {
    val builtIn = Interest.entries.map { it.tag }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            extra.filter { it !in builtIn }.forEach { tag -> InterestChip("#$tag", tag in chosen) { onToggle(tag) } }
            Interest.entries.forEach { interest ->
                InterestChip(stringResource(interest.label), interest.tag in chosen) { onToggle(interest.tag) }
            }
        }
        // Off unless the person turns it on: interests only count with it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(personalization, role = Role.Switch, onValueChange = onPersonalization),
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.personalization))
                Text(
                    stringResource(R.string.personalization_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(personalization, onCheckedChange = null)
        }
        if (chosen.isNotEmpty() && !personalization) {
            Text(
                stringResource(R.string.interests_need_personalization),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** A rounded pill: grey, or filled with the brand colours once chosen. Its size never changes, so the others stay put. */
@Composable
private fun InterestChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(VyraColors.Action) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
            .toggleable(selected, role = Role.Checkbox, onValueChange = { onClick() })
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp),
    ) {
        Text(
            label,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
