package app.androidrik.rikkahub.data.db.entity

import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import app.androidrik.workspace.sandbox.SandboxWorkspaceBackend
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.androidrik.rikkahub.data.ai.tools.ShellCommandBlockRule
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.data.model.WorkspaceStorageMount
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.workspace.PackageMirrorSetup
import app.androidrik.workspace.Workspace
import app.androidrik.workspace.WorkspaceBindMount
import app.androidrik.workspace.WorkspaceCapabilities
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.WorkspaceShellStatus
import app.androidrik.workspace.WorkspaceType
import app.androidrik.workspace.ssh.SshWorkspaceBackend
import java.io.File

@Entity(
    tableName = "workspaces",
    indices = [
        Index(value = ["root"], unique = true),
        Index(value = ["updated_at"]),
    ],
)
data class WorkspaceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("name")
    val name: String,
    @ColumnInfo("root")
    val root: String,
    @ColumnInfo("shell_status")
    val shellStatus: String = WorkspaceShellStatus.DISABLED.name,
    @ColumnInfo("created_at")
    val createdAt: Long,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
    @ColumnInfo("last_access_at")
    val lastAccessAt: Long? = null,
    // 工具审批的用户覆盖项 (toolName -> needsApproval)，未覆盖的工具沿用默认值
    @ColumnInfo("tool_approvals", defaultValue = "{}")
    val toolApprovals: String = "{}",
    // Shell 兼容模式：开启后为新终端及后续命令禁用 PRoot seccomp 加速（对齐上游 03246406）
    @ColumnInfo("shell_compatibility_mode", defaultValue = "0")
    val shellCompatibilityMode: Boolean = false,
    /**
     * `workspace_read_file` 的**单次读取上限**（字节）：整文件读取与图片读取都受它约束。
     *
     * 为什么放工作区而不是全局：上限是**沙箱的属性**（分析型工作区想读大文件，聊天型不需要），
     * 而且工作区详情页已经有工具审批卡，用户能就地调整。
     *
     * **窗口读取（offset/limit）不受它约束**：窗口是按行流式读的，所以「读一个 200MB 日志的第
     * 1 万行」不该靠调大这个上限，而是用窗口参数——这条也是它没做成"必需调大才可用"的原因。
     */
    @ColumnInfo("max_read_file_bytes", defaultValue = "8388608")
    val maxReadFileBytes: Long = DEFAULT_MAX_READ_FILE_BYTES,
    @ColumnInfo("type", defaultValue = "LOCAL")
    val type: String = WorkspaceType.LOCAL.name,
    // SSH 工作区的连接配置 (SshWorkspaceSettings 的 JSON, 凭据为 Keystore 密文), 本地工作区为 null
    @ColumnInfo("ssh_config")
    val sshConfig: String? = null,
    // 一键配置写入 rootfs 的国内镜像源摘要 (PackageMirrorSetup 的 JSON)，同时用于给 AI 注入源配置提示词。
    // 仅本地 rootfs 工作区使用；SSH 工作区永远保持默认空对象。
    @ColumnInfo("package_mirrors", defaultValue = "{}")
    val packageMirrors: String = "{}",
    // 挂载进 Rootfs 的共享存储目录 (WorkspaceStorageMount 列表的 JSON), 只对本地工作区生效
    @ColumnInfo("storage_mounts", defaultValue = "[]")
    val storageMounts: String = "[]",
    // 工作区 Shell 命令拦截规则（List<ShellCommandBlockRule> 的 JSON，支持 glob / regex），默认空列表
    @ColumnInfo("shell_block_rules", defaultValue = "[]")
    val shellBlockRules: String = "[]",
    // 云沙箱工作区的配置 (SandboxWorkspaceSettings 的 JSON, API Key 为 Keystore 密文), 其他类型为 null
    @ColumnInfo("sandbox_config")
    val sandboxConfig: String? = null,
    // 当前使用的 sandbox, 首次使用时才创建
    @ColumnInfo("sandbox_id")
    val sandboxId: String? = null,
    // 仅本机前台 workspace_shell 可跳过登录脚本，旧工作区仍以登录模式启动。
    @ColumnInfo("fast_shell", defaultValue = "0")
    val fastShell: Boolean = false,
) {
    fun isSandbox(): Boolean = type == WorkspaceType.SANDBOX.name

    fun isRemote(): Boolean = !capabilities().rootfs

    fun isSsh(): Boolean = type == WorkspaceType.SSH.name

    fun capabilities(): WorkspaceCapabilities =
        runCatching { WorkspaceType.valueOf(type) }.getOrDefault(WorkspaceType.LOCAL).capabilities

    fun sshSettings(): SshWorkspaceSettings? = sshConfig?.let { config ->
        runCatching { JsonInstant.decodeFromString<SshWorkspaceSettings>(config) }.getOrNull()
    }

    fun sandboxSettings(): SandboxWorkspaceSettings? = sandboxConfig?.let { config ->
        runCatching { JsonInstant.decodeFromString<SandboxWorkspaceSettings>(config) }.getOrNull()
    }

    /** 工作区文件目录在执行环境内的绝对路径, 不需要连接即可得到, 供界面展示 */
    fun workspaceDir(): String = when {
        isSsh() -> sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir).workspaceDir } ?: "/"
        isSandbox() -> sandboxSettings()?.let { SandboxWorkspaceBackend.layoutOf(it.workspaceDir).workspaceDir } ?: "/"
        else -> WorkspaceManager.ROOTFS_WORKSPACE_DIR
    }

    fun storageMountList(): List<WorkspaceStorageMount> = runCatching {
        JsonInstant.decodeFromString<List<WorkspaceStorageMount>>(storageMounts)
    }.getOrDefault(emptyList())

    fun shellBlockRuleList(): List<ShellCommandBlockRule> = runCatching {
        JsonInstant.decodeFromString<List<ShellCommandBlockRule>>(shellBlockRules)
    }.getOrDefault(emptyList())

    /** 叠加在全局挂载表之后的工作区自有挂载; 共享存储目录在 Rootfs 内挂到同一路径 */
    fun extraBindMounts(): List<WorkspaceBindMount> =
        if (!capabilities().rootfs) {
            emptyList()
        } else {
            storageMountList().map { mount ->
                WorkspaceBindMount(source = File(mount.path), target = mount.path, writable = mount.writable)
            }
        }

    fun supportsTerminal(): Boolean =
        capabilities().terminal && shellStatus != WorkspaceShellStatus.DISABLED.name

    companion object {
        /** 默认 8MB（与迁移前的硬编码上限一致：老工作区行为零变化） */
        const val DEFAULT_MAX_READ_FILE_BYTES = 8L * 1024 * 1024
    }

    fun toolApprovalOverrides(): Map<String, Boolean> = runCatching {
        JsonInstant.decodeFromString<Map<String, Boolean>>(toolApprovals)
    }.getOrDefault(emptyMap())

    /** 当前生效的国内镜像源配置；从未配置过（或手改坏了 JSON）时返回空配置。 */
    fun packageMirrorSetup(): PackageMirrorSetup = runCatching {
        JsonInstant.decodeFromString<PackageMirrorSetup>(packageMirrors)
    }.getOrDefault(PackageMirrorSetup())

    fun toWorkspace(): Workspace = Workspace(
        id = id,
        name = name,
        root = root,
        shellStatus = runCatching { WorkspaceShellStatus.valueOf(shellStatus) }
            .getOrDefault(WorkspaceShellStatus.DISABLED),
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastAccessAt = lastAccessAt,
    )
}
