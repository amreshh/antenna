package com.antenna.ui

import androidx.lifecycle.SavedStateHandle
import com.antenna.FakeYouTube
import com.antenna.data.TestData.id
import com.antenna.data.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A search, its next pages, and what happens when they don't come (SearchViewModel). */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    /** What YouTube answers the next search request with: a status, and its JSON. */
    private var answer: () -> Pair<Int, String> = { 429 to "" }

    /** Where sw.js_data has it: the 17th of a list. */
    private val version = """[[0,0,[[[${"0,".repeat(16)}"2.20261201.01.00"]]]]]"""

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // Anything else is NewPipe finding out the version of YouTube's site.
        FakeYouTube { if ("/search" in it.url()) answer() else 200 to version }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun video(n: Int, ago: String) = """{"videoRenderer":{"videoId":"${id(n)}","title":{"runs":[{"text":"Video $n"}]},
        "lengthText":{"simpleText":"10:00"},"publishedTimeText":{"simpleText":"$ago"},"thumbnail":{"thumbnails":[]},
        "ownerText":{"runs":[{"text":"c","navigationEndpoint":{"browseEndpoint":{"browseId":"UCxxxxxxxxxxxxxxxxxxxxxx"}}}]}}}"""

    private fun items(vararg videos: String) = """[{"itemSectionRenderer":{"contents":[${videos.joinToString()}]}},
        {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}]"""

    private fun first(vararg videos: String) =
        """{"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":${items(*videos)}}}}}}"""

    private fun next(vararg videos: String) =
        """{"onResponseReceivedCommands":[{"appendContinuationItemsAction":{"continuationItems":${items(*videos)}}}]}"""

    private fun SearchViewModel.settled(): SearchUiState = runBlocking { withTimeout(10_000) { state.first { !it.loading } } }

    private fun SearchUiState.titles() = items.map { (it as VideoItem).title }

    @Test
    fun `YouTube limiting requests is said, and what was searched for is kept`() {
        val saved = SavedStateHandle()
        val vm = SearchViewModel(saved)
        vm.searchFor("cats")
        val s = vm.settled()
        assertTrue(s.error.orEmpty(), s.error.orEmpty().startsWith("YouTube is limiting requests"))
        assertTrue(s.items.isEmpty())
        assertEquals("cats", saved.get<String>("search_query"))
    }

    @Test
    fun `a page that doesn't come leaves the results, and Try again gets it`() {
        val vm = SearchViewModel(SavedStateHandle())
        answer = { 200 to first(video(1, "2 weeks ago"), video(2, "3 days ago")) }
        vm.searchFor("cats")
        assertEquals(listOf("Video 2", "Video 1"), vm.settled().titles())

        answer = { 429 to "" }
        vm.loadMore()
        val failed = vm.settled()
        assertEquals(2, failed.items.size)
        assertTrue(failed.moreError != null && failed.canLoadMore)

        answer = { 200 to next(video(2, "3 days ago"), video(3, "5 years ago")) }
        vm.loadMore()
        val more = vm.settled()
        assertEquals(listOf("Video 2", "Video 1", "Video 3"), more.titles())
        assertNull(more.moreError)
    }

    @Test
    fun `closing the results empties the search`() {
        val saved = SavedStateHandle()
        val vm = SearchViewModel(saved)
        vm.searchFor("cats")
        vm.settled()
        vm.clear()
        assertEquals(SearchUiState(), vm.state.value)
        assertEquals("", vm.query.text.toString())
        assertFalse("search_query" in saved)
    }
}
