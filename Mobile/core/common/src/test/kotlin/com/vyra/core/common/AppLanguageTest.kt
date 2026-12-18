package com.vyra.core.common

import android.app.Activity
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private val Context.language get() = resources.configuration.locales[0].language

@RunWith(RobolectricTestRunner::class)
class AppLanguageTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun chooseInAnActivity(tag: String?) = AppLanguage.choose(Robolectric.buildActivity(Activity::class.java).setup().get(), tag)

    @Config(sdk = [30], qualifiers = "en")
    @Test fun `before Android 13 the choice is kept and applied here`() {
        assertNull(AppLanguage.chosen(app))
        chooseInAnActivity("sw")
        assertEquals("sw", AppLanguage.chosen(app))
        // Notifications use the app's own texts, which change at once.
        assertEquals("sw", app.language)

        chooseInAnActivity(null)
        assertNull(AppLanguage.chosen(app))
        assertEquals("en", app.language)
    }

    @Config(sdk = [30], qualifiers = "en")
    @Test fun `before Android 13 a starting activity is in the chosen language`() {
        assertEquals("en", AppLanguage.wrap(app).language)
        chooseInAnActivity("sw")
        val fresh = app.createConfigurationContext(android.content.res.Configuration().apply { setLocale(java.util.Locale.ENGLISH) })
        assertEquals("sw", AppLanguage.wrap(fresh).language)
    }

    @Config(sdk = [36], qualifiers = "en")
    @Test fun `later versions keep it themselves`() {
        chooseInAnActivity("sw")
        assertEquals("sw", AppLanguage.chosen(app))
        chooseInAnActivity(null)
        assertNull(AppLanguage.chosen(app))
    }

    @Config(sdk = [36], qualifiers = "fr")
    @Test fun `a phone in another language shows English`() {
        assertEquals("sw", AppLanguage.shown(app, "sw"))
        assertEquals("en", AppLanguage.shown(app, null))
    }
}
