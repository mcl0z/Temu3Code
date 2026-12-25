package com.tajchert.trefoil.notifications

import com.tajchert.trefoil.core.model.AgentAlert
import com.tajchert.trefoil.core.model.AgentAlertKind
import com.tajchert.trefoil.ui.l10n
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.ActionListener
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/**
 * Pure-JVM desktop notification sink implementing [AgentAlertSink].
 *
 * Delivers native alerts primarily through an attached [TrayIcon.displayMessage] (wiring notification/tray clicks
 * back to the latest posted thread), with safe background-thread fallbacks to `osascript` on macOS and `notify-send`
 * on Linux when [SystemTray] is unavailable. Conversation titles and ids are never logged.
 */
internal class DesktopAgentAlertSink : AgentAlertSink {
    private val trayIconRef = AtomicReference<TrayIcon?>(null)
    private val trayActionListenerRef = AtomicReference<ActionListener?>(null)
    private val openThreadHandlerRef = AtomicReference<((OpenThreadRequest) -> Unit)?>(null)
    private val restoreWindowHandlerRef = AtomicReference<(() -> Unit)?>(null)
    private val lastPostedRef = AtomicReference<OpenThreadRequest?>(null)

    /** Attaches the live desktop [TrayIcon] and click handlers for restoring the window and opening alerted threads. */
    fun attachTrayIcon(
        trayIcon: TrayIcon?,
        onRestoreWindow: () -> Unit,
        onOpenThread: (OpenThreadRequest) -> Unit,
    ) {
        detachTrayIcon()
        restoreWindowHandlerRef.set(onRestoreWindow)
        openThreadHandlerRef.set(onOpenThread)
        if (trayIcon == null) return
        val listener = ActionListener { handleTrayActivation() }
        trayIcon.addActionListener(listener)
        trayActionListenerRef.set(listener)
        trayIconRef.set(trayIcon)
    }

    /** Detaches any previously attached [TrayIcon] and cleans up its action listener. */
    fun detachTrayIcon() {
        val prevIcon = trayIconRef.getAndSet(null)
        val prevListener = trayActionListenerRef.getAndSet(null)
        if (prevIcon != null && prevListener != null) {
            runCatching { prevIcon.removeActionListener(prevListener) }
        }
    }

    /**
     * Handles a click on the tray notification bubble or tray icon.
     * Always brings the main window to front; if a posted alert is active, jumps straight to its thread.
     */
    fun handleTrayActivation() {
        val pending = lastPostedRef.getAndSet(null)
        restoreWindowHandlerRef.get()?.invoke()
        if (pending != null) {
            openThreadHandlerRef.get()?.invoke(pending)
        }
    }

    override fun canPost(): Boolean {
        if (trayIconRef.get() != null && runCatching { SystemTray.isSupported() }.getOrDefault(false)) {
            return true
        }
        val os = osNameLower()
        return isMacOs(os) || isLinuxOs(os)
    }

    override fun post(alert: AgentAlert, projectTitle: String?) {
        val request = OpenThreadRequest(alert.environmentId, alert.threadId)
        lastPostedRef.set(request)
        val title = formatTitle(alert.threadTitle)
        val status = statusText(alert.kind)
        val project = projectTitle?.trim()?.takeIf { it.isNotEmpty() }
        val body = if (project != null) "$status · $project" else status
        val messageType = when (alert.kind) {
            AgentAlertKind.Failed -> TrayIcon.MessageType.ERROR
            AgentAlertKind.Approval, AgentAlertKind.Input -> TrayIcon.MessageType.WARNING
            AgentAlertKind.Finished -> TrayIcon.MessageType.INFO
        }

        val icon = trayIconRef.get()
        if (icon != null && runCatching { SystemTray.isSupported() }.getOrDefault(false)) {
            val postedViaTray = postViaTrayIcon(icon, title, body, messageType)
            if (postedViaTray) return
        }

        // Fallback for environments without a supported SystemTray (e.g. Linux Wayland / headless tray).
        fallbackExecutor.execute {
            postViaOsFallback(title, body, alert.kind)
        }
    }

    override fun cancel(environmentId: String, threadId: String) {
        val current = lastPostedRef.get()
        if (current != null && current.environmentId == environmentId && current.threadId == threadId) {
            lastPostedRef.compareAndSet(current, null)
        }
    }

    override fun cancelAll() {
        lastPostedRef.set(null)
    }

    private fun postViaTrayIcon(
        icon: TrayIcon,
        title: String,
        body: String,
        messageType: TrayIcon.MessageType,
    ): Boolean = runCatching {
        if (SwingUtilities.isEventDispatchThread()) {
            icon.displayMessage(title, body, messageType)
        } else {
            SwingUtilities.invokeLater {
                runCatching { icon.displayMessage(title, body, messageType) }
            }
        }
        true
    }.getOrDefault(false)

    private fun postViaOsFallback(title: String, body: String, kind: AgentAlertKind) {
        val safeTitle = sanitizeNotificationLine(title)
        val safeBody = sanitizeNotificationLine(body)
        val os = osNameLower()
        runCatching {
            when {
                isMacOs(os) -> {
                    // Pass text strictly via `on run argv` arguments so untrusted conversation titles can never inject AppleScript.
                    val script = "on run argv\ndisplay notification (item 1 of argv) with title (item 2 of argv)\nend run"
                    ProcessBuilder("osascript", "-e", script, safeBody, safeTitle)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                }
                isLinuxOs(os) -> {
                    val urgency = when (kind) {
                        AgentAlertKind.Failed -> "critical"
                        AgentAlertKind.Approval, AgentAlertKind.Input -> "normal"
                        AgentAlertKind.Finished -> "low"
                    }
                    ProcessBuilder(
                        "notify-send",
                        "--app-name=Temu3Code",
                        "--urgency=$urgency",
                        "--",
                        safeTitle,
                        safeBody,
                    )
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                }
            }
        }
    }

    companion object {
        private const val MAX_TITLE_LENGTH = 120
        private val CONTROL_CHARS = Regex("[\\p{Cntrl}\\r\\n]+")

        private val fallbackExecutor by lazy {
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "trefoil-desktop-notify").apply { isDaemon = true }
            }
        }

        internal fun statusText(kind: AgentAlertKind): String = when (kind) {
            AgentAlertKind.Approval -> l10n("Approval needed", "需要审批")
            AgentAlertKind.Input -> l10n("Waiting for input", "等待输入")
            AgentAlertKind.Finished -> l10n("Agent finished", "代理已完成")
            AgentAlertKind.Failed -> l10n("Agent failed", "代理执行失败")
        }

        internal fun formatTitle(raw: String): String {
            val base = raw.trim().ifBlank { l10n("Untitled conversation", "未命名对话") }
            return if (base.length > MAX_TITLE_LENGTH) base.take(MAX_TITLE_LENGTH - 1).trimEnd() + "…" else base
        }

        private fun sanitizeNotificationLine(value: String): String =
            value.replace(CONTROL_CHARS, " ").trim().take(240)

        private fun osNameLower(): String =
            System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)

        private fun isMacOs(os: String): Boolean = "mac" in os || "darwin" in os

        private fun isLinuxOs(os: String): Boolean = "linux" in os || "nix" in os || "nux" in os || "bsd" in os
    }
}
