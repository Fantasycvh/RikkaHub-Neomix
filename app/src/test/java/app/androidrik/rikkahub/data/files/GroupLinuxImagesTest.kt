package app.androidrik.rikkahub.data.files

import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GroupLinuxImagesTest {
    @get:Rule val temporary = TemporaryFolder()
    private val payload = LinuxImageManifest.REQUIRED_FILES.associateWith { "fixture:$it".toByteArray() }
    private val manifest = LinuxImageManifest(1, "fixture-v1", "Linux fixture", "6.12", "3.12", "v86-0.5.494", 256,
        payload.map { (name, bytes) -> LinuxImageFile(name, bytes.size.toLong(), GroupLinuxImageStore.sha256(bytes)) })
    private val raw = Json.encodeToString(manifest).toByteArray()
    private val entry = LinuxImageCatalogEntry(GroupLinuxImageStore.sha256(raw), manifest)
    private val root get() = File(temporary.root, "images")
    private fun store() = GroupLinuxImageStore(root, listOf(entry))
    private fun archive(files: Map<String, ByteArray> = payload, manifestBytes: ByteArray = raw): ByteArray =
        ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip ->
            (mapOf("manifest.json" to manifestBytes) + files).forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(value); zip.closeEntry()
            }
        } }.toByteArray()

    @Test fun installVerifyReopenAndRemove() = runBlocking {
        val store = store()
        assertEquals(LinuxImageStatus.MISSING, store.states().single().status)
        assertEquals(entry, store.install(archive().inputStream()))
        assertEquals(LinuxImageStatus.READY, store().states().single().status)
        store.withInstalled(entry.fingerprint) { image ->
            assertArrayEquals(payload.getValue("v86.wasm"), image.read("v86.wasm"))
            assertTrue(runCatching { image.read("../private") }.isFailure)
        }
        store.remove(entry.fingerprint)
        assertEquals(LinuxImageStatus.MISSING, store.states().single().status)
    }

    @Test fun untrustedManifestAndArchivePathsCannotInstall() = runBlocking {
        val store = store()
        val variants = listOf(
            archive(manifestBytes = raw + ' '.code.toByte()),
            archive(files = payload + ("../private" to byteArrayOf(1))),
            archive(files = payload + ("/absolute" to byteArrayOf(1))),
            archive(files = payload + ("unexpected.js" to byteArrayOf(1))),
            archive(files = payload - "v86.wasm"),
            archive(files = payload + ("v86.wasm" to byteArrayOf(1))),
            archive(files = payload + ("v86.wasm" to ByteArray(1024 * 1024))),
        )
        for (bytes in variants) {
            assertTrue(runCatching { store.install(bytes.inputStream()) }.isFailure)
            assertEquals(LinuxImageStatus.MISSING, store.states().single().status)
            assertTrue(root.list().orEmpty().isEmpty())
        }
    }

    @Test fun failedReimportPreservesInstalledImageAndCorruptionCanBeRepaired() = runBlocking {
        val store = store()
        store.install(archive().inputStream())
        assertTrue(runCatching { store.install(archive(payload - "v86.wasm").inputStream()) }.isFailure)
        assertEquals(LinuxImageStatus.READY, store.states().single().status)
        File(root, entry.fingerprint + "/v86.wasm").writeText("changed")
        assertEquals(LinuxImageStatus.CORRUPT, store.states().single().status)
        assertTrue(runCatching { store.withInstalled(entry.fingerprint) {} }.isFailure)
        store.install(archive().inputStream())
        assertEquals(LinuxImageStatus.READY, store.states().single().status)
    }

    @Test fun activeLeasePreventsRemovalAndCancellationReleasesIt() = runBlocking {
        val store = store()
        store.install(archive().inputStream())
        val started = CompletableDeferred<Unit>()
        val job = launch {
            store.withInstalled(entry.fingerprint) { started.complete(Unit); awaitCancellation() }
        }
        started.await()
        assertTrue(runCatching { store.remove(entry.fingerprint) }.isFailure)
        job.cancelAndJoin()
        assertEquals(0, store.states().single().activeUses)
        store.remove(entry.fingerprint)
    }

    @Test fun interruptedImportCleansStagingAndClosesInput() = runBlocking {
        val parent = currentCoroutineContext()[Job]!!
        val job = Job(parent)
        var closed = false
        val bytes = archive()
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val count = super.read(b, off, minOf(len, 16))
                if (pos > bytes.size / 2) job.cancel()
                return count
            }
            override fun close() { closed = true; super.close() }
        }
        assertTrue(runCatching { withContext(job) { store().install(input) } }.isFailure)
        assertTrue(closed)
        assertTrue(root.list().orEmpty().isEmpty())
    }

    @Test fun immutableVersionHasNoImplicitFallbackAndUnknownFilesInvalidateIt() = runBlocking {
        val store = store()
        store.install(archive().inputStream())
        assertTrue(runCatching { store.withInstalled("0".repeat(64)) {} }.isFailure)
        File(root, entry.fingerprint + "/unexpected").writeText("not in manifest")
        assertEquals(LinuxImageStatus.CORRUPT, store.states().single().status)
        store.install(archive().inputStream())
        assertEquals(LinuxImageStatus.READY, store.states().single().status)
    }
}
