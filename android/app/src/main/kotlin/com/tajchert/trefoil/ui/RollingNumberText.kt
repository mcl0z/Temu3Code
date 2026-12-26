package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * Apple `numericText`-style rolling digit counter for integers:
 * - Uses tabular figures (`tnum`) to eliminate horizontal jitter while digits roll.
 * - Keys each digit by place value from right to left so unchanged higher digits stay completely still
 *   (e.g. `18 -> 19` rolls only `8 -> 9`, while `9 -> 10` smoothly rolls in the newly added tens digit `1`
 *   in sync with `9 -> 0`).
 * - Rolls upward on increment and downward on decrement with a supple Apple-style spring, perspective scale,
 *   and clipped bounds. Respects [rememberAnimationsOff].
 */
@Composable
internal fun RollingNumberText(
    value: Int,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    contentDescription: String? = null,
) {
    RollingNumberText(
        value = value.toLong(),
        style = style,
        color = color,
        modifier = modifier,
        prefix = prefix,
        suffix = suffix,
        contentDescription = contentDescription,
    )
}

@Composable
internal fun RollingNumberText(
    value: Long,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    contentDescription: String? = null,
) {
    val resolvedColor = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val animationsOff = rememberAnimationsOff()
    val tabularStyle = remember(style) { style.copy(fontFeatureSettings = "tnum") }
    val textValue = value.toString()
    val fullAccessible = "$prefix$textValue$suffix"
    val semanticDesc = contentDescription ?: fullAccessible
    if (animationsOff) {
        Text(
            text = fullAccessible,
            modifier = if (contentDescription != null) {
                modifier.clearAndSetSemantics {
                    this.text = AnnotatedString(fullAccessible)
                    this.contentDescription = contentDescription
                }
            } else {
                modifier
            },
            style = tabularStyle,
            color = resolvedColor,
            maxLines = 1,
            softWrap = false,
        )
        return
    }
    val prevValueHolder = remember { longArrayOf(value) }
    val directionHolder = remember { booleanArrayOf(true) }
    val maxSeenDigitsHolder = remember { intArrayOf(textValue.length) }
    if (value != prevValueHolder[0]) {
        directionHolder[0] = value > prevValueHolder[0]
    }
    val increasing = directionHolder[0]
    val prevMaxDigits = maxSeenDigitsHolder[0]
    SideEffect {
        prevValueHolder[0] = value
        if (textValue.length > maxSeenDigitsHolder[0]) maxSeenDigitsHolder[0] = textValue.length
    }
    val latestIncreasing = rememberUpdatedState(increasing)
    Row(
        modifier = modifier
            .clipToBounds()
            .clearAndSetSemantics {
                this.text = AnnotatedString(fullAccessible)
                this.contentDescription = semanticDesc
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix.isNotEmpty()) {
            Text(
                text = prefix,
                style = tabularStyle,
                color = resolvedColor,
                maxLines = 1,
                softWrap = false,
            )
        }
        val len = textValue.length
        for (index in 0 until len) {
            val digitChar = textValue[index]
            val placeFromRight = len - 1 - index
            val isNewlyAddedPlace = placeFromRight >= prevMaxDigits
            key(placeFromRight) {
                RollingDigitSlot(
                    digitChar = digitChar,
                    placeFromRight = placeFromRight,
                    animateInitialMount = isNewlyAddedPlace,
                    increasingState = latestIncreasing,
                    style = tabularStyle,
                    color = resolvedColor,
                )
            }
        }
        if (suffix.isNotEmpty()) {
            Text(
                text = suffix,
                style = tabularStyle,
                color = resolvedColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

internal sealed interface RollingNumericToken {
    data class Static(val text: String) : RollingNumericToken
    data class Digits(val digits: String, val slotIndex: Int) : RollingNumericToken
}

/**
 * Splits a string into alternating static spans and numeric digit runs (`0-9`) so embedded counters,
 * percentages (`42%`), currency (`$12.45`), timers (`1m 24s`, `0:59`), token totals (`12.4k / 200k`),
 * and diff stats (`+48 −12`) can roll each digit independently while static text stays completely still.
 */
internal fun tokenizeRollingNumeric(text: String): List<RollingNumericToken> {
    if (text.isEmpty()) return emptyList()
    val tokens = ArrayList<RollingNumericToken>(6)
    var i = 0
    var slotIndex = 0
    val len = text.length
    while (i < len) {
        if (text[i] in '0'..'9') {
            val start = i
            while (i < len && text[i] in '0'..'9') i++
            tokens.add(RollingNumericToken.Digits(text.substring(start, i), slotIndex++))
        } else {
            val start = i
            while (i < len && text[i] !in '0'..'9') i++
            tokens.add(RollingNumericToken.Static(text.substring(start, i)))
        }
    }
    return tokens
}

/** Compares two non-empty ASCII digit strings numerically without overflowing [Long]. */
internal fun compareUnsignedDigitStrings(a: String, b: String): Int {
    val aStart = a.indexOfFirst { it != '0' }.let { if (it < 0) a.length - 1 else it }
    val bStart = b.indexOfFirst { it != '0' }.let { if (it < 0) b.length - 1 else it }
    val aLen = a.length - aStart
    val bLen = b.length - bStart
    if (aLen != bLen) return aLen.compareTo(bLen)
    for (offset in 0 until aLen) {
        val diff = a[aStart + offset] - b[bStart + offset]
        if (diff != 0) return diff
    }
    return 0
}

private class RollingNumericHistory {
    var prevSlotsByKey: Map<String, String> = emptyMap()
    var prevDirectionsByKey: Map<String, Boolean> = emptyMap()
    var maxSeenDigitsByKey: Map<String, Int> = emptyMap()
}

private fun extractTrailingSlotUnit(nextStaticText: String?): String? {
    if (nextStaticText.isNullOrEmpty()) return null
    val s = nextStaticText
    fun boundaryAfter(len: Int): Boolean =
        len >= s.length || !(s[len] in 'a'..'z' || s[len] in 'A'..'Z')
    return when {
        s.startsWith("ms") && boundaryAfter(2) -> "ms"
        s.startsWith("小时") -> "h"
        s.startsWith("时") -> "h"
        s.startsWith("分") -> "m"
        s.startsWith("秒") -> "s"
        s.startsWith("天") -> "d"
        s[0] == '%' -> "%"
        (s[0] == 'h' || s[0] == 'm' || s[0] == 's' || s[0] == 'd') && boundaryAfter(1) -> s[0].toString()
        else -> null
    }
}

/**
 * Anchors each numeric slot by its trailing unit (e.g. `h`, `m`, `s`, `%`) or right-to-left index
 * so prepending a higher unit (e.g. `59s -> 1m 00s`, `59m 59s -> 1h 0m 0s`) keeps the seconds slot
 * stably keyed while the newly added minute/hour slot slides in cleanly without reversing `59 -> 1`.
 */
internal fun resolveRollingSlotKeys(tokens: List<RollingNumericToken>): List<String> {
    val digitPositions = ArrayList<Int>(4)
    for (i in tokens.indices) {
        if (tokens[i] is RollingNumericToken.Digits) {
            digitPositions.add(i)
        }
    }
    val count = digitPositions.size
    if (count == 0) return emptyList()

    val units = arrayOfNulls<String>(count)
    val unitTotals = HashMap<String, Int>(4)
    for (slotIdx in 0 until count) {
        val nextToken = tokens.getOrNull(digitPositions[slotIdx] + 1) as? RollingNumericToken.Static
        val unit = extractTrailingSlotUnit(nextToken?.text)
        units[slotIdx] = unit
        if (unit != null) {
            unitTotals[unit] = (unitTotals[unit] ?: 0) + 1
        }
    }

    val unitFromRightSeen = HashMap<String, Int>(4)
    val keys = arrayOfNulls<String>(count)
    for (slotIdx in count - 1 downTo 0) {
        val idxFromRight = count - 1 - slotIdx
        val unit = units[slotIdx]
        keys[slotIdx] = if (unit != null) {
            val total = unitTotals[unit] ?: 1
            if (total == 1) {
                "slot-unit-$unit"
            } else {
                val occ = unitFromRightSeen[unit] ?: 0
                unitFromRightSeen[unit] = occ + 1
                "slot-unit-$unit-r$occ"
            }
        } else {
            "slot-r$idxFromRight"
        }
    }
    return List(count) { keys[it]!! }
}

/**
 * Determines whether each digit slot in [tokens] should roll upward (`true`) or downward (`false`).
 * When a higher-order slot carries/borrows across a decimal point, comma, colon, or time unit
 * (e.g. `0:59 -> 1:00`, `12.9k -> 13.0k`, `1,999 -> 2,000`, `1m 59s -> 2m 00s`), the trailing lower-order
 * slot inherits the carry direction so all changing digits roll in mechanical odometer unison.
 */
internal fun resolveRollingSlotDirections(
    tokens: List<RollingNumericToken>,
    prevSlots: List<String>,
    prevDirections: BooleanArray,
): BooleanArray {
    val digitTokens = tokens.filterIsInstance<RollingNumericToken.Digits>()
    val count = digitTokens.size
    val directions = BooleanArray(count) { idx -> prevDirections.getOrElse(idx) { true } }
    if (prevSlots.isEmpty()) return directions

    // Map each slotIndex to the separator immediately preceding it in the token list.
    val precedingSeparator = arrayOfNulls<String>(count)
    for (i in tokens.indices) {
        val token = tokens[i]
        if (token is RollingNumericToken.Digits && i > 0) {
            val prev = tokens[i - 1]
            if (prev is RollingNumericToken.Static) {
                precedingSeparator[token.slotIndex] = prev.text
            }
        }
    }

    val changedDirection = arrayOfNulls<Boolean>(count)
    for (i in 0 until count) {
        val curr = digitTokens[i].digits
        val prev = prevSlots.getOrNull(i)
        if (prev != null && prev != curr) {
            val cmp = compareUnsignedDigitStrings(curr, prev)
            val naturalDir = cmp >= 0
            val sep = precedingSeparator[i]
            val linkedToPrevious = i > 0 && isCarrySeparator(sep)
            val carryDir = if (linkedToPrevious) changedDirection[i - 1] else null
            val resolved = carryDir ?: naturalDir
            directions[i] = resolved
            changedDirection[i] = resolved
        } else if (prev == null) {
            val sep = precedingSeparator[i]
            val linkedToPrevious = i > 0 && isCarrySeparator(sep)
            directions[i] = if (linkedToPrevious) (changedDirection[i - 1] ?: directions[i - 1]) else true
        }
    }
    return directions
}

private fun resolveRollingSlotDirectionsByKey(
    tokens: List<RollingNumericToken>,
    slotKeys: List<String>,
    prevSlotsByKey: Map<String, String>,
    prevDirectionsByKey: Map<String, Boolean>,
): BooleanArray {
    val digitTokens = tokens.filterIsInstance<RollingNumericToken.Digits>()
    val count = digitTokens.size
    val directions = BooleanArray(count) { idx -> prevDirectionsByKey[slotKeys[idx]] ?: true }
    if (prevSlotsByKey.isEmpty()) return directions

    val precedingSeparator = arrayOfNulls<String>(count)
    for (i in tokens.indices) {
        val token = tokens[i]
        if (token is RollingNumericToken.Digits && i > 0) {
            val prev = tokens[i - 1]
            if (prev is RollingNumericToken.Static) {
                precedingSeparator[token.slotIndex] = prev.text
            }
        }
    }

    val changedDirection = arrayOfNulls<Boolean>(count)
    for (i in 0 until count) {
        val key = slotKeys[i]
        val curr = digitTokens[i].digits
        val prev = prevSlotsByKey[key]
        val sep = precedingSeparator[i]
        val linkedToPrevious = i > 0 && isCarrySeparator(sep)
        if (prev != null && prev != curr) {
            val cmp = compareUnsignedDigitStrings(curr, prev)
            val naturalDir = cmp >= 0
            val carryDir = if (linkedToPrevious) changedDirection[i - 1] else null
            val resolved = carryDir ?: naturalDir
            directions[i] = resolved
            changedDirection[i] = resolved
        } else if (prev == null) {
            // A newly prepended higher-order unit (e.g. `1m` appearing before `00s`) rolls upward
            // and propagates carry direction so `59s -> 00s` rolls forward instead of backward.
            val resolved = if (linkedToPrevious) (changedDirection[i - 1] ?: directions[i - 1]) else true
            directions[i] = resolved
            changedDirection[i] = resolved
        }
    }
    return directions
}

private fun isCarrySeparator(sep: String?): Boolean {
    if (sep == null) return false
    return sep == "." || sep == "," || sep == ":" ||
        sep == "m " || sep == "h " || sep == "d " ||
        sep == "分 " || sep == "小时 " || sep == "天 " ||
        sep == "分" || sep == "时" || sep == "天"
}

/**
 * Drop-in Apple `numericText`-style rolling text for any single-line string containing changing numbers:
 * percentages (`42%`), currency (`$12.45`), token counts (`12.4k / 200k`), timers (`1m 24s`, `0:59`),
 * diff stats (`+48`), badges (`99+`), and mixed status counters (`3 running · 12s`).
 *
 * Static text segments stay completely stationary while only the changing digits roll vertically in place.
 * Falls back to a single [Text] with zero extra overhead when [text] contains no digits or when
 * [rememberAnimationsOff] is enabled.
 */
@Composable
internal fun RollingNumericText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    allowTrailingEllipsis: Boolean = false,
    contentDescription: String? = null,
) {
    val resolvedColor = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val animationsOff = rememberAnimationsOff()
    val tabularStyle = remember(style) { style.copy(fontFeatureSettings = "tnum") }
    val tokens = remember(text) { tokenizeRollingNumeric(text) }
    val hasDigits = remember(tokens) { tokens.any { it is RollingNumericToken.Digits } }
    val semanticDesc = contentDescription ?: text
    if (animationsOff || !hasDigits) {
        Text(
            text = text,
            modifier = if (contentDescription != null) {
                modifier.clearAndSetSemantics {
                    this.text = AnnotatedString(text)
                    this.contentDescription = contentDescription
                }
            } else {
                modifier
            },
            style = tabularStyle,
            color = resolvedColor,
            maxLines = 1,
            softWrap = false,
            overflow = overflow,
        )
        return
    }

    val history = remember { RollingNumericHistory() }
    val slotKeys = remember(tokens) { resolveRollingSlotKeys(tokens) }
    val currentDigitSlots = remember(tokens) {
        tokens.filterIsInstance<RollingNumericToken.Digits>().map { it.digits }
    }
    val hadPreviousRender = remember(tokens) { history.prevSlotsByKey.isNotEmpty() }
    val directions = remember(tokens) {
        resolveRollingSlotDirectionsByKey(tokens, slotKeys, history.prevSlotsByKey, history.prevDirectionsByKey)
    }
    val prevMaxDigitsSnapshot = remember(tokens) { history.maxSeenDigitsByKey }

    SideEffect {
        val nextPrevSlots = HashMap<String, String>(currentDigitSlots.size)
        val nextPrevDirs = HashMap<String, Boolean>(currentDigitSlots.size)
        val nextMaxDigits = HashMap<String, Int>(currentDigitSlots.size)
        for (idx in currentDigitSlots.indices) {
            val k = slotKeys[idx]
            val currLen = currentDigitSlots[idx].length
            nextPrevSlots[k] = currentDigitSlots[idx]
            nextPrevDirs[k] = directions[idx]
            val prevMax = history.maxSeenDigitsByKey[k] ?: currLen
            nextMaxDigits[k] = maxOf(prevMax, currLen)
        }
        history.prevSlotsByKey = nextPrevSlots
        history.prevDirectionsByKey = nextPrevDirs
        history.maxSeenDigitsByKey = nextMaxDigits
    }

    val lastTokenIndex = tokens.lastIndex
    Row(
        modifier = modifier
            .clipToBounds()
            .clearAndSetSemantics {
                this.text = AnnotatedString(text)
                this.contentDescription = semanticDesc
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tokenIndex in tokens.indices) {
            when (val token = tokens[tokenIndex]) {
                is RollingNumericToken.Static -> {
                    val isTrailing = allowTrailingEllipsis && tokenIndex == lastTokenIndex
                    Text(
                        text = token.text,
                        modifier = if (isTrailing) Modifier.weight(1f, fill = false) else Modifier,
                        style = tabularStyle,
                        color = resolvedColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (isTrailing) overflow else TextOverflow.Clip,
                    )
                }

                is RollingNumericToken.Digits -> {
                    val slotIdx = token.slotIndex
                    val slotKey = slotKeys[slotIdx]
                    val slotIncreasing = rememberUpdatedState(directions.getOrElse(slotIdx) { true })
                    val prevMaxDigits = prevMaxDigitsSnapshot[slotKey] ?: if (hadPreviousRender) 0 else token.digits.length
                    val digits = token.digits
                    val len = digits.length
                    key(slotKey) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            for (i in 0 until len) {
                                val digitChar = digits[i]
                                val placeFromRight = len - 1 - i
                                val isNewlyAddedPlace = placeFromRight >= prevMaxDigits
                                key(placeFromRight) {
                                    RollingDigitSlot(
                                        digitChar = digitChar,
                                        placeFromRight = placeFromRight,
                                        animateInitialMount = isNewlyAddedPlace,
                                        increasingState = slotIncreasing,
                                        style = tabularStyle,
                                        color = resolvedColor,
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

private class LazyDigitTransitionHolder(val initialChar: Char) {
    var transitionState: MutableTransitionState<Char>? = null
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun RollingDigitSlot(
    digitChar: Char,
    placeFromRight: Int,
    animateInitialMount: Boolean,
    increasingState: State<Boolean>,
    style: TextStyle,
    color: Color,
) {
    // When a carry adds a new higher place (e.g. `9 -> 10`), roll the new digit in smoothly instead of popping.
    // Normal initial mounts skip Animatable allocation, LaunchedEffect startup, and resident identity graphicsLayer.
    val shouldAnimateMount = remember { animateInitialMount }
    val mountProgress: Animatable<Float, AnimationVector1D>? = remember {
        if (shouldAnimateMount) Animatable(0f) else null
    }
    val mountRollUp = remember { if (shouldAnimateMount) increasingState.value else true }
    var mountDone by remember { mutableStateOf(!shouldAnimateMount) }
    if (mountProgress != null) {
        LaunchedEffect(mountProgress) {
            try {
                if (mountProgress.value < 1f) {
                    mountProgress.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 240f))
                }
            } finally {
                mountDone = true
            }
        }
    }
    val mountModifier = if (!mountDone && mountProgress != null) {
        Modifier.graphicsLayer {
            val p = mountProgress.value
            if (p < 1f) {
                val sign = if (mountRollUp) 1f else -1f
                translationY = (1f - p) * size.height * 1.05f * sign
                alpha = p.coerceIn(0f, 1f)
                val s = 0.76f + 0.24f * p
                scaleX = s
                scaleY = s
            }
        }
    } else {
        Modifier
    }

    // Lazily upgrade from a single-layer Text to Transition + AnimatedContent only when this digit actually changes.
    val holder = remember { LazyDigitTransitionHolder(digitChar) }
    val activeTransitionState = if (holder.transitionState != null || digitChar != holder.initialChar) {
        (holder.transitionState ?: MutableTransitionState(holder.initialChar).also { holder.transitionState = it }).also {
            it.targetState = digitChar
        }
    } else {
        null
    }

    if (activeTransitionState == null) {
        Text(
            text = digitChar.toString(),
            modifier = mountModifier,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    } else {
        val transition = rememberTransition(activeTransitionState, label = "rolling-digit-$placeFromRight")
        transition.AnimatedContent(
            modifier = mountModifier,
            transitionSpec = {
                val moveSpec = spring<IntOffset>(dampingRatio = 0.82f, stiffness = 240f)
                val scaleSpec = spring<Float>(dampingRatio = 0.84f, stiffness = 280f)
                val enterFade = tween<Float>(durationMillis = 220)
                val exitFade = tween<Float>(durationMillis = 150)
                val transform = if (increasingState.value) {
                    (slideInVertically(moveSpec) { (it * 1.05f).roundToInt() } +
                        fadeIn(enterFade) +
                        scaleIn(scaleSpec, initialScale = 0.76f)) togetherWith
                        (slideOutVertically(moveSpec) { -(it * 1.05f).roundToInt() } +
                            fadeOut(exitFade) +
                            scaleOut(scaleSpec, targetScale = 0.76f))
                } else {
                    (slideInVertically(moveSpec) { -(it * 1.05f).roundToInt() } +
                        fadeIn(enterFade) +
                        scaleIn(scaleSpec, initialScale = 0.76f)) togetherWith
                        (slideOutVertically(moveSpec) { (it * 1.05f).roundToInt() } +
                            fadeOut(exitFade) +
                            scaleOut(scaleSpec, targetScale = 0.76f))
                }
                transform using null
            },
        ) { ch ->
            Text(
                text = ch.toString(),
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
