package com.vyra.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.vyra.core.common.Tokens
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EncryptedTokenStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private class ReversingCipher : TokenCipher {
        var keyLost = false
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(encrypted: String) = if (keyLost) null else encrypted.reversed()
    }

    private val cipher = ReversingCipher()
    private val file by lazy { File(folder.root, "session.preferences_pb") }
    private val store by lazy { EncryptedTokenStore(PreferenceDataStoreFactory.create { file }, cipher) }
    private val first = Tokens("access-one", "refresh-one")
    private val second = Tokens("access-two", "refresh-two")

    @Test fun `saves tokens encrypted and reads them back`() = runTest {
        store.save(first)
        assertEquals(first, store.current())
        assertFalse(file.readBytes().decodeToString().contains("refresh-one"))
    }

    @Test fun `a refresh that finishes after signing out is dropped`() = runTest {
        store.save(first)
        store.clear()
        assertFalse(store.replace(first, second))
        assertNull(store.current())
    }

    @Test fun `replace swaps the current session`() = runTest {
        store.save(first)
        assertTrue(store.replace(first, second))
        assertEquals(second, store.current())
    }

    @Test fun `clearIf leaves a newer session alone`() = runTest {
        store.save(second)
        store.clearIf(first)
        assertEquals(second, store.current())
    }

    @Test fun `a lost key means signed out, not a crash`() = runTest {
        store.save(first)
        cipher.keyLost = true
        assertNull(store.current())
    }

    @Test fun `tokens never show up in text`() {
        assertFalse(first.toString().contains("one"))
    }
}
