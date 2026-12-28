package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import app.androidrik.rikkahub.utils.JsonInstant
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestoreZipTest {
    @get:Rule val dir = TemporaryFolder()

    private fun archive() = dir.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            for (name in listOf("settings.json", "upload/item")) {
                out.putNextEntry(ZipEntry(name))
                out.write("12345678".toByteArray())
                out.closeEntry()
            }
        }
    }

    @Test fun rejectedUnknownOverflowAndExcessiveDeclaredTotals() {
        for (sizes in listOf(sequenceOf(-1L), sequenceOf(Long.MAX_VALUE, 1L))) {
            assertThrows(IllegalStateException::class.java) { BackupSpaceCheck.checkedTotal(sizes) }
        }
        ZipFile(archive()).use { zip ->
            assertThrows(IllegalStateException::class.java) { RestoreZip(zip, BackupZipLimits(15, 15)) }
        }
    }

    @Test fun repeatedPassesShareOneBudgetAndRejectBeforeWritingMore() {
        ZipFile(archive()).use { zip ->
            val reader = RestoreZip(zip, BackupZipLimits(16, 16))
            assertEquals(8, reader.bytes(reader.entries.first()).size)
            val output = ByteArrayOutputStream()
            reader.read(reader.entries.last()) { it.copyTo(output) }
            assertThrows(IllegalStateException::class.java) {
                reader.read(reader.entries.last()) { it.copyTo(output) }
            }
            assertEquals(8, output.size())
        }
    }

    @Test fun understatedCentralDirectoryCannotExpandPastAllowance() {
        val file = archive()
        val bytes = file.readBytes()
        val central = (0..bytes.size - 4).last { offset ->
            bytes[offset] == 80.toByte() && bytes[offset + 1] == 75.toByte() &&
                bytes[offset + 2] == 1.toByte() && bytes[offset + 3] == 2.toByte()
        }
        bytes[central + 24] = 2
        file.writeBytes(bytes)
        ZipFile(file).use { zip ->
            val reader = RestoreZip(zip, BackupZipLimits(10, 10))
            assertEquals(10L, reader.declaredBytes)
            val output = ByteArrayOutputStream()
            assertThrows(IllegalStateException::class.java) {
                reader.entries.forEach { entry -> reader.read(entry) { it.copyTo(output) } }
            }
            assertTrue(output.size() in 8..10)
        }
    }

    @Test fun corruptOrFutureSandboxRowsNeverCarryCredentials() {
        val valid = """{"service":"E2B","apiUrl":"a","domain":"d","template":"t","workspaceDir":"w","publicAccess":true,"encryptedApiKey":"secret"}"""
        val clean = checkNotNull(sanitizedSandboxConfig(valid))
        assertFalse(clean.contains("secret"))
        val decoded = JsonInstant.decodeFromString<SandboxWorkspaceSettings>(clean)
        assertFalse(decoded.publicAccess)
        assertTrue(decoded.autoPause)
        assertNull(decoded.encryptedApiKey)
        assertNull(sanitizedSandboxConfig(valid.replace("E2B", "FUTURE")))
        assertNull(sanitizedSandboxConfig(valid.replaceFirst("{", "{\"provider\":\"FUTURE\",")))
        assertNull(sanitizedSandboxConfig("{broken"))
    }
}
