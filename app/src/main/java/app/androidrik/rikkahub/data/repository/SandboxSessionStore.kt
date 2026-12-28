package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.db.dao.WorkspaceDAO
import app.androidrik.workspace.sandbox.SandboxIdStore
import app.androidrik.workspace.sandbox.SandboxSessions
import okhttp3.OkHttpClient

internal fun sandboxSessions(dao: WorkspaceDAO, client: OkHttpClient) =
    SandboxSessions(client, object : SandboxIdStore {
        override fun load(workspaceId: String) = dao.getSandboxId(workspaceId)
        override fun save(workspaceId: String, sandboxId: String?) = dao.setSandboxId(workspaceId, sandboxId) == 1
        override fun revision(workspaceId: String) = dao.getSandboxConfig(workspaceId)
    })
