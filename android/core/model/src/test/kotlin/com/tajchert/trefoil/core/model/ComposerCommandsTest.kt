// Adapted from T3 Code (MIT), ComposerCommandsTest.kt @ 2591614c
package com.tajchert.trefoil.core.model

import java.text.Normalizer
import org.junit.Assert.*
import org.junit.Test

class ComposerCommandsTest {
    private val start = ComposerMenuContext(atMessageStart = true, hasConversation = true, hasThread = true, driver = "claudeAgent")

    private fun slash(query: String, startOffset: Int = 0) =
        ComposerTrigger(ComposerTriggerKind.Slash, query, startOffset, startOffset + 1 + query.length)

    private fun keys(items: List<ComposerMenuItem>) = items.map { it.key }

    @Test fun foldSearchTextAndExactNameHandleLatinAccentsAndOtherScripts() {
        assertEquals("zazolc", foldSearchText("Zażółć"))
        assertEquals("resume", foldSearchText(Normalizer.normalize("résumé", Normalizer.Form.NFD)))
        assertEquals("strasse", foldSearchText("Straße"))
        assertEquals(foldSearchText("οδος"), foldSearchText("ΟΔΟΣ"))
        assertNotEquals(foldSearchText("οδος"), foldSearchText("οδός"))
        assertNotEquals(foldSearchText("ゲ"), foldSearchText("ケ"))
        assertTrue(isExactName("résumé", Normalizer.normalize("Résumé", Normalizer.Form.NFD)))
        assertFalse(isExactName("resume", "résumé"))
    }

    @Test fun slashSearchIgnoresLatinAccents() {
        val accented = ProviderCommandCatalog(
            slashCommands = listOf(ProviderSlashCommand("résumé")),
            skills = listOf(
                ProviderSkill("redaction", description = "Rédige un résumé détaillé"),
                ProviderSkill("zolc", displayName = Normalizer.normalize("Żółć", Normalizer.Form.NFD)),
                ProviderSkill("short", shortDescription = "Vérifie le code"),
            ),
        )
        fun menuKeys(query: String) = keys(composerMenuItems(slash(query), accented, start.copy(offersModel = false, offersSideChat = false)))
        assertEquals(listOf("pcmd:résumé", "skill:redaction"), menuKeys("resume"))
        assertEquals(listOf("skill:redaction"), menuKeys("redige"))
        assertEquals(listOf("skill:zolc"), menuKeys("zolc"))
        assertEquals(listOf("skill:zolc"), menuKeys("ŻÓŁ"))
        assertEquals(listOf("skill:short"), menuKeys("verifie"))
        // Marks on other scripts still count.
        assertNull(scoreSlashSkillQuery(ProviderSkill("a", description = "ゲ"), "ケ"))
        assertNotNull(scoreSlashSkillQuery(ProviderSkill("a", description = "ΟΔΟΣ"), "οδος"))
    }

    @Test fun anExactNameTypedWithAccentsStillRanksFirst() {
        val twins = ProviderCommandCatalog(
            slashCommands = listOf(ProviderSlashCommand("resume"), ProviderSlashCommand("résumé")),
            skills = listOf(ProviderSkill("cafe"), ProviderSkill("café")),
        )
        fun menuKeys(query: String) = keys(composerMenuItems(slash(query), twins, start.copy(offersModel = false, offersSideChat = false)))
        assertEquals(listOf("pcmd:résumé", "pcmd:resume"), menuKeys("Résumé"))
        assertEquals(listOf("pcmd:resume", "pcmd:résumé"), menuKeys("resume"))
        assertEquals(listOf("skill:café", "skill:cafe"), menuKeys("café"))
        assertEquals(listOf("skill:cafe", "skill:café"), menuKeys("cafe"))
        assertEquals(listOf("skill:café", "skill:cafe"), menuKeys("skill:café"))
    }

    @Test fun slashSearchHonorsWorkspaceCwdOverrideAndNonInvocableSkills() {
        val catalog = ProviderCommandCatalog(
            slashCommands = listOf(ProviderSlashCommand("default-cmd")),
            skills = listOf(ProviderSkill("default-skill")),
            workspaceSnapshots = mapOf(
                "/repo" to ProviderWorkspaceCommandSnapshot(
                    cwd = "/repo",
                    slashCommands = listOf(ProviderSlashCommand("résumé")),
                    skills = listOf(
                        ProviderSkill("café", userInvocable = true),
                        ProviderSkill("hidden", userInvocable = false),
                    ),
                ),
            ),
        )
        val context = start.copy(offersModel = false, offersSideChat = false)
        assertEquals(
            listOf("pcmd:résumé"),
            keys(composerMenuItems(slash("resume"), catalog, context, cwd = "/repo/")),
        )
        assertEquals(
            listOf("skill:café"),
            keys(composerMenuItems(slash("cafe"), catalog, context, cwd = "/repo")),
        )
        assertEquals(
            emptyList<String>(),
            keys(composerMenuItems(slash("hidden"), catalog, context, cwd = "/repo")),
        )
    }

    @Test fun scoringPrimitivesAndLatinFoldedSkillPrefix() {
        assertEquals(0, scoreQueryMatch("go", "go", 0, 2))
        assertEquals(2 + 4, scoreQueryMatch("gopher", "go", 0, 2))
        assertEquals(4 + 4 * 2 + 4, scoreQueryMatch("run-go", "go", 0, 2, 4))
        assertNull(scoreQueryMatch("abc", "x", 0, 2, 4, 6))
        assertNull(scoreQueryMatch("", "x", 0))
        assertEquals(0, scoreSubsequenceMatch("abc", ""))
        assertNull(scoreSubsequenceMatch("abc", "ca"))
        assertEquals(0 + 1 * 3 + 1 + 1, scoreSubsequenceMatch("abc", "ac"))
        assertEquals(0, scoreSlashSkillQuery(ProviderSkill("café"), "café"))
        assertEquals(1, scoreSlashSkillQuery(ProviderSkill("café"), "cafe"))
    }

    @Test fun skillDollarSearchFoldsAccentsAndCrlfParagraphBreaksInlineCode() {
        val catalog = ProviderCommandCatalog(
            skills = listOf(
                ProviderSkill("redaction", displayName = "Rédige", description = "Résumé détaillé"),
            ),
        )
        val trigger = ComposerTrigger(ComposerTriggerKind.Skill, "resume", 0, 7)
        assertEquals(
            listOf("skill:redaction"),
            keys(composerMenuItems(trigger, catalog, start)),
        )
        // CRLF blank line terminates an inline code span so the next paragraph still triggers.
        val text = "unclosed `code\r\n\r\n/model"
        assertEquals(
            ComposerTrigger(ComposerTriggerKind.Slash, "model", text.length - 6, text.length),
            detectComposerTrigger(text, text.length),
        )
    }

    @Test fun currencyAmountQueriesIncludeUnicodeDigitsRangesAndRates() {
        for (amount in listOf("10k", "40mn", "1.2bn", "3tn", "١٠٠", "١٫٥", "５0", "5-10", "5–$10", "20/mo", "5+", "15%", "10k…", "9’")) {
            assertTrue(amount, isCurrencyAmountQuery(amount))
        }
        for (notAmount in listOf("1password", "10kb", "")) {
            assertFalse(notAmount, isCurrencyAmountQuery(notAmount))
        }
    }
}
