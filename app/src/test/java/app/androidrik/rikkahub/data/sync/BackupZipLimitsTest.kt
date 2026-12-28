package app.androidrik.rikkahub.data.sync

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupZipLimitsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun defaultsRangesAndOrdering() {
        assertEquals(2L shl 30, BackupZipLimits.DEFAULT.entryBytes)
        assertEquals(8L shl 30, BackupZipLimits.DEFAULT.totalBytes)
        assertEquals(BackupZipLimits.DEFAULT, BackupZipLimits.fromMiB("2048", "8192"))
        assertEquals(BackupZipLimits.MAX, BackupZipLimits.fromMiB("65536", "65536"))
        assertEquals(1L shl 20, BackupZipLimits.fromMiB("1", "1")?.totalBytes)
        for (invalid in listOf("0", "-1", "", "1.2", "65537", "99999999999999999")) {
            assertNull(BackupZipLimits.fromMiB(invalid, "65536"))
            assertNull(BackupZipLimits.fromMiB("1", invalid))
        }
        assertNull(BackupZipLimits.fromMiB("1025", "1024"))
    }

    @Test fun raisingStreamLimitsNeverRaisesMetadataCaps() {
        val limits = checkNotNull(BackupZipLimits.fromMiB("4096", "16384"))
        assertEquals(4L shl 30, limits.limitFor("rikka_hub.db"))
        assertEquals(16L shl 30, limits.totalBytes)
        assertEquals(limits.totalBytes + (128L shl 20), limits.archiveBytes)
        assertEquals(1L shl 20, limits.limitFor("manifest.json"))
        assertEquals(64L shl 20, limits.limitFor("settings.json"))
        assertEquals(32L shl 20, limits.limitFor(DraftBackup.ZIP_ENTRY))
        assertEquals(2L, BackupZipLimits(2, 10).limitFor("settings.json"))
    }

    @Test fun actualWritesAndReadsUseSameInclusiveUncompressedBudget() {
        val archive = temp.newFile()
        val exact = BackupZipLimits(4096, 8192)
        BackupZipOutputStream(archive.outputStream(), exact).use { out ->
            for (name in listOf("upload/a", "upload/b")) {
                out.putNextEntry(ZipEntry(name))
                out.write(ByteArray(4095))
                out.write(0)
                out.closeEntry()
            }
            assertEquals(BackupSectionStats(2, 8192), out.sectionStats()[BackupManifestSection.FILES])
        }
        assertTrue(archive.length() < 4096)
        ZipFile(archive).use { zip ->
            val reader = RestoreZip(zip, exact)
            reader.entries.forEach { entry -> assertEquals(4096, reader.read(entry) { it.readBytes().size }) }
            assertThrows(IllegalStateException::class.java) { RestoreZip(zip, BackupZipLimits(4095, 8192)) }
            assertThrows(IllegalStateException::class.java) { RestoreZip(zip, BackupZipLimits(4096, 8191)) }
        }
    }

    @Test fun failsBeforeWritingFirstExcessByteIncludingManifest() {
        BackupZipOutputStream(ByteArrayOutputStream(), BackupZipLimits(4, 6)).use { out ->
            out.putNextEntry(ZipEntry("upload/a"))
            out.write(ByteArray(4))
            assertThrows(IllegalStateException::class.java) { out.write(1) }
            out.closeEntry()
            out.putNextEntry(ZipEntry("manifest.json"))
            out.write(ByteArray(2))
            assertThrows(IllegalStateException::class.java) { out.write(ByteArray(1)) }
            out.closeEntry()
        }
    }
}
