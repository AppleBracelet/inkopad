package com.example

import com.example.integration.ObsidianIntegrationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6ObsidianIntegrationTest {

    @Test
    fun editDeepLink_roundTripsDocumentIdAndSpacedFileName() {
        val docId = "550e8400-e29b-41d4-a716-446655440000"
        val fileName = "Esquema Biología 1.png"

        val link = ObsidianIntegrationHelper.buildEditDeepLink(docId, fileName)
        assertTrue(link.startsWith("inkopad://edit?"))
        assertTrue("Spaces should be %20 encoded for Markdown links", link.contains("%20"))

        val parsed = ObsidianIntegrationHelper.parseEditDeepLink(link)
        assertNotNull(parsed)
        assertEquals(docId, parsed!!.documentId)
        assertEquals(fileName, parsed.fileName)

        assertNull(ObsidianIntegrationHelper.parseEditDeepLink("https://example.com/edit?id=1"))
    }

    @Test
    fun obsidianMarkdownBlock_embedsImageAndOneTapEditDeepLink() {
        val block = ObsidianIntegrationHelper.buildObsidianMarkdownBlock(
            fileName = "Mapa_Conceptual.png",
            documentId = "doc-789",
            includeEditLink = true
        )
        assertTrue(block.contains("![[Mapa_Conceptual.png]]"))
        assertTrue(block.contains("[✏️ Editar en Inkopad](inkopad://edit?id=doc-789&file=Mapa_Conceptual.png)"))
    }

    @Test
    fun obsidianNewNoteUri_encodesNoteNameAndMarkdownContent() {
        val block = ObsidianIntegrationHelper.buildObsidianMarkdownBlock("Diagrama.png", "id-1")
        val uri = ObsidianIntegrationHelper.buildObsidianNewNoteUri("Diagrama.png", block)
        assertTrue(uri.startsWith("obsidian://new?name=Diagrama&content="))
        assertTrue(uri.contains("inkopad%3A%2F%2Fedit"))
    }
}
