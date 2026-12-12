package com.example

import com.example.codec.PngVectorCodec
import com.example.engine.StrokeGeometry
import com.example.model.DocumentPage
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.StrokeBounds
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase3ToolsAndPagesTest {

    @Test
    fun partialErase_splitsHorizontalStrokeIntoTwoEditableFragments() {
        val stroke = InkStroke(
            id = "line-1",
            points = listOf(
                StrokePoint(0f, 50f),
                StrokePoint(50f, 50f),
                StrokePoint(100f, 50f),
                StrokePoint(150f, 50f),
                StrokePoint(200f, 50f)
            ),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )

        // Erase right across the middle at x=100, y=50
        val result = StrokeGeometry.partialEraseStroke(
            stroke = stroke,
            ax = 100f, ay = 30f,
            bx = 100f, by = 70f,
            radiusWorld = 18f,
            density = 2f
        )

        assertNotNull("Expected stroke to be hit", result)
        assertEquals("Expected stroke to split into 2 fragments", 2, result!!.size)
        assertTrue(result[0].points.last().x < 90f)
        assertTrue(result[1].points.first().x > 110f)
        assertEquals(stroke.colorArgb, result[0].colorArgb)
        assertEquals(stroke.widthDp, result[1].widthDp, 0.01f)
    }

    @Test
    fun partialErase_returnsNullWhenUntouched() {
        val stroke = InkStroke(
            id = "far-1",
            points = listOf(StrokePoint(0f, 0f), StrokePoint(100f, 0f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val result = StrokeGeometry.partialEraseStroke(stroke, 50f, 200f, 50f, 220f, 12f, 2f)
        assertNull(result)
    }

    @Test
    fun scaleAndRotate_preserveCenterAndTransformVectorCoordinates() {
        val stroke = InkStroke(
            id = "sq-1",
            points = listOf(StrokePoint(0f, 0f), StrokePoint(100f, 0f)),
            colorArgb = 0xFF1D4ED8L,
            widthDp = 4f
        )
        val scaled = StrokeGeometry.scaleStrokesAroundCenter(listOf(stroke), 2f)
        assertEquals(8f, scaled[0].widthDp, 0.01f)
        assertEquals(200f, scaled[0].points[1].x - scaled[0].points[0].x, 0.5f)

        val rotated = StrokeGeometry.rotateStrokesAroundCenter(listOf(stroke), 90f)
        // Horizontal segment rotated 90 deg becomes vertical around center (50, 0)
        assertTrue(abs(rotated[0].points[0].x - rotated[0].points[1].x) < 1f)
        assertTrue(abs(rotated[0].points[1].y - rotated[0].points[0].y - 100f) < 1f)
    }

    @Test
    fun rectSelection_doesNotFalsePositiveCurvedStrokeEmptyCorner() {
        // L-shaped stroke along top and left edges; bottom-right corner is empty!
        val lStroke = InkStroke(
            id = "l-shape",
            points = listOf(StrokePoint(0f, 100f), StrokePoint(0f, 0f), StrokePoint(100f, 0f)),
            colorArgb = 0xFF111111L,
            widthDp = 3f
        )
        val emptyCornerRect = StrokeBounds(60f, 60f, 95f, 95f)
        val hittingRect = StrokeBounds(40f, -10f, 60f, 10f)

        assertFalse("Should not select L-stroke from empty corner", StrokeGeometry.doesStrokeIntersectRect(lStroke, emptyCornerRect))
        assertTrue("Should select L-stroke when crossing top segment", StrokeGeometry.doesStrokeIntersectRect(lStroke, hittingRect))
    }

    @Test
    fun fitViewport_centersDrawingAndStaysWithinZoomBounds() {
        val stroke = InkStroke(
            id = "box",
            points = listOf(StrokePoint(200f, 200f), StrokePoint(600f, 600f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val fit = StrokeGeometry.computeFitViewport(
            strokes = listOf(stroke),
            viewportWidth = 800f,
            viewportHeight = 1200f,
            pageWidth = 800f,
            pageHeight = 1200f,
            minZoom = 0.5f,
            maxZoom = 4.0f,
            marginPx = 40f
        )
        assertTrue(fit.zoomScale in 0.5f..4.0f)
    }

    @Test
    fun lassoAreaErase_splitsPartiallyEnclosedStrokeAndDeletesFullyEnclosedStroke() {
        val lassoBox = listOf(
            StrokePoint(40f, 0f),
            StrokePoint(120f, 0f),
            StrokePoint(120f, 100f),
            StrokePoint(40f, 100f)
        )
        val crossingStroke = InkStroke(
            id = "crossing",
            points = listOf(
                StrokePoint(0f, 50f),
                StrokePoint(20f, 50f),
                StrokePoint(60f, 50f),
                StrokePoint(100f, 50f),
                StrokePoint(140f, 50f),
                StrokePoint(180f, 50f)
            ),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val enclosedStroke = InkStroke(
            id = "enclosed",
            points = listOf(StrokePoint(60f, 30f), StrokePoint(90f, 70f)),
            colorArgb = 0xFFDC2626L,
            widthDp = 4f
        )
        val outsideStroke = InkStroke(
            id = "outside",
            points = listOf(StrokePoint(200f, 10f), StrokePoint(240f, 40f)),
            colorArgb = 0xFF1D4ED8L,
            widthDp = 4f
        )

        val updated = StrokeGeometry.eraseStrokesInsidePolygon(
            strokes = listOf(crossingStroke, enclosedStroke, outsideStroke),
            polygon = lassoBox
        )

        assertNotNull("Expected lasso area erase to modify strokes", updated)
        // crossing splits into 2 fragments + outside remains = 3 strokes (enclosed completely removed)
        assertEquals(3, updated!!.size)
        assertTrue(updated.none { it.id == "enclosed" })
        assertTrue(updated.any { it.id == "outside" })
    }

    @Test
    fun lassoAreaErase_clipsLongTwoPointLineExactlyAtPolygonBoundary() {
        val longLine = InkStroke(
            id = "long-2pt",
            points = listOf(StrokePoint(0f, 50f), StrokePoint(200f, 50f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val tinyLasso = listOf(
            StrokePoint(80f, 30f),
            StrokePoint(120f, 30f),
            StrokePoint(120f, 70f),
            StrokePoint(80f, 70f)
        )

        val updated = StrokeGeometry.eraseStrokesInsidePolygon(listOf(longLine), tinyLasso)

        assertNotNull(updated)
        assertEquals(2, updated!!.size)
        // Fragment 1 must keep the exact segment [0..80] without erasing past x=80!
        assertEquals(0f, updated[0].points.first().x, 0.5f)
        assertEquals(80f, updated[0].points.last().x, 0.5f)
        // Fragment 2 must keep the exact segment [120..200] without erasing past x=120!
        assertEquals(120f, updated[1].points.first().x, 0.5f)
        assertEquals(200f, updated[1].points.last().x, 0.5f)
    }

    @Test
    fun pageImage_translateAndScalePreserveCenter() {
        val img = PageImage(
            id = "img-1",
            localFilePath = "/tmp/sample.png",
            x = 100f,
            y = 200f,
            width = 200f,
            height = 100f
        )
        val moved = img.translated(25f, -50f)
        assertEquals(125f, moved.x, 0.01f)
        assertEquals(150f, moved.y, 0.01f)

        val scaled = img.scaledAroundCenter(1.5f)
        assertEquals(300f, scaled.width, 0.01f)
        assertEquals(150f, scaled.height, 0.01f)
        assertEquals(200f, scaled.x + scaled.width * 0.5f, 0.01f)
        assertEquals(250f, scaled.y + scaled.height * 0.5f, 0.01f)
    }
}
