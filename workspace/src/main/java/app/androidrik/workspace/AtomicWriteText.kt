package app.androidrik.workspace

/** Write a sibling temporary file, then publish it in one rename (or no-clobber hard link). */
fun atomicWriteTextCommand(path: String, overwrite: Boolean, resultCommand: String): String {
    val quoted = "'" + path.replace("'", "'\\''") + "'"
    val publish = if (overwrite) "mv -fT" else "ln -T"
    return """
        if [ -e $quoted ] && [ ${if (overwrite) 0 else 1} = 1 ]; then
          printf '%s\n' 'File already exists' >&2
          exit 1
        fi
        if [ -e $quoted ] && [ ! -f $quoted ]; then
          printf '%s\n' 'Path is not a file' >&2
          exit 1
        fi
        parent=${'$'}(dirname -- $quoted) || exit 1
        mkdir -p -- "${'$'}parent" || exit 1
        target=${'$'}(readlink -f -- $quoted) || exit 1
        [ -n "${'$'}target" ] || exit 1
        tmp=${'$'}(mktemp "${'$'}{target}.rikka-write.XXXXXX") || exit 1
        trap 'rm -f -- "${'$'}tmp"' EXIT
        trap 'exit 1' HUP INT TERM
        cat > "${'$'}tmp" || exit 1
        if [ -f "${'$'}target" ]; then
          mode=${'$'}(stat -c '%a' -- "${'$'}target") || exit 1
          chmod "${'$'}mode" "${'$'}tmp" || exit 1
        fi
        $publish -- "${'$'}tmp" "${'$'}target" || exit 1
        $resultCommand
    """.trimIndent()
}
