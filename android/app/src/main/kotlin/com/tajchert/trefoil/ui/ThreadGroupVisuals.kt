/* Thread group icon, 18-color palette, and optional tint visuals adapted from
 * T3 Code web `projectIconColors.ts`, `projectIconOptions.ts`, and `ThreadGroupIconEditor.tsx` (MIT).
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.THREAD_GROUP_ICON_COLORS
import com.tajchert.trefoil.core.model.ThreadGroupIcon
import com.tajchert.trefoil.ui.adaptive.TfAdaptiveSheet
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.text.BreakIterator

internal data class ThreadGroupColorSpec(
    val id: String,
    val labelEn: String,
    val labelZh: String,
    val lightFg: Color,
    val darkFg: Color,
    val swatch: Color,
) {
    fun foreground(isDark: Boolean): Color = if (isDark) darkFg else lightFg
    fun tint(isDark: Boolean): Color = if (isDark) darkFg.copy(alpha = 0.11f) else swatch.copy(alpha = 0.085f)
    fun line(isDark: Boolean): Color = foreground(isDark).copy(alpha = if (isDark) 0.52f else 0.45f)
}

/** 18 official T3 Code `ProjectIconColor` swatches matching Tailwind 600 (light) / 400 (dark) / 500 (swatch). */
internal val ThreadGroupPalette: List<ThreadGroupColorSpec> = listOf(
    ThreadGroupColorSpec("gray", "Gray", "灰", Color(0xFF4B5563), Color(0xFF9CA3AF), Color(0xFF6B7280)),
    ThreadGroupColorSpec("red", "Red", "红", Color(0xFFDC2626), Color(0xFFF87171), Color(0xFFEF4444)),
    ThreadGroupColorSpec("orange", "Orange", "橙", Color(0xFFEA580C), Color(0xFFFB923C), Color(0xFFF97316)),
    ThreadGroupColorSpec("amber", "Amber", "琥珀", Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFFF59E0B)),
    ThreadGroupColorSpec("yellow", "Yellow", "黄", Color(0xFFCA8A04), Color(0xFFFACC15), Color(0xFFEAB308)),
    ThreadGroupColorSpec("lime", "Lime", "青柠", Color(0xFF65A30D), Color(0xFFA3E635), Color(0xFF84CC16)),
    ThreadGroupColorSpec("green", "Green", "绿", Color(0xFF16A34A), Color(0xFF4ADE80), Color(0xFF22C55E)),
    ThreadGroupColorSpec("emerald", "Emerald", "翠绿", Color(0xFF059669), Color(0xFF34D399), Color(0xFF10B981)),
    ThreadGroupColorSpec("teal", "Teal", "青", Color(0xFF0D9488), Color(0xFF2DD4BF), Color(0xFF14B8A6)),
    ThreadGroupColorSpec("cyan", "Cyan", "青蓝", Color(0xFF0891B2), Color(0xFF22D3EE), Color(0xFF06B6D4)),
    ThreadGroupColorSpec("sky", "Sky", "天蓝", Color(0xFF0284C7), Color(0xFF38BDF8), Color(0xFF0EA5E9)),
    ThreadGroupColorSpec("blue", "Blue", "蓝", Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFF3B82F6)),
    ThreadGroupColorSpec("indigo", "Indigo", "靛蓝", Color(0xFF4F46E5), Color(0xFF818CF8), Color(0xFF6366F1)),
    ThreadGroupColorSpec("violet", "Violet", "紫罗兰", Color(0xFF7C3AED), Color(0xFFA78BFA), Color(0xFF8B5CF6)),
    ThreadGroupColorSpec("purple", "Purple", "紫", Color(0xFF9333EA), Color(0xFFC084FC), Color(0xFFA855F7)),
    ThreadGroupColorSpec("fuchsia", "Fuchsia", "品红", Color(0xFFC026D3), Color(0xFFE879F9), Color(0xFFD946EF)),
    ThreadGroupColorSpec("pink", "Pink", "粉", Color(0xFFDB2777), Color(0xFFF472B6), Color(0xFFEC4899)),
    ThreadGroupColorSpec("rose", "Rose", "玫红", Color(0xFFE11D48), Color(0xFFFB7185), Color(0xFFF43F5E)),
)

private val ThreadGroupPaletteById: Map<String, ThreadGroupColorSpec> = ThreadGroupPalette.associateBy { it.id }

internal fun threadGroupColorSpec(colorName: String?): ThreadGroupColorSpec? =
    colorName?.let(ThreadGroupPaletteById::get)

/** Returns the color name carried by [icon] (`lucide` or `monogram`), or null for `emoji`/none. */
internal fun threadGroupIconColor(icon: ThreadGroupIcon?): String? = when (icon?.kind) {
    "lucide", "monogram" -> icon.color?.takeIf { it in ThreadGroupPaletteById }
    else -> null
}

private fun groupStrokeIcon(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { d ->
            addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                fill = null,
            )
        }
    }.build()

internal data class ThreadGroupLucideChoice(
    val name: String,
    val labelEn: String,
    val labelZh: String,
    val icon: ImageVector,
)

/** Curated Lucide icon vectors aligned with T3 Code's `projectIconOptions.ts` names. */
internal val ThreadGroupLucideChoices: List<ThreadGroupLucideChoice> by lazy {
    listOf(
        ThreadGroupLucideChoice("folder", "Folder", "文件夹", TfIcons.Folder),
        ThreadGroupLucideChoice("rocket", "Rocket", "火箭", groupStrokeIcon("tg-rocket", "M4.5 16.5c-1.5 1.26-2 5-2 5s3.74-.5 5-2c.71-.84.7-2.13-.09-2.91a2.18 2.18 0 0 0-2.91-.09z", "M12 15l-3-3a22 22 0 0 1 2-3.95A12.88 12.88 0 0 1 22 2c0 2.72-.78 7.5-6 11a22.35 22.35 0 0 1-4 2z", "M9 12H4s.55-3.03 2-4c1.62-1.08 5 0 5 0", "M12 15v5s3.03-.55 4-2c1.08-1.62 0-5 0-5")),
        ThreadGroupLucideChoice("sparkles", "Sparkles", "灵感", TfIcons.Sparkle),
        ThreadGroupLucideChoice("bug", "Bug", "缺陷", groupStrokeIcon("tg-bug", "M8 2l1.88 1.88M14.12 3.88L16 2", "M9 7.13v-1a3 3 0 1 1 6 0v1", "M12 20c-3.3 0-6-2.7-6-6v-3a4 4 0 0 1 4-4h4a4 4 0 0 1 4 4v3c0 3.3-2.7 6-6 6", "M12 20v-9M6.53 9C4.6 8.8 3 7.1 3 5M6 13H2M3 21c0-2.1 1.7-3.9 3.8-4M20.97 5c0 2.1-1.6 3.8-3.5 4M22 13h-4M17.2 17c2.1.1 3.8 1.9 3.8 4")),
        ThreadGroupLucideChoice("flame", "Flame", "热点", groupStrokeIcon("tg-flame", "M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z")),
        ThreadGroupLucideChoice("code", "Code", "代码", groupStrokeIcon("tg-code", "M16 18l6-6-6-6", "M8 6l-6 6 6 6")),
        ThreadGroupLucideChoice("terminal", "Terminal", "终端", TfIcons.Terminal),
        ThreadGroupLucideChoice("git-branch", "Branch", "分支", TfIcons.Branch),
        ThreadGroupLucideChoice("wrench", "Wrench", "工具", groupStrokeIcon("tg-wrench", "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94l-3.76 3.76z")),
        ThreadGroupLucideChoice("layers", "Layers", "架构", groupStrokeIcon("tg-layers", "M12 2L2 7l10 5 10-5-10-5z", "M2 17l10 5 10-5", "M2 12l10 5 10-5")),
        ThreadGroupLucideChoice("shield", "Shield", "安全", TfIcons.Shield),
        ThreadGroupLucideChoice("globe", "Globe", "网络", groupStrokeIcon("tg-globe", "M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20z", "M2 12h20", "M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z")),
        ThreadGroupLucideChoice("cpu", "CPU", "计算", groupStrokeIcon("tg-cpu", "M6 6h12v12H6z", "M9 9h6v6H9z", "M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4")),
        ThreadGroupLucideChoice("database", "Database", "数据库", groupStrokeIcon("tg-db", "M12 2c-4.4 0-8 1.3-8 3s3.6 3 8 3 8-1.3 8-3-3.6-3-8-3z", "M4 5v14c0 1.7 3.6 3 8 3s8-1.3 8-3V5", "M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")),
        ThreadGroupLucideChoice("zap", "Zap", "闪电", TfIcons.Bolt),
        ThreadGroupLucideChoice("star", "Star", "星标", TfIcons.Star),
        ThreadGroupLucideChoice("heart", "Heart", "收藏", groupStrokeIcon("tg-heart", "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7z")),
        ThreadGroupLucideChoice("bookmark", "Bookmark", "书签", groupStrokeIcon("tg-bookmark", "M19 21l-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z")),
        ThreadGroupLucideChoice("flag", "Flag", "里程碑", groupStrokeIcon("tg-flag", "M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1z", "M4 22v-7")),
        ThreadGroupLucideChoice("box", "Package", "模块", groupStrokeIcon("tg-box", "M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z", "M3.3 7l8.7 5 8.7-5", "M12 22V12")),
        ThreadGroupLucideChoice("lock", "Lock", "隐私", TfIcons.Lock),
        ThreadGroupLucideChoice("search", "Search", "调研", TfIcons.Search),
        ThreadGroupLucideChoice("book", "Docs", "文档", groupStrokeIcon("tg-book", "M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H20v20H6.5a2.5 2.5 0 0 1 0-5H20")),
        ThreadGroupLucideChoice("file-code", "File", "文件", TfIcons.File),
    )
}

private val ThreadGroupLucideByName: Map<String, ImageVector> by lazy {
    buildMap {
        ThreadGroupLucideChoices.forEach { put(it.name, it.icon) }
        // Common Lucide aliases from T3 Code's catalog
        put("code-2", getValue("code"))
        put("code-xml", getValue("code"))
        put("square-terminal", getValue("terminal"))
        put("folder-git-2", getValue("folder"))
        put("folder-code", getValue("folder"))
        put("folder-open", getValue("folder"))
        put("git-pull-request", getValue("git-branch"))
        put("git-merge", getValue("git-branch"))
        put("shield-check", TfIcons.ShieldCheck)
        put("bolt", TfIcons.Bolt)
        put("check-circle", TfIcons.Check)
        put("check-circle-2", TfIcons.Check)
        put("circle-check", TfIcons.Check)
        put("users", TfIcons.Agents)
        put("bot", TfIcons.Sparkle)
        put("palette", TfIcons.Sparkle)
        put("server", getValue("database"))
        put("compass", getValue("globe"))
    }
}

internal fun resolveThreadGroupLucideIcon(name: String?): ImageVector =
    name?.let(ThreadGroupLucideByName::get) ?: TfIcons.Folder

/** Counts Unicode grapheme clusters (mirrors server `Intl.Segmenter` 2-grapheme limit for monograms). */
internal fun countMonogramGraphemes(text: String): Int {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return 0
    val it = BreakIterator.getCharacterInstance()
    it.setText(trimmed)
    var count = 0
    var start = it.first()
    while (it.next() != BreakIterator.DONE) {
        count++
        start = it.current()
    }
    return count
}

internal val ThreadGroupEmojiPresets: List<String> = listOf(
    "🚀", "✨", "🐛", "🔥", "⚡", "🎯", "🛠️", "📦",
    "🧪", "📱", "💻", "🎨", "🔒", "📚", "🌐", "🤖",
)

/** Renders a [ThreadGroupIcon] (emoji, colored Lucide icon, or colored 1–2 char monogram badge). */
@Composable
internal fun ThreadGroupIconView(
    icon: ThreadGroupIcon?,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    if (icon == null) return
    val c = Tf.colors
    val colorSpec = threadGroupColorSpec(icon.color)
    val fg = colorSpec?.foreground(c.isDark) ?: c.muted
    val softBg = colorSpec?.tint(c.isDark) ?: c.s2
    when (icon.kind) {
        "emoji" -> {
            val glyph = icon.emoji?.takeIf { it.isNotBlank() } ?: return
            Box(modifier.size(size), contentAlignment = Alignment.Center) {
                Text(
                    text = glyph,
                    fontSize = (size.value * 0.82f).sp,
                    lineHeight = (size.value * 0.95f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        "lucide" -> {
            val vector = resolveThreadGroupLucideIcon(icon.name)
            Box(
                modifier
                    .size(size)
                    .background(softBg, RoundedCornerShape((size.value * 0.28f).dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    modifier = Modifier.size(size * 0.72f),
                    tint = fg,
                )
            }
        }
        "monogram" -> {
            val label = icon.text?.trim()?.takeIf { it.isNotEmpty() } ?: return
            Box(
                modifier
                    .size(size)
                    .background(softBg, RoundedCornerShape((size.value * 0.28f).dp))
                    .border(0.75.dp, fg.copy(alpha = 0.45f), RoundedCornerShape((size.value * 0.28f).dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = TrefoilType.meta.copy(
                        fontSize = (size.value * if (label.length >= 2) 0.50f else 0.58f).sp,
                        lineHeight = (size.value * 0.68f).sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private enum class GroupIconMode { None, Icon, Emoji, Monogram }

/**
 * Adaptive dialog/sheet to customize a thread group's name, icon (`lucide` / `emoji` / `monogram`),
 * and color from T3 Code's 18-color palette, plus a live preview with optional background tint.
 */
@Composable
internal fun ThreadGroupEditDialog(
    groupId: String,
    initialName: String,
    memberCount: Int,
    initialIcon: ThreadGroupIcon?,
    tintEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (groupId: String, name: String, icon: ThreadGroupIcon?) -> Unit,
) {
    val c = Tf.colors
    var name by remember(groupId, initialName) { mutableStateOf(initialName) }
    var mode by remember(groupId, initialIcon) {
        mutableStateOf(
            when (initialIcon?.kind) {
                "lucide" -> GroupIconMode.Icon
                "emoji" -> GroupIconMode.Emoji
                "monogram" -> GroupIconMode.Monogram
                else -> GroupIconMode.None
            },
        )
    }
    var selectedLucide by remember(groupId, initialIcon) {
        mutableStateOf(initialIcon?.name?.takeIf { it.isNotBlank() } ?: "folder")
    }
    var selectedEmoji by remember(groupId, initialIcon) {
        mutableStateOf(initialIcon?.emoji?.takeIf { it.isNotBlank() } ?: "🚀")
    }
    var monogramText by remember(groupId, initialIcon) {
        val fallback = initialName.trim().take(2).uppercase().ifEmpty { "GP" }
        mutableStateOf(initialIcon?.text?.takeIf { it.isNotBlank() } ?: fallback)
    }
    var selectedColor by remember(groupId, initialIcon) {
        mutableStateOf(initialIcon?.color?.takeIf { it in THREAD_GROUP_ICON_COLORS } ?: "blue")
    }

    val draftIcon: ThreadGroupIcon? = when (mode) {
        GroupIconMode.None -> null
        GroupIconMode.Icon -> ThreadGroupIcon(kind = "lucide", name = selectedLucide, color = selectedColor)
        GroupIconMode.Emoji -> selectedEmoji.trim().takeIf { it.isNotEmpty() }?.let { ThreadGroupIcon(kind = "emoji", emoji = it) }
        GroupIconMode.Monogram -> {
            val cleaned = monogramText.trim()
            if (cleaned.isNotEmpty() && countMonogramGraphemes(cleaned) <= 2) {
                ThreadGroupIcon(kind = "monogram", text = cleaned, color = selectedColor)
            } else null
        }
    }
    val trimmedName = name.trim()
    val monogramInvalid = mode == GroupIconMode.Monogram && (monogramText.trim().isEmpty() || countMonogramGraphemes(monogramText) > 2)
    val emojiInvalid = mode == GroupIconMode.Emoji && selectedEmoji.trim().isEmpty()
    val canSave = trimmedName.isNotEmpty() && trimmedName.length <= 80 && !monogramInvalid && !emojiInvalid

    val previewColorSpec = threadGroupColorSpec(threadGroupIconColor(draftIcon))
    val previewBg = if (tintEnabled && previewColorSpec != null) previewColorSpec.tint(c.isDark) else c.s1
    val previewBorder = previewColorSpec?.line(c.isDark) ?: c.line

    TfAdaptiveSheet(
        onDismiss = onDismiss,
        dialogMaxWidth = 480.dp,
        dialogMaxHeight = 680.dp,
        insetContent = false,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("thread-group-edit-dialog"),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr("Edit thread group", "编辑对话分组"),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                TfIconButton(TfIcons.Close, tr("Close", "关闭"), onDismiss, Modifier.size(44.dp))
            }
            HorizontalDivider(color = c.line)

            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Live preview header
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = previewBg,
                    border = BorderStroke(1.dp, previewBorder),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (draftIcon != null) {
                            ThreadGroupIconView(draftIcon, size = 20.dp)
                        }
                        Text(
                            text = "${trimmedName.ifEmpty { tr("Group name", "分组名称") }}  ·  $memberCount",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = previewColorSpec?.foreground(c.isDark) ?: c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Group name input
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Group name", "分组名称"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .background(c.s2, RoundedCornerShape(12.dp))
                            .border(1.dp, c.line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = name,
                            onValueChange = { if (it.length <= 80) name = it.replace("\n", "") },
                            singleLine = true,
                            textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 14.sp),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth().testTag("thread-group-name-input"),
                            decorationBox = { inner ->
                                if (name.isEmpty()) Text(tr("Enter group name", "输入分组名称"), style = TrefoilType.preview.copy(fontSize = 14.sp), color = c.muted)
                                inner()
                            },
                        )
                    }
                }

                // Icon kind selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Icon style", "图标类型"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            GroupIconMode.Icon to tr("Icon", "图标"),
                            GroupIconMode.Emoji to "Emoji",
                            GroupIconMode.Monogram to tr("Text", "缩写"),
                            GroupIconMode.None to tr("None", "无"),
                        ).forEach { (itemMode, label) ->
                            val selected = mode == itemMode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("thread-group-mode-${itemMode.name.lowercase()}")
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Tab) { mode = itemMode },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) c.accentSoft else c.s2,
                                border = BorderStroke(1.dp, if (selected) c.accent else c.line),
                            ) {
                                Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        style = TrefoilType.meta.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                        color = if (selected) c.accent else c.text,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // Mode-specific picker
                when (mode) {
                    GroupIconMode.Icon -> {
                        val fgColor = threadGroupColorSpec(selectedColor)?.foreground(c.isDark) ?: c.text
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Choose icon", "选择图标"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                            ThreadGroupLucideChoices.chunked(6).forEach { rowItems ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowItems.forEach { choice ->
                                        val active = selectedLucide == choice.name
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .height(40.dp)
                                                .testTag("thread-group-lucide-${choice.name}")
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (active) fgColor.copy(alpha = 0.16f) else c.s2)
                                                .border(1.dp, if (active) fgColor else c.line, RoundedCornerShape(10.dp))
                                                .handPointer()
                                                .clickable(role = Role.RadioButton) { selectedLucide = choice.name },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(choice.icon, l10n(choice.labelEn, choice.labelZh), Modifier.size(18.dp), tint = if (active) fgColor else c.text)
                                        }
                                    }
                                    repeat(6 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    GroupIconMode.Emoji -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("Choose or type an emoji", "选择或输入 Emoji"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .background(c.s2, RoundedCornerShape(10.dp))
                                    .border(1.dp, c.line, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                BasicTextField(
                                    value = selectedEmoji,
                                    onValueChange = { if (it.length <= 16) selectedEmoji = it.replace("\n", "") },
                                    singleLine = true,
                                    textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 16.sp),
                                    cursorBrush = SolidColor(c.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            ThreadGroupEmojiPresets.chunked(8).forEach { rowEmojis ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowEmojis.forEach { emoji ->
                                        val active = selectedEmoji.trim() == emoji
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .height(36.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (active) c.accentSoft else c.s2)
                                                .border(1.dp, if (active) c.accent else c.line, RoundedCornerShape(9.dp))
                                                .handPointer()
                                                .clickable(role = Role.RadioButton) { selectedEmoji = emoji },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(emoji, fontSize = 16.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    GroupIconMode.Monogram -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Monogram (1–2 characters)", "缩写文字（最多 2 个字符）"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .background(c.s2, RoundedCornerShape(10.dp))
                                    .border(1.dp, if (monogramInvalid) c.red else c.line, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                BasicTextField(
                                    value = monogramText,
                                    onValueChange = { if (it.length <= 8) monogramText = it.replace("\n", "") },
                                    singleLine = true,
                                    textStyle = TrefoilType.preview.copy(color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                    cursorBrush = SolidColor(c.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (monogramInvalid) {
                                Text(
                                    tr("Use 1 to 2 characters", "请输入 1 到 2 个字符"),
                                    style = TrefoilType.meta,
                                    color = c.red,
                                )
                            }
                        }
                    }
                    GroupIconMode.None -> Unit
                }

                // 18-color palette for Icon & Monogram modes
                if (mode == GroupIconMode.Icon || mode == GroupIconMode.Monogram) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Color", "配色"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium), color = c.muted)
                        ThreadGroupPalette.chunked(9).forEach { rowColors ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                rowColors.forEach { spec ->
                                    val active = selectedColor == spec.id
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .testTag("thread-group-color-${spec.id}")
                                            .clip(CircleShape)
                                            .border(
                                                width = if (active) 2.dp else 0.dp,
                                                color = if (active) c.text else Color.Transparent,
                                                shape = CircleShape,
                                            )
                                            .padding(3.dp)
                                            .background(spec.swatch, CircleShape)
                                            .handPointer()
                                            .clickable(role = Role.RadioButton) { selectedColor = spec.id },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (active) {
                                            Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = c.line)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text(tr("Cancel", "取消")) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onSave(groupId, trimmedName, draftIcon); onDismiss() },
                    enabled = canSave,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("thread-group-save"),
                ) {
                    Text(tr("Save", "保存"))
                }
            }
        }
    }
}
