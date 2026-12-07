package com.vyra.core.common

/** Values that differ between the dev, staging and prod builds. Provided by `:app`. */
data class AppConfig(
    val baseUrl: String,
    val versionName: String,
    val googleClientId: String,
    val logNetwork: Boolean,
)
