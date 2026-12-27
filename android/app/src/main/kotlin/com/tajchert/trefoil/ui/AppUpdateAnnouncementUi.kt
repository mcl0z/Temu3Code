package com.tajchert.trefoil.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Canonical GitHub release tag of this build, shared across Android and Desktop (independent of Windows MSI 1.x packaging version). */
const val CURRENT_APP_RELEASE_TAG: String = "v0.42.8"

const val TEMU3CODE_GITHUB_RELEASES_API: String = "https://api.github.com/repos/mcl0z/Temu3Code/releases?per_page=8"
const val TEMU3CODE_GITHUB_RELEASES_HTML: String = "https://github.com/mcl0z/Temu3Code/releases"

enum class AppUpdatePlatform {
    Android,
    Windows,
    MacOs,
    Linux,
}

@Immutable
data class AppReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
) {
    val formattedSize: String?
        get() = if (sizeBytes <= 0L) null else String.format(java.util.Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
}

@Immutable
data class AppReleaseEntry(
    val tagName: String,
    val title: String,
    val bodyMarkdown: String,
    val publishedAtIso: String?,
    val htmlUrl: String,
    val prerelease: Boolean = false,
    val primaryAsset: AppReleaseAsset? = null,
    val secondaryAsset: AppReleaseAsset? = null,
)

enum class AppUpdateModalMode {
    Hidden,
    /** New client release (and/or connected machine server/provider updates) detected on startup or manual check. */
    UpdateAvailable,
    /** First launch right after upgrading to [CURRENT_APP_RELEASE_TAG]: show "What's New" announcement. */
    WhatsNew,
    /** Full release announcement history browser opened from Settings or dialog footer. */
    ReleaseHistory,
}

@Immutable
data class AppUpdateUiState(
    val currentTag: String = CURRENT_APP_RELEASE_TAG,
    val platform: AppUpdatePlatform = AppUpdatePlatform.Android,
    val checking: Boolean = false,
    val checkedOnce: Boolean = false,
    val checkError: String? = null,
    val latestRelease: AppReleaseEntry? = null,
    /** All releases strictly newer than [currentTag] (newest first), mirroring T3 Code multi-version release notes. */
    val missedReleases: List<AppReleaseEntry> = emptyList(),
    /** Recent release history (up to 8 releases, newest first) for announcement browsing. */
    val recentReleases: List<AppReleaseEntry> = listOf(builtInCurrentReleaseEntry()),
    val skippedTag: String? = null,
    val lastSeenWhatsNewTag: String? = null,
    val modalMode: AppUpdateModalMode = AppUpdateModalMode.Hidden,
    val manualUpToDateNotice: Boolean = false,
) {
    val hasAppUpdate: Boolean
        get() = latestRelease != null && isNewerReleaseTag(currentTag, latestRelease.tagName)
}

interface AppUpdatePrefsStore {
    fun readSkippedTag(): String?
    fun writeSkippedTag(tag: String?)
    fun readLastSeenWhatsNewTag(): String?
    fun writeLastSeenWhatsNewTag(tag: String)
}

internal val BUILT_IN_V0428_NOTES_ZH = """
- **手机端右滑呼出电脑同款信息侧栏抽屉**：在手机聊天页任意非横滚区域从右向左滑，跟手拉出占右侧 2/3 宽度的圆角抽屉（左侧 1/3 柔和压暗并微幅视差退让），完整呈现电脑端右侧栏内容（设备/工作区路径、浏览工作区文件、本地 Dev Servers、关联 PR、Git 分支与 Diff 变更、子代理/旁支对话关系树及上下文进度条），支持向右滑回、点遮罩关闭、返回键优先关闭，且绝不干扰代码块/表格横向滚动。
- **壁纸莫奈取色主题（Wallpaper Monet）**：外观设置新增「壁纸莫奈」动态主题色，基于跨端莫奈色相量化算法自动从你的自定义背景壁纸提取主色与协调表面层级（深浅双模式高对比度适配，Android 与桌面端全平台通用，更换壁纸实时联动变色）。
""".trimIndent()

internal val BUILT_IN_V0428_NOTES_EN = """
- **Mobile Right-to-Left Thread Context Drawer**: Swipe right-to-left over the phone conversation screen to smoothly slide in a 2/3-width trailing drawer hosting the full desktop thread overview sidebar (machine & workspace path, workspace file browser shortcut, live dev servers, linked PRs, Git branch & diff checkpoints, subagent/side-chat tree, and context window meter) with directional slop locking that never fights horizontal code blocks or tables.
- **Wallpaper Monet Dynamic Palette**: Added a cross-platform "Wallpaper Monet" theme palette that extracts a cohesive dark & light Material You color scheme directly from your custom wallpaper image in real time across Android and Desktop.
""".trimIndent()

fun builtInCurrentReleaseEntry(chinese: Boolean = isChineseLanguage()): AppReleaseEntry = AppReleaseEntry(
    tagName = CURRENT_APP_RELEASE_TAG,
    title = if (chinese) "Temu3Code $CURRENT_APP_RELEASE_TAG 更新公告" else "Temu3Code $CURRENT_APP_RELEASE_TAG Release Notes",
    bodyMarkdown = if (chinese) BUILT_IN_V0428_NOTES_ZH else BUILT_IN_V0428_NOTES_EN,
    publishedAtIso = null,
    htmlUrl = "$TEMU3CODE_GITHUB_RELEASES_HTML/tag/$CURRENT_APP_RELEASE_TAG",
)

private fun isChineseLanguage(): Boolean =
    java.util.Locale.getDefault().language.startsWith("zh", ignoreCase = true)

/** Extracts numeric version components from tags like `v0.42.6` or `0.42.6-rc1` -> `[0, 42, 6]`. */
internal fun parseSemverParts(rawTag: String): List<Int>? {
    val cleaned = rawTag.trim().removePrefix("v").removePrefix("V")
    if (cleaned.isEmpty()) return null
    val core = cleaned.substringBefore('-').substringBefore('+')
    val tokens = core.split('.')
    if (tokens.isEmpty()) return null
    val parts = ArrayList<Int>(tokens.size)
    for (token in tokens) {
        val num = token.toIntOrNull() ?: return null
        parts += num
    }
    return parts
}

/** True when [candidateTag] represents a strictly higher semantic version than [currentTag]. */
fun isNewerReleaseTag(currentTag: String, candidateTag: String): Boolean {
    val cur = parseSemverParts(currentTag) ?: return false
    val cand = parseSemverParts(candidateTag) ?: return false
    val maxLen = maxOf(cur.size, cand.size)
    for (i in 0 until maxLen) {
        val a = cur.getOrElse(i) { 0 }
        val b = cand.getOrElse(i) { 0 }
        if (b != a) return b > a
    }
    return false
}

internal fun cleanReleaseNotesMarkdown(raw: String): String {
    if (raw.isBlank()) return ""
    val cutDetails = raw.indexOf("<details>", ignoreCase = true).let { idx ->
        if (idx >= 0 && raw.substring(idx).contains("Full changelog", ignoreCase = true)) raw.substring(0, idx) else raw
    }
    val lines = cutDetails.lines().filterNot { line ->
        val trimmed = line.trim()
        val plain = trimmed.replace("*", "").replace("_", "").replace("`", "").trim()
        plain.startsWith("Full Changelog:", ignoreCase = true) ||
            (plain.contains("/compare/") && plain.startsWith("Compare:", ignoreCase = true))
    }
    return lines.joinToString("\n").trim()
}

internal fun selectPlatformAssets(
    assets: List<AppReleaseAsset>,
    platform: AppUpdatePlatform,
): Pair<AppReleaseAsset?, AppReleaseAsset?> {
    if (assets.isEmpty()) return null to null
    return when (platform) {
        AppUpdatePlatform.Android -> {
            val apk = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            apk to null
        }
        AppUpdatePlatform.Windows -> {
            val msi = assets.firstOrNull { it.name.endsWith(".msi", ignoreCase = true) }
            val zip = assets.firstOrNull {
                it.name.contains("windows", ignoreCase = true) && it.name.endsWith(".zip", ignoreCase = true)
            } ?: assets.firstOrNull { it.name.endsWith(".zip", ignoreCase = true) }
            if (msi != null) msi to zip else zip to null
        }
        AppUpdatePlatform.MacOs -> {
            val dmg = assets.firstOrNull {
                it.name.endsWith(".dmg", ignoreCase = true) || it.name.endsWith(".pkg", ignoreCase = true)
            }
            dmg to null
        }
        AppUpdatePlatform.Linux -> {
            val pkg = assets.firstOrNull {
                it.name.endsWith(".AppImage", ignoreCase = true) ||
                    it.name.endsWith(".deb", ignoreCase = true) ||
                    it.name.endsWith(".tar.gz", ignoreCase = true)
            }
            pkg to null
        }
    }
}

private val releaseJsonParser = Json { ignoreUnknownKeys = true }

internal fun parseGitHubReleasesJson(
    rawJson: String,
    platform: AppUpdatePlatform,
): List<AppReleaseEntry> {
    val array = releaseJsonParser.parseToJsonElement(rawJson) as? JsonArray ?: return emptyList()
    val entries = ArrayList<AppReleaseEntry>(array.size)
    for (elem in array) {
        val obj = elem as? JsonObject ?: continue
        if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) continue
        val tagName = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: tagName
        val body = cleanReleaseNotesMarkdown(obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty())
        val publishedAt = obj["published_at"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: "$TEMU3CODE_GITHUB_RELEASES_HTML/tag/$tagName"
        val prerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull ?: false
        val rawAssets = (obj["assets"] as? JsonArray).orEmpty().mapNotNull { assetElem ->
            val assetObj = assetElem as? JsonObject ?: return@mapNotNull null
            val assetName = assetObj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val url = assetObj["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val size = assetObj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            AppReleaseAsset(name = assetName, downloadUrl = url, sizeBytes = size)
        }
        val (primary, secondary) = selectPlatformAssets(rawAssets, platform)
        entries += AppReleaseEntry(
            tagName = tagName,
            title = name,
            bodyMarkdown = body,
            publishedAtIso = publishedAt,
            htmlUrl = htmlUrl,
            prerelease = prerelease,
            primaryAsset = primary,
            secondaryAsset = secondary,
        )
    }
    return entries
}

internal fun formatReleasePublishedDate(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        val instant = Instant.parse(iso)
        val nowMillis = System.currentTimeMillis()
        val diffMin = ((nowMillis - instant.toEpochMilli()) / 60_000L).coerceAtLeast(0L)
        when {
            diffMin < 2L -> l10n("just now", "刚刚")
            diffMin < 60L -> l10n("${diffMin}m ago", "${diffMin} 分钟前")
            diffMin < 24L * 60L -> l10n("${diffMin / 60L}h ago", "${diffMin / 60L} 小时前")
            diffMin < 14L * 24L * 60L -> l10n("${diffMin / (24L * 60L)}d ago", "${diffMin / (24L * 60L)} 天前")
            else -> DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault()).format(instant)
        }
    }.getOrNull()
}

/**
 * Cross-platform startup update & release announcement controller.
 * - Automatically checks GitHub Releases once per app process launch in the background.
 * - Pops up [AppUpdateModalMode.UpdateAvailable] on every launch whenever a newer release exists (unless explicitly skipped).
 * - Pops up [AppUpdateModalMode.WhatsNew] once right after upgrading to [currentTag] when no newer release supersedes it.
 */
class AppUpdateController(
    private val scope: CoroutineScope,
    baseHttp: OkHttpClient,
    private val prefs: AppUpdatePrefsStore,
    val platform: AppUpdatePlatform,
    val currentTag: String = CURRENT_APP_RELEASE_TAG,
    private val releasesApiUrl: String = TEMU3CODE_GITHUB_RELEASES_API,
) {
    private val http: OkHttpClient = baseHttp.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(
        AppUpdateUiState(
            currentTag = currentTag,
            platform = platform,
            skippedTag = prefs.readSkippedTag(),
            lastSeenWhatsNewTag = prefs.readLastSeenWhatsNewTag(),
        ),
    )
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    private var launchChecked = false
    private var checkJob: Job? = null

    /** Triggered once on cold app launch. Silent on network errors; opens modal automatically when an update or fresh upgrade announcement applies. */
    fun checkOnLaunch() {
        if (launchChecked) return
        launchChecked = true
        performCheck(manual = false)
    }

    /** Triggered explicitly by the user from Settings or the sidebar update pill. */
    fun checkNow() {
        performCheck(manual = true)
    }

    fun openUpdateOrAnnouncementModal() {
        _state.update { cur ->
            val targetMode = if (cur.hasAppUpdate) {
                AppUpdateModalMode.UpdateAvailable
            } else {
                AppUpdateModalMode.ReleaseHistory
            }
            cur.copy(modalMode = targetMode, manualUpToDateNotice = false)
        }
        if (!_state.value.checkedOnce && !_state.value.checking) {
            performCheck(manual = false)
        }
    }

    fun openReleaseHistory() {
        _state.update { it.copy(modalMode = AppUpdateModalMode.ReleaseHistory, manualUpToDateNotice = false) }
        if (!_state.value.checkedOnce && !_state.value.checking) {
            performCheck(manual = false)
        }
    }

    /** Dismisses for the current app session only ("Later"): next app launch will prompt again if still outdated. */
    fun dismissModal() {
        val currentMode = _state.value.modalMode
        if (currentMode == AppUpdateModalMode.WhatsNew) {
            prefs.writeLastSeenWhatsNewTag(currentTag)
            _state.update {
                it.copy(
                    modalMode = AppUpdateModalMode.Hidden,
                    lastSeenWhatsNewTag = currentTag,
                    manualUpToDateNotice = false,
                )
            }
        } else {
            _state.update { it.copy(modalMode = AppUpdateModalMode.Hidden, manualUpToDateNotice = false) }
        }
    }

    /** Persistently skips auto-popup for [tagName] until an even newer release is published. */
    fun skipVersion(tagName: String) {
        prefs.writeSkippedTag(tagName)
        _state.update {
            it.copy(
                skippedTag = tagName,
                modalMode = AppUpdateModalMode.Hidden,
                manualUpToDateNotice = false,
            )
        }
    }

    private fun performCheck(manual: Boolean) {
        checkJob?.cancel()
        _state.update {
            it.copy(
                checking = true,
                checkError = if (manual) null else it.checkError,
                manualUpToDateNotice = false,
            )
        }
        checkJob = scope.launch {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { fetchReleases() }
            }
            fetched.fold(
                onSuccess = { releases ->
                    val mergedRecent = mergeWithBuiltInCurrent(releases)
                    val newerList = mergedRecent.filter { !it.prerelease && isNewerReleaseTag(currentTag, it.tagName) }
                        .sortedWith { a, b ->
                            when {
                                isNewerReleaseTag(a.tagName, b.tagName) -> 1
                                isNewerReleaseTag(b.tagName, a.tagName) -> -1
                                else -> 0
                            }
                        }
                    val latest = newerList.firstOrNull()
                    _state.update { cur ->
                        val skipped = cur.skippedTag
                        val hasNewer = latest != null && isNewerReleaseTag(currentTag, latest.tagName)
                        val unseenWhatsNew = cur.lastSeenWhatsNewTag != currentTag
                        val nextModal = when {
                            manual && hasNewer -> AppUpdateModalMode.UpdateAvailable
                            manual && !hasNewer -> AppUpdateModalMode.ReleaseHistory
                            !manual && hasNewer && latest.tagName != skipped -> AppUpdateModalMode.UpdateAvailable
                            !manual && !hasNewer && unseenWhatsNew -> AppUpdateModalMode.WhatsNew
                            else -> cur.modalMode
                        }
                        cur.copy(
                            checking = false,
                            checkedOnce = true,
                            checkError = null,
                            latestRelease = latest ?: mergedRecent.firstOrNull(),
                            missedReleases = newerList,
                            recentReleases = mergedRecent,
                            modalMode = nextModal,
                            manualUpToDateNotice = manual && !hasNewer,
                        )
                    }
                },
                onFailure = { err ->
                    _state.update { cur ->
                        val unseenWhatsNew = !manual && cur.lastSeenWhatsNewTag != currentTag && cur.modalMode == AppUpdateModalMode.Hidden
                        cur.copy(
                            checking = false,
                            checkedOnce = true,
                            checkError = err.message ?: l10n("Could not check GitHub releases", "无法连接 GitHub 检查更新"),
                            modalMode = if (unseenWhatsNew) AppUpdateModalMode.WhatsNew else if (manual) AppUpdateModalMode.ReleaseHistory else cur.modalMode,
                            manualUpToDateNotice = false,
                        )
                    }
                },
            )
        }
    }

    private fun mergeWithBuiltInCurrent(fetched: List<AppReleaseEntry>): List<AppReleaseEntry> {
        val fallback = builtInCurrentReleaseEntry()
        if (fetched.isEmpty()) return listOf(fallback)
        val hasCurrent = fetched.any { it.tagName.equals(currentTag, ignoreCase = true) }
        val hasFallback = fetched.any { it.tagName.equals(fallback.tagName, ignoreCase = true) }
        return if (hasCurrent) {
            fetched.map { entry ->
                if (entry.tagName.equals(currentTag, ignoreCase = true) && entry.bodyMarkdown.isBlank()) {
                    entry.copy(bodyMarkdown = fallback.bodyMarkdown)
                } else {
                    entry
                }
            }
        } else if (hasFallback || !fallback.tagName.equals(currentTag, ignoreCase = true)) {
            fetched
        } else {
            // Insert built-in current notes right before older tags if GitHub API hasn't indexed this tag yet.
            val newer = fetched.filter { isNewerReleaseTag(currentTag, it.tagName) }
            val older = fetched.filterNot { isNewerReleaseTag(currentTag, it.tagName) }
            newer + fallback + older
        }
    }

    private fun fetchReleases(): List<AppReleaseEntry> {
        val request = Request.Builder()
            .url(releasesApiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Temu3Code/$currentTag")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("GitHub HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            return parseGitHubReleasesJson(body, platform)
        }
    }
}

@Immutable
data class AppUpdateUi(
    val state: AppUpdateUiState,
    val onCheckNow: () -> Unit,
    val onOpenModal: () -> Unit,
    val onOpenHistory: () -> Unit,
    val onDismissModal: () -> Unit,
    val onSkipVersion: (String) -> Unit,
)

val LocalAppUpdateUi = staticCompositionLocalOf<AppUpdateUi?> { null }
