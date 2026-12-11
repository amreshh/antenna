package com.antenna.data

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale
import kotlin.random.Random

/**
 * What For you shows before it has anything of its own (nothing watched yet, or nothing to
 * suggest from what was): what's popular on YouTube, from the lists it keeps for everyone
 * ([YouTubeRepository.popular]), mixed into one.
 */
object Popular {

    /** How many spots near the top one channel gets, at most; the rest of its videos go after the others. */
    private const val MAX_PER_CHANNEL_UP_TOP = 2

    /**
     * YouTube's popular [lists], each best first, as one list: they take turns, the best of
     * each first, a little shuffled by [seed] (a new one each time For you loads, so pulling it
     * down changes it a little). Each video once, none that only the channel's paying members
     * can watch (they don't play here), none that [leftOut] says to leave out, and no channel
     * with more than [MAX_PER_CHANNEL_UP_TOP] spots before the rest.
     */
    fun mix(
        lists: List<List<VideoItem>>,
        seed: Long,
        leftOut: (id: String, video: VideoItem) -> Boolean = { _, _ -> false },
    ): List<VideoItem> {
        val best = HashMap<String, Pair<VideoItem, Double>>()
        lists.forEach { list ->
            list.forEachIndexed { rank, video ->
                val id = videoIdOf(video.url) ?: return@forEachIndexed
                if (video.membersOnly || leftOut(id, video)) return@forEachIndexed
                // like For you's own suggestions: the top of a list counts most; and a little
                // noise, which moves a video a place or two at most
                val noise = 0.9 + Random(seed xor id.hashCode().toLong()).nextDouble() * 0.2
                val score = noise / (1 + rank * 0.12)
                // in two lists (a live stream among the gaming videos), at its better place
                if (score > (best[id]?.second ?: 0.0)) best[id] = video to score
            }
        }
        val ranked = best.values.sortedByDescending { it.second }.map { it.first }
        val perChannel = HashMap<String, Int>()
        val (top, rest) = ranked.partition { v ->
            perChannel.merge(v.channelUrl ?: v.uploader, 1) { a, b -> a + b }!! <= MAX_PER_CHANNEL_UP_TOP
        }
        return top + rest
    }
}

/**
 * The country the device is in, as YouTube takes it (two capital letters), for its popular
 * lists: its mobile network's, else its SIM card's, else the region of its language setting.
 * Null when none says (then NewPipe's default country is used). It goes to YouTube only with
 * the request for those lists, which YouTube could tell from the connection anyway.
 */
fun deviceCountry(context: Context): String? {
    val phone = runCatching { context.getSystemService(TelephonyManager::class.java) }.getOrNull()
    // Without a mobile network or SIM (a Wi-Fi tablet), these are empty, or throw.
    return countryFrom(
        listOf(
            { phone?.networkCountryIso },
            { phone?.simCountryIso },
            { Locale.getDefault().country },
        ),
    )
}

/** The first of [candidates] that gives a country code, in capitals; one that throws doesn't. */
internal fun countryFrom(candidates: List<() -> String?>): String? = candidates.firstNotNullOfOrNull { candidate ->
    runCatching(candidate).getOrNull()?.uppercase(Locale.ROOT)?.takeIf { code -> code.length == 2 && code.all { it in 'A'..'Z' } }
}
