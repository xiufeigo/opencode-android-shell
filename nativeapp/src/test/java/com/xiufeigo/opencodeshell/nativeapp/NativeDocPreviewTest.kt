package com.xiufeigo.opencodeshell.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeDocPreviewTest {
    private fun zipEntries(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, body) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(body.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun extractsDocxParagraphs() {
        val zip = zipEntries(
            mapOf(
                "word/document.xml" to """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>Hello</w:t><w:tab/><w:t>Docx</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Second paragraph</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent(),
            ),
        )
        val text = NativeDocPreview.extractOfficeText("docx", zip)
        assertEquals("Hello\tDocx\n\nSecond paragraph", text)
    }

    @Test
    fun extractsXlsxSharedStringsAndInlineCells() {
        val zip = zipEntries(
            mapOf(
                "xl/sharedStrings.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <si><t>Name</t></si>
                      <si><t>Score</t></si>
                      <si><t>Alice</t></si>
                    </sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1">
                          <c r="A1" t="s"><v>0</v></c>
                          <c r="B1" t="s"><v>1</v></c>
                        </row>
                        <row r="2">
                          <c r="A2" t="s"><v>2</v></c>
                          <c r="B2"><v>98.5</v></c>
                        </row>
                        <row r="3">
                          <c r="A3" t="inlineStr"><is><t>Bob</t></is></c>
                          <c r="B3"><v>100</v></c>
                        </row>
                      </sheetData>
                    </worksheet>
                """.trimIndent(),
            ),
        )
        val text = NativeDocPreview.extractOfficeText(".xlsx", zip)
        assertNotNull(text)
        assertTrue(text!!.contains("=== Sheet 1 ==="))
        assertTrue(text.contains("Name\tScore"))
        assertTrue(text.contains("Alice\t98.5"))
        assertTrue(text.contains("Bob\t100"))
    }

    @Test
    fun extractsPptxSlidesInOrder() {
        val zip = zipEntries(
            mapOf(
                "ppt/slides/slide2.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
                    </p:sld>
                """.trimIndent(),
                "ppt/slides/slide1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>First slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
                    </p:sld>
                """.trimIndent(),
            ),
        )
        val text = NativeDocPreview.extractOfficeText("pptx", zip)
        assertEquals("--- Slide 1 ---\nFirst slide\n\n--- Slide 2 ---\nSecond slide", text)
    }

    @Test
    fun rejectsUnknownExtensionOrXxeDoctype() {
        val xxe = zipEntries(
            mapOf(
                "word/document.xml" to """
                    <?xml version="1.0"?>
                    <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body>
                    </w:document>
                """.trimIndent(),
            ),
        )
        assertNull(NativeDocPreview.extractOfficeText("docx", xxe))
        assertNull(NativeDocPreview.extractOfficeText("zip", xxe))
    }
}
