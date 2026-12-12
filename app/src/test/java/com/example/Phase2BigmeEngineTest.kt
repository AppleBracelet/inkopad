package com.example

import com.example.engine.AdaptiveStrokeSmoother
import com.example.engine.BigmeEpdBridge
import com.example.engine.DeviceCapabilities
import com.example.engine.InkPerformanceMonitor
import com.example.ui.canvas.InkStrokeRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2BigmeEngineTest {

    @Test
    fun bigmeEpdBridge_probesSafelyWithoutCrashingOnGenericJvm() {
        val report = BigmeEpdBridge.probeStaticCapabilities(
            activeBackendName = "Canvas Incremental",
            connectionStatus = "No es dispositivo Bigme",
            daemonEventsCount = 0
        )
        assertFalse(report.handwrittenClientFound)
        assertFalse(report.xrzEinkManagerFound)
        val text = report.toCopyableText()
        assertTrue(text.contains("Diagnóstico Inkopad E-Ink / Bigme"))
        assertTrue(text.contains("Canvas Incremental"))
    }

    @Test
    fun adaptiveSmoother_dampsCapacitiveStylusPressureSpikes() {
        val smoother = AdaptiveStrokeSmoother()
        // Some active capacitive pens briefly emit 0.0f pressure at initial contact
        val start = smoother.reset(0f, 0f, rawPressure = 0.0f, timestampMs = 0L, isStylus = true)
        assertTrue("Initial 0 pressure should normalize to sensible baseline", start.pressure >= 0.5f)

        // Sudden spike to max pressure in a single sample must be rate-clamped to avoid ink blobs
        val next = smoother.processSample(
            rawWorldX = 10f,
            rawWorldY = 0f,
            rawPressure = 1.4f,
            timestampMs = 8L,
            isStylus = true,
            density = 2f,
            zoomScale = 1f
        )
        assertNotNull(next)
        val delta = next!!.point.pressure - start.pressure
        assertTrue("Single-step pressure jump ($delta) should be damped <= 0.16", delta <= 0.16f)
    }

    @Test
    fun performanceMonitor_suppressesUiSnapshotUpdatesDuringActiveStroke() {
        var fakeTime = 1000L
        val monitor = InkPerformanceMonitor(uptimeMillisProvider = { fakeTime })
        monitor.setEnabled(true)

        val beforeCount = monitor.snapshot.value.incrementalCommits
        monitor.setWritingActive(true)
        fakeTime += 500L
        monitor.recordCacheUpdate(wasFullRebuild = false)
        monitor.recordBigmeDaemonPaintMs(7.5f)

        // Snapshot MUST stay frozen while writing is active (prevents EPD HAL UI-compose contention!)
        assertEquals(beforeCount, monitor.snapshot.value.incrementalCommits)

        // Lifting the pen flushes the accumulated metrics cleanly
        fakeTime += 20L
        monitor.setWritingActive(false)
        assertEquals(beforeCount + 1, monitor.snapshot.value.incrementalCommits)
        assertEquals(7.5f, monitor.snapshot.value.bigmeDaemonPaintMs, 0.01f)
        monitor.detach()
    }

    @Test
    fun adaptiveSmoother_velocityLookaheadIsBoundedAndTransient() {
        val smoother = AdaptiveStrokeSmoother()
        smoother.reset(0f, 0f, rawPressure = 0.8f, timestampMs = 0L, isStylus = true)
        // Stationary single point produces no prediction
        assertNull(smoother.predictTransientPoint(lookaheadMs = 10f, minDistWorld = 2f, maxDistWorld = 32f))

        // Fast horizontal swipe (40px in 8ms = 5px/ms -> 10ms lookahead = 50px, must cap at 32px)
        val moved = smoother.processSample(
            rawWorldX = 40f,
            rawWorldY = 0f,
            rawPressure = 0.8f,
            timestampMs = 8L,
            isStylus = true,
            density = 2f,
            zoomScale = 1f
        )
        assertNotNull(moved)
        val predicted = smoother.predictTransientPoint(lookaheadMs = 10f, minDistWorld = 2f, maxDistWorld = 32f)
        assertNotNull(predicted)
        val aheadX = predicted!!.x - moved!!.point.x
        assertTrue("Predicted tip should move forward (+X), got $aheadX", aheadX > 2f)
        assertTrue("Predicted tip must respect maxDistWorld cap (32f), got $aheadX", aheadX <= 32.1f)
    }

    @Test
    fun bigmeEpdBridge_constantsAndHardwareRefreshFallbackSafelyOnNonBigme() {
        assertEquals(4, BigmeEpdBridge.EINK_GC16_MODE)
        assertEquals(132, BigmeEpdBridge.EINK_GU16_MODE)
        assertEquals(178, BigmeEpdBridge.EINK_DEFAULT_MODE)
        assertEquals(1029, BigmeEpdBridge.EINK_HANDWRITE_MODE)
        // On generic JVM / non-Bigme hardware, triggerHardwareFullRefresh returns false cleanly (no crash)
        assertFalse(BigmeEpdBridge.triggerHardwareFullRefresh(null))
        assertFalse(DeviceCapabilities.detect().isBigmeDevice)
    }

    @Test
    fun liveIonPressureMultiplier_matchesCanonicalRendererCurve() {
        assertEquals(1f, InkStrokeRenderer.inkWeightFactor(0.2f, usePressure = false), 0.001f)
        val light = InkStrokeRenderer.inkWeightFactor(0.2f, usePressure = true)
        val heavy = InkStrokeRenderer.inkWeightFactor(0.95f, usePressure = true)
        assertTrue("Heavy pressure ($heavy) should produce wider live stroke than light ($light)", heavy > light)
    }
}
