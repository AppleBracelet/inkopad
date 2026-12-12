package com.example

import com.example.engine.AdaptiveStrokeSmoother
import com.example.engine.DryLayerCache
import com.example.engine.InkPerformanceMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase1EngineTest {

    @Test
    fun adaptiveSmoother_preservesSharp90DegreeCornerWithMinimalDeviation() {
        val smoother = AdaptiveStrokeSmoother()
        smoother.reset(0f, 0f, rawPressure = 0.8f, timestampMs = 0L, isStylus = true)

        // Move horizontally to (100, 0)
        val p1 = smoother.processSample(50f, 0f, 0.8f, 16L, isStylus = true, density = 2f, zoomScale = 1f)
        val p2 = smoother.processSample(100f, 0f, 0.8f, 32L, isStylus = true, density = 2f, zoomScale = 1f)
        assertNotNull(p1)
        assertNotNull(p2)

        // Sharp 90-degree turn straight down to (100, 50)
        val corner = smoother.processSample(100f, 50f, 0.8f, 48L, isStylus = true, density = 2f, zoomScale = 1f)
        assertNotNull(corner)
        // Because cornerFactor boosts alpha to 1.0 on a 90 deg bend, Y must closely hit 50f without corner rounding
        assertTrue("Expected sharp corner Y near 50f, got ${corner!!.point.y}", corner.point.y >= 46f)
        assertTrue("Expected sharp corner X near 100f, got ${corner.point.x}", abs(corner.point.x - 100f) <= 6f)
    }

    @Test
    fun adaptiveSmoother_tracksSlowSmallWritingAccurately() {
        val smoother = AdaptiveStrokeSmoother()
        smoother.reset(10f, 10f, rawPressure = 0.6f, timestampMs = 0L, isStylus = true)

        // Very tiny micro-step below threshold is filtered out
        val noise = smoother.processSample(10.3f, 10.2f, 0.6f, 10L, isStylus = true, density = 2f, zoomScale = 1f)
        assertNull(noise)

        // Slow, deliberate 2px stylus stroke (~1dp over 50ms => very low speed) should pass accurately
        val slow = smoother.processSample(12.0f, 10.0f, 0.6f, 50L, isStylus = true, density = 2f, zoomScale = 1f)
        assertNotNull(slow)
        assertTrue("Slow stylus point should track tip closely", abs(slow!!.point.x - 12.0f) < 0.25f)
    }

    @Test
    fun adaptiveSmoother_appliesFingerPressureFallbackSmoothly() {
        val smoother = AdaptiveStrokeSmoother()
        val start = smoother.reset(0f, 0f, rawPressure = 1f, timestampMs = 0L, isStylus = false)
        assertEquals(0.96f, start.pressure, 0.01f)

        val move = smoother.processSample(20f, 0f, rawPressure = 1f, timestampMs = 16L, isStylus = false, density = 2f, zoomScale = 1f)
        assertNotNull(move)
        assertTrue(move!!.point.pressure in 0.55f..1.15f)
    }

    @Test
    fun dryLayerCache_detectsPureIncrementalAppendVsUndoAndErase() {
        val prev = listOf("s1", "s2")
        val afterNewStroke = listOf("s1", "s2", "s3")
        val afterUndo = listOf("s1")
        val afterEraseMiddle = listOf("s1", "s3")

        // Pure append of already incrementally drawn stroke -> skips full rebuild!
        assertTrue(
            DryLayerCache.isPureIncrementalAppend(
                previousIds = prev,
                newIds = afterNewStroke,
                incrementalIds = setOf("s3")
            )
        )

        // Append of unknown stroke (e.g. redo/duplicate) -> must rebuild!
        assertFalse(
            DryLayerCache.isPureIncrementalAppend(
                previousIds = prev,
                newIds = afterNewStroke,
                incrementalIds = emptySet()
            )
        )

        // Undo or erase -> must rebuild!
        assertFalse(DryLayerCache.isPureIncrementalAppend(prev, afterUndo, setOf("s3")))
        assertFalse(DryLayerCache.isPureIncrementalAppend(prev, afterEraseMiddle, setOf("s3")))
    }

    @Test
    fun performanceMonitor_tracksCacheSaveAndPalmCounters() {
        val monitor = InkPerformanceMonitor()
        monitor.recordCacheUpdate(wasFullRebuild = false)
        monitor.recordCacheUpdate(wasFullRebuild = false)
        monitor.recordCacheUpdate(wasFullRebuild = true)
        monitor.recordPalmRejection()
        monitor.recordSaveDuration(42L)
        monitor.updateEngineContext(
            backendName = "FrontBuffer API 29+",
            predictionEnabled = true,
            strokeCount = 12,
            pointCount = 480
        )

        // Enabling forces a snapshot publish
        monitor.setEnabled(true)
        val snap = monitor.snapshot.value
        assertEquals("FrontBuffer API 29+", snap.backendName)
        assertEquals(2, snap.incrementalCommits)
        assertEquals(1, snap.fullRebuilds)
        assertEquals(1, snap.palmRejections)
        assertEquals(42L, snap.lastSaveDurationMs)
        assertEquals(12, snap.strokeCount)
        assertEquals(480, snap.pointCount)
        monitor.detach()
    }
}
