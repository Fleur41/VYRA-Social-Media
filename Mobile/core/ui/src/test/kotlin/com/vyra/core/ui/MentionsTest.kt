package com.vyra.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MentionsTest {
    private fun linked(text: String, vararg mentions: String) =
        mentionRanges(text, mentions.toList()).map { (range, name) -> text.substring(range) to name }

    @Test fun `links only people the server knows`() {
        assertEquals(listOf("@amina" to "amina"), linked("Hi @amina and @nobody", "amina"))
    }

    @Test fun `a full stop after a name isn't part of it`() {
        assertEquals(listOf("@amina" to "amina", "@b.test" to "b.test"), linked("@amina. Meet @b.test.", "amina", "b.test"))
    }

    @Test fun `capitals still match`() {
        assertEquals(listOf("@Amina" to "amina"), linked("@Amina!", "amina"))
    }
}
