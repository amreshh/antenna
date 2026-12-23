package com.antenna.data

import com.antenna.data.TestData.id
import com.antenna.data.TestData.video
import com.antenna.data.TestData.watched
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * A history and a watch log that are there but can't be read, for now or for good: they're not
 * taken for empty ones and written over. A folder in a file's place stands in for one: opening
 * it fails.
 */
class UnreadableFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dir get() = temp.root
    private val history get() = File(dir, Backup.HISTORY)
    private val log get() = File(dir, Backup.LOG)

    /** Until [done], which the stores do in the background. */
    private fun waitUntil(done: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!done()) delay(5) } }

    /** Can't be read until it's given its [text]. */
    private fun File.block() = apply {
        mkdir()
        File(this, "x").writeText("x")
    }

    private fun File.unblock(text: String) {
        deleteRecursively()
        writeText(text)
    }

    private fun saved() = decodeHistory(history.readText(), null).entries.keys

    private fun WatchHistoryStore.watch(n: Int) = record(video(n), 300_000, 600_000)

    private fun span(n: Int) = System.currentTimeMillis().let { WatchSpan(id(n), "c", it - n * 60_000, 0, 30_000, null) }

    @Test
    fun `no file is nothing, and one that can't be opened is an error`() {
        assertNull(File(dir, "none").readOrNull())
        assertThrows(IOException::class.java) { history.block().readOrNull() }
    }

    @Test
    fun `a file is replaced whole, or stays as it was`() {
        val file = File(dir, "file")
        file.replaceWith("a".toByteArray())
        file.replaceWith("b".toByteArray())
        assertEquals("b", file.readText())
        File(dir, "file.new").block() // nowhere to write the new one
        assertThrows(IOException::class.java) { file.replaceWith("c".toByteArray()) }
        assertEquals("b", file.readText())
    }

    @Test
    fun `a history that reads again later is merged with what was watched since`() = runBlocking {
        history.block()
        val store = WatchHistoryStore(dir)
        store.awaitLoaded()
        assertFalse(store.isRead)
        store.watch(1)
        store.flush()
        delay(100)
        assertTrue(history.isDirectory) // as it was

        store.remove(video(3).url)
        history.unblock(encodeHistory(TestData.history(watched(video(2)), watched(video(3)))))
        store.flush()
        waitUntil { store.isRead && history.isFile && saved() == setOf(id(1), id(2)) }
        assertEquals(setOf(id(1), id(2)), store.entries.value.keys)
    }

    @Test
    fun `a history that never reads is kept aside, and a new one saved`() = runBlocking {
        history.block()
        val store = WatchHistoryStore(dir)
        store.awaitLoaded()
        store.watch(1)
        repeat(WatchHistoryStore.MAX_READS) { store.flush() }
        waitUntil { history.isFile && saved() == setOf(id(1)) }
        assertTrue(File(dir, "${Backup.HISTORY}.unreadable/x").exists())
    }

    @Test
    fun `no history yet is one that's read`() = runBlocking {
        val store = WatchHistoryStore(dir)
        store.awaitLoaded()
        assertTrue(store.isRead)
        store.watch(1)
        store.flush()
        waitUntil { history.isFile && saved() == setOf(id(1)) }
    }

    @Test
    fun `a log that can't be read isn't replaced by the stretch that was playing`() = runBlocking {
        log.block()
        File(dir, Backup.PLAYING).writeText(span(1).toJson())
        val store = WatchLogStore(dir)
        store.awaitLoaded()
        assertFalse(store.isRead)
        assertTrue(log.isDirectory)

        // It reads again: what it had, the stretch that was playing, and the new one.
        val before = span(2)
        log.unblock(before.toJson() + "\n")
        store.add(span(3))
        waitUntil { store.spans.value.size == 3 }
        assertTrue(store.isRead)
        assertEquals(listOf(id(2), id(1), id(3)), log.readLines().mapNotNull(::spanFromJson).map { it.videoId })
    }

    @Test
    fun `the log goes on from what it had`() = runBlocking {
        val before = span(2)
        log.writeText(before.toJson() + "\n")
        val store = WatchLogStore(dir)
        store.awaitLoaded()
        assertEquals(listOf(before), store.spans.value)
        store.remove(before.videoId)
        waitUntil { log.readText().isEmpty() }
    }
}
