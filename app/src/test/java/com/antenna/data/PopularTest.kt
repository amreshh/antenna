package com.antenna.data

import com.antenna.data.TestData.id
import com.antenna.data.TestData.video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PopularTest {

    // Like YouTube's lists: trending gaming videos, podcast episodes and live streams, best first.
    private val gaming = (1..10).map { video(it) }
    private val podcasts = (11..20).map { video(it) }
    private val live = (21..23).map { video(it).copy(isLive = true) }
    private val lists = listOf(gaming, podcasts, live)

    private fun List<VideoItem>.urls() = map { it.url }

    @Test
    fun `the lists take turns, the best of each first`() {
        (1L..20L).forEach { seed ->
            val top = Popular.mix(lists, seed).take(6).urls()
            lists.forEach { list -> assertTrue("seed $seed: ${list.first().url} in $top", list.first().url in top) }
        }
    }

    @Test
    fun `every video is there once, with its list's details`() {
        val mixed = Popular.mix(lists, seed = 1L)
        assertEquals((gaming + podcasts + live).urls().toSet(), mixed.urls().toSet())
        assertEquals(mixed.size, mixed.urls().toSet().size)
        assertTrue(mixed.filter { it.url in live.urls() }.all { it.isLive })
    }

    @Test
    fun `a video in two lists is there once`() {
        val both = video(30)
        val mixed = Popular.mix(listOf(listOf(both) + gaming, podcasts + both), seed = 1L)
        assertEquals(1, mixed.count { it.url == both.url })
    }

    @Test
    fun `members-only videos and the ones to leave out aren't there`() {
        val members = video(40).copy(membersOnly = true)
        val mixed = Popular.mix(listOf(listOf(members) + gaming, podcasts), seed = 1L) { videoId, _ -> videoId == id(11) }
        assertTrue(members.url !in mixed.urls())
        assertTrue(video(11).url !in mixed.urls())
        assertTrue(video(12).url in mixed.urls())
    }

    @Test
    fun `no channel gets more than two spots before the others`() {
        val busy = (50..54).map { video(it, channel = "busy") }
        val mixed = Popular.mix(listOf(busy + gaming, podcasts), seed = 1L)
        val lastOther = mixed.indexOfLast { it.uploader != "busy" }
        assertEquals(2, mixed.take(lastOther + 1).count { it.uploader == "busy" })
        // the rest of them still come, after the others
        assertEquals(5, mixed.count { it.uploader == "busy" })
    }

    @Test
    fun `a new shuffle moves them a little`() {
        val first = Popular.mix(lists, seed = 1L)
        assertEquals(first, Popular.mix(lists, seed = 1L))
        val second = Popular.mix(lists, seed = 2L)
        assertNotEquals(first, second)
        assertEquals(first.toSet(), second.toSet())
    }

    @Test
    fun `nothing fetched, nothing shown`() {
        assertTrue(Popular.mix(emptyList(), seed = 1L).isEmpty())
    }

    // --- The country --------------------------------------------------------------------

    @Test
    fun `the first country code there is, in capitals`() {
        assertEquals("NL", countryFrom(listOf({ "nl" }, { "us" })))
        assertEquals("US", countryFrom(listOf({ "" }, { null }, { "US" })))
    }

    @Test
    fun `what isn't a country code, or throws, is passed over`() {
        val noTelephony: () -> String? = { throw UnsupportedOperationException("no telephony") }
        assertEquals("GB", countryFrom(listOf(noTelephony, { "419" }, { "gbr" }, { "gb" })))
        assertNull(countryFrom(listOf(noTelephony, { "" })))
    }
}
