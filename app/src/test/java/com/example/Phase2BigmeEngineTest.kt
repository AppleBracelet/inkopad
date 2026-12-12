package com.example

import com.example.engine.AdaptiveStrokeSmoother
import com.example.engine.BigmeEpdBridge
import com.example.engine.DeviceCapabilities
import com.example.engine.InkPerformanceMonitor
import com.example.model.BrushKind
import com.example.model.BuiltInBrushes
import com.example.model.PenConfig
import com.example.model.PenStyle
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

    @Test
    fun zeroStabilization_preservesExactRawCoordinatesAndZigzagCorners() {
        val smoother = AdaptiveStrokeSmoother()
        val rawZigzag = listOf(
            0f to 0f,
            18f to 0f,
            18f to 22f,
            36f to 2f,
            38f to 24f,
            38.2f to 24.1f // final short tip must be preserved when forceInclude=true
        )
        val first = smoother.reset(rawZigzag[0].first, rawZigzag[0].second, 0.7f, 0L, isStylus = true)
        assertEquals(0f, first.x, 0.0001f)
        assertEquals(0f, first.y, 0.0001f)

        for (i in 1 until rawZigzag.size) {
            val isLast = i == rawZigzag.lastIndex
            val sample = smoother.processSample(
                rawWorldX = rawZigzag[i].first,
                rawWorldY = rawZigzag[i].second,
                rawPressure = 0.7f,
                timestampMs = i * 5L,
                isStylus = true,
                density = 2f,
                zoomScale = 1f,
                stabilizationPercent = 0,
                forceInclude = isLast
            )
            assertNotNull("Sample $i should not be dropped", sample)
            assertEquals("X must stay exact at 0% stabilization", rawZigzag[i].first, sample!!.point.x, 0.0001f)
            assertEquals("Y must stay exact at 0% stabilization", rawZigzag[i].second, sample.point.y, 0.0001f)
        }
    }

    @Test
    fun stabilizationSlider_scalesMonotonicallyAndDefaultPenIsRaw() {
        val defaults = PenConfig().activePenTuning()
        assertEquals(0, defaults.stabilizationPercent)
        assertEquals(0, defaults.smoothingPercent)

        val rawSmoother = AdaptiveStrokeSmoother()
        rawSmoother.reset(0f, 0f, 0.7f, 0L, isStylus = true)
        val rawStep = rawSmoother.processSample(20f, 0f, 0.7f, 5L, true, 2f, 1f, stabilizationPercent = 0)!!

        val heavySmoother = AdaptiveStrokeSmoother()
        heavySmoother.reset(0f, 0f, 0.7f, 0L, isStylus = true)
        val heavyStep = heavySmoother.processSample(20f, 0f, 0.7f, 5L, true, 2f, 1f, stabilizationPercent = 100)!!

        assertEquals(20f, rawStep.point.x, 0.001f)
        assertTrue("100% stabilization should lag behind raw coordinate (< 15f), got ${heavyStep.point.x}", heavyStep.point.x < 15f)
    }

    @Test
    fun builtInBrushSuite_containsAll11DistinctBrushes() {
        assertEquals(11, BuiltInBrushes.ALL.size)
        assertEquals(BrushKind.entries.toSet(), BuiltInBrushes.ALL.map { it.kind }.toSet())
        val ballpoint = BuiltInBrushes.forKind(BrushKind.BALLPOINT_PEN)
        assertEquals(0, ballpoint.smoothingPercent)
        assertEquals(0, ballpoint.stabilizationPercent)
    }

    @Test
    fun holdEndPressure_raisesPinchedTipsWithoutLoweringBody() {
        val pts = mutableListOf(
            com.example.model.StrokePoint(0f, 0f, 0.25f),
            com.example.model.StrokePoint(10f, 0f, 0.40f),
            com.example.model.StrokePoint(20f, 0f, 0.80f),
            com.example.model.StrokePoint(30f, 0f, 0.85f),
            com.example.model.StrokePoint(40f, 0f, 0.82f),
            com.example.model.StrokePoint(50f, 0f, 0.30f),
            com.example.model.StrokePoint(60f, 0f, 0.20f)
        )
        AdaptiveStrokeSmoother.holdEndPressure(pts, holdCount = 2)
        assertEquals(0.80f, pts[0].pressure, 0.001f)
        assertEquals(0.80f, pts[1].pressure, 0.001f)
        assertEquals(0.85f, pts[3].pressure, 0.001f)
        assertEquals(0.82f, pts[5].pressure, 0.001f)
        assertEquals(0.82f, pts[6].pressure, 0.001f)
    }

    @Test
    fun emaByArc_preservesExactEndpointsAndPassesThroughWhenLambdaZero() {
        val raw = listOf(
            com.example.model.StrokePoint(0f, 0f, 0.8f),
            com.example.model.StrokePoint(10f, 2f, 0.8f),
            com.example.model.StrokePoint(20f, -2f, 0.8f),
            com.example.model.StrokePoint(30f, 0f, 0.8f)
        )
        assertEquals(raw, AdaptiveStrokeSmoother.emaByArc(raw, 0.0))
        val smoothed = AdaptiveStrokeSmoother.emaByArc(raw, 4.0)
        assertEquals(raw.size, smoothed.size)
        assertEquals(raw.first().x, smoothed.first().x, 0.0001f)
        assertEquals(raw.last().x, smoothed.last().x, 0.0001f)
        assertEquals(raw.last().y, smoothed.last().y, 0.0001f)
    }

    @Test
    fun svgDocumentCodec_preservesArtisticBrushSnapshotsOpacityAndStylusMetadata() {
        val watercolor = com.example.model.BuiltInBrushes.forKind(BrushKind.WATERCOLOR).copy(
            colorArgb = 0xFF1E5AA8L,
            baseSizeDp = 18.5f,
            opacity = 0.62f,
            flow = 0.48f,
            hardness = 0.25f,
            textureStrength = 0.82f,
            scatter = 0.17f
        )
        val charcoal = com.example.model.BuiltInBrushes.forKind(BrushKind.CHARCOAL).copy(
            colorArgb = 0xFF222222L,
            baseSizeDp = 12f,
            opacity = 0.78f,
            flow = 0.65f,
            tiltSensitivity = 0.90f
        )
        val strokes = listOf(
            com.example.model.InkStroke(
                id = "wc-1",
                points = listOf(
                    com.example.model.StrokePoint(10f, 20f, 0.45f, tilt = 0.32f, orientation = 1.15f, timestampMs = 100L),
                    com.example.model.StrokePoint(45f, 38f, 0.85f, tilt = 0.41f, orientation = 1.20f, timestampMs = 116L)
                ),
                colorArgb = watercolor.colorArgb,
                widthDp = watercolor.baseSizeDp,
                usePressure = true,
                opacity = watercolor.opacity,
                brushStyle = com.example.model.ArtisticBrushStyle.WATERCOLOR,
                brushSnapshot = watercolor,
                brushEngineVersion = watercolor.engineVersion,
                smoothingPercent = 18
            ),
            com.example.model.InkStroke(
                id = "ch-1",
                points = listOf(
                    com.example.model.StrokePoint(5f, 5f, 0.6f, tilt = 0.75f, orientation = 0.5f, timestampMs = 200L),
                    com.example.model.StrokePoint(50f, 60f, 0.7f, tilt = 0.80f, orientation = 0.55f, timestampMs = 212L)
                ),
                colorArgb = charcoal.colorArgb,
                widthDp = charcoal.baseSizeDp,
                usePressure = true,
                opacity = charcoal.opacity,
                brushStyle = com.example.model.ArtisticBrushStyle.CHARCOAL,
                brushSnapshot = charcoal,
                brushEngineVersion = charcoal.engineVersion,
                smoothingPercent = 0
            )
        )
        val doc = com.example.codec.InkopadDocument(
            documentId = "test-artistic-doc",
            title = "Watercolor Test",
            pages = listOf(com.example.model.DocumentPage(strokes = strokes))
        )

        val svg = com.example.codec.SvgDocumentCodec.encodeToSvg(doc)
        val decoded = com.example.codec.SvgDocumentCodec.decodeFromSvg(svg)
        assertNotNull("Decoded SVG document must not be null", decoded)
        val restored = decoded!!.pages.first().strokes
        assertEquals(2, restored.size)

        val wc = restored[0]
        assertEquals("wc-1", wc.id)
        assertEquals(0.62f, wc.opacity, 0.002f)
        assertEquals(18, wc.smoothingPercent)
        val wcSnap = wc.brushSnapshot
        assertNotNull("brushSnapshot must survive SVG save/reload", wcSnap)
        assertEquals(BrushKind.WATERCOLOR, wcSnap!!.kind)
        assertEquals(0.48f, wcSnap.flow, 0.002f)
        assertEquals(0.82f, wcSnap.textureStrength, 0.002f)
        assertEquals(0.17f, wcSnap.scatter, 0.002f)
        assertEquals(0.32f, wc.points[0].tilt, 0.002f)
        assertEquals(1.15f, wc.points[0].orientation, 0.002f)
        assertEquals(100L, wc.points[0].timestampMs)

        val ch = restored[1]
        val chSnap = ch.brushSnapshot
        assertNotNull(chSnap)
        assertEquals(BrushKind.CHARCOAL, chSnap!!.kind)
        assertEquals(0.78f, ch.opacity, 0.002f)
        assertEquals(0.65f, chSnap.flow, 0.002f)
        assertEquals(0.90f, chSnap.tiltSensitivity, 0.002f)
        assertEquals(0.75f, ch.points[0].tilt, 0.002f)
    }
}
