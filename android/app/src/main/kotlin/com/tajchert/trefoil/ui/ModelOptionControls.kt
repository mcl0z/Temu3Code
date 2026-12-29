package com.tajchert.trefoil.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.settings.localizedRuntimeModeDesc

import com.tajchert.trefoil.ui.settings.runtimeLimitLabel
import kotlinx.coroutines.CancellationException

internal typealias PickerLimits = Map<RuntimeMode, RuntimeModeLimitReason>
internal val LocalPickerRuntimeLimits = staticCompositionLocalOf<suspend (ProjectRuntimeTarget) -> PickerLimits> { { emptyMap() } }
internal val LocalModeRestrictions = compositionLocalOf<PickerLimits> { emptyMap() }

// Only mounted while a picker is open. A provider or folder change discards the previous result.
@Composable
internal fun rememberPickerLimits(state: ClientState, target: ProjectRuntimeTarget?): PickerLimits {
    val load = LocalPickerRuntimeLimits.current
    var limits by remember(target) { mutableStateOf<PickerLimits>(emptyMap()) }
    if (target != null) LaunchedEffect(target) {
        try {
            limits = load(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Older servers may lack this read-only query. Still apply the managed ceiling.
        }
    }
    return remember(limits, state.maxRuntimeMode) { state.pickerLimits(limits) }
}

private val ultrathinkWord = Regex("""\bultrathink\b""", RegexOption.IGNORE_CASE)
private val ultrathinkPrefix = Regex("""^Ultrathink:\s*""", RegexOption.IGNORE_CASE)
internal class PromptOption(val id: String, val removePrefix: (() -> Unit)?)
internal val LocalPromptOption = compositionLocalOf<PromptOption?> { null }

internal fun promptOption(model: ModelOption?, text: String, onText: (String) -> Unit): PromptOption? {
    val primary = model?.descriptors?.filterIsInstance<ModelOptionDescriptor.Select>()?.firstOrNull() ?: return null
    if (primary.promptInjectedValues.isEmpty() || !ultrathinkWord.containsMatchIn(text)) return null
    val body = ultrathinkPrefix.replaceFirst(text, "")
    return PromptOption(primary.id, if (ultrathinkWord.containsMatchIn(body)) null else ({ onText(body) }))
}

@Composable
internal fun PickerContext(
    state: ClientState, model: ModelOption?, projectId: String?, threadId: String?,
    text: String, onText: (String) -> Unit, content: @Composable () -> Unit,
) {
    val limits = rememberPickerLimits(state, state.pickerRuntimeTarget(projectId, model?.instanceId, threadId))
    val controlled = remember(model, text, onText) { promptOption(model, text, onText) }
    CompositionLocalProvider(LocalModeRestrictions provides limits, LocalPromptOption provides controlled, content = content)
}

// Adapted from T3 Code (MIT), mobile ThreadSettingsSheet and client-runtime/modelTraits.
// Keep provider order, opaque ids and localized/custom names. Never send a display label.
internal fun ModelOption.pickerDescriptors(showFast: Boolean): List<ModelOptionDescriptor> =
    descriptors.filter { descriptor ->
        (showFast || descriptor.id != FAST_MODE_OPTION_ID) &&
            (descriptor !is ModelOptionDescriptor.Select || descriptor.selectableChoices.isNotEmpty())
    }.distinctBy { it.id }

internal fun ModelOptionDescriptor.pickerLabel(): String = when {
    id == SERVICE_TIER_OPTION_ID -> l10n(label, "速度")
    id == "cyberAccessProgram" -> l10n(label, "网络安全访问")
    id == FAST_MODE_OPTION_ID && label == "Fast mode" -> l10n(label, "快速模式")
    this is ModelOptionDescriptor.Select && isReasoning && (label.isBlank() || label == "Reasoning") -> l10n("Thinking", "思考")
    else -> label
}

internal fun ModelOptionChoice.pickerLabel(descriptor: ModelOptionDescriptor.Select): String = when {
    descriptor.id == SERVICE_TIER_OPTION_ID -> when (label) {
        "Standard", "Default", "Normal" -> l10n(label, "常速")
        "Fast" -> l10n(label, "快速")
        "Ultrafast" -> l10n(label, "极速")
        else -> label
    }
    descriptor.id == "cyberAccessProgram" && label == "Standard" -> l10n(label, "标准")
    descriptor.isReasoning -> when (label) {
        "Low" -> l10n(label, "低")
        "Medium" -> l10n(label, "中")
        "High" -> l10n(label, "高")
        "Extra High", "Extra high" -> l10n(label, "极高")
        "Max" -> l10n(label, "最高")
        "Auto" -> l10n(label, "自动")
        else -> label
    }
    else -> label
}

private fun ModelOptionChoice.pickerDescription(descriptor: ModelOptionDescriptor.Select): String? {
    if (descriptor.id != SERVICE_TIER_OPTION_ID) return description
    val detail = description?.takeIf { it.isNotBlank() }
    if (detail != null) {
        val factor = detail.substringBefore("x speed, increased usage")
        if (factor.toDoubleOrNull() != null && detail == "${factor}x speed, increased usage") {
            return l10n(detail, "$factor 倍速度，消耗更多额度")
        }
        return if (detail == "Even faster, more expensive") l10n(detail, "速度更快，费用更高") else detail
    }
    return when {
        id == "default" -> l10n("Standard speed and usage", "默认速度，常规使用额度")
        speedTier() != null -> l10n("Faster responses may use more quota", "响应更快，可能消耗更多额度")
        else -> null
    }
}

internal fun ModelOption.activeSpeedLabel(values: ModelOptionValues): String? {
    val tier = descriptor(SERVICE_TIER_OPTION_ID) as? ModelOptionDescriptor.Select
    if (tier != null) {
        val current = resolvedOptionValue(tier, values)
        val choice = tier.selectableChoices.find { it.id == current && it.speedTier() != null }
        if (choice != null) return choice.pickerLabel(tier)
    }
    return if (fastMode?.let { resolvedOptionValue(it, values) } == true) l10n("Fast", "快速") else null
}

@Composable
internal fun ProviderOptionControl(
    model: ModelOption,
    descriptor: ModelOptionDescriptor,
    values: ModelOptionValues,
    threadSelection: Boolean,
    enabled: Boolean,
    onChange: (String, Any) -> Unit,
) {
    val title = descriptor.pickerLabel()
    val value = model.resolvedOptionValue(descriptor, values, threadSelection)
    val c = Tf.colors
    when (descriptor) {
        is ModelOptionDescriptor.Toggle -> {
            val checked = value == true
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("model-option-${descriptor.id}")
                    .focusRing().handPointer(enabled)
                    .toggleable(checked, enabled, Role.Switch) { onChange(descriptor.id, it) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = if (enabled) c.text else c.muted)
                    descriptor.description?.let { Text(it, style = TrefoilType.meta, color = c.muted) }
                }
                Switch(checked, null, enabled = enabled)
            }
        }
        is ModelOptionDescriptor.Select -> {
            val choices = remember(descriptor) { descriptor.selectableChoices }
            val controlled = LocalPromptOption.current?.takeIf { it.id == descriptor.id }
            val locked = controlled != null && controlled.removePrefix == null
            val selected = choices.firstOrNull { controlled == null && it.id == value }
            if (locked) Text(
                tr("Remove “ultrathink” from your prompt to change this option.", "提示词中的 ultrathink 正在控制思考强度，移除后可更改。"),
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = TrefoilType.meta, color = c.muted,
            )
            OptionMenu(
                id = descriptor.id, title = title, enabled = enabled && !locked,
                value = if (controlled != null) "Ultrathink" else selected?.pickerLabel(descriptor) ?: (value as? String) ?: tr("Default", "默认"),
                description = descriptor.description,
            ) { close ->
                choices.forEachIndexed { index, choice ->
                    val icon = when {
                        descriptor.isReasoning -> TfIcons.effort(effortBarCount(index, choices.size))
                        descriptor.id == SERVICE_TIER_OPTION_ID && choice.speedTier() != null -> TfIcons.Bolt
                        else -> null
                    }
                    OptionMenuChoice(
                        title, choice.pickerLabel(descriptor), choice.pickerDescription(descriptor),
                        selected == choice, enabled, icon,
                    ) {
                        close()
                        controlled?.removePrefix?.invoke()
                        onChange(descriptor.id, choice.id)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RuntimeOptionControl(model: ModelOption?, mode: RuntimeMode, enabled: Boolean, setMode: (RuntimeMode) -> Unit) {
    val title = tr("Runtime", "运行环境")
    OptionMenu("runtime", title, pickerRuntimeModeLabel(mode), enabled) { close ->
        allowedRuntimeModes(model).forEach { choice ->
            val reason = LocalModeRestrictions.current[choice]
            val description = if (reason == null) localizedRuntimeModeDesc(choice) else runtimeLimitLabel(reason)
            OptionMenuChoice(title, pickerRuntimeModeLabel(choice), description, mode == choice, enabled && reason == null, choice.icon) {
                close()
                setMode(choice)
            }
        }
    }
}

@Composable
private fun OptionMenu(
    id: String,
    title: String,
    value: String,
    enabled: Boolean,
    description: String? = null,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val c = Tf.colors
    var expanded by remember(id, enabled) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("model-option-$id")
                .focusRing().handPointer(enabled).clickable(enabled = enabled, role = Role.Button) { expanded = true }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = if (enabled) c.text else c.muted)
            Text(value, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = c.muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(TfIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.muted)
        }
        TfDropdownMenu(expanded, { expanded = false }, modifier = Modifier.width(284.dp)) {
            description?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = TrefoilType.meta, color = c.muted) }
            content { expanded = false }
        }
    }
}

@Composable
private fun OptionMenuChoice(
    title: String,
    label: String,
    description: String?,
    selected: Boolean,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing().handPointer(enabled)
            .selectable(selected, enabled, Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "$title $label" }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = if (selected) c.accent else c.muted)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = if (enabled) c.text else c.muted)
            description?.let { Text(it, style = TrefoilType.meta, color = c.muted) }
        }
        if (selected) Icon(TfIcons.Check, null, Modifier.size(18.dp), tint = c.accent)
    }
}
