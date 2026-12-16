package com.antenna.ui

import androidx.compose.runtime.saveable.listSaver
import com.antenna.data.Channel
import com.antenna.data.PlaylistItem

/**
 * A page shown in place of the tabs (or the search results): a channel's or a playlist's.
 * They pile up as one opens another (a playlist from a channel's Playlists tab, a channel
 * from the player), and Back goes down the pile.
 */
internal sealed interface Place {
    /** What tells it apart, for what it keeps (how far down it's scrolled). */
    val key: String

    data class OfChannel(val channel: Channel) : Place {
        override val key: String get() = "channel:" + channel.url
    }

    data class OfPlaylist(val playlist: PlaylistItem) : Place {
        override val key: String get() = "playlist:" + playlist.url
    }
}

/** The pile with [place] on top; not twice in a row (tapped again). At most [MAX_PLACES]: the oldest go. */
internal fun List<Place>.open(place: Place): List<Place> =
    if (lastOrNull()?.key == place.key) this else (this + place).takeLast(MAX_PLACES)

private const val MAX_PLACES = 20

/** Remembers the pile across rotation and process death, each place as its kind and what was known of it. */
internal val PlacesSaver = listSaver<List<Place>, String>(
    save = { places -> places.flatMap { it.toStrings() } },
    restore = { saved -> placesFrom(saved) },
)

internal fun Place.toStrings(): List<String> = when (this) {
    is Place.OfChannel -> listOf(CHANNEL, channel.url, channel.name, channel.avatarUrl.orEmpty())
    is Place.OfPlaylist -> listOf(
        PLAYLIST, playlist.url, playlist.name, playlist.uploader, playlist.uploaderUrl.orEmpty(),
        playlist.videoCount.toString(), playlist.thumbnailUrl.orEmpty(),
    )
}

/** The places [Place.toStrings] wrote, in order; what's left of one cut short is dropped. */
internal fun placesFrom(saved: List<String>): List<Place> {
    val places = ArrayList<Place>()
    var i = 0
    while (i < saved.size) {
        val fields = when (saved[i]) {
            CHANNEL -> 4
            PLAYLIST -> 7
            else -> break
        }
        if (i + fields > saved.size) break
        val f = saved.subList(i, i + fields)
        places += when (f[0]) {
            CHANNEL -> Place.OfChannel(Channel(f[1], f[2], f[3].ifEmpty { null }))
            else -> Place.OfPlaylist(PlaylistItem(f[1], f[2], f[3], f[4].ifEmpty { null }, f[5].toLongOrNull() ?: -1, f[6].ifEmpty { null }))
        }
        i += fields
    }
    return places
}

private const val CHANNEL = "channel"
private const val PLAYLIST = "playlist"
