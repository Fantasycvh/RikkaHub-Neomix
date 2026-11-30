package app.androidrik.workspace

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/**
 * Pre-create directory bind targets so killing PRoot cannot leave its auto-created mode-000
 * placeholders behind. Also repairs old placeholders before taking an independent copy.
 * Never follow guest symlinks: absolute guest links must not chmod host directories.
 */
fun prepareRootfsBindTargets(linuxDir: File, targets: List<String>) {
    if (!linuxDir.isDirectory) return
    for (target in targets.distinct()) {
        val parts = target.split('/').filter { it.isNotEmpty() }
        require(target.startsWith('/') && parts.none { it == "." || it == ".." }) { "Invalid bind target: $target" }
        var directory = linuxDir
        for (part in parts) {
            directory = File(directory, part)
            if (Files.isSymbolicLink(directory.toPath())) break
            if (!Files.exists(directory.toPath(), NOFOLLOW_LINKS)) check(directory.mkdir()) { "Cannot create bind target: $directory" }
            check(Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) { "Bind target is not a directory: $directory" }
            makeOwnedDirectoryAccessible(directory)
        }
    }
}

internal fun makeOwnedDirectoryAccessible(directory: File) {
    // Windows hosts have ACLs rather than POSIX mode bits. Android's NIO permission setter
    // opens before fchmod and fails on mode 000; File calls chmod without opening first.
    if (Files.getFileAttributeView(directory.toPath(),
            java.nio.file.attribute.PosixFileAttributeView::class.java, NOFOLLOW_LINKS) == null) return
    check(directory.setReadable(true, true) && directory.setWritable(true, true) && directory.setExecutable(true, true)) {
        "Cannot make private directory accessible: $directory"
    }
}
