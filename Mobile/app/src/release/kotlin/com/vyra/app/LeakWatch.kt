package com.vyra.app

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController

/** Release builds have no LeakCanary. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun WatchClosedScreens(nav: NavHostController) = Unit
