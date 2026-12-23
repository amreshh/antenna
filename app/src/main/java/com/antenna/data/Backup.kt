package com.antenna.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Why a file can't be restored, for people. */
class BackupException(message: String) : Exception(message)

/**
 * Everything the app keeps about you in one file, to keep somewhere safe or to take to another
 * phone ([make]), and back from it ([read], [stage], then [applyStaged] as the app starts
 * again). The file is a ZIP of:
 *  - backup.json: that it's Antenna's, its format, the app's version and when it was made;
 *  - settings.json: the app's SharedPreferences ([PREFS]): subscriptions, Watch later, For
 *    you's feedback, the categories channels were moved to, the uploads seen and the
 *    settings, each value with its type;
 *  - files/…: the watch history and its up next lists, the watch log (what the Analytics tab
 *    counts: every stretch watched, when, and where it was opened from), the stretch playing
 *    now, and For you's record of what it showed ([FILES]).
 * Caches aren't in it (the feed, thumbnails, YouTube's answers): they fill again by themselves.
 */
object Backup {

    const val MIME = "application/zip"

    /** That a backup is Antenna's, and its format: a newer one than [FORMAT] can't be read. */
    private const val APP = "antenna"
    private const val FORMAT = 1

    private const val MANIFEST = "backup.json"
    private const val SETTINGS = "settings.json"
    private const val FILES_DIR = "files/"

    /** The SharedPreferences backed up: all of the app's but its caches. */
    internal val PREFS = listOf("antenna", "subscriptions", "watch_later", "for_you", "seen_uploads", ChannelCategories.PREFS)

    /**
     * The type each setting is read as, by SharedPreferences and key: Android throws when it's
     * another, which would end the app at every start. The rest are read whatever their type
     * (channels' categories and uploads seen, by channel), or not at all. A new setting goes here too.
     */
    private val TYPES = mapOf(
        "antenna" to mapOf(
            Prefs.KEY_CATEGORIES to "strings",
            Prefs.KEY_FOLDED_CATEGORIES to "strings",
            Prefs.KEY_MAX_HEIGHT to "int",
            Prefs.KEY_MAX_HEIGHT_METERED to "int",
            Prefs.KEY_REPORT_SKIPS to "boolean",
            Prefs.KEY_HIDE_WATCHED to "boolean",
            Prefs.KEY_CHANNEL_SORT to "string",
            Prefs.KEY_ANALYTICS_SECTION to "string",
            Prefs.KEY_MINI_X to "float",
            Prefs.KEY_MINI_Y to "float",
            Prefs.KEY_MINI_WIDTH to "float",
        ),
        "subscriptions" to mapOf(SubscriptionStore.KEY to "string"),
        "watch_later" to mapOf(WatchLaterStore.KEY to "string"),
        "for_you" to mapOf(ForYouFeedbackStore.KEY_VIDEOS to "string", ForYouFeedbackStore.KEY_CHANNELS to "string"),
    )

    internal const val HISTORY = "watch_history.json"
    internal const val RELATED = "watch_related.json"
    internal const val LOG = "watch_log.jsonl"
    internal const val PLAYING = "watch_span.json"
    internal const val SHOWN = "for_you_shown.json"

    /** The files backed up, in the app's files. */
    internal val FILES = listOf(HISTORY, RELATED, LOG, PLAYING, SHOWN)

    /** The most read of one part of a backup, and of all of it: far more than the app keeps. */
    private const val MAX_PART = 64L shl 20
    private const val MAX_TOTAL = 256L shl 20

    /** Where a backup to restore waits for the app to start again, in its files. */
    private const val STAGED = "restore"

    /** In it once it's whole: the names of the files the backup has. */
    private const val READY = "ready"

    private const val TAG = "Backup"
    private const val NOT_A_BACKUP = "This file isn't an Antenna backup."
    private const val DAMAGED = "This backup is damaged, so it can't be restored."
    private const val TOO_BIG = "This backup is too big to restore."
    private const val NEWER = "This backup is from a newer version of Antenna: update the app to restore it."

    /** A name for a backup made on [day]: "antenna-backup-2026-12-16.zip". */
    fun fileName(day: LocalDate = LocalDate.now()): String = "antenna-backup-$day.zip"

    /**
     * A backup of everything, whole: only then is the file it goes to opened, which empties one
     * that's there (an older backup, say). An IOException when it can't be made. The history,
     * the watch log and what For you showed come from the stores as they are now, changes not
     * yet saved included.
     */
    suspend fun make(context: Context, now: Long = System.currentTimeMillis()): ByteArray {
        val history = WatchHistoryStore.get(context)
        val log = WatchLogStore.get(context)
        history.awaitLoaded()
        log.awaitLoaded()
        // Not a backup without them, taken for all there is.
        if (!history.isRead) throw IOException("the watch history can't be read")
        if (!log.isRead) throw IOException("the watch log can't be read")
        val entries = history.entries.value
        val files = linkedMapOf(
            HISTORY to encodeHistory(entries).toByteArray(),
            RELATED to encodeRelated(entries).toByteArray(),
            LOG to log.spans.value.joinToString("") { it.toJson() + "\n" }.toByteArray(),
            SHOWN to ShownInForYou.get(context).saved().toByteArray(),
        )
        // The stretch playing now, as far as it's got: it goes into the log when the app restored to starts.
        runCatching { File(context.filesDir, PLAYING).takeIf { it.isFile }?.readBytes() }.getOrNull()?.let { files[PLAYING] = it }
        val prefs = PREFS.associateWith { context.getSharedPreferences(it, Context.MODE_PRIVATE).all }
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        return ByteArrayOutputStream().also { writeZip(it, manifest(version, now), encodePrefs(prefs), files) }.toByteArray()
    }

    internal fun manifest(version: String, now: Long): JSONObject =
        JSONObject().put("app", APP).put("format", FORMAT).put("version", version).put("created", now)

    internal fun writeZip(out: OutputStream, manifest: JSONObject, settings: JSONObject, files: Map<String, ByteArray>) {
        ZipOutputStream(out.buffered()).use { zip ->
            fun part(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            part(MANIFEST, manifest.toString(2).toByteArray())
            part(SETTINGS, settings.toString().toByteArray())
            files.forEach { (name, bytes) -> part(FILES_DIR + name, bytes) }
        }
    }

    /** A backup read and checked: what [stage] restores, and what's in it, to ask about first. */
    class Contents internal constructor(
        /** When it was made (epoch millis; 0 if it doesn't say). */
        val createdAt: Long,
        /** The version of the app that made it. */
        val version: String,
        internal val prefs: Map<String, Map<String, Any>>,
        internal val files: Map<String, ByteArray>,
        val subscriptions: Int,
        /** Videos in its watch history. */
        val watched: Int,
        val watchLater: Int,
    )

    /**
     * Reads the backup in [input] and checks it's one this app can restore: Antenna's, not
     * from a newer version, whole, and not too big. A part it doesn't know (from a newer
     * version, say) is left out. Throws [BackupException], saying why, when it can't be restored.
     */
    fun read(input: InputStream, maxPart: Long = MAX_PART, maxTotal: Long = MAX_TOTAL): Contents {
        var manifest: JSONObject? = null
        var settings: JSONObject? = null
        val files = HashMap<String, ByteArray>()
        try {
            var total = 0L
            val whole = ZipEnd(input)
            ZipInputStream(whole.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    val file = name.removePrefix(FILES_DIR).takeIf { name.startsWith(FILES_DIR) && it in FILES }
                    if (entry.isDirectory || (name != MANIFEST && name != SETTINGS && file == null)) continue
                    val bytes = zip.readAtMost(maxPart) ?: throw BackupException(TOO_BIG)
                    total += bytes.size
                    if (total > maxTotal) throw BackupException(TOO_BIG)
                    when {
                        name == MANIFEST -> manifest = JSONObject(String(bytes))
                        name == SETTINGS -> settings = JSONObject(String(bytes))
                        files.put(file!!, bytes) != null -> throw BackupException(DAMAGED) // twice
                    }
                }
                // Cut short between two parts, it reads as if the rest had never been in it:
                // restoring it would delete that.
                if (manifest != null && !whole.isReached()) throw BackupException(DAMAGED)
            }
        } catch (e: ZipException) {
            throw BackupException(if (manifest == null) NOT_A_BACKUP else DAMAGED)
        } catch (e: EOFException) { // cut short within a part
            throw BackupException(if (manifest == null) NOT_A_BACKUP else DAMAGED)
        } catch (e: JSONException) {
            throw BackupException(if (manifest == null) NOT_A_BACKUP else DAMAGED)
        }
        val m = manifest?.takeIf { it.optString("app") == APP } ?: throw BackupException(NOT_A_BACKUP)
        val format = m.optInt("format")
        if (format > FORMAT) throw BackupException(NEWER)
        if (format < 1) throw BackupException(NOT_A_BACKUP)
        val prefs = decodePrefs(settings ?: throw BackupException(DAMAGED))
        // A history that isn't one would be set aside as the app starts, and the history start empty.
        val watched = files[HISTORY]?.let { h ->
            try {
                decodeHistory(String(h), files[RELATED]?.let(::String)).entries.size
            } catch (e: Exception) {
                throw BackupException(DAMAGED)
            }
        } ?: 0
        fun listLength(prefsName: String, key: String) =
            (prefs[prefsName]?.get(key) as? String)?.let { runCatching { JSONArray(it).length() }.getOrNull() } ?: 0
        return Contents(
            createdAt = m.optLong("created"),
            version = m.optString("version"),
            prefs = prefs,
            files = files,
            subscriptions = listLength("subscriptions", "channels"),
            watched = watched,
            watchLater = listLength("watch_later", "videos"),
        )
    }

    /** [input], and whether it ends as a whole ZIP does: with its end record, the last thing written to it. */
    private class ZipEnd(input: InputStream) : FilterInputStream(input) {

        /** The last bytes read: as many as the end record has. */
        private var last = ByteArray(0)

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                val all = last + b.copyOfRange(off + maxOf(0, n - SIZE), off + n)
                last = all.copyOfRange(maxOf(0, all.size - SIZE), all.size)
            }
            return n
        }

        /** Reads what's left, and tells whether it ends with the record. */
        fun isReached(): Boolean {
            val rest = ByteArray(8 * 1024)
            while (read(rest, 0, rest.size) >= 0) { /* only its end matters */ }
            return last.size == SIZE && SIGNATURE.indices.all { last[it] == SIGNATURE[it] }
        }

        private companion object {
            const val SIZE = 22
            val SIGNATURE = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 5, 6)
        }
    }

    /** The rest of this part, or null when it's over [max] bytes. */
    private fun InputStream.readAtMost(max: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** SharedPreferences (name → key → value, as Android has them) as JSON: each value with its type. */
    internal fun encodePrefs(prefs: Map<String, Map<String, *>>): JSONObject = JSONObject().apply {
        prefs.forEach { (name, values) ->
            val json = JSONObject()
            values.forEach { (key, value) ->
                val (type, v) = when (value) {
                    is Boolean -> "boolean" to value
                    is Int -> "int" to value
                    is Long -> "long" to value
                    is Float -> "float" to value.toDouble()
                    is String -> "string" to value
                    is Set<*> -> "strings" to JSONArray(value.filterIsInstance<String>())
                    else -> return@forEach
                }
                json.put(key, JSONObject().put("type", type).put("value", v))
            }
            put(name, json)
        }
    }

    /**
     * What [encodePrefs] wrote, for the SharedPreferences backed up ([PREFS]); any other is left
     * out. Throws [BackupException] when a setting isn't of the type the app reads it as ([TYPES]).
     */
    internal fun decodePrefs(json: JSONObject): Map<String, Map<String, Any>> = try {
        PREFS.filter(json::has).associateWith { name ->
            val values = json.getJSONObject(name)
            values.keys().asSequence().toList().associateWith { key ->
                val o = values.getJSONObject(key)
                val type = o.getString("type")
                if (type != (TYPES[name]?.get(key) ?: type)) throw BackupException(DAMAGED)
                when (type) {
                    "boolean" -> o.getBoolean("value")
                    "int" -> o.getInt("value")
                    "long" -> o.getLong("value")
                    "float" -> o.getDouble("value").toFloat()
                    "string" -> o.getString("value")
                    "strings" -> o.getJSONArray("value").let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } }
                    else -> throw BackupException(DAMAGED)
                }
            }
        }
    } catch (e: JSONException) {
        throw BackupException(DAMAGED)
    }

    /**
     * Puts [backup] aside, to restore as the app starts again ([applyStaged]), before anything
     * reads what it replaces: start it again after this.
     */
    fun stage(context: Context, backup: Contents) {
        stage(File(context.filesDir, STAGED), backup)
    }

    internal fun stage(dir: File, backup: Contents) {
        drop(dir)
        try {
            val files = File(dir, FILES_DIR)
            if (!files.mkdirs()) throw IOException("Couldn't make ${files.path}")
            backup.files.forEach { (name, bytes) -> File(files, name).writeSynced(bytes) }
            File(dir, SETTINGS).writeSynced(encodePrefs(backup.prefs).toString().toByteArray())
            File(dir, READY).writeSynced(backup.files.keys.joinToString("\n").toByteArray()) // last: what's put aside is whole
        } catch (e: IOException) {
            drop(dir) // no room for it, say: not to take up what there is
            throw e
        }
    }

    /** Deletes what's put aside, [READY] first: cut short, what's left isn't taken for whole. */
    private fun drop(dir: File) {
        File(dir, READY).delete()
        dir.deleteRecursively()
    }

    /**
     * Restores the backup put aside by [stage], if there is one: called first as the app
     * starts, before anything reads what it replaces. What the backup has takes the place of
     * what's there, and what it doesn't have goes: it wasn't there when it was made. The
     * feed's cache goes too, made from the subscriptions it replaces. Cut short, or without
     * room to write it, it goes on as the app next starts. Returns what to tell you about it:
     * null when there's nothing to say.
     */
    fun applyStaged(context: Context): String? {
        val restored = restore(File(context.filesDir, STAGED), context.filesDir) { prefs ->
            PREFS.forEach { savePrefs(context, it, prefs[it].orEmpty()) }
            savePrefs(context, "feed_failures", emptyMap())
            File(context.cacheDir, "feed.json").delete()
        }
        return when (restored) {
            null, Restored.WHOLE -> null
            Restored.IN_PART -> "Only part of your backup is restored: this device may be out of space. Antenna tries the rest when it next starts."
            Restored.UNREADABLE -> "Couldn't restore your backup: it can't be read."
        }
    }

    /** How [restore] went. */
    internal enum class Restored {
        WHOLE,

        /** Something couldn't be written: the rest waits for the next try. */
        IN_PART,

        /** What was put aside can't be read, and never will be: it's dropped. */
        UNREADABLE,
    }

    /**
     * Restores what's put aside in [dir], if anything is, to [filesDir] and with [saveSettings],
     * which throws an IOException when it can't. What's done leaves [dir], so trying again does
     * only the rest, and doesn't undo what changed since. The files are moved, which takes no room.
     */
    internal fun restore(dir: File, filesDir: File, saveSettings: (Map<String, Map<String, Any>>) -> Unit): Restored? {
        if (!dir.exists()) return null
        val ready = File(dir, READY)
        if (!ready.isFile) { // put aside only in part
            drop(dir)
            return null
        }
        try {
            val settings = File(dir, SETTINGS)
            settings.readOrNull()?.let {
                saveSettings(decodePrefs(JSONObject(String(it))))
                settings.delete()
            }
            val inBackup = ready.readLines()
            FILES.forEach { name ->
                val staged = File(dir, FILES_DIR + name)
                val target = File(filesDir, name)
                if (staged.isFile) staged.moveOver(target)
                else if (name !in inBackup) target.delete() // else it was moved the last time
            }
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't restore all of the backup", e)
            return Restored.IN_PART
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't restore the backup", e)
            drop(dir)
            return Restored.UNREADABLE
        }
        drop(dir)
        return Restored.WHOLE
    }

    /** Replaces what's in the SharedPreferences [name]: written when it returns, or an IOException. */
    private fun savePrefs(context: Context, name: String, values: Map<String, Any>) {
        val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        values.forEach { (key, value) -> editor.putValue(key, value) }
        // Not KTX's edit(commit = true): it doesn't say when it couldn't be written.
        if (!editor.commit()) throw IOException("Couldn't save the settings in $name")
    }

    private fun SharedPreferences.Editor.putValue(key: String, value: Any) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}
