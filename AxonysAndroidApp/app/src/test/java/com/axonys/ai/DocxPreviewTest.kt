package com.axonys.ai

import com.axonys.ai.ui.components.extractDocxText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Aperçu DOCX dans la carte fichier (Phase 2) : extraction bornée du texte. */
class DocxPreviewTest {

    private fun docxBytes(documentXml: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun extractsParagraphTextWithEntities() {
        val xml = """<?xml version="1.0"?><w:document xmlns:w="urn:x"><w:body>""" +
            """<w:p><w:r><w:t>Bonjour &amp; bienvenue</w:t></w:r></w:p>""" +
            """<w:p><w:r><w:t>Deuxième ligne &lt;ici&gt;</w:t></w:r></w:p>""" +
            """</w:body></w:document>"""
        assertEquals(
            "Bonjour & bienvenue\nDeuxième ligne <ici>",
            extractDocxText(docxBytes(xml))
        )
    }

    @Test
    fun nonZipBytesReturnNull() {
        assertNull(extractDocxText(byteArrayOf(1, 2, 3)))
        assertNull(extractDocxText(ByteArray(0)))
    }

    @Test
    fun zipWithoutDocumentXmlReturnsNull() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("word/styles.xml"))
            zip.write("<x/>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        assertNull(extractDocxText(out.toByteArray()))
    }

    @Test
    fun oversizeDocumentXmlRejected() {
        val xml = "<w:document>" + "x".repeat(500) + "</w:document>"
        assertNull(extractDocxText(docxBytes(xml), maxXmlBytes = 64))
    }
}
