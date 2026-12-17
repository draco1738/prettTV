package fi.jommi.rivi

import fi.jommi.rivi.SmartCleanupPolicy.App
import fi.jommi.rivi.SmartCleanupPolicy.DAY
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class SmartCleanupPolicyTest {
    @get:Rule val temporary = TemporaryFolder()
    private val now = DAY * 100

    @Test fun invalidMeasurementsNeverBecomeLowSpaceWarnings() {
        assertNull(SmartCleanupPolicy.space(0, 0))
        assertNull(SmartCleanupPolicy.space(-1, 200))
        assertNull(SmartCleanupPolicy.space(201, 200))
        assertTrue(SmartCleanupPolicy.space(0, 4_000_000_000L)!!.low)
        assertTrue(SmartCleanupPolicy.space(900_000_000L, 4_000_000_000L)!!.low)
        assertTrue(SmartCleanupPolicy.space(1_100_000_000L, 20_000_000_000L)!!.low)
        assertFalse(SmartCleanupPolicy.space(1_000_000_000L, 10_000_000_000L)!!.low)
    }

    @Test fun omissionsAndOldInstallationsAreNeverEvidenceOfDisuse() {
        assertNull(SmartCleanupPolicy.usage(now, DAY, null, null))
        assertNull(SmartCleanupPolicy.usage(now, DAY, 0, now + 1))
        assertNull(SmartCleanupPolicy.usage(now, now - DAY, now - DAY * 60, now - DAY * 30))
        assertNull(SmartCleanupPolicy.usage(now, 0, now, now))
    }

    @Test fun newerLaunchWinsAndItsSourceIsVisible() {
        assertEquals(SmartCleanupPolicy.Usage(1, false), SmartCleanupPolicy.usage(now, DAY, now - DAY, DAY))
        assertEquals(SmartCleanupPolicy.Usage(2, true), SmartCleanupPolicy.usage(now, DAY, DAY, now - 2 * DAY))
        assertEquals(SmartCleanupPolicy.Usage(30, true), SmartCleanupPolicy.usage(now, DAY, null, now - 30 * DAY))
        assertEquals(SmartCleanupPolicy.Usage(0, false), SmartCleanupPolicy.usage(now, DAY, now, now))
    }

    @Test fun orderPutsLargeCachesAndThenOldKnownLaunchesFirst() {
        fun app(name: String, days: Long?, bytes: Long?) = App(name, name, 10001, DAY,
            days?.let { SmartCleanupPolicy.Usage(it, false) }, bytes)
        val list = listOf(app("A", null, null), app("B", 29, 99_999_999), app("C", 30, null),
            app("D", 60, null), app("E", null, 100_000_000), app("F", 1, 101_000_000))
        assertEquals(listOf("F", "E", "D", "C", "A", "B"), list.sortedWith(SmartCleanupPolicy.order).map { it.label })
        assertFalse(list.first().large)
        assertFalse(list.first().stale)
    }

    @Test fun reviewDoesNotMutateAndConfirmationOnlyRemovesReviewedImages() {
        val root = temporary.newFolder()
        val art = File(root, "art")
        assertEquals(0, ArtworkDiskCache.Cleanup.review(root)!!.count)
        assertFalse(art.exists())
        val cache = ArtworkDiskCache(art)
        cache.write("first", byteArrayOf(1, 2))
        cache.write("second", byteArrayOf(3, 4, 5))
        val siblings = listOf(File(root, "settings"), File(art, "art-tmp.tmp"), File(art, "x".repeat(64)),
            File(art, "A".repeat(64)), File(art, "saved.json"))
        siblings.forEach { it.writeText("keep") }
        val nested = File(art, "0".repeat(64)).apply { mkdir() }.resolve("inner").apply { writeText("keep") }
        val review = ArtworkDiskCache.Cleanup.review(root)!!
        assertEquals(2, review.count)
        assertEquals(5L, review.bytes)
        assertArrayEquals(byteArrayOf(1, 2), cache.read("first"))
        cache.write("second", byteArrayOf(0, 0, 0))
        cache.write("third", byteArrayOf(9))
        assertEquals(1, review.clearConfirmed())
        assertEquals(0, review.clearConfirmed())
        assertNull(cache.read("first"))
        assertArrayEquals(byteArrayOf(0, 0, 0), cache.read("second"))
        assertArrayEquals(byteArrayOf(9), cache.read("third"))
        (siblings + nested).forEach { assertEquals("keep", it.readText()) }
    }

    @Test fun missingReviewedFileIsSkippedAndAFileInPlaceOfArtIsUnavailable() {
        val root = temporary.newFolder()
        val art = File(root, "art")
        val cache = ArtworkDiskCache(art)
        cache.write("old", byteArrayOf(1))
        val review = ArtworkDiskCache.Cleanup.review(root)!!
        cache.discard("old")
        assertEquals(0, review.clearConfirmed())
        assertTrue(art.delete())
        art.writeText("keep")
        assertNull(ArtworkDiskCache.Cleanup.review(root))
        assertEquals("keep", art.readText())
    }

    @Test fun neitherLinkedDirectoryNorLinkedFileCanBeCleared() {
        val root = temporary.newFolder()
        val other = temporary.newFolder()
        val target = File(other, "1".repeat(64)).apply { writeText("keep") }
        val dir = File(root, "art")
        try {
            Files.createSymbolicLink(dir.toPath(), other.toPath())
        } catch (failure: Exception) { assumeNoException("Symbolic links unavailable", failure) }
        try { assertNull(ArtworkDiskCache.Cleanup.review(root)) } finally { Files.deleteIfExists(dir.toPath()) }
        dir.mkdir()
        val link = Files.createSymbolicLink(File(dir, "2".repeat(64)).toPath(), target.toPath())
        try { assertEquals(0, ArtworkDiskCache.Cleanup.review(root)!!.count) } finally { Files.deleteIfExists(link) }
        assertEquals("keep", target.readText())
    }
}
