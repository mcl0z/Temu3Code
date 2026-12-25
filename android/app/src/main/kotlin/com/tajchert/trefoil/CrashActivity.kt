package com.tajchert.trefoil

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object CrashReportStore {
    private const val CRASH_FILE_NAME = "last_crash_report.txt"
    private const val CRASH_REPORTS_DIR = "crash_reports"
    private const val LAST_EXIT_TS_FILE_NAME = "last_seen_exit_ts.txt"
    private const val PREFS_NAME = "trefoil_crash_prefs"
    private const val KEY_LAST_EXIT_TS = "last_shown_exit_ts"
    private const val MAX_FILE_BYTES = 64 * 1024
    private const val MAX_REPORT_AGE_MS = 24L * 60 * 60 * 1000
    private val installed = AtomicBoolean(false)

    private fun crashFile(context: Context): File =
        File(context.applicationContext.filesDir, CRASH_FILE_NAME)

    private fun lastSeenExitFile(context: Context): File =
        File(File(context.applicationContext.filesDir, CRASH_REPORTS_DIR), LAST_EXIT_TS_FILE_NAME)

    private fun isProcessForeground(): Boolean {
        return try {
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } catch (_: Throwable) {
            false
        }
    }

    private fun readLastSeenExitTs(context: Context): Long {
        val file = lastSeenExitFile(context)
        if (file.isFile) {
            runCatching { file.readText(Charsets.UTF_8).trim().toLongOrNull() }.getOrNull()?.let { return it }
        }
        return runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_EXIT_TS, 0L)
        }.getOrDefault(0L)
    }

    private fun writeLastSeenExitTs(context: Context, ts: Long) {
        try {
            val target = lastSeenExitFile(context)
            val dir = target.parentFile ?: return
            if (!dir.exists()) dir.mkdirs()
            val payload = ts.toString().toByteArray(Charsets.UTF_8)
            val tmp = File(dir, "$LAST_EXIT_TS_FILE_NAME.${Process.myPid()}.${System.nanoTime()}.tmp")
            FileOutputStream(tmp, false).use { fos ->
                fos.write(payload)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target, false).use { fos ->
                    fos.write(payload)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                runCatching { tmp.delete() }
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    fun install(appContext: Context) {
        if (!installed.compareAndSet(false, true)) return
        val ctx = appContext.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val report = formatThrowableReport(ctx, thread, throwable)
            writeReportSync(ctx, report)
            val launched = if (isProcessForeground()) launchCrashActivity(ctx, report) else false
            if (launched) {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            } else if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    fun formatThrowableReport(context: Context, thread: Thread, throwable: Throwable): String {
        val pkgInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "unknown"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo?.longVersionCode ?: -1L
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: -1L
        }
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val sw = StringWriter()
        PrintWriter(sw).use { pw ->
            pw.println("=== Temu3Code Crash Report ===")
            pw.println("Time: $now")
            pw.println("App: $versionName (code=$versionCode)")
            pw.println("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            pw.println("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            pw.println("ABIs: ${Build.SUPPORTED_ABIS.joinToString(",")}")
            pw.println("Heap: ${usedMb}MB / ${maxMb}MB")
            pw.println("Thread: ${thread.name} (id=${thread.id})")
            pw.println("Exception: ${throwable.javaClass.name}: ${throwable.message}")
            pw.println()
            pw.println("--- Stack Trace ---")
            throwable.printStackTrace(pw)
        }
        return sw.toString().take(MAX_FILE_BYTES)
    }

    fun writeReportSync(context: Context, report: String) {
        try {
            val file = crashFile(context)
            FileOutputStream(file, false).use { fos ->
                fos.write(report.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
        } catch (_: Throwable) {
            // Never throw inside crash handler.
        }
    }

    fun peekPendingCrash(context: Context): String? {
        val file = crashFile(context)
        if (file.isFile) {
            val ageMs = System.currentTimeMillis() - file.lastModified()
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (ageMs in 0L..MAX_REPORT_AGE_MS && !text.isNullOrBlank()) {
                return text
            }
            runCatching { file.delete() }
        }
        return readLatestHistoricalCrash(context)
    }

    fun clearPendingCrash(context: Context) {
        runCatching { crashFile(context).delete() }
        markLatestHistoricalCrashSeen(context)
    }

    fun launchCrashActivity(context: Context, report: String): Boolean {
        return try {
            val intent = Intent(context, CrashActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
                putExtra(CrashActivity.EXTRA_CRASH_REPORT, report.take(48 * 1024))
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun readLatestHistoricalCrash(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val am = context.getSystemService(ActivityManager::class.java) ?: return null
            val lastSeen = readLastSeenExitTs(context)
            val lastUpdateTime = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
            val cutoffTs = maxOf(lastSeen, lastUpdateTime)
            val now = System.currentTimeMillis()
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
            val match = reasons.firstOrNull { info ->
                !info.processName.endsWith(":crash") &&
                    info.timestamp > cutoffTs &&
                    (now - info.timestamp) in 0L..MAX_REPORT_AGE_MS &&
                    info.reason in setOf(
                        android.app.ApplicationExitInfo.REASON_CRASH,
                        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                        android.app.ApplicationExitInfo.REASON_ANR,
                        android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
                    )
            } ?: return null
            val reasonName = when (match.reason) {
                android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH (Java/Kotlin)"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE (Native/HWUI/Skia)"
                android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY / OOM"
                else -> "REASON_${match.reason}"
            }
            val traceText = runCatching {
                match.traceInputStream?.bufferedReader()?.use { reader ->
                    val maxChars = 32 * 1024
                    val buf = CharArray(4096)
                    val sb = StringBuilder(minOf(maxChars, 8192))
                    while (sb.length < maxChars) {
                        val read = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                    }
                    sb.toString()
                }
            }.getOrNull().orEmpty()
            val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(match.timestamp))
            buildString {
                appendLine("=== Temu3Code System Exit Report ===")
                appendLine("Time: $timeStr")
                appendLine("Reason: $reasonName (status=${match.status}, importance=${match.importance})")
                appendLine("Process: ${match.processName} (pid=${match.pid})")
                appendLine("PSS/RSS: ${match.pss / 1024}MB / ${match.rss / 1024}MB")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("Description: ${match.description ?: "(none)"}")
                if (traceText.isNotBlank()) {
                    appendLine()
                    appendLine("--- System Trace ---")
                    appendLine(traceText)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun markLatestHistoricalCrashSeen(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = context.getSystemService(ActivityManager::class.java) ?: return
            val latestTs = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
                .filter { !it.processName.endsWith(":crash") }
                .maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()
            writeLastSeenExitTs(context, maxOf(latestTs, System.currentTimeMillis()))
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}

class TrefoilApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val procName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) getProcessName() else ""
        if (!procName.endsWith(":crash")) {
            CrashReportStore.install(this)
        }
    }
}

/**
 * Isolated crash-viewer Activity running in `:crash` process with zero Compose / third-party UI dependencies.
 * Guarantees users can always read and copy the full stack trace even when the main process crashes on startup.
 */
class CrashActivity : Activity() {
    companion object {
        const val EXTRA_CRASH_REPORT = "extra_crash_report"
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val report = intent?.getStringExtra(EXTRA_CRASH_REPORT)?.takeIf { it.isNotBlank() }
            ?: CrashReportStore.peekPendingCrash(this)
            ?: "未捕获到具体堆栈信息（可能是系统强杀或底层 Native 退出）。"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111318"))
            setPadding(dp(16), dp(40), dp(16), dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val title = TextView(this).apply {
            text = "Temu3Code 发生闪退"
            setTextColor(Color.parseColor("#FF6B6B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(Typeface.DEFAULT_BOLD)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "请点下方「复制崩溃日志」发给开发者，可立即定位修复。"
            setTextColor(Color.parseColor("#A8B0BC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(14))
        }
        root.addView(subtitle)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }

        fun makeButton(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): Button =
            Button(this).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.parseColor(fgHex))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT_BOLD)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(bgHex))
                    cornerRadius = dp(10).toFloat()
                }
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { onClick() }
            }

        val copyBtn = makeButton("复制崩溃日志", "#7AD151", "#0D1A08") {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Temu3Code Crash Log", report))
            Toast.makeText(this, "已复制完整崩溃日志", Toast.LENGTH_SHORT).show()
        }
        actionsRow.addView(
            copyBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                marginEnd = dp(8)
            },
        )

        val restartBtn = makeButton("重启应用", "#262B35", "#ECEFF4") {
            CrashReportStore.clearPendingCrash(this)
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(launch)
            finish()
        }
        actionsRow.addView(
            restartBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        root.addView(actionsRow)

        val logCard = ScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A1E26"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#2E3440"))
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isFillViewport = true
        }

        val hScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
        }

        val logView = TextView(this).apply {
            text = report
            setTextColor(Color.parseColor("#E5E9F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            movementMethod = ScrollingMovementMethod()
        }
        hScroll.addView(logView)
        logCard.addView(hScroll)
        root.addView(
            logCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )

        setContentView(root)
    }
}
