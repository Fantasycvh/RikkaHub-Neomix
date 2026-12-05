package app.androidrik.rikkahub.data.ai.tools

/**
 * Shell 命令三档风险分类，用于工作区 `workspace_shell` / `workspace_run_background` 分档审批：
 * - [READ_ONLY]：明确只读、无副作用，在 `workspace_shell` 下自动免审批；
 * - [DANGEROUS]：明确破坏性/提权/远程代码执行，即使工作区关闭了布尔审批开关也**强制确认**；
 * - [NEEDS_APPROVAL]：一般写操作、网络/解释器或拿不准的命令，遵循工作区审批开关（默认需审批）。
 */
internal enum class ShellCommandRisk {
    READ_ONLY,
    NEEDS_APPROVAL,
    DANGEROUS,
}

internal fun shellCommandNeedsApproval(
    command: String?,
    toolApprovalEnabled: Boolean,
    allowReadOnlyAutoApprove: Boolean = true,
): Boolean {
    if (command.isNullOrBlank()) return true
    return when (classifyShellCommand(command)) {
        ShellCommandRisk.DANGEROUS -> true
        ShellCommandRisk.READ_ONLY -> if (allowReadOnlyAutoApprove) false else toolApprovalEnabled
        ShellCommandRisk.NEEDS_APPROVAL -> toolApprovalEnabled
    }
}

internal fun classifyShellCommand(command: String): ShellCommandRisk =
    classifyCommandInternal(command, depth = 0)

/**
 * 提取命令中所有待审查的候选命令片段（含原命令、按 `|`/`&&`/`||`/`;`/`\n`/子 shell 拆开的各段、
 * 非单引号内的 `$(...)`/`` `...` ``/`<(...)`/`>(...)` 替换体以及 `sh -c` 内联脚本），
 * 供命令拦截规则逐段匹配，防止通过复合语句绕过 `curl *` 这类前缀规则。
 */
internal fun extractShellCommandSegments(command: String): List<String> {
    val out = LinkedHashSet<String>()
    fun collect(raw: String, depth: Int) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || depth > MAX_RECURSION_DEPTH) return
        out.add(trimmed)
        val parsed = parseShellCommand(trimmed)
        parsed.substitutions.forEach { collect(it, depth + 1) }
        parsed.segments.forEach { segment ->
            val joined = segment.tokens.joinToString(" ").trim()
            if (joined.isNotEmpty()) out.add(joined)
            // 识别 sh/bash -c "<script>"，递归展开内联脚本
            var idx = 0
            while (idx < segment.tokens.size && ENV_ASSIGNMENT_REGEX.matches(segment.tokens[idx])) idx++
            if (idx < segment.tokens.size) {
                val cmd = normalizeCommandName(segment.tokens[idx])
                if (cmd in setOf("sh", "bash", "dash", "ash", "zsh", "ksh")) {
                    val args = segment.tokens.subList(idx + 1, segment.tokens.size)
                    val cIdx = args.indexOfFirst { it == "-c" || (it.startsWith("-") && !it.startsWith("--") && 'c' in it) }
                    if (cIdx >= 0 && cIdx + 1 < args.size) {
                        collect(args[cIdx + 1], depth + 1)
                    }
                }
            }
        }
    }
    collect(command, depth = 0)
    return out.toList()
}

private const val MAX_RECURSION_DEPTH = 4

private val ENV_ASSIGNMENT_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*=.*")
private val DANGEROUS_ENV_VARS = setOf("LD_PRELOAD", "LD_AUDIT", "BASH_ENV", "ENV", "PROMPT_COMMAND", "IFS", "RIPGREP_CONFIG_PATH")
private val STANDARD_BIN_PREFIXES = listOf("/bin/", "/usr/bin/", "/usr/local/bin/", "/sbin/", "/usr/sbin/")
private val DANGEROUS_REDIRECT_PREFIXES = listOf("/dev/", "/etc/", "/proc/", "/sys/", "/boot/", "/bin/", "/sbin/", "/usr/", "/lib/")
private val SAFE_REDIRECT_TARGETS = setOf("/dev/null", "/dev/stdout", "/dev/stderr")

private val SHELL_INTERPRETERS = setOf(
    "sh", "bash", "dash", "ash", "zsh", "ksh", "fish",
    "python", "python3", "perl", "ruby", "node", "php", "lua",
)

private val DANGEROUS_COMMANDS = setOf(
    "rm", "shred", "unlink", "wipefs", "dd", "truncate",
    "mkfs", "fdisk", "sfdisk", "parted", "gdisk", "cfdisk",
    "mount", "umount", "losetup", "swapon", "swapoff",
    "chmod", "chown", "chgrp", "setfacl", "chattr",
    "sudo", "su", "doas", "pkexec", "chroot", "nsenter",
    "passwd", "chpasswd", "useradd", "userdel", "usermod", "groupadd", "groupdel", "visudo",
    "kill", "pkill", "killall",
    "reboot", "shutdown", "poweroff", "halt", "init", "telinit", "systemctl", "service",
    "iptables", "ip6tables", "nft", "ufw",
    "eval", "exec", "source", ".", "crontab",
)

private val READ_ONLY_COMMANDS = setOf(
    "ls", "ll", "dir", "tree", "pwd", "stat", "file", "du", "df",
    "realpath", "readlink", "dirname", "basename", "test", "[",
    "cat", "head", "tail", "nl", "tac", "rev", "od", "hexdump", "xxd", "strings",
    "wc", "cksum", "md5sum", "sha1sum", "sha256sum", "sha512sum", "b2sum",
    "cmp", "diff", "comm", "colordiff",
    "grep", "egrep", "fgrep", "rg", "ag", "ack",
    "cut", "tr", "fold", "fmt", "column", "paste", "join", "uniq",
    "echo", "printf", "true", "false", "seq", "date", "cal",
    "uname", "hostname", "whoami", "id", "groups", "uptime", "arch", "nproc", "free", "lscpu", "lsblk",
    "ps", "which", "whereis", "type", "jq",
    "zipinfo", "zcat", "gzcat", "bzcat", "xzcat", "zgrep", "lsattr", "getfacl",
)

private val VERSION_PROBE_COMMANDS = SHELL_INTERPRETERS + setOf(
    "npm", "npx", "pip", "pip3", "java", "javac", "go", "rustc", "cargo",
    "gcc", "g++", "clang", "cmake", "make", "docker", "kubectl",
)

private val GIT_READ_ONLY_SUBCOMMANDS = setOf(
    "status", "log", "diff", "show", "blame", "annotate", "shortlog",
    "rev-parse", "rev-list", "describe", "ls-files", "ls-tree", "cat-file",
    "merge-base", "check-ignore", "for-each-ref", "name-rev", "show-ref",
    "grep", "count-objects", "diff-tree", "diff-index", "diff-files", "help",
)

private data class ParsedSegment(
    val tokens: List<String>,
    val pipedInto: Boolean,
    val hasWriteRedirection: Boolean,
    val hasDangerousRedirection: Boolean,
    val hasHeredoc: Boolean,
)

private data class ParseResult(
    val segments: List<ParsedSegment>,
    val substitutions: List<String>,
    val hasBackgroundOperator: Boolean,
    val hasMalformedSyntax: Boolean,
)

private fun maxRisk(a: ShellCommandRisk, b: ShellCommandRisk): ShellCommandRisk = when {
    a == ShellCommandRisk.DANGEROUS || b == ShellCommandRisk.DANGEROUS -> ShellCommandRisk.DANGEROUS
    a == ShellCommandRisk.NEEDS_APPROVAL || b == ShellCommandRisk.NEEDS_APPROVAL -> ShellCommandRisk.NEEDS_APPROVAL
    else -> ShellCommandRisk.READ_ONLY
}

private fun classifyCommandInternal(command: String, depth: Int): ShellCommandRisk {
    if (depth > MAX_RECURSION_DEPTH) return ShellCommandRisk.DANGEROUS
    if ('\u0000' in command) return ShellCommandRisk.DANGEROUS
    if (command.isBlank()) return ShellCommandRisk.NEEDS_APPROVAL

    val parsed = parseShellCommand(command)
    var risk = if (parsed.hasMalformedSyntax || parsed.hasBackgroundOperator || parsed.substitutions.isNotEmpty()) {
        ShellCommandRisk.NEEDS_APPROVAL
    } else {
        ShellCommandRisk.READ_ONLY
    }

    for (sub in parsed.substitutions) {
        val innerRisk = classifyCommandInternal(sub, depth + 1)
        if (innerRisk == ShellCommandRisk.DANGEROUS) return ShellCommandRisk.DANGEROUS
        risk = maxRisk(risk, ShellCommandRisk.NEEDS_APPROVAL)
    }

    if (parsed.segments.isEmpty()) return maxRisk(risk, ShellCommandRisk.NEEDS_APPROVAL)

    for (segment in parsed.segments) {
        val segRisk = classifySegment(segment, depth)
        risk = maxRisk(risk, segRisk)
        if (risk == ShellCommandRisk.DANGEROUS) return ShellCommandRisk.DANGEROUS
    }
    return risk
}

private fun classifySegment(segment: ParsedSegment, depth: Int): ShellCommandRisk {
    if (segment.hasDangerousRedirection) return ShellCommandRisk.DANGEROUS
    var baseRisk = if (segment.hasWriteRedirection || segment.hasHeredoc) {
        ShellCommandRisk.NEEDS_APPROVAL
    } else {
        ShellCommandRisk.READ_ONLY
    }
    val tokens = segment.tokens
    if (tokens.isEmpty()) return baseRisk

    // 剥离前置环境变量赋值（如 LC_ALL=C ls），同时拦截危险加载器变量
    var idx = 0
    while (idx < tokens.size && ENV_ASSIGNMENT_REGEX.matches(tokens[idx])) {
        val varName = tokens[idx].substringBefore('=')
        if (varName in DANGEROUS_ENV_VARS) return ShellCommandRisk.DANGEROUS
        idx++
    }
    if (idx >= tokens.size) return ShellCommandRisk.NEEDS_APPROVAL

    val rawCmd = tokens[idx]
    val args = tokens.subList(idx + 1, tokens.size)
    val cmd = normalizeCommandName(rawCmd)

    // 管道直接喂给 shell / 解释器（如 curl ... | sh）强制危险
    if (segment.pipedInto && cmd != null && (cmd in SHELL_INTERPRETERS || cmd in setOf("eval", "exec", "source", "."))) {
        return ShellCommandRisk.DANGEROUS
    }
    if (cmd == null) {
        // 自定义相对/非常规路径可执行文件（如 ./ls、/tmp/tool）：永不自动放行
        val base = rawCmd.substringAfterLast('/')
        return if (base in DANGEROUS_COMMANDS || base.startsWith("mkfs.")) {
            ShellCommandRisk.DANGEROUS
        } else {
            ShellCommandRisk.NEEDS_APPROVAL
        }
    }

    val cmdRisk = classifyKnownCommand(cmd, args, depth)
    return maxRisk(baseRisk, cmdRisk)
}

private fun normalizeCommandName(raw: String): String? {
    if ('/' !in raw) return raw
    val prefix = STANDARD_BIN_PREFIXES.firstOrNull { raw.startsWith(it) } ?: return null
    val name = raw.removePrefix(prefix)
    return name.takeIf { it.isNotEmpty() && '/' !in it }
}

private fun classifyKnownCommand(cmd: String, args: List<String>, depth: Int): ShellCommandRisk {
    if (cmd in DANGEROUS_COMMANDS || cmd.startsWith("mkfs.")) return ShellCommandRisk.DANGEROUS

    return when (cmd) {
        "cd" -> ShellCommandRisk.READ_ONLY
        "command" -> classifyCommandBuiltin(args, depth)
        "env" -> classifyEnvWrapper(args, depth)
        "timeout" -> classifyTimeoutWrapper(args, depth)
        "nice", "ionice", "stdbuf", "time" -> classifySimpleWrapper(cmd, args, depth, minRisk = ShellCommandRisk.READ_ONLY)
        "nohup" -> classifySimpleWrapper(cmd, args, depth, minRisk = ShellCommandRisk.NEEDS_APPROVAL)
        "xargs" -> classifyXargs(args, depth)
        "sh", "bash", "dash", "ash", "zsh", "ksh" -> classifyShellInvoker(args, depth)
        "find" -> classifyFind(args, depth)
        "fd" -> classifyFd(args, depth)
        "git" -> classifyGit(args)
        "tar" -> classifyTar(args)
        // These utilities also have write/execute modes. Unknown forms must not inherit
        // the generic read-only exemption merely from their executable name.
        "xxd", "file", "tree", "date", "hostname" -> ShellCommandRisk.NEEDS_APPROVAL
        "uniq" -> classifyUniq(args)
        "rg", "ag", "ack" -> if (args.any {
            it.substringBefore('=') in setOf("--pre", "--hostname-bin", "--pager")
        }) ShellCommandRisk.DANGEROUS else ShellCommandRisk.READ_ONLY
        "rsync" -> if (args.any { it == "--delete" || it.startsWith("--delete-") || it == "--remove-source-files" }) {
            ShellCommandRisk.DANGEROUS
        } else {
            ShellCommandRisk.NEEDS_APPROVAL
        }
        "sort" -> if (args.any { it.substringBefore('=') == "--compress-program" }) {
            ShellCommandRisk.DANGEROUS
        } else if (args.any { it == "-o" || it.startsWith("-o") || it == "--output" || it.startsWith("--output=") }) {
            ShellCommandRisk.NEEDS_APPROVAL
        } else {
            ShellCommandRisk.READ_ONLY
        }
        "yq" -> if (args.any { it == "-i" || it == "--inplace" }) ShellCommandRisk.NEEDS_APPROVAL else ShellCommandRisk.READ_ONLY
        "unzip" -> if (args.any { it == "-l" || it == "-Z" } && args.none { it == "-o" || it == "-d" }) {
            ShellCommandRisk.READ_ONLY
        } else {
            ShellCommandRisk.NEEDS_APPROVAL
        }
        "awk", "gawk", "mawk" -> if (args.any { it.contains("system(") }) {
            ShellCommandRisk.DANGEROUS
        } else {
            ShellCommandRisk.NEEDS_APPROVAL
        }
        in VERSION_PROBE_COMMANDS -> if (args.size == 1 && args[0] in setOf("--version", "-V", "-v", "-version", "version")) {
            ShellCommandRisk.READ_ONLY
        } else {
            ShellCommandRisk.NEEDS_APPROVAL
        }
        in READ_ONLY_COMMANDS -> ShellCommandRisk.READ_ONLY
        else -> ShellCommandRisk.NEEDS_APPROVAL
    }
}

private fun classifyCommandBuiltin(args: List<String>, depth: Int): ShellCommandRisk {
    var i = 0
    var query = false
    while (i < args.size && args[i].startsWith("-")) {
        val option = args[i++]
        if (option == "--") break
        if (option.length < 2 || option.drop(1).any { it !in "pvV" }) return ShellCommandRisk.NEEDS_APPROVAL
        query = query || option.any { it == 'v' || it == 'V' }
    }
    if (query) return ShellCommandRisk.READ_ONLY
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    return classifySegment(
        ParsedSegment(args.subList(i, args.size), pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
}

private fun classifyUniq(args: List<String>): ShellCommandRisk {
    var positionalCount = 0
    var options = true
    var i = 0
    while (i < args.size) {
        val arg = args[i++]
        when {
            options && arg == "--" -> options = false
            options && arg in setOf("-f", "-s", "-w", "--skip-fields", "--skip-chars", "--check-chars") -> {
                if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
                i++
            }
            options && arg.startsWith("--") -> if (
                arg.substringBefore('=') !in setOf("--count", "--repeated", "--all-repeated", "--unique", "--ignore-case", "--zero-terminated", "--group", "--skip-fields", "--skip-chars", "--check-chars", "--help", "--version")
            ) return ShellCommandRisk.NEEDS_APPROVAL
            options && arg.startsWith("-") && arg != "-" -> if (
                !arg.drop(1).all { it in "cduiDz" } && !Regex("-[fsw]\\d+").matches(arg)
            ) return ShellCommandRisk.NEEDS_APPROVAL
            else -> positionalCount++
        }
    }
    return if (positionalCount <= 1) ShellCommandRisk.READ_ONLY else ShellCommandRisk.NEEDS_APPROVAL
}

private fun classifyEnvWrapper(args: List<String>, depth: Int): ShellCommandRisk {
    var i = 0
    while (i < args.size) {
        val tok = args[i]
        when {
            tok == "--" -> { i++; break }
            tok in setOf("-u", "--unset", "-C", "--chdir") -> i += 2
            tok.startsWith("-") -> i++
            ENV_ASSIGNMENT_REGEX.matches(tok) -> {
                if (tok.substringBefore('=') in DANGEROUS_ENV_VARS) return ShellCommandRisk.DANGEROUS
                i++
            }
            else -> break
        }
    }
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    return classifySegment(
        ParsedSegment(args.subList(i, args.size), pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
}

private fun classifyTimeoutWrapper(args: List<String>, depth: Int): ShellCommandRisk {
    var i = 0
    while (i < args.size && args[i].startsWith("-")) {
        val tok = args[i]
        if (tok == "--") { i++; break }
        i += if (tok in setOf("-s", "--signal", "-k", "--kill-after")) 2 else 1
    }
    // 跳过时长参数
    if (i < args.size) i++
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    return classifySegment(
        ParsedSegment(args.subList(i, args.size), pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
}

private fun classifySimpleWrapper(
    cmd: String,
    args: List<String>,
    depth: Int,
    minRisk: ShellCommandRisk,
): ShellCommandRisk {
    val valueFlags = when (cmd) {
        "nice" -> setOf("-n", "--adjustment")
        "ionice" -> setOf("-c", "-n", "-p")
        "stdbuf" -> setOf("-i", "-o", "-e")
        else -> emptySet()
    }
    var i = 0
    while (i < args.size && args[i].startsWith("-")) {
        val tok = args[i]
        if (tok == "--") { i++; break }
        i += if (tok in valueFlags) 2 else 1
    }
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    val inner = classifySegment(
        ParsedSegment(args.subList(i, args.size), pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
    return maxRisk(minRisk, inner)
}

private fun classifyXargs(args: List<String>, depth: Int): ShellCommandRisk {
    val valueFlags = setOf("-n", "-L", "-I", "-P", "-d", "-E", "-s", "-a", "--max-args", "--max-procs", "--delimiter", "--replace", "--arg-file")
    var i = 0
    while (i < args.size && args[i].startsWith("-")) {
        val tok = args[i]
        if (tok == "--") { i++; break }
        i += if (tok in valueFlags) 2 else 1
    }
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    val inner = classifySegment(
        ParsedSegment(args.subList(i, args.size), pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
    return maxRisk(ShellCommandRisk.NEEDS_APPROVAL, inner)
}

private fun classifyShellInvoker(args: List<String>, depth: Int): ShellCommandRisk {
    if (args.size == 1 && args[0] == "--version") return ShellCommandRisk.READ_ONLY
    val cIndex = args.indexOfFirst { it == "-c" || (it.startsWith("-") && !it.startsWith("--") && 'c' in it) }
    if (cIndex >= 0 && cIndex + 1 < args.size) {
        val innerRisk = classifyCommandInternal(args[cIndex + 1], depth + 1)
        return maxRisk(ShellCommandRisk.NEEDS_APPROVAL, innerRisk)
    }
    return ShellCommandRisk.NEEDS_APPROVAL
}

private fun classifyFind(args: List<String>, depth: Int): ShellCommandRisk {
    if ("-delete" in args) return ShellCommandRisk.DANGEROUS
    val execFlags = setOf("-exec", "-execdir", "-ok", "-okdir")
    var i = 0
    var risk = ShellCommandRisk.READ_ONLY
    while (i < args.size) {
        val tok = args[i]
        when {
            tok in execFlags -> {
                val start = i + 1
                var end = start
                while (end < args.size && args[end] != ";" && args[end] != "+") end++
                val execTokens = args.subList(start, end)
                val inner = classifySegment(
                    ParsedSegment(execTokens, pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
                    depth + 1,
                )
                risk = maxRisk(risk, maxRisk(ShellCommandRisk.NEEDS_APPROVAL, inner))
                i = end + 1
            }
            tok in setOf("-fprint", "-fprint0", "-fprintf", "-fls") -> {
                risk = maxRisk(risk, ShellCommandRisk.NEEDS_APPROVAL)
                i += 2
            }
            else -> i++
        }
    }
    return risk
}

private fun classifyFd(args: List<String>, depth: Int): ShellCommandRisk {
    val execIndex = args.indexOfFirst { it in setOf("-x", "--exec", "-X", "--exec-batch") }
    if (execIndex < 0) return ShellCommandRisk.READ_ONLY
    val execTokens = args.subList(execIndex + 1, args.size).takeWhile { it != ";" }
    val inner = classifySegment(
        ParsedSegment(execTokens, pipedInto = false, hasWriteRedirection = false, hasDangerousRedirection = false, hasHeredoc = false),
        depth + 1,
    )
    return maxRisk(ShellCommandRisk.NEEDS_APPROVAL, inner)
}

private fun classifyGit(args: List<String>): ShellCommandRisk {
    var hasConfigOverride = false
    var i = 0
    while (i < args.size && args[i].startsWith("-")) {
        val tok = args[i]
        when {
            tok in setOf("--version", "-v", "--help", "-h") && i == args.lastIndex ->
                return if (hasConfigOverride) ShellCommandRisk.NEEDS_APPROVAL else ShellCommandRisk.READ_ONLY
            tok == "-c" || tok == "--config-env" -> { hasConfigOverride = true; i += 2 }
            tok.startsWith("-c") || tok.startsWith("--config-env=") -> { hasConfigOverride = true; i++ }
            tok in setOf("-C", "--git-dir", "--work-tree", "--namespace") -> i += 2
            else -> i++
        }
    }
    if (i >= args.size) return ShellCommandRisk.NEEDS_APPROVAL
    val sub = args[i]
    val subArgs = args.subList(i + 1, args.size)

    // 破坏性 git 子命令始终强制确认
    val isDangerous = when (sub) {
        "reset" -> subArgs.any { it == "--hard" || it == "--merge" }
        "clean" -> subArgs.any { it == "--force" || (it.startsWith("-") && !it.startsWith("--") && 'f' in it) }
        "push" -> subArgs.any {
            it in setOf("-f", "--force", "--force-with-lease", "--force-if-includes", "--delete", "--mirror", "--prune") ||
                it.startsWith("--force-with-lease=") || it.startsWith("+") || it.startsWith(":")
        }
        "branch" -> subArgs.any { it == "-D" }
        "checkout" -> subArgs.any { it == "-f" || it == "--force" } ||
            (subArgs.indexOf("--").let { sep -> sep >= 0 && subArgs.drop(sep + 1).any { it == "." } })
        "filter-branch", "filter-repo" -> true
        "reflog" -> subArgs.firstOrNull() in setOf("expire", "delete")
        "gc" -> subArgs.any { it == "--prune=now" }
        else -> false
    }
    if (isDangerous) return ShellCommandRisk.DANGEROUS
    if (hasConfigOverride) return ShellCommandRisk.NEEDS_APPROVAL
    if (subArgs.any { it == "--output" || it.startsWith("--output=") }) return ShellCommandRisk.NEEDS_APPROVAL

    val isReadOnly = when (sub) {
        in GIT_READ_ONLY_SUBCOMMANDS -> true
        "branch" -> {
            val mutating = subArgs.any {
                it in setOf("-d", "-D", "-m", "-M", "-c", "-C", "-f", "-u", "--delete", "--move", "--copy", "--set-upstream-to", "--unset-upstream", "--edit-description") ||
                    it.startsWith("--set-upstream-to=")
            }
            val listMode = subArgs.any { it in setOf("-l", "--list", "-a", "--all", "-r", "--remotes", "--show-current") }
            val hasPositional = subArgs.any { !it.startsWith("-") }
            !mutating && (listMode || !hasPositional)
        }
        "tag" -> {
            val mutating = subArgs.any { it in setOf("-d", "-f", "-a", "-s", "-u", "-m", "--delete", "--force", "--annotate", "--sign") }
            val listMode = subArgs.isEmpty() || subArgs.any { it == "-l" || it == "--list" }
            !mutating && listMode
        }
        "remote" -> subArgs.isEmpty() || subArgs.first() in setOf("-v", "--verbose", "show", "get-url")
        "stash" -> subArgs.firstOrNull() in setOf("list", "show")
        "config" -> {
            val mutating = subArgs.any { it in setOf("--unset", "--unset-all", "--add", "--replace-all", "--remove-section", "--rename-section", "-e", "--edit") }
            val querying = subArgs.any { it in setOf("--get", "--get-all", "--get-regexp", "--list", "-l", "--show-origin") }
            !mutating && querying
        }
        else -> false
    }
    return if (isReadOnly) ShellCommandRisk.READ_ONLY else ShellCommandRisk.NEEDS_APPROVAL
}

private fun classifyTar(args: List<String>): ShellCommandRisk {
    if (args.any { it.startsWith("--to-command") || it.startsWith("--checkpoint-action") ||
            it.startsWith("--use-compress-program") || it.startsWith("--rsh-command") ||
            (it.startsWith("-") && !it.startsWith("--") && 'I' in it) }) {
        return ShellCommandRisk.DANGEROUS
    }
    val hasList = args.any { it == "--list" || (it.startsWith("-") && !it.startsWith("--") && 't' in it) }
    val hasWrite = args.any {
        it in setOf("--create", "--extract", "--get", "--append", "--update", "--delete") ||
            (it.startsWith("-") && !it.startsWith("--") && it.any { ch -> ch in "cxru" })
    }
    return if (hasList && !hasWrite) ShellCommandRisk.READ_ONLY else ShellCommandRisk.NEEDS_APPROVAL
}

/**
 * POSIX 风格轻量级词法与结构拆分：
 * - 尊重单引号/双引号/反斜杠转义；
 * - 提取非单引号内的 `$(...)`、`` `...` ``、`<(...)`、`>(...)` 交由外层递归分类；
 * - 按 `|`、`||`、`&&`、`;`、`&`、`\n` 及子 shell 分组符拆段，并识别输入/输出重定向。
 */
private fun parseShellCommand(command: String): ParseResult {
    val segments = mutableListOf<ParsedSegment>()
    val substitutions = mutableListOf<String>()
    val currentTokens = mutableListOf<String>()
    val currentWord = StringBuilder()
    var inWord = false
    var inSingle = false
    var inDouble = false
    var pipedInto = false
    var hasWriteRedir = false
    var hasDangerousRedir = false
    var hasHeredoc = false
    var hasBackgroundOp = false
    var malformed = false
    var pendingRedirKind: Char? = null // '>' | '<'

    fun flushWord() {
        if (!inWord) return
        val word = currentWord.toString()
        currentWord.setLength(0)
        inWord = false
        when (pendingRedirKind) {
            '>' -> {
                pendingRedirKind = null
                if (word !in SAFE_REDIRECT_TARGETS) {
                    if (DANGEROUS_REDIRECT_PREFIXES.any { word.startsWith(it) }) {
                        hasDangerousRedir = true
                    } else {
                        hasWriteRedir = true
                    }
                }
            }
            '<' -> pendingRedirKind = null
            else -> currentTokens.add(word)
        }
    }

    fun flushSegment(nextPipedInto: Boolean) {
        flushWord()
        if (pendingRedirKind == '>') hasWriteRedir = true
        pendingRedirKind = null
        if (currentTokens.isNotEmpty() || hasWriteRedir || hasDangerousRedir || hasHeredoc) {
            segments.add(
                ParsedSegment(
                    tokens = currentTokens.toList(),
                    pipedInto = pipedInto,
                    hasWriteRedirection = hasWriteRedir,
                    hasDangerousRedirection = hasDangerousRedir,
                    hasHeredoc = hasHeredoc,
                )
            )
        }
        currentTokens.clear()
        pipedInto = nextPipedInto
        hasWriteRedir = false
        hasDangerousRedir = false
        hasHeredoc = false
    }

    var i = 0
    val n = command.length
    while (i < n) {
        val c = command[i]
        if (inSingle) {
            if (c == '\'') {
                inSingle = false
            } else {
                currentWord.append(c)
            }
            i++
            continue
        }

        if (c == '\\') {
            if (i + 1 >= n) {
                malformed = true
                break
            }
            currentWord.append(command[i + 1])
            inWord = true
            i += 2
            continue
        }

        // 非单引号内检测命令替换 $(...) / `...`
        if (c == '$' && i + 1 < n && command[i + 1] == '(') {
            val end = findMatchingParen(command, i + 1)
            if (end < 0) {
                malformed = true
                substitutions.add(command.substring(i + 2))
                break
            }
            substitutions.add(command.substring(i + 2, end))
            inWord = true
            i = end + 1
            continue
        }
        if (c == '`') {
            val end = findMatchingBacktick(command, i)
            if (end < 0) {
                malformed = true
                substitutions.add(command.substring(i + 1))
                break
            }
            substitutions.add(command.substring(i + 1, end))
            inWord = true
            i = end + 1
            continue
        }

        if (inDouble) {
            if (c == '"') {
                inDouble = false
            } else {
                currentWord.append(c)
            }
            i++
            continue
        }

        when (c) {
            '\'' -> { inSingle = true; inWord = true; i++ }
            '"' -> { inDouble = true; inWord = true; i++ }
            ' ', '\t' -> { flushWord(); i++ }
            '\n', '\r', ';', '(', ')', '{', '}' -> {
                if (c in setOf('(', ')', '{', '}')) {
                    // 子 shell / 代码块边界拆段，确保内部命令被逐段审查
                    flushSegment(nextPipedInto = false)
                } else {
                    flushSegment(nextPipedInto = false)
                }
                i++
            }
            '|' -> {
                if (i + 1 < n && command[i + 1] == '|') {
                    flushSegment(nextPipedInto = false)
                    i += 2
                } else {
                    flushSegment(nextPipedInto = true)
                    i++
                }
            }
            '&' -> {
                when {
                    i + 1 < n && command[i + 1] == '&' -> {
                        flushSegment(nextPipedInto = false)
                        i += 2
                    }
                    i + 1 < n && command[i + 1] == '>' -> {
                        flushWord()
                        pendingRedirKind = '>'
                        i += if (i + 2 < n && command[i + 2] == '>') 3 else 2
                    }
                    else -> {
                        hasBackgroundOp = true
                        flushSegment(nextPipedInto = false)
                        i++
                    }
                }
            }
            '>' -> {
                if (i + 1 < n && command[i + 1] == '(') {
                    val end = findMatchingParen(command, i + 1)
                    if (end < 0) {
                        malformed = true
                        substitutions.add(command.substring(i + 2))
                        break
                    }
                    substitutions.add(command.substring(i + 2, end))
                    i = end + 1
                    continue
                }
                // 处理可选 fd 前缀（如 2>/dev/null、2>&1）
                if (inWord && currentWord.all { it.isDigit() }) {
                    currentWord.setLength(0)
                    inWord = false
                } else {
                    flushWord()
                }
                when {
                    i + 1 < n && command[i + 1] == '&' -> {
                        // 2>&1 / >&2 是安全的描述符重定向；其余视为写重定向
                        var j = i + 2
                        while (j < n && command[j].isDigit()) j++
                        if (j > i + 2 && (j == n || command[j].isWhitespace() || command[j] in ";|&)\n\r")) {
                            i = j
                        } else {
                            pendingRedirKind = '>'
                            i += 2
                        }
                    }
                    i + 1 < n && (command[i + 1] == '>' || command[i + 1] == '|') -> {
                        pendingRedirKind = '>'
                        i += 2
                    }
                    else -> {
                        pendingRedirKind = '>'
                        i++
                    }
                }
            }
            '<' -> {
                if (i + 1 < n && command[i + 1] == '(') {
                    val end = findMatchingParen(command, i + 1)
                    if (end < 0) {
                        malformed = true
                        substitutions.add(command.substring(i + 2))
                        break
                    }
                    substitutions.add(command.substring(i + 2, end))
                    i = end + 1
                    continue
                }
                flushWord()
                when {
                    i + 1 < n && command[i + 1] == '<' -> {
                        hasHeredoc = true
                        i += if (i + 2 < n && command[i + 2] == '<') 3 else 2
                    }
                    i + 1 < n && command[i + 1] == '>' -> {
                        pendingRedirKind = '>'
                        i += 2
                    }
                    else -> {
                        pendingRedirKind = '<'
                        i++
                    }
                }
            }
            '#' -> {
                // shell 注释仅在词首生效
                if (!inWord) {
                    while (i < n && command[i] != '\n') i++
                } else {
                    currentWord.append(c)
                    i++
                }
            }
            else -> {
                currentWord.append(c)
                inWord = true
                i++
            }
        }
    }

    if (inSingle || inDouble) malformed = true
    flushSegment(nextPipedInto = false)

    return ParseResult(
        segments = segments,
        substitutions = substitutions,
        hasBackgroundOperator = hasBackgroundOp,
        hasMalformedSyntax = malformed,
    )
}

private fun findMatchingParen(s: String, openIndex: Int): Int {
    var depth = 0
    var inSingle = false
    var inDouble = false
    var i = openIndex
    while (i < s.length) {
        val c = s[i]
        if (inSingle) {
            if (c == '\'') inSingle = false
        } else if (c == '\\') {
            i += 2
            continue
        } else if (inDouble) {
            if (c == '"') inDouble = false
        } else {
            when (c) {
                '\'' -> inSingle = true
                '"' -> inDouble = true
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        i++
    }
    return -1
}

private fun findMatchingBacktick(s: String, openIndex: Int): Int {
    var i = openIndex + 1
    while (i < s.length) {
        val c = s[i]
        if (c == '\\') {
            i += 2
            continue
        }
        if (c == '`') return i
        i++
    }
    return -1
}
