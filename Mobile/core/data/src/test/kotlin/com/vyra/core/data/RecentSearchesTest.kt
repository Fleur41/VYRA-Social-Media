package com.vyra.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchesTest {
    private fun person(id: String, name: String = id) = RecentSearch.Person(User(id, name, name, null, false))

    @Test fun `searching again moves it to the top, once`() {
        val list = listOf(RecentSearch.Words("Nairobi"), RecentSearch.Tag("Run"), person("1", "amina"))
        assertEquals(
            listOf(RecentSearch.Tag("run"), RecentSearch.Words("Nairobi"), person("1", "amina")),
            list.adding(RecentSearch.Tag("run")),
        )
        assertEquals(
            listOf(RecentSearch.Words(" nairobi "), RecentSearch.Tag("Run"), person("1", "amina")),
            list.adding(RecentSearch.Words(" nairobi ")),
        )
    }

    @Test fun `a person who changed their name is still one row`() {
        val list = listOf(person("1", "amina"))
        assertEquals(listOf(person("1", "amina.w")), list.adding(person("1", "amina.w")))
    }

    @Test fun `words, tags and people with the same text are different searches`() {
        val list = listOf(RecentSearch.Words("run"))
        assertEquals(2, list.adding(RecentSearch.Tag("run")).size)
    }

    @Test fun `only the newest are kept`() {
        val many = (1..SearchRepository.MAX_RECENT).map { RecentSearch.Words("q$it") }
        val after = many.adding(RecentSearch.Words("new"))
        assertEquals(SearchRepository.MAX_RECENT, after.size)
        assertEquals(RecentSearch.Words("new"), after.first())
        assertEquals(RecentSearch.Words("q${SearchRepository.MAX_RECENT - 1}"), after.last())
    }
}
