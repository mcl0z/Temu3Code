package com.tajchert.trefoil.ui.settings

import com.tajchert.trefoil.core.session.DatabaseSpace
import com.tajchert.trefoil.core.session.CleanupSummary
import com.tajchert.trefoil.core.session.ServerDiagnostics
import com.tajchert.trefoil.core.session.ServerTraceDiagnostics
import com.tajchert.trefoil.core.session.UsagePriceStatus
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.updateTransition
import com.tajchert.trefoil.ui.pageElementTravel
import com.tajchert.trefoil.ui.pageLayer
import com.tajchert.trefoil.ui.pageSurface
import com.tajchert.trefoil.ui.sharedTitle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import com.tajchert.trefoil.ui.rememberAnimationsOff
import com.tajchert.trefoil.ui.contentTransformFor
import com.tajchert.trefoil.ui.TransitionMotion
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.PeerLinksUiState
import com.tajchert.trefoil.core.model.ArchivedLoadStatus
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ModelKey
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.ProjectRuntimeTarget
import com.tajchert.trefoil.core.model.RuntimeModeLimitReason
import com.tajchert.trefoil.core.model.RouteKind
import com.tajchert.trefoil.core.model.RuntimeMode
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadEnvMode
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.ui.BackgroundLivePreviewCard
import com.tajchert.trefoil.ui.CurrentMachineUpdateDialog
import com.tajchert.trefoil.ui.LocalMcpSettings
import com.tajchert.trefoil.ui.LocalProviderUpdate
import com.tajchert.trefoil.ui.LocalServerUpdate
import com.tajchert.trefoil.ui.ProviderMark
import com.tajchert.trefoil.ui.PromptTemplatesSettingsContent
import com.tajchert.trefoil.ui.RollingNumberText
import com.tajchert.trefoil.ui.RollingNumericText
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.StatusDot
import com.tajchert.trefoil.ui.SwipeActions
import com.tajchert.trefoil.ui.SwipeActionsDialog
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.TfIcons
import com.tajchert.trefoil.ui.TrefoilMark
import com.tajchert.trefoil.ui.TrefoilType
import com.tajchert.trefoil.ui.UpdateDot
import com.tajchert.trefoil.ui.WorkingSpinner
import com.tajchert.trefoil.ui.adjustFontWeight
import com.tajchert.trefoil.ui.appBackgroundToneLabel
import com.tajchert.trefoil.ui.appColorPaletteLabel
import com.tajchert.trefoil.ui.appliesTo
import com.tajchert.trefoil.ui.currentMachineUpdateCount
import com.tajchert.trefoil.ui.formatColorHex
import com.tajchert.trefoil.ui.rememberWallpaperMonetSeed
import com.tajchert.trefoil.ui.resolveBackgroundBaseColor
import com.tajchert.trefoil.ui.resolveTrefoilColors
import com.tajchert.trefoil.ui.rowsFor
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.maxContentWidth
import com.tajchert.trefoil.ui.platform.PlatformBackHandler
import com.tajchert.trefoil.ui.platform.parsePlatformHexColor
import com.tajchert.trefoil.ui.platform.platformCustomBackgroundImage
import com.tajchert.trefoil.ui.platform.platformCustomUiFontFamily
import com.tajchert.trefoil.ui.platform.rememberPlatformClearCustomBackground
import com.tajchert.trefoil.ui.platform.rememberPlatformClearCustomFont
import com.tajchert.trefoil.ui.platform.rememberPlatformCustomBackgroundPicker
import com.tajchert.trefoil.ui.platform.rememberPlatformCustomFontPicker
import com.tajchert.trefoil.ui.platform.rememberPlatformEnsureCustomBackgroundLoaded
import com.tajchert.trefoil.ui.platform.rememberPlatformEnsureCustomFontLoaded
import com.tajchert.trefoil.ui.providerDisplayName
import com.tajchert.trefoil.ui.resolveCodeFontFamily
import com.tajchert.trefoil.ui.resolveUiFontFamily
import com.tajchert.trefoil.ui.tr
import java.util.Locale
import kotlin.math.roundToInt

data class SettingsActions(
    val onUpdateAppearance: (ClientAppearanceSettings) -> Unit = {},
    val onResetAppearance: () -> Unit = {},
    val noBackgroundMode: Boolean = false,
    val onNoBackgroundModeChange: (Boolean) -> Unit = {},
    val keepConnected: Boolean = false,
    val onKeepConnectedChange: (Boolean) -> Unit = {},
    val agentNotifications: Boolean = true,
    val onAgentNotificationsChange: (Boolean) -> Unit = {},
    val agentNotificationsOnlyWhenNeeded: Boolean = false,
    val onAgentNotificationsOnlyWhenNeededChange: ((Boolean) -> Unit)? = null,
    val hideTestFiles: Boolean = false,
    val onHideTestFilesChange: (Boolean) -> Unit = {},
    val isDesktop: Boolean = false,
    val onRefreshProviders: () -> Unit = {},
    val onUpdateProvider: (driver: String, instanceId: String?, targetVersion: String?) -> Unit = { _, _, _ -> },
    val onUpdateAllProviders: () -> Unit = {},
    val onUpdateProviderInstance: (instanceId: String, displayName: String?, accentColor: String?, enabled: Boolean?) -> Unit = { _, _, _, _ -> },
    val onToggleModelFavorite: (ModelKey, Boolean) -> Unit = { _, _ -> },
    val onToggleModelHidden: (ModelKey, Boolean) -> Unit = { _, _ -> },
    val onUpdateServerSettings: (Map<String, Any?>) -> Unit = {},
    val onListTextGeneratorModels: suspend (String, String, Boolean) -> List<ModelOption> = { _, _, _ -> error("Unavailable") },
    val onRuntimeModeLimits: suspend (ProjectRuntimeTarget) -> Map<RuntimeMode, RuntimeModeLimitReason> = { emptyMap() },
    val onSetDefaultRuntimeMode: (RuntimeMode) -> Unit = {},
    val onRunStorageCleanup: (String) -> Unit = {},
    val serverToolRunner: () -> com.tajchert.trefoil.core.session.ServerToolRunner? = { null },
    val onLoadDiagnostics: suspend (String) -> ServerDiagnostics = { error("Unavailable") },
    val onLoadTraceDiagnostics: suspend (String) -> ServerTraceDiagnostics = { error("Unavailable") },
    val onReclaimDatabaseSpace: suspend (String) -> Unit = { error("Unavailable") },
    val onReadDatabaseSpace: suspend (String) -> DatabaseSpace? = { error("Unavailable") },
    val onReadCleanupSummary: suspend (String) -> CleanupSummary? = { error("Unavailable") },
    val onRefreshUsageRates: suspend (String) -> UsagePriceStatus = { error("Unavailable") },
    val onLoadArchivedThreads: (force: Boolean, includePooled: Boolean) -> Unit = { _, _ -> },
    val onOpenArchivedThread: (environmentId: String, threadId: String) -> Unit = { _, _ -> },
    val onUnarchiveThread: (ThreadTarget) -> Unit = {},
    val onDeleteArchivedThread: (ThreadTarget) -> Unit = {},
    val peerLinksState: PeerLinksUiState = PeerLinksUiState(),
    val savedEnvironments: List<SavedEnvironment> = emptyList(),
    val onRefreshPeerLinks: (force: Boolean) -> Unit = {},
    val onLinkSavedMachine: (target: SavedEnvironment, access: PeerLinkAccess, bidirectional: Boolean) -> Unit = { _, _, _ -> },
    val onLinkManualPeer: (
        rawUrls: String,
        pairingCode: String,
        access: PeerLinkAccess,
        expectedEnvironmentId: String?,
        expectedLabel: String?,
        onSuccess: () -> Unit,
    ) -> Unit = { _, _, _, _, _, _ -> },
    val onUnlinkPeer: (environmentId: String, label: String) -> Unit = { _, _ -> },
    val onClearPeerLinksBanner: () -> Unit = {},
    val providerActionBusy: Set<String> = emptySet(),
    val settingsNotice: String? = null,
    val appVersionLabel: String = "v0.28.0-custom.18",
    val minimizeToTrayOnClose: Boolean = false,
    val onMinimizeToTrayOnCloseChange: ((Boolean) -> Unit)? = null,
)

internal enum class SettingsGroup {
    Preferences,
    Workspace,
    System,
}

@Composable
private fun SettingsGroup.title(): String = when (this) {
    SettingsGroup.Preferences -> tr("Preferences", "偏好设置")
    SettingsGroup.Workspace -> tr("Workspace & agents", "工作区与代理")
    SettingsGroup.System -> tr("System", "系统")
}

internal enum class SettingsSection(val group: SettingsGroup) {
    General(SettingsGroup.Preferences),
    Appearance(SettingsGroup.Preferences),
    Display(SettingsGroup.Preferences),
    Templates(SettingsGroup.Workspace),
    Providers(SettingsGroup.Workspace),
    PeerLinks(SettingsGroup.Workspace),
    Defaults(SettingsGroup.Workspace),
    Git(SettingsGroup.Workspace),
    Server(SettingsGroup.Workspace),
    Automation(SettingsGroup.Workspace),
    Registry(SettingsGroup.Workspace),
    History(SettingsGroup.System),
    Host(SettingsGroup.System),
    Advanced(SettingsGroup.System),
    Diagnostics(SettingsGroup.System),
    Archived(SettingsGroup.Workspace),
    About(SettingsGroup.System),
}

@Composable
private fun SettingsSection.title(): String = when (this) {
    SettingsSection.General -> tr("General", "通用")
    SettingsSection.Appearance -> tr("Theme & backdrop", "主题与背景")
    SettingsSection.Display -> tr("Zoom & typography", "缩放与排版")
    SettingsSection.Templates -> tr("Quick templates", "快捷模板")
    SettingsSection.Providers -> tr("Providers & models", "供应商与模型")
    SettingsSection.PeerLinks -> tr("Linked machines", "设备互联")
    SettingsSection.Defaults -> tr("Model & project defaults", "模型与项目默认值")
    SettingsSection.Git -> tr("Git & worktrees", "Git 与工作树")
    SettingsSection.Automation -> tr("Background & tools", "后台与工具")
    SettingsSection.Registry -> tr("ACP registry", "ACP 注册表")
    SettingsSection.History -> tr("Resource history", "资源历史")
    SettingsSection.Advanced -> tr("Advanced host settings", "高级主机设置")
    SettingsSection.Host -> tr("Host tools", "主机工具")
    SettingsSection.Diagnostics -> tr("Diagnostics & storage", "诊断与存储")
    SettingsSection.Server -> tr("Threads & server", "对话与服务端")
    SettingsSection.Archived -> tr("Archived threads", "已归档对话")
    SettingsSection.About -> tr("Maintenance & about", "维护与关于")
}

@Composable
private fun SettingsSection.subtitle(): String = when (this) {
    SettingsSection.General -> tr("Language, timestamps, notifications & defaults", "语言、时间格式、通知与默认项")
    SettingsSection.Appearance -> tr("Color palettes, wallpaper Monet & frosted glass", "主题配色、壁纸莫奈取色与磨砂玻璃")
    SettingsSection.Display -> tr("Page zoom (Ctrl +/-), fonts, weight & reading width", "网页级页面缩放、字体粗细与阅读宽度")
    SettingsSection.Templates -> tr("Composer chips, / commands & variables", "输入框胶囊、/ 模板命令与动态变量")
    SettingsSection.Providers -> tr("Runtime status, upgrades, aliases & visibility", "运行状态、升级、别名与模型管理")
    SettingsSection.PeerLinks -> tr("Bidirectional linking for thread handoff across machines", "一键双向互联设备，用于跨电脑迁移对话与续跑模型")
    SettingsSection.Defaults -> tr("Models, permissions and project overrides", "默认模型、运行权限与项目单独设置")
    SettingsSection.Git -> tr("Branches, pull requests, commits and review guides", "分支命名、PR、提交文案与审查指南")
    SettingsSection.Automation -> tr("Workflows, background activity and device access", "工作流、后台活动与设备访问")
    SettingsSection.Registry -> tr("Agents, native sessions and connections", "代理、原生会话与服务配置")
    SettingsSection.History -> tr("Connection, CPU, memory and yearly activity", "连接、CPU、内存与年度回顾")
    SettingsSection.Advanced -> tr("Machine, speech, devices, usage and MCP", "机器、语音、设备、用量和 MCP")
    SettingsSection.Host -> tr("Shortcuts, telemetry and troubleshooting", "快捷键、遥测与故障排查")
    SettingsSection.Diagnostics -> tr("Process usage, database, cleanup reports and pricing", "进程占用、数据库、清理报告与用量费率")
    SettingsSection.Server -> tr("Responses, compaction and thread lifecycle", "回复显示、上下文压缩与对话整理")
    SettingsSection.Archived -> tr("Browse, restore or delete archived conversations", "查看、恢复或永久删除已归档的对话")
    SettingsSection.About -> tr("Storage cleanup, diagnostics & version", "存储清理、连接诊断与版本信息")
}

private fun SettingsSection.icon(): ImageVector = when (this) {
    SettingsSection.General -> Icons.Default.Tune
    SettingsSection.Appearance -> Icons.Default.Palette
    SettingsSection.Display -> Icons.Default.FormatSize
    SettingsSection.Templates -> TfIcons.Bolt
    SettingsSection.Providers -> TfIcons.Sparkle
    SettingsSection.PeerLinks -> TfIcons.Link
    SettingsSection.Defaults -> TfIcons.Folder
    SettingsSection.Git -> TfIcons.Branch
    SettingsSection.Automation -> TfIcons.Bolt
    SettingsSection.Registry -> TfIcons.Globe
    SettingsSection.History -> TfIcons.Cloud
    SettingsSection.Advanced -> TfIcons.Settings
    SettingsSection.Host -> TfIcons.Terminal
    SettingsSection.Diagnostics -> TfIcons.Gauge
    SettingsSection.Server -> TfIcons.Server
    SettingsSection.Archived -> TfIcons.Archive
    SettingsSection.About -> Icons.Default.Info
}

@Composable
private fun SettingsSection.badgeSummary(
    appearance: ClientAppearanceSettings,
    state: ClientState,
    actions: SettingsActions,
): String? = when (this) {
    SettingsSection.General -> when (appearance.language) {
        AppLanguageMode.System -> tr("System", "跟随系统")
        AppLanguageMode.Chinese -> "中文"
        AppLanguageMode.English -> "EN"
    }
    SettingsSection.Appearance -> appColorPaletteLabel(appearance.colorPalette).substringBefore("（").substringBefore(" (")
    SettingsSection.Display -> "${(normalizeUiZoom(appearance.uiZoom) * 100f).roundToInt()}%"
    SettingsSection.Providers -> state.models.size.takeIf { it > 0 }?.let { tr("$it models", "$it 模型") }
    SettingsSection.PeerLinks -> actions.peerLinksState.takeIf { it.loaded && it.links.isNotEmpty() }?.let { "${it.links.size}" }
    SettingsSection.Archived -> if (state.archived.status == ArchivedLoadStatus.Loaded && state.archived.threads.isNotEmpty()) "${state.archived.threads.size}" else null
    SettingsSection.About -> null
    else -> null
}

@Composable
private fun SettingsSection.matches(query: String, state: ClientState): Boolean {
    if (query.isBlank()) return true
    val q = query.trim().lowercase(Locale.ROOT)
    val keywords = when (this) {
        SettingsSection.General -> listOf(
            title(), subtitle(),
            "language", "语言", "简体中文", "english",
            "timestamp", "时间格式", "24h", "12h",
            "keep alive", "保活", "notification", "通知",
            "test files", "测试文件", "diff", "reset", "恢复默认",
            "swipe", "滑动", "手势", "gesture",
        )
        SettingsSection.Appearance -> listOf(
            title(), subtitle(),
            "theme", "主题", "dark", "light", "深色", "浅色", "配色", "palette",
            "background", "背景", "wallpaper", "壁纸", "图片", "image",
            "blur", "模糊", "frost", "磨砂", "玻璃", "glass", "gray", "灰", "纯黑", "炭黑",
        )
        SettingsSection.Display -> listOf(
            title(), subtitle(),
            "zoom", "缩放", "页面缩放", "放大", "缩小", "ctrl", "scale", "字号",
            "font", "字体", "粗细", "weight", "inter", "serif", "monospace", "jetbrains",
            "chat width", "阅读宽度", "side thread", "子线程", "分屏", "group tint", "分组背景", "着色",
        )
        SettingsSection.Templates -> listOf(
            title(), subtitle(),
            "template", "prompt", "quick", "chip", "slash",
            "模板", "快捷", "提示词", "胶囊", "斜杠",
        )
        SettingsSection.Providers -> listOf(
            title(), subtitle(),
            "provider", "供应商", "model", "模型", "upgrade", "更新",
            "favorite", "收藏", "hide", "隐藏", "accent", "强调色",
        ) + state.providers.flatMap { listOfNotNull(it.driver, it.instanceId, it.displayName, providerDisplayName(it)) } +
            state.models.flatMap { listOf(it.label, it.model) }
        SettingsSection.PeerLinks -> listOf(
            title(), subtitle(),
            "peer", "link", "linked", "handoff", "move", "transfer", "pair", "bidirectional",
            "设备互联", "互联", "关联", "迁移", "跨机", "双向", "配对码",
        )
        SettingsSection.Defaults -> listOf(title(), subtitle(), "fallback", "备用", "生成", "限额", "权限", "runtime", "模型", "项目", "project", "worktree", "工作树") + state.projects.map { it.title }
        SettingsSection.Git -> listOf(title(), subtitle(), "clone", "submodule", "auto pull", "自动拉取", "子模块", "克隆", "合并", "署名", "前缀", "命名", "模板", "worktree", "merge", "git")
        SettingsSection.Automation -> listOf(title(), subtitle(), "browser", "浏览器", "feedback", "反馈", "更新", "省电", "审批", "approval", "agents", "连接", "scheduled")
        SettingsSection.Registry -> listOf(title(), subtitle(), "install", "安装", "导入", "登录", "供应商", "provider", "session")
        SettingsSection.History -> listOf(title(), subtitle(), "probe", "进程", "process", "wrapped", "统计")
        SettingsSection.Advanced -> listOf(title(), subtitle()) + advancedSearchTerms()
        SettingsSection.Host -> listOf(title(), subtitle(), "OTLP", "secret", "密钥", "desktop", "更新", "keybinding", "triage")
        SettingsSection.Diagnostics -> listOf(title(), subtitle(), "cpu", "memory", "内存", "空间", "历史", "usage", "rate", "价格", "费率", "日志", "cleanup", "清理", "storage", "存储", "trace", "追踪", "reclaim", "回收")
        SettingsSection.Server -> listOf(
            "分组", "groups", "stream", "流式", "settle", "收拢", "段落", "标题", "title", "闲置",
            title(), subtitle(),
            "runtime", "权限", "supervised", "auto", "full access",
            "prompt suggestion", "提示词建议", "provider update", "自动检查",
            "continue sessions", "继续会话", "usage limit", "限额",
            "preview tunnel", "预览隧道",
            "mcp", "工具服务", "update", "更新", "version", "版本",
        )
        SettingsSection.Archived -> listOf(
            title(), subtitle(),
            "archived", "archive", "unarchive", "restore", "delete",
            "归档", "已归档", "取消归档", "恢复", "回收", "历史",
        )
        SettingsSection.About -> listOf(
            title(), subtitle(),
            "about", "关于",
            "version", "版本", "route", "路由",
        )
    }
    return keywords.any { q in it.lowercase(Locale.ROOT) }
}

@Composable
internal fun SettingsScreen(
    state: ClientState,
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
    onBack: () -> Unit,
    showBack: Boolean = true,
    openSectionRequest: Pair<Int, SettingsSection>? = null,
    modifier: Modifier = Modifier,
    swipeActions: SwipeActions? = null,
    onSwipeActionsChange: ((SwipeActions) -> Unit)? = null,
) {
    val c = Tf.colors
    var selectedSection by rememberSaveable { mutableStateOf(SettingsSection.General) }
    var mobileOpenSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openSectionRequest?.first) {
        val target = openSectionRequest?.second ?: return@LaunchedEffect
        searchQuery = ""
        selectedSection = target
        mobileOpenSection = target
    }

    BoxWithConstraints(modifier.fillMaxSize().background(c.screenBg)) {
        val wide = maxWidth >= 720.dp
        val matchingSections = SettingsSection.entries.filter { it.matches(searchQuery, state) }
        val activeWideSection = if (selectedSection in matchingSections) {
            selectedSection
        } else {
            matchingSections.firstOrNull() ?: selectedSection
        }

        PlatformBackHandler(enabled = (!wide && mobileOpenSection != null) || showBack) {
            if (!wide && mobileOpenSection != null) {
                mobileOpenSection = null
            } else {
                onBack()
            }
        }

        if (wide) {
            Row(Modifier.fillMaxSize()) {
                SettingsSidebar(
                    sections = matchingSections,
                    selected = activeWideSection,
                    appearance = appearance,
                    state = state,
                    actions = actions,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    onSelect = { selectedSection = it },
                    onBack = if (showBack) onBack else null,
                    modifier = Modifier.width(236.dp).fillMaxHeight(),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                SettingsDetailPane(
                    section = activeWideSection,
                    state = state,
                    appearance = appearance,
                    actions = actions,
                    searchQuery = searchQuery,
                    onRequestReset = { showResetDialog = true },
                    swipeActions = swipeActions,
                    onSwipeActionsChange = onSwipeActionsChange,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            val animationsOff = rememberAnimationsOff()
            val menuState = rememberLazyListState()
            val renderPage: @Composable (SettingsSection?, SectionLinks?) -> Unit = { opened, links ->
                if (opened == null) {
                    SettingsMobileMenu(
                        listState = menuState,
                        links = links,
                        sections = matchingSections,
                        appearance = appearance,
                        actions = actions,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        onOpenSection = { mobileOpenSection = it },
                        onBack = if (showBack) onBack else null,
                        settingsNotice = actions.settingsNotice,
                        state = state,
                    )
                } else {
                    Column(Modifier.fillMaxSize().background(c.screenBg)) {
                        SettingsTopBar(
                            title = opened.title(),
                            section = opened,
                            links = links,
                            subtitle = state.environment?.name,
                            onBack = { mobileOpenSection = null },
                        )
                        HorizontalDivider(color = c.line)
                        SettingsDetailPane(
                            section = opened,
                            state = state,
                            appearance = appearance,
                            actions = actions,
                            searchQuery = searchQuery,
                            showHeader = false,
                            onRequestReset = { showResetDialog = true },
                            swipeActions = swipeActions,
                            onSwipeActionsChange = onSwipeActionsChange,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
            if (animationsOff) {
                renderPage(mobileOpenSection, null)
            } else SharedTransitionLayout(Modifier.fillMaxSize()) {
                val pages = updateTransition(mobileOpenSection, label = "settings_mobile_nav")
                pages.AnimatedContent(
                    transitionSpec = {
                        contentTransformFor(settingsMotion(initialState, targetState), animationsOff = false, sharedBackdrop = c.hasBackdrop)
                    },
                ) { opened ->
                    val from = pages.segment.initialState
                    val to = pages.segment.targetState
                    val layer = pageLayer(from, to, opened, settingsMotion(from, to))
                    val shared = this@SharedTransitionLayout
                    val links = remember(shared, this) { SectionLinks(shared, this) }
                    Box(Modifier.fillMaxSize().then(pageSurface(layer, c.hasBackdrop))) {
                        renderPage(opened, links)
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = c.sheet,
            titleContentColor = c.text,
            textContentColor = c.muted,
            title = { Text(tr("Reset appearance settings?", "恢复默认外观设置？")) },
            text = {
                Text(
                    tr(
                        "Restore theme, language, fonts, font sizes, chat width and side-thread behavior to their defaults.",
                        "将主题、语言、字体、字号、阅读宽度及子线程打开方式恢复为默认配置。",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    actions.onResetAppearance()
                }) {
                    Text(tr("Reset", "恢复默认"), color = c.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(tr("Cancel", "取消"), color = c.text)
                }
            },
        )
    }
}

private fun settingsMotion(from: SettingsSection?, to: SettingsSection?): TransitionMotion = when {
    from == to -> TransitionMotion.None
    from == null -> TransitionMotion.Push
    to == null -> TransitionMotion.Pop
    else -> TransitionMotion.Lateral
}

private class SectionLinks(
    val shared: SharedTransitionScope,
    val visibility: AnimatedVisibilityScope,
) {
    @Composable
    fun icon(section: SettingsSection): Modifier = with(shared) {
        Modifier.sharedElement(
            rememberSharedContentState("settings-icon:$section"), visibility, boundsTransform = pageElementTravel,
        )
    }

    @Composable
    fun title(section: SettingsSection): Modifier =
        Modifier.sharedTitle(shared, visibility, "settings-title:$section")
}

@Composable
private fun SectionTile(section: SettingsSection, links: SectionLinks?) {
    val c = Tf.colors
    Box(
        (links?.icon(section) ?: Modifier).size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.s2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(section.icon(), null, Modifier.size(18.dp), tint = c.accent)
    }
}

@Composable
private fun SettingsTopBar(
    section: SettingsSection? = null,
    links: SectionLinks? = null,
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = if (onBack != null) 4.dp else 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, iconSize = 21.dp, tint = c.text)
        }
        if (section != null) {
            SectionTile(section, links)
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp)) {
            val titleLink = if (section != null) links?.title(section) else null
            Text(title, (titleLink ?: Modifier).semantics { heading() }, style = TrefoilType.rowTitle.copy(fontSize = 15.5.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = TrefoilType.meta.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SettingsSidebar(
    sections: List<SettingsSection>,
    selected: SettingsSection,
    appearance: ClientAppearanceSettings,
    state: ClientState,
    actions: SettingsActions,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onSelect: (SettingsSection) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val grouped = remember(sections) {
        SettingsGroup.entries.mapNotNull { g ->
            val items = sections.filter { it.group == g }
            if (items.isEmpty()) null else g to items
        }
    }
    Column(modifier.background(c.rail).padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (onBack != null) {
                TfIconButton(TfIcons.Back, tr("Back", "返回"), onBack, Modifier.size(34.dp), iconSize = 19.dp, tint = c.text)
            }
            Text(
                tr("Settings", "设置"),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.text,
            )
        }
        SettingsSearchField(searchQuery, onSearchChange)
        if (grouped.isEmpty()) {
            Text(
                tr("No matching sections", "无匹配设置项"),
                style = TrefoilType.meta,
                color = c.muted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp),
            ) {
                grouped.forEach { (group, items) ->
                    item(key = "group:${group.name}") {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                group.title().uppercase(Locale.ROOT),
                                style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = c.muted.copy(alpha = 0.78f),
                                modifier = Modifier.padding(start = 10.dp, bottom = 3.dp),
                            )
                            items.forEach { section ->
                                val isSelected = section == selected
                                val badge = section.badgeSummary(appearance, state, actions)
                                Surface(
                                    onClick = { onSelect(section) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) c.accentSoft else Color.Transparent,
                                    contentColor = if (isSelected) c.text else c.muted,
                                    modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(10.dp)).handPointer()
                                        .semantics { this.selected = isSelected; role = Role.Tab },
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .width(3.dp)
                                                .height(16.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (isSelected) c.accent else Color.Transparent),
                                        )
                                        Icon(
                                            section.icon(),
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp),
                                            tint = if (isSelected) c.accent else c.muted,
                                        )
                                        Text(
                                            section.title(),
                                            style = TrefoilType.meta.copy(
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                fontSize = 13.5.sp,
                                            ),
                                            color = if (isSelected) c.text else c.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (badge != null) {
                                            Text(
                                                badge,
                                                style = TrefoilType.meta.copy(fontSize = 11.sp),
                                                color = if (isSelected) c.accent else c.muted.copy(alpha = 0.78f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsMobileMenu(
    listState: LazyListState,
    links: SectionLinks?,
    sections: List<SettingsSection>,
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onOpenSection: (SettingsSection) -> Unit,
    onBack: (() -> Unit)?,
    settingsNotice: String?,
    state: ClientState,
) {
    val c = Tf.colors
    val grouped = remember(sections) {
        SettingsGroup.entries.mapNotNull { g ->
            val items = sections.filter { it.group == g }
            if (items.isEmpty()) null else g to items
        }
    }
    val zoomPct = (normalizeUiZoom(appearance.uiZoom) * 100f).roundToInt()
    Column(Modifier.fillMaxSize()) {
        SettingsTopBar(
            title = tr("Settings", "设置"),
            subtitle = state.environment?.name,
            onBack = onBack,
        )
        HorizontalDivider(color = c.line)
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!settingsNotice.isNullOrBlank()) {
                item { SettingsNoticeBanner(settingsNotice) }
            }
            item {
                SettingsSearchField(searchQuery, onSearchChange)
            }
            if (searchQuery.isBlank()) {
                item(key = "overview-card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = c.s1,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.accentSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                TrefoilMark(Modifier.size(22.dp), color = c.accent)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        state.environment?.name ?: tr("Temu3Code", "Temu3Code"),
                                        style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    StatusDot(if (state.connection == ConnectionStatus.Connected) c.green else c.muted, size = 7.dp)
                                }
                                Text(
                                    "${appColorPaletteLabel(appearance.colorPalette).substringBefore("（").substringBefore(" (")} · ${tr("Zoom", "缩放")} $zoomPct% · ${actions.appVersionLabel}",
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (grouped.isEmpty()) {
                item {
                    SettingsCard {
                        Text(
                            tr("No settings matched your search.", "未找到匹配的设置分组。"),
                            style = TrefoilType.preview,
                            color = c.muted,
                        )
                    }
                }
            } else {
                grouped.forEach { (group, items) ->
                    item(key = "mobile-group:${group.name}") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                group.title(),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = c.muted,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = c.s1,
                                border = BorderStroke(1.dp, c.line),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    items.forEachIndexed { idx, section ->
                                        val badge = section.badgeSummary(appearance, state, actions)
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .handPointer()
                                                .clickable { onOpenSection(section) }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            SectionTile(section, links)
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    section.title(),
                                                    modifier = links?.title(section) ?: Modifier,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    style = TrefoilType.rowTitle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                                                    color = c.text,
                                                )
                                                Text(
                                                    section.subtitle(),
                                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                                    color = c.muted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (badge != null) {
                                                Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                                                    Text(
                                                        badge,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                                        color = c.muted,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            Icon(TfIcons.ChevronRight, null, Modifier.size(17.dp), tint = c.muted.copy(alpha = 0.75f))
                                        }
                                        if (idx < items.lastIndex) {
                                            HorizontalDivider(
                                                color = c.line.copy(alpha = 0.7f),
                                                thickness = 0.75.dp,
                                                modifier = Modifier.padding(start = 60.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = modifier.fillMaxWidth().heightIn(min = 38.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(TfIcons.Search, null, Modifier.size(16.dp), tint = c.muted)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        tr("Search settings…", "搜索设置…"),
                        style = TrefoilType.meta,
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TrefoilType.meta.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                TfIconButton(
                    TfIcons.Close,
                    tr("Clear search", "清除搜索"),
                    { onQueryChange("") },
                    Modifier.size(24.dp),
                    iconSize = 14.dp,
                    tint = c.muted,
                )
            }
        }
    }
}

@Composable
private fun SettingsDetailPane(
    section: SettingsSection,
    state: ClientState,
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
    searchQuery: String,
    showHeader: Boolean = true,
    onRequestReset: () -> Unit,
    swipeActions: SwipeActions? = null,
    onSwipeActionsChange: ((SwipeActions) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    LazyColumn(
        modifier = modifier.background(c.screenBg),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
    ) {
        item {
            Column(
                Modifier.maxContentWidth(680.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (showHeader) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(section.icon(), null, Modifier.size(20.dp), tint = c.accent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                section.title(),
                                Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                            Text(section.subtitle(), style = TrefoilType.meta, color = c.muted)
                        }
                    }
                    HorizontalDivider(color = c.line.copy(alpha = 0.75f))
                }
                if (!actions.settingsNotice.isNullOrBlank()) {
                    SettingsNoticeBanner(actions.settingsNotice)
                }
                when (section) {
                    SettingsSection.General -> GeneralSettingsSection(
                        appearance = appearance,
                        actions = actions,
                        onRequestReset = onRequestReset,
                        swipeActions = swipeActions,
                        onSwipeActionsChange = onSwipeActionsChange,
                    )
                    SettingsSection.Appearance -> ThemeBackdropSettingsSection(appearance, actions)
                    SettingsSection.Display -> DisplayTypographySettingsSection(appearance, actions, state.serverSettings.sidebarThreadGroupTint)
                    SettingsSection.Templates -> PromptTemplatesSettingsContent()
                    SettingsSection.Providers -> ProvidersSettingsSection(state, actions, searchQuery)
                    SettingsSection.PeerLinks -> PeerLinksSettingsSection(state, actions)
                    SettingsSection.Defaults -> key(state.environment?.id) {
                        DefaultsSection(state, actions)
                    }
                    SettingsSection.Git -> key(state.environment?.id) { GitSection(state, actions) }
                    SettingsSection.Automation -> key(state.environment?.id) { BackgroundSettings(state, actions) }
                    SettingsSection.Advanced -> AdvancedHostSettings(state, actions, searchQuery)
                    SettingsSection.Registry, SettingsSection.History, SettingsSection.Host -> HostTools(state, actions, section)
                    SettingsSection.Diagnostics -> key(state.environment?.id) {
                        com.tajchert.trefoil.ui.shell.LocalDesktopWindowChrome.current?.renderDiagnostics?.invoke()
                        ServerDiagnosticsSettings(state, actions)
                        ServerStorageSettings(state, actions)
                        UsageRetentionSettings(state, actions)
                        StoragePolicySettings(state, actions)
                    }
                    SettingsSection.Server -> key(state.environment?.id) { ServerSettingsSection(state, actions) }
                    SettingsSection.Archived -> ArchivedThreadsSettingsSection(state, actions)
                    SettingsSection.About -> AboutSettingsSection(state, actions)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingsNoticeBanner(message: String) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = c.accentSoft,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusDot(c.accent, size = 8.dp)
            Text(message, style = TrefoilType.meta, color = c.text)
        }
    }
}

@Composable
internal fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        border = BorderStroke(1.dp, c.line),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                color = if (enabled) c.text else c.muted,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = TrefoilType.meta, color = c.muted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent,
                checkedTrackColor = c.accent,
                uncheckedThumbColor = c.muted,
                uncheckedTrackColor = c.s2,
                uncheckedBorderColor = c.line,
            ),
        )
    }
}

@Composable
internal fun <T> SettingsSegmentedSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Tf.colors
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = c.s2,
        border = BorderStroke(1.dp, c.line),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Surface(
                    onClick = { onSelect(value) },
                    enabled = enabled,
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) c.s1 else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, c.line) else null,
                    modifier = Modifier.weight(1f).focusRing(RoundedCornerShape(8.dp)).handPointer(enabled),
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = TrefoilType.meta.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = when {
                                isSelected && enabled -> c.text
                                isSelected -> c.text.copy(alpha = 0.65f)
                                enabled -> c.muted
                                else -> c.muted.copy(alpha = 0.55f)
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneralSettingsSection(
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
    onRequestReset: () -> Unit,
    swipeActions: SwipeActions? = null,
    onSwipeActionsChange: ((SwipeActions) -> Unit)? = null,
) {
    val c = Tf.colors
    var showSwipeDialog by remember { mutableStateOf(false) }
    SectionLabel(tr("Language & regional", "语言与时间"))
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Interface language", "界面语言"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            Text(
                tr("Changes apply immediately without restarting.", "切换后全应用界面立即生效，无需重启。"),
                style = TrefoilType.meta,
                color = c.muted,
            )
            SettingsSegmentedSelector(
                options = listOf(
                    AppLanguageMode.System to tr("System", "跟随系统"),
                    AppLanguageMode.Chinese to "简体中文",
                    AppLanguageMode.English to "English",
                ),
                selected = appearance.language,
                onSelect = { actions.onUpdateAppearance(appearance.copy(language = it)) },
            )
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Timestamp format", "时间显示格式"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            SettingsSegmentedSelector(
                options = listOf(
                    TimestampFormatMode.System to tr("System", "跟随系统"),
                    TimestampFormatMode.H24 to tr("24-hour", "24小时"),
                    TimestampFormatMode.H12 to tr("12-hour", "12小时"),
                ),
                selected = appearance.timestampFormat,
                onSelect = { actions.onUpdateAppearance(appearance.copy(timestampFormat = it)) },
            )
        }
        if (!actions.isDesktop) {
            HorizontalDivider(color = c.line)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Watch UI layout", "手表界面模式"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                Text(
                    tr("Auto switches to round/compact Watch UI on Wear OS or small screens. You can also preview it manually.", "在 Wear OS 或手表小屏上自动切换手表界面，也可在手机上手动开启预览。"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
                SettingsSegmentedSelector(
                    options = listOf(
                        WatchUiMode.Auto to tr("Auto", "自动"),
                        WatchUiMode.Watch to tr("Watch", "手表"),
                        WatchUiMode.Standard to tr("Standard", "标准"),
                    ),
                    selected = appearance.watchUiMode,
                    onSelect = { actions.onUpdateAppearance(appearance.copy(watchUiMode = it)) },
                )
            }
        }
    }

    SectionLabel(tr("Background & alerts", "后台与通知"))
    SettingsCard {
        if (!actions.isDesktop) {
            SettingsSwitchRow(
                title = tr("No background mode", "不挂后台（省电）"),
                subtitle = tr("Disconnect and exit immediately when leaving the app.", "切到后台或熄屏时立即断开连接并退出，不驻留后台。"),
                checked = actions.noBackgroundMode,
                onCheckedChange = actions.onNoBackgroundModeChange,
            )
            HorizontalDivider(color = c.line)
            SettingsSwitchRow(
                title = tr("Keep connected in background", "后台保持连接"),
                subtitle = tr("Maintain live streams while the app is minimized.", "切到后台时维持服务连接与实时流。"),
                checked = actions.keepConnected,
                onCheckedChange = actions.onKeepConnectedChange,
            )
            HorizontalDivider(color = c.line)
        }
        val onMinimizeToTray = actions.onMinimizeToTrayOnCloseChange
        if (onMinimizeToTray != null) {
            SettingsSwitchRow(
                title = tr("Minimize to system tray on close", "关闭窗口时最小化到系统托盘"),
                subtitle = tr("Keep running in the background tray when closing the window.", "点击关闭按钮时隐藏到系统托盘并保持后台通知运行。"),
                checked = actions.minimizeToTrayOnClose,
                onCheckedChange = onMinimizeToTray,
            )
            HorizontalDivider(color = c.line)
        }
        SettingsSwitchRow(
            title = tr("Agent notifications", "代理状态通知"),
            subtitle = tr("Notify when a turn needs approval or finishes.", "当任务需要确认或执行完成时推送提醒。"),
            checked = actions.agentNotifications,
            onCheckedChange = actions.onAgentNotificationsChange,
        )
        val onOnlyWhenNeeded = actions.onAgentNotificationsOnlyWhenNeededChange
        if (actions.agentNotifications && onOnlyWhenNeeded != null) {
            HorizontalDivider(color = c.line)
            SettingsSwitchRow(
                title = tr("Only when a thread needs me", "仅在需要我处理时提醒"),
                subtitle = tr("Stay quiet when a turn finishes; only notify when approval or input is needed.", "任务正常完成时保持静默，仅在需要批准或输入时推送提醒。"),
                checked = actions.agentNotificationsOnlyWhenNeeded,
                onCheckedChange = onOnlyWhenNeeded,
            )
        }
    }

    SectionLabel(tr("Workspace & defaults", "工作区与默认项"))
    SettingsCard {
        if (swipeActions != null && onSwipeActionsChange != null) {
            SettingsLinkRow(
                icon = Icons.Default.Tune,
                title = tr("Swipe actions", "滑动手势操作"),
                subtitle = tr(
                    "Right: ${swipeActions.right.label} · Left: ${swipeActions.left.label}",
                    "右滑：${swipeActions.right.label} · 左滑：${swipeActions.left.label}",
                ),
                onClick = { showSwipeDialog = true },
            )
            HorizontalDivider(color = c.line)
        }
        SettingsSwitchRow(
            title = tr("Hide test files in diffs", "在变更中隐藏测试文件"),
            subtitle = tr("Collapse test files by default in turn diff views.", "默认在轮次变更列表中过滤测试文件。"),
            checked = actions.hideTestFiles,
            onCheckedChange = actions.onHideTestFilesChange,
        )
        HorizontalDivider(color = c.line)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Reset local preferences", "恢复默认设置"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                Text(
                    tr("Restore theme, fonts, scale and layout defaults.", "将外观、字体、字号和布局恢复到默认配置。"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
            OutlinedButton(
                onClick = onRequestReset,
                border = BorderStroke(1.dp, c.red.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.red),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(tr("Restore defaults", "恢复默认设置"))
            }
        }
    }
    if (showSwipeDialog && swipeActions != null && onSwipeActionsChange != null) {
        SwipeActionsDialog(
            actions = swipeActions,
            onChange = onSwipeActionsChange,
            onDismiss = { showSwipeDialog = false },
        )
    }
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    showUpdateDot: Boolean = false,
    badgeCount: Int = 0,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .focusRing(RoundedCornerShape(10.dp))
            .handPointer(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(34.dp)) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (enabled) c.accentSoft else c.s2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) c.accent else c.muted)
            }
            if (showUpdateDot) {
                UpdateDot(ring = c.s1, modifier = Modifier.align(Alignment.TopEnd), size = 7.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                color = if (enabled) c.text else c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = TrefoilType.meta,
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badgeCount > 0) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = c.blueSoft,
            ) {
                RollingNumberText(
                    value = badgeCount,
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = c.blue,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    contentDescription = tr("$badgeCount updates available", "$badgeCount 项可用更新"),
                )
            }
        }
        Icon(
            TfIcons.ChevronRight,
            null,
            Modifier.size(17.dp),
            tint = if (enabled) c.muted.copy(alpha = 0.8f) else c.muted.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun ThemeBackdropSettingsSection(
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
) {
    val c = Tf.colors
    SectionLabel(tr("Theme & color palettes", "主题与配色"))
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Color theme", "主题模式"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            SettingsSegmentedSelector(
                options = listOf(
                    AppThemeMode.System to tr("System", "跟随系统"),
                    AppThemeMode.Dark to tr("Dark", "深色"),
                    AppThemeMode.Light to tr("Light", "浅色"),
                ),
                selected = appearance.themeMode,
                onSelect = { actions.onUpdateAppearance(appearance.copy(themeMode = it)) },
            )
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Color palette", "配色方案"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                    Text(
                        tr("${AppColorPalette.entries.size} themes", "${AppColorPalette.entries.size} 套主题"),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                    )
                }
            }
            val customBackdrop = platformCustomBackgroundImage()
            val monetSeed = rememberWallpaperMonetSeed(customBackdrop, appearance.customBackgroundImageRevision)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppColorPalette.entries.chunked(2).forEach { rowPalettes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowPalettes.forEach { palette ->
                            val isSelected = appearance.colorPalette == palette
                            val preview = resolveTrefoilColors(
                                palette = palette,
                                dark = c.isDark,
                                wallpaperSeed = if (palette == AppColorPalette.WallpaperMonet) monetSeed else null,
                            )
                            Surface(
                                onClick = { actions.onUpdateAppearance(appearance.copy(colorPalette = palette)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) c.accentSoft else c.s2,
                                border = BorderStroke(1.dp, if (isSelected) c.accent else c.line),
                                modifier = Modifier.weight(1f).focusRing(RoundedCornerShape(12.dp)).handPointer(),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier.size(12.dp).clip(CircleShape)
                                                .background(preview.bg)
                                                .border(BorderStroke(1.dp, preview.line), CircleShape),
                                        )
                                        Box(
                                            Modifier.size(12.dp).clip(CircleShape)
                                                .background(preview.s2)
                                                .border(BorderStroke(1.dp, preview.line), CircleShape),
                                        )
                                        Box(
                                            Modifier.size(12.dp).clip(CircleShape)
                                                .background(preview.accent),
                                        )
                                    }
                                    Text(
                                        appColorPaletteLabel(palette),
                                        modifier = Modifier.weight(1f),
                                        style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isSelected) {
                                        Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = c.accent)
                                    }
                                }
                            }
                        }
                        if (rowPalettes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (appearance.colorPalette == AppColorPalette.WallpaperMonet) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.s2,
                        border = BorderStroke(0.75.dp, c.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (monetSeed != null) {
                                val resolvedMonet = resolveTrefoilColors(AppColorPalette.WallpaperMonet, c.isDark, monetSeed)
                                Box(
                                    Modifier.size(14.dp).clip(CircleShape)
                                        .background(resolvedMonet.accent)
                                        .border(BorderStroke(1.dp, c.line), CircleShape),
                                )
                                Text(
                                    tr(
                                        "Extracted Monet accent from your wallpaper (${formatColorHex(resolvedMonet.accent)})",
                                        "已从当前背景壁纸提取莫奈主色（${formatColorHex(resolvedMonet.accent)}）",
                                    ),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Text(
                                    tr(
                                        "Choose a custom wallpaper image below to automatically extract a Monet color palette.",
                                        "在下方选择自定义背景壁纸后，将自动提取莫奈动态主题色。",
                                    ),
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    SectionLabel(tr("Background & frosted glass", "自定义背景与磨砂玻璃"))
    SettingsCard {
        rememberPlatformEnsureCustomBackgroundLoaded()
        var previewAppearance by remember(appearance) { mutableStateOf(appearance) }
        BackgroundLivePreviewCard(appearance = previewAppearance)
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                tr("Background base tone (non-pure-black)", "背景底色（支持非纯黑）"),
                style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                color = c.text,
            )
            Text(
                tr(
                    "Override pure black with softer charcoal or custom gray shades; also tunes the glass base under wallpapers.",
                    "可将纯黑背景设为柔和炭灰、石墨灰或自定义灰阶，开启壁纸后也会作为磨砂玻璃的底色基调。",
                ),
                style = TrefoilType.meta.copy(fontSize = 12.sp),
                color = c.muted,
            )
            val themeBaseBg = resolveTrefoilColors(appearance.colorPalette, c.isDark).bg
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppBackgroundTone.entries.chunked(2).forEach { rowTones ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowTones.forEach { tone ->
                            val isSelected = appearance.backgroundTone == tone
                            val swatch = resolveBackgroundBaseColor(
                                tone = tone,
                                grayLevel = previewAppearance.backgroundGrayLevel,
                                isDark = c.isDark,
                                themeBg = themeBaseBg,
                            )
                            Surface(
                                onClick = { actions.onUpdateAppearance(appearance.copy(backgroundTone = tone)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) c.accentSoft else c.s2,
                                border = BorderStroke(1.dp, if (isSelected) c.accent else c.line),
                                modifier = Modifier.weight(1f).focusRing(RoundedCornerShape(12.dp)).handPointer(),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        Modifier.size(14.dp).clip(CircleShape)
                                            .background(swatch)
                                            .border(BorderStroke(1.dp, c.line), CircleShape),
                                    )
                                    Text(
                                        appBackgroundToneLabel(tone),
                                        modifier = Modifier.weight(1f),
                                        style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isSelected) {
                                        Icon(TfIcons.Check, null, Modifier.size(15.dp), tint = c.accent)
                                    }
                                }
                            }
                        }
                        if (rowTones.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            AnimatedVisibility(visible = appearance.backgroundTone == AppBackgroundTone.CustomGray) {
                val grayLevel = previewAppearance.backgroundGrayLevel.coerceIn(MIN_BG_GRAY_LEVEL, MAX_BG_GRAY_LEVEL)
                val grayPct = ((grayLevel - MIN_BG_GRAY_LEVEL) / (MAX_BG_GRAY_LEVEL - MIN_BG_GRAY_LEVEL) * 100f)
                    .roundToInt()
                    .coerceIn(0, 100)
                val grayColor = resolveBackgroundBaseColor(
                    tone = AppBackgroundTone.CustomGray,
                    grayLevel = grayLevel,
                    isDark = c.isDark,
                    themeBg = themeBaseBg,
                )
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (c.isDark) tr("Non-black gray brightness", "非纯黑灰度明度") else tr("Paper gray tint", "浅色纸灰深度"),
                            modifier = Modifier.weight(1f, fill = false),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                            color = c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.weight(1f))
                        Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                            RollingNumericText(
                                text = "${formatColorHex(grayColor)} · $grayPct%",
                                style = TrefoilType.mono,
                                color = c.accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Slider(
                        value = grayLevel,
                        onValueChange = { raw ->
                            val snapped = ((raw * 100f).roundToInt() / 100f).coerceIn(MIN_BG_GRAY_LEVEL, MAX_BG_GRAY_LEVEL)
                            previewAppearance = previewAppearance.copy(backgroundGrayLevel = snapped)
                        },
                        onValueChangeFinished = {
                            if (previewAppearance.backgroundGrayLevel != appearance.backgroundGrayLevel) {
                                actions.onUpdateAppearance(appearance.copy(backgroundGrayLevel = previewAppearance.backgroundGrayLevel))
                            }
                        },
                        valueRange = MIN_BG_GRAY_LEVEL..MAX_BG_GRAY_LEVEL,
                        colors = SliderDefaults.colors(
                            thumbColor = c.accent,
                            activeTrackColor = c.accent,
                            inactiveTrackColor = c.s3,
                        ),
                    )
                }
            }
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            var customBgError by remember { mutableStateOf<String?>(null) }
            val loadedBgImage = platformCustomBackgroundImage()
            val hasCustomBg = loadedBgImage != null
            val imageActive = hasCustomBg && appearance.customBackgroundImageEnabled
            val bgLabel = appearance.customBackgroundImageName.takeIf { it.isNotBlank() }
                ?: tr("Custom wallpaper", "自定义背景图")
            val importBgFailFallback = tr("Failed to import background image.", "导入背景图片失败。")
            val pickCustomBg = rememberPlatformCustomBackgroundPicker { result ->
                result.onSuccess { importedName ->
                    customBgError = null
                    actions.onUpdateAppearance(
                        appearance.copy(
                            customBackgroundImageEnabled = true,
                            customBackgroundImageName = importedName,
                            customBackgroundImageRevision = appearance.customBackgroundImageRevision + 1L,
                        ),
                    )
                }.onFailure { err ->
                    customBgError = err.message ?: importBgFailFallback
                }
            }
            val clearCustomBg = rememberPlatformClearCustomBackground()

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr("Image wallpaper & frosted glass", "图片背景与磨砂玻璃"),
                        style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                        color = c.text,
                    )
                    Text(
                        tr(
                            "Layer adjustable frosted glass over any local photo or wallpaper.",
                            "选择任意本地图片作为背景，并在上方叠加可调模糊度与灰色系数的磨砂玻璃。",
                        ),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                    )
                }
                if (hasCustomBg) {
                    Switch(
                        checked = appearance.customBackgroundImageEnabled,
                        onCheckedChange = { enabled ->
                            actions.onUpdateAppearance(appearance.copy(customBackgroundImageEnabled = enabled))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = c.onAccent,
                            checkedTrackColor = c.accent,
                            uncheckedThumbColor = c.muted,
                            uncheckedTrackColor = c.s3,
                        ),
                    )
                }
            }

            Surface(
                onClick = pickCustomBg,
                shape = RoundedCornerShape(12.dp),
                color = if (imageActive) c.accentSoft else c.s2,
                border = BorderStroke(1.dp, if (imageActive) c.accent else c.line),
                modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(12.dp)).handPointer(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (loadedBgImage != null) {
                            Image(
                                bitmap = loadedBgImage,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .border(BorderStroke(1.dp, c.line), RoundedCornerShape(9.dp)),
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(c.s3)
                                    .border(BorderStroke(1.dp, c.line), RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.Palette, null, Modifier.size(20.dp), tint = c.muted)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (hasCustomBg) bgLabel else tr("Choose wallpaper image", "选择本地图片作为背景"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    imageActive -> tr("Active · adjust blur & frosted gray below", "已启用 · 可在下方实时调节模糊与磨砂灰阶")
                                    hasCustomBg -> tr("Saved · toggle switch above to enable", "已保存 · 打开上方开关即可启用")
                                    else -> tr("Supports JPG, PNG, WebP (auto-scaled locally)", "支持 JPG / PNG / WebP，自动本地优化保存")
                                },
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasCustomBg) {
                            TextButton(
                                onClick = {
                                    customBgError = null
                                    clearCustomBg()
                                    actions.onUpdateAppearance(
                                        appearance.copy(
                                            customBackgroundImageEnabled = false,
                                            customBackgroundImageName = "",
                                            customBackgroundImageRevision = appearance.customBackgroundImageRevision + 1L,
                                        ),
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                Text(tr("Remove", "移除"), style = TrefoilType.meta, color = c.red)
                            }
                        }
                        OutlinedButton(
                            onClick = pickCustomBg,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                if (hasCustomBg) tr("Replace", "更换") else tr("Choose", "选图"),
                                style = TrefoilType.meta,
                                color = c.text,
                            )
                        }
                    }
                }
            }
            customBgError?.let { err ->
                Text(err, style = TrefoilType.meta, color = c.red, modifier = Modifier.padding(start = 4.dp))
            }

            AnimatedVisibility(visible = imageActive) {
                val blurDp = previewAppearance.backgroundBlurDp.coerceIn(MIN_BG_BLUR_DP, MAX_BG_BLUR_DP)
                val frostGray = previewAppearance.backgroundFrostGray.coerceIn(MIN_BG_FROST_GRAY, MAX_BG_FROST_GRAY)
                val frostOpacity = previewAppearance.backgroundFrostOpacity.coerceIn(MIN_BG_FROST_OPACITY, MAX_BG_FROST_OPACITY)
                Column(
                    Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 1. Blur radius slider
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(tr("Blur strength", "磨砂模糊程度"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = c.text)
                                Text(
                                    tr("0 dp keeps the crisp original image; higher values diffuse softly.", "0 dp 保留原图清晰度，调高呈现柔焦毛玻璃效果。"),
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                    color = c.muted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                                RollingNumberText(
                                    value = blurDp.roundToInt(),
                                    suffix = " dp",
                                    style = TrefoilType.mono,
                                    color = c.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Slider(
                            value = blurDp,
                            onValueChange = { raw ->
                                val stepped = (raw.roundToInt().toFloat()).coerceIn(MIN_BG_BLUR_DP, MAX_BG_BLUR_DP)
                                previewAppearance = previewAppearance.copy(backgroundBlurDp = stepped)
                            },
                            onValueChangeFinished = {
                                if (previewAppearance.backgroundBlurDp != appearance.backgroundBlurDp) {
                                    actions.onUpdateAppearance(appearance.copy(backgroundBlurDp = previewAppearance.backgroundBlurDp))
                                }
                            },
                            valueRange = MIN_BG_BLUR_DP..MAX_BG_BLUR_DP,
                            colors = SliderDefaults.colors(
                                thumbColor = c.accent,
                                activeTrackColor = c.accent,
                                inactiveTrackColor = c.s3,
                            ),
                        )
                    }

                    // 2. Frosted-glass gray coefficient slider
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(tr("Frosted gray factor", "磨砂玻璃灰色系数"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = c.text)
                                Text(
                                    tr("0% follows theme ground; higher shifts the glass veil toward neutral frosted gray.", "0% 贴近主题/底色基调，调高向中性高级灰磨砂玻璃偏移。"),
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                    color = c.muted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                                RollingNumberText(
                                    value = (frostGray * 100f).roundToInt(),
                                    suffix = "%",
                                    style = TrefoilType.mono,
                                    color = c.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Slider(
                            value = frostGray,
                            onValueChange = { raw ->
                                val stepped = ((raw * 20f).roundToInt() / 20f).coerceIn(MIN_BG_FROST_GRAY, MAX_BG_FROST_GRAY)
                                previewAppearance = previewAppearance.copy(backgroundFrostGray = stepped)
                            },
                            onValueChangeFinished = {
                                if (previewAppearance.backgroundFrostGray != appearance.backgroundFrostGray) {
                                    actions.onUpdateAppearance(appearance.copy(backgroundFrostGray = previewAppearance.backgroundFrostGray))
                                }
                            },
                            valueRange = MIN_BG_FROST_GRAY..MAX_BG_FROST_GRAY,
                            colors = SliderDefaults.colors(
                                thumbColor = c.accent,
                                activeTrackColor = c.accent,
                                inactiveTrackColor = c.s3,
                            ),
                        )
                    }

                    // 3. Frosted-glass opacity / veil density slider
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(tr("Frosted veil opacity", "磨砂玻璃遮罩浓度"), style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = c.text)
                                Text(
                                    tr("Balances wallpaper visibility against text readability.", "控制磨砂遮罩的不透明度，平衡壁纸通透感与文字清晰度。"),
                                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                                    color = c.muted,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                                RollingNumberText(
                                    value = (frostOpacity * 100f).roundToInt(),
                                    suffix = "%",
                                    style = TrefoilType.mono,
                                    color = c.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Slider(
                            value = frostOpacity,
                            onValueChange = { raw ->
                                val stepped = ((raw * 50f).roundToInt() / 50f).coerceIn(MIN_BG_FROST_OPACITY, MAX_BG_FROST_OPACITY)
                                previewAppearance = previewAppearance.copy(backgroundFrostOpacity = stepped)
                            },
                            onValueChangeFinished = {
                                if (previewAppearance.backgroundFrostOpacity != appearance.backgroundFrostOpacity) {
                                    actions.onUpdateAppearance(appearance.copy(backgroundFrostOpacity = previewAppearance.backgroundFrostOpacity))
                                }
                            },
                            valueRange = MIN_BG_FROST_OPACITY..MAX_BG_FROST_OPACITY,
                            colors = SliderDefaults.colors(
                                thumbColor = c.accent,
                                activeTrackColor = c.accent,
                                inactiveTrackColor = c.s3,
                            ),
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = {
                                val reset = appearance.copy(
                                    backgroundBlurDp = DEFAULT_BG_BLUR_DP,
                                    backgroundFrostGray = DEFAULT_BG_FROST_GRAY,
                                    backgroundFrostOpacity = DEFAULT_BG_FROST_OPACITY,
                                )
                                previewAppearance = reset
                                actions.onUpdateAppearance(reset)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                tr("Reset frosted glass defaults", "恢复磨砂默认参数"),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayTypographySettingsSection(
    appearance: ClientAppearanceSettings,
    actions: SettingsActions,
    legacyGroupTint: Boolean,
) {
    val c = Tf.colors
    val currentZoom = normalizeUiZoom(appearance.uiZoom)
    var zoomDraft by remember(currentZoom) { mutableFloatStateOf(currentZoom) }
    val zoomPercent = (zoomDraft * 100f).roundToInt()
    val zoomPresets = listOf(0.80f, 0.90f, 1.00f, 1.10f, 1.25f)

    SectionLabel(tr("Page zoom", "页面缩放（类似网页 Ctrl+ / -）"))
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.ZoomIn, null, Modifier.size(18.dp), tint = c.accent)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(tr("Page zoom", "全局页面缩放"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                        Text(
                            if (actions.isDesktop) {
                                tr("Scales UI, icons & spacing proportionally. Shortcuts: Ctrl/Cmd + / - / 0.", "等比缩放文字、图标、按钮与间距；支持 Ctrl/Cmd + / - / 0 快捷键。")
                            } else {
                                tr("Scales the entire interface proportionally (text, icons, buttons & spacing).", "像浏览器缩放一样等比缩放整个页面（文字、图标、按钮与间距）。")
                            },
                            style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                            color = c.muted,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(shape = RoundedCornerShape(8.dp), color = c.accentSoft) {
                        RollingNumberText(
                            value = zoomPercent,
                            suffix = "%",
                            style = TrefoilType.mono.copy(fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    if (zoomPercent != 100) {
                        TextButton(
                            onClick = {
                                zoomDraft = 1.0f
                                actions.onUpdateAppearance(appearance.copy(uiZoom = 1.0f))
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Text(tr("Reset", "重置"), style = TrefoilType.meta.copy(fontSize = 12.sp), color = c.muted)
                        }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = {
                            val next = normalizeUiZoom(zoomDraft - UI_ZOOM_STEP)
                            zoomDraft = next
                            actions.onUpdateAppearance(appearance.copy(uiZoom = next))
                        },
                        enabled = zoomDraft > MIN_UI_ZOOM + 0.001f,
                        shape = RoundedCornerShape(10.dp),
                        color = c.s2,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp).handPointer(zoomDraft > MIN_UI_ZOOM + 0.001f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Remove,
                                tr("Zoom out", "缩小页面"),
                                Modifier.size(16.dp),
                                tint = if (zoomDraft > MIN_UI_ZOOM + 0.001f) c.text else c.muted.copy(alpha = 0.4f),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                tr("Smaller", "缩小"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                                color = if (zoomDraft > MIN_UI_ZOOM + 0.001f) c.text else c.muted.copy(alpha = 0.4f),
                                maxLines = 1,
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            val next = normalizeUiZoom(zoomDraft + UI_ZOOM_STEP)
                            zoomDraft = next
                            actions.onUpdateAppearance(appearance.copy(uiZoom = next))
                        },
                        enabled = zoomDraft < MAX_UI_ZOOM - 0.001f,
                        shape = RoundedCornerShape(10.dp),
                        color = c.s2,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp).handPointer(zoomDraft < MAX_UI_ZOOM - 0.001f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Add,
                                tr("Zoom in", "放大页面"),
                                Modifier.size(16.dp),
                                tint = if (zoomDraft < MAX_UI_ZOOM - 0.001f) c.text else c.muted.copy(alpha = 0.4f),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                tr("Larger", "放大"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                                color = if (zoomDraft < MAX_UI_ZOOM - 0.001f) c.text else c.muted.copy(alpha = 0.4f),
                                maxLines = 1,
                            )
                        }
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    zoomPresets.forEach { preset ->
                        val presetPct = (preset * 100f).roundToInt()
                        val selected = kotlin.math.abs(zoomDraft - preset) < 0.005f
                        Surface(
                            onClick = {
                                zoomDraft = preset
                                actions.onUpdateAppearance(appearance.copy(uiZoom = preset))
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) c.accentSoft else c.s2,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                            modifier = Modifier.heightIn(min = 36.dp).focusRing(RoundedCornerShape(10.dp)).handPointer(),
                        ) {
                            Box(
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$presetPct%",
                                    style = TrefoilType.mono.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) c.accent else c.text,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            Slider(
                value = zoomDraft,
                onValueChange = { raw ->
                    zoomDraft = normalizeUiZoom(raw)
                },
                onValueChangeFinished = {
                    if (zoomDraft != currentZoom) {
                        actions.onUpdateAppearance(appearance.copy(uiZoom = zoomDraft))
                    }
                },
                valueRange = MIN_UI_ZOOM..MAX_UI_ZOOM,
                steps = ((MAX_UI_ZOOM - MIN_UI_ZOOM) / UI_ZOOM_STEP).roundToInt() - 1,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent,
                    activeTrackColor = c.accent,
                    inactiveTrackColor = c.s3,
                ),
            )
        }
    }

    SectionLabel(tr("Fonts", "字体"))
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("UI font family", "界面字体"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            val uiFonts = listOf(
                AppUiFont.Inter to tr("Inter", "Inter"),
                AppUiFont.NeoXiHei to tr("Neo XiHei (PingFang)", "新晰黑（苹方风）"),
                AppUiFont.SystemSans to tr("System Sans", "系统无衬线"),
                AppUiFont.Serif to tr("Serif", "衬线体"),
                AppUiFont.Monospace to tr("Monospace", "等宽"),
                AppUiFont.ComicSans to "Comic Sans",
                AppUiFont.ComicSansBold to tr("Comic Sans Bold", "Comic Sans 粗体"),
                AppUiFont.Huninn to tr("Huninn (Rounded)", "粉圆体"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiFonts.chunked(2).forEach { rowFonts ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowFonts.forEach { (font, label) ->
                            val isSelected = appearance.uiFont == font
                            val family = resolveUiFontFamily(font)
                            Surface(
                                onClick = { actions.onUpdateAppearance(appearance.copy(uiFont = font)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) c.accentSoft else c.s2,
                                border = BorderStroke(1.dp, if (isSelected) c.accent else c.line),
                                modifier = Modifier.weight(1f).focusRing(RoundedCornerShape(12.dp)).handPointer(),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            label,
                                            style = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isSelected) {
                                            Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
                                        }
                                    }
                                    Text(
                                        tr("AaBbCc · Sample", "AaBb · 排版示例"),
                                        style = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp),
                                        color = c.muted,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (rowFonts.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            var customFontError by remember { mutableStateOf<String?>(null) }
            rememberPlatformEnsureCustomFontLoaded()
            val loadedCustomFont = platformCustomUiFontFamily()
            val hasCustomFont = loadedCustomFont != null
            val isCustomSelected = appearance.uiFont == AppUiFont.Custom && hasCustomFont
            val customLabel = appearance.customUiFontName.takeIf { it.isNotBlank() } ?: tr("Custom font", "自定义字体")
            val importFailFallback = tr("Failed to import font.", "导入字体失败。")
            val pickCustomFont = rememberPlatformCustomFontPicker { result ->
                result.onSuccess { importedName ->
                    customFontError = null
                    actions.onUpdateAppearance(
                        appearance.copy(
                            uiFont = AppUiFont.Custom,
                            customUiFontName = importedName,
                        ),
                    )
                }.onFailure { err ->
                    customFontError = err.message ?: importFailFallback
                }
            }
            val clearCustomFont = rememberPlatformClearCustomFont()
            Surface(
                onClick = {
                    if (hasCustomFont) {
                        actions.onUpdateAppearance(appearance.copy(uiFont = AppUiFont.Custom))
                    } else {
                        pickCustomFont()
                    }
                },
                shape = RoundedCornerShape(12.dp),
                color = if (isCustomSelected) c.accentSoft else c.s2,
                border = BorderStroke(1.dp, if (isCustomSelected) c.accent else c.line),
                modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(12.dp)).handPointer(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (hasCustomFont) customLabel else tr("Custom font (.ttf / .otf)", "自定义字体（导入 .ttf / .otf）"),
                                style = TextStyle(
                                    fontFamily = loadedCustomFont ?: FontFamily.Default,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                ),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isCustomSelected) {
                                Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
                            }
                        }
                        Text(
                            text = if (hasCustomFont) {
                                tr("AaBbCc · Custom font preview", "AaBb · 已导入本地字体，点击即可切换")
                            } else {
                                tr("Import PingFang, WenKai, or any local font file", "支持导入真·苹方、霞鹜文楷等任意本地字体")
                            },
                            style = TextStyle(
                                fontFamily = loadedCustomFont ?: FontFamily.Default,
                                fontWeight = FontWeight.Normal,
                                fontSize = 12.sp,
                            ),
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = pickCustomFont,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Text(
                                if (hasCustomFont) tr("Replace", "更换") else tr("Import", "导入"),
                                style = TrefoilType.meta,
                                color = c.text,
                            )
                        }
                        if (hasCustomFont) {
                            TextButton(
                                onClick = {
                                    customFontError = null
                                    clearCustomFont()
                                    actions.onUpdateAppearance(
                                        appearance.copy(
                                            uiFont = if (appearance.uiFont == AppUiFont.Custom) AppUiFont.Inter else appearance.uiFont,
                                            customUiFontName = "",
                                        ),
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 32.dp),
                            ) {
                                Text(tr("Remove", "移除"), style = TrefoilType.meta, color = c.red)
                            }
                        }
                    }
                }
            }
            customFontError?.let { err ->
                Text(err, style = TrefoilType.meta, color = c.red, modifier = Modifier.padding(start = 4.dp))
            }
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Code font family", "代码字体"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            val codeFonts = listOf(
                AppCodeFont.JetBrainsMono to "JetBrains Mono",
                AppCodeFont.SystemDefault to tr("System Default", "系统默认"),
                AppCodeFont.SystemMono to tr("System Mono", "系统等宽"),
                AppCodeFont.NeoXiHei to tr("Neo XiHei (PingFang)", "新晰黑（苹方风）"),
                AppCodeFont.ComicSans to "Comic Sans",
                AppCodeFont.ComicSansBold to tr("Comic Sans Bold", "Comic Sans 粗体"),
                AppCodeFont.Huninn to tr("Huninn (Rounded)", "粉圆体"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                codeFonts.chunked(2).forEach { rowFonts ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowFonts.forEach { (font, label) ->
                            val isSelected = appearance.codeFont == font
                            val family = resolveCodeFontFamily(font)
                            Surface(
                                onClick = { actions.onUpdateAppearance(appearance.copy(codeFont = font)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) c.accentSoft else c.s2,
                                border = BorderStroke(1.dp, if (isSelected) c.accent else c.line),
                                modifier = Modifier.weight(1f).focusRing(RoundedCornerShape(12.dp)).handPointer(),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            label,
                                            modifier = Modifier.weight(1f, fill = false),
                                            style = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isSelected) {
                                            Icon(TfIcons.Check, null, Modifier.size(16.dp), tint = c.accent)
                                        }
                                    }
                                    Text(
                                        "val n = 42",
                                        style = TextStyle(fontFamily = family, fontSize = 12.sp),
                                        color = c.muted,
                                    )
                                }
                            }
                        }
                        if (rowFonts.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    SectionLabel(tr("Sizing, weight & live preview", "字号、粗细与实时预览"))
    SettingsCard {
        val currentFontScale = appearance.fontScale.coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)
        var fontScaleDraft by remember(currentFontScale) { mutableFloatStateOf(currentFontScale) }
        val currentWeightOffset = normalizeFontWeightOffset(appearance.fontWeightOffset)
        var weightOffsetDraft by remember(currentWeightOffset) { mutableIntStateOf(currentWeightOffset) }
        val currentCodeFontSize = appearance.codeFontSizeSp.coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)
        var codeFontSizeDraft by remember(currentCodeFontSize) { mutableIntStateOf(currentCodeFontSize) }

        val percent = (fontScaleDraft * 100f).roundToInt()
        val weightOffset = weightOffsetDraft
        val displayWeight = BASE_BODY_FONT_WEIGHT + weightOffset
        val weightLabel = when (weightOffset) {
            -100 -> tr("Light", "偏细")
            -50 -> tr("Light+", "微细")
            0 -> tr("Regular", "标准")
            50 -> tr("Book", "略粗")
            100 -> tr("Medium", "偏粗")
            150 -> tr("Medium+", "较粗")
            else -> tr("SemiBold", "加粗")
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Global UI scale", "全局界面字号"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                    RollingNumberText(
                        value = percent,
                        suffix = "%",
                        style = TrefoilType.mono,
                        color = c.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Slider(
                value = fontScaleDraft,
                onValueChange = { raw ->
                    fontScaleDraft = ((raw * 20f).roundToInt() / 20f).coerceIn(MIN_UI_FONT_SCALE, MAX_UI_FONT_SCALE)
                },
                onValueChangeFinished = {
                    if (fontScaleDraft != currentFontScale) {
                        actions.onUpdateAppearance(appearance.copy(fontScale = fontScaleDraft))
                    }
                },
                valueRange = MIN_UI_FONT_SCALE..MAX_UI_FONT_SCALE,
                steps = 8,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent,
                    activeTrackColor = c.accent,
                    inactiveTrackColor = c.s3,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Font weight", "自定义字体粗细"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                    Text(
                        tr(
                            "Shifts UI and code weight together while preserving title contrast.",
                            "全局微调界面与代码字重，同时保留标题与正文的粗细层次。",
                        ),
                        style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                        color = c.muted,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                    RollingNumericText(
                        text = "$displayWeight · $weightLabel",
                        style = TrefoilType.mono,
                        color = c.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Slider(
                value = weightOffsetDraft.toFloat(),
                onValueChange = { raw ->
                    weightOffsetDraft = normalizeFontWeightOffset(raw.roundToInt())
                },
                onValueChangeFinished = {
                    if (weightOffsetDraft != currentWeightOffset) {
                        actions.onUpdateAppearance(appearance.copy(fontWeightOffset = weightOffsetDraft))
                    }
                },
                valueRange = MIN_FONT_WEIGHT_OFFSET.toFloat()..MAX_FONT_WEIGHT_OFFSET.toFloat(),
                steps = ((MAX_FONT_WEIGHT_OFFSET - MIN_FONT_WEIGHT_OFFSET) / FONT_WEIGHT_OFFSET_STEP) - 1,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent,
                    activeTrackColor = c.accent,
                    inactiveTrackColor = c.s3,
                ),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = c.s2,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val previewFamily = resolveUiFontFamily(appearance.uiFont)
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        tr("Typography preview", "排版效果预览"),
                        style = TextStyle(
                            fontFamily = previewFamily,
                            fontWeight = adjustFontWeight(FontWeight.SemiBold, weightOffset),
                            fontSize = 14.sp,
                        ),
                        color = c.text,
                    )
                    Text(
                        tr(
                            "Assistant messages, thread titles and tool summaries scale seamlessly with your preference.",
                            "对话正文、列表标题与工具摘要将按照当前字号与粗细实时渲染。",
                        ),
                        style = TextStyle(
                            fontFamily = previewFamily,
                            fontWeight = adjustFontWeight(FontWeight.Normal, weightOffset),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        ),
                        color = c.muted,
                    )
                }
            }
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Code font size", "代码字号"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
                Surface(shape = RoundedCornerShape(8.dp), color = c.s2) {
                    RollingNumberText(
                        value = codeFontSizeDraft,
                        suffix = "sp",
                        style = TrefoilType.mono,
                        color = c.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Slider(
                value = codeFontSizeDraft.toFloat(),
                onValueChange = { raw ->
                    codeFontSizeDraft = raw.roundToInt().coerceIn(MIN_CODE_FONT_SIZE_SP, MAX_CODE_FONT_SIZE_SP)
                },
                onValueChangeFinished = {
                    if (codeFontSizeDraft != currentCodeFontSize) {
                        actions.onUpdateAppearance(appearance.copy(codeFontSizeSp = codeFontSizeDraft))
                    }
                },
                valueRange = MIN_CODE_FONT_SIZE_SP.toFloat()..MAX_CODE_FONT_SIZE_SP.toFloat(),
                steps = MAX_CODE_FONT_SIZE_SP - MIN_CODE_FONT_SIZE_SP - 1,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent,
                    activeTrackColor = c.accent,
                    inactiveTrackColor = c.s3,
                ),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = c.s2,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val codeFamily = resolveCodeFontFamily(appearance.codeFont)
                Text(
                    text = "fun greet(name: String): String {\n    return \"Hello, \$name\"\n}",
                    style = TextStyle(
                        fontFamily = codeFamily,
                        fontWeight = adjustFontWeight(FontWeight.Normal, weightOffset),
                        fontSize = codeFontSizeDraft.sp,
                        lineHeight = (codeFontSizeDraft + 6).sp,
                    ),
                    color = c.text,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }

    SectionLabel(tr("Layout & navigation", "阅读宽度与分屏行为"))
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Chat reading width", "对话阅读宽度"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            Text(
                tr("Controls maximum prose width on wide displays.", "在平板或桌面宽屏下限制对话正文的最大阅读宽度。"),
                style = TrefoilType.meta,
                color = c.muted,
            )
            SettingsSegmentedSelector(
                options = listOf(
                    ChatWidthMode.Comfortable to tr("Comfortable", "舒适"),
                    ChatWidthMode.Wide to tr("Wide", "宽屏"),
                    ChatWidthMode.Full to tr("Full", "全宽"),
                ),
                selected = appearance.chatWidth,
                onSelect = { actions.onUpdateAppearance(appearance.copy(chatWidth = it)) },
            )
        }
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Side thread opening", "子线程打开方式"), style = TrefoilType.rowTitle.copy(fontSize = 15.sp), color = c.text)
            Text(
                tr("Choose where subagent or side-chat threads appear.", "决定打开子代理或旁支对话时的默认展示区域。"),
                style = TrefoilType.meta,
                color = c.muted,
            )
            SettingsSegmentedSelector(
                options = listOf(
                    SideThreadOpenMode.Auto to tr("Auto", "自动"),
                    SideThreadOpenMode.Panel to tr("Side panel", "优先右侧分屏"),
                    SideThreadOpenMode.Main to tr("Main view", "主视图"),
                ),
                selected = appearance.sideThreadOpenMode,
                onSelect = { actions.onUpdateAppearance(appearance.copy(sideThreadOpenMode = it)) },
            )
        }
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Thread group background tint", "对话分组背景色调"),
            subtitle = tr("Use the group icon color to tint grouped threads on this device.", "在本机使用分组图标的颜色为组内对话添加背景色。"),
            checked = appearance.sidebarThreadGroupTint ?: legacyGroupTint,
            enabled = true,
            onCheckedChange = { actions.onUpdateAppearance(appearance.copy(sidebarThreadGroupTint = it)) },
        )
    }
}

private val providerAccentPalette = listOf(
    "#8EDB9B",
    "#82BCFF",
    "#F4B55B",
    "#F28B82",
    "#C5A3FF",
    "#6ED8C7",
)

@Composable
private fun ProvidersSettingsSection(
    state: ClientState,
    actions: SettingsActions,
    searchQuery: String,
) {
    val c = Tf.colors
    val connected = state.connection == ConnectionStatus.Connected
    val refreshing = "refresh_all" in actions.providerActionBusy || "refresh" in actions.providerActionBusy || "all" in actions.providerActionBusy
    val updatingAll = "update_all" in actions.providerActionBusy || "updateAll" in actions.providerActionBusy
    val anyUpdateAvailable = state.providers.any { it.enabled && it.updateAvailable }
    val anyProviderUpdating = remember(state.providers, actions.providerActionBusy, updatingAll) {
        updatingAll || state.providers.any { p ->
            p.instanceId in actions.providerActionBusy ||
                p.driver in actions.providerActionBusy ||
                p.updateStatus.equals("queued", ignoreCase = true) ||
                p.updateStatus.equals("updating", ignoreCase = true) ||
                p.updateStatus.equals("running", ignoreCase = true)
        }
    }

    SettingsCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        state.environment?.name ?: tr("No environment selected", "未选择环境"),
                        style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusDot(if (connected) c.green else c.amber, size = 7.dp)
                        RollingNumericText(
                            text = if (connected) {
                                tr("${state.providers.size} providers configured", "已配置 ${state.providers.size} 个供应商")
                            } else {
                                tr("Connect to manage providers", "连接环境后可管理供应商")
                            },
                            style = TrefoilType.meta,
                            color = c.muted,
                            overflow = TextOverflow.Ellipsis,
                            allowTrailingEllipsis = true,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = actions.onRefreshProviders,
                    enabled = connected && !refreshing && !anyProviderUpdating,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.line),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 34.dp),
                ) {
                    if (refreshing) {
                        WorkingSpinner(size = 13.dp, color = c.accent)
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(TfIcons.Refresh, null, Modifier.size(14.dp), tint = c.text)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(tr("Refresh", "刷新状态"), style = TrefoilType.meta, color = c.text, maxLines = 1, softWrap = false)
                }
                if (anyUpdateAvailable && state.canManageProviders) {
                    Button(
                        onClick = actions.onUpdateAllProviders,
                        enabled = connected && !updatingAll && !anyProviderUpdating,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 34.dp),
                    ) {
                        if (updatingAll) {
                            WorkingSpinner(size = 13.dp, color = c.onAccent)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            tr("Update all", "全部更新"),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    if (!connected && state.providers.isEmpty()) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TfIcons.Sparkle, null, Modifier.size(28.dp), tint = c.muted)
                Text(
                    tr("Connect to a machine", "请先连接一台设备"),
                    style = TrefoilType.rowTitle,
                    color = c.text,
                )
                Text(
                    tr(
                        "Provider runtimes, CLI upgrades and model preferences are synced from the connected host.",
                        "供应商运行状态、CLI 升级与模型显示偏好将从已连接的主机同步。",
                    ),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
        }
        return
    }

    if (state.providers.isEmpty()) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(TfIcons.Sparkle, null, Modifier.size(28.dp), tint = c.muted)
                Text(tr("No providers reported", "暂无供应商实例"), style = TrefoilType.rowTitle, color = c.text)
                Text(
                    tr("Try refreshing status to probe available agent CLIs on this host.", "点击右上角「刷新状态」以重新探测主机上的可用代理。"),
                    style = TrefoilType.meta,
                    color = c.muted,
                )
            }
        }
        return
    }

    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }
    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val visibleProviders = if (normalizedQuery.isEmpty()) {
        state.providers
    } else {
        state.providers.filter { p ->
            val pModels = state.models.filter { it.instanceId == p.instanceId }
            val hitSelf = listOfNotNull(p.driver, p.instanceId, p.displayName, providerDisplayName(p))
                .any { normalizedQuery in it.lowercase(Locale.ROOT) }
            val hitModel = pModels.any { normalizedQuery in it.label.lowercase(Locale.ROOT) || normalizedQuery in it.model.lowercase(Locale.ROOT) }
            hitSelf || hitModel
        }
    }

    if (visibleProviders.isEmpty()) {
        SettingsCard {
            Text(
                tr("No matching providers or models.", "未找到匹配的供应商或模型。"),
                style = TrefoilType.preview,
                color = c.muted,
            )
        }
        return
    }

    visibleProviders.forEach { p ->
        val providerModels = remember(state.models, p.instanceId) {
            state.models.filter { it.instanceId == p.instanceId }
        }
        val expanded = expandedMap[p.instanceId] == true
        ProviderInstanceCard(
            provider = p,
            models = providerModels,
            state = state,
            actions = actions,
            connected = connected,
            expanded = expanded,
            onToggleExpand = { expandedMap[p.instanceId] = !expanded },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderInstanceCard(
    provider: ProviderInstance,
    models: List<ModelOption>,
    state: ClientState,
    actions: SettingsActions,
    connected: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val c = Tf.colors
    val clipboard = LocalClipboardManager.current
    val displayName = providerDisplayName(provider)
    val pStatus: String? = provider.status
    val pVersion: String? = provider.version
    val pAuthLabel: String? = provider.authLabel
    val pMessage: String? = provider.message
    val pUpdateAvailable: Boolean? = provider.updateAvailable
    val pLatestVersion: String? = provider.latestVersion
    val pUpdateCommand: String? = provider.updateCommand
    val pUpdateStatus: String? = provider.updateStatus
    val pUpdateMessage: String? = provider.updateMessage

    val isUpdating = provider.instanceId in actions.providerActionBusy ||
        provider.driver in actions.providerActionBusy ||
        pUpdateStatus.equals("queued", ignoreCase = true) ||
        pUpdateStatus.equals("updating", ignoreCase = true) ||
        pUpdateStatus.equals("running", ignoreCase = true)

    val statusDotColor = when {
        !provider.enabled -> c.muted
        pStatus.equals("ready", ignoreCase = true) -> c.green
        pStatus.equals("error", ignoreCase = true) || pStatus.equals("unauthenticated", ignoreCase = true) -> c.red
        pStatus.equals("warning", ignoreCase = true) || pStatus.equals("degraded", ignoreCase = true) -> c.amber
        else -> c.blue
    }
    val driverBadge = provider.driver.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) }
    val summaryParts = listOfNotNull(
        pStatus?.takeIf { it.isNotBlank() }?.let { localizedProviderStatus(it) },
        driverBadge,
        pAuthLabel?.takeIf { it.isNotBlank() },
        pMessage?.takeIf { it.isNotBlank() },
    )
    val accentParsed = provider.accentColor?.trim()?.let(::parsePlatformHexColor)
    val localizedUpdateMessage = when {
        pUpdateMessage.isNullOrBlank() -> null
        pUpdateMessage.equals("Provider updated.", ignoreCase = true) -> tr("Provider updated.", "供应商已更新完成")
        else -> pUpdateMessage
    }
    val showUpdateBar = pUpdateAvailable == true || provider.manualUpdateRequired || isUpdating || !localizedUpdateMessage.isNullOrBlank() ||
        (!pUpdateStatus.isNullOrBlank() && !pUpdateStatus.equals("idle", ignoreCase = true))

    SettingsCard {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(34.dp).background(c.s2, CircleShape).border(1.dp, c.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    ProviderMark(provider.driver, displayName, Modifier.size(21.dp))
                }
                if (accentParsed != null) {
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .size(10.dp)
                            .background(accentParsed, CircleShape)
                            .border(1.5.dp, c.s1, CircleShape),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        displayName,
                        modifier = Modifier.weight(1f, fill = false),
                        style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!pVersion.isNullOrBlank()) {
                        Surface(shape = RoundedCornerShape(6.dp), color = c.s2) {
                            Text(
                                pVersion,
                                style = TrefoilType.mono.copy(fontSize = 11.sp),
                                color = c.muted,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusDot(statusDotColor, size = 7.dp)
                    Text(
                        summaryParts.joinToString(" · ").ifEmpty {
                            if (provider.enabled) tr("Enabled", "已启用") else tr("Disabled", "已禁用")
                        },
                        style = TrefoilType.meta,
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = provider.enabled,
                onCheckedChange = { next ->
                    actions.onUpdateProviderInstance(provider.instanceId, null, null, next)
                },
                enabled = connected && state.canManageProviders,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = c.onAccent,
                    checkedTrackColor = c.accent,
                    uncheckedThumbColor = c.muted,
                    uncheckedTrackColor = c.s2,
                    uncheckedBorderColor = c.line,
                ),
            )
            Icon(
                if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                contentDescription = tr("Expand provider", "展开供应商详情"),
                modifier = Modifier.size(18.dp),
                tint = c.muted,
            )
        }

        if (showUpdateBar) {
            val isSuccess = pUpdateStatus.equals("succeeded", ignoreCase = true) ||
                pUpdateMessage.equals("Provider updated.", ignoreCase = true)
            val isFailed = pUpdateStatus.equals("failed", ignoreCase = true)
            val barText = when {
                isUpdating -> localizedUpdateMessage
                    ?: if (pUpdateStatus.equals("queued", ignoreCase = true)) tr("Update queued…", "等待其他更新完成…") else tr("Updating provider…", "正在更新供应商…")
                isFailed -> localizedUpdateMessage ?: tr("Update failed", "更新失败")
                !localizedUpdateMessage.isNullOrBlank() && pUpdateAvailable != true && !provider.manualUpdateRequired -> localizedUpdateMessage
                provider.recommendedInstallVersion != null -> tr("Recommended version · ${provider.recommendedInstallVersion}", "建议安装兼容版本 · ${provider.recommendedInstallVersion}")
                pUpdateAvailable == true && !pLatestVersion.isNullOrBlank() -> tr("Update available · $pLatestVersion", "可更新至 $pLatestVersion")
                provider.manualUpdateRequired && !pLatestVersion.isNullOrBlank() -> tr("Latest $pLatestVersion · Update on host machine", "最新 $pLatestVersion · 请在宿主机手动更新")
                provider.manualUpdateRequired -> tr("Update this provider on the host machine.", "请在该环境所在机器上手动更新此提供方。")
                !localizedUpdateMessage.isNullOrBlank() -> localizedUpdateMessage
                else -> tr("Update available", "有可用更新")
            }
            val barTextColor = when {
                isFailed -> c.red
                isSuccess && pUpdateAvailable != true -> c.green
                pUpdateAvailable == true -> c.text
                else -> c.muted
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = c.s2,
                border = BorderStroke(1.dp, if (isFailed) c.red.copy(alpha = 0.35f) else if (pUpdateAvailable == true) c.accent.copy(alpha = 0.28f) else c.line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isUpdating) {
                        WorkingSpinner(size = 13.dp, color = c.accent)
                    } else if (isSuccess && pUpdateAvailable != true) {
                        Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.green)
                    } else {
                        StatusDot(if (isFailed) c.red else if (provider.manualUpdateRequired) c.amber else c.accent, size = 7.dp)
                    }
                    Text(
                        text = barText,
                        modifier = Modifier.weight(1f),
                        style = TrefoilType.meta,
                        color = barTextColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (pUpdateAvailable == true || isUpdating) {
                        OutlinedButton(
                            onClick = { actions.onUpdateProvider(provider.driver, provider.instanceId, provider.recommendedInstallVersion) },
                            enabled = connected && state.canManageProviders && !isUpdating,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = when {
                                    isUpdating -> tr("Updating", "更新中")
                                    provider.recommendedInstallVersion != null -> tr("Install", "安装")
                                    else -> tr("Update", "立即更新")
                                },
                                style = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = c.accent,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HorizontalDivider(color = c.line)
                var nameDraft by remember(provider.instanceId, provider.displayName) {
                    mutableStateOf(provider.displayName.orEmpty())
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        singleLine = true,
                        enabled = connected && state.canManageProviders,
                        label = { Text(tr("Display name", "显示名称")) },
                        placeholder = { Text(displayName) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.line,
                            focusedTextColor = c.text,
                            unfocusedTextColor = c.text,
                            focusedLabelColor = c.accent,
                            unfocusedLabelColor = c.muted,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            actions.onUpdateProviderInstance(
                                provider.instanceId,
                                nameDraft.trim(),
                                null,
                                null,
                            )
                        },
                        enabled = connected && state.canManageProviders && nameDraft.trim() != provider.displayName.orEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    ) {
                        Text(tr("Save", "保存"))
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Accent color", "强调色"), style = TrefoilType.meta, color = c.muted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        providerAccentPalette.forEach { hex ->
                            val swatch = parsePlatformHexColor(hex) ?: c.accent
                            val selectedSwatch = provider.accentColor.equals(hex, ignoreCase = true)
                            Box(
                                Modifier.size(28.dp)
                                    .clip(CircleShape)
                                    .background(swatch, CircleShape)
                                    .border(
                                        width = if (selectedSwatch) 2.5.dp else 1.dp,
                                        color = if (selectedSwatch) c.text else c.line,
                                        shape = CircleShape,
                                    )
                                    .clickable(enabled = connected && state.canManageProviders) {
                                        actions.onUpdateProviderInstance(provider.instanceId, null, hex, null)
                                    }
                                    .handPointer(connected && state.canManageProviders),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selectedSwatch) {
                                    Icon(
                                        TfIcons.Check,
                                        null,
                                        Modifier.size(14.dp),
                                        tint = if (swatch.luminance() > 0.4f) Color.Black else Color.White,
                                    )
                                }
                            }
                        }
                        if (!provider.accentColor.isNullOrBlank()) {
                            TextButton(
                                onClick = { actions.onUpdateProviderInstance(provider.instanceId, null, "", null) },
                                enabled = connected && state.canManageProviders,
                            ) {
                                Text(tr("Clear", "清除"), style = TrefoilType.meta, color = c.muted)
                            }
                        }
                    }
                }

                if (!pUpdateCommand.isNullOrBlank()) {
                    var copied by remember(pUpdateCommand) { mutableStateOf(false) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("Upgrade command", "升级命令"), style = TrefoilType.meta, color = c.muted)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.s2,
                            border = BorderStroke(1.dp, c.line),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    pUpdateCommand,
                                    style = TrefoilType.mono,
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                )
                                TfIconButton(
                                    icon = if (copied) TfIcons.Check else Icons.Default.ContentCopy,
                                    label = if (copied) tr("Copied", "已复制") else tr("Copy command", "复制命令"),
                                    onClick = {
                                        clipboard.setText(AnnotatedString(pUpdateCommand))
                                        copied = true
                                    },
                                    Modifier.size(32.dp),
                                    iconSize = 16.dp,
                                    tint = if (copied) c.accent else c.muted,
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RollingNumericText(
                        text = tr("Models (${models.size})", "可用模型 (${models.size})"),
                        style = TrefoilType.meta,
                        color = c.muted,
                    )
                    if (models.isEmpty()) {
                        Text(
                            tr("No models reported for this provider.", "该供应商暂无可用模型。"),
                            style = TrefoilType.meta,
                            color = c.muted,
                        )
                    } else {
                        val hiddenSet = state.modelPreferences.hiddenModels[provider.instanceId].orEmpty()
                        val canEditPrefs = connected && state.shellLive && state.canWriteSettings && state.modelPreferences.synced
                        val savedOrder = state.modelPreferences.modelOrder[provider.instanceId].orEmpty()
                        if (canEditPrefs && "providerModelPreferences" in state.serverSettings.reportedKeys) {
                            key(state.environment?.id) { ProviderModelOrder(provider.instanceId, models, savedOrder, actions) }
                        }
                        val ordered = remember(models, savedOrder) {
                            val ranks = savedOrder.withIndex().associate { it.value to it.index }
                            if (ranks.isEmpty()) models else models.sortedBy { ranks[it.model] ?: Int.MAX_VALUE }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ordered.forEach { model ->
                                val key = ModelKey.of(model)
                                val isFav = state.modelPreferences.isFavorite(model)
                                val isHidden = model.model in hiddenSet
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = c.s2,
                                    border = BorderStroke(1.dp, c.line),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    model.label,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                    style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isHidden) c.muted else c.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                model.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                                                    Surface(shape = RoundedCornerShape(5.dp), color = c.accentSoft) {
                                                        Text(
                                                            badge,
                                                            style = TrefoilType.meta.copy(fontSize = 10.sp),
                                                            color = c.accent,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                model.model,
                                                style = TrefoilType.mono.copy(fontSize = 11.sp),
                                                color = c.muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        TfIconButton(
                                            icon = if (isFav) TfIcons.StarFilled else TfIcons.Star,
                                            label = if (isFav) tr("Unstar model", "取消收藏") else tr("Favorite model", "收藏模型"),
                                            onClick = { actions.onToggleModelFavorite(key, !isFav) },
                                            Modifier.size(34.dp),
                                            enabled = canEditPrefs,
                                            iconSize = 17.dp,
                                            tint = if (isFav) c.amber else c.muted,
                                        )
                                        TfIconButton(
                                            icon = if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            label = if (isHidden) tr("Show model", "显示模型") else tr("Hide model", "隐藏模型"),
                                            onClick = { actions.onToggleModelHidden(key, !isHidden) },
                                            Modifier.size(34.dp),
                                            enabled = canEditPrefs,
                                            iconSize = 17.dp,
                                            tint = if (isHidden) c.muted else c.text,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun localizedProviderStatus(status: String): String = when (status.lowercase(Locale.ROOT)) {
    "ready" -> tr("Ready", "就绪")
    "error" -> tr("Error", "异常")
    "warning" -> tr("Warning", "警告")
    "disabled" -> tr("Disabled", "已禁用")
    "unauthenticated" -> tr("Not signed in", "未登录")
    else -> status
}

@Composable
private fun DefaultsSection(state: ClientState, actions: SettingsActions) {
    val c = Tf.colors
    val canWriteSettings = state.connection == ConnectionStatus.Connected && state.canWriteSettings && state.shellLive
    ModelDefaultsSettings(state, actions, canWriteSettings)
    SectionLabel(tr("Default runtime permission", "默认运行权限"))
    SettingsCard {
        Text(
            tr(
                "Applied when starting a new thread unless overridden per project.",
                "新建对话时默认采用该运行权限级别（项目单独覆盖除外）。",
            ),
            style = TrefoilType.meta,
            color = c.muted,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RuntimeMode.entries.forEach { mode ->
                val isSelected = state.defaultRuntimeMode == mode
                Surface(
                    onClick = { actions.onSetDefaultRuntimeMode(mode) },
                    enabled = canWriteSettings,
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) c.accentSoft else c.s2,
                    border = BorderStroke(1.dp, if (isSelected) c.accent else c.line),
                    modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(12.dp)).handPointer(canWriteSettings),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            enabled = canWriteSettings,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                localizedRuntimeModeLabel(mode),
                                style = TrefoilType.rowTitle.copy(fontSize = 14.sp),
                                color = if (canWriteSettings || isSelected) c.text else c.muted,
                            )
                            Text(
                                localizedRuntimeModeDesc(mode),
                                style = TrefoilType.meta,
                                color = c.muted,
                            )
                        }
                    }
                }
            }
        }
    }

    SectionLabel(tr("Default new thread environment", "默认新建对话环境"))
    SettingsCard {
        val currentEnvMode = state.defaultThreadEnvMode
        Text(
            tr(
                "Choose whether new threads work directly in the project folder or in an isolated Git worktree.",
                "选择新建对话时默认直接在本地项目目录工作，还是在独立分支的隔离 Worktree 中启动。",
            ),
            style = TrefoilType.meta,
            color = c.muted,
        )
        SettingsSegmentedSelector(
            options = listOf(
                null to tr("Inherit", "继承"),
                ThreadEnvMode.Local to tr("Local directory", "本地目录"),
                ThreadEnvMode.Worktree to tr("Isolated worktree", "隔离工作树"),
            ),
            selected = currentEnvMode,
            enabled = canWriteSettings,
            onSelect = { mode ->
                actions.onUpdateServerSettings(mapOf("defaultThreadEnvMode" to mode?.wire))
            },
        )
    }
}

@Composable
private fun GitSection(state: ClientState, actions: SettingsActions) {
    val c = Tf.colors
    val canWriteSettings = state.connection == ConnectionStatus.Connected && state.canWriteSettings && state.shellLive
    val serverSettings = state.serverSettings
    GitPreferences(state, actions, canWriteSettings)
    SectionLabel(tr("Git worktrees & PR policy", "Git Worktree 与 PR 策略"))
    SettingsCard {
        SettingsSwitchRow(
            title = tr("Start new worktrees from origin", "新工作树基于远端分支"),
            subtitle = tr("Base new worktrees on the remote tracking branch when available.", "创建新 Worktree 时优先基于远端跟踪分支切出。"),
            checked = serverSettings.newWorktreesStartFromOrigin,
            enabled = canWriteSettings && "newWorktreesStartFromOrigin" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("newWorktreesStartFromOrigin" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Fast worktree checkout", "快速检出 Worktree"),
            subtitle = tr("Use faster checkout strategies when preparing isolated worktrees.", "准备隔离 Worktree 时启用更快的检出策略。"),
            checked = serverSettings.fastWorktreeCheckout,
            enabled = canWriteSettings && "fastWorktreeCheckout" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("fastWorktreeCheckout" to it)) },
        )
        HorizontalDivider(color = c.line)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                tr("Default PR merge method", "PR 默认合并方式"),
                style = TrefoilType.rowTitle.copy(fontSize = 15.sp),
                color = if (canWriteSettings) c.text else c.muted,
            )
            Text(
                tr("Preselect how pull requests are merged from this machine.", "为本机发起的 PR 合并操作预设默认策略。"),
                style = TrefoilType.meta,
                color = c.muted,
            )
            SettingsSegmentedSelector(
                options = listOf(
                    null to tr("Default", "默认"),
                    "squash" to tr("Squash", "压缩合并"),
                    "merge" to tr("Merge", "常规合并"),
                    "rebase" to tr("Rebase", "变基合并"),
                ),
                selected = serverSettings.pullRequestMergeMethod,
                enabled = canWriteSettings && "pullRequestMergeMethod" in serverSettings.reportedKeys,
                onSelect = { method ->
                    actions.onUpdateServerSettings(mapOf("pullRequestMergeMethod" to method))
                },
            )
        }
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Remove agent credits on merge", "合并时移除 Agent 署名"),
            subtitle = tr("Strip automated co-author trailers when merging pull requests.", "合并 PR 时自动移除提交信息中的 Agent 协作署名。"),
            checked = serverSettings.removeAgentCreditsOnMerge,
            enabled = canWriteSettings && "removeAgentCreditsOnMerge" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("removeAgentCreditsOnMerge" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Auto-settle thread on PR merge", "PR 合并后自动归档收拢对话"),
            subtitle = tr("Automatically settle threads once their linked pull request merges.", "关联的 PR 合并后自动将对应对话收拢到已处理列表。"),
            checked = serverSettings.sidebarAutoSettleOnMerge,
            enabled = canWriteSettings && "sidebarAutoSettleOnMerge" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("sidebarAutoSettleOnMerge" to it)) },
        )
    }
}

@Composable
private fun ServerSettingsSection(
    state: ClientState,
    actions: SettingsActions,
) {
    val c = Tf.colors
    val connected = state.connection == ConnectionStatus.Connected && state.shellLive
    val canWriteSettings = connected && state.canWriteSettings
    val canWriteAccess = connected && state.canWriteAccess
    val serverSettings = state.serverSettings
    val openMcp = LocalMcpSettings.current
    val serverUpdate = LocalServerUpdate.current
    val providerUpdate = LocalProviderUpdate.current
    val env = state.environment
    val envServer = env?.let { e -> serverUpdate?.takeIf { it.appliesTo(e.id) } }
    val envAgentRows = if (env != null && connected) providerUpdate?.rowsFor(env.id, state.providers).orEmpty() else emptyList()
    val updateCount = currentMachineUpdateCount(state)
    val showUpdatesEntry = connected && env != null && (envServer != null || envAgentRows.isNotEmpty())
    var showUpdatesDialog by remember { mutableStateOf(false) }

    if (!connected) {
        SettingsNoticeBanner(
            tr(
                "Disconnected. Server policy controls become editable after connecting.",
                "当前未连接，连接环境后可修改服务端对话与运行策略。",
            ),
        )
    }

    if (showUpdatesEntry || openMcp != null) {
        SectionLabel(tr("Tools & updates", "工具与更新"))
        SettingsCard {
            if (showUpdatesEntry) {
                SettingsLinkRow(
                    icon = TfIcons.Refresh,
                    title = tr("Server & agent updates", "服务端与 Agent 更新"),
                    subtitle = if (updateCount > 0) {
                        tr("$updateCount update(s) available on ${env!!.name}.", "${env!!.name} 有 $updateCount 项可用更新，点击查看详情。")
                    } else {
                        tr("Check T3 Code server and installed agent versions.", "查看 T3 Code 服务端与已安装 Agent 版本并检查更新。")
                    },
                    enabled = true,
                    showUpdateDot = updateCount > 0,
                    badgeCount = updateCount,
                    onClick = { showUpdatesDialog = true },
                )
            }
            if (showUpdatesEntry && openMcp != null) {
                HorizontalDivider(color = c.line)
            }
            if (openMcp != null) {
                val mcpEnabled = connected && env != null && state.shellLive
                SettingsLinkRow(
                    icon = TfIcons.Wrench,
                    title = tr("MCP servers", "MCP 服务"),
                    subtitle = if (mcpEnabled) {
                        tr("Enable or disable T3 Code and agent-configured tool servers.", "开启或关闭 T3 Code 与 Agent 自带的 MCP 工具服务。")
                    } else {
                        tr("Requires a live connection to manage MCP servers.", "需要保持实时连接后才能查看与切换 MCP 服务。")
                    },
                    enabled = mcpEnabled,
                    onClick = openMcp,
                )
            }
        }
    }
    if (showUpdatesDialog) {
        CurrentMachineUpdateDialog(state) { showUpdatesDialog = false }
    }

    ConversationPolicySettings(state, actions)
    SectionLabel(tr("Context & runtime", "上下文与运行"))
    SettingsCard {
        SettingsSwitchRow(
            title = tr("Background compaction", "后台自动压缩上下文"),
            subtitle = tr("Automatically compact growing thread contexts in the background.", "在后台自动压缩不断增长的对话上下文以保持响应流畅。"),
            checked = serverSettings.backgroundCompactionEnabled,
            enabled = canWriteSettings && "backgroundCompactionEnabled" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("backgroundCompactionEnabled" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Keep awake while agents work", "代理工作时防休眠"),
            subtitle = tr("Prevent the host machine from sleeping during active runs.", "在有代理任务执行时阻止主机进入休眠。"),
            checked = serverSettings.keepAwakeWhileAgentsWork,
            enabled = canWriteSettings && "keepAwakeWhileAgentsWork" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("keepAwakeWhileAgentsWork" to it)) },
        )
        if ("mcpGatewayEnabled" in serverSettings.reportedKeys) SettingsSwitchRow(
            title = tr("MCP gateway", "MCP 网关服务"),
            subtitle = tr("Expose configured MCP servers through the host's unified gateway.", "通过主机上的统一网关代理已配置的 MCP 工具服务。"),
            checked = serverSettings.mcpGatewayEnabled,
            enabled = canWriteSettings && "mcpGatewayEnabled" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("mcpGatewayEnabled" to it)) },
        )
    }

    if ("threadTitleInstructions" in serverSettings.reportedKeys) {
        SettingsCard {
            ServerTextSetting(tr("Thread title instructions", "对话标题生成指令"), serverSettings.threadTitleInstructions, canWriteSettings) {
                actions.onUpdateServerSettings(mapOf("threadTitleInstructions" to it))
            }
        }
    }

    SectionLabel(tr("Server behavior", "对话与服务端行为"))
    SettingsCard {
        SettingsSwitchRow(
            title = tr("Prompt suggestions", "提示词建议"),
            subtitle = tr("Predict likely follow-up prompts after a turn completes.", "在轮次完成后智能预测并提示下一条常用指令。"),
            checked = serverSettings.promptSuggestionsEnabled,
            enabled = canWriteSettings && "promptSuggestionsEnabled" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("promptSuggestionsEnabled" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Automatic provider update checks", "自动检查供应商更新"),
            subtitle = tr("Periodically check installed agent CLIs for newer versions.", "定期检查主机上各代理 CLI 是否有新版本可用。"),
            checked = serverSettings.enableProviderUpdateChecks,
            enabled = canWriteSettings && "enableProviderUpdateChecks" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("enableProviderUpdateChecks" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Continue sessions after server update", "服务端更新后继续会话"),
            subtitle = tr("Automatically resume interrupted runs when the server restarts.", "服务端升级重启后自动恢复先前中断的执行会话。"),
            checked = serverSettings.continueThreadsAfterServerUpdate,
            enabled = canWriteSettings && "continueThreadsAfterServerUpdate" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("continueThreadsAfterServerUpdate" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Auto-resume after usage limit", "限额恢复后自动继续"),
            subtitle = tr("Resume paused threads once provider rate limits reset.", "当供应商速率或额度限制解除时自动恢复暂停的对话。"),
            checked = serverSettings.autoResumeLimitedThreads,
            enabled = canWriteSettings && "autoResumeLimitedThreads" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("autoResumeLimitedThreads" to it)) },
        )
        HorizontalDivider(color = c.line)
        SettingsSwitchRow(
            title = tr("Auto-snooze on usage limit", "触及限额自动延后"),
            subtitle = tr("Snooze threads waiting on usage limits until the reset window.", "对话触及额度上限时自动延后提醒直至重置窗口。"),
            checked = serverSettings.snoozeLimitedThreads,
            enabled = canWriteSettings && "snoozeLimitedThreads" in serverSettings.reportedKeys,
            onCheckedChange = { actions.onUpdateServerSettings(mapOf("snoozeLimitedThreads" to it)) },
        )
    }

    if (state.previewTunnelSetting != null) {
        SectionLabel(tr("Preview tunnel", "预览隧道"))
        SettingsCard {
            val tunnelEnabled = serverSettings.enablePreviewTunnel ?: !state.previewTunnelDisabled
            SettingsSwitchRow(
                title = tr("Enable preview tunnel", "启用预览隧道"),
                subtitle = tr(
                    "Allow forwarding local dev servers from this host through the encrypted tunnel.",
                    "允许通过加密隧道将主机上的本地开发服务转发到客户端预览。",
                ),
                checked = tunnelEnabled,
                enabled = canWriteAccess,
                onCheckedChange = { actions.onUpdateServerSettings(mapOf("enablePreviewTunnel" to it)) },
            )
            if (state.previewTunnelDisabled && serverSettings.enablePreviewTunnel == true) {
                Text(
                    tr("Blocked by host managed policy.", "当前被主机托管策略禁用。"),
                    style = TrefoilType.meta,
                    color = c.amber,
                )
            }
            if (connected && !state.canWriteAccess) {
                Text(
                    tr("Requires access:write permission on this session.", "需要当前会话具备 access:write 权限方可更改。"),
                    style = TrefoilType.meta,
                    color = c.amber,
                )
            }
        }
    }
}

@Composable
private fun AboutSettingsSection(
    state: ClientState,
    actions: SettingsActions,
) {
    val c = Tf.colors

    SectionLabel(tr("Active environment", "当前连接信息"))
    SettingsCard {
        SettingsInfoRow(
            label = tr("Machine", "连接机器"),
            value = state.environment?.name ?: tr("None", "未连接"),
        )
        HorizontalDivider(color = c.line)
        SettingsInfoRow(
            label = tr("Connection status", "连接状态"),
            value = localizedConnectionStatus(state.connection),
        )
        HorizontalDivider(color = c.line)
        SettingsInfoRow(
            label = tr("Active route", "当前路由"),
            value = localizedRouteKind(state.activeRoute?.kind),
        )
    }

    SectionLabel(tr("About Temu3Code", "关于 Temu3Code"))
    val appUpdate = com.tajchert.trefoil.ui.LocalAppUpdateUi.current
    SettingsCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(42.dp).background(c.s2, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                TrefoilMark(Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Temu3Code", style = TrefoilType.rowTitle, color = c.text)
                Text(
                    actions.appVersionLabel,
                    style = TrefoilType.mono,
                    color = c.accent,
                )
            }
            if (appUpdate != null) {
                val updateState = appUpdate.state
                val latestTag = updateState.latestRelease?.tagName
                if (updateState.hasAppUpdate && latestTag != null) {
                    Surface(
                        onClick = appUpdate.onOpenModal,
                        shape = RoundedCornerShape(999.dp),
                        color = c.blue.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, c.blue.copy(alpha = 0.38f)),
                    ) {
                        Text(
                            text = tr("Update $latestTag", "新版本 $latestTag"),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                            color = c.blue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else if (updateState.checkedOnce && !updateState.checking && updateState.checkError == null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = c.accentSoft,
                    ) {
                        Text(
                            text = tr("Up to date", "已是最新"),
                            style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                            color = c.accent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = c.line)
        Text(
            tr(
                "Cross-platform Compose client for T3 Code with real-time WebSocket RPC streams, DPoP device-bound credentials, and encrypted local vault storage.",
                "基于纯 Compose 双端同源架构构建的 T3 Code 客户端，采用实时 WebSocket RPC 同步流、DPoP 设备绑定令牌与本地加密凭证库。",
            ),
            style = TrefoilType.meta,
            color = c.muted,
        )
        if (appUpdate != null) {
            val updateState = appUpdate.state
            HorizontalDivider(color = c.line)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stackButtons = maxWidth < 320.dp
                if (stackButtons) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = appUpdate.onCheckNow,
                            enabled = !updateState.checking,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.line),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
                        ) {
                            Text(
                                text = if (updateState.checking) tr("Checking…", "正在检查…") else tr("Check for updates", "检查更新"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                        OutlinedButton(
                            onClick = appUpdate.onOpenHistory,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.line),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
                        ) {
                            Text(
                                text = tr("Release notes", "更新公告"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = appUpdate.onCheckNow,
                            enabled = !updateState.checking,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.line),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                        ) {
                            Text(
                                text = if (updateState.checking) tr("Checking…", "正在检查…") else tr("Check for updates", "检查更新"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                        OutlinedButton(
                            onClick = appUpdate.onOpenHistory,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.line),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                        ) {
                            Text(
                                text = tr("Release notes", "更新公告"),
                                style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                            )
                        }
                    }
                }
            }
            updateState.checkError?.let { err ->
                Text(
                    text = err,
                    style = TrefoilType.meta,
                    color = c.amber,
                )
            }
        }
    }
}

@Composable
internal fun SettingsInfoRow(label: String, value: String) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TrefoilType.meta, color = c.muted)
        Text(value, style = TrefoilType.meta.copy(fontWeight = FontWeight.SemiBold), color = c.text)
    }
}

@Composable
internal fun localizedRuntimeModeLabel(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Supervised", "受监管（操作前询问）")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-accept edits", "自动接受文件编辑")
    RuntimeMode.Auto -> tr("Auto", "自动")
    RuntimeMode.FullAccess -> tr("Full access", "完全访问")
}

@Composable
internal fun localizedRuntimeModeDesc(mode: RuntimeMode): String = when (mode) {
    RuntimeMode.ApprovalRequired -> tr("Ask before commands and file changes.", "执行命令与修改文件前均需确认。")
    RuntimeMode.AutoAcceptEdits -> tr("Auto-approve edits, ask before other actions.", "自动批准文件编辑，其余操作前询问。")
    RuntimeMode.Auto -> tr("Supported providers approve routine actions; others still ask.", "支持的供应商自动批准常规操作，其余仍会询问。")
    RuntimeMode.FullAccess -> tr("Allow commands and edits without prompts.", "无需确认直接允许命令与编辑。")
}

@Composable
private fun localizedConnectionStatus(status: ConnectionStatus): String = when (status) {
    ConnectionStatus.Disconnected -> tr("Disconnected", "已断开")
    ConnectionStatus.Connecting -> tr("Connecting", "连接中")
    ConnectionStatus.Connected -> tr("Connected", "已连接")
    ConnectionStatus.Reconnecting -> tr("Reconnecting", "重连中")
    ConnectionStatus.Error -> tr("Error", "连接异常")
}

@Composable
private fun localizedRouteKind(kind: RouteKind?): String = when (kind) {
    RouteKind.Lan -> tr("Local network (LAN)", "局域网直连 (LAN)")
    RouteKind.Tailnet -> tr("Tailnet", "Tailnet 专网")
    RouteKind.Public -> tr("Public HTTPS", "公网 HTTPS")
    RouteKind.Ssh -> tr("SSH tunnel", "SSH 隧道")
    RouteKind.Tunnel -> tr("T3 Connect tunnel", "T3 Connect 隧道")
    null -> tr("Not active", "无活动路由")
}
