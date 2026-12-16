package fi.jommi.rivi

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.WeakHashMap

/** Readers see either a complete previous image or a complete replacement, never a partial write. */
internal class ArtworkDiskCache(private val dir: File) {
    companion object {
        const val IMAGE_LIMIT = 6_000_000
        private const val DISK_LIMIT = 24_000_000L
        private const val TRIM_TARGET = 21_000_000L
        private val digestName = Regex("[0-9a-f]{64}")
        // Serialise only publication and accounting across Home and Discovery, not the file I/O.
        private val sizes = WeakHashMap<File, Long>()
    }

    private fun file(url: String): File {
        val bytes = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val digits = "0123456789abcdef"
        return File(dir, buildString(64) {
            for (b in bytes) {
                append(digits[(b.toInt() and 0xff) ushr 4])
                append(digits[b.toInt() and 15])
            }
        })
    }

    fun read(url: String): ByteArray? = try {
        val cached = file(url)
        // Opening and replacing must be mutually exclusive on Windows. Once open, the
        // descriptor represents one complete version and the potentially long read is free.
        val input = synchronized(sizes) {
            if (cached.length() in 1..IMAGE_LIMIT.toLong()) cached.inputStream() else null
        }
        input?.use { it.readBytesCapped(IMAGE_LIMIT) }
    } catch (_: Exception) { null }

    fun discard(url: String) {
        val cached = file(url)
        synchronized(sizes) {
            val old = cached.length()
            if (cached.delete()) sizes[dir]?.let { sizes[dir] = (it - old).coerceAtLeast(0L) }
        }
    }

    fun write(url: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > IMAGE_LIMIT) return
        var temporary: File? = null
        try {
            dir.mkdirs()
            val target = file(url)
            val temp = File.createTempFile("art-", ".tmp", dir)
            temporary = temp
            temp.writeBytes(bytes)
            synchronized(sizes) {
                val previous = target.length()
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                val estimate = sizes[dir]?.let { it - previous + bytes.size }
                // Scan on first use and at the high-water mark. Android may clear cache files
                // independently, so remeasure before evicting and leave room for later writes.
                if (estimate == null || estimate > DISK_LIMIT || estimate < 0L) {
                    sizes.remove(dir)
                    val files = dir.listFiles { _, name -> digestName.matches(name) } ?: return
                    var total = files.sumOf { it.length() }
                    if (total > DISK_LIMIT) {
                        for (old in files.sortedBy { it.lastModified() }) {
                            if (total <= TRIM_TARGET) break
                            if (old == target) continue
                            val size = old.length()
                            if (old.delete()) total -= size
                        }
                    }
                    sizes[dir] = total
                } else sizes[dir] = estimate
            }
        } catch (_: Exception) { /* A cache failure must not discard successfully downloaded artwork. */ }
        finally { temporary?.delete() }
    }
}
