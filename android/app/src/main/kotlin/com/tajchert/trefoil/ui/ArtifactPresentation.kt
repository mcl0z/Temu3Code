package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.RemoteFileReference
import com.tajchert.trefoil.downloads.isInlineImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/** What a produced file is, for its colour badge, the tray summary and the library filters. */
internal enum class ArtifactKind { Apk, Installer, Archive, Image, Pdf, Html, Text, Data, Other }

private val installerExtensions = setOf("msi", "exe", "dmg", "pkg", "deb", "rpm", "appimage", "aab", "ipa")
private val archiveExtensions = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "xz", "bz2", "zst")
private val imageExtensions = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "bmp", "heic", "avif")
private val textExtensions = setOf("md", "markdown", "txt", "log", "rst")
private val dataExtensions = setOf("json", "jsonl", "ndjson", "csv", "tsv", "yaml", "yml", "toml", "xml")

internal fun RemoteFileReference.fileExtension(): String =
    fileName.substringAfterLast('.', "").lowercase()

internal fun RemoteFileReference.artifactKind(): ArtifactKind {
    val extension = fileExtension()
    return when {
        isApkFile() -> ArtifactKind.Apk
        extension in installerExtensions -> ArtifactKind.Installer
        extension in archiveExtensions -> ArtifactKind.Archive
        isInlineImage() || extension in imageExtensions -> ArtifactKind.Image
        extension == "pdf" -> ArtifactKind.Pdf
        extension == "html" || extension == "htm" -> ArtifactKind.Html
        extension in textExtensions -> ArtifactKind.Text
        extension in dataExtensions -> ArtifactKind.Data
        else -> ArtifactKind.Other
    }
}

/** Installable or portable builds (APK, installers, archives): what a user most often wants out of a turn. */
internal fun ArtifactKind.isPackage(): Boolean = this == ArtifactKind.Apk || this == ArtifactKind.Installer || this == ArtifactKind.Archive

internal fun RemoteFileReference.badgeLabel(): String =
    if (artifactKind() == ArtifactKind.Apk) "APK" else fileExtension().uppercase().take(4).ifBlank { "FILE" }

/** Foreground / soft background for a kind; both themes keep the badge text readable. */
@Composable
internal fun ArtifactKind.badgeColors(): Pair<Color, Color> {
    val c = Tf.colors
    fun tone(dark: Long, light: Long): Pair<Color, Color> {
        val fg = Color(if (c.isDark) dark else light)
        return fg to fg.copy(alpha = if (c.isDark) .16f else .12f)
    }
    return when (this) {
        ArtifactKind.Apk -> c.accent to c.accentSoft
        ArtifactKind.Installer -> c.blue to c.blueSoft
        ArtifactKind.Archive -> c.amber to c.amberSoft
        ArtifactKind.Pdf -> c.red to c.red.copy(alpha = .14f)
        ArtifactKind.Html -> tone(0xFFC9A6FF, 0xFF6B3FB5)
        ArtifactKind.Image -> tone(0xFFF0B9A0, 0xFF9A4A2A)
        ArtifactKind.Data -> tone(0xFF8FD6D0, 0xFF13706A)
        ArtifactKind.Text, ArtifactKind.Other -> c.muted to c.s3
    }
}

@Composable
internal fun FileTypeBadge(reference: RemoteFileReference, modifier: Modifier = Modifier, fontSize: TextUnit = 9.5.sp) {
    val (fg, bg) = reference.artifactKind().badgeColors()
    Text(
        reference.badgeLabel(),
        modifier.background(bg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
        style = TrefoilType.mono.copy(fontSize = fontSize, fontWeight = FontWeight.Bold, letterSpacing = .4.sp),
        color = fg,
        maxLines = 1,
    )
}

internal data class ArtifactSummary(val packages: Int, val images: Int, val others: Int, val totalBytes: Long?)

internal fun summarizeArtifacts(files: List<RemoteFileReference>): ArtifactSummary {
    val kinds = files.map { it.artifactKind() }
    return ArtifactSummary(
        packages = kinds.count { it.isPackage() },
        images = kinds.count { it == ArtifactKind.Image },
        others = kinds.count { !it.isPackage() && it != ArtifactKind.Image },
        totalBytes = files.takeIf { list -> list.isNotEmpty() && list.all { it.sizeBytes != null } }?.sumOf { it.sizeBytes ?: 0L },
    )
}

@Composable
internal fun artifactSummaryText(summary: ArtifactSummary): String = listOfNotNull(
    summary.packages.takeIf { it > 0 }?.let { tr(if (it == 1) "1 package" else "$it packages", "$it 个安装包") },
    summary.images.takeIf { it > 0 }?.let { tr(if (it == 1) "1 image" else "$it images", "$it 张图片") },
    summary.others.takeIf { it > 0 }?.let { tr(if (it == 1) "1 file" else "$it files", "$it 个文件") },
    summary.totalBytes?.takeIf { it > 0 }?.let(::fileByteLabel),
).joinToString(" · ")

/** Bytes per second over the last few seconds of a running transfer; null until it can be measured. */
@Composable
internal fun rememberTransferRate(identity: String, bytes: Long, active: Boolean): Long? {
    val samples = remember(identity) { ArrayDeque<Pair<Long, Long>>() }
    var rate by remember(identity) { mutableStateOf<Long?>(null) }
    LaunchedEffect(identity, bytes, active) {
        if (!active) {
            samples.clear(); rate = null; return@LaunchedEffect
        }
        val now = System.nanoTime()
        samples.addLast(now to bytes)
        while (samples.size > 2 && now - samples.first().first > 5_000_000_000L) samples.removeFirst()
        val (startedAt, startBytes) = samples.first()
        val seconds = (now - startedAt) / 1e9
        if (seconds >= .8 && bytes >= startBytes) rate = ((bytes - startBytes) / seconds).toLong()
    }
    return rate
}

internal fun transferEtaSeconds(downloaded: Long, total: Long?, bytesPerSecond: Long?): Long? {
    if (total == null || bytesPerSecond == null || bytesPerSecond <= 0 || total <= downloaded) return null
    return ceil((total - downloaded).toDouble() / bytesPerSecond).toLong()
}

@Composable
internal fun etaLabel(seconds: Long): String = when {
    seconds < 60 -> tr("${seconds}s left", "剩 $seconds 秒")
    seconds < 3600 -> tr("${seconds / 60} min left", "剩 ${seconds / 60} 分钟")
    else -> tr("${seconds / 3600} h left", "剩 ${seconds / 3600} 小时")
}

/** "12.0 MB / 24.0 MB · 6.1 MB/s · 2s left" — speed and ETA appear once they can be measured. */
@Composable
internal fun transferProgressLabel(downloaded: Long, total: Long?, bytesPerSecond: Long?): String {
    val amount = total?.let { "${fileByteLabel(downloaded)} / ${fileByteLabel(it)}" }
        ?: tr("${fileByteLabel(downloaded)} downloaded", "已下载 ${fileByteLabel(downloaded)}")
    val speed = bytesPerSecond?.takeIf { it > 0 }?.let { "${fileByteLabel(it)}/s" }
    val eta = transferEtaSeconds(downloaded, total, bytesPerSecond)?.let { etaLabel(it) }
    return listOfNotNull(amount, speed, eta).joinToString(" · ")
}

/** Today / yesterday / month-day, with the local time, for an ISO-8601 instant. */
@Composable
internal fun artifactTimeLabel(iso: String?): String? {
    val instant = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val zone = ZoneId.systemDefault()
    val time = instant.atZone(zone)
    val clock = "%02d:%02d".format(time.hour, time.minute)
    val today = LocalDate.now(zone)
    return when (time.toLocalDate()) {
        today -> tr("Today $clock", "今天 $clock")
        today.minusDays(1) -> tr("Yesterday $clock", "昨天 $clock")
        else -> "%02d-%02d %s".format(time.monthValue, time.dayOfMonth, clock)
    }
}
