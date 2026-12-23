package com.antenna.data

import com.antenna.data.TestData.NOW
import com.antenna.data.TestData.video
import com.antenna.data.TestData.watched
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Everything the app keeps, in one file and back. */
class BackupTest {

    private val history = TestData.history(
        watched(video(1)),
        watched(video(2, channel = "b"), related = listOf(video(3))),
    )
    private val files = mapOf(
        Backup.HISTORY to encodeHistory(history).toByteArray(),
        Backup.RELATED to encodeRelated(history).toByteArray(),
        Backup.LOG to "{\"v\":\"v0000000001\"}\n".toByteArray(),
    )
    private val prefs: Map<String, Map<String, Any>> = mapOf(
        "antenna" to mapOf(
            "hide_watched" to true,
            "max_height" to 720,
            "mini_player_x" to 0.25f,
            "sb_categories" to setOf("sponsor", "selfpromo"),
            "channel_sort" to "Categories",
        ),
        "subscriptions" to mapOf("channels" to """[{"url":"a"},{"url":"b"}]"""),
        "watch_later" to mapOf("videos" to "[{}]"),
        "for_you" to mapOf("since" to 1_700_000_000_000L),
        "channel_categories" to mapOf("https://www.youtube.com/channel/UCx" to "Science & Technology"),
    )

    private fun backup(
        manifest: JSONObject = Backup.manifest("1.2.3", NOW),
        settings: JSONObject = Backup.encodePrefs(prefs),
        files: Map<String, ByteArray> = this.files,
    ): ByteArray = ByteArrayOutputStream().also { Backup.writeZip(it, manifest, settings, files) }.toByteArray()

    private fun zipOf(vararg parts: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            parts.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun read(bytes: ByteArray, maxPart: Long = Long.MAX_VALUE, maxTotal: Long = Long.MAX_VALUE) =
        Backup.read(ByteArrayInputStream(bytes), maxPart, maxTotal)

    private fun assertRefused(why: String, read: () -> Unit) {
        assertEquals(why, assertThrows(BackupException::class.java) { read() }.message)
    }

    @Test
    fun `a backup comes back as it was, settings with their types and files byte for byte`() {
        val read = read(backup())
        assertEquals(NOW, read.createdAt)
        assertEquals("1.2.3", read.version)
        assertEquals(prefs, read.prefs)
        assertEquals(files.keys, read.files.keys)
        files.forEach { (name, bytes) -> assertArrayEquals(name, bytes, read.files[name]) }
        // What it has, to ask about before it replaces what's there.
        assertEquals(2, read.subscriptions)
        assertEquals(2, read.watched)
        assertEquals(1, read.watchLater)
    }

    @Test
    fun `only the app's own settings and files are restored`() {
        val settings = Backup.encodePrefs(prefs + ("someone_elses" to mapOf("x" to 1)))
        val bytes = zipOf(
            "backup.json" to Backup.manifest("1.2.3", NOW).toString().toByteArray(),
            "settings.json" to settings.toString().toByteArray(),
            "files/watch_history.json" to files.getValue(Backup.HISTORY),
            "files/../shared_prefs/antenna.xml" to "<map/>".toByteArray(),
            "files/something_new.json" to "{}".toByteArray(),
            "notes.txt" to "hello".toByteArray(),
        )
        val read = read(bytes)
        assertEquals(prefs.keys, read.prefs.keys)
        assertEquals(setOf(Backup.HISTORY), read.files.keys)
    }

    @Test
    fun `a file that isn't a backup, or is someone else's, isn't restored`() {
        assertRefused("This file isn't an Antenna backup.") { read("not a zip at all".toByteArray()) }
        assertRefused("This file isn't an Antenna backup.") { read(zipOf("readme.txt" to "hi".toByteArray())) }
        val other = JSONObject().put("app", "something else").put("format", 1)
        assertRefused("This file isn't an Antenna backup.") { read(backup(manifest = other)) }
    }

    @Test
    fun `a backup from a newer version asks for the app to be updated`() {
        val newer = Backup.manifest("9.0.0", NOW).put("format", 2)
        assertRefused("This backup is from a newer version of Antenna: update the app to restore it.") { read(backup(manifest = newer)) }
    }

    @Test
    fun `a damaged backup isn't restored`() {
        val damaged = "This backup is damaged, so it can't be restored."
        val unknownType = JSONObject().put("antenna", JSONObject().put("k", JSONObject().put("type", "colour").put("value", 1)))
        assertRefused(damaged) { read(backup(settings = unknownType)) }
        // Android throws when it's read as what it should be, at every start.
        assertRefused(damaged) { read(backup(settings = Backup.encodePrefs(prefs + ("subscriptions" to mapOf("channels" to 1))))) }
        assertRefused(damaged) { read(backup(settings = Backup.encodePrefs(prefs + ("antenna" to mapOf("max_height" to 720L))))) }
        assertRefused(damaged) { read(backup(files = files + (Backup.HISTORY to "not a history".toByteArray()))) }
        val noSettings = zipOf("backup.json" to Backup.manifest("1.2.3", NOW).toString().toByteArray())
        assertRefused(damaged) { read(noSettings) }
    }

    @Test
    fun `a backup too big to be one isn't read`() {
        val bytes = backup()
        assertRefused("This backup is too big to restore.") { read(bytes, maxPart = 64) }
        assertRefused("This backup is too big to restore.") { read(bytes, maxTotal = 1_000) }
    }

    @Test
    fun `a backup cut short, wherever that is, isn't restored`() {
        val whole = backup()
        val refused = setOf("This backup is damaged, so it can't be restored.", "This file isn't an Antenna backup.")
        val wrong = (0 until whole.size).mapNotNull { size ->
            val result = runCatching { read(whole.copyOf(size)) }
            val e = result.exceptionOrNull()
            if (e is BackupException && e.message in refused) null
            else "$size of ${whole.size}: ${e ?: "restored, with ${result.getOrThrow().files.keys}"}"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
