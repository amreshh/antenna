package com.antenna.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The categories you've put channels in yourself ("Move to category" in the Subscriptions
 * tab), in place of what [ChannelTopics] guesses for them: there, and in the Analytics tab,
 * whose categories count all of such a channel's videos in the one you picked. Kept on the
 * phone, in SharedPreferences: each channel's url, and its category.
 */
class ChannelCategories private constructor(context: Context) {

    private val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _chosen = MutableStateFlow(load())

    /** The category picked for each channel that has one, by its url. */
    val chosen: StateFlow<Map<String, String>> = _chosen.asStateFlow()

    /** Puts the channel at [channelUrl] in [category]; null leaves it to the guess again. */
    @Synchronized
    fun choose(channelUrl: String, category: String?) {
        sp.edit { if (category == null) remove(channelUrl) else putString(channelUrl, category) }
        _chosen.value = if (category == null) _chosen.value - channelUrl else _chosen.value + (channelUrl to category)
    }

    private fun load(): Map<String, String> = sp.all.mapNotNull { (url, category) -> (category as? String)?.let { url to it } }.toMap()

    companion object {
        /** Its SharedPreferences file. */
        const val PREFS = "channel_categories"

        @Volatile
        private var instance: ChannelCategories? = null

        fun get(context: Context): ChannelCategories =
            instance ?: synchronized(this) {
                instance ?: ChannelCategories(context.applicationContext).also { instance = it }
            }
    }
}
