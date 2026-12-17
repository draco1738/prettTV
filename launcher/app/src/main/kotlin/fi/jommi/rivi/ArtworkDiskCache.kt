package fi.jommi.rivi

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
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

    /** Immutable review of just this launcher's published thumbnails. Never walk other caches. */
    class Cleanup private constructor(private val dir: File, private val items: List<Item>) {
        private data class Item(
            val name: String, val bytes: Long, val modified: FileTime, val key: Any?, val fallback: List<Byte>?,
        )

        val bytes = items.sumOf { it.bytes }
        val count get() = items.size

        companion object {
            private fun inspect(file: File): Item? {
                if (!digestName.matches(file.name)) return null
                val path = file.toPath()
                val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (!attrs.isRegularFile || attrs.size() !in 1..IMAGE_LIMIT.toLong()) return null
                // Some filesystems don't expose stable file IDs. Compare contents there.
                val fallback = if (attrs.fileKey() != null) null else {
                    val digest = MessageDigest.getInstance("SHA-256")
                    Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                        val buffer = ByteArray(8192)
                        var remaining = attrs.size()
                        while (remaining > 0) {
                            val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                            if (n <= 0) return null
                            digest.update(buffer, 0, n)
                            remaining -= n
                        }
                        if (input.read() != -1) return null
                    }
                    digest.digest().toList()
                }
                return Item(file.name, attrs.size(), attrs.lastModifiedTime(), attrs.fileKey(), fallback)
            }

            fun review(cacheDir: File): Cleanup? = try {
                val dir = File(cacheDir.canonicalFile, "art")
                when {
                    Files.notExists(dir.toPath(), NOFOLLOW_LINKS) -> Cleanup(dir, emptyList())
                    !Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) || dir.canonicalFile != dir -> null
                    else -> {
                        val items = mutableListOf<Item>()
                        Files.newDirectoryStream(dir.toPath()).use { entries ->
                            for (entry in entries) {
                                if (Thread.currentThread().isInterrupted) return null
                                inspect(entry.toFile())?.let { items += it }
                            }
                        }
                        Cleanup(dir, items)
                    }
                }
            } catch (_: Exception) { null }
        }

        /** Only after confirmation. Skip new or replaced files, temporary writes and links. */
        fun clearConfirmed(): Int {
            var removed = 0
            for (item in items) {
                if (Thread.currentThread().isInterrupted) break
                try {
                    synchronized(sizes) {
                        if (!Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) || dir.canonicalFile != dir) return removed
                        val current = File(dir, item.name)
                        if (inspect(current) == item && Files.deleteIfExists(current.toPath())) {
                            sizes.remove(dir)
                            removed++
                        }
                    }
                } catch (_: Exception) { /* Missing or unreadable files stay out of the success count. */ }
            }
            return removed
        }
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
