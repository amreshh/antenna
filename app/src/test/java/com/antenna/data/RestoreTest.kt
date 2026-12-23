package com.antenna.data

import com.antenna.data.Backup.Restored
import com.antenna.data.TestData.NOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Putting a backup in the place of what the app has, as it starts (Backup.stage, Backup.restore). */
class RestoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var files: File
    private lateinit var staged: File

    private val settings = mapOf("antenna" to mapOf<String, Any>("max_height" to 720))
    private val backup = Backup.Contents(
        createdAt = NOW, version = "1.2.3", prefs = settings,
        files = mapOf(Backup.HISTORY to "new history".toByteArray(), Backup.LOG to "new log".toByteArray()),
        subscriptions = 0, watched = 0, watchLater = 0,
    )

    /** The settings saved, each time they were. */
    private val saved = mutableListOf<Map<String, Map<String, Any>>>()

    @Before
    fun setUp() {
        files = temp.newFolder("files")
        staged = File(files, "restore")
        Backup.FILES.forEach { File(files, it).writeText("old") }
    }

    private fun restore(save: (Map<String, Map<String, Any>>) -> Unit = { saved += it }) = Backup.restore(staged, files, save)

    private fun text(name: String) = File(files, name).takeIf { it.exists() }?.readText()

    /** In the way of [name]: a folder with something in it can't be replaced by a file. */
    private fun block(name: String) = File(files, name).run {
        delete()
        mkdirs()
        File(this, "x").writeText("x")
        this
    }

    @Test
    fun `what the backup has takes the place of what's there, and the rest goes`() {
        Backup.stage(staged, backup)
        assertEquals(Restored.WHOLE, restore())
        assertEquals("new history", text(Backup.HISTORY))
        assertEquals("new log", text(Backup.LOG))
        assertNull(text(Backup.RELATED))
        assertNull(text(Backup.SHOWN))
        assertEquals(listOf(settings), saved)
        assertFalse(staged.exists())
        assertNull(restore()) // once
    }

    @Test
    fun `settings that can't be saved change no files, and it's all tried again`() {
        Backup.stage(staged, backup)
        assertEquals(Restored.IN_PART, restore { throw IOException("No space left on device") })
        assertEquals("old", text(Backup.HISTORY))
        assertEquals("old", text(Backup.RELATED))
        assertEquals(Restored.WHOLE, restore())
        assertEquals("new history", text(Backup.HISTORY))
        assertEquals(listOf(settings), saved)
    }

    @Test
    fun `cut short halfway, only the rest is done the next time`() {
        Backup.stage(staged, backup)
        val inTheWay = block(Backup.LOG)
        assertEquals(Restored.IN_PART, restore())
        assertEquals("new history", text(Backup.HISTORY))

        // Watched since, and a setting changed: those stay.
        File(files, Backup.HISTORY).writeText("new history, and since")
        inTheWay.deleteRecursively()
        assertEquals(Restored.WHOLE, restore())
        assertEquals("new history, and since", text(Backup.HISTORY))
        assertEquals("new log", text(Backup.LOG))
        assertEquals(1, saved.size)
        assertFalse(staged.exists())
    }

    @Test
    fun `one put aside only in part is dropped`() {
        Backup.stage(staged, backup)
        File(staged, "ready").delete()
        assertNull(restore())
        assertEquals("old", text(Backup.HISTORY))
        assertFalse(staged.exists())
    }

    @Test
    fun `one that can't be read changes nothing, and isn't tried for ever`() {
        Backup.stage(staged, backup)
        File(staged, "settings.json").writeText("not json")
        assertEquals(Restored.UNREADABLE, restore())
        assertEquals("old", text(Backup.HISTORY))
        assertTrue(saved.isEmpty())
        assertFalse(staged.exists())
    }

    @Test
    fun `a setting of the wrong type changes nothing, and isn't tried for ever`() {
        Backup.stage(staged, backup)
        File(staged, "settings.json").writeText("""{"subscriptions":{"channels":{"type":"int","value":1}}}""")
        assertEquals(Restored.UNREADABLE, restore())
        assertTrue(saved.isEmpty())
        assertFalse(staged.exists())
    }

    @Test
    fun `another backup put aside takes the place of one restored in part`() {
        Backup.stage(staged, backup)
        block(Backup.LOG)
        assertEquals(Restored.IN_PART, restore())
        File(files, Backup.LOG).deleteRecursively()
        Backup.stage(staged, backup)
        assertEquals(Restored.WHOLE, restore())
        assertEquals(2, saved.size)
    }
}
