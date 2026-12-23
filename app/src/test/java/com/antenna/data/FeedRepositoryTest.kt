package com.antenna.data

import com.antenna.FakeYouTube
import com.antenna.data.TestData.channelUrl
import com.antenna.data.TestData.id
import com.antenna.ui.isLimited
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Building the Subscriptions feed from the channels' RSS feeds (FeedRepository.fetch). */
class FeedRepositoryTest {

    private val channels = (1..40).map { Channel(channelUrl("c$it"), "Channel $it", null) }

    private fun feed(n: Int) = """<?xml version="1.0"?><feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
        xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom"><entry>
        <yt:videoId>${id(n)}</yt:videoId><title>Video $n</title><link rel="alternate" href="${watchUrl(id(n))}"/>
        <author><name>c</name><uri>${channelUrl("c")}</uri></author><published>2026-12-01T10:00:00+00:00</published>
        <media:group><media:thumbnail url="https://i.ytimg.com/x.jpg" width="480" height="360"/></media:group>
        </entry></feed>"""

    @Test
    fun `each channel's feed, one request each`() = runBlocking {
        val youtube = FakeYouTube { 200 to feed(1 + channels.indexOfFirst { c -> c.url.substringAfterLast('/') in it.url() }) }
        val got = FeedRepository.fetch(channels)
        assertEquals(channels.map { it.url }.toSet(), got.items.mapTo(HashSet()) { it.channelUrl })
        assertTrue(got.failedUrls.isEmpty())
        assertEquals(channels.size, youtube.asked.size)
    }

    @Test
    fun `once YouTube limits requests, no channel's page is asked for, nor the other channels`() = runBlocking {
        val youtube = FakeYouTube { 429 to "" }
        val got = FeedRepository.fetch(channels)
        // Those already under way (8 at a time) and no more, each for its small feed only.
        assertTrue("${youtube.asked.size} requests", youtube.asked.size <= 8)
        assertTrue(youtube.asked.all { "/feeds/videos.xml" in it })
        // Every channel failed for a reason that passes: none of them counts as gone.
        assertEquals(channels.size, got.failedUrls.size)
        assertTrue(got.errors.values.all { it.isLimited() })
    }

    @Test
    fun `a feed that fails otherwise is followed by the channel's page`() = runBlocking {
        val youtube = FakeYouTube { if ("/feeds/" in it.url()) 404 to "" else 500 to "" }
        FeedRepository.fetch(channels.take(1))
        assertTrue(youtube.asked.any { "/feeds/" !in it })
        youtube.asked.clear()
        FeedRepository.fetch(channels.take(1), skipPageFor = setOf(channels.first().url))
        assertEquals(1, youtube.asked.size)
    }

    @Test
    fun `a channel that fails keeps the videos it had, and the others' are replaced`() {
        fun upload(n: Int, channel: String) = TestData.video(n, channel, uploadedAtMs = n.toLong())
        val before = listOf(upload(3, "a"), upload(2, "b"), upload(1, "gone"))
        val got = FeedResult(listOf(upload(4, "a")), listOf("b"), setOf(channelUrl("b")))
        assertEquals(listOf(4, 2).map { watchUrl(id(it)) }, got.itemsKeeping(before).map { it.url })
        val offline = FeedResult(emptyList(), listOf("a", "b", "gone"), before.mapTo(HashSet()) { it.channelUrl!! })
        assertEquals(before, offline.itemsKeeping(before))
    }
}
