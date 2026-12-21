package com.opentube.tv.data.extractor

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSuggestionsRepositoryTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun parseSuggestionsJson_parsesStandardFirefoxArray() {
        val raw = """["kotlin",["kotlin android tv","kotlin coroutines","kotlin compose","kotlin flow"]]"""
        val results = SearchSuggestionsRepository.parseSuggestionsJson(raw, json, limit = 3)
        assertEquals(
            listOf("kotlin android tv", "kotlin coroutines", "kotlin compose"),
            results
        )
    }

    @Test
    fun parseSuggestionsJson_parsesJsonpWrappedResponseAndDeduplicates() {
        val raw = """window.google.ac.h(["bbc",[["bbc news",0],["BBC News",0],["bbc earth",0]]])"""
        val results = SearchSuggestionsRepository.parseSuggestionsJson(raw, json, limit = 8)
        assertEquals(listOf("bbc news", "bbc earth"), results)
    }

    @Test
    fun parseSuggestionsJson_handlesEmptyOrMalformedGracefully() {
        assertTrue(SearchSuggestionsRepository.parseSuggestionsJson("", json).isEmpty())
        assertTrue(SearchSuggestionsRepository.parseSuggestionsJson("<html>err</html>", json).isEmpty())
    }
}
