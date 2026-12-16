package com.antenna.ui

import com.antenna.data.Channel
import com.antenna.data.ChannelItem
import com.antenna.data.PlaylistItem
import com.antenna.data.TestData.channelUrl
import com.antenna.data.TestData.video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Search results with channels and playlists among the videos. */
class SearchResultsTest {

    @Test
    fun `videos go newest first around the channels and playlists, which stay where YouTube put them`() {
        val channel = ChannelItem(Channel(channelUrl("best"), "Best match"), subscriberCount = 1_000, description = "")
        val playlist = PlaylistItem("https://www.youtube.com/playlist?list=PL1", "Mix tape", "Someone")
        val old = video(1, uploadedAtMs = 1_000)
        val new = video(2, uploadedAtMs = 3_000)
        val mid = video(3, uploadedAtMs = 2_000)
        val undated = video(4)
        assertEquals(
            listOf(channel, new, mid, playlist, old, undated),
            listOf(channel, old, new, playlist, undated, mid).newestFirst(),
        )
    }

    @Test
    fun `a playlist says how many videos it has, when its list does`() {
        assertEquals("1 video", playlistLength(1))
        assertEquals("24 videos", playlistLength(24))
        assertEquals("0 videos", playlistLength(0))
        assertEquals("100+ videos", playlistLength(-2))
        assertNull(playlistLength(-1))
    }
}
