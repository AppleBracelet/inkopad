package com.example

import com.example.model.InkStroke
import com.example.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun inkStroke_translationUpdatesBoundingBoxAccurately() {
        val stroke = InkStroke(
            id = "s2",
            points = listOf(StrokePoint(10f, 20f), StrokePoint(50f, 60f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val moved = stroke.translated(30f, -10f)
        assertEquals(40f, moved.points[0].x, 0.01f)
        assertEquals(10f, moved.points[0].y, 0.01f)
        assertTrue(moved.boundingBox().contains(60f, 30f))
    }
}
