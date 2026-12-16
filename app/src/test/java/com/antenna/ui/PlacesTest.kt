package com.antenna.ui

import com.antenna.data.Channel
import com.antenna.data.PlaylistItem
import com.antenna.data.TestData.channelUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pile of channels' and playlists' pages shown over the tabs. */
class PlacesTest {

    private val channel = Place.OfChannel(Channel(channelUrl("a"), "A, the channel", "https://yt3.example/a.jpg"))
    private val noAvatar = Place.OfChannel(Channel(channelUrl("b"), "B"))
    private val playlist = Place.OfPlaylist(
        PlaylistItem("https://www.youtube.com/playlist?list=PL1", "Songs, the best", "A", channelUrl("a"), 24, "https://i.ytimg.com/x.jpg"),
    )
    private val bare = Place.OfPlaylist(PlaylistItem("https://www.youtube.com/playlist?list=PL2", "Untitled", ""))

    @Test
    fun `the pile is kept as it was, across Android closing the app`() {
        val pile = listOf(channel, playlist, noAvatar, bare)
        assertEquals(pile, placesFrom(pile.flatMap { it.toStrings() }))
    }

    @Test
    fun `a page cut short is left out`() {
        assertEquals(listOf(channel), placesFrom(channel.toStrings() + playlist.toStrings().dropLast(1)))
        assertEquals(emptyList<Place>(), placesFrom(listOf("something else", "x")))
    }

    @Test
    fun `opening the page on top again doesn't pile it twice`() {
        assertEquals(listOf(channel, playlist), listOf(channel).open(playlist).open(playlist))
        assertEquals(listOf(channel, playlist, channel), listOf(channel, playlist).open(channel))
    }
}
