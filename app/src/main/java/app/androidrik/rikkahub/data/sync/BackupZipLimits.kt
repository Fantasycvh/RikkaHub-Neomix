package app.androidrik.rikkahub.data.sync

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Uncompressed bytes. Capture one immutable pair before opening an archive. */
internal data class BackupZipLimits(
    val entryBytes: Long = BackupManifest.DEFAULT_ENTRY_BYTES,
    val totalBytes: Long = BackupManifest.DEFAULT_TOTAL_BYTES,
) {
    init {
        require(entryBytes in 1..totalBytes && totalBytes <= MAX_MIB * MIB)
    }

    val entryMiB get() = entryBytes / MIB
    val totalMiB get() = totalBytes / MIB

    // Transporting the ZIP itself needs room for ZIP headers and deflate overhead.
    val archiveBytes get() = totalBytes + 128L * MIB

    fun limitFor(name: String): Long = minOf(entryBytes, when (name) {
        BackupManifest.ZIP_ENTRY -> BackupManifest.MAX_MANIFEST_BYTES
        "settings.json" -> BackupManifest.MAX_SETTINGS_BYTES
        DraftBackup.ZIP_ENTRY -> DraftBackup.MAX_BYTES
        else -> entryBytes
    })

    companion object {
        private const val MIB = 1024L * 1024
        const val MAX_MIB = 65536
        val DEFAULT = BackupZipLimits()
        // Indexing and garbage collection must see older snapshots even after limits are lowered.
        val MAX = BackupZipLimits(MAX_MIB * MIB, MAX_MIB * MIB)

        fun fromMiB(entry: String, total: String): BackupZipLimits? {
            val single = entry.toIntOrNull() ?: return null
            val all = total.toIntOrNull() ?: return null
            if (all !in 1..MAX_MIB || single !in 1..all) return null
            return BackupZipLimits(single * MIB, all * MIB)
        }
    }
}

/** Device policy, outside Settings and all backups. Also available during recovery without Koin. */
internal object BackupZipLimitsStore {
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "backup-zip-limits"))

    @Synchronized
    fun read(context: Context): BackupZipLimits {
        val stored = try {
            file(context).readFully().decodeToString().split(',')
        } catch (_: FileNotFoundException) {
            return BackupZipLimits.DEFAULT
        }
        if (stored.size != 2) return BackupZipLimits.DEFAULT
        return BackupZipLimits.fromMiB(stored[0], stored[1]) ?: BackupZipLimits.DEFAULT
    }

    @Synchronized
    fun save(context: Context, limits: BackupZipLimits) {
        val file = file(context)
        val output = file.startWrite()
        try {
            output.write("${limits.entryMiB},${limits.totalMiB}".encodeToByteArray())
            file.finishWrite(output)
        } catch (failure: Throwable) {
            file.failWrite(output)
            throw failure
        }
        if (read(context) != limits) throw IOException("Could not save backup limits")
    }
}

/** Both regular exports and ZIPs assembled from incremental snapshots enforce the actual writes. */
internal class BackupZipOutputStream(out: OutputStream, private val limits: BackupZipLimits) : ZipOutputStream(out) {
    private val entries = mutableMapOf<BackupManifestSection, Int>()
    private val bytes = mutableMapOf<BackupManifestSection, Long>()
    private var currentSection: BackupManifestSection? = null
    private var name = ""
    private var entryRemaining = 0L
    private var totalRemaining = limits.totalBytes

    fun checkSize(path: String, size: Long) {
        check(size in 0..limits.limitFor(path)) { "Backup entry exceeds the size limit: $path" }
        check(size <= totalRemaining) { "Backup exceeds the total size limit (${limits.totalMiB} MiB)" }
    }

    override fun putNextEntry(entry: ZipEntry) {
        if (entry.size >= 0) checkSize(entry.name, entry.size)
        super.putNextEntry(entry)
        name = entry.name
        entryRemaining = limits.limitFor(name)
        currentSection = classifyBackupEntry(name)
        currentSection?.let { entries.merge(it, 1, Int::plus) }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(len <= entryRemaining) { "Backup entry exceeds the size limit: $name" }
        check(len <= totalRemaining) { "Backup exceeds the total size limit (${limits.totalMiB} MiB)" }
        super.write(b, off, len)
        entryRemaining -= len
        totalRemaining -= len
        currentSection?.let { bytes.merge(it, len.toLong(), Long::plus) }
    }

    fun sectionStats(): Map<BackupManifestSection, BackupSectionStats> =
        entries.mapValues { (section, count) -> BackupSectionStats(count, bytes.getOrDefault(section, 0L)) }
}
