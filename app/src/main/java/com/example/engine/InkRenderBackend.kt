package com.example.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.annotation.RequiresApi
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.ui.canvas.InkStrokeRenderer
import kotlin.math.floor
import kotlin.math.ceil

enum class InkBackendType(val displayName: String) {
    FRONT_BUFFERED_ANDROID("FrontBuffer API 29+"),
    DIRECT_SURFACE_EINK("Direct Surface E-Ink"),
    CANVAS_INCREMENTAL_FALLBACK("Canvas Incremental"),
    BIGME_EINK_NATIVE("Bigme E-Ink Nativo")
}

/**
 * Immutable front-buffer command dispatched from the UI thread to the render thread.
 */
data class FrontBufferDrawCommand(
    val previousEraseRectScreen: RectF?,
    val realBatchPoints: List<StrokePoint>,
    val previousTotalPointCount: Int,
    val realTailStart: StrokePoint?,
    val realTailEnd: StrokePoint?,
    val predictedPoint: StrokePoint?,
    val colorArgb: Long,
    val widthDp: Float,
    val usePressure: Boolean,
    val penStyle: PenStyle,
    val nibAngleDeg: Float,
    val opacity: Float = 1f,
    val isHighlighter: Boolean = false,
    val density: Float,
    val zoomScale: Float,
    val panX: Float,
    val panY: Float,
    val smoothingPercent: Int = 15
)

/**
 * Scene renderer callback implemented by the host view so each backend can render
 * the persistent multi-buffered scene (committed layer + overlays) cleanly.
 */
interface InkSceneDrawer {
    fun drawPersistentScene(canvas: Canvas, width: Int, height: Int, includeActiveWetLayer: Boolean)

    /**
     * Fast sub-rectangle redraw used by [DirectSurfaceBackend] so steady-state handwriting
     * blits ONLY the tiny dirty rectangle around the pen tip instead of copying the full screen.
     */
    fun drawWetSceneInDirtyRect(canvas: Canvas, width: Int, height: Int, dirtyRect: Rect) {
        canvas.save()
        canvas.clipRect(dirtyRect)
        drawPersistentScene(canvas, width, height, includeActiveWetLayer = true)
        canvas.restore()
    }
}

/**
 * Pluggable rendering backend abstraction.
 * Phase 1 provides FrontBufferedSurfaceBackend (Android API 29+) and IncrementalCanvasBackend.
 * Phase 2 can implement a Bigme E-Ink adapter behind this exact same contract.
 */
interface InkRenderBackend {
    val backendType: InkBackendType
    val view: View

    fun requestMultiBufferRedraw(dirtyScreenRect: Rect? = null)
    fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?)
    fun commitWetStroke()
    fun cancelWetStroke()
    fun onUiOverlayVisibilityChanged(overlayOpen: Boolean) = Unit
    fun onHostWindowFocusChanged(hasFocus: Boolean) = Unit
    fun release()
}

/**
 * Hardware low-latency backend using Jetpack Graphics Core's CanvasFrontBufferedRenderer (API 29+).
 * Draws live strokes and temporary motion-predicted tips directly onto the front buffer
 * while keeping committed dry strokes cached O(1) in DryLayerCache.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class FrontBufferedSurfaceBackend(
    context: Context,
    private val cache: DryLayerCache,
    private val sceneDrawer: InkSceneDrawer,
    private val perfMonitor: InkPerformanceMonitor
) : InkRenderBackend {

    override val backendType: InkBackendType = InkBackendType.FRONT_BUFFERED_ANDROID

    private val surfaceView = SurfaceView(context).apply {
        // Keep Compose overlays (popovers, dialogs, zoom controls, HUD) cleanly above the SurfaceView.
        setZOrderOnTop(false)
    }

    override val view: View get() = surfaceView

    // Dedicated renderer instance owned exclusively by the CanvasFrontBufferedRenderer render thread.
    private val renderThreadStrokeRenderer = InkStrokeRenderer()
    private val restoreSrcRect = Rect()
    private val restoreDstRect = Rect()

    @Volatile
    private var frontBufferedRenderer: CanvasFrontBufferedRenderer<FrontBufferDrawCommand>? = null

    @Volatile
    private var isSurfaceReady = false

    @Volatile
    private var needsRendererRecovery = false

    private val callback = object : CanvasFrontBufferedRenderer.Callback<FrontBufferDrawCommand> {

        override fun onDrawFrontBufferedLayer(
            canvas: Canvas,
            bufferWidth: Int,
            bufferHeight: Int,
            param: FrontBufferDrawCommand
        ) {
            val startNs = System.nanoTime()
            synchronized(cache.lock) {
                // 1. Erase previous transient predicted tip + tail region and restore real active ink under it
                param.previousEraseRectScreen?.let { eraseRect ->
                    val l = floor(eraseRect.left).toInt().coerceIn(0, bufferWidth)
                    val t = floor(eraseRect.top).toInt().coerceIn(0, bufferHeight)
                    val r = ceil(eraseRect.right).toInt().coerceIn(0, bufferWidth)
                    val b = ceil(eraseRect.bottom).toInt().coerceIn(0, bufferHeight)
                    if (r > l && b > t) {
                        canvas.save()
                        canvas.clipRect(l, t, r, b)
                        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        cache.activeBitmap?.let { abmp ->
                            restoreSrcRect.set(l, t, r, b)
                            restoreDstRect.set(l, t, r, b)
                            canvas.drawBitmap(abmp, restoreSrcRect, restoreDstRect, null)
                        }
                        canvas.restore()
                    }
                }

                // 2. Render newly arrived real stroke increment(s) onto activeBitmap (persistent wet ink) AND front buffer
                if (param.realBatchPoints.isNotEmpty()) {
                    cache.activeCanvas?.let { ac ->
                        ac.save()
                        ac.translate(param.panX, param.panY)
                        ac.scale(param.zoomScale, param.zoomScale)
                        renderThreadStrokeRenderer.drawIncrementalBatch(
                            canvas = ac,
                            batchPoints = param.realBatchPoints,
                            previousTotalCount = param.previousTotalPointCount,
                            colorArgb = param.colorArgb,
                            widthDp = param.widthDp,
                            usePressure = param.usePressure,
                            penStyle = param.penStyle,
                            nibAngleDeg = param.nibAngleDeg,
                            density = param.density,
                            opacity = param.opacity,
                            smoothingPercent = param.smoothingPercent
                        )
                        ac.restore()
                    }

                    canvas.save()
                    canvas.translate(param.panX, param.panY)
                    canvas.scale(param.zoomScale, param.zoomScale)
                    renderThreadStrokeRenderer.drawIncrementalBatch(
                        canvas = canvas,
                        batchPoints = param.realBatchPoints,
                        previousTotalCount = param.previousTotalPointCount,
                        colorArgb = param.colorArgb,
                        widthDp = param.widthDp,
                        usePressure = param.usePressure,
                        penStyle = param.penStyle,
                        nibAngleDeg = param.nibAngleDeg,
                        density = param.density,
                        opacity = param.opacity
                    )
                    canvas.restore()
                }

                // 3. Render transient real tail + optional predicted tip ONLY onto front buffer (never saved!)
                if (param.realTailStart != null && param.realTailEnd != null) {
                    canvas.save()
                    canvas.translate(param.panX, param.panY)
                    canvas.scale(param.zoomScale, param.zoomScale)

                    renderThreadStrokeRenderer.drawTailSegment(
                        canvas = canvas,
                        prev = param.realTailStart,
                        end = param.realTailEnd,
                        colorArgb = param.colorArgb,
                        widthDp = param.widthDp,
                        usePressure = param.usePressure,
                        penStyle = param.penStyle,
                        nibAngleDeg = param.nibAngleDeg,
                        density = param.density,
                        opacity = param.opacity
                    )

                    param.predictedPoint?.let { predicted ->
                        renderThreadStrokeRenderer.drawDirectTail(
                            canvas = canvas,
                            start = param.realTailEnd,
                            end = predicted,
                            colorArgb = param.colorArgb,
                            widthDp = param.widthDp,
                            usePressure = param.usePressure,
                            penStyle = param.penStyle,
                            nibAngleDeg = param.nibAngleDeg,
                            density = param.density,
                            opacity = param.opacity
                        )
                    }
                    canvas.restore()
                }
            }
            perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
        }

        override fun onDrawMultiBufferedLayer(
            canvas: Canvas,
            bufferWidth: Int,
            bufferHeight: Int,
            params: Collection<FrontBufferDrawCommand>
        ) {
            val startNs = System.nanoTime()
            sceneDrawer.drawPersistentScene(
                canvas = canvas,
                width = bufferWidth,
                height = bufferHeight,
                includeActiveWetLayer = false
            )
            perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
        }
    }

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            ensureRendererInitialized()
            requestMultiBufferRedraw()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            isSurfaceReady = width > 0 && height > 0
            ensureRendererInitialized()
            requestMultiBufferRedraw()
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            releaseRendererOnly()
        }
    }

    init {
        surfaceView.holder.addCallback(holderCallback)
    }

    private fun ensureRendererInitialized() {
        if (frontBufferedRenderer == null && isSurfaceReady) {
            runCatching {
                frontBufferedRenderer = CanvasFrontBufferedRenderer(surfaceView, callback)
            }
        }
    }

    override fun onUiOverlayVisibilityChanged(overlayOpen: Boolean) {
        if (overlayOpen) {
            // Release front-buffer SurfaceControl cleanly while a ModalBottomSheet / Dialog occludes the SurfaceView
            // to prevent MediaTek/Android 14 SurfaceControl front-buffer stalls after closing Settings.
            needsRendererRecovery = true
            releaseRendererOnly()
        } else if (isSurfaceReady && needsRendererRecovery) {
            needsRendererRecovery = false
            ensureRendererInitialized()
            requestMultiBufferRedraw()
        }
    }

    override fun onHostWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) {
            needsRendererRecovery = true
            releaseRendererOnly()
        } else if (isSurfaceReady && (needsRendererRecovery || frontBufferedRenderer == null)) {
            needsRendererRecovery = false
            ensureRendererInitialized()
            requestMultiBufferRedraw()
        }
    }

    override fun requestMultiBufferRedraw(dirtyScreenRect: Rect?) {
        if (!isSurfaceReady) return
        ensureRendererInitialized()
        runCatching {
            frontBufferedRenderer?.renderMultiBufferedLayer(emptyList())
        }
    }

    override fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?) {
        if (!isSurfaceReady) return
        ensureRendererInitialized()
        runCatching {
            frontBufferedRenderer?.renderFrontBufferedLayer(command)
        }
    }

    override fun commitWetStroke() {
        if (!isSurfaceReady) return
        runCatching {
            frontBufferedRenderer?.commit()
        }
    }

    override fun cancelWetStroke() {
        if (!isSurfaceReady) return
        runCatching {
            frontBufferedRenderer?.cancel()
            frontBufferedRenderer?.renderMultiBufferedLayer(emptyList())
        }
    }

    private fun releaseRendererOnly() {
        val current = frontBufferedRenderer
        frontBufferedRenderer = null
        if (current != null) {
            runCatching { current.release(cancelPending = true) }
        }
    }

    override fun release() {
        surfaceView.holder.removeCallback(holderCallback)
        isSurfaceReady = false
        releaseRendererOnly()
    }
}

/**
 * Reliable fallback / A-B comparison backend using a standard View with DryLayerCache
 * and partial dirty-rect invalidation. Works on all Android versions and JVM/Robolectric tests.
 */
class IncrementalCanvasBackend(
    context: Context,
    private val cache: DryLayerCache,
    private val sceneDrawer: InkSceneDrawer,
    private val perfMonitor: InkPerformanceMonitor
) : InkRenderBackend {

    override val backendType: InkBackendType = InkBackendType.CANVAS_INCREMENTAL_FALLBACK

    private val strokeRenderer = InkStrokeRenderer()

    private val canvasView = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return
            val startNs = System.nanoTime()
            sceneDrawer.drawPersistentScene(
                canvas = canvas,
                width = width,
                height = height,
                includeActiveWetLayer = true
            )
            perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
        }
    }

    override val view: View get() = canvasView

    override fun requestMultiBufferRedraw(dirtyScreenRect: Rect?) {
        invalidatePartialOrFull(dirtyScreenRect)
    }

    override fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?) {
        // Draw newly arrived real span(s) onto activeBitmap immediately so onDraw only blits bitmaps + tail
        // (skip activeBitmap for Highlighter / Artistic Brush which render via wet_special directly)
        if (!command.isHighlighter && command.realBatchPoints.isNotEmpty()) {
            synchronized(cache.lock) {
                cache.activeCanvas?.let { ac ->
                    ac.save()
                    ac.translate(command.panX, command.panY)
                    ac.scale(command.zoomScale, command.zoomScale)
                    strokeRenderer.drawIncrementalBatch(
                        canvas = ac,
                        batchPoints = command.realBatchPoints,
                        previousTotalCount = command.previousTotalPointCount,
                        colorArgb = command.colorArgb,
                        widthDp = command.widthDp,
                        usePressure = command.usePressure,
                        penStyle = command.penStyle,
                        nibAngleDeg = command.nibAngleDeg,
                        density = command.density,
                        opacity = command.opacity,
                        smoothingPercent = command.smoothingPercent
                    )
                    ac.restore()
                }
            }
        }
        invalidatePartialOrFull(dirtyScreenRect)
    }

    override fun commitWetStroke() {
        canvasView.invalidate()
    }

    override fun cancelWetStroke() {
        canvasView.invalidate()
    }

    @Suppress("DEPRECATION")
    private fun invalidatePartialOrFull(dirtyScreenRect: Rect?) {
        if (dirtyScreenRect != null && !dirtyScreenRect.isEmpty) {
            canvasView.invalidate(
                dirtyScreenRect.left,
                dirtyScreenRect.top,
                dirtyScreenRect.right,
                dirtyScreenRect.bottom
            )
        } else {
            canvasView.invalidate()
        }
    }

    override fun release() = Unit
}

/**
 * Low-latency, low-CPU direct SurfaceView backend designed specifically for E-Ink & lower-power
 * Bigme devices using 100% public Android SDK APIs (`SurfaceHolder.lockCanvas(dirtyRect)`).
 *
 * Advantages over standard `View.invalidate`:
 * - Bypasses Android's ViewRootImpl traversal and Compose layout pass during active writing.
 * - Truly updates ONLY the tiny dirty rectangle (~50-80px) around the pen tip on each MotionEvent,
 *   cutting pixel copy bandwidth by >95% on modest E-Ink CPUs.
 * - Does not use GPU SurfaceControl FrontBuffer, avoiding MediaTek/Android 14 dialog freeze stalls.
 */
class DirectSurfaceBackend(
    context: Context,
    private val cache: DryLayerCache,
    private val sceneDrawer: InkSceneDrawer,
    private val perfMonitor: InkPerformanceMonitor
) : InkRenderBackend {

    override val backendType: InkBackendType = InkBackendType.DIRECT_SURFACE_EINK

    private val strokeRenderer = InkStrokeRenderer()
    private val surfaceLock = Any()
    private val partialLockRect = Rect()

    private val surfaceView = SurfaceView(context).apply {
        // Keep Compose popovers, dialogs, and sheets cleanly above the SurfaceView
        setZOrderOnTop(false)
    }

    override val view: View get() = surfaceView

    @Volatile
    private var isSurfaceReady = false

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    // Tracks remaining full-frame draws needed after a layout/pan/commit so triple-buffered
    // Android 14 surfaces always keep all 3 back buffers synchronized before partial dirty-rect locks.
    private var fullFrameWarmupRemaining = 3

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            fullFrameWarmupRemaining = 3
            BigmeEpdBridge.setSurfaceViewRefreshMode(surfaceView, BigmeEpdBridge.EINK_HANDWRITE_MODE)
            drawFullSurfaceNow()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            surfaceWidth = width
            surfaceHeight = height
            isSurfaceReady = width > 0 && height > 0
            fullFrameWarmupRemaining = 3
            drawFullSurfaceNow()
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            BigmeEpdBridge.setSurfaceViewRefreshMode(surfaceView, BigmeEpdBridge.EINK_DEFAULT_MODE)
            synchronized(surfaceLock) {
                isSurfaceReady = false
            }
        }
    }

    init {
        surfaceView.holder.addCallback(holderCallback)
    }

    override fun requestMultiBufferRedraw(dirtyScreenRect: Rect?) {
        fullFrameWarmupRemaining = 3
        drawFullSurfaceNow()
    }

    override fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?) {
        val startNs = System.nanoTime()
        // 1. Append newly arrived real segment(s) onto activeBitmap (O(1), skip for live highlighter)
        if (!command.isHighlighter && command.realBatchPoints.isNotEmpty()) {
            synchronized(cache.lock) {
                cache.activeCanvas?.let { ac ->
                    ac.save()
                    ac.translate(command.panX, command.panY)
                    ac.scale(command.zoomScale, command.zoomScale)
                    strokeRenderer.drawIncrementalBatch(
                        canvas = ac,
                        batchPoints = command.realBatchPoints,
                        previousTotalCount = command.previousTotalPointCount,
                        colorArgb = command.colorArgb,
                        widthDp = command.widthDp,
                        usePressure = command.usePressure,
                        penStyle = command.penStyle,
                        nibAngleDeg = command.nibAngleDeg,
                        density = command.density,
                        opacity = command.opacity,
                        smoothingPercent = command.smoothingPercent
                    )
                    ac.restore()
                }
            }
        }

        // 2. Immediately push ONLY the tiny dirty rect directly to the SurfaceView buffer
        synchronized(surfaceLock) {
            if (!isSurfaceReady || surfaceWidth <= 0 || surfaceHeight <= 0) return
            val holder = surfaceView.holder
            // Full-frame draw for Highlighter/Artistic Brush prevents triple-buffer dirty-rect flicker
            if (command.isHighlighter || dirtyScreenRect == null || dirtyScreenRect.isEmpty || fullFrameWarmupRemaining > 0) {
                drawFullSurfaceLocked(holder)
                if (fullFrameWarmupRemaining > 0) fullFrameWarmupRemaining--
            } else {
                partialLockRect.set(
                    (dirtyScreenRect.left - 4).coerceIn(0, surfaceWidth),
                    (dirtyScreenRect.top - 4).coerceIn(0, surfaceHeight),
                    (dirtyScreenRect.right + 4).coerceIn(0, surfaceWidth),
                    (dirtyScreenRect.bottom + 4).coerceIn(0, surfaceHeight)
                )
                if (partialLockRect.isEmpty) return
                var canvas: Canvas? = null
                try {
                    // Android mutates partialLockRect in-place if the buffer requires a wider region
                    canvas = holder.lockCanvas(partialLockRect)
                    if (canvas != null) {
                        sceneDrawer.drawWetSceneInDirtyRect(
                            canvas = canvas,
                            width = surfaceWidth,
                            height = surfaceHeight,
                            dirtyRect = partialLockRect
                        )
                    }
                } catch (_: Exception) {
                    // Surface may be tearing down during rotation/close; safely ignore
                } finally {
                    if (canvas != null) {
                        runCatching { holder.unlockCanvasAndPost(canvas) }
                    }
                }
            }
        }
        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    override fun commitWetStroke() {
        fullFrameWarmupRemaining = 3
        drawFullSurfaceNow()
    }

    override fun cancelWetStroke() {
        fullFrameWarmupRemaining = 3
        drawFullSurfaceNow()
    }

    override fun onUiOverlayVisibilityChanged(overlayOpen: Boolean) {
        BigmeEpdBridge.setSurfaceViewRefreshMode(
            surfaceView,
            if (overlayOpen) BigmeEpdBridge.EINK_DEFAULT_MODE else BigmeEpdBridge.EINK_HANDWRITE_MODE
        )
        if (!overlayOpen) {
            fullFrameWarmupRemaining = 2
            surfaceView.post { drawFullSurfaceNow() }
        }
    }

    override fun onHostWindowFocusChanged(hasFocus: Boolean) {
        if (hasFocus) {
            fullFrameWarmupRemaining = 2
            surfaceView.post { drawFullSurfaceNow() }
        }
    }

    private fun drawFullSurfaceNow() {
        val startNs = System.nanoTime()
        synchronized(surfaceLock) {
            if (!isSurfaceReady || surfaceWidth <= 0 || surfaceHeight <= 0) return
            drawFullSurfaceLocked(surfaceView.holder)
        }
        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    private fun drawFullSurfaceLocked(holder: SurfaceHolder) {
        var canvas: Canvas? = null
        try {
            canvas = holder.lockCanvas()
            if (canvas != null) {
                sceneDrawer.drawPersistentScene(
                    canvas = canvas,
                    width = surfaceWidth,
                    height = surfaceHeight,
                    includeActiveWetLayer = true
                )
            }
        } catch (_: Exception) {
            // Safely ignore transient surface unavailability
        } finally {
            if (canvas != null) {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }
    }

    override fun release() {
        surfaceView.holder.removeCallback(holderCallback)
        synchronized(surfaceLock) {
            isSurfaceReady = false
        }
    }
}
