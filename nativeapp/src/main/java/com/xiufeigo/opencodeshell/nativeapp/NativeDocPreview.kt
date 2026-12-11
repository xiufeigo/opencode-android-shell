package com.xiufeigo.opencodeshell.nativeapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

object NativeDocPreview {
    private const val DEFAULT_MAX_PDF_PAGES = 8
    private const val DEFAULT_MAX_WIDTH_PX = 1440
    private const val DEFAULT_MAX_HEIGHT_PX = 2880
    private const val MAX_ZIP_ENTRIES = 512
    private const val MAX_XML_ENTRY_BYTES = 4 * 1024 * 1024
    private const val DEFAULT_MAX_TEXT_CHARS = 120_000

    fun renderPdfPages(
        context: Context,
        pdfBytes: ByteArray,
        maxPages: Int = DEFAULT_MAX_PDF_PAGES,
        maxWidthPx: Int = DEFAULT_MAX_WIDTH_PX,
    ): ByteArray? {
        if (pdfBytes.isEmpty()) return null
        val tmpFile = runCatching {
            File.createTempFile("doc_preview_", ".pdf", context.cacheDir)
        }.getOrNull() ?: return null
        return try {
            tmpFile.writeBytes(pdfBytes)
            val pfd = ParcelFileDescriptor.open(tmpFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) return null
                    val renderedCount = minOf(totalPages, maxPages.coerceAtLeast(1))
                    val out = ByteArrayOutputStream()
                    val dos = DataOutputStream(out)
                    dos.writeInt(totalPages)
                    dos.writeInt(renderedCount)
                    for (idx in 0 until renderedCount) {
                        renderer.openPage(idx).use { page ->
                            val srcW = page.width.coerceAtLeast(1)
                            val srcH = page.height.coerceAtLeast(1)
                            var targetW = (srcW * 2).coerceIn(320, maxWidthPx.coerceAtLeast(320))
                            var targetH = ((srcH.toLong() * targetW) / srcW).toInt().coerceAtLeast(1)
                            if (targetH > DEFAULT_MAX_HEIGHT_PX) {
                                targetH = DEFAULT_MAX_HEIGHT_PX
                                targetW = ((srcW.toLong() * targetH) / srcH).toInt().coerceAtLeast(1)
                            }
                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val pngOut = ByteArrayOutputStream()
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
                                val pngBytes = pngOut.toByteArray()
                                dos.writeInt(targetW)
                                dos.writeInt(targetH)
                                dos.writeInt(pngBytes.size)
                                dos.write(pngBytes)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                    dos.flush()
                    out.toByteArray()
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    fun extractOfficeText(
        ext: String,
        bytes: ByteArray,
        maxChars: Int = DEFAULT_MAX_TEXT_CHARS,
    ): String? {
        if (bytes.isEmpty()) return null
        val normalizedExt = ext.trim().lowercase().removePrefix(".")
        val entries = when (normalizedExt) {
            "docx" -> readZipEntries(bytes) { it == "word/document.xml" }
            "pptx" -> readZipEntries(bytes) { PPTX_SLIDE_REGEX.matches(it) }
            "xlsx" -> readZipEntries(bytes) {
                it == "xl/sharedStrings.xml" || XLSX_SHEET_REGEX.matches(it)
            }
            else -> return null
        } ?: return null

        val extracted = runCatching {
            when (normalizedExt) {
                "docx" -> entries["word/document.xml"]?.let(::parseDocxXml)
                "pptx" -> parsePptxSlides(entries)
                "xlsx" -> parseXlsxSheets(entries)
                else -> null
            }
        }.getOrNull()?.trim() ?: return null

        if (extracted.isEmpty()) return null
        return if (extracted.length > maxChars) {
            extracted.take(maxChars).trimEnd() + "\n\n... (truncated)"
        } else {
            extracted
        }
    }

    private fun readZipEntries(
        bytes: ByteArray,
        want: (String) -> Boolean,
    ): Map<String, ByteArray>? {
        val out = LinkedHashMap<String, ByteArray>()
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var count = 0
                val buf = ByteArray(8192)
                while (count < MAX_ZIP_ENTRIES) {
                    val entry = zis.nextEntry ?: break
                    count += 1
                    val name = entry.name
                    if (!entry.isDirectory && want(name)) {
                        val bos = ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = zis.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_XML_ENTRY_BYTES) break
                            bos.write(buf, 0, read)
                        }
                        if (total <= MAX_XML_ENTRY_BYTES) {
                            out[name] = bos.toByteArray()
                        }
                    }
                    zis.closeEntry()
                }
            }
            out
        }.getOrNull()
    }

    private fun parseXml(bytes: ByteArray): Element? {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        return doc.documentElement
    }

    private fun localName(node: Node): String = node.localName ?: node.nodeName.substringAfter(':')

    private fun childElements(parent: Node): List<Element> {
        val out = ArrayList<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child is Element) out.add(child)
        }
        return out
    }

    private fun collectParagraphsText(root: Element, paraName: String, textName: String): List<String> {
        val paras = ArrayList<String>()
        fun walk(node: Node, buf: StringBuilder?) {
            if (node !is Element) return
            when (localName(node)) {
                paraName -> {
                    val inner = StringBuilder()
                    for (child in childElements(node)) {
                        walk(child, inner)
                    }
                    val trimmed = inner.toString().trim()
                    if (trimmed.isNotEmpty()) paras.add(trimmed)
                }
                textName -> {
                    buf?.append(node.textContent ?: "")
                }
                "tab" -> buf?.append('\t')
                "br", "cr" -> buf?.append('\n')
                else -> {
                    for (child in childElements(node)) {
                        walk(child, buf)
                    }
                }
            }
        }
        walk(root, null)
        return paras
    }

    private fun parseDocxXml(bytes: ByteArray): String? {
        val root = parseXml(bytes) ?: return null
        val paras = collectParagraphsText(root, "p", "t")
        return paras.joinToString("\n\n").ifBlank { null }
    }

    private fun parsePptxSlides(entries: Map<String, ByteArray>): String? {
        val slides = entries.entries
            .mapNotNull { (name, data) ->
                val num = PPTX_SLIDE_REGEX.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                num to data
            }
            .sortedBy { it.first }
        if (slides.isEmpty()) return null
        val out = StringBuilder()
        for ((num, data) in slides) {
            val root = parseXml(data) ?: continue
            val paras = collectParagraphsText(root, "p", "t")
            if (paras.isEmpty()) continue
            if (out.isNotEmpty()) out.append("\n\n")
            out.append("--- Slide ").append(num).append(" ---\n")
            out.append(paras.joinToString("\n"))
        }
        return out.toString().ifBlank { null }
    }

    private fun parseSharedStrings(bytes: ByteArray?): List<String> {
        if (bytes == null) return emptyList()
        val root = parseXml(bytes) ?: return emptyList()
        val items = ArrayList<String>()
        for (si in childElements(root)) {
            if (localName(si) != "si") continue
            val buf = StringBuilder()
            fun collectT(node: Node) {
                if (node !is Element) return
                if (localName(node) == "t") {
                    buf.append(node.textContent ?: "")
                } else {
                    for (child in childElements(node)) {
                        collectT(child)
                    }
                }
            }
            collectT(si)
            items.add(buf.toString())
        }
        return items
    }

    private fun parseXlsxSheets(entries: Map<String, ByteArray>): String? {
        val shared = parseSharedStrings(entries["xl/sharedStrings.xml"])
        val sheets = entries.entries
            .mapNotNull { (name, data) ->
                val num = XLSX_SHEET_REGEX.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                num to data
            }
            .sortedBy { it.first }
        if (sheets.isEmpty()) return null
        val out = StringBuilder()
        for ((num, data) in sheets) {
            val root = parseXml(data) ?: continue
            val sheetData = childElements(root).firstOrNull { localName(it) == "sheetData" } ?: root
            val rowsOut = ArrayList<String>()
            for (row in childElements(sheetData)) {
                if (localName(row) != "row") continue
                val cellsOut = ArrayList<String>()
                for (cell in childElements(row)) {
                    if (localName(cell) != "c") continue
                    val cellType = cell.getAttribute("t")
                    val text = when (cellType) {
                        "s" -> {
                            val idxText = childElements(cell).firstOrNull { localName(it) == "v" }?.textContent?.trim()
                            val idx = idxText?.toIntOrNull()
                            if (idx != null && idx in shared.indices) shared[idx] else ""
                        }
                        "inlineStr" -> {
                            val isNode = childElements(cell).firstOrNull { localName(it) == "is" }
                            isNode?.textContent.orEmpty()
                        }
                        else -> childElements(cell).firstOrNull { localName(it) == "v" }?.textContent.orEmpty()
                    }.trim()
                    if (text.isNotEmpty() || cellsOut.isNotEmpty()) {
                        cellsOut.add(text)
                    }
                }
                while (cellsOut.isNotEmpty() && cellsOut.last().isEmpty()) {
                    cellsOut.removeAt(cellsOut.lastIndex)
                }
                if (cellsOut.isNotEmpty()) {
                    rowsOut.add(cellsOut.joinToString("\t"))
                }
            }
            if (rowsOut.isEmpty()) continue
            if (out.isNotEmpty()) out.append("\n\n")
            out.append("=== Sheet ").append(num).append(" ===\n")
            out.append(rowsOut.joinToString("\n"))
        }
        return out.toString().ifBlank { null }
    }

    private val PPTX_SLIDE_REGEX = Regex("""^ppt/slides/slide(\d+)\.xml$""")
    private val XLSX_SHEET_REGEX = Regex("""^xl/worksheets/sheet(\d+)\.xml$""")
}
