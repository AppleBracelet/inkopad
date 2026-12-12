package com.example.engine

import android.os.SystemClock
import android.view.Choreographer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Snapshot of internal software performance metrics (distinct from physical E-Ink/OLED display latency).
 */
data class PerformanceSnapshot(
    val backendName: String = "Inicializando",
    val predictionEnabled: Boolean = true,
    val touchProcessAvgUs: Int = 0,
    val touchProcessMaxUs: Int = 0,
    val softwareLatencyAvgMs: Float = 0f,
    val renderAvgMs: Float = 0f,
    val renderMaxMs: Float = 0f,
    val fps: Int = 0,
    val droppedFrames: Int = 0,
    val usedMemoryMb: Int = 0,
    val maxMemoryMb: Int = 0,
    val strokeCount: Int = 0,
    val pointCount: Int = 0,
    val incrementalCommits: Int = 0,
    val fullRebuilds: Int = 0,
    val palmRejections: Int = 0,
    val lastSaveDurationMs: Long = 0L,
    val bigmeDaemonPaintMs: Float = 0f
)

/**
 * Low-overhead optional diagnostics monitor.
 * When disabled, Choreographer tracking is detached and hot-path calls return immediately.
 */
class InkPerformanceMonitor(
    private val uptimeMillisProvider: () -> Long = {
        runCatching { SystemClock.uptimeMillis() }.getOrElse { System.nanoTime() / 1_000_000L }
    }
) {

    private val _snapshot = MutableStateFlow(PerformanceSnapshot())
    val snapshot: StateFlow<PerformanceSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var isEnabled: Boolean = false
        private set

    // Suppress UI StateFlow emissions while a stroke is actively in progress so Compose redraws
    // never contend with Bigme's EPD HAL command queue during writing.
    @Volatile
    private var isWritingActive: Boolean = false

    private val lock = Any()

    // Touch & render timing accumulators (reset every publish window)
    private var touchSamples = 0
    private var touchSumNs = 0L
    private var touchMaxNs = 0L
    private var softwareLatencySumMs = 0.0
    private var softwareLatencySamples = 0

    private var renderSamples = 0
    private var renderSumNs = 0L
    private var renderMaxNs = 0L

    // Counters
    private var incrementalCommits = 0
    private var fullRebuilds = 0
    private var palmRejections = 0
    private var lastSaveDurationMs = 0L
    private var bigmeDaemonPaintMs = 0f
    private var strokeCount = 0
    private var pointCount = 0
    private var backendName = "Canvas Incremental"
    private var predictionEnabled = true

    // Choreographer FPS / drop tracking
    private var choreographerRunning = false
    private var lastFrameNanos = 0L
    private var framesInWindow = 0
    private var fpsWindowStartNanos = 0L
    private var currentFps = 0
    private var droppedFrames = 0
    private var lastPublishUptimeMs = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isEnabled) {
                choreographerRunning = false
                return
            }
            if (lastFrameNanos > 0L) {
                val deltaNs = frameTimeNanos - lastFrameNanos
                // Count frame drop when interval exceeds 24ms (conservative across 60/90/120Hz panels)
                if (deltaNs > 24_000_000L && deltaNs < 500_000_000L) {
                    droppedFrames++
                }
            }
            lastFrameNanos = frameTimeNanos
            framesInWindow++

            if (fpsWindowStartNanos == 0L) {
                fpsWindowStartNanos = frameTimeNanos
            } else {
                val elapsedNs = frameTimeNanos - fpsWindowStartNanos
                if (elapsedNs >= 500_000_000L) {
                    currentFps = ((framesInWindow * 1_000_000_000.0) / elapsedNs).roundToInt()
                    framesInWindow = 0
                    fpsWindowStartNanos = frameTimeNanos
                    publishIfDue(force = true)
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun setWritingActive(active: Boolean) {
        val wasActive = isWritingActive
        isWritingActive = active
        if (wasActive && !active && isEnabled) {
            // Flush metrics cleanly right after pen-up so HUD updates without stalling active strokes
            publishIfDue(force = true)
        }
    }

    fun recordBigmeDaemonPaintMs(ms: Float) {
        if (!isEnabled) return
        synchronized(lock) {
            bigmeDaemonPaintMs = if (bigmeDaemonPaintMs <= 0f) ms else (bigmeDaemonPaintMs * 0.6f + ms * 0.4f)
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (isEnabled == enabled) return
        isEnabled = enabled
        if (enabled) {
            resetWindow()
            startChoreographerSafely()
            publishIfDue(force = true)
        } else {
            stopChoreographerSafely()
        }
    }

    fun recordTouchEvent(processingNanos: Long, eventTimeUptimeMs: Long) {
        if (!isEnabled) return
        val nowUptime = uptimeMillisProvider()
        val inputAgeMs = max(0L, nowUptime - eventTimeUptimeMs).toDouble()
        synchronized(lock) {
            touchSamples++
            touchSumNs += processingNanos
            if (processingNanos > touchMaxNs) touchMaxNs = processingNanos
            softwareLatencySumMs += inputAgeMs + (processingNanos / 1_000_000.0)
            softwareLatencySamples++
        }
        publishIfDue(force = false)
    }

    fun recordRenderDuration(renderNanos: Long) {
        if (!isEnabled) return
        synchronized(lock) {
            renderSamples++
            renderSumNs += renderNanos
            if (renderNanos > renderMaxNs) renderMaxNs = renderNanos
        }
        publishIfDue(force = false)
    }

    fun recordCacheUpdate(wasFullRebuild: Boolean) {
        synchronized(lock) {
            if (wasFullRebuild) fullRebuilds++ else incrementalCommits++
        }
        if (isEnabled) publishIfDue(force = false)
    }

    fun recordPalmRejection() {
        synchronized(lock) {
            palmRejections++
        }
        if (isEnabled) publishIfDue(force = false)
    }

    fun recordSaveDuration(durationMs: Long) {
        synchronized(lock) {
            lastSaveDurationMs = durationMs
        }
        if (isEnabled) publishIfDue(force = true)
    }

    fun updateEngineContext(
        backendName: String,
        predictionEnabled: Boolean,
        strokeCount: Int,
        pointCount: Int
    ) {
        synchronized(lock) {
            this.backendName = backendName
            this.predictionEnabled = predictionEnabled
            this.strokeCount = strokeCount
            this.pointCount = pointCount
        }
        if (isEnabled) publishIfDue(force = false)
    }

    fun detach() {
        isEnabled = false
        stopChoreographerSafely()
    }

    private fun startChoreographerSafely() {
        if (choreographerRunning) return
        val caps = DeviceCapabilities.detect()
        // Avoid spinning Robolectric's Compose idling loop and avoid waking E-Ink EPD HAL continuously on Bigme
        if (caps.isRobolectric || caps.isBigmeDevice) return
        runCatching {
            lastFrameNanos = 0L
            framesInWindow = 0
            fpsWindowStartNanos = 0L
            choreographerRunning = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }.onFailure {
            choreographerRunning = false
        }
    }

    private fun stopChoreographerSafely() {
        if (!choreographerRunning) return
        runCatching {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
        choreographerRunning = false
    }

    private fun resetWindow() {
        synchronized(lock) {
            touchSamples = 0
            touchSumNs = 0L
            touchMaxNs = 0L
            softwareLatencySumMs = 0.0
            softwareLatencySamples = 0
            renderSamples = 0
            renderSumNs = 0L
            renderMaxNs = 0L
            droppedFrames = 0
            currentFps = 0
        }
    }

    private fun publishIfDue(force: Boolean) {
        if (isWritingActive && !force) return
        if (isWritingActive) return
        val now = uptimeMillisProvider()
        if (!force && now - lastPublishUptimeMs < 350L) return
        lastPublishUptimeMs = now

        val runtime = Runtime.getRuntime()
        val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).toInt()
        val maxMb = (runtime.maxMemory() / (1024L * 1024L)).toInt()

        val snap = synchronized(lock) {
            val avgTouchUs = if (touchSamples > 0) ((touchSumNs / touchSamples) / 1000L).toInt() else _snapshot.value.touchProcessAvgUs
            val maxTouchUs = if (touchSamples > 0) (touchMaxNs / 1000L).toInt() else _snapshot.value.touchProcessMaxUs
            val avgLatMs = if (softwareLatencySamples > 0) {
                (softwareLatencySumMs / softwareLatencySamples).toFloat()
            } else {
                _snapshot.value.softwareLatencyAvgMs
            }
            val avgRenderMs = if (renderSamples > 0) {
                ((renderSumNs / renderSamples) / 1_000_000.0).toFloat()
            } else {
                _snapshot.value.renderAvgMs
            }
            val maxRenderMs = if (renderSamples > 0) {
                (renderMaxNs / 1_000_000.0).toFloat()
            } else {
                _snapshot.value.renderMaxMs
            }

            // Reset sliding window after sampling
            touchSamples = 0
            touchSumNs = 0L
            touchMaxNs = 0L
            softwareLatencySumMs = 0.0
            softwareLatencySamples = 0
            renderSamples = 0
            renderSumNs = 0L
            renderMaxNs = 0L

            PerformanceSnapshot(
                backendName = backendName,
                predictionEnabled = predictionEnabled,
                touchProcessAvgUs = avgTouchUs,
                touchProcessMaxUs = maxTouchUs,
                softwareLatencyAvgMs = avgLatMs,
                renderAvgMs = avgRenderMs,
                renderMaxMs = maxRenderMs,
                fps = currentFps,
                droppedFrames = droppedFrames,
                usedMemoryMb = usedMb,
                maxMemoryMb = maxMb,
                strokeCount = strokeCount,
                pointCount = pointCount,
                incrementalCommits = incrementalCommits,
                fullRebuilds = fullRebuilds,
                palmRejections = palmRejections,
                lastSaveDurationMs = lastSaveDurationMs,
                bigmeDaemonPaintMs = bigmeDaemonPaintMs
            )
        }
        _snapshot.value = snap
    }
}
