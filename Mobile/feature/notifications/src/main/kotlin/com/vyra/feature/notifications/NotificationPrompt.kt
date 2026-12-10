package com.vyra.feature.notifications

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.PushRepository
import com.vyra.core.datastore.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NotificationPromptViewModel @Inject constructor(
    push: PushRepository,
    private val preferences: AppPreferences,
) : ViewModel() {
    /** Not in builds that can't get pushes: asking would promise something that never comes. */
    val mayAsk = preferences.isNotificationPromptClosed.map { closed -> push.isAvailable && !closed }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun close() {
        viewModelScope.launch { preferences.closeNotificationPrompt() }
    }
}

/** Asks once, where notifications make sense, instead of when the app first opens. */
@Composable
fun NotificationPrompt(viewModel: NotificationPromptViewModel = hiltViewModel()) {
    val mayAsk by viewModel.mayAsk.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    var isOn by remember { mutableStateOf(context.canNotify()) }
    LifecycleResumeEffect(Unit) {
        isOn = context.canNotify()
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        isOn = granted
        // Android doesn't ask again after two refusals. Then only the phone's settings can turn them on.
        val mayAskAgain = activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        if (!granted && !mayAskAgain) context.openNotificationSettings()
    }
    if (isOn || !mayAsk) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.prompt_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.prompt_body), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            request.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.openNotificationSettings()
                        }
                    },
                ) { Text(stringResource(R.string.turn_on)) }
                TextButton(onClick = viewModel::close) { Text(stringResource(R.string.not_now)) }
            }
        }
    }
}

private fun Context.canNotify() = NotificationManagerCompat.from(this).areNotificationsEnabled()

/** Which kinds may show, and how loudly, is chosen in the phone's own settings. */
fun Context.openNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Some phones don't have this screen.
    }
}
