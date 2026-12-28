package app.androidrik.workspace

import android.os.Build
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Android 系统证书库的候选路径。
 *
 * `conscrypt` 的 apex 排第一：Android 14+ 把 CA 库移到了 apex，`/system/etc/security/cacerts`
 * 在部分版本上只是兼容软链。三个都扫，**同名按先到先得合并**（见 ensureCaCertificates 里的
 * `seen`）—— 真机上 `/system/...` 与 apex 就是同一批 145 张，不去重会让 bundle 翻倍。
 */
private val DEFAULT_CA_SOURCE_DIRS = listOf(
    "/apex/com.android.conscrypt/cacerts",
    "/system/etc/security/cacerts",
    "/system/etc/cacerts",
)

class RootfsPatcher {
    fun patch(
        linuxDir: File,
        options: RootfsPatchOptions = RootfsPatchOptions(),
    ) {
        // 互斥到类级：前台命令（ProotShellRunner.start 每条命令都 patch）、后台任务启动、
        // 终端页各自 new 的实例都可能并发 patch 同一个 rootfs——这些读-改-写非原子的
        // 关键文件（ca bundle / resolv.conf / group / hosts）交错写入会留下截断的
        // ca-certificates.crt（容器内 https 全部**静默**失败）或重复行。
        // 系统 CA 清单按版本复用；每次仍检查工作区内的目标文件。
        synchronized(RootfsPatcher::class.java) {
            patchLocked(linuxDir, options)
        }
    }

    private data class FileStamp(
        val device: Long, val inode: Long, val size: Long, val seconds: Long, val nanos: Long,
    )

    // ctime catches in-place edits even if a command restores the original mtime. On API 26,
    // missing files, symlinks and unsupported filesystems, fall back to the full check.
    private fun stamp(file: File, directory: Boolean = false): FileStamp? {
        if (Build.VERSION.SDK_INT < 27) return null
        return try {
            val stat = Os.lstat(file.path)
            val expectedType = if (directory) OsConstants.S_ISDIR(stat.st_mode) else OsConstants.S_ISREG(stat.st_mode)
            if (!expectedType) return null
            FileStamp(stat.st_dev, stat.st_ino, stat.st_size, stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec)
        } catch (_: android.system.ErrnoException) {
            null
        }
    }

    private data class ConfigVersion(
        val path: String, val hostname: String, val locale: String, val dns: List<String>,
        val groups: List<Long>, val files: List<FileStamp>,
    )

    private var lastConfig: ConfigVersion? = null
    private fun configVersion(dir: File, options: RootfsPatchOptions, groups: List<Long>): ConfigVersion? {
        val files = listOf("resolv.conf", "hosts", "hostname", "default/locale", "group")
            .map { stamp(File(dir, it)) ?: return null }
        return ConfigVersion(dir.path, options.hostname, options.locale, options.nameservers.toList(), groups.toList(), files)
    }

    private fun patchLocked(
        linuxDir: File,
        options: RootfsPatchOptions,
    ) {
        val etcDir = File(linuxDir, "etc")
        if (!etcDir.isDirectory) return

        ensureCaCertificates(etcDir, options.caSourceDirs)
        val groups = options.groupIds.ifEmpty { currentSupplementaryGroupIds() }
        val version = configVersion(etcDir, options, groups)
        if (version == null || version != lastConfig) {
            ensureRootfsDns(etcDir, options.nameservers)
            ensureHosts(etcDir, options.hostname)
            ensureHostname(etcDir, options.hostname)
            ensureLocale(etcDir, options.locale)
            ensureGroupNames(etcDir, groups)
            // Only memoize a stable pass. A repair or racing edit must be checked again.
            lastConfig = version?.takeIf { it == configVersion(etcDir, options, groups) }
        }
        ensureTempDirs(linuxDir)
        ensureAptMirror(linuxDir)
    }

    /**
     * 把 apt 源换成国内镜像。ubuntu-base 的源默认指向 ports.ubuntu.com / archive.ubuntu.com，
     * 国内直连极慢，AI 装包（node/git 等）经常超时被当成「环境不可用」。
     *
     * 用户在工作区详情页显式配置过镜像源（一键配置写的是 explicit 标记）时不再插手，
     * 避免把用户选的站点抢回默认站。改写规则（deb822 + one-line、ubuntu 与 ubuntu-ports
     * 池目录、.orig 备份重放）见 [AptSources]；幂等（marker 短路），每次会话启动都跑也无妨。
     */
    private fun ensureAptMirror(linuxDir: File) {
        if (AptSources.isExplicit(linuxDir)) return
        AptSources.rewriteTo(linuxDir, AptSources.DEFAULT_MIRROR, explicit = false)
    }

    // Android system stores are read-only. A remounted APEX or a changed directory invalidates
    // the catalog. Never use a guest-provided bundle as the source of trust.
    private data class StoreVersion(val path: String, val stamp: FileStamp)
    private data class GuestCertificates(
        val path: String, val directory: FileStamp, val bundle: FileStamp, val copies: List<FileStamp>,
    )
    private var lastCertificates: GuestCertificates? = null

    private fun guestCertificates(dir: File, names: Set<String>): GuestCertificates? {
        val directory = stamp(dir, directory = true) ?: return null
        val bundle = stamp(File(dir, CA_BUNDLE_NAME)) ?: return null
        return GuestCertificates(dir.path, directory, bundle, names.map { stamp(File(dir, it)) ?: return null })
    }

    private data class CertificateCatalog(
        val version: List<StoreVersion>?,
        val certificates: Map<String, String>,
        val bundle: String,
    )

    private var catalog: CertificateCatalog? = null

    private fun systemVersion(sources: List<File>): List<StoreVersion>? = runCatching {
        sources.map { dir ->
            val real = dir.canonicalFile
            StoreVersion(real.path, stamp(real, directory = true) ?: return null)
        }
    }.getOrNull()

    private fun ensureCaCertificates(etcDir: File, sourceDirs: List<String>) {
        val sslCertsDir = File(etcDir, "ssl/certs")
        val sources = sourceDirs.map(::File).filter { it.isDirectory }
        if (sources.isEmpty()) return

        val version = if (sourceDirs == DEFAULT_CA_SOURCE_DIRS) systemVersion(sources) else null
        val cached = catalog?.takeIf { version != null && it.version == version }
        val guest = cached?.let { guestCertificates(sslCertsDir, it.certificates.keys) }
        if (guest != null && guest == lastCertificates) return
        lastCertificates = null
        val current = cached ?: run {
            val certificates = linkedMapOf<String, String>()
            var complete = true
            for (dir in sources) {
                val names = dir.list()
                if (names == null) {
                    complete = false
                    continue
                }
                for (name in names.sorted()) {
                    if (!name.endsWith(CA_SUFFIX) || name in certificates) continue
                    val text = try {
                        File(dir, name).readText()
                    } catch (_: java.io.IOException) {
                        complete = false
                        continue
                    }
                    if (CA_PEM_MARKER in text) certificates[name] = text
                }
            }
            if (certificates.isEmpty()) return
            val content = buildString {
                certificates.values.forEach { text ->
                    append(text)
                    if (!text.endsWith("\n")) append('\n')
                }
            }
            CertificateCatalog(version, certificates, content).also {
                if (complete && version != null && version == systemVersion(sources)) catalog = it
            }
        }

        sslCertsDir.mkdirs()
        val before = guest ?: guestCertificates(sslCertsDir, current.certificates.keys)
        for ((name, text) in current.certificates) {
            ensureCertificate(File(sslCertsDir, name), text)
        }
        ensureCertificate(File(sslCertsDir, CA_BUNDLE_NAME), current.bundle)
        // A failed write throws, and changed files must pass a stable content check before caching.
        if (current === catalog && before != null && before == guestCertificates(sslCertsDir, current.certificates.keys)) {
            lastCertificates = before
        }
    }

    private fun ensureCertificate(target: File, expected: String) {
        val path = target.toPath()
        val bytes = expected.toByteArray()
        if (Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) && target.length() == bytes.size.toLong() &&
            Files.readAllBytes(path).contentEquals(bytes)
        ) return
        // Never write through a guest-created link. Publish a complete PEM in one rename.
        val temp = Files.createTempFile(path.parent, ".rikka-ca-", ".tmp")
        try {
            Files.write(temp, bytes)
            temp.toFile().setReadable(true, false)
            Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun ensureRootfsDns(
        etcDir: File,
        nameservers: List<String>,
    ) {
        val resolvConf = File(etcDir, "resolv.conf")
        val shouldWrite = when {
            Files.isSymbolicLink(resolvConf.toPath()) -> true
            !resolvConf.exists() -> true
            !resolvConf.isFile -> true
            else -> resolvConf.readText()
                .lineSequence()
                .filter { it.trimStart().startsWith("nameserver ") }
                .none { line ->
                    val server = line.trim().removePrefix("nameserver").trim()
                    server.isNotBlank() && server !in LOCAL_RESOLVERS
                }
        }
        if (!shouldWrite) return

        if (resolvConf.exists() || Files.isSymbolicLink(resolvConf.toPath())) {
            resolvConf.delete()
        }

        val servers = nameservers
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_DNS_SERVERS)
            .ifEmpty { DEFAULT_DNS_SERVERS }

        resolvConf.writeText(
            buildString {
                appendLine("# Generated by RikkaHub workspace.")
                servers.forEach { appendLine("nameserver $it") }
                appendLine("options edns0 trust-ad")
            }
        )
    }

    private fun ensureHosts(etcDir: File, hostname: String) {
        val hosts = File(etcDir, "hosts")
        val lines = if (hosts.isFile) hosts.readLines() else emptyList()
        val hasIpv4Localhost = lines.any { line ->
            val normalized = line.substringBefore('#').trim().split(WHITESPACE_REGEX)
            normalized.firstOrNull() == "127.0.0.1" && "localhost" in normalized.drop(1)
        }
        val hasIpv6Localhost = lines.any { line ->
            val normalized = line.substringBefore('#').trim().split(WHITESPACE_REGEX)
            normalized.firstOrNull() == "::1" && "localhost" in normalized.drop(1)
        }
        if (hasIpv4Localhost && hasIpv6Localhost) return

        hosts.parentFile?.mkdirs()
        hosts.appendText(
            buildString {
                if (hosts.exists() && hosts.length() > 0 && !hosts.readText().endsWith('\n')) {
                    appendLine()
                }
                if (!hasIpv4Localhost) {
                    append("127.0.0.1 localhost")
                    if (hostname.isNotBlank() && hostname != "localhost") {
                        append(" ")
                        append(hostname)
                    }
                    appendLine()
                }
                if (!hasIpv6Localhost) {
                    appendLine("::1 localhost ip6-localhost ip6-loopback")
                }
            }
        )
    }

    private fun ensureHostname(etcDir: File, hostname: String) {
        val target = File(etcDir, "hostname")
        if (target.isFile && target.readText().trim().isNotBlank()) return
        target.writeText("${hostname.ifBlank { DEFAULT_HOSTNAME }}\n")
    }

    private fun ensureLocale(etcDir: File, locale: String) {
        val defaultDir = File(etcDir, "default").apply { mkdirs() }
        val target = File(defaultDir, "locale")
        val lines = if (target.isFile) target.readLines().toMutableList() else mutableListOf()
        if (lines.any { it.trim().startsWith("LANG=") }) return
        lines += "LANG=$locale"
        target.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
    }

    private fun ensureGroupNames(etcDir: File, groupIds: List<Long>) {
        val target = File(etcDir, "group")
        if (!target.exists()) {
            target.writeText("root:x:0:\n")
        }
        val lines = target.readLines().toMutableList()
        val existingIds = lines.mapNotNull { line ->
            line.split(':').getOrNull(2)?.toLongOrNull()
        }.toSet()
        val existingNames = lines.mapNotNull { line ->
            line.substringBefore(':').takeIf { it.isNotBlank() }
        }.toSet()
        val additions = groupIds
            .filter { it > 0 && it !in existingIds }
            .distinct()
            .map { id ->
                val baseName = "android_gid_$id"
                val name = if (baseName in existingNames) "${baseName}_workspace" else baseName
                "$name:x:$id:"
            }
        if (additions.isEmpty()) return

        target.appendText(
            buildString {
                if (target.length() > 0 && !target.readText().endsWith('\n')) {
                    appendLine()
                }
                additions.forEach { appendLine(it) }
            }
        )
    }

    private fun ensureTempDirs(linuxDir: File) {
        listOf("tmp", "var/tmp", "root").forEach { path ->
            File(linuxDir, path).mkdirs()
        }
        // 必须带粘滞位: 所有人可写又没有粘滞位的 /tmp 会被视为不安全, Claude Code 等工具拒绝在里面建 socket
        listOf(File(linuxDir, "tmp"), File(linuxDir, "var/tmp")).forEach { dir ->
            // Rootfs 里可能是指向绝对路径的软链接, 在宿主机上解析不到, 失败时跳过
            runCatching { Files.setAttribute(dir.toPath(), "unix:mode", TEMP_DIR_MODE) }
        }
        File(linuxDir, "root").apply {
            setReadable(true, true)
            setWritable(true, true)
            setExecutable(true, true)
        }
    }

    private fun currentSupplementaryGroupIds(): List<Long> {
        val status = File("/proc/self/status")
        if (!status.isFile) return emptyList()
        val groups = status.readLines().firstOrNull { it.startsWith("Groups:") } ?: return emptyList()
        return groups
            .removePrefix("Groups:")
            .trim()
            .split(WHITESPACE_REGEX)
            .mapNotNull { it.toLongOrNull() }
    }

    private companion object {
        private const val CA_BUNDLE_NAME = "ca-certificates.crt"
        private const val CA_SUFFIX = ".0"
        private const val CA_PEM_MARKER = "BEGIN CERTIFICATE"
        private const val MAX_DNS_SERVERS = 3

        /** 八进制 1777 */
        private const val TEMP_DIR_MODE = 0b001_111_111_111

        private const val DEFAULT_HOSTNAME = "localhost"
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val LOCAL_RESOLVERS = setOf(
            "127.0.0.1",
            "127.0.0.53",
            "::1",
        )
        private val DEFAULT_DNS_SERVERS = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "223.5.5.5",
        )
    }
}

data class RootfsPatchOptions(
    val nameservers: List<String> = emptyList(),
    /**
     * CA 证书来源目录。默认取 Android 系统证书库（conscrypt apex 优先，新系统上
     * `/system/etc/security/cacerts` 可能只是兼容软链）。测试注入临时目录。
     */
    val caSourceDirs: List<String> = DEFAULT_CA_SOURCE_DIRS,
    val hostname: String = "localhost",
    val locale: String = "C.UTF-8",
    val groupIds: List<Long> = emptyList(),
)
