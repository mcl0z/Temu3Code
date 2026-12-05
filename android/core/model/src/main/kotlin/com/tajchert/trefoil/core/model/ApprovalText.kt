/* Approval text safety adapted from T3 Code (MIT): packages/client-runtime/src/state/threadRequests.ts
 * (approvalTextParts, APPROVAL_TEXT_LIMIT) and apps/mobile/src/features/threads/PendingApprovalCard.tsx.
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.model

/** One run of an approval's text. [named] parts hold the name of characters a screen would not draw (`U+202E`, `\r`). */
data class ApprovalTextPart(val text: String, val named: Boolean = false)

/**
 * How much of an approval's text a card shows: [length] UTF-16 units at most (its beginning and its end together),
 * [namedRuns] runs of named characters at most in the beginning, [tailLength] units of the end when the text is cut, and
 * [tailNamedRuns] runs of named characters at most in the end.
 */
data class ApprovalTextLimit(val length: Int, val namedRuns: Int, val tailLength: Int, val tailNamedRuns: Int)

/** T3 `APPROVAL_TEXT_LIMIT`: 100,000 units (head + 4,000-unit tail), 2,000 named runs in the head and 200 in the tail. */
val APPROVAL_TEXT_LIMIT = ApprovalTextLimit(length = 100_000, namedRuns = 2_000, tailLength = 4_000, tailNamedRuns = 200)

/**
 * [parts] is the text, or its shown beginning when it is cut; [tail] the shown end of a cut text (empty when not cut).
 * [shownLength] is the UTF-16 units [parts] covers, [hiddenLength] the units between beginning and end that no part
 * covers (0 when not cut), [length] the whole text.
 */
data class ApprovalTextScan(val parts: List<ApprovalTextPart>, val tail: List<ApprovalTextPart>, val shownLength: Int, val hiddenLength: Int, val length: Int)

private const val JOINER = 0x200D
private const val TEXT_SELECTOR = 0xFE0E
private const val EMOJI_SELECTOR = 0xFE0F
private const val KEYCAP = 0x20E3

/** Unicode `Default_Ignorable_Code_Point` (flattened start/end pairs). Format characters (`Cf`) are matched by type. */
private val DEFAULT_IGNORABLE = intArrayOf(
    0x00AD, 0x00AD, 0x034F, 0x034F, 0x061C, 0x061C, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x180B, 0x180F, 0x200B, 0x200F,
    0x202A, 0x202E, 0x2060, 0x206F, 0x3164, 0x3164, 0xFE00, 0xFE0F, 0xFEFF, 0xFEFF, 0xFFA0, 0xFFA0, 0xFFF0, 0xFFF8,
    0x1BCA0, 0x1BCA3, 0x1D173, 0x1D17A, 0xE0000, 0xE0FFF,
)

/**
 * Unicode `Emoji` and `Extended_Pictographic` together (not skin tones, digits, `#`, `*` or regional indicators),
 * Unicode 15 plus the 16 additions. A table instead of `Character.isEmoji`, which Android below API 35 does not have;
 * a character newer than the table is a plain drawn one, so a joiner beside it is named, which fails safe.
 */
private val PICTURES = intArrayOf(
    0xA9, 0xA9, 0xAE, 0xAE, 0x203C, 0x203C, 0x2049, 0x2049, 0x2122, 0x2122, 0x2139, 0x2139, 0x2194, 0x2199, 0x21A9, 0x21AA,
    0x231A, 0x231B, 0x2328, 0x2328, 0x23CF, 0x23CF, 0x23E9, 0x23F3, 0x23F8, 0x23FA, 0x24C2, 0x24C2, 0x25AA, 0x25AB,
    0x25B6, 0x25B6, 0x25C0, 0x25C0, 0x25FB, 0x25FE, 0x2600, 0x2604, 0x260E, 0x260E, 0x2611, 0x2611, 0x2614, 0x2615,
    0x2618, 0x2618, 0x261D, 0x261D, 0x2620, 0x2620, 0x2622, 0x2623, 0x2626, 0x2626, 0x262A, 0x262A, 0x262E, 0x262F,
    0x2638, 0x263A, 0x2640, 0x2640, 0x2642, 0x2642, 0x2648, 0x2653, 0x265F, 0x2660, 0x2663, 0x2663, 0x2665, 0x2666,
    0x2668, 0x2668, 0x267B, 0x267B, 0x267E, 0x267F, 0x2692, 0x2697, 0x2699, 0x2699, 0x269B, 0x269C, 0x26A0, 0x26A1,
    0x26A7, 0x26A7, 0x26AA, 0x26AB, 0x26B0, 0x26B1, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26C8, 0x26C8, 0x26CE, 0x26CF,
    0x26D1, 0x26D1, 0x26D3, 0x26D4, 0x26E9, 0x26EA, 0x26F0, 0x26F5, 0x26F7, 0x26FA, 0x26FD, 0x26FD, 0x2702, 0x2702,
    0x2705, 0x2705, 0x2708, 0x270D, 0x270F, 0x270F, 0x2712, 0x2712, 0x2714, 0x2714, 0x2716, 0x2716, 0x271D, 0x271D,
    0x2721, 0x2721, 0x2728, 0x2728, 0x2733, 0x2734, 0x2744, 0x2744, 0x2747, 0x2747, 0x274C, 0x274C, 0x274E, 0x274E,
    0x2753, 0x2755, 0x2757, 0x2757, 0x2763, 0x2764, 0x2795, 0x2797, 0x27A1, 0x27A1, 0x27B0, 0x27B0, 0x27BF, 0x27BF,
    0x2934, 0x2935, 0x2B05, 0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B50, 0x2B55, 0x2B55, 0x3030, 0x3030, 0x303D, 0x303D,
    0x3297, 0x3297, 0x3299, 0x3299, 0x1F004, 0x1F004, 0x1F0CF, 0x1F0CF, 0x1F170, 0x1F171, 0x1F17E, 0x1F17F, 0x1F18E, 0x1F18E,
    0x1F191, 0x1F19A, 0x1F201, 0x1F202, 0x1F21A, 0x1F21A, 0x1F22F, 0x1F22F, 0x1F232, 0x1F23A, 0x1F250, 0x1F251,
    0x1F300, 0x1F321, 0x1F324, 0x1F393, 0x1F396, 0x1F397, 0x1F399, 0x1F39B, 0x1F39E, 0x1F3F0, 0x1F3F3, 0x1F3F5,
    0x1F3F7, 0x1F3FA, 0x1F400, 0x1F4FD, 0x1F4FF, 0x1F53D, 0x1F549, 0x1F54E, 0x1F550, 0x1F567, 0x1F56F, 0x1F570,
    0x1F573, 0x1F57A, 0x1F587, 0x1F587, 0x1F58A, 0x1F58D, 0x1F590, 0x1F590, 0x1F595, 0x1F596, 0x1F5A4, 0x1F5A5,
    0x1F5A8, 0x1F5A8, 0x1F5B1, 0x1F5B2, 0x1F5BC, 0x1F5BC, 0x1F5C2, 0x1F5C4, 0x1F5D1, 0x1F5D3, 0x1F5DC, 0x1F5DE,
    0x1F5E1, 0x1F5E1, 0x1F5E3, 0x1F5E3, 0x1F5E8, 0x1F5E8, 0x1F5EF, 0x1F5EF, 0x1F5F3, 0x1F5F3, 0x1F5FA, 0x1F64F,
    0x1F680, 0x1F6C5, 0x1F6CB, 0x1F6D2, 0x1F6D5, 0x1F6D7, 0x1F6DC, 0x1F6E5, 0x1F6E9, 0x1F6E9, 0x1F6EB, 0x1F6EC,
    0x1F6F0, 0x1F6F0, 0x1F6F3, 0x1F6FC, 0x1F7E0, 0x1F7EB, 0x1F7F0, 0x1F7F0, 0x1F90C, 0x1F93A, 0x1F93C, 0x1F945,
    0x1F947, 0x1F9FF, 0x1FA70, 0x1FA7C, 0x1FA80, 0x1FA89, 0x1FA8F, 0x1FA8F, 0x1FA90, 0x1FABD, 0x1FABE, 0x1FABE,
    0x1FABF, 0x1FAC6, 0x1FACE, 0x1FADC, 0x1FADF, 0x1FADF, 0x1FAE0, 0x1FAE9, 0x1FAF0, 0x1FAF8,
)

/** Unicode `Emoji_Modifier_Base`: the emoji a skin tone may follow. */
private val SKIN_TONE_BASES = intArrayOf(
    0x261D, 0x261D, 0x26F9, 0x26F9, 0x270A, 0x270D, 0x1F385, 0x1F385, 0x1F3C2, 0x1F3C4, 0x1F3C7, 0x1F3C7, 0x1F3CA, 0x1F3CC,
    0x1F442, 0x1F443, 0x1F446, 0x1F450, 0x1F466, 0x1F478, 0x1F47C, 0x1F47C, 0x1F481, 0x1F483, 0x1F485, 0x1F487,
    0x1F48F, 0x1F48F, 0x1F491, 0x1F491, 0x1F4AA, 0x1F4AA, 0x1F574, 0x1F575, 0x1F57A, 0x1F57A, 0x1F590, 0x1F590,
    0x1F595, 0x1F596, 0x1F645, 0x1F647, 0x1F64B, 0x1F64F, 0x1F6A3, 0x1F6A3, 0x1F6B4, 0x1F6B6, 0x1F6C0, 0x1F6C0,
    0x1F6CC, 0x1F6CC, 0x1F90C, 0x1F90C, 0x1F90F, 0x1F90F, 0x1F918, 0x1F91F, 0x1F926, 0x1F926, 0x1F930, 0x1F939,
    0x1F93C, 0x1F93E, 0x1F977, 0x1F977, 0x1F9B5, 0x1F9B6, 0x1F9B8, 0x1F9B9, 0x1F9BB, 0x1F9BB, 0x1F9CD, 0x1F9CF,
    0x1F9D1, 0x1F9DD, 0x1FAC3, 0x1FAC5, 0x1FAF0, 0x1FAF8,
)

private fun inRanges(ranges: IntArray, codePoint: Int): Boolean {
    var low = 0
    var high = ranges.size / 2 - 1
    while (low <= high) {
        val mid = (low + high) ushr 1
        when {
            codePoint < ranges[2 * mid] -> high = mid - 1
            codePoint > ranges[2 * mid + 1] -> low = mid + 1
            else -> return true
        }
    }
    return false
}

private fun isSkinTone(codePoint: Int) = codePoint in 0x1F3FB..0x1F3FF

/** An emoji that is not a skin tone, which only colours the emoji before it. */
private fun isPicture(codePoint: Int) = codePoint >= 0 && !isSkinTone(codePoint) && inRanges(PICTURES, codePoint)

/** A digit, `#` or `*`. */
private fun isKeycapBase(codePoint: Int) = codePoint in 0x30..0x39 || codePoint == 0x23 || codePoint == 0x2A

/**
 * Control, format, separator and ignorable characters draw as nothing or as a blank box, and some reorder the text beside
 * them. A line feed and a tab draw as themselves and are not in the set.
 */
private fun isUndrawn(codePoint: Int): Boolean = when {
    codePoint in 0..8 || codePoint in 0x0B..0x1F || codePoint in 0x7F..0x9F -> true
    else -> when (Character.getType(codePoint).toByte()) {
        Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.FORMAT -> true
        else -> codePoint >= 0xAD && inRanges(DEFAULT_IGNORABLE, codePoint)
    }
}

private fun nameOf(codePoint: Int): String = when (codePoint) {
    0x0D -> "\\r"
    0x08 -> "\\b"
    0x1B -> "\\e"
    else -> "U+" + codePoint.toString(16).uppercase().padStart(4, '0')
}

/** The code point that ends at [end], or -1 at the start of the text. */
private fun codePointBefore(text: String, end: Int): Int {
    if (end <= 0) return -1
    val unit = text[end - 1]
    if (unit.isLowSurrogate() && end >= 2 && text[end - 2].isHighSurrogate()) return text.codePointAt(end - 2)
    return unit.code
}

/**
 * Whether the undrawn character at [index] is part of an emoji: a joiner directly between two emoji, or a presentation
 * selector directly after an emoji or in a keycap. It reads at most two code points before the character and one after it.
 */
private fun isInsideEmoji(text: String, index: Int, codePoint: Int): Boolean {
    if (codePoint != JOINER && codePoint != EMOJI_SELECTOR && codePoint != TEXT_SELECTOR) return false
    val before = codePointBefore(text, index)
    val after = if (index + 1 < text.length) text.codePointAt(index + 1) else -1
    if (codePoint != JOINER) return isPicture(before) || (codePoint == EMOJI_SELECTOR && isKeycapBase(before) && after == KEYCAP)
    if (!isPicture(after)) return false
    if (isPicture(before)) return true
    // The emoji before the joiner may end in its emoji selector or its skin tone.
    val base = codePointBefore(text, index - if (before > 0xFFFF) 2 else 1)
    if (before == EMOJI_SELECTOR) return isPicture(base)
    return isSkinTone(before) && base >= 0 && inRanges(SKIN_TONE_BASES, base)
}

/** Whether [index] is between the two halves of one code point. */
private fun splitsCodePoint(text: String, index: Int) =
    index > 0 && index < text.length && text[index].isLowSurrogate() && text[index - 1].isHighSurrogate()

private class Scanned(val parts: List<ApprovalTextPart>, val starts: List<Int>, val stop: Int)

/**
 * [shown] in parts, each character a screen would not draw replaced by its name, up to [namedRuns] runs. `starts[i]` is
 * where part `i` begins in [shown] and `stop` where the parts end. One pass: the work per character does not depend on
 * what surrounds it.
 */
private fun scanApprovalText(shown: String, namedRuns: Int): Scanned {
    val parts = ArrayList<ApprovalTextPart>()
    val starts = ArrayList<Int>()
    var stop = shown.length
    var end = 0
    val names = StringBuilder()
    var namesStart = 0
    var runs = 0
    var index = 0
    while (index < shown.length) {
        val codePoint = shown.codePointAt(index)
        val width = Character.charCount(codePoint)
        val at = index
        index += width
        if (!isUndrawn(codePoint) || isInsideEmoji(shown, at, codePoint)) continue
        if (at > end || names.isEmpty()) {
            if (runs == namedRuns) {
                stop = at
                break
            }
            if (names.isNotEmpty()) {
                parts += ApprovalTextPart(names.toString(), named = true)
                starts += namesStart
            }
            if (at > end) {
                parts += ApprovalTextPart(shown.substring(end, at))
                starts += end
            }
            names.setLength(0)
            namesStart = at
            runs += 1
        }
        names.append(nameOf(codePoint))
        end = at + width
    }
    if (names.isNotEmpty()) {
        parts += ApprovalTextPart(names.toString(), named = true)
        starts += namesStart
    }
    if (end < stop) {
        parts += ApprovalTextPart(shown.substring(end, stop))
        starts += end
    }
    return Scanned(parts, starts, stop)
}

/**
 * Approval text in parts, each character a screen would not draw replaced by its name. Text that passes [limit] is cut in
 * the middle: `parts` is its beginning and `tail` its end, so what the text ends with is always shown. Only the shown text
 * is read, in one pass, and a cut never falls inside a code point.
 */
fun approvalTextParts(text: String, limit: ApprovalTextLimit = APPROVAL_TEXT_LIMIT): ApprovalTextScan {
    val length = text.length
    val tailLength = maxOf(0, minOf(limit.tailLength, limit.length))
    var headEnd = if (length > limit.length) maxOf(0, limit.length - tailLength) else length
    if (splitsCodePoint(text, headEnd)) headEnd -= 1
    val head = scanApprovalText(if (headEnd < length) text.substring(0, headEnd) else text, limit.namedRuns)
    if (head.stop == length) return ApprovalTextScan(head.parts, emptyList(), length, 0, length)

    var tailStart = maxOf(head.stop, length - tailLength)
    if (splitsCodePoint(text, tailStart)) tailStart += 1
    val end = scanApprovalText(text.substring(tailStart), Int.MAX_VALUE)
    // Past its runs the end keeps the last of them: it starts after the run before those.
    var first = 0
    var runs = 0
    for (index in end.parts.indices.reversed()) {
        if (!end.parts[index].named) continue
        if (runs == limit.tailNamedRuns) {
            first = index + 1
            break
        }
        runs += 1
    }
    val tail = if (first == 0) end.parts else end.parts.subList(first, end.parts.size)
    tailStart += end.starts.getOrNull(first) ?: end.stop

    // The end begins where the beginning stopped: nothing is hidden, so the text is not cut.
    if (tailStart == head.stop) return ApprovalTextScan(head.parts + tail, emptyList(), length, 0, length)
    return ApprovalTextScan(head.parts, tail, head.stop, tailStart - head.stop, length)
}
