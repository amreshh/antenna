package com.antenna.data

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * What's in this file, or null when there's no such file. One that's there but can't be read is
 * an IOException, and not to be taken for a missing one: what's in it may read fine later. (Java
 * says "file not found" for every way a file can fail to open, too many open files among them.)
 */
@Throws(IOException::class)
internal fun File.readOrNull(): ByteArray? = try {
    readBytes()
} catch (e: FileNotFoundException) {
    if (exists()) throw IOException("Couldn't open $name", e) else null
}

/** Writes this file, and has it on the disk when it returns. */
@Throws(IOException::class)
internal fun File.writeSynced(bytes: ByteArray) = FileOutputStream(this).use {
    it.write(bytes)
    it.fd.sync()
}

/** Puts this file in [target]'s place, in one go. Takes no room on the disk. */
@Throws(IOException::class)
internal fun File.moveOver(target: File) {
    Files.move(toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}

/**
 * Replaces what's in this file: written next to it, onto the disk, and then put in its place,
 * so it's never half-written, nor empty after a power cut. When that fails it's as it was.
 */
@Throws(IOException::class)
internal fun File.replaceWith(bytes: ByteArray) {
    val next = File("$path.new")
    try {
        next.writeSynced(bytes)
        next.moveOver(this)
    } catch (e: IOException) {
        next.delete()
        throw e
    }
}

/**
 * Adds [line] at the end of this file of lines. After one that was cut short (a crash, a full
 * disk) it starts a new line, so that only that one is lost.
 */
@Throws(IOException::class)
internal fun File.appendLine(line: String) = RandomAccessFile(this, "rw").use { f ->
    val end = f.length()
    val cutShort = end > 0 && run {
        f.seek(end - 1)
        f.read() != '\n'.code
    }
    f.seek(end)
    f.write(((if (cutShort) "\n" else "") + line + "\n").toByteArray())
}
