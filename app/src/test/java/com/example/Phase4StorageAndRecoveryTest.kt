package com.example

import com.example.codec.InkopadDocument
import com.example.codec.SvgDocumentCodec
import com.example.data.DocumentStorageManager
import com.example.data.DrawingEntity
import com.example.model.DocumentPage
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Phase4StorageAndRecoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun svgDocumentCodec_producesVisualSvgAndLosslessEditableRoundTrip() {
        val page1 = DocumentPage(
            id = "page-1",
            strokes = listOf(
                InkStroke(
                    id = "stroke-pen",
                    points = listOf(
                        StrokePoint(12.34f, 56.78f, 0.425f),
                        StrokePoint(100.5f, 120.25f, 0.875f),
                        StrokePoint(180.0f, 140.0f, 0.650f)
                    ),
                    colorArgb = 0xFF06B6D4L,
                    widthDp = 4.5f,
                    usePressure = true,
                    penStyle = PenStyle.PENCIL,
                    opacity = 1f
                ),
                InkStroke(
                    id = "stroke-high",
                    points = listOf(StrokePoint(20f, 30f, 0.6f), StrokePoint(220f, 30f, 0.6f)),
                    colorArgb = 0xFFFACC15L,
                    widthDp = 18f,
                    usePressure = false,
                    opacity = 0.35f,
                    isHighlighter = true,
                    highlighterTip = HighlighterTip.RECTANGULAR
                ),
                InkStroke(
                    id = "stroke-cal",
                    points = listOf(StrokePoint(45f, 90f, 0.9f)),
                    colorArgb = 0xFF111111L,
                    widthDp = 6f,
                    penStyle = PenStyle.CALLIGRAPHY,
                    nibAngleDeg = 55f
                )
            ),
            images = listOf(
                PageImage("img-1", "/files/assets/img_1.png", 10f, 20f, 300f, 200f)
            ),
            template = PaperTemplate.GRID,
            templateSpacing = TemplateSpacing.COMPACT,
            templateColorArgb = 0xFF93C5FDL,
            templateOpacity = 0.6f,
            pageWidthPx = 1200f,
            pageHeightPx = 2000f
        )
        val page2 = DocumentPage(
            id = "page-2",
            strokes = listOf(
                InkStroke(
                    id = "p2-s1",
                    points = listOf(StrokePoint(10f, 10f), StrokePoint(50f, 60f)),
                    colorArgb = 0xFFDC2626L,
                    widthDp = 3f
                )
            ),
            template = PaperTemplate.DOTTED,
            templateSpacing = TemplateSpacing.WIDE
        )
        // Include tricky XML/CDATA characters in title to verify safe escaping
        val original = InkopadDocument(
            formatVersion = 1,
            documentId = "doc-uuid-001",
            title = "Diagrama <A & B> ]]> \"Test\"",
            createdAtMs = 1700000000000L,
            updatedAtMs = 1700000123456L,
            canvasWidth = 1200f,
            canvasHeight = 1600f,
            currentPageIndex = 0,
            pages = listOf(page1, page2)
        )

        val svg = SvgDocumentCodec.encodeToSvg(original, includeTemplateInVisualSvg = true, density = 2f)

        // Verify valid visual SVG structure separated into background & stroke layers
        assertTrue(svg.contains("<svg xmlns=\"http://www.w3.org/2000/svg\""))
        assertTrue(svg.contains("<g id=\"inkopad-background\">"))
        assertTrue(svg.contains("<g id=\"inkopad-strokes\">"))
        assertTrue(svg.contains("stroke-linecap=\"square\""))
        assertTrue(SvgDocumentCodec.isInkopadSvg(svg.toByteArray(Charsets.UTF_8)))

        val decoded = SvgDocumentCodec.decodeFromSvg(svg)
        assertNotNull("Decoded document must not be null", decoded)
        assertEquals(original.formatVersion, decoded!!.formatVersion)
        assertEquals(original.documentId, decoded.documentId)
        assertEquals(original.title, decoded.title)
        assertEquals(original.currentPageIndex, decoded.currentPageIndex)
        assertEquals(2, decoded.pages.size)

        // Verify exact coordinate, pressure, style, and ordering preservation
        val dp1 = decoded.pages[0]
        assertEquals(PaperTemplate.GRID, dp1.template)
        assertEquals(TemplateSpacing.COMPACT, dp1.templateSpacing)
        assertEquals(0xFF93C5FDL, dp1.templateColorArgb)
        assertEquals(2000f, dp1.pageHeightPx, 0.1f)
        assertEquals(3, dp1.strokes.size)
        assertEquals("stroke-pen", dp1.strokes[0].id)
        assertEquals(PenStyle.PENCIL, dp1.strokes[0].penStyle)
        assertEquals(12.34f, dp1.strokes[0].points[0].x, 0.02f)
        assertEquals(0.875f, dp1.strokes[0].points[1].pressure, 0.002f)
        assertEquals(HighlighterTip.RECTANGULAR, dp1.strokes[1].highlighterTip)
        assertTrue(dp1.strokes[1].isHighlighter)
        assertEquals(PenStyle.CALLIGRAPHY, dp1.strokes[2].penStyle)
        assertEquals(55f, dp1.strokes[2].nibAngleDeg, 0.01f)
        assertEquals(1, dp1.images.size)
        assertEquals("/files/assets/img_1.png", dp1.images[0].localFilePath)
    }

    @Test
    fun storageManager_autosaveDraftAndCrashRecoveryWorkAtomically() {
        val manager = DocumentStorageManager(tempFolder.root)
        assertNull(manager.loadPendingDraftSync())

        val draftDoc = InkopadDocument(
            documentId = "draft-doc-1",
            title = "Borrador Inesperado",
            pages = listOf(
                DocumentPage(
                    strokes = listOf(
                        InkStroke(
                            id = "s-draft",
                            points = listOf(StrokePoint(5f, 5f), StrokePoint(45f, 65f)),
                            colorArgb = 0xFF111111L,
                            widthDp = 4f
                        )
                    )
                )
            )
        )

        manager.saveDraftSync(
            document = draftDoc,
            externalSourceUriString = "content://obsidian/test.png",
            externalFileName = "test.png",
            isExternalEditSession = true
        )

        val recovered = manager.loadPendingDraftSync()
        assertNotNull(recovered)
        assertEquals("draft-doc-1", recovered!!.document.documentId)
        assertEquals("Borrador Inesperado", recovered.document.title)
        assertEquals(1, recovered.document.totalStrokeCount)
        assertEquals("test.png", recovered.externalFileName)
        assertTrue(recovered.isExternalEditSession)

        manager.clearDraftSync()
        assertNull(manager.loadPendingDraftSync())
    }

    @Test
    fun storageManager_softDeleteToTrashAndRestorePreservesEditableSource() {
        val manager = DocumentStorageManager(tempFolder.root)
        val docId = "doc-trash-42"
        val doc = InkopadDocument(
            documentId = docId,
            title = "Esquema Recuperable",
            pages = listOf(
                DocumentPage(
                    strokes = listOf(
                        InkStroke(
                            id = "keep-me",
                            points = listOf(StrokePoint(10f, 10f), StrokePoint(90f, 90f)),
                            colorArgb = 0xFF1D4ED8L,
                            widthDp = 5f
                        )
                    ),
                    template = PaperTemplate.DOTTED
                )
            )
        )

        val sourceFile = manager.saveSourceDocumentSync(doc)
        assertTrue(sourceFile.exists())

        val entity = DrawingEntity(
            id = docId,
            title = doc.title,
            filePath = java.io.File(tempFolder.root, "sketches/$docId.png").absolutePath,
            companionTarget = "OBSIDIAN",
            templateName = "DOTTED",
            strokeCount = 1,
            updatedAt = 1700000000000L
        )

        assertTrue(manager.moveToTrashSync(entity))
        assertFalse("Original source must leave sources/ after moveToTrash", sourceFile.exists())

        val trashed = manager.listTrashedDocumentsSync()
        assertEquals(1, trashed.size)
        assertEquals(docId, trashed[0].id)
        assertEquals("Esquema Recuperable", trashed[0].title)

        // Restore from Trash and verify exact editable stroke recovery
        val restored = manager.restoreFromTrashSync(docId)
        assertNotNull(restored)
        assertTrue("Restored source must be back in sources/", sourceFile.exists())
        assertEquals(0, manager.listTrashedDocumentsSync().size)
        assertEquals("keep-me", restored!!.document.activePage.strokes[0].id)
        assertEquals(PaperTemplate.DOTTED, restored.document.activePage.template)
    }
}
