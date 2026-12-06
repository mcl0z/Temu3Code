package com.tajchert.trefoil.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** Longest reply sent through the share intent: a Binder transaction carries about 1 MB, and the chooser copies the extras. */
internal const val SHARE_TEXT_LIMIT = 100_000

/** T3 mobile `AssistantShareButton` (`Share.share({message})`): the system chooser for [text] as `text/plain`. */
internal fun shareTextIntent(text: String, title: String = "Share response", subject: String? = null): Intent {
    val body = if (text.length > SHARE_TEXT_LIMIT) text.take(SHARE_TEXT_LIMIT).dropLastWhile { it.isHighSurrogate() } + "…" else text
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, body)
        if (!subject.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    return Intent.createChooser(send, title)
}

/** Opens the share chooser for [text]; blank text and a device with no sharing target are no-ops. Returns whether it opened. */
internal fun shareText(context: Context, text: String, subject: String? = null): Boolean {
    if (text.isBlank()) return false
    val chooser = shareTextIntent(text, subject = subject).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    return try { context.startActivity(chooser); true } catch (_: ActivityNotFoundException) { false }
}
