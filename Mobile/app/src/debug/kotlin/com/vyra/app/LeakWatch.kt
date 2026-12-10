package com.vyra.app

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import leakcanary.AppWatcher
import leakcanary.LeakCanary
import shark.AndroidObjectInspectors

/**
 * LeakCanary watches activities and fragments by itself, but this app is one activity with
 * Compose screens. So each screen that closes is handed to it too, and each view model once it's
 * cleared. A tab's view models stay while another tab is open, so they're only watched when cleared.
 */
@Composable
internal fun WatchClosedScreens(nav: NavHostController) {
    DisposableEffect(nav) {
        // LeakCanary 2.14's Compose inspector crashes on this Compose version, ending the analysis.
        LeakCanary.config = LeakCanary.config.copy(
            objectInspectors = AndroidObjectInspectors.appDefaults - AndroidObjectInspectors.COMPOSITION_IMPL,
        )
        val watched = mutableSetOf<String>()
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            controller.currentBackStackEntry?.let { entry -> if (watched.add(entry.id)) watch(entry) }
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }
}

private fun watch(entry: NavBackStackEntry) {
    val name = entry.destination.route ?: "screen"
    val models = mutableSetOf<ViewModel>()
    entry.lifecycle.addObserver(
        LifecycleEventObserver { _, event ->
            when (event) {
                // A screen makes its view models as it first draws, so they're there once it's resumed.
                Lifecycle.Event.ON_RESUME -> entry.viewModels().filter(models::add).forEach { model ->
                    model.addCloseable {
                        AppWatcher.objectWatcher.expectWeaklyReachable(model, "${model::class.simpleName} of $name cleared")
                    }
                }
                Lifecycle.Event.ON_DESTROY -> AppWatcher.objectWatcher.expectWeaklyReachable(entry, "$name closed")
                else -> Unit
            }
        },
    )
}

// Debug only: listing a store's view models has no public API.
@SuppressLint("RestrictedApi")
private fun NavBackStackEntry.viewModels(): List<ViewModel> = viewModelStore.keys().mapNotNull { viewModelStore[it] }
