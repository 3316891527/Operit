package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceFontNamesTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun prefersTypographicFamilyAndEnglishUnicodeNameRecords() {
        val font = files.newFile("font.otf")
        writeFont(font, listOf(Triple(0x0409, 1, "Legacy"), Triple(0x0804, 16, "字体"),
            Triple(0x0409, 16, "Family"), Triple(0x0409, 17, "Semibold")))
        assertEquals(WorkspaceFontNames("Family", "Semibold"), readWorkspaceFontNames(font))
    }

    @Test fun recordCannotReadBeyondTheDeclaredNameTable() {
        val font = files.newFile("font.ttf")
        writeFont(font, listOf(Triple(0x0409, 1, "Family")), declaredBytes = 18)
        assertEquals(WorkspaceFontNames(null, null), readWorkspaceFontNames(font))
    }

    private fun writeFont(file: File, names: List<Triple<Int, Int, String>>, declaredBytes: Int? = null) {
        val strings = names.map { it.third.toByteArray(Charsets.UTF_16BE) }
        val recordsEnd = 6 + names.size * 12
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(0x4F54544F)
            out.writeShort(1)
            repeat(3) { out.writeShort(0) }
            out.writeInt(0x6E616D65)
            out.writeInt(0)
            out.writeInt(28)
            out.writeInt(declaredBytes ?: recordsEnd + strings.sumOf { it.size })
            out.writeShort(0)
            out.writeShort(names.size)
            out.writeShort(recordsEnd)
            var offset = 0
            names.forEachIndexed { index, (language, id) ->
                out.writeShort(3)
                out.writeShort(1)
                out.writeShort(language)
                out.writeShort(id)
                out.writeShort(strings[index].size)
                out.writeShort(offset)
                offset += strings[index].size
            }
            strings.forEach { out.write(it) }
        }
    }
}
