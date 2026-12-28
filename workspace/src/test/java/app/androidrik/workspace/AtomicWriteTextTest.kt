package app.androidrik.workspace

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicWriteTextTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun shell(): String {
        val candidates = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe")
        return candidates.firstOrNull { File(it).isFile } ?: error("A POSIX shell is required")
    }

    private fun run(command: String, input: String): Int {
        // Windows bash's -c argument goes through a second, incompatible quoting layer.
        val script = temporaryFolder.newFile().apply { writeText(command) }
        // Failure cases deliberately exit without reading. A pipe may close before the
        // Windows host flushes it, hiding the exit code and skipping the file assertions.
        val stdin = temporaryFolder.newFile().apply { writeText(input) }
        val process = ProcessBuilder(shell(), script.path.replace('\\', '/'))
            .redirectInput(stdin).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(10, TimeUnit.SECONDS)) { "shell timed out: $output" }
        if (process.exitValue() != 0) println(output)
        return process.exitValue()
    }

    @Test fun writesQuotedPathAndRejectsNoClobberWithoutChangingExistingContent() {
        val target = File(temporaryFolder.root, "nested/quote ' file.txt")
        assertEquals(0, run(atomicWriteTextCommand(target.path.replace('\\', '/'), false, ":"), "first"))
        assertEquals("first", target.readText())
        assertNotEquals(0, run(atomicWriteTextCommand(target.path.replace('\\', '/'), false, ":"), "second"))
        assertEquals("first", target.readText())
        assertEquals(0, run(atomicWriteTextCommand(target.path.replace('\\', '/'), true, ":"), "second"))
        assertEquals("second", target.readText())
        assertFalse(target.parentFile!!.listFiles().orEmpty().any { ".rikka-write." in it.name })
    }

    @Test fun failedInputPreservesOriginalAndRemovesTemporaryFile() {
        val target = temporaryFolder.newFile("original.txt").apply { writeText("original") }
        // Force failure after partial input, before publication.
        val command = "cat() { printf partial; return 1; }; " +
            atomicWriteTextCommand(target.path.replace('\\', '/'), true, ":")
        assertNotEquals(0, run(command, "ignored"))
        assertEquals("original", target.readText())
        assertFalse(temporaryFolder.root.listFiles().orEmpty().any { ".rikka-write." in it.name })
    }
}
