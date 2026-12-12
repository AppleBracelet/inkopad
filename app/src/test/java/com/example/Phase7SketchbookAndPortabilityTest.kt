package com.example

import com.example.codec.InkopadDocument
import com.example.codec.SvgDocumentCodec
import com.example.data.DocumentStorageManager
import com.example.model.AppLanguage
import com.example.model.ArtisticBrushStyle
import com.example.model.CanvasLayer
import com.example.model.DocumentPage
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.StrokePoint
import com.example.ui.theme.stringsFor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Phase7SketchbookAndPortabilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun svgCodec_preservesAllArtisticBrushStylesAndVisualAttributes() {
        val strokes = ArtisticBrushStyle.entries.mapIndexed { idx, style ->
            InkStroke(
                id = "brush-$idx",
                points = listOf(StrokePoint(10f, idx * 30f + 10f, 0.4f), StrokePoint(120f, idx * 30f + 25f, 0.95f)),
                colorArgb = 0xFF0E7490L,
                widthDp = 16f,
                opacity = 0.85f,
                brushStyle = style
            )
        }
        val doc = InkopadDocument(
            documentId = "sketch-doc-1",
            title = "Boceto Acuarela",
            pages = listOf(DocumentPage(id = "p1", strokes = strokes))
        )

        val svg = SvgDocumentCodec.encodeToSvg(doc)
        assertTrue(svg.contains("data-tool=\"BRUSH_CHARCOAL\""))
        assertTrue(svg.contains("data-tool=\"BRUSH_WATERCOLOR\""))
        assertTrue(svg.contains("data-tool=\"BRUSH_INK_BRUSH\""))
        assertTrue(svg.contains("data-tool=\"BRUSH_SOFT_PASTEL\""))

        val decoded = SvgDocumentCodec.decodeFromSvg(svg)
        assertNotNull(decoded)
        assertEquals(4, decoded!!.activePage.strokes.size)
        ArtisticBrushStyle.entries.forEachIndexed { idx, expectedStyle ->
            assertEquals(expectedStyle, decoded.activePage.strokes[idx].brushStyle)
        }
    }

    @Test
    fun portableSvgImageEmbedding_embedsAndMaterializesImageOnAnotherDevice() {
        val deviceADir = tempFolder.newFolder("deviceA")
        val deviceBDir = tempFolder.newFolder("deviceB")

        val fakePngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x01, 0x02, 0x03, 0x04, 0x49, 0x45, 0x4E, 0x44
        )
        val deviceAImage = File(deviceADir, "photo_a.png").apply { writeBytes(fakePngBytes) }

        val docOnDeviceA = InkopadDocument(
            documentId = "portable-img-doc",
            title = "Diagrama con Foto",
            pages = listOf(
                DocumentPage(
                    id = "p1",
                    images = listOf(
                        PageImage(
                            id = "img-sync-1",
                            localFilePath = deviceAImage.absolutePath,
                            x = 40f,
                            y = 60f,
                            width = 320f,
                            height = 240f
                        )
                    )
                )
            )
        )

        // Encode portable .inkopad.svg on Device A
        val portableSvg = SvgDocumentCodec.encodeToSvg(docOnDeviceA, embedLocalImages = true)
        assertTrue(portableSvg.contains("<g id=\"inkopad-images\">"))
        assertTrue(portableSvg.contains("href=\"data:image/png;base64,"))

        // Remove Device A's local file to simulate opening the synced SVG on Device B (Samsung A54 / Windows)
        assertTrue(deviceAImage.delete())

        val decodedOnB = SvgDocumentCodec.decodeFromSvg(portableSvg)
        assertNotNull(decodedOnB)
        assertNotNull(decodedOnB!!.activePage.images[0].embeddedPngBase64)

        val storageB = DocumentStorageManager(deviceBDir)
        val materializedOnB = storageB.materializeEmbeddedImagesSync(decodedOnB)
        val restoredFileOnB = File(materializedOnB.activePage.images[0].localFilePath)
        assertTrue("Image must be materialized locally on Device B", restoredFileOnB.exists())
        assertArrayEquals("Materialized PNG bytes must match original", fakePngBytes, restoredFileOnB.readBytes())
    }

    @Test
    fun svgCodec_preservesLayersVisibilityLockingAndHidesHiddenLayerInVisualSvg() {
        val baseLayer = CanvasLayer(id = "layer-1", name = "Fondo", visible = true, locked = true)
        val hiddenLayer = CanvasLayer(id = "layer-2", name = "Boceto", visible = false, locked = false)
        val inkLayer = CanvasLayer(id = "layer-3", name = "Tinta", visible = true, locked = false)

        val page = DocumentPage(
            id = "p1",
            layers = listOf(baseLayer, hiddenLayer, inkLayer),
            activeLayerId = "layer-3",
            strokes = listOf(
                InkStroke(
                    id = "s-hidden",
                    points = listOf(StrokePoint(10f, 10f), StrokePoint(50f, 50f)),
                    colorArgb = 0xFFDC2626L,
                    widthDp = 4f,
                    layerId = "layer-2"
                ),
                InkStroke(
                    id = "s-visible",
                    points = listOf(StrokePoint(20f, 20f), StrokePoint(80f, 80f)),
                    colorArgb = 0xFF111111L,
                    widthDp = 4f,
                    layerId = "layer-3"
                )
            )
        )

        assertFalse("Locked layer must not be editable", page.isLayerEditable("layer-1"))
        assertFalse("Hidden layer must not be editable", page.isLayerEditable("layer-2"))
        assertTrue("Visible unlocked layer must be editable", page.isLayerEditable("layer-3"))

        val doc = InkopadDocument(documentId = "layered-doc", title = "Capas", pages = listOf(page))
        val svg = SvgDocumentCodec.encodeToSvg(doc)

        // Visual SVG (after </metadata>) should contain visible layer group and omit hidden layer stroke
        val visualPart = svg.substringAfter("</metadata>")
        assertTrue(visualPart.contains("data-layer-id=\"layer-3\""))
        assertFalse(visualPart.contains("data-stroke-id=\"s-hidden\""))
        assertTrue(visualPart.contains("data-stroke-id=\"s-visible\""))

        // Lossless metadata round-trip must restore ALL layers & hidden strokes intact
        val decoded = SvgDocumentCodec.decodeFromSvg(svg)
        assertNotNull(decoded)
        val restoredPage = decoded!!.activePage
        assertEquals(3, restoredPage.layers.size)
        assertEquals("layer-3", restoredPage.activeLayerId)
        assertTrue(restoredPage.layers[0].locked)
        assertFalse(restoredPage.layers[1].visible)
        assertEquals(2, restoredPage.strokes.size)
        assertEquals("layer-2", restoredPage.strokes[0].layerId)
        assertEquals("layer-3", restoredPage.strokes[1].layerId)
    }

    @Test
    fun appStrings_supportsSpanishAndEnglish() {
        val es = stringsFor(AppLanguage.SPANISH)
        val en = stringsFor(AppLanguage.ENGLISH)
        assertFalse(es.isEnglish)
        assertTrue(en.isEnglish)
        assertEquals("Capas", es.layers)
        assertEquals("Layers", en.layers)
        assertEquals("Ajustes", es.tabSettings)
        assertEquals("Settings", en.tabSettings)
    }
}
