package app.androidrik.rikkahub.data.sync

import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** One budget per open archive, shared by metadata, database and file extraction. */
internal class RestoreZip(
    private val zip: ZipFile,
    private val totalLimit: Long = BackupManifest.MAX_TOTAL_BYTES,
    private val onBytes: (Long, Long) -> Unit = { _, _ -> },
) {
    val entries = zip.entries().asSequence().toList()
    val declaredBytes = BackupSpaceCheck.checkedTotal(entries.asSequence().map { it.size })
    private var consumed = 0L

    init {
        check(declaredBytes <= totalLimit) { "Backup exceeds the total restore limit" }
        val names = HashSet<String>()
        for (entry in entries) {
            check(names.add(entry.name)) { "Duplicate backup entry: ${entry.name}" }
            check(entry.size <= limit(entry)) { "Backup entry exceeds the restore limit: ${entry.name}" }
        }
    }

    fun sectionBytes(): Map<BackupManifestSection, Long> {
        val sizes = mutableMapOf<BackupManifestSection, Long>()
        entries.forEach { entry -> classifyBackupEntry(entry.name)?.let { sizes.merge(it, entry.size, Long::plus) } }
        return sizes
    }

    // Bound materialized JSON separately from streamed files.
    private fun limit(entry: ZipEntry): Long = when (entry.name) {
        BackupManifest.ZIP_ENTRY -> BackupManifest.MAX_MANIFEST_BYTES
        "settings.json" -> BackupManifest.MAX_SETTINGS_BYTES
        DraftBackup.ZIP_ENTRY -> DraftBackup.MAX_BYTES
        else -> BackupManifest.MAX_ENTRY_BYTES
    }

    fun bytes(entry: ZipEntry): ByteArray {
        require(entry.name == BackupManifest.ZIP_ENTRY || entry.name == "settings.json")
        return read(entry) { it.readBytes() }
    }

    // ZipFile lets us skip unselected entries without inflating them. Unlike ZipInputStream
    // it does not guarantee CRC verification, so check both CRC and size before publication.
    fun <T> read(entry: ZipEntry, block: (InputStream) -> T): T = zip.getInputStream(entry).use { input ->
        val crc = CRC32()
        var size = 0L
        val bounded = object : InputStream() {
            private val single = ByteArray(1)

            override fun read(): Int = if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 255

            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                val remaining = minOf(entry.size - size, totalLimit - consumed)
                val count = input.read(buffer, off, minOf(len.toLong(), remaining + 1).toInt())
                if (count > 0) {
                    check(count <= remaining) { "Backup entry exceeds declared size or restore limit: ${entry.name}" }
                    size += count
                    consumed += count
                    crc.update(buffer, off, count)
                    onBytes(consumed, declaredBytes)
                }
                return count
            }
        }
        val result = block(bounded)
        check(bounded.read() == -1 && size == entry.size && crc.value == entry.crc) {
            "Backup entry size or CRC mismatch: ${entry.name}"
        }
        result
    }
}
