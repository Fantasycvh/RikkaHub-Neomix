package app.androidrik.rikkahub.data.repository

import app.androidrik.workspace.WorkspaceFileEntry
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class WorkspaceFileSearchTest {
    @Test
    fun rootFailurePropagatesInsteadOfReturningEmptyResults() = runTest {
        val failure = IOException("SSH offline")
        val thrown = runCatching {
            searchFilesByNameBfs("readme") { dir ->
                if (dir.isEmpty()) throw failure
                emptyList()
            }
        }.exceptionOrNull()
        assertSame(failure, thrown)
    }

    @Test
    fun inaccessibleSubdirectoryIsSkippedAndRemainingDirectoriesAreSearched() = runTest {
        val rootMatch = WorkspaceFileEntry("root-Report.md", "root-Report.md", false, 10L, 0L)
        val privateDir = WorkspaceFileEntry("private", "private", true, 0L, 0L)
        val docsDir = WorkspaceFileEntry("docs", "docs", true, 0L, 0L)
        val docsMatch = WorkspaceFileEntry("docs/report-final.txt", "report-final.txt", false, 20L, 0L)
        val otherFile = WorkspaceFileEntry("docs/notes.txt", "notes.txt", false, 5L, 0L)

        val visited = mutableListOf<String>()
        val results = searchFilesByNameBfs("report") { dir ->
            visited += dir
            when (dir) {
                "" -> listOf(privateDir, docsDir, rootMatch)
                "private" -> throw IOException("Permission denied")
                "docs" -> listOf(docsMatch, otherFile)
                else -> emptyList()
            }
        }

        assertEquals(listOf("", "private", "docs"), visited)
        assertEquals(listOf(rootMatch, docsMatch), results)
    }

    @Test
    fun cancellationPropagatesFromBothRootAndSubdirectory() = runTest {
        val rootCancel = CancellationException("left panel at root")
        val rootThrown = runCatching {
            searchFilesByNameBfs("a") { throw rootCancel }
        }.exceptionOrNull()
        assertSame(rootCancel, rootThrown)

        val subCancel = CancellationException("left panel in subdir")
        val subThrown = runCatching {
            searchFilesByNameBfs("a") { dir ->
                if (dir.isEmpty()) listOf(WorkspaceFileEntry("sub", "sub", true, 0L, 0L))
                else throw subCancel
            }
        }.exceptionOrNull()
        assertSame(subCancel, subThrown)
    }

    @Test
    fun blankQueryDoesNotWalkDirectoriesAndMatchesAreCaseInsensitiveAndBounded() = runTest {
        var walks = 0
        assertEquals(emptyList<WorkspaceFileEntry>(), searchFilesByNameBfs("   ") { walks++; emptyList() })
        assertEquals(0, walks)

        val matchingDir = WorkspaceFileEntry("AlphaDir", "AlphaDir", true, 0L, 0L)
        val f1 = WorkspaceFileEntry("alpha.txt", "alpha.txt", false, 1L, 0L)
        val f2 = WorkspaceFileEntry("AlphaDir/ALPHA_2.txt", "ALPHA_2.txt", false, 2L, 0L)
        val f3 = WorkspaceFileEntry("AlphaDir/alpha_3.txt", "alpha_3.txt", false, 3L, 0L)

        val results = searchFilesByNameBfs("alpha", limit = 2) { dir ->
            when (dir) {
                "" -> listOf(matchingDir, f1)
                "AlphaDir" -> listOf(f2, f3)
                else -> emptyList()
            }
        }

        assertEquals(listOf(f1, f2), results)
    }
}
