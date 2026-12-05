package com.tajchert.trefoil

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.downloads.*
import com.tajchert.trefoil.ui.*
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import com.tajchert.trefoil.ui.settings.ClientAppearanceSettings
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow

/** Offline visual fixtures, available only in debug builds. Never opens a client or a vault. */
class PresentationPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val langMode = if (intent?.getStringExtra("lang") == "zh") AppLanguageMode.Chinese else AppLanguageMode.English
        if (langMode == AppLanguageMode.English) {
            Locale.setDefault(Locale.US)
        }
        appLanguageOverride = langMode
        val now = Instant.now()
        fun ago(minutes: Long) = now.minusSeconds(minutes * 60).toString()

        val env = SavedEnvironment("mac-mini", "Mac mini", "https://fixture.invalid", "fixture")
        val pTemu = Project("p-temu", "Temu3Code", "/Volumes/Projects/Temu3Code")
        val pApi = Project("p-api", "api-server", "/Volumes/Projects/api-server")
        val pCore = Project("p-core", "core-rpc", "/Volumes/Projects/core-rpc")

        val claude = ProviderInstance("claude", "claudeAgent", "Claude")
        val codex = ProviderInstance("codex", "codex", "Codex")
        val agy = ProviderInstance("antigravity", "antigravity", "Antigravity")
        val opencode = ProviderInstance("opencode", "opencode", "OpenCode")
        val grok = ProviderInstance("grok", "grok", "Grok")
        val providers = listOf(agy, claude, codex, opencode, grok)
        val models = listOf(
            ModelOption("antigravity", "gemini-4-neon", "Gemini 4 Neon"),
            ModelOption("claude", "claude-opus-5-5", "Claude Opus 5.5"),
            ModelOption("opencode", "deepseek/deepseek-v4-pro", "DeepSeek V4 Pro"),
            ModelOption("codex", "gpt-6-luna", "GPT-6 Luna"),
        )

        val customIcons = ThreadIconStoreUi(
            icons = mapOf(
                threadIconKey(env.id, "t-deploy") to ThreadIconSpec.TextBadge("DB", "amber", false),
                threadIconKey(env.id, "t-release") to ThreadIconSpec.TextBadge("T3", "emerald", false),
                threadIconKey(env.id, "t-audit") to ThreadIconSpec.TextBadge("SEC", "ocean", false),
                threadIconKey(env.id, "t-ui") to ThreadIconSpec.TextBadge("UI", "violet", false),
                threadIconKey(env.id, "t-cmd") to ThreadIconSpec.TextBadge("OC", "teal", false),
            ),
        )

        val threads = listOf(
            ThreadSummary(
                id = "t-deploy", projectId = pApi.id, title = "Approve production DB migration", status = "running",
                pendingRequestKind = "approval", latestMessage = "Run migrations/20261205_auth.sql?",
                updatedAt = ago(2), branch = "main", providerInstanceId = claude.instanceId,
            ),
            ThreadSummary(
                id = "t-release", projectId = pTemu.id, title = "Ship Temu3Code v1.0 release", status = "running",
                activeRunId = "run-rel", latestRunId = "run-rel",
                activityRunStartedAt = ago(4), activityRunStartedAtPresent = true,
                latestMessage = "Built 3 signed packages; Android & Windows green",
                updatedAt = ago(1), branch = "main", providerInstanceId = agy.instanceId,
                providerInstanceHistory = listOf(claude.instanceId, opencode.instanceId),
            ),
            ThreadSummary(
                id = "t-audit", projectId = pCore.id, title = "Full-stack auth security audit", status = "running",
                activeRunId = "run-audit", latestRunId = "run-audit",
                activityRunStartedAt = ago(12), activityRunStartedAtPresent = true,
                latestMessage = "4 subagents finished scanning; compiling fixes",
                updatedAt = ago(3), branch = "feat/auth-hardening", providerInstanceId = agy.instanceId,
                providerInstanceHistory = listOf(claude.instanceId, codex.instanceId),
            ),
            ThreadSummary(
                id = "t-ui", projectId = pTemu.id, title = "Redesign deliverables tray UI", status = "completed",
                latestMessage = "Added turn tray, 8 type badges & thread library",
                updatedAt = ago(18), branch = "main", providerInstanceId = claude.instanceId,
            ),
            ThreadSummary(
                id = "t-cmd", projectId = pTemu.id, title = "Workspace slash commands for OpenCode", status = "completed",
                latestMessage = "Dynamically loads /init, /review and repo skills",
                updatedAt = ago(95), branch = "main", providerInstanceId = opencode.instanceId,
            ),
            ThreadSummary(
                id = "t-ssh", projectId = pApi.id, title = "Fix SSH tunnel reconnect on wake", status = "completed",
                settledAt = ago(240), latestMessage = "Stalled sockets now swap cleanly within 3s",
                updatedAt = ago(240), branch = "fix/ssh", providerInstanceId = codex.instanceId,
            ),
        )

        val baseState = ClientState(
            environment = env,
            connection = ConnectionStatus.Connected,
            projects = listOf(pTemu, pApi, pCore),
            threads = threads,
            providers = providers,
            models = models,
            canWrite = true,
        )

        val apkRef = RemoteFileReference(path = "/Users/dev/Downloads/temu3code-1.0.0-release.apk", fileName = "temu3code-1.0.0-release.apk", sizeBytes = 16_462_643L)
        val msiRef = RemoteFileReference(path = "/Users/dev/Downloads/Temu3Code-windows-x64.msi", fileName = "Temu3Code-windows-x64.msi", sizeBytes = 122_788_249L)
        val zipRef = RemoteFileReference(path = "/Users/dev/Downloads/Temu3Code-windows-x64-portable.zip", fileName = "Temu3Code-windows-x64-portable.zip", sizeBytes = 122_054_246L)
        val changelogRef = RemoteFileReference(path = "/Users/dev/Temu3Code/CHANGELOG.md", fileName = "CHANGELOG.md", sizeBytes = 4_915L)
        val reportRef = RemoteFileReference(path = "/Users/dev/Temu3Code/build/report.html", fileName = "report.html", sizeBytes = 38_400L)
        val manifestRef = RemoteFileReference(path = "/Users/dev/Temu3Code/build/manifest.json", fileName = "manifest.json", sizeBytes = 1_945L)

        val artifactDownloads = mapOf(
            DownloadKey(env.id, "t-release", apkRef.identity) to FileDownloadState(
                apkRef, DownloadStatus.Complete, 16_462_643L, 16_462_643L,
                completed = CompletedDownload(Uri.parse("content://media/external/downloads/1"), apkRef.fileName, DownloadFileActions.APK_MIME, 16_462_643L),
            ),
            DownloadKey(env.id, "t-release", msiRef.identity) to FileDownloadState(
                msiRef, DownloadStatus.Downloading, 79_600_000L, 122_788_249L,
            ),
        )

        val artifactsState = baseState.copy(
            selectedThreadId = "t-release",
            messages = listOf(
                ConversationMessage("u1", "user", "Build Temu3Code v1.0 for Android & Windows and attach the release notes.", createdAt = ago(8), ordinal = 0),
                ConversationMessage(
                    "a1", "assistant",
                    "Both Android (`com.mcl0z.temu3code`) and Windows Desktop builds passed all checks and are signed. Here are this turn's deliverables:",
                    createdAt = ago(1), ordinal = 2,
                    attachments = listOf(apkRef, msiRef, zipRef, changelogRef, reportRef, manifestRef),
                ),
            ),
            activities = listOf(
                ToolActivity("act-1", "Build Android & Desktop Release", "BUILD SUCCESSFUL", kind = "command", status = "completed", runId = "run-rel", ordinal = 1),
            ),
        )

        val auditSubagents = listOf(
            Subagent(id = "s1", threadId = "t-audit", runId = "run-audit", driver = "antigravity", title = "Core RPC Security Auditor", prompt = "Audit RPC", status = "idle", progress = "All RPC auth boundaries verified with line citations.", startedAt = ago(11), updatedAt = ago(1)),
            Subagent(id = "s2", threadId = "t-audit", runId = "run-audit", driver = "claudeAgent", title = "Platform & Shop Auditor", prompt = "Audit Shop", status = "idle", progress = "Checked 6 modules, store guards, and migrations.", startedAt = ago(10), updatedAt = ago(2)),
            Subagent(id = "s3", threadId = "t-audit", runId = "run-audit", driver = "opencode", title = "HTTP & Media Auditor", prompt = "Audit HTTP", status = "idle", progress = "Verified static asset boundaries and signed streams.", startedAt = ago(10), updatedAt = ago(2)),
            Subagent(id = "s4", threadId = "t-audit", runId = "run-audit", driver = "codex", title = "Gateway & Bootstrap Auditor", prompt = "Audit GW", status = "idle", progress = "Validated startup guards and token verification.", startedAt = ago(12), updatedAt = ago(1)),
        )
        val auditTodo = TodoListItem(
            planId = "plan-audit",
            steps = listOf(
                TodoStep("1", "Fan out 4 read-only security audit subagents", "completed"),
                TodoStep("2", "Cross-check RPC & HTTP permission boundaries", "completed"),
                TodoStep("3", "Synthesize prioritized remediation checklist", "running"),
                TodoStep("4", "Apply patches and run regression tests", "pending"),
            ),
        )
        val orchestrationState = baseState.copy(
            selectedThreadId = "t-audit",
            activeRunId = "run-audit",
            runs = listOf(ConversationRun("run-audit", "running", ordinal = 2, startedAt = ago(12))),
            subagents = auditSubagents,
            messages = listOf(
                ConversationMessage("u-a", "user", "Run a parallel auth & boundary audit across all 4 core services with exact line refs.", createdAt = ago(13), ordinal = 0),
                ConversationMessage("a-a", "assistant", "Dispatched four specialist auditors across Core RPC, Platform, HTTP & Media, and Gateway. All four subagents have finished scanning and are ready for follow-up; compiling the remediation plan now.", createdAt = ago(2), ordinal = 2),
            ),
            activities = listOf(
                ToolActivity("act-a1", "Read policy guards & route tables", "8 files", kind = "tool_call", status = "completed", runId = "run-audit", ordinal = 1),
                ToolActivity("act-todo", "Task checklist", "", kind = "todo_list", status = "running", runId = "run-audit", ordinal = 3, todoList = auditTodo),
            ),
        )

        val route = intent?.data?.host ?: "threads"
        setContent {
            TrefoilTheme(darkTheme = true, appearance = ClientAppearanceSettings(language = langMode)) {
                CompositionLocalProvider(LocalThreadIcons provides customIcons) {
                    Surface(Modifier.fillMaxSize(), color = Tf.colors.bg) {
                        Box(Modifier.fillMaxSize().systemBarsPadding()) {
                            when (route) {
                                "images" -> {
                                    val image = RemoteFileReference(path = "/fixture/preview.png", fileName = "preview.png", mimeType = "image/png")
                                    val loader = remember { InlineImageLoader(PreviewImageClient()) }
                                    CompositionLocalProvider(LocalFileDownloadUi provides FileDownloadUi("fixture", "fixture", true, imageLoader = loader)) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            WorkGroup(listOf(ToolActivity("image", "View image", status = "completed", images = listOf(image))))
                                        }
                                    }
                                }
                                "artifacts" -> Conversation(
                                    rawState = artifactsState,
                                    send = {}, interrupt = {}, respond = { _, _, _ -> },
                                    onBack = {},
                                    fileDownloadUi = FileDownloadUi(env.id, "t-release", canDownload = true, downloads = artifactDownloads),
                                )
                                "orchestration" -> Conversation(
                                    rawState = orchestrationState,
                                    send = {}, interrupt = {}, respond = { _, _, _ -> },
                                    onBack = {},
                                    onOpenAgents = {},
                                    onOpenThread = {},
                                )
                                else -> ThreadList(baseState.copy(selectedThreadId = null), select = {}, create = {})
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Synthetic bitmap source for the isolated image activity preview. */
private class PreviewImageClient : TrefoilClient {
    override val state = MutableStateFlow(ClientState(environment = SavedEnvironment("fixture", "Fixture", "https://fixture.invalid", "fixture"), connection = ConnectionStatus.Connected, selectedThreadId = "fixture"))
    override suspend fun downloadFile(reference: RemoteFileReference, output: OutputStream, environmentId: String, threadId: String, onProgress: (FileDownloadProgress) -> Unit): DownloadedFile {
        val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(70, 125, 160))
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        output.write(bytes)
        return DownloadedFile(reference.fileName, "image/png", bytes.size.toLong())
    }
    override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean): SavedEnvironment = error("unused")
    override suspend fun connect(environment: SavedEnvironment) {}
    override suspend fun disconnect() {}
    override suspend fun selectThread(threadId: String) {}
    override suspend fun sendMessage(text: String) {}
    override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) {}
    override suspend fun reconnect() {}
    override fun close() {}
}
