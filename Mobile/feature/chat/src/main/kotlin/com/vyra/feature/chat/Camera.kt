package com.vyra.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Takes a photo with the phone's camera app and hands its address to [onTaken]. The photo stays in the
 * app's cache, where only the camera app may write it, until it's sent.
 */
@Composable
internal fun rememberCameraPhoto(snackbar: SnackbarHostState, onTaken: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val needsCamera = stringResource(R.string.chat_camera_needed)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken ->
        val uri = pending
        pending = null
        if (taken && uri != null) onTaken(uri)
    }
    val open = {
        val uri = newPhoto(context)
        pending = uri.toString()
        camera.launch(uri)
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) open() else scope.launch { snackbar.showSnackbar(needsCamera) }
    }
    return {
        // The app also uses the camera for calls, so Android wants this asked first even for the camera app.
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (allowed) open() else ask.launch(Manifest.permission.CAMERA)
    }
}

private fun newPhoto(context: Context): Uri {
    val folder = File(context.cacheDir, "chat-camera").apply { mkdirs() }
    // Photos from earlier days were sent or given up on.
    val old = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    folder.listFiles()?.filter { it.lastModified() < old }?.forEach(File::delete)
    val file = File(folder, "photo-${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.chatfiles", file)
}
