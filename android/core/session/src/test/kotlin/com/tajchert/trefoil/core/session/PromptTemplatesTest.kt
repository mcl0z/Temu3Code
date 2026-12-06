package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.PromptTemplate
import com.tajchert.trefoil.core.model.PromptTemplateCodec
import com.tajchert.trefoil.core.model.defaultPromptTemplates
import com.tajchert.trefoil.core.model.deletePromptTemplate
import com.tajchert.trefoil.core.model.movePromptTemplate
import com.tajchert.trefoil.core.model.renderPromptTemplate
import com.tajchert.trefoil.core.model.upsertPromptTemplate
import org.junit.Assert.*
import org.junit.Test

class PromptTemplatesTest {

    @Test
    fun defaultTemplatesContainFiveBuiltInEntries() {
        val zh = defaultPromptTemplates(chinese = true)
        val en = defaultPromptTemplates(chinese = false)
        assertEquals(5, zh.size)
        assertEquals(5, en.size)
        assertEquals(listOf("代码审计", "打 Release 包", "提交并推送", "补单元测试", "解释这段报错"), zh.map { it.title })
        assertTrue(zh[1].sendImmediately)
        assertTrue(zh[2].sendImmediately)
        assertFalse(zh[0].sendImmediately)
    }

    @Test
    fun rendersProjectAndBranchPlaceholdersIncludingWhitespaceAndCase() {
        val template = "Build {{project}} on {{ branch }} ({{PROJECT}})"
        assertEquals(
            "Build Temu3Code on main (Temu3Code)",
            renderPromptTemplate(template, project = "Temu3Code", branch = "main"),
        )
        assertEquals(
            "Build  on  ()",
            renderPromptTemplate(template, project = null, branch = "  "),
        )
    }

    @Test
    fun supportsCrudAndReordering() {
        val base = defaultPromptTemplates(chinese = true)
        val added = PromptTemplate(id = "custom-1", title = "性能剖析", body = "分析 {{project}}", sendImmediately = false)
        val afterAdd = upsertPromptTemplate(base, added)
        assertEquals(6, afterAdd.size)
        assertEquals("性能剖析", afterAdd.last().title)

        val updated = added.copy(title = "性能诊断", sendImmediately = true)
        val afterUpdate = upsertPromptTemplate(afterAdd, updated)
        assertEquals(6, afterUpdate.size)
        assertEquals("性能诊断", afterUpdate.last().title)
        assertTrue(afterUpdate.last().sendImmediately)

        val afterMove = movePromptTemplate(afterUpdate, 5, 0)
        assertEquals("custom-1", afterMove.first().id)
        assertEquals(afterMove, movePromptTemplate(afterMove, -1, 2))
        assertEquals(afterMove, movePromptTemplate(afterMove, 0, 99))

        val afterDelete = deletePromptTemplate(afterMove, "custom-1")
        assertEquals(5, afterDelete.size)
        assertTrue(afterDelete.none { it.id == "custom-1" })
    }

    @Test
    fun serializesAndDeserializesCleanlyWithCorruptFallback() {
        val templates = listOf(
            PromptTemplate("a", "审计", "检查 {{project}}", sendImmediately = false, showInChips = true, showInSlash = true),
            PromptTemplate("b", "发布", "打 {{project}}@{{branch}} 包", sendImmediately = true, showInChips = true, showInSlash = false),
        )
        val encoded = PromptTemplateCodec.encode(templates)
        val decoded = PromptTemplateCodec.decode(encoded)
        assertEquals(templates, decoded)

        assertNull(PromptTemplateCodec.decode(null))
        assertNull(PromptTemplateCodec.decode("   "))
        assertNull(PromptTemplateCodec.decode("{not-json"))

        // Duplicate ids and blank titles are filtered defensively on decode.
        val messy = """
            [
              {"id":"x","title":"Valid","body":"hello"},
              {"id":"x","title":"Dup","body":"world"},
              {"id":"y","title":"   ","body":"blank title"}
            ]
        """.trimIndent()
        val cleaned = PromptTemplateCodec.decode(messy)
        assertEquals(1, cleaned?.size)
        assertEquals("Valid", cleaned?.first()?.title)
    }
}
