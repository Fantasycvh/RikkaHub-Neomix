package app.androidrik.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.flow.Flow
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity

@Dao
interface WorkspaceDAO {
    @Query("SELECT * FROM workspaces ORDER BY updated_at DESC")
    fun listFlow(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces WHERE id = :id")
    suspend fun getById(id: String): WorkspaceEntity?

    /** 任务中心的后台命令卡只有 root、没有工作区 UUID；详情页跳转前用它反查。 */
    @Query("SELECT * FROM workspaces WHERE root = :root LIMIT 1")
    suspend fun getByRoot(root: String): WorkspaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workspace: WorkspaceEntity)

    @Query("SELECT * FROM workspaces")
    suspend fun getAll(): List<WorkspaceEntity>

    @Query("UPDATE workspaces SET shell_status = :shellStatus, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateShellStatus(id: String, shellStatus: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET shell_compatibility_mode = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET fast_shell = :enabled, updated_at = :updatedAt WHERE id = :id AND type = 'LOCAL'")
    suspend fun setFastShell(id: String, enabled: Boolean, updatedAt: Long): Int

    @Query("UPDATE workspaces SET name = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateName(id: String, value: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET name = :name, ssh_config = :value, updated_at = :updatedAt WHERE id = :id AND type = 'SSH'")
    suspend fun updateSsh(id: String, name: String, value: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET max_read_file_bytes = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateMaxReadFileBytes(id: String, value: Long, updatedAt: Long): Int

    @Query("UPDATE workspaces SET tool_approvals = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateToolApprovals(id: String, value: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET shell_block_rules = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateShellBlockRules(id: String, value: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET package_mirrors = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updatePackageMirrors(id: String, value: String, updatedAt: Long): Int

    @Query("UPDATE workspaces SET storage_mounts = :value, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStorageMounts(id: String, value: String, updatedAt: Long): Int

    @Transaction
    suspend fun setToolApproval(id: String, toolName: String, needsApproval: Boolean): Boolean {
        val current = getById(id) ?: return false
        val overrides = current.toolApprovalOverrides() + (toolName to needsApproval)
        return updateToolApprovals(id, JsonInstant.encodeToString(overrides), System.currentTimeMillis()) == 1
    }

    @Transaction
    suspend fun registerRestored(workspace: WorkspaceEntity): Boolean {
        if (getByRoot(workspace.root) != null || getById(workspace.id) != null ||
            getAll().any { it.name.trim() == workspace.name }
        ) return false
        upsert(workspace)
        return true
    }

    // 下面几个在 SandboxSessions 的锁内同步调用, 必须在 IO 线程上
    @Query("SELECT sandbox_id FROM workspaces WHERE id = :id AND type = 'SANDBOX'")
    fun getSandboxId(id: String): String?

    @Query("UPDATE workspaces SET sandbox_id = :sandboxId WHERE id = :id AND type = 'SANDBOX'")
    fun setSandboxId(id: String, sandboxId: String?): Int

    @Query("SELECT sandbox_config FROM workspaces WHERE id = :id AND type = 'SANDBOX'")
    fun getSandboxConfig(id: String): String?

    @Query("UPDATE workspaces SET name = :name, sandbox_config = :config, updated_at = :updatedAt WHERE id = :id AND type = 'SANDBOX'")
    fun updateSandbox(id: String, name: String, config: String, updatedAt: Long): Int

    @Query("DELETE FROM workspaces WHERE id = :id AND type = 'SANDBOX'")
    fun deleteByIdBlocking(id: String): Int

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
