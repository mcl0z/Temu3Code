package com.tajchert.trefoil.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import java.util.Locale

/**
 * Native Android speech-to-text trigger button backed by [RecognizerIntent.ACTION_RECOGNIZE_SPEECH].
 * Automatically selects Chinese or English recognition locale and reports unavailability when no
 * speech recognition service is present on the device.
 */
@Composable
internal fun ComposerVoiceButton(
    enabled: Boolean,
    onResult: (String) -> Unit,
    onUnavailable: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val locales = LocalConfiguration.current.locales
    val activeLocale = if (locales.isEmpty) Locale.getDefault() else locales[0]
    val recognitionLanguage = if (isChineseLocale(activeLocale)) {
        "zh-CN"
    } else {
        activeLocale.toLanguageTag().ifBlank { "en-US" }
    }
    val promptText = tr("Speak to insert text", "请说话以输入文本")
    val unavailableMessage = tr(
        "Speech recognition is not available on this device.",
        "当前设备不支持语音识别服务。",
    )
    val label = tr("Voice input", "语音输入")

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = activityResult.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (spoken.isNotEmpty()) {
            onResult(spoken)
        }
    }

    TfIconButton(
        icon = TfIcons.Mic,
        label = label,
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLanguage)
                putExtra(RecognizerIntent.EXTRA_PROMPT, promptText)
            }
            try {
                launcher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                onUnavailable(unavailableMessage)
            } catch (_: SecurityException) {
                onUnavailable(unavailableMessage)
            }
        },
        modifier = modifier
            .size(40.dp)
            .testTag("composer-voice-button"),
        enabled = enabled,
        tint = c.muted,
        iconSize = 20.dp,
        tooltip = label,
    )
}
