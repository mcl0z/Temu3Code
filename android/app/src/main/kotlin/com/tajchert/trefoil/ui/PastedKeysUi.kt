/* The pasted key offer adapted from T3 Code mobile `useSecurePastedKeys` and `SecretRequestCard` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.PastedKeysController
import com.tajchert.trefoil.PastedKeysState
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.PastedKeyOffer
import com.tajchert.trefoil.core.model.PastedKeyStatus
import com.tajchert.trefoil.core.model.ThreadTarget
import com.tajchert.trefoil.pastedKeysBlockedReason
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/**
 * Pasted keys as the composer of [target] sees them. Without [canStore] a paste stays plain text, and an [offer] already open
 * cannot be saved and shows [blockedReason]. The callbacks act on [target]; [onTake] says whether it was still the open offer.
 */
@Immutable
class PastedKeysUi(
    val canStore: Boolean = false,
    val blockedReason: String? = null,
    val offer: PastedKeyOffer? = null,
    val target: ThreadTarget? = null,
    val onOffer: (PastedKeyOffer) -> Unit = {},
    val onSave: () -> Unit = {},
    val onTake: (PastedKeyOffer) -> Boolean = { false },
) {
    /** For the conversation showing [threadId]: nothing when this belongs elsewhere, and nothing is stored until its rows are [fresh]. */
    internal fun forConversation(environmentId: String?, threadId: String?, fresh: Boolean): PastedKeysUi = when {
        target != null && (target.environmentId != environmentId || target.threadId != threadId) -> PastedKeysUi()
        fresh || !canStore -> this
        else -> PastedKeysUi(
            blockedReason = l10n("Catching up with this thread…", "正在同步此对话…"),
            offer = offer,
            target = target,
            onTake = onTake,
        )
    }
}

val LocalPastedKeys = staticCompositionLocalOf { PastedKeysUi() }

/** Adapts Wave 1's [PastedKeysController] and [PastedKeysState] into a [PastedKeysUi] bound to [client]'s selected thread. */
internal fun pastedKeysUi(
    state: PastedKeysState,
    client: ClientState,
    controller: PastedKeysController,
): PastedKeysUi {
    val environmentId = client.environment?.id ?: return PastedKeysUi(blockedReason = pastedKeysBlockedReason(client))
    val threadId = client.selectedThreadId ?: return PastedKeysUi(blockedReason = pastedKeysBlockedReason(client))
    val blocked = pastedKeysBlockedReason(client)
    val offer = state.offers[environmentId]?.get(threadId)
    return PastedKeysUi(
        canStore = blocked == null,
        blockedReason = blocked,
        offer = offer,
        target = ThreadTarget(environmentId, threadId),
        onOffer = { controller.offer(environmentId, threadId, it) },
        onSave = { controller.save(environmentId, threadId) },
        onTake = { controller.take(environmentId, threadId, it) },
    )
}

/**
 * Above the composer after a paste with keys in it: save them privately, keep the paste as text, or drop them.
 * Shows key names only, never a raw secret value.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PastedKeyBanner(
    offer: PastedKeyOffer,
    ui: PastedKeysUi,
    onSave: () -> Unit,
    onKeepText: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val one = offer.secrets.size == 1
    val names = offer.secrets.joinToString(", ") { it.name }
    val status = offer.status
    val saving = status == PastedKeyStatus.Saving || status == PastedKeyStatus.Saved
    val cardShape = RoundedCornerShape(16.dp)
    val containerColor = c.s2.copy(alpha = if (c.hasBackdrop) 0.88f else 1f)
    val borderColor = when {
        status is PastedKeyStatus.Failed -> c.red.copy(alpha = 0.45f)
        status == PastedKeyStatus.Unknown -> c.amber.copy(alpha = 0.45f)
        else -> c.line.copy(alpha = 0.7f)
    }

    val sizeModifier = if (animationsOff) {
        Modifier
    } else {
        Modifier.animateContentSize(animationSpec = TfMotion.ComposerStageSizeSpring)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(sizeModifier)
            .testTag("pasted-key-card"),
        shape = cardShape,
        color = containerColor,
        contentColor = c.text,
        border = BorderStroke(0.5.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (saving) TfIcons.Lock else TfIcons.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = c.accent,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = if (one) {
                            tr("Save this key privately?", "是否私密保存此密钥？")
                        } else {
                            tr("Save these keys privately?", "是否私密保存这些密钥？")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (one) {
                            tr(
                                "$names looks like an API key. Save it to a private file and the chat shows only its name. The agent's commands can read it for 24 hours.",
                                "$names 看起来像是 API 密钥。私密保存后对话中仅显示名称，代理命令可在 24 小时内读取该私密文件。",
                            )
                        } else {
                            tr(
                                "$names look like API keys. Save them to private files and the chat shows only their names. The agent's commands can read them for 24 hours.",
                                "$names 看起来像是 API 密钥。私密保存后对话中仅显示名称，代理命令可在 24 小时内读取这些私密文件。",
                            )
                        },
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = TrefoilType.meta.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                        color = c.muted,
                    )
                }
            }

            AnimatedContent(
                targetState = status,
                transitionSpec = {
                    if (animationsOff) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(TfMotion.EffectsFastSpring) togetherWith fadeOut(TfMotion.EffectsFastSpring))
                            .using(SizeTransform(clip = false) { _, _ -> TfMotion.ComposerStageSizeSpring })
                    }
                },
                label = "pasted-key-status",
            ) { currentStatus ->
                if (currentStatus == PastedKeyStatus.Saving || currentStatus == PastedKeyStatus.Saved) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp, top = 2.dp, bottom = 2.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Md3MorphingLoadingIndicator(
                            size = 16.dp,
                            color = c.accent,
                            animated = !animationsOff,
                        )
                        Text(
                            text = if (currentStatus == PastedKeyStatus.Saved) {
                                tr("Saved privately…", "已私密保存…")
                            } else {
                                tr("Saving…", "正在保存…")
                            },
                            style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                            color = c.muted,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (currentStatus is PastedKeyStatus.Failed) {
                            Text(
                                text = currentStatus.message,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                                color = c.red,
                            )
                        }
                        if (currentStatus == PastedKeyStatus.Unknown) {
                            Text(
                                text = if (one) {
                                    tr(
                                        "T3 may not have saved the key. Save again, paste as text, or remove.",
                                        "T3 可能未能保存此密钥。请重新保存、作为纯文本粘贴或移除。",
                                    )
                                } else {
                                    tr(
                                        "T3 may not have saved every key. Save again, paste as text, or remove.",
                                        "T3 可能未能保存全部密钥。请重新保存、作为纯文本粘贴或移除。",
                                    )
                                },
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                                color = c.amber,
                            )
                        }
                        if (!ui.canStore) {
                            ui.blockedReason?.let { reason ->
                                Text(
                                    text = reason,
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val pillShape = RoundedCornerShape(12.dp)
                            Button(
                                onClick = onSave,
                                enabled = ui.canStore,
                                shape = pillShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.accent,
                                    contentColor = c.onAccent,
                                    disabledContainerColor = c.s3,
                                    disabledContentColor = c.muted,
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .tactileSpringPress(enabled = ui.canStore, pressedScale = 0.96f)
                                    .focusRing(pillShape)
                                    .handPointer(ui.canStore),
                            ) {
                                Icon(
                                    imageVector = TfIcons.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = tr("Save privately", "私密保存"),
                                    modifier = Modifier.padding(start = 6.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                )
                            }
                            Surface(
                                onClick = onKeepText,
                                shape = pillShape,
                                color = c.s1.copy(alpha = if (c.hasBackdrop) 0.72f else 1f),
                                contentColor = c.text,
                                border = BorderStroke(0.5.dp, c.line.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .tactileSpringPress(pressedScale = 0.96f)
                                    .focusRing(pillShape)
                                    .handPointer(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 34.dp)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = tr("Paste as text", "作为纯文本粘贴"),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                    )
                                }
                            }
                            Surface(
                                onClick = onRemove,
                                shape = pillShape,
                                color = c.s1.copy(alpha = if (c.hasBackdrop) 0.45f else 0.7f),
                                contentColor = c.muted,
                                modifier = Modifier
                                    .tactileSpringPress(pressedScale = 0.95f)
                                    .focusRing(pillShape)
                                    .handPointer(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 34.dp)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = TfIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = tr("Remove", "移除"),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Alias matching upstream's `PastedKeyCard` naming, delegating to [PastedKeyBanner]. */
@Composable
internal fun PastedKeyCard(
    offer: PastedKeyOffer,
    ui: PastedKeysUi,
    onSave: () -> Unit,
    onKeepText: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) = PastedKeyBanner(offer = offer, ui = ui, onSave = onSave, onKeepText = onKeepText, onRemove = onRemove, modifier = modifier)
