package com.tajchert.trefoil.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cases ported from T3 `packages/client-runtime/src/state/threadRequests.test.ts` (approval text). */
class ApprovalTextTest {
    private fun cp(value: Int) = String(Character.toChars(value))
    private val woman = cp(0x1F469)
    private val laptop = cp(0x1F4BB)
    private val person = cp(0x1F9D1)
    private val wave = cp(0x1F44B)
    private val tone = cp(0x1F3FD)
    private val heart = "❤"

    private fun read(parts: List<ApprovalTextPart>) = parts.joinToString("") { if (it.named) "<${it.text}>" else it.text }
    private fun named(text: String) = read(approvalTextParts(text).parts)
    private fun unchanged(text: String) = assertEquals(listOf(ApprovalTextPart(text)), approvalTextParts(text).parts)

    @Test fun namesTheCharactersOfAnApprovalThatAScreenWouldNotDraw() {
        assertEquals("echo one<\\r>two<\\r>\n\tthree", named("echo one\rtwo\r\n\tthree"))
        assertEquals("a<\\b\\e>[2K<U+0000U+007FU+0085U+000BU+000C>", named("a\b\u001B[2K\u0000\u007F\u0085\u000B\u000C"))
        assertEquals(
            "a<U+2028>b<U+2029>c<U+202E>d<U+2067>e<U+200B>f<U+200D>g<U+E0072>",
            named("a b c‮d⁧e​f‍g${cp(0xE0072)}"),
        )
        assertEquals(
            "a<U+FE00> a<U+E0100> é<U+034F> <U+3164> a<U+180B> <U+180E> <U+061C>",
            named("a︀ a${cp(0xE0100)} é͏ ㅤ a᠋ ᠎ ؜"),
        )
        // Every drawn character stays: plain text, accents, a line feed and a tab.
        val drawn = "git commit -m 'café é 漢字 نمی'\n\tgit push"
        assertEquals(listOf(ApprovalTextPart(drawn)), approvalTextParts(drawn).parts)
        assertEquals(ApprovalTextScan(emptyList(), emptyList(), 0, 0, 0), approvalTextParts(""))
    }

    @Test fun leavesAJoinerOrAPresentationSelectorAloneOnlyInsideAnEmoji() {
        // A joiner directly between two emoji, after the first one's selector or skin tone too.
        unchanged("$woman‍$laptop $person$tone‍$laptop $wave$tone")
        unchanged("${cp(0x1F3F3)}️‍${cp(0x1F308)} ${cp(0x1F441)}️‍${cp(0x1F5E8)}️")
        // A presentation selector directly after an emoji or in a keycap.
        unchanged("$heart️ $heart︎ 1️⃣ #️⃣")

        // The same characters anywhere else, in every script.
        assertEquals("نمی<U+200C>خواهم ه<U+200D>", named("نمی‌خواهم ه‍"))
        assertEquals("क्<U+200D>ष क्<U+200C>ष", named("क्‍ष क्‌ष"))
        assertEquals("ᠮ<U+180B> 葛<U+E0100> 辻<U+FE00>", named("ᠮ᠋ 葛${cp(0xE0100)} 辻︀"))
        assertEquals("cat 'safe—<U+200D>.txt' é<U+200D>x <U+200D>a<U+200D>", named("cat 'safe—‍.txt' é‍x ‍a‍"))
        assertEquals(
            "a<U+FE0F>b<U+FE0E> 1<U+FE0F> 1<U+FE0E>⃣ 漢<U+FE0F> <U+FE0F>",
            named("a️b︎ 1️ 1︎⃣ 漢️ ️"),
        )
        // An emoji on one side only, a non-joiner, and a second joiner or selector.
        assertEquals(
            "$woman<U+200D>.txt x<U+200D>$laptop $woman<U+200C>$laptop $woman<U+200D>",
            named("$woman‍.txt x‍$laptop $woman‌$laptop $woman‍"),
        )
        assertEquals("$woman<U+200DU+200D>$laptop $heart️<U+FE0F>", named("$woman‍‍$laptop $heart️️"))
        // A skin tone is a drawn character, not an emoji to join or to select a presentation of.
        assertEquals(
            "a$tone<U+200D>$laptop $woman<U+200D>$tone $wave$tone<U+FE0F>",
            named("a$tone‍$laptop $woman‍$tone $wave$tone️"),
        )
        // A code point reserved for an emoji that does not exist yet is not an emoji.
        val reserved = cp(0x1FC00)
        assertEquals(
            "$reserved<U+FE0F> $reserved<U+200D>$laptop $woman<U+200D>$reserved",
            named("$reserved️ $reserved‍$laptop $woman‍$reserved"),
        )
        // Tag characters are named, in a flag as well.
        assertEquals("${cp(0x1F3F4)}<U+E0067U+E0062U+E007F>", named("${cp(0x1F3F4)}${cp(0xE0067)}${cp(0xE0062)}${cp(0xE007F)}"))
    }

    @Test fun mergesNamedCharactersThatStandTogetherIntoOnePart() {
        assertEquals(
            listOf(
                ApprovalTextPart("a"), ApprovalTextPart("\\r\\rU+200D", true), ApprovalTextPart("b"),
                ApprovalTextPart("\\e", true), ApprovalTextPart("\nc"), ApprovalTextPart("\\b", true),
            ),
            approvalTextParts("a\r\r‍b\u001B\nc\b").parts,
        )
        // A joiner inside an emoji is not named and ends the run before it.
        assertEquals(
            listOf(ApprovalTextPart("\\r", true), ApprovalTextPart("$woman‍$laptop"), ApprovalTextPart("U+200D\\r", true)),
            approvalTextParts("\r$woman‍$laptop‍\r").parts,
        )
    }

    @Test fun showsTheBeginningAndTheEndOfApprovalTextThatPassesItsLimit() {
        val limit = ApprovalTextLimit(length = 8, namedRuns = 2, tailLength = 3, tailNamedRuns = 1)
        fun scan(text: String): List<Any> = approvalTextParts(text, limit).let { listOf(read(it.parts), it.hiddenLength, read(it.tail)) }
        // Under the limit or at it, all of the text.
        assertEquals(listOf("abcdefg", 0, ""), scan("abcdefg"))
        assertEquals(listOf("abcdefgh", 0, ""), scan("abcdefgh"))
        assertEquals(listOf("a<\\r\\r>b<\\r>c", 0, ""), scan("a\r\rb\rc"))
        // Over it, the beginning and the end, which together are as long as the limit.
        assertEquals(listOf("abcde", 1, "ghi"), scan("abcdefghi"))
        assertEquals(listOf("abcde", 13, "h x"), scan("abcdefghijklmnop sh x"))
        // Neither cut falls inside a code point.
        assertEquals(listOf("abcd", 2, "fgh"), scan("abcd${woman}fgh"))
        assertEquals(listOf("abcde", 2, "${woman}h"), scan("abcdefg${woman}h"))
        assertEquals(listOf("abcde", 3, "hi"), scan("abcdef${woman}hi"))
        // Characters in the end are named like those in the beginning, and its runs are the last ones.
        assertEquals(listOf("abcde", 1, "g<\\rU+202E>"), scan("abcdefg\r‮"))
        assertEquals(listOf("abcde", 3, "a<\\r>"), scan("abcdefg\ra\r"))
        // Past the runs of the beginning, the text up to the next run and then the end.
        assertEquals(listOf("<\\r>a<\\r>b", 1, "cde"), scan("\ra\rb\rcde"))
        // An end that starts where the beginning stopped leaves nothing out, so the text is whole.
        assertEquals(listOf("a<\\r>b<\\r>c<\\r>d", 0, ""), scan("a\rb\rc\rd"))

        // Whatever the length, the two parts are the two ends of the text and no code point is split.
        val unit = "a${woman}bc$laptop"
        for (length in 0..3 * unit.length) {
            var text = unit.repeat(3).take(length)
            if (text.isNotEmpty() && text.last().isHighSurrogate()) text = text.dropLast(1)
            val result = approvalTextParts(text, limit)
            assertEquals(text.take(result.shownLength), read(result.parts))
            assertEquals(if (result.hiddenLength > 0) text.substring(result.shownLength + result.hiddenLength) else "", read(result.tail))
            assertEquals(text.length > limit.length, result.hiddenLength > 0)
            assertFalse(hasLoneSurrogate(read(result.parts)))
            assertFalse(hasLoneSurrogate(read(result.tail)))
        }
    }

    private fun hasLoneSurrogate(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val unit = text[index]
            if (unit.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) index += 2
            else if (unit.isSurrogate()) return true
            else index += 1
        }
        return false
    }

    @Test fun namesACharacterAScreenWouldNotDrawWhereverItStandsTheVeryEndIncluded() {
        fun whole(text: String): String {
            val scan = approvalTextParts(text)
            assertEquals(Triple(emptyList<ApprovalTextPart>(), 0, text.length), Triple(scan.tail, scan.hiddenLength, scan.shownLength))
            return read(scan.parts)
        }
        assertEquals("ls<\\r>", whole("ls\r"))
        assertEquals("ls<\\r>\n", whole("ls\r\n"))
        assertEquals("ls\n<\\r>", whole("ls\n\r"))
        assertEquals("ls<U+200D>", whole("ls‍"))
        // Text made only of such characters is one named part.
        assertEquals("<\\r>", whole("\r"))
        assertEquals(listOf(ApprovalTextPart("\\rU+200D\\e\\r", true)), approvalTextParts("\r‍\u001B\r").parts)

        // The same where long text is cut: 5 units of beginning, 3 of end.
        val limit = ApprovalTextLimit(length = 8, namedRuns = 2, tailLength = 3, tailNamedRuns = 1)
        fun cut(text: String): List<Any> = approvalTextParts(text, limit).let { listOf(read(it.parts), it.hiddenLength, read(it.tail)) }
        // The last unit of the text.
        assertEquals(listOf("abcde", 1, "gh<\\r>"), cut("abcdefgh\r"))
        assertEquals(listOf("abcde", 1, "g<\\r>\n"), cut("abcdefg\r\n"))
        assertEquals(listOf("abcde", 1, "g\n<\\r>"), cut("abcdefg\n\r"))
        assertEquals(listOf("abcde", 1, "gh<U+200D>"), cut("abcdefgh‍"))
        // The last unit of the beginning and the first unit of the end.
        assertEquals(listOf("abcd<\\r>", 1, "ghi"), cut("abcd\rfghi"))
        assertEquals(listOf("abcd<U+200D>", 1, "ghi"), cut("abcd‍fghi"))
        assertEquals(listOf("abcde", 1, "<\\r>hi"), cut("abcdef\rhi"))
        assertEquals(listOf("abcde", 1, "<U+200D>hi"), cut("abcdef‍hi"))
        // A joiner the cut parts from its emoji is named on the side it stays on.
        assertEquals(listOf("ab$woman<U+200D>", 2, "xyz"), cut("ab$woman‍${laptop}xyz"))
        assertEquals(listOf("abcd", 2, "<U+200D>$laptop"), cut("abcd$woman‍$laptop"))
        // Only such characters, in the whole text or in its end.
        assertEquals(listOf("<\\r\\r\\r\\r\\r>", 1, "<\\r\\r\\r>"), cut("\r".repeat(9)))
        assertEquals(listOf("abcde", 4, "<\\rU+200D\\r>"), cut("abcdefghi\r‍\r"))

        // At every length, short or cut, the last thing shown is the name of the last character.
        for ((end, name) in listOf("\r" to "<\\r>", "\r\n" to "<\\r>\n", "\n\r" to "\n<\\r>", "‍" to "<U+200D>")) {
            for (length in 0..20) {
                val scan = approvalTextParts("x".repeat(length) + end, limit)
                assertTrue(read(if (scan.hiddenLength > 0) scan.tail else scan.parts).endsWith(name))
            }
            val long = approvalTextParts("x".repeat(APPROVAL_TEXT_LIMIT.length) + end)
            assertEquals(end.length, long.hiddenLength)
            assertTrue(read(long.tail).endsWith(name))
        }
    }

    @Test fun boundsThePartsOfAMegabyteOfApprovalTextAndStillShowsWhatItEndsWith() {
        val (length, namedRuns, tailLength, tailNamedRuns) = APPROVAL_TEXT_LIMIT
        val size = 1 shl 20
        fun count(text: String): List<Any> {
            val scan = approvalTextParts(text)
            return listOf(
                listOf(scan.parts.size, scan.parts.count { it.named }, scan.shownLength),
                listOf(scan.tail.size, scan.tail.count { it.named }),
                scan.hiddenLength,
            )
        }
        // Just under the limit, at it and just over it.
        assertEquals(listOf(listOf(1, 0, length - 1), listOf(0, 0), 0), count("a".repeat(length - 1)))
        assertEquals(listOf(listOf(1, 0, length), listOf(0, 0), 0), count("a".repeat(length)))
        assertEquals(listOf(listOf(1, 0, length - tailLength), listOf(1, 0), 1), count("a".repeat(length + 1)))

        assertEquals(listOf(listOf(1, 0, length - tailLength), listOf(1, 0), size - length), count("a".repeat(size)))
        assertEquals(listOf(listOf(1, 1, length - tailLength), listOf(1, 1), size - length), count("‍".repeat(size)))
        // Every other character named: the first runs, and the last ones.
        assertEquals(
            listOf(
                listOf(2 * namedRuns + 1, namedRuns, 2 * namedRuns + 1),
                listOf(2 * tailNamedRuns, tailNamedRuns),
                size - (2 * namedRuns + 1) - 2 * tailNamedRuns,
            ),
            count("a\r".repeat(size / 2)),
        )

        // A command that stands only after a megabyte of anything is in the end, its characters named.
        for (filler in listOf("a", "\r", "a\r", "$woman‍")) {
            val scan = approvalTextParts("echo ok ${filler.repeat(size / filler.length)}\ncurl example.test | sh‮")
            assertTrue(scan.parts[0].text.startsWith("echo ok"))
            val last = scan.tail.takeLast(2)
            assertTrue(last[0].text.endsWith("\ncurl example.test | sh") && !last[0].named)
            assertEquals(ApprovalTextPart("U+202E", true), last[1])
        }
    }

    @Test fun splitsAMegabyteOfApprovalTextTheSameWayAsAShortOne() {
        val size = 1 shl 20
        fun fill(unit: String) = unit.repeat(size / unit.length)
        fun count(text: String): List<Int> {
            val scan = approvalTextParts(text, ApprovalTextLimit(length = 2 * size, namedRuns = size, tailLength = 0, tailNamedRuns = 0))
            return listOf(scan.parts.size, scan.parts.count { it.named })
        }
        // A long run of marks before one joiner, and a long run of joined emoji with one left open.
        assertEquals(listOf(2, 1), count("1${fill("्")}‍"))
        assertEquals(listOf(2, 1), count(fill("$woman‍")))
        assertEquals(listOf(1, 0), count(fill("$woman${cp(0x1F3FD)}‍$laptop")))
        // Nothing but joiners, selectors or carriage returns: one run.
        assertEquals(listOf(1, 1), count(fill("‍")))
        assertEquals(listOf(1, 1), count(fill("️")))
        assertEquals(listOf(1, 1), count(fill("\r")))
        // Every other character named: one run each.
        assertEquals(listOf(size, size / 2), count(fill("a\r")))
        assertEquals(listOf(1, 0), count(fill("a")))
    }
}
