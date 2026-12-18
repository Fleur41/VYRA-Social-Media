package com.vyra.core.common

import android.annotation.TargetApi
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The language VYRA is shown in. Android 13 and later keep it themselves, and show it in the phone's own
 * settings too. On older versions it's kept here, and [wrap] applies it when the app and its activity start.
 */
object AppLanguage {
    /** The languages the app's texts are in. */
    val TAGS = listOf("en", "sw")

    /** The chosen language, or `null` for the phone's. */
    fun chosen(context: Context): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.locales().applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language
    } else {
        stored(context)
    }

    /** Shows the app in [tag], or in the phone's language for `null`. The activity starts again where it was. */
    fun choose(activity: Activity, tag: String?) {
        if (tag == chosen(activity)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.locales().applicationLocales = if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            return
        }
        activity.preferences().edit().apply { if (tag == null) remove(KEY) else putString(KEY, tag) }.apply()
        // Notifications take their texts from the app itself, which doesn't start again.
        val locales = LocaleList(tag?.let(Locale::forLanguageTag) ?: phoneLocale(activity))
        LocaleList.setDefault(locales)
        val resources = activity.applicationContext.resources
        @Suppress("DEPRECATION")
        resources.updateConfiguration(Configuration(resources.configuration).apply { setLocales(locales) }, resources.displayMetrics)
        activity.recreate()
    }

    /** What the app's texts are in when [tag] is chosen: English when they aren't in the phone's language. */
    fun shown(context: Context, tag: String?): String = (tag ?: phoneLocale(context).language).takeIf { it in TAGS } ?: TAGS.first()

    /** For `attachBaseContext`. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val locales = LocaleList(Locale.forLanguageTag(stored(base) ?: return base))
        LocaleList.setDefault(locales)
        return base.createConfigurationContext(Configuration().apply { setLocales(locales) })
    }

    private fun phoneLocale(context: Context): Locale =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) context.locales().systemLocales[0] else Resources.getSystem().configuration.locales[0]

    private fun stored(context: Context) = context.preferences().getString(KEY, null)

    // Not DataStore: it's read before anything else, while the app is starting.
    private fun Context.preferences() = getSharedPreferences("app_language", Context.MODE_PRIVATE)

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun Context.locales() = getSystemService(LocaleManager::class.java)

    private const val KEY = "tag"
}
