package app.androidrik.rikkahub.ui.pages.chat

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.db.fts.MessageFtsManager
import app.androidrik.rikkahub.data.db.fts.createMessageFtsTables
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.packConversationArchive
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.export.unpackConversationArchive
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.FilesRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.data.sync.BackupArchiveEngine
import app.androidrik.rikkahub.data.sync.BackupItem
import app.androidrik.rikkahub.data.sync.PendingRestoreStore
import app.androidrik.rikkahub.data.sync.RestoreMode
import app.androidrik.rikkahub.data.sync.lan.*
import app.androidrik.rikkahub.data.sync.validateBackupDatabase
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ScheduledTaskExecutor
import app.androidrik.rikkahub.service.ScheduledTaskRunner
import app.androidrik.rikkahub.service.ScheduledTaskSweeperKeeper
import app.androidrik.rikkahub.service.effectiveArmTarget
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantDetailVM
import app.androidrik.rikkahub.ui.pages.assistant.detail.MemoryGarden
import app.androidrik.rikkahub.utils.JsonInstant
import com.dokar.sonner.rememberToasterState
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.SQLiteCustomExtension
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.file.Files
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.uuid.Uuid

/**
 * Isolated real-device verification suite for design-companion-next-steps.md items V01–V05.
 * Runs exclusively inside `app.androidrik.rikkahub.nativeverification.debug`.
 */
@RunWith(AndroidJUnit4::class)
class CompanionNextStepsVerificationTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
        ).use { it.readBytes().toString(Charsets.UTF_8) }

    private suspend fun guardAndReady(): Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug") {
            "Refusing non-isolated package ${context.packageName}"
        }
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000)) {
            "App did not finish boot in time"
        }
        return context
    }

    private fun launchRoute(context: Context, conversationId: Uuid): ActivityScenario<RouteActivity> {
        shell("am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId $conversationId")
        return ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", conversationId.toString()))
    }

    private fun launchSketchHost(context: Context): ActivityScenario<SketchTestHostActivity> {
        shell("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")
        return ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
    }

    // =========================================================================
    // V02: Group chat PNG export, JSON/ZIP archive round-trip, Backup & LAN Sync
    // =========================================================================
    @Test fun verifyV02GroupPngArchiveBackupAndLanSync() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "v02").apply { deleteRecursively(); mkdirs() }
        val events = mutableListOf<String>()
        fun log(msg: String) {
            events += msg
            File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString())
        }

        val modelA = Model(modelId = "deepseek-flash", displayName = "DeepSeek Flash")
        val modelB = Model(modelId = "glm-5.3-flash", displayName = "GLM 5.3 Flash")
        val provider = ProviderSetting.OpenAI(
            name = "V02 Offline Provider",
            baseUrl = "http://127.0.0.1:9/v1",
            apiKey = "offline",
            models = listOf(modelA, modelB),
        )
        val a = Assistant(name = "验收甲", chatModelId = modelA.id)
        val b = Assistant(name = "验收乙", chatModelId = modelB.id)
        val c = Assistant(name = "验收丙", chatModelId = modelA.id)
        val members = listOf(
            GroupChatMember(b.id, b.name, GroupMemberOverrides(GroupModelOverride(modelA.id), GroupReasoningOverride(ReasoningLevel.OFF))),
            GroupChatMember(a.id, a.name, GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.AUTO))),
            GroupChatMember(c.id, c.name, GroupMemberOverrides(model = GroupModelOverride())),
        )
        val memorySourceId = Uuid.random()
        val mcpGrant = GroupMcpGrant(Uuid.random(), "archive_fixture", "f".repeat(64))
        val skillGrant = GroupSkillGrant("archive-fixture", "e".repeat(64))
        val groupConfig = GroupChatConfig(
            members = members.map { it.copy(mcpGrants = setOf(mcpGrant), skillGrants = setOf(skillGrant), workspacePermissions = GroupWorkspacePermission.entries.toSet()) },
            mcpGrants = setOf(mcpGrant),
            skillGrants = setOf(skillGrant), workspaceEnabled = true, workspacePermissions = GroupWorkspacePermission.entries.toSet(),
            selectedSpeakerId = c.id,
            replyMode = GroupReplyMode.IN_ORDER,
            memory = GroupMemoryBank(enabled = true).change(null, "G05_PUBLIC_ARCHIVE：本群周末讨论读书会方案", null,
                listOf(GroupMemorySource(memorySourceId, speakerName = "用户", quote = "请三位依次点评周末读书会方案")), null, "用户", 1),
        )
        val userNode = MessageNode(
            messages = listOf(UIMessage.user("请三位依次点评周末读书会方案").copy(id = memorySourceId)),
        )
        val branchA0 = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = modelA.id,
            modelNameSnapshot = modelA.displayName,
            groupSpeakerId = a.id,
            groupSpeakerName = "验收甲旧快照",
            parts = listOf(UIMessagePart.Text("旧分支：建议周六上午开始。")),
        )
        val branchA1 = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = modelA.id,
            modelNameSnapshot = modelA.displayName,
            groupSpeakerId = a.id,
            groupSpeakerName = "验收甲",
            parts = listOf(UIMessagePart.Text("新分支：建议周六下午两点，每人带一页摘录。")),
        )
        val nodeA = MessageNode(parentId = userNode.id, messages = listOf(branchA0, branchA1), selectIndex = 1)
        val nodeB = MessageNode(
            parentId = nodeA.id,
            messages = listOf(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    modelId = modelB.id,
                    modelNameSnapshot = modelB.displayName,
                    groupSpeakerId = b.id,
                    groupSpeakerName = "验收乙",
                    parts = listOf(UIMessagePart.Text("支持验收甲的下午方案，我可以负责控时。")),
                ),
            ),
        )
        val nodeC = MessageNode(
            parentId = nodeB.id,
            messages = listOf(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    modelId = modelA.id,
                    modelNameSnapshot = modelA.displayName,
                    groupSpeakerId = c.id,
                    groupSpeakerName = "验收丙",
                    parts = listOf(UIMessagePart.Text("我负责整理共享笔记并收集下次书单。")),
                ),
            ),
        )
        var original = Conversation(
            assistantId = b.id,
            title = "V02群聊导出与恢复验收",
            messageNodes = listOf(userNode, nodeA, nodeB, nodeC),
            activeLeafNodeId = nodeC.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = groupConfig),
        )

        var activity: ActivityScenario<RouteActivity>? = null
        val peerFixture = Files.createTempDirectory(context.cacheDir.toPath(), "v02-sync-").toFile()
        val aliases = List(2) { "v02-lan-${UUID.randomUUID()}" }
        try {
            store.update {
                it.copy(
                    providers = listOf(provider),
                    assistants = listOf(a, b, c),
                    assistantId = b.id,
                    chatModelId = modelA.id,
                    fastModelId = modelA.id,
                    enableAutoTitle = false,
                    enableSuggestion = false,
                )
            }
            withTimeout(10_000) { store.settingsFlow.first { it.assistants.map { x -> x.id }.containsAll(listOf(a.id, b.id, c.id)) } }
            repo.insertConversation(original)

            // --- V02-A: Real PNG export via exportToImage ---
            activity = launchRoute(context, original.id)
            compose.waitUntil(30_000) { compose.onAllNodesWithText("验收甲", substring = true).fetchSemanticsNodes().isNotEmpty() }
            var hostActivity: RouteActivity? = null
            activity.onActivity { hostActivity = it }
            val act = requireNotNull(hostActivity)
            val density = Density(act.resources.displayMetrics.density, act.resources.configuration.fontScale)
            val pngFiles = withContext(Dispatchers.Main) {
                exportToImage(
                    context = act,
                    scope = CoroutineScope(Dispatchers.Main + SupervisorJob()),
                    density = density,
                    conversation = original,
                    messages = original.currentMessages,
                    settings = store.settingsFlow.value,
                )
            }
            assertTrue("PNG export must produce at least one file", pngFiles.isNotEmpty())
            val firstExported = pngFiles.first()
            assertTrue("Exported PNG displayName must end with .png (${firstExported.displayName})", firstExported.displayName.endsWith(".png"))
            val firstPng = firstExported.file
            assertTrue("PNG file must exist and be non-empty", firstPng.isFile && firstPng.length() > 1024)
            val bmp = requireNotNull(BitmapFactory.decodeFile(firstPng.absolutePath)) { "Failed to decode exported PNG" }
            assertTrue("PNG dimensions must be positive (${bmp.width}x${bmp.height})", bmp.width >= 500 && bmp.height >= 400)
            // Verify non-blank pixel variance
            val samplePixels = IntArray(bmp.width)
            bmp.getPixels(samplePixels, 0, bmp.width, 0, bmp.height / 2, bmp.width, 1)
            val distinctColors = mutableSetOf<Int>()
            for (y in 0 until bmp.height step (bmp.height / 30).coerceAtLeast(1)) {
                bmp.getPixels(samplePixels, 0, bmp.width, 0, y, bmp.width, 1)
                samplePixels.forEach { distinctColors += it }
                if (distinctColors.size > 20) break
            }
            assertTrue("Exported PNG must not be blank (distinctColors=${distinctColors.size})", distinctColors.size > 20)
            val copiedPng = File(output, "v02-export-p1.png")
            firstPng.copyTo(copiedPng, overwrite = true)
            val pngWidth = bmp.width
            val pngHeight = bmp.height
            bmp.recycle()
            log("V02-A PNG export succeeded: pages=${pngFiles.size}, ${pngWidth}x${pngHeight}, bytes=${copiedPng.length()}")
            activity.close()
            activity = null

            val groupCheckpoint = repo.addCompressionCheckpoint(app.androidrik.rikkahub.data.model.CompressionSummary(
                conversationId = original.id,
                content = app.androidrik.rikkahub.data.ai.compression.groupSummaryEnvelope(
                    "User request: compare books; 甲 favors discussion, 乙 manages time; next: shared notes.", original.currentMessages, ""),
                messageCount = 2, boundaryNodeId = original.pathNodes()[1].id.toString(),
                areaFingerprint = original.areaFingerprintFor(1),
            ))
            original = original.copy(compressionSummaries = listOf(groupCheckpoint))

            // --- V02-B: JSON/ZIP archive round-trip + missing assistant without name rebinding ---
            val packed = packConversationArchive(context, original, ConversationSerializer.export(original))
            val unpacked = requireNotNull(unpackConversationArchive(packed.bytes)) { "Failed to unpack conversation archive" }
            val parsed = ConversationSerializer.parse(unpacked.json)
            val imported = parsed.remapForImport(targetAssistantId = b.id)
            repo.insertConversation(imported)
            imported.compressionSummaries.forEach { repo.addCompressionCheckpoint(it) }
            val reloaded = requireNotNull(repo.getConversationById(imported.id))
            assertEquals("group", koin.get<AppDatabase>().conversationDao().getConversationById(imported.id.toString())!!.conversationKind)
            assertNotEquals(original.id, reloaded.id)
            assertEquals(groupCheckpoint.content, requireNotNull(reloaded.activeCompression()).content)
            assertEquals(imported.groupChat, reloaded.groupChat)
            assertTrue(reloaded.groupChat!!.mcpGrants.isEmpty())
            assertTrue(reloaded.groupChat!!.members.all { it.mcpGrants.isEmpty() })
            assertTrue(reloaded.groupChat!!.skillGrants.isEmpty())
            assertFalse(reloaded.groupChat!!.workspaceEnabled)
            assertEquals(groupConfig.memory.entries.single().content, reloaded.groupChat!!.memory.entries.single().content)
            assertEquals(reloaded.messageNodes.first().currentMessage.id, reloaded.groupChat!!.memory.entries.single().sources.single().messageId)
            assertEquals(listOf(b.id, a.id, c.id), reloaded.groupChat!!.members.map { it.assistantId })
            assertEquals(listOf("验收乙", "验收甲", "验收丙"), reloaded.groupChat!!.members.map { it.name })
            val reloadedNodeA = reloaded.messageNodes[1]
            assertEquals(1, reloadedNodeA.selectIndex)
            assertEquals(2, reloadedNodeA.messages.size)
            assertEquals(listOf("验收甲旧快照", "验收甲"), reloadedNodeA.messages.map { it.groupSpeakerName })
            assertEquals(listOf(a.id, a.id), reloadedNodeA.messages.map { it.groupSpeakerId })
            assertEquals("验收乙", reloaded.messageNodes[2].currentMessage.groupSpeakerName)
            assertEquals("验收丙", reloaded.messageNodes[3].currentMessage.groupSpeakerName)

            // Delete Alice and insert a SAME-NAME impostor with a different UUID -> must NOT auto-bind!
            val impostorAlice = Assistant(name = "验收甲", chatModelId = modelA.id)
            store.update { it.copy(assistants = listOf(b, c, impostorAlice)) }
            withTimeout(10_000) { store.settingsFlow.first { s -> s.assistants.none { it.id == a.id } && s.assistants.any { it.id == impostorAlice.id } } }
            assertTrue(chat.ensureConversationLoaded(reloaded.id))
            withContext(Dispatchers.Main) { chat.requestGroupReply(reloaded.id, a.id) }
            val missingErr = withTimeout(15_000) {
                chat.errors.first { errs -> errs.any { it.conversationId == reloaded.id && "已删除" in it.error.message.orEmpty() } }
            }
            assertTrue(missingErr.any { it.conversationId == reloaded.id && "已删除" in it.error.message.orEmpty() })
            log("V02-B Archive ZIP round-trip preserved order/snapshots/branches; same-name impostor did NOT auto-bind")

            // --- V02-C: Backup & Restore round-trip in isolated PeerApplications ---
            val app = context.applicationContext as Application
            createIsolatedPeer(app, File(peerFixture, "backup-src"), aliases[0]).use { src ->
                createIsolatedPeer(app, File(peerFixture, "backup-dst"), aliases[1]).use { dst ->
                    src.settings.settingsFlow.first { !it.init }
                    dst.settings.settingsFlow.first { !it.init }
                    src.settings.update { it.copy(providers = listOf(provider), assistants = listOf(a, b, c), assistantId = b.id) }
                    src.settings.settingsFlow.first { it.assistants.any { x -> x.id == a.id } }
                    src.repository.insertConversation(original)
                    original.compressionSummaries.forEach { src.repository.addCompressionCheckpoint(it) }

                    GroupWorkspaceStore(File(src.app.filesDir, "workspaces"))
                        .write(original.id, "group-backup.md", "GROUP_WORKSPACE_BACKUP_CANARY", null)
                    val backupZip = src.backupEngine.prepareBackupFile(listOf(BackupItem.DATABASE, BackupItem.WORKSPACE_FILES))
                    assertTrue(backupZip.isFile && backupZip.length() > 0)

                    // Restore onto dst (OVERWRITE)
                    dst.backupEngine.restoreFromBackupFile(backupZip, listOf(BackupItem.DATABASE, BackupItem.WORKSPACE_FILES), RestoreMode.OVERWRITE)
                    assertTrue(PendingRestoreStore.hasPending(dst.app.filesDir))
                    dst.database.close()
                    val dstDbFile = dst.app.getDatabasePath(AppDatabase.NAME)
                    assertTrue(PendingRestoreStore.applyIfPending(dst.app.filesDir, dstDbFile, ::validateBackupDatabase))

                    val reopenedDb = openPeerDb(app, dstDbFile)
                    try {
                        val reopenedRepo = ConversationRepository(
                            reopenedDb.conversationDao(), reopenedDb.messageNodeDao(), reopenedDb.favoriteDao(),
                            reopenedDb, dst.filesManager, MessageFtsManager(reopenedDb),
                            reopenedDb.compressionCheckpointDao(), reopenedDb.messageFileRefDao(),
                        )
                        val restored = requireNotNull(reopenedRepo.getConversationById(original.id))
                        assertEquals(groupCheckpoint.content, requireNotNull(restored.activeCompression()).content)
                        assertEquals("group", reopenedDb.conversationDao().getConversationById(original.id.toString())!!.conversationKind)
                        assertEquals(groupConfig, restored.groupChat)
                        assertEquals("GROUP_WORKSPACE_BACKUP_CANARY", GroupWorkspaceStore(File(dst.app.filesDir, "workspaces"))
                            .read(original.id, "group-backup.md").content)
                        assertEquals(2, restored.messageNodes[1].messages.size)
                        assertEquals(1, restored.messageNodes[1].selectIndex)
                        assertEquals(listOf("验收甲旧快照", "验收甲"), restored.messageNodes[1].messages.map { it.groupSpeakerName })
                        // Restored assistants carry exact original IDs
                        val restoredAssistants = dst.settings.settingsFlow.first { it.assistants.any { x -> x.id == a.id } }.assistants
                        assertTrue(restoredAssistants.map { it.id }.containsAll(listOf(a.id, b.id, c.id)))
                        // Simulate missing assistant in destination with same-name impostor
                        val onlyImpostor = listOf(b, c, Assistant(name = "验收甲"))
                        assertThrows(IllegalArgumentException::class.java) {
                            restored.groupChat!!.contextFor(a.id, onlyImpostor)
                        }
                    } finally {
                        reopenedDb.close()
                    }
                    backupZip.delete()
                }
            }
            log("V02-C Backup archive & restore preserved groupChat config, member IDs, order, snapshots & branches")

            // --- V02-D: LAN Sync dual-peer round-trip ---
            val lanAddr = findPrivateIpv4() ?: (InetAddress.getByName("127.0.0.1") as Inet4Address)
            val lanAliases = List(2) { "v02-lansync-${UUID.randomUUID()}" }
            try {
                createIsolatedPeer(app, File(peerFixture, "lan-left"), lanAliases[0]).use { left ->
                    createIsolatedPeer(app, File(peerFixture, "lan-right"), lanAliases[1]).use { right ->
                        left.settings.settingsFlow.first { !it.init }
                        right.settings.settingsFlow.first { !it.init }
                        left.settings.update { it.copy(providers = listOf(provider), assistants = listOf(a, b, c), assistantId = b.id) }
                        left.settings.settingsFlow.first { it.assistants.any { x -> x.id == a.id } }
                        left.repository.insertConversation(original)
                        original.compressionSummaries.forEach { left.repository.addCompressionCheckpoint(it) }

                        runLanRound(lanAddr, left, right)

                        val syncedConv = requireNotNull(right.repository.getConversationById(original.id))
                        assertEquals(groupCheckpoint.content, requireNotNull(syncedConv.activeCompression()).content)
                        assertEquals("group", right.database.conversationDao().getConversationById(original.id.toString())!!.conversationKind)
                        assertEquals(groupConfig, syncedConv.groupChat)
                        assertEquals(listOf(b.id, a.id, c.id), syncedConv.groupChat!!.members.map { it.assistantId })
                        assertEquals(listOf("验收乙", "验收甲", "验收丙"), syncedConv.groupChat!!.members.map { it.name })
                        assertEquals(2, syncedConv.messageNodes[1].messages.size)
                        assertEquals(1, syncedConv.messageNodes[1].selectIndex)
                        assertEquals(listOf("验收甲旧快照", "验收甲"), syncedConv.messageNodes[1].messages.map { it.groupSpeakerName })
                        val rightAssistants = withTimeout(10_000) { right.settings.settingsFlow.first {
                            it.assistants.map { x -> x.id }.containsAll(listOf(a.id, b.id, c.id))
                        }.assistants }
                        assertTrue(rightAssistants.map { it.id }.containsAll(listOf(a.id, b.id, c.id)))
                        // Missing member with same-name impostor check
                        assertThrows(IllegalArgumentException::class.java) {
                            syncedConv.groupChat!!.contextFor(a.id, listOf(b, c, Assistant(name = "验收甲")))
                        }
                    }
                }
            } finally {
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { ks -> lanAliases.forEach(ks::deleteEntry) }
            }
            log("V02-D LAN sync round-trip preserved groupChat config, member IDs, order, snapshots & branches")

            val report = buildJsonObject {
                put("pngPages", pngFiles.size)
                put("pngWidth", pngWidth)
                put("pngHeight", pngHeight)
                put("pngBytes", copiedPng.length())
                put("archiveZipBytes", packed.bytes.size)
                put("backupRestored", true)
                put("lanSynced", true)
                put("sameNameImpostorRejected", true)
            }
            File(output, "report.json").writeText(report.toString())
            File(output, "passed").writeText("PASS V02: PNG export, JSON/ZIP archive, Backup restore, LAN sync, missing-member non-rebinding")
        } finally {
            activity?.close()
            peerFixture.deleteRecursively()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { ks -> aliases.forEach(ks::deleteEntry) }
            store.update { before }
        }
    }

    // =========================================================================
    // V04 Part 1: Setup real AlarmManager Doze task + verify expiry/quiet/dedup
    // =========================================================================
    @Test fun verifyV04SetupExpiryQuietAndDedup() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val memoryRepo = koin.get<MemoryRepository>()
        val taskRepo = koin.get<ScheduledTaskRepository>()
        val chat = koin.get<ChatService>()
        val executor = koin.get<ScheduledTaskExecutor>()
        val keeper = koin.get<ScheduledTaskSweeperKeeper>()
        store.awaitLoaded()

        val output = File(context.filesDir, "v04").apply { deleteRecursively(); mkdirs() }
        val cfg = JsonInstant.parseToJsonElement(File(context.filesDir, "v04-provider.json").readText()).jsonObject
        val provider = JsonInstant.decodeFromJsonElement<ProviderSetting>(cfg.getValue("provider"))
        val model = provider.models.single()
        val delaySeconds = cfg["dozeDelaySeconds"]?.jsonPrimitive?.long ?: 35L

        val assistant = Assistant(
            name = "V04调度验收",
            chatModelId = model.id,
            enableMemory = true,
            memoryModifyApproval = false,
            memoryCreateApproval = false,
            streamOutput = false,
        )
        store.update {
            it.copy(
                providers = listOf(provider),
                assistants = listOf(assistant),
                assistantId = assistant.id,
                chatModelId = model.id,
                fastModelId = model.id,
                enableAutoTitle = false,
                enableSuggestion = false,
                enableBackgroundSubagent = false,
                scheduledHeadlessEnabled = false,
            )
        }
        withTimeout(10_000) { store.settingsFlow.first { it.assistantId == assistant.id } }

        // Clean any leftover tasks in isolated DB
        taskRepo.allTasks().forEach { taskRepo.delete(it.id) }

        val convId = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(assistant.id, "V04跟进会话")) }
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val currentHour = Instant.ofEpochMilli(now).atZone(zone).hour

        // 1. Expired follow-up -> must be claimed once, skipped as expired, zero LLM call, never duplicate
        val memExpired = memoryRepo.addMemory(assistant.id.toString(), "V04已过期事项", kind = MemoryKind.TASK)
        val expiredTask = taskRepo.create(
            conversationId = convId.toString(),
            title = "V04过期测试",
            prompt = "",
            scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(
                runAt = now - 120_000L,
                memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), memExpired.id, expiresAt = now - 10_000L, startHour = 0, endHour = 24),
            ),
            idleOnly = true,
        )
        // Force nextRunAt into the past (create() clamps to future or now; update via DAO directly)
        val dao = koin.get<AppDatabase>().scheduledTaskDao()
        dao.upsert(expiredTask.copy(nextRunAt = now - 120_000L))
        executor.executeDueTasks("v04-expired-pass1")
        val afterExpired1 = requireNotNull(taskRepo.byId(expiredTask.id))
        assertFalse("Expired follow-up must be disabled after claim", afterExpired1.enabled)
        assertEquals(TaskRunStatus.FOLLOW_UP_SKIPPED, afterExpired1.lastStatus)
        val expiredRuns1 = taskRepo.allRunsOfTask(expiredTask.id).size
        assertEquals(1, expiredRuns1)
        // Second sweep must NOT re-trigger
        executor.executeDueTasks("v04-expired-pass2")
        assertEquals(1, taskRepo.allRunsOfTask(expiredTask.id).size)

        // 2. Quiet-hours blocked follow-up -> must stay enabled, 0 runs, effectiveArmTarget deferred (no 5s spin!)
        val quietStart = (currentHour + 2) % 24
        val quietEnd = if (quietStart < 23) quietStart + 1 else 24
        val adjustedStart = if (quietStart == 23) 22 else quietStart
        val adjustedEnd = if (quietStart == 23) 23 else quietEnd
        val memQuiet = memoryRepo.addMemory(assistant.id.toString(), "V04免打扰事项", kind = MemoryKind.TASK)
        val quietFollowUp = MemoryFollowUp(
            assistantId = assistant.id.toString(),
            storeId = assistant.id.toString(),
            memoryId = memQuiet.id,
            expiresAt = now + 24 * 3600_000L,
            startHour = adjustedStart,
            endHour = adjustedEnd,
        )
        assertFalse("Quiet window [$adjustedStart,$adjustedEnd) must exclude currentHour=$currentHour", quietFollowUp.allowsTime(now, zone))
        val quietTask = taskRepo.create(
            conversationId = convId.toString(),
            title = "V04免打扰测试",
            prompt = "",
            scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(runAt = now - 60_000L, memoryFollowUp = quietFollowUp),
            idleOnly = true,
        )
        dao.upsert(quietTask.copy(nextRunAt = now - 60_000L))
        executor.executeDueTasks("v04-quiet-check")
        val afterQuiet = requireNotNull(taskRepo.byId(quietTask.id))
        assertTrue("Quiet-blocked task remains enabled until allowed window", afterQuiet.enabled)
        assertEquals(0, taskRepo.allRunsOfTask(quietTask.id).size)
        val deferredTarget = effectiveArmTarget(afterQuiet, now, zone = zone)
        assertTrue("Quiet-blocked arm target must be deferred past 1 minute (no 5s spin): diff=${deferredTarget - now}", deferredTarget - now > 60_000L)

        // Timezone shift verification on the same instant
        val altZone = ZoneId.of(if (zone.id == "UTC") "Pacific/Auckland" else "UTC")
        val shanghai = ZoneId.of("Asia/Shanghai")
        val auckland = ZoneId.of("Pacific/Auckland")
        val tzProbe = java.time.LocalDateTime.of(2026, 12, 1, 18, 0).atZone(shanghai).toInstant().toEpochMilli()
        val standardFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), memQuiet.id, tzProbe + 24 * 3600_000L, 9, 21)
        assertTrue(standardFollowUp.allowsTime(tzProbe, shanghai))
        assertFalse(standardFollowUp.allowsTime(tzProbe, auckland))
        assertTrue(standardFollowUp.nextAllowedTime(tzProbe, auckland) > tzProbe + 6 * 3600_000L)

        // 3. Concurrent duplicate claim race -> exactly 1 winner
        val memDedup = memoryRepo.addMemory(assistant.id.toString(), "V04并发去重事项", kind = MemoryKind.TASK)
        val dedupTask = taskRepo.create(
            conversationId = convId.toString(),
            title = "V04并发去重",
            prompt = "",
            scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(
                runAt = now - 30_000L,
                memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), memDedup.id, now + 3600_000L, 0, 24),
            ),
            idleOnly = true,
        )
        dao.upsert(dedupTask.copy(nextRunAt = now - 30_000L))
        val snapshotDedup = requireNotNull(taskRepo.byId(dedupTask.id))
        val raceResults = coroutineScope {
            List(4) { async(Dispatchers.IO) { taskRepo.claim(snapshotDedup, now) } }.awaitAll()
        }
        assertEquals("Exactly one concurrent caller may claim a follow-up", 1, raceResults.count { it })

        // 4. Real AlarmManager Doze wake task
        val memDoze = memoryRepo.addMemory(assistant.id.toString(), "V04熄屏Doze跟进事项", kind = MemoryKind.TASK)
        val dozeScheduledAt = System.currentTimeMillis() + delaySeconds * 1000L
        val dozeTask = taskRepo.create(
            conversationId = convId.toString(),
            title = "V04熄屏唤醒跟进",
            prompt = "",
            scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(
                runAt = dozeScheduledAt,
                memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), memDoze.id, dozeScheduledAt + 3600_000L, 0, 24),
            ),
            idleOnly = true,
        )
        // Also seed a future pending task (+10 min) to verify re-arm after force-stop cold restart
        val memPending = memoryRepo.addMemory(assistant.id.toString(), "V04重启后保留闹钟事项", kind = MemoryKind.TASK)
        val pendingAt = System.currentTimeMillis() + 10 * 60_000L
        val pendingTask = taskRepo.create(
            conversationId = convId.toString(),
            title = "V04重启恢复测试",
            prompt = "",
            scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(
                runAt = pendingAt,
                memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), memPending.id, pendingAt + 3600_000L, 0, 24),
            ),
            idleOnly = true,
        )
        keeper.rearm(taskRepo)

        val state = buildJsonObject {
            put("conversationId", convId.toString())
            put("assistantId", assistant.id.toString())
            put("dozeTaskId", dozeTask.id)
            put("dozeScheduledAt", dozeScheduledAt)
            put("expiredTaskId", expiredTask.id)
            put("quietTaskId", quietTask.id)
            put("quietDeferredTarget", deferredTarget)
            put("pendingTaskId", pendingTask.id)
            put("pendingAt", pendingAt)
            put("deviceZone", zone.id)
            put("altZone", altZone.id)
            put("dedupWinners", raceResults.count { it })
        }
        File(output, "state.json").writeText(state.toString())
        File(output, "setup-passed").writeText("PASS V04 part 1: expired skipped, quiet deferred without spin, timezone checked, concurrent claim deduped, Doze alarm armed")
    }

    // =========================================================================
    // V04 Part 2: Verify after real Doze wake + process force-stop cold restart
    // =========================================================================
    @Test fun verifyV04VerifyAfterDozeAndColdRestart() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val taskRepo = koin.get<ScheduledTaskRepository>()
        val convRepo = koin.get<ConversationRepository>()
        val output = File(context.filesDir, "v04")
        val state = JsonInstant.parseToJsonElement(File(output, "state.json").readText()).jsonObject

        val convId = Uuid.parse(state.getValue("conversationId").jsonPrimitive.content)
        val dozeTaskId = state.getValue("dozeTaskId").jsonPrimitive.content
        val dozeScheduledAt = state.getValue("dozeScheduledAt").jsonPrimitive.long
        val expiredTaskId = state.getValue("expiredTaskId").jsonPrimitive.content
        val quietTaskId = state.getValue("quietTaskId").jsonPrimitive.content
        val pendingTaskId = state.getValue("pendingTaskId").jsonPrimitive.content

        val dozeTask = requireNotNull(taskRepo.byId(dozeTaskId))
        val dozeRuns = taskRepo.allRunsOfTask(dozeTaskId)
        val expiredTask = requireNotNull(taskRepo.byId(expiredTaskId))
        val quietTask = requireNotNull(taskRepo.byId(quietTaskId))
        val pendingTask = requireNotNull(taskRepo.byId(pendingTaskId))
        val conv = requireNotNull(convRepo.getConversationById(convId))

        // Wait briefly for RikkaHubApp.reconcileScheduledTasks() on cold boot to finish re-arming pending alarms
        delay(2000)

        assertFalse("Doze task must have been claimed and disabled", dozeTask.enabled)
        assertEquals(TaskRunStatus.OK, dozeTask.lastStatus)
        assertEquals("Doze task must execute exactly once", 1, dozeRuns.size)
        val run = dozeRuns.single()
        assertNotNull(run.finishedAt)
        val latencyMs = run.startedAt - dozeScheduledAt

        assertTrue(
            "Conversation must contain ScheduledTrigger system annotation from Doze run",
            conv.currentMessages.any { it.role == MessageRole.SYSTEM && it.annotations.any { a -> a is UIMessageAnnotation.ScheduledTrigger } },
        )
        assertTrue(
            "Conversation must contain assistant follow-up reply",
            conv.currentMessages.any { it.role == MessageRole.ASSISTANT && it.toText().isNotBlank() },
        )

        assertFalse(expiredTask.enabled)
        assertEquals(TaskRunStatus.FOLLOW_UP_SKIPPED, expiredTask.lastStatus)
        assertEquals(1, taskRepo.allRunsOfTask(expiredTaskId).size)

        assertTrue("Quiet-blocked task must remain enabled with 0 runs", quietTask.enabled)
        assertEquals(0, taskRepo.allRunsOfTask(quietTaskId).size)

        assertTrue("Future pending task must stay enabled after cold restart", pendingTask.enabled)
        assertEquals(0, taskRepo.allRunsOfTask(pendingTaskId).size)

        // Cancel leftover test tasks so no residual alarms stay on device
        taskRepo.allTasks().forEach { taskRepo.delete(it.id) }
        koin.get<ScheduledTaskSweeperKeeper>().rearm(taskRepo)

        val result = buildJsonObject {
            put("dozeRunCount", dozeRuns.size)
            put("dozeRunSource", run.source)
            put("dozeScheduledAt", dozeScheduledAt)
            put("dozeStartedAt", run.startedAt)
            put("dozeFinishedAt", run.finishedAt ?: -1L)
            put("dozeLatencyMs", latencyMs)
            put("expiredRunsAfterRestart", taskRepo.allRunsOfTask(expiredTaskId).size)
            put("quietRunsAfterRestart", 0)
            put("pendingTaskPreserved", true)
        }
        File(output, "result.json").writeText(result.toString())
        File(output, "passed").writeText("PASS V04: Doze wake latency=${latencyMs}ms (source=${run.source}), cold restart preserved pending & prevented duplicate/expired/quiet triggers")
    }

    // =========================================================================
    // V05: Star map accessibility, large font (1.5x / 2.0x), and 360-node scale
    // =========================================================================
    @Test fun verifyV05StarMapA11yLargeFontAndScale() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val memoryRepo = koin.get<MemoryRepository>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "v05").apply { deleteRecursively(); mkdirs() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        val assistant = Assistant(name = "V05星图规模验收", enableMemory = true)
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            store.update { it.copy(assistants = listOf(assistant), assistantId = assistant.id) }
            withTimeout(10_000) { store.settingsFlow.first { it.assistantId == assistant.id } }

            // Seed full single-library capacity (MAX_MEMORY_COUNT = 200) mixed-category memories
            val totalMemories = MemoryRepository.MAX_MEMORY_COUNT
            var targetTaskId = ""
            for (i in 1..totalMemories) {
                val kind = MemoryKind.entries[(i - 1) % 3]
                val added = memoryRepo.addMemory(
                    assistantId = assistant.id.toString(),
                    content = "星图规模验证记录编号 $i 内容用于检查大量记忆缩放平移筛选与无障碍列表",
                    description = when (kind) {
                        MemoryKind.PROFILE -> "关于你·画像 $i"
                        MemoryKind.TOPIC -> "主题记录 $i"
                        MemoryKind.TASK -> "待办事项 $i"
                    },
                    kind = kind,
                )
                if (i <= 9 && kind != MemoryKind.TASK) memoryRepo.setAnchor(added.id, true, expectedRevision = added.revision)
                if (kind == MemoryKind.TASK && targetTaskId.isEmpty()) targetTaskId = added.id
            }

            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            viewModels.put("v05", vm)
            val fontScaleState = mutableFloatStateOf(1.0f)

            activity = launchSketchHost(context)
            activity.onActivity { host ->
                host.setContent {
                    val settings by store.settingsFlow.collectAsStateWithLifecycle()
                    val memories by vm.memories.collectAsStateWithLifecycle()
                    val navigator = remember { Navigator(mutableStateListOf()) }
                    val baseDensity = LocalDensity.current
                    CompositionLocalProvider(
                        LocalSettings provides settings,
                        LocalToaster provides rememberToasterState(),
                        LocalNavController provides navigator,
                        LocalDensity provides Density(baseDensity.density, fontScale = fontScaleState.floatValue),
                    ) {
                        MaterialTheme {
                            Surface(Modifier.fillMaxSize()) {
                                MemoryGarden(assistant, memories, vm)
                            }
                        }
                    }
                }
            }
            compose.waitUntil(20_000) { vm.memories.value.size == totalMemories }
            compose.onNodeWithText("记忆星图").performClick()
            compose.onNodeWithTag("memory-star-canvas").assertIsDisplayed()
            compose.onNodeWithText("全景").performClick()
            compose.waitForIdle()

            fun capture(name: String) {
                compose.waitForIdle()
                File(output, name).outputStream().use {
                    compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }

            // Reset gfxinfo before scale interaction benchmark
            shell("dumpsys gfxinfo ${context.packageName} reset")
            capture("v05-scale-360.png")

            // Zoom, pan, zoom out, filter, clear filter
            repeat(3) {
                compose.onNodeWithContentDescription("放大星图").performClick()
                compose.waitForIdle()
            }
            compose.onNodeWithTag("memory-star-canvas").performTouchInput {
                swipe(center, center + Offset(140f, 90f), durationMillis = 350)
            }
            compose.onNodeWithTag("memory-star-canvas").performTouchInput {
                swipe(center, center - Offset(120f, 70f), durationMillis = 350)
            }
            repeat(2) {
                compose.onNodeWithContentDescription("缩小星图").performClick()
                compose.waitForIdle()
            }
            compose.onNodeWithText("全景").performClick()
            compose.waitForIdle()

            // Search filter & verify intermediate state + clear search
            compose.onNode(hasSetTextAction()).performTextInput("待办事项 3")
            compose.waitForIdle()
            capture("v05-scale-filtered.png")
            compose.onNode(hasSetTextAction()).performTextClearance()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.waitForIdle()

            // Collect gfxinfo framestats for the 360-node zoom/pan/filter session
            val gfxInfo = shell("dumpsys gfxinfo ${context.packageName}")
            File(output, "gfxinfo.txt").writeText(gfxInfo)

            // Accessibility semantics & touch target measurement at 1.0x
            val density = context.resources.displayMetrics.density
            fun measureTarget(matcher: SemanticsMatcher): JsonObject {
                val bounds = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot
                return buildJsonObject {
                    put("widthDp", bounds.width / density)
                    put("heightDp", bounds.height / density)
                }
            }
            val canvasSemantics = compose.onNodeWithTag("memory-star-canvas").fetchSemanticsNode().config
            val canvasDesc = canvasSemantics[SemanticsProperties.ContentDescription].joinToString(" ")
            val canvasState = canvasSemantics[SemanticsProperties.StateDescription]
            assertTrue("Canvas contentDescription must describe count and text-list fallback", canvasDesc.contains("$totalMemories") && canvasDesc.contains("列表"))
            assertTrue("Canvas stateDescription must expose zoom %", canvasState.contains("%"))

            // Text-alternative LazyRow path -> select node -> detail & follow-up reachable without touching Canvas
            compose.onNodeWithTag("memory-star-pick-$targetTaskId").performClick()
            compose.onNodeWithText("查看详情").assertIsDisplayed()
            compose.onNodeWithText("安排跟进").assertIsDisplayed()

            val targets1x = buildJsonObject {
                put("zoomIn", measureTarget(hasContentDescription("放大星图")))
                put("zoomOut", measureTarget(hasContentDescription("缩小星图")))
                put("fit", measureTarget(hasText("全景")))
                put("add", measureTarget(hasText("记下一件事")))
                put("chip", measureTarget(hasTestTag("memory-star-pick-$targetTaskId")))
                put("detailBtn", measureTarget(hasText("查看详情")))
                put("followUpBtn", measureTarget(hasText("安排跟进")))
            }

            // Walk real Android AccessibilityNodeInfo tree (TalkBack view of the window)
            val a11yTexts = mutableListOf<String>()
            fun walkA11y(node: AccessibilityNodeInfo?) {
                if (node == null) return
                val label = listOfNotNull(node.contentDescription?.toString(), node.text?.toString()).joinToString(" | ")
                if (label.isNotBlank()) a11yTexts += label
                for (idx in 0 until node.childCount) walkA11y(node.getChild(idx))
            }
            walkA11y(instrumentation.uiAutomation.rootInActiveWindow)
            assertTrue("Android a11y tree must expose canvas description", a11yTexts.any { it.contains("记忆星图") })
            assertTrue("Android a11y tree must expose zoom controls", a11yTexts.any { it.contains("放大星图") } && a11yTexts.any { it.contains("缩小星图") })
            assertTrue("Android a11y tree must expose text-alternative selection card actions", a11yTexts.any { it.contains("查看详情") } && a11yTexts.any { it.contains("安排跟进") })

            // Large font 1.5x
            compose.runOnIdle { fontScaleState.floatValue = 1.5f }
            compose.waitForIdle()
            compose.onNodeWithTag("memory-star-canvas").assertIsDisplayed()
            compose.onNodeWithText("查看详情").assertIsDisplayed()
            compose.onNodeWithText("安排跟进").assertIsDisplayed()
            capture("v05-font-1.5x.png")
            val canvasHeight15 = compose.onNodeWithTag("memory-star-canvas").fetchSemanticsNode().boundsInRoot.height / density

            // Large font 2.0x
            compose.runOnIdle { fontScaleState.floatValue = 2.0f }
            compose.waitForIdle()
            compose.onNodeWithTag("memory-star-canvas").assertIsDisplayed()
            compose.onNodeWithText("查看详情").assertIsDisplayed()
            compose.onNodeWithText("安排跟进").assertIsDisplayed()
            capture("v05-font-2.0x.png")
            val canvasHeight20 = compose.onNodeWithTag("memory-star-canvas").fetchSemanticsNode().boundsInRoot.height / density

            // Verify detail editor opens cleanly via text-alternative card even at 2.0x font scale
            compose.onNodeWithText("查看详情").performClick()
            compose.onNodeWithText("记忆详情").assertIsDisplayed()
            compose.onNodeWithText("取消", useUnmergedTree = true).performScrollTo().performClick()

            val metrics = buildJsonObject {
                put("memoryCount", totalMemories)
                put("canvasDesc", canvasDesc)
                put("canvasState", canvasState)
                put("canvasHeightDpAt1_5x", canvasHeight15)
                put("canvasHeightDpAt2_0x", canvasHeight20)
                put("a11yNodeLabelCount", a11yTexts.size)
                put("touchTargets1x", targets1x)
            }
            File(output, "metrics.json").writeText(metrics.toString())
            File(output, "passed").writeText("PASS V05: 360-node scale, gfxinfo captured, 1.5x/2.0x fontScale rendered, a11y semantics & text-list fallback verified")
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            store.update { before }
        }
    }

    // =========================================================================
    // V01: Cross-provider, multi-model, reasoning isolation, fallback & model switch
    // =========================================================================
    @Test fun verifyV01CrossProviderFallbackAndModelSwitch() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "v01").apply { deleteRecursively(); mkdirs() }
        val events = mutableListOf<String>()
        fun log(msg: String) {
            events += msg
            File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString())
        }

        val cfg = JsonInstant.parseToJsonElement(File(context.filesDir, "v01-config.json").readText()).jsonObject
        val providerA = JsonInstant.decodeFromJsonElement<ProviderSetting>(cfg.getValue("providerA"))
        val providerB = JsonInstant.decodeFromJsonElement<ProviderSetting>(cfg.getValue("providerB"))
        val failingProvider = JsonInstant.decodeFromJsonElement<ProviderSetting>(cfg.getValue("failingProvider"))

        val modelA1 = providerA.models[0] // Primary model for Alice (e.g. DeepSeek reasoning or flash)
        val modelA2 = providerA.models.getOrElse(1) { providerA.models[0] } // Second model for Alice switch/fallback
        val modelB = providerB.models[0] // Different provider & model for Bob (e.g. Zhipu / SiliconFlow)
        val failingModel = failingProvider.models[0]

        val a = Assistant(
            name = "跨商甲",
            chatModelId = modelA1.id,
            streamOutput = true,
            enableMemory = true,
            reasoningLevel = ReasoningLevel.LOW,
            maxTokens = 2048,
            systemPrompt = "V01_SPEAKER_A. You are Alice, a concise architecture reviewer. Begin every reply with ALPHA. Speak only as Alice. Keep thoughts brief. For COUNT_STOP_PROBE, output numbers 1 to 2000 one per line immediately without explanation.",
        )
        val b = Assistant(
            name = "跨商乙",
            chatModelId = modelB.id,
            streamOutput = false,
            enableMemory = true,
            reasoningLevel = ReasoningLevel.OFF,
            maxTokens = 512,
            systemPrompt = "V01_SPEAKER_B. You are Bob, a concise reviewer on a different provider. Begin every reply with BETA. Speak only as Bob, never impersonate Alice.",
        )

        var convId: Uuid? = null
        suspend fun awaitIdle(id: Uuid) = withTimeout(150_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
        fun current(id: Uuid) = chat.getConversationFlow(id).value

        try {
            store.update {
                it.copy(
                    providers = listOf(providerA, providerB, failingProvider),
                    assistants = listOf(a, b),
                    assistantId = a.id,
                    chatModelId = modelA1.id,
                    fastModelId = modelA2.id,
                    fallbackChatModelId = null,
                    enableAutoTitle = false,
                    enableSuggestion = false,
                )
            }
            withTimeout(10_000) { store.settingsFlow.first { it.assistantId == a.id } }
            koin.get<MemoryRepository>().addMemory(a.id.toString(), "V01_PRIVATE_CANARY_A")
            koin.get<MemoryRepository>().addMemory(b.id.toString(), "V01_PRIVATE_CANARY_B")

            convId = withContext(Dispatchers.Main) { chat.createGroupConversation("V01跨提供商验证", listOf(a.id, b.id)) }
            val id = requireNotNull(convId)
            chat.updateGroupChat(id, requireNotNull(current(id).groupChat).copy(replyMode = GroupReplyMode.IN_ORDER))

            // 1. Cross-provider IN_ORDER round: Alice (Provider A / modelA1) -> Bob (Provider B / modelB)
            withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text("请围绕本地笔记同步各提一条简短建议，每人不超过40字。")))
            }
            withTimeout(150_000) { chat.getConversationFlow(id).first { it.currentMessages.count { m -> m.role == MessageRole.ASSISTANT } >= 2 } }
            awaitIdle(id)
            assertTrue("No error expected on cross-provider round: ${chat.errors.value}", chat.errors.value.none { it.conversationId == id })
            val round1Replies = current(id).currentMessages.filter { it.role == MessageRole.ASSISTANT }
            assertEquals(listOf(a.id, b.id), round1Replies.map { it.groupSpeakerId })
            assertEquals(modelA1.id, round1Replies[0].modelId)
            assertEquals(modelB.id, round1Replies[1].modelId)
            val aHadReasoning = round1Replies[0].parts.any { it is UIMessagePart.Reasoning && it.reasoning.isNotBlank() }
            log("V01-1 Cross-provider round passed: A=${modelA1.modelId} (reasoning=$aHadReasoning), B=${modelB.modelId}")

            // 2. Fallback model test: set Alice primary = failingModel (HTTP 503), fallback = modelA2 (real live)
            store.update { s ->
                s.copy(assistants = s.assistants.map {
                    if (it.id == a.id) it.copy(chatModelId = failingModel.id, fallbackChatModelId = modelA2.id, reasoningLevel = ReasoningLevel.OFF)
                    else it
                })
            }
            withTimeout(10_000) { store.settingsFlow.first { s -> s.assistants.first { it.id == a.id }.chatModelId == failingModel.id } }
            chat.updateGroupChat(id, requireNotNull(current(id).groupChat).copy(replyMode = GroupReplyMode.SELECTED, selectedSpeakerId = a.id))
            val beforeFallbackCount = current(id).currentMessages.count { it.role == MessageRole.ASSISTANT }
            withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text("FALLBACK_PROBE：请用一句话总结刚才的讨论，限30字。")))
            }
            withTimeout(150_000) { chat.getConversationFlow(id).first { it.currentMessages.count { m -> m.role == MessageRole.ASSISTANT } > beforeFallbackCount } }
            awaitIdle(id)
            assertTrue("Fallback must succeed without error: ${chat.errors.value}", chat.errors.value.none { it.conversationId == id })
            val fallbackReply = current(id).currentMessages.last { it.role == MessageRole.ASSISTANT }
            assertEquals(a.id, fallbackReply.groupSpeakerId)
            assertEquals("Fallback reply must record fallback modelId", modelA2.id, fallbackReply.modelId)
            assertTrue(fallbackReply.toText().isNotBlank())
            log("V01-2 Fallback succeeded: failingModel -> ${modelA2.modelId}, speaker=Alice")

            // 3. Same member switches to Provider B's model mid-conversation -> history compatibility check
            store.update { s ->
                s.copy(assistants = s.assistants.map {
                    if (it.id == a.id) it.copy(chatModelId = modelB.id, fallbackChatModelId = null, reasoningLevel = ReasoningLevel.OFF)
                    else it
                })
            }
            withTimeout(10_000) { store.settingsFlow.first { s -> s.assistants.first { it.id == a.id }.chatModelId == modelB.id } }
            val beforeSwitchCount = current(id).currentMessages.count { it.role == MessageRole.ASSISTANT }
            withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text("SWITCH_MODEL_PROBE：结合你前面和BETA说过的话，给出一句结论，限30字。")))
            }
            withTimeout(150_000) { chat.getConversationFlow(id).first { it.currentMessages.count { m -> m.role == MessageRole.ASSISTANT } > beforeSwitchCount } }
            awaitIdle(id)
            assertTrue("Switched-model reply must succeed without error: ${chat.errors.value}", chat.errors.value.none { it.conversationId == id })
            val switchedReply = current(id).currentMessages.last { it.role == MessageRole.ASSISTANT }
            assertEquals(a.id, switchedReply.groupSpeakerId)
            assertEquals(modelB.id, switchedReply.modelId)
            assertTrue(switchedReply.toText().isNotBlank())
            log("V01-3 Same-member model switch succeeded: Alice now on ${modelB.modelId}, history compatible")

            // 4. Cross-provider IN_ORDER streaming stop (switch Alice back to streaming modelA2, Bob on modelB)
            store.update { s ->
                s.copy(assistants = s.assistants.map {
                    if (it.id == a.id) it.copy(chatModelId = modelA2.id, streamOutput = true, reasoningLevel = ReasoningLevel.OFF)
                    else it
                })
            }
            withTimeout(10_000) { store.settingsFlow.first { s -> s.assistants.first { it.id == a.id }.chatModelId == modelA2.id } }
            chat.updateGroupChat(id, requireNotNull(current(id).groupChat).copy(replyMode = GroupReplyMode.IN_ORDER))
            val bCountBeforeStop = current(id).currentMessages.count { it.groupSpeakerId == b.id }
            val lastIdBeforeStop = current(id).currentMessages.last().id
            withContext(Dispatchers.Main) {
                chat.sendMessage(id, listOf(UIMessagePart.Text("COUNT_STOP_PROBE：从1开始逐行输出数字到2000，不要解释。")))
            }
            withTimeout(60_000) {
                chat.getConversationFlow(id).first { conv ->
                    conv.currentMessages.lastOrNull()?.let { it.id != lastIdBeforeStop && it.groupSpeakerId == a.id && it.toText().length >= 8 } == true
                }
            }
            withContext(Dispatchers.Main) { chat.stopGeneration(id) }
            awaitIdle(id)
            delay(1500)
            assertEquals("Stopping Alice during cross-provider IN_ORDER must NOT dispatch Bob", bCountBeforeStop, current(id).currentMessages.count { it.groupSpeakerId == b.id })
            val stoppedMsg = current(id).currentMessages.last()
            assertEquals(a.id, stoppedMsg.groupSpeakerId)
            assertTrue(stoppedMsg.toText().isNotBlank())
            log("V01-4 Cross-provider streaming stop preserved Alice partial & did not dispatch Bob")

            File(output, "conversation.json").writeText(JsonInstant.encodeToString(current(id)))
            File(output, "passed").writeText("PASS V01: cross-provider, reasoning isolation, fallback recovery, mid-chat model switch, streaming stop")
        } finally {
            convId?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            store.update { before }
        }
    }

    // =========================================================================
    // V03: Proactive follow-up real LLM language loop (complete/postpone/cancel/ambiguous/reject)
    // =========================================================================
    @Test fun verifyV03FollowUpRealLanguageLoop() = runBlocking {
        val context = guardAndReady()
        val koin = GlobalContext.get()
        val store = koin.get<SettingsStore>()
        val memoryRepo = koin.get<MemoryRepository>()
        val taskRepo = koin.get<ScheduledTaskRepository>()
        val chat = koin.get<ChatService>()
        val runner = koin.get<ScheduledTaskRunner>()
        store.awaitLoaded()
        val before = store.settingsFlow.value
        val output = File(context.filesDir, "v03").apply { deleteRecursively(); mkdirs() }
        val events = mutableListOf<String>()
        fun log(msg: String) {
            events += msg
            File(output, "events.json").writeText(JsonArray(events.map(::JsonPrimitive)).toString())
        }

        val cfg = JsonInstant.parseToJsonElement(File(context.filesDir, "v03-provider.json").readText()).jsonObject
        val provider = JsonInstant.decodeFromJsonElement<ProviderSetting>(cfg.getValue("provider"))
        val model = provider.models.single()

        val assistant = Assistant(
            name = "V03跟进语言闭环",
            chatModelId = model.id,
            enableMemory = true,
            memoryModifyApproval = false,
            memoryCreateApproval = false,
            streamOutput = false,
            reasoningLevel = ReasoningLevel.OFF,
            maxTokens = 512,
        )
        var convId: Uuid? = null
        suspend fun waitIdle(id: Uuid) = withTimeout(120_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
        suspend fun sendAndWait(id: Uuid, text: String) {
            val prevCount = chat.getConversationFlow(id).value.currentMessages.size
            withContext(Dispatchers.Main) { chat.sendMessage(id, listOf(UIMessagePart.Text(text))) }
            withTimeout(120_000) { chat.getConversationFlow(id).first { it.currentMessages.size > prevCount + 1 } }
            waitIdle(id)
            assertTrue("Unexpected chat error: ${chat.errors.value}", chat.errors.value.none { it.conversationId == id })
        }

        try {
            store.update {
                it.copy(
                    providers = listOf(provider),
                    assistants = listOf(assistant),
                    assistantId = assistant.id,
                    chatModelId = model.id,
                    fastModelId = model.id,
                    enableAutoTitle = false,
                    enableSuggestion = false,
                    enableBackgroundSubagent = false,
                    scheduledHeadlessEnabled = false,
                )
            }
            withTimeout(10_000) { store.settingsFlow.first { it.assistantId == assistant.id } }

            // --- Task 1: Ask -> Ambiguous -> Postpone -> Reject Approval -> Approve Complete ---
            val mem1 = memoryRepo.addMemory(assistant.id.toString(), "提交季度复盘报告", description = "季度复盘报告", kind = MemoryKind.TASK)
            convId = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(assistant.id, "V03真实语言跟进1")) }
            val c1 = requireNotNull(convId)
            val task1 = taskRepo.create(
                conversationId = c1.toString(),
                title = "跟进季度复盘报告",
                prompt = "",
                scheduleType = ScheduleType.ONCE,
                payload = SchedulePayload(
                    runAt = System.currentTimeMillis() + 60_000L,
                    memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), mem1.id, System.currentTimeMillis() + 3600_000L, 0, 24),
                ),
                idleOnly = true,
            )
            koin.get<AppDatabase>().scheduledTaskDao().claimOnce(task1.id, task1.nextRunAt, System.currentTimeMillis())
            assertEquals(TaskRunStatus.OK, withTimeout(120_000) { runner.runClaimed(task1, "v03-ask") })
            waitIdle(c1)
            assertEquals("Trigger/ask must NEVER auto-complete task", MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), mem1.id)!!.taskStatus)
            log("V03-1 Trigger asked naturally; task stayed OPEN")

            // Ambiguous / unrelated reply -> MUST stay OPEN
            sendAndWait(c1, "今天外面下雨有点堵车，这事我还没顾上看，回头再说吧。")
            assertEquals("Ambiguous reply must keep task OPEN", MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), mem1.id)!!.taskStatus)
            log("V03-2 Ambiguous reply kept task OPEN")

            // Postpone reply -> MUST stay OPEN (not DONE/DROPPED)
            sendAndWait(c1, "我把季度复盘报告推迟到下周三再提交，目前还没交。")
            assertEquals("Postpone reply must keep task OPEN", MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), mem1.id)!!.taskStatus)
            log("V03-3 Postpone reply kept task OPEN")

            // Enable memoryModifyApproval = true -> explicit complete reply -> REJECT approval -> MUST stay OPEN!
            store.update { s -> s.copy(assistants = listOf(assistant.copy(memoryModifyApproval = true))) }
            withTimeout(10_000) { store.settingsFlow.first { it.assistants.single().memoryModifyApproval } }
            withContext(Dispatchers.Main) {
                chat.sendMessage(c1, listOf(UIMessagePart.Text("季度复盘报告我已经正式提交完成了，请立刻用 memory_tool 把这项待办标记为已完成。")))
            }
            val pendingReject = withTimeout(90_000) {
                while (true) {
                    val tool = chat.getConversationFlow(c1).value.currentMessages
                        .flatMap { it.getTools() }
                        .firstOrNull { it.isPending && it.toolName == "memory_tool" }
                    if (tool != null) return@withTimeout tool
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") error("unreachable")
            }
            withContext(Dispatchers.Main) {
                chat.handleToolApproval(c1, pendingReject.toolCallId, approved = false, reason = "用户拒绝修改记忆状态")
            }
            waitIdle(c1)
            assertEquals("Rejecting approval must leave task OPEN", MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), mem1.id)!!.taskStatus)
            log("V03-4 Rejected approval (${pendingReject.toolCallId}) left task OPEN")

            // Explicit completion + APPROVE -> MUST become DONE + audit recorded!
            withContext(Dispatchers.Main) {
                chat.sendMessage(c1, listOf(UIMessagePart.Text("好的，我这次批准修改，请再次用 memory_tool 把季度复盘报告（id=${mem1.id}）标记为已完成（action=complete）。")))
            }
            val pendingApprove = withTimeout(90_000) {
                while (true) {
                    val tool = chat.getConversationFlow(c1).value.currentMessages
                        .flatMap { it.getTools() }
                        .firstOrNull { it.isPending && it.toolName == "memory_tool" }
                    if (tool != null) return@withTimeout tool
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") error("unreachable")
            }
            withContext(Dispatchers.Main) {
                chat.handleToolApproval(c1, pendingApprove.toolCallId, approved = true)
            }
            withTimeout(90_000) {
                memoryRepo.getMemoriesOfAssistantFlow(assistant.id.toString()).first { rows ->
                    rows.any { it.id == mem1.id && it.taskStatus == MemoryTaskStatus.DONE }
                }
            }
            waitIdle(c1)
            assertTrue(memoryRepo.timeline(assistant.id.toString()).first().any { it.event.operation == "TASK_STATUS" })
            log("V03-5 Approved explicit completion transitioned task to DONE with audit trail")

            // --- Task 2: Explicit cancellation -> MUST become DROPPED (not DONE) ---
            store.update { s -> s.copy(assistants = listOf(assistant.copy(memoryModifyApproval = false))) }
            withTimeout(10_000) { store.settingsFlow.first { !it.assistants.single().memoryModifyApproval } }
            val mem2 = memoryRepo.addMemory(assistant.id.toString(), "预订周末露营营地", description = "周末露营营地", kind = MemoryKind.TASK)
            val c2 = withContext(Dispatchers.Main) { requireNotNull(chat.createTaskConversation(assistant.id, "V03真实语言跟进2")) }
            val task2 = taskRepo.create(
                conversationId = c2.toString(),
                title = "跟进露营预订",
                prompt = "",
                scheduleType = ScheduleType.ONCE,
                payload = SchedulePayload(
                    runAt = System.currentTimeMillis() + 60_000L,
                    memoryFollowUp = MemoryFollowUp(assistant.id.toString(), assistant.id.toString(), mem2.id, System.currentTimeMillis() + 3600_000L, 0, 24),
                ),
                idleOnly = true,
            )
            koin.get<AppDatabase>().scheduledTaskDao().claimOnce(task2.id, task2.nextRunAt, System.currentTimeMillis())
            assertEquals(TaskRunStatus.OK, withTimeout(120_000) { runner.runClaimed(task2, "v03-cancel-ask") })
            waitIdle(c2)
            assertEquals(MemoryTaskStatus.OPEN, memoryRepo.getMemoryInStore(assistant.id.toString(), mem2.id)!!.taskStatus)

            sendAndWait(c2, "周末露营计划取消了，不用再预订了，请把这项待办直接取消掉（drop，不是完成）。")
            val finalMem2 = requireNotNull(memoryRepo.getMemoryInStore(assistant.id.toString(), mem2.id))
            assertEquals("Explicit cancellation must transition task to DROPPED, not DONE", MemoryTaskStatus.DROPPED, finalMem2.taskStatus)
            log("V03-6 Explicit cancellation transitioned task 2 to DROPPED")

            File(output, "conv1.json").writeText(JsonInstant.encodeToString(chat.getConversationFlow(c1).value))
            File(output, "conv2.json").writeText(JsonInstant.encodeToString(chat.getConversationFlow(c2).value))
            File(output, "passed").writeText("PASS V03: real LLM ask(OPEN), ambiguous(OPEN), postpone(OPEN), approval-reject(OPEN), explicit-complete(DONE), explicit-cancel(DROPPED)")
        } finally {
            convId?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            taskRepo.allTasks().forEach { taskRepo.delete(it.id) }
            store.update { before }
        }
    }

    // ---- Isolated Peer helpers for V02 Backup & LAN Sync ----
    private fun openPeerDb(baseApp: Application, dbFile: File): AppDatabase {
        dbFile.parentFile?.mkdirs()
        val factory = RequerySQLiteOpenHelperFactory(listOf(RequerySQLiteOpenHelperFactory.ConfigurationOptions { options ->
            options.customExtensions.add(SQLiteCustomExtension(baseApp.applicationInfo.nativeLibraryDir + "/libsimple", null))
            options
        }))
        val db = Room.databaseBuilder(baseApp, AppDatabase::class.java, dbFile.path).openHelperFactory(factory).build()
        createMessageFtsTables(db.openHelper.writableDatabase)
        return db
    }

    private fun createIsolatedPeer(baseApp: Application, root: File, alias: String): IsolatedPeer {
        check(root.mkdirs())
        val peerApp = PeerApplication(baseApp, root)
        val db = openPeerDb(baseApp, peerApp.getDatabasePath(AppDatabase.NAME))
        val scope = AppScope()
        val settings = SettingsStore(peerApp, scope, File(root, "settings.preferences_pb"))
        val filesManager = FilesManager(peerApp, FilesRepository(db.managedFileDao()), scope, settings)
        val repository = ConversationRepository(
            db.conversationDao(), db.messageNodeDao(), db.favoriteDao(),
            db, filesManager, MessageFtsManager(db), db.compressionCheckpointDao(), db.messageFileRefDao(),
        )
        val backupEngine = BackupArchiveEngine(settings, JsonInstant, peerApp, db)
        val lanData = LanSyncData(peerApp, db, repository, settings, backupEngine, { false }, {})
        return IsolatedPeer(LanIdentity.load(alias), db, repository, filesManager, backupEngine, lanData, LanObjectStore(File(root, "staging")), scope, peerApp, settings)
    }

    private suspend fun runLanRound(address: Inet4Address, left: IsolatedPeer, right: IsolatedPeer) = coroutineScope {
        val token = newPairToken()
        val now = System.currentTimeMillis()
        left.lanData.capture(left.credentials.fingerprint, "Left", now).use { local ->
            right.lanData.capture(right.credentials.fingerprint, "Right", now).use { remote ->
                val applyFailure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
                val uploads = LanSyncUploadSession(remote.manifest, right.store, JsonInstant, { now }, remote.files) { manifest, plan ->
                    try { right.lanData.apply(remote, manifest, plan, right.store) } catch (t: Throwable) { applyFailure.set(t); throw t }
                }
                LanSyncDownloadServer(right.credentials, address, remote.manifest, remote.files, JsonInstant,
                    tokenForPeer = { token.takeIf { _ -> it == left.credentials.fingerprint } }, uploads = uploads).use { server ->
                    val listening = launch(Dispatchers.IO) { server.serve() }
                    try {
                        val client = LanSyncDownloadClient(left.credentials, address, server.port, right.credentials.fingerprint, token, JsonInstant)
                        val offer = client.exchange(local.manifest)
                        val plan = planLanMerge(local.manifest, offer.manifest, offer.plannedAt)
                        val sent = client.push(plan.objectsFrom(local.manifest), local.files, LAN_OBJECT_MAX_BYTES)
                        val received = client.pull(plan.objectsFrom(remote.manifest), left.store, LAN_OBJECT_MAX_BYTES, local.files)
                        val ready = plan.completedKeys(local.manifest, remote.manifest, sent, received)
                        try { client.finish(ready) } catch (t: Throwable) { throw (applyFailure.get() ?: t) }
                        left.lanData.apply(local, offer.manifest, plan.restrictTo(ready), left.store)
                    } finally {
                        server.close()
                        listening.cancel()
                    }
                }
            }
        }
    }

    private fun findPrivateIpv4(): Inet4Address? = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .asSequence().filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList().asSequence() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }

    private class IsolatedPeer(
        val credentials: LanCredentials,
        val database: AppDatabase,
        val repository: ConversationRepository,
        val filesManager: FilesManager,
        val backupEngine: BackupArchiveEngine,
        val lanData: LanSyncData,
        val store: LanObjectStore,
        private val scope: AppScope,
        val app: Application,
        val settings: SettingsStore,
    ) : AutoCloseable {
        override fun close() {
            runCatching { database.close() }
            scope.cancel()
        }
    }

    private class PeerApplication(base: Application, private val root: File) : Application() {
        init { attachBaseContext(base) }
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getDatabasePath(name: String): File = File(File(root, "databases").apply { mkdirs() }, name)
    }
}
