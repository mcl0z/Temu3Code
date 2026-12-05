package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tajchert.trefoil.ui.platform.platformIsChineseLocale
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import java.util.Locale

internal var appLanguageOverride by mutableStateOf(AppLanguageMode.System)

/** True when the active locale uses Chinese (Simplified / Traditional / generic `zh`). */
internal fun isChineseLocale(locale: Locale = Locale.getDefault()): Boolean = when (appLanguageOverride) {
    AppLanguageMode.Chinese -> true
    AppLanguageMode.English -> false
    AppLanguageMode.System -> locale.language.equals("zh", ignoreCase = true)
}

/** Non-composable bilingual helper for pure presentation formatters and labels. */
internal fun l10n(en: String, zh: String): String = if (isChineseLocale()) zh else en

/** Composable bilingual helper reacting to platform locale changes. */
@Composable
internal fun tr(en: String, zh: String): String = when (appLanguageOverride) {
    AppLanguageMode.Chinese -> zh
    AppLanguageMode.English -> en
    AppLanguageMode.System -> if (platformIsChineseLocale()) zh else en
}
