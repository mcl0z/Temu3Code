package com.tajchert.trefoil.ui

import androidx.annotation.DrawableRes
import com.tajchert.trefoil.R

/** Single-color provider mark meant to be tinted, or null for unknown drivers. Widgets use this too. */
@DrawableRes
internal fun providerMonoIcon(driver: String): Int? = when (driver) {
    "codex" -> R.drawable.ic_provider_codex
    "claudeAgent" -> R.drawable.ic_provider_claude
    // The `cursor` driver is Grok Build now; its official mark is this cube (the file name predates the rename).
    "cursor" -> R.drawable.ic_provider_cursor
    // The retired Grok ACP driver, and xAI itself (Grok voice), keep the xAI mark.
    "grok", "xai" -> R.drawable.ic_provider_grok
    "opencode" -> R.drawable.ic_provider_opencode
    "antigravity" -> R.drawable.ic_provider_antigravity
    "fx" -> R.drawable.ic_provider_fx
    "kiro" -> R.drawable.ic_provider_kiro
    "muse" -> R.drawable.ic_provider_muse
    "pi" -> R.drawable.ic_provider_pi
    "acpRegistry" -> R.drawable.ic_provider_acp_registry
    else -> null
}
