package com.opentube.tv.data.sponsorblock

import com.opentube.tv.core.network.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Test

class SponsorBlockRepositoryTest {

    @Test
    fun `parses valid SponsorBlock JSON and sorts by startMs`() {
        val repo = SponsorBlockRepository(NetworkModule.okHttpClient, NetworkModule.json)
        val jsonPayload = """
            [
              {"UUID":"seg-2","category":"outro","segment":[120.5,135.0]},
              {"UUID":"seg-1","category":"sponsor","segment":[10.0,25.25]},
              {"UUID":"invalid","category":"intro","segment":[30.0,20.0]}
            ]
        """.trimIndent()

        val parsed = repo.parseSegmentsJson(jsonPayload)
        assertEquals(2, parsed.size)
        assertEquals("seg-1", parsed[0].uuid)
        assertEquals(10_000L, parsed[0].startMs)
        assertEquals(25_250L, parsed[0].endMs)
        assertEquals("Skipped sponsor segment", parsed[0].displayMessage)
        assertEquals("seg-2", parsed[1].uuid)
        assertEquals("Skipped outro segment", parsed[1].displayMessage)
    }
}
