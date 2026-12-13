package app.androidrik.rikkahub.data.files

import app.androidrik.rikkahub.data.model.GroupFileEntry
import app.androidrik.rikkahub.data.model.GroupFileSnapshot
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 群聊工作区、Linux 运行镜像与群技能包共享资源门面（第四轮 P11a 抽出）。
 *
 * 将底层文件系统与镜像仓库从 `ChatToolFactory` 中剥离，使业务服务与工具装配平级依赖同一资源管理器，
 * 消除 `ChatService -> ChatToolFactory.groupWorkspaces / groupLinuxImages / readGroupSkill` 反向耦合。
 */
class GroupWorkspaceManager(
    filesDir: File,
    private val linuxImages: GroupLinuxImageStore? = null,
    private val skillManager: SkillManager? = null,
) {
    internal val workspaces: GroupWorkspaceStore = GroupWorkspaceStore(File(filesDir, "workspaces"))

    internal suspend fun readGroupSkill(name: String): GroupSkillPackage? = withContext(Dispatchers.IO) {
        skillManager?.groupPackage(name)
    }

    suspend fun listLinuxImages(): List<LinuxImageState> =
        requireNotNull(linuxImages).states()

    suspend fun installLinuxImage(input: InputStream): LinuxImageCatalogEntry =
        requireNotNull(linuxImages).install(input)

    suspend fun removeLinuxImage(image: String) {
        requireNotNull(linuxImages).remove(image)
    }

    suspend fun readLinuxImageInfo(image: String): String =
        requireNotNull(linuxImages).withInstalled(image) {
            it.read("sources.json").decodeToString() + "\n\n" + it.read("NOTICE.txt").decodeToString()
        }

    suspend fun ensureLinuxImageInstalled(image: String) {
        requireNotNull(linuxImages).withInstalled(image) { }
    }

    fun linuxImageDisplayName(id: String): String? =
        runCatching { linuxImages?.entry(id)?.manifest?.displayName }.getOrNull()

    suspend fun listFiles(id: Uuid, authorize: suspend () -> Unit = {}): List<GroupFileEntry> =
        workspaces.list(id, authorize)

    suspend fun readFile(id: Uuid, path: String, authorize: suspend () -> Unit = {}): GroupFileSnapshot =
        workspaces.read(id, path, authorize)

    suspend fun writeFile(
        id: Uuid,
        path: String,
        content: String?,
        expected: String?,
        authorize: suspend () -> Unit = {},
    ): GroupFileEntry? = workspaces.write(id, path, content, expected, authorize)

    suspend fun exportWorkspace(id: Uuid, output: OutputStream, authorize: suspend () -> Unit = {}) {
        workspaces.export(id, output, authorize)
    }
}
