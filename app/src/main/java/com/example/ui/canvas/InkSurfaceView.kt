package com.example.ui.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Offset
import androidx.input.motionprediction.MotionEventPredictor
import com.example.engine.AdaptiveStrokeSmoother
import com.example.engine.BigmeDaemonStylusSink
import com.example.engine.BigmeEpdBridge
import com.example.engine.BigmeNativeSurfaceBackend
import com.example.engine.BigmeProbeReport
import com.example.engine.DeviceCapabilities
import com.example.engine.DirectSurfaceBackend
import com.example.engine.DryLayerCache
import com.example.engine.FrontBufferDrawCommand
import com.example.engine.FrontBufferedSurfaceBackend
import com.example.engine.IncrementalCanvasBackend
import com.example.engine.InkBackendType
import com.example.engine.InkPerformanceMonitor
import com.example.engine.InkRenderBackend
import com.example.engine.InkSceneDrawer
import com.example.engine.StrokeGeometry
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BrushKind
import com.example.model.BuiltInBrushes
import com.example.model.CanvasLayer
import com.example.model.DocumentPage
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkEngineMode
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PalmRejectionMode
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.SelectionMode
import com.example.model.StrokeBounds
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import com.example.model.TouchInputMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Low-latency handwriting host View decoupled from Jetpack Compose.
 *
 * Phase 2 architecture:
 * - Supports 3 pluggable [InkRenderBackend] implementations:
 *   1. [BigmeNativeSurfaceBackend] (zero-root `com.xrz.HandwrittenClient` ION/EPD channel for Bigme B7 Pro)
 *   2. [FrontBufferedSurfaceBackend] (`CanvasFrontBufferedRenderer` API 29+, with dialog/focus recovery)
 *   3. [IncrementalCanvasBackend] (partial dirty-rect View fallback, zero stalls)
 * - Auto-selects the safest low-latency backend for the detected hardware (Bigme vs Samsung/Android).
 * - Suppresses HUD/UI Compose emissions while a stroke is actively drawn to avoid EPD HAL queue stalls.
 * - Uses [AdaptiveStrokeSmoother] + corner-faithful rendering to keep small letters sharp and natural.
 */
class InkSurfaceView(context: Context) : FrameLayout(context), InkSceneDrawer, BigmeDaemonStylusSink {

    private val density: Float = resources.displayMetrics.density
    private val capabilities: DeviceCapabilities = DeviceCapabilities.detect()
    private val cache = DryLayerCache()
    private val uiStrokeRenderer = InkStrokeRenderer()
    private val smoother = AdaptiveStrokeSmoother()
    private var motionEventPredictor: MotionEventPredictor? = null

    private var perfMonitor: InkPerformanceMonitor = InkPerformanceMonitor()
    private var activeBackend: InkRenderBackend? = null
    private var bigmeAttachFailedThisSession: Boolean = false
    private var lastBigmeStatus: String = if (capabilities.isBigmeDevice) "Pendiente de conexión" else "No es dispositivo Bigme"
    private var lastBigmeDaemonEventCount: Int = 0

    // Document & Tool state synced from Compose
    private var strokes: List<InkStroke> = emptyList()
    private var pageImages: List<PageImage> = emptyList()
    private var layers: List<CanvasLayer> = listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1"))
    private var activeLayerId: String = DocumentPage.DEFAULT_LAYER_ID
    private var selectedImageId: String? = null
    private var baseBitmap: Bitmap? = null
    private var template: PaperTemplate = PaperTemplate.LINED
    private var templateSpacing: TemplateSpacing = TemplateSpacing.STANDARD
    private var templateColorArgb: Long = DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB
    private var templateOpacity: Float = 0.75f
    private var pageWidthPx: Float = 0f
    private var pageHeightPx: Float = 0f
    private var activeTool: DrawingTool = DrawingTool.PEN
    private var eraserMode: EraserMode = EraserMode.WHOLE_STROKE
    private var touchInputMode: TouchInputMode = TouchInputMode.STYLUS
    private var penStyle: PenStyle = PenStyle.PEN
    private var nibAngleDeg: Float = 40f
    private var penColorArgb: Long = 0xFF111111L
    private var penWidthDp: Float = 4.5f
    private var highlighterColorArgb: Long = 0xFFFACC15L
    private var highlighterWidthDp: Float = 16.0f
    private var highlighterOpacity: Float = 0.35f
    private var highlighterTip: HighlighterTip = HighlighterTip.ROUND
    private var brushStyle: ArtisticBrushStyle = ArtisticBrushStyle.CHARCOAL
    private var activeBrushPreset: BrushDefinition = BuiltInBrushes.forKind(BrushKind.CHARCOAL)
    private var brushColorArgb: Long = 0xFF1F2937L
    private var brushWidthDp: Float = 14.0f
    private var brushOpacity: Float = 0.85f
    private var pressureSensitivity: Boolean = true
    private var penSmoothingPercent: Int = 0
    private var penStabilizationPercent: Int = 0
    private var highlighterSmoothingPercent: Int = 10
    private var highlighterStabilizationPercent: Int = 0
    private var brushSmoothingPercent: Int = 15
    private var brushStabilizationPercent: Int = 10
    private var brushUsePressure: Boolean = true
    private var showRawStrokeDiagnostic: Boolean = false
    private var palmRejectionMode: PalmRejectionMode = PalmRejectionMode.SMART
    private var selectionMode: SelectionMode = SelectionMode.LASSO
    private var highContrastTheme: Boolean = false
    private var selectedStrokeIds: Set<String> = emptySet()
    private var eInkFlashClear: Boolean = false
    private var inkEngineMode: InkEngineMode = InkEngineMode.AUTO
    private var motionPredictionEnabled: Boolean = true
    private var isUiOverlayOpen: Boolean = false
    private var lastHardwareRefreshRequestId: Long = 0L

    // Viewport transform (screen = world * zoom + pan)
    var zoomScale: Float = 1f
        private set
    var panX: Float = 0f
        private set
    var panY: Float = 0f
        private set
    private var lastAppliedViewportCommandId: Long = 0L

    // Callbacks
    var onCanvasSizeChanged: ((Float, Float) -> Unit)? = null
    var onStrokeCompleted: ((InkStroke) -> Unit)? = null
    var onEraseStrokeHit: ((List<String>, Boolean) -> Unit)? = null
    var onPartialEraseCommitted: ((List<InkStroke>, Boolean) -> Unit)? = null
    var onLassoEraseCommitted: ((List<InkStroke>) -> Unit)? = null
    var onSelectionBoxCompleted: ((StrokeBounds, Boolean) -> Unit)? = null
    var onLassoSelectionCompleted: ((List<StrokePoint>, Boolean) -> Unit)? = null
    var onSelectionMoved: ((Offset) -> Unit)? = null
    var onImageSelected: ((String?) -> Unit)? = null
    var onSelectedImageMoved: ((Offset) -> Unit)? = null
    var onViewportChanged: ((Float, Offset) -> Unit)? = null
    var onPalmRejected: (() -> Unit)? = null
    var onActiveLayerBlocked: (() -> Unit)? = null
    var onCanvasInteractStart: (() -> Unit)? = null
    var onStylusActivity: (() -> Unit)? = null
    var onBigmeProbeUpdated: ((BigmeProbeReport) -> Unit)? = null
    var onHardwareRefreshFallbackNeeded: (() -> Unit)? = null

    // Active stroke tracking (world coordinates — real points ONLY, never predicted points)
    private val activePoints = ArrayList<StrokePoint>(256)
    private val activeRawPoints = ArrayList<StrokePoint>(256)
    private var currentPredictedPoint: StrokePoint? = null
    private var lastTransientRectScreen: RectF? = null
    private var isDrawing = false
    private var isDaemonStrokeActive = false
    private var strokeStartTimeMs = 0L
    private var strokeTravelWorld = 0f
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activePointerIsStylus: Boolean = false
    private var activeEffectiveTool: DrawingTool = DrawingTool.PEN
    private var lastStylusSeenMs: Long = 0L

    // Capacitive stylus spike & liftoff-hook filter state (eliminates sporadic stray lines on active pens)
    private var lastAcceptedScreenX: Float = 0f
    private var lastAcceptedScreenY: Float = 0f
    private var lastAcceptedSampleMs: Long = 0L
    private var avgStylusStepDp: Float = 0f
    private var acceptedSampleCount: Int = 0
    private var pendingSpikeScreenX: Float = Float.NaN
    private var pendingSpikeScreenY: Float = Float.NaN
    private var pendingSpikePressure: Float = 0f
    private var pendingSpikeTimeMs: Long = 0L
    private var pendingSpikeTilt: Float = 0f
    private var pendingSpikeOrient: Float = 0f

    // Eraser gesture tracking
    private var eraserCursorWorld: Offset? = null
    private var lastEraserWorld: Offset? = null
    private var hasErasedInCurrentGesture = false
    private val locallyErasedIds = HashSet<String>()
    private var workingPartialStrokes: List<InkStroke>? = null
    private val eraserLassoWorldPoints = ArrayList<StrokePoint>(128)

    // Single-finger navigation pan tracking (used in STYLUS mode with finger or NAVIGATION mode)
    private var isSingleFingerPanning = false
    private var singlePanThresholdCrossed = false
    private var singlePanStartX = 0f
    private var singlePanStartY = 0f
    private var lastSinglePanX = 0f
    private var lastSinglePanY = 0f
    private var preSinglePanX = 0f
    private var preSinglePanY = 0f
    private var singlePanStartMs = 0L

    // Selection & Freeform Lasso tracking
    private val lassoWorldPoints = ArrayList<StrokePoint>(128)
    private var rectStartWorld: Offset? = null
    private var rectEndWorld: Offset? = null
    private var isDraggingSelection = false
    private var isDraggingImage = false
    private var lastSelectionDragWorld: Offset? = null
    private var localSelectionDragOffset = Offset.Zero
    private val selectedImageDestRect = RectF()

    // 2-Finger Pinch-Zoom & Pan tracking
    private var isPanZooming = false
    private var panPointer0Id: Int = MotionEvent.INVALID_POINTER_ID
    private var panPointer1Id: Int = MotionEvent.INVALID_POINTER_ID
    private var prevMidX = 0f
    private var prevMidY = 0f
    private var prevSpan = 0f
    private var lastViewportNotifyMs = 0L

    // Reusable Paints, Paths & Buffers (zero allocation in draw hot path)
    private val bitmapBlitPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val selectionStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val selectionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
    }
    private val overlayPath = Path()
    private val reusableSelectedBuffer = ArrayList<InkStroke>(32)
    private val reusableDirtyRect = Rect()
    private var cachedSelectionDashZoom: Float = -1f
    private var cachedSelectionDashEffect: DashPathEffect? = null
    private var cachedLassoDashZoom: Float = -1f
    private var cachedLassoDashEffect: DashPathEffect? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(true)
        ensureBackend(mode = InkEngineMode.AUTO)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureMotionPredictor()
        emitProbeReport()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        activeBackend?.onHostWindowFocusChanged(hasWindowFocus)
    }

    private fun ensureMotionPredictor(): MotionEventPredictor? {
        if (motionEventPredictor == null) {
            motionEventPredictor = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
        }
        return motionEventPredictor
    }

    fun attachPerformanceMonitor(monitor: InkPerformanceMonitor) {
        if (this.perfMonitor === monitor) return
        this.perfMonitor = monitor
        updateDiagnosticsContext()
    }

    private fun resolveDesiredBackendType(mode: InkEngineMode): InkBackendType {
        if (capabilities.isRobolectric) return InkBackendType.CANVAS_INCREMENTAL_FALLBACK
        return when (mode) {
            InkEngineMode.AUTO -> when {
                // On Bigme E-Ink devices, default to clean flicker-free IncrementalCanvasBackend
                // (Android resampled MotionEvent + native View composition: zero HandwrittenClient
                // distortion, zero menu overlay glitches, and zero triple-buffer brush flicker).
                capabilities.isBigmeDevice -> InkBackendType.CANVAS_INCREMENTAL_FALLBACK
                capabilities.supportsFrontBuffer -> InkBackendType.FRONT_BUFFERED_ANDROID
                else -> InkBackendType.CANVAS_INCREMENTAL_FALLBACK
            }
            InkEngineMode.DIRECT_SURFACE -> InkBackendType.DIRECT_SURFACE_EINK
            InkEngineMode.BIGME_NATIVE -> {
                if (!bigmeAttachFailedThisSession) InkBackendType.BIGME_EINK_NATIVE
                else InkBackendType.CANVAS_INCREMENTAL_FALLBACK
            }
            InkEngineMode.FRONT_BUFFER -> {
                if (capabilities.supportsFrontBuffer) InkBackendType.FRONT_BUFFERED_ANDROID
                else InkBackendType.CANVAS_INCREMENTAL_FALLBACK
            }
            InkEngineMode.CANVAS_INCREMENTAL -> InkBackendType.CANVAS_INCREMENTAL_FALLBACK
        }
    }

    private fun syncBigmeBackendLiveParams(bigme: BigmeNativeSurfaceBackend) {
        bigme.updateLivePenStyle(
            widthPx = penWidthDp * density * zoomScale,
            colorInt = penColorArgb.toInt(),
            usePressure = pressureSensitivity
        )
        bigme.updatePageClipRect(
            left = worldToScreenX(0f),
            top = worldToScreenY(0f),
            right = worldToScreenX(effectivePageWidth()),
            bottom = worldToScreenY(effectivePageHeight())
        )
        bigme.setActiveLayerEditable(isActiveLayerEditable())
        bigme.setPenModeActive(activeTool == DrawingTool.PEN && !isPanZooming && !isSingleFingerPanning)
    }

    private fun ensureBackend(mode: InkEngineMode) {
        val desiredType = resolveDesiredBackendType(mode)
        if (activeBackend?.backendType == desiredType) return

        activeBackend?.let { old ->
            old.release()
            removeView(old.view)
        }

        val newBackend: InkRenderBackend = when (desiredType) {
            InkBackendType.BIGME_EINK_NATIVE -> {
                BigmeNativeSurfaceBackend(
                    context = context,
                    cache = cache,
                    sceneDrawer = this,
                    perfMonitor = perfMonitor,
                    stylusSink = this,
                    onStatusChanged = { status, count ->
                        lastBigmeStatus = status
                        lastBigmeDaemonEventCount = count
                        emitProbeReport()
                    },
                    onFallbackRequired = { reason ->
                        lastBigmeStatus = "Fallback automático: $reason"
                        bigmeAttachFailedThisSession = true
                        post {
                            ensureBackend(inkEngineMode)
                            emitProbeReport()
                        }
                    }
                ).apply {
                    syncBigmeBackendLiveParams(this)
                    onUiOverlayVisibilityChanged(isUiOverlayOpen)
                }
            }
            InkBackendType.FRONT_BUFFERED_ANDROID -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        FrontBufferedSurfaceBackend(context, cache, this, perfMonitor)
                    }.getOrElse {
                        IncrementalCanvasBackend(context, cache, this, perfMonitor)
                    }
                } else {
                    IncrementalCanvasBackend(context, cache, this, perfMonitor)
                }
            }
            InkBackendType.DIRECT_SURFACE_EINK -> {
                DirectSurfaceBackend(context, cache, this, perfMonitor)
            }
            InkBackendType.CANVAS_INCREMENTAL_FALLBACK -> {
                IncrementalCanvasBackend(context, cache, this, perfMonitor)
            }
        }

        activeBackend = newBackend
        addView(
            newBackend.view,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        newBackend.onUiOverlayVisibilityChanged(isUiOverlayOpen)
        updateDiagnosticsContext()
        emitProbeReport()
        newBackend.requestMultiBufferRedraw()
    }

    fun syncState(
        strokes: List<InkStroke>,
        pageImages: List<PageImage>,
        layers: List<CanvasLayer>,
        activeLayerId: String,
        selectedImageId: String?,
        baseBitmap: Bitmap?,
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        templateColorArgb: Long,
        templateOpacity: Float,
        pageWidthPx: Float,
        pageHeightPx: Float,
        activeTool: DrawingTool,
        eraserMode: EraserMode,
        touchInputMode: TouchInputMode,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        penColorArgb: Long,
        penWidthDp: Float,
        highlighterColorArgb: Long,
        highlighterWidthDp: Float,
        highlighterOpacity: Float,
        highlighterTip: HighlighterTip,
        brushStyle: ArtisticBrushStyle,
        activeBrushPreset: BrushDefinition = BuiltInBrushes.fromLegacyStyle(brushStyle),
        brushColorArgb: Long,
        brushWidthDp: Float,
        brushOpacity: Float,
        pressureSensitivity: Boolean,
        penSmoothingPercent: Int = 0,
        penStabilizationPercent: Int = 0,
        highlighterSmoothingPercent: Int = 10,
        highlighterStabilizationPercent: Int = 0,
        brushSmoothingPercent: Int = 15,
        brushStabilizationPercent: Int = 10,
        brushUsePressure: Boolean = pressureSensitivity,
        showRawStrokeDiagnostic: Boolean = false,
        palmRejectionMode: PalmRejectionMode,
        selectionMode: SelectionMode,
        highContrastTheme: Boolean,
        selectedStrokeIds: Set<String>,
        eInkFlashClear: Boolean,
        inkEngineMode: InkEngineMode,
        motionPredictionEnabled: Boolean,
        isUiOverlayOpen: Boolean,
        hardwareRefreshRequestId: Long,
        targetZoom: Float,
        targetPan: Offset,
        viewportCommandId: Long
    ) {
        val bgChanged = this.baseBitmap !== baseBitmap ||
            this.template != template ||
            this.templateSpacing != templateSpacing ||
            this.templateColorArgb != templateColorArgb ||
            abs(this.templateOpacity - templateOpacity) > 0.01f ||
            abs(this.pageWidthPx - pageWidthPx) > 1f ||
            abs(this.pageHeightPx - pageHeightPx) > 1f ||
            this.highContrastTheme != highContrastTheme

        val imagesChanged = this.pageImages != pageImages || this.selectedImageId != selectedImageId
        val layersChanged = this.layers != layers
        val selectedChanged = this.selectedStrokeIds != selectedStrokeIds
        val flashChanged = this.eInkFlashClear != eInkFlashClear
        val diagnosticChanged = this.showRawStrokeDiagnostic != showRawStrokeDiagnostic
        val engineModeChanged = this.inkEngineMode != inkEngineMode
        val predictionPrefChanged = this.motionPredictionEnabled != motionPredictionEnabled
        val overlayChanged = this.isUiOverlayOpen != isUiOverlayOpen
        val hardwareRefreshRequested = hardwareRefreshRequestId != lastHardwareRefreshRequestId

        val viewportExternalChange = !isPanZooming && !isSingleFingerPanning && viewportCommandId != lastAppliedViewportCommandId

        val strokesNeedRebuild = if (this.strokes !== strokes || selectedChanged) {
            cache.evaluateStrokesSync(strokes, selectedIdsChanged = selectedChanged)
        } else {
            false
        }

        this.strokes = strokes
        this.pageImages = pageImages
        this.layers = layers.ifEmpty { listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1")) }
        this.activeLayerId = activeLayerId
        this.selectedImageId = selectedImageId
        this.baseBitmap = baseBitmap
        this.template = template
        this.templateSpacing = templateSpacing
        this.templateColorArgb = templateColorArgb
        this.templateOpacity = templateOpacity
        this.pageWidthPx = pageWidthPx
        this.pageHeightPx = pageHeightPx
        this.activeTool = activeTool
        this.eraserMode = eraserMode
        this.touchInputMode = touchInputMode
        this.penStyle = penStyle
        this.nibAngleDeg = nibAngleDeg
        this.penColorArgb = penColorArgb
        this.penWidthDp = penWidthDp
        this.highlighterColorArgb = highlighterColorArgb
        this.highlighterWidthDp = highlighterWidthDp
        this.highlighterOpacity = highlighterOpacity
        this.highlighterTip = highlighterTip
        this.brushStyle = brushStyle
        this.activeBrushPreset = activeBrushPreset
        this.brushColorArgb = brushColorArgb
        this.brushWidthDp = brushWidthDp
        this.brushOpacity = brushOpacity
        this.pressureSensitivity = pressureSensitivity
        this.penSmoothingPercent = penSmoothingPercent.coerceIn(0, 100)
        this.penStabilizationPercent = penStabilizationPercent.coerceIn(0, 100)
        this.highlighterSmoothingPercent = highlighterSmoothingPercent.coerceIn(0, 100)
        this.highlighterStabilizationPercent = highlighterStabilizationPercent.coerceIn(0, 100)
        this.brushSmoothingPercent = brushSmoothingPercent.coerceIn(0, 100)
        this.brushStabilizationPercent = brushStabilizationPercent.coerceIn(0, 100)
        this.brushUsePressure = brushUsePressure
        this.showRawStrokeDiagnostic = showRawStrokeDiagnostic
        this.palmRejectionMode = palmRejectionMode
        this.selectionMode = selectionMode
        this.highContrastTheme = highContrastTheme
        this.selectedStrokeIds = selectedStrokeIds
        this.eInkFlashClear = eInkFlashClear
        this.inkEngineMode = inkEngineMode
        this.motionPredictionEnabled = motionPredictionEnabled
        this.isUiOverlayOpen = isUiOverlayOpen
        if (!hasErasedInCurrentGesture) {
            workingPartialStrokes = null
        }

        if (this.strokes.none { it.id in locallyErasedIds }) {
            locallyErasedIds.clear()
        }

        if (engineModeChanged) {
            // Allow retrying Bigme native mode if the user explicitly switched back to it
            if (inkEngineMode == InkEngineMode.BIGME_NATIVE || inkEngineMode == InkEngineMode.AUTO) {
                bigmeAttachFailedThisSession = false
            }
            ensureBackend(inkEngineMode)
        }

        if (viewportExternalChange) {
            this.lastAppliedViewportCommandId = viewportCommandId
            this.zoomScale = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
            this.panX = targetPan.x
            this.panY = targetPan.y
            cache.needsBackgroundRebuild = true
            cache.needsCommittedRebuild = true
        }

        val bigmeBackend = activeBackend as? BigmeNativeSurfaceBackend
        if (bigmeBackend != null) {
            syncBigmeBackendLiveParams(bigmeBackend)
        }

        if (overlayChanged) {
            activeBackend?.onUiOverlayVisibilityChanged(isUiOverlayOpen)
        }

        if (bgChanged) {
            cache.needsBackgroundRebuild = true
            cache.needsCommittedRebuild = true
        }

        if (strokesNeedRebuild || imagesChanged || layersChanged) {
            cache.needsCommittedRebuild = true
        }

        if (hardwareRefreshRequested) {
            lastHardwareRefreshRequestId = hardwareRefreshRequestId
            val handledByHardware = BigmeEpdBridge.triggerHardwareFullRefresh(activeBackend)
            if (!handledByHardware) {
                onHardwareRefreshFallbackNeeded?.invoke()
            }
        }

        if (predictionPrefChanged || engineModeChanged || strokesNeedRebuild || bgChanged) {
            updateDiagnosticsContext()
        }

        if (bgChanged || strokesNeedRebuild || imagesChanged || layersChanged || flashChanged || viewportExternalChange || selectedChanged || diagnosticChanged) {
            activeBackend?.requestMultiBufferRedraw()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        updateEdgeGestureExclusion(w, h)
        cache.ensureSize(w, h)
        cache.needsBackgroundRebuild = true
        cache.needsCommittedRebuild = true
        (activeBackend as? BigmeNativeSurfaceBackend)?.let { syncBigmeBackendLiveParams(it) }
        onCanvasSizeChanged?.invoke(w.toFloat(), h.toFloat())
        activeBackend?.requestMultiBufferRedraw()
    }

    /**
     * Prevents Android 14's edge Back gesture from intercepting strokes started near the left/right
     * edges of the Bigme B7 Pro screen (respects Android's 200dp per-edge cap).
     * Called strictly on [onSizeChanged] — NEVER mid-stroke, because mutating
     * `systemGestureExclusionRects` triggers ViewRootImpl layout traversals + SurfaceFlinger
     * composes that stall Bigme's shared EPD HAL queue during fast handwriting.
     */
    private fun updateEdgeGestureExclusion(w: Int, h: Int, focusCenterY: Int = h / 2) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val edgeWidthPx = (44f * density).toInt().coerceAtMost(w / 4)
        val bandHeightPx = (200f * density).toInt().coerceAtMost(h)
        val halfBand = bandHeightPx / 2
        val clampedCenter = focusCenterY.coerceIn(halfBand, (h - halfBand).coerceAtLeast(halfBand))
        val top = (clampedCenter - halfBand).coerceAtLeast(0)
        val bottom = (top + bandHeightPx).coerceAtMost(h)
        val leftEdge = Rect(0, top, edgeWidthPx, bottom)
        val rightEdge = Rect((w - edgeWidthPx).coerceAtLeast(0), top, w, bottom)
        runCatching {
            systemGestureExclusionRects = listOf(leftEdge, rightEdge)
        }
    }

    /**
     * If a resting palm accidentally triggered 1-finger pan right before the stylus touched down
     * (or Android cancelled a resting palm via ACTION_CANCEL), cancel the pan and snap the viewport
     * back to its pre-palm position seamlessly.
     */
    private fun rollbackAccidentalPalmPanIfRecent(maxWindowMs: Long = 900L) {
        if (!isSingleFingerPanning) return
        val elapsed = System.currentTimeMillis() - singlePanStartMs
        isSingleFingerPanning = false
        singlePanThresholdCrossed = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        if (elapsed < maxWindowMs) {
            val moved = abs(panX - preSinglePanX) > 0.5f || abs(panY - preSinglePanY) > 0.5f
            panX = preSinglePanX
            panY = preSinglePanY
            if (moved) {
                cache.needsBackgroundRebuild = true
                cache.needsCommittedRebuild = true
                onViewportChanged?.invoke(zoomScale, Offset(panX, panY))
                activeBackend?.requestMultiBufferRedraw()
            }
            perfMonitor.recordPalmRejection()
        }
        (activeBackend as? BigmeNativeSurfaceBackend)?.let { syncBigmeBackendLiveParams(it) }
    }

    // --- BigmeDaemonStylusSink (called on Main Thread when Bigme's binder InputListener delivers pen events) ---

    override fun onBigmeDaemonStrokeBegin(
        viewX: Float,
        viewY: Float,
        pressure: Float,
        timestampMs: Long,
        isEraser: Boolean
    ) {
        if (isUiOverlayOpen) return
        lastStylusSeenMs = System.currentTimeMillis()
        onStylusActivity?.invoke()
        rollbackAccidentalPalmPanIfRecent()

        val wx = screenToWorldX(viewX)
        val wy = screenToWorldY(viewY)

        if (isEraser) {
            isDaemonStrokeActive = false
            eraserCursorWorld = Offset(wx, wy)
            hasErasedInCurrentGesture = false
            eraseAtWorldPoint(wx, wy)
            activeBackend?.requestMultiBufferRedraw()
            return
        }

        if (activeTool != DrawingTool.PEN) return
        if (!isInsidePageBounds(wx, wy)) return
        if (!isActiveLayerEditable()) {
            onActiveLayerBlocked?.invoke()
            return
        }

        perfMonitor.setWritingActive(true)
        activeEffectiveTool = DrawingTool.PEN
        isDrawing = true
        isDaemonStrokeActive = true
        strokeStartTimeMs = timestampMs
        strokeTravelWorld = 0f
        currentPredictedPoint = null
        lastTransientRectScreen = null
        activePoints.clear()
        activeRawPoints.clear()
        // NOTE: Do NOT call cache.clearActiveLayer() here! Bigme ION renders directly onto the
        // hardware shared buffer without activeBitmap; erasing an 8.5MB ARGB bitmap on every letter
        // causes main-thread memory bandwidth stalls during fast handwriting.

        val clampedWx = wx.coerceIn(0f, effectivePageWidth())
        val clampedWy = wy.coerceIn(0f, effectivePageHeight())
        val firstPoint = smoother.reset(
            startWorldX = clampedWx,
            startWorldY = clampedWy,
            rawPressure = pressure,
            timestampMs = timestampMs,
            isStylus = true
        )
        activePoints.add(firstPoint)
        activeRawPoints.add(StrokePoint(clampedWx, clampedWy, firstPoint.pressure))
    }

    override fun onBigmeDaemonStrokeMove(
        viewX: Float,
        viewY: Float,
        pressure: Float,
        timestampMs: Long
    ) {
        if (!isDaemonStrokeActive || !isDrawing) return
        lastStylusSeenMs = System.currentTimeMillis()
        onStylusActivity?.invoke()
        processInkSample(
            screenX = viewX,
            screenY = viewY,
            rawPressure = pressure,
            sampleTimeMs = timestampMs,
            isStylus = true
        )
    }

    override fun onBigmeDaemonStrokeEnd(
        viewX: Float,
        viewY: Float,
        pressure: Float,
        timestampMs: Long
    ) {
        if (!isDaemonStrokeActive || !isDrawing) return
        lastStylusSeenMs = System.currentTimeMillis()
        onStylusActivity?.invoke()
        processInkSample(
            screenX = viewX,
            screenY = viewY,
            rawPressure = pressure,
            sampleTimeMs = timestampMs,
            isStylus = true,
            forceInclude = true
        )
        isDaemonStrokeActive = false
        finalizeCompletedPenStroke()
    }

    override fun drawWetSceneInDirtyRect(
        canvas: Canvas,
        width: Int,
        height: Int,
        dirtyRect: Rect
    ) {
        if (width <= 0 || height <= 0 || dirtyRect.isEmpty) return
        if (eInkFlashClear || cache.needsBackgroundRebuild || cache.needsCommittedRebuild) {
            drawPersistentScene(canvas, width, height, includeActiveWetLayer = true)
            return
        }
        synchronized(cache.lock) {
            val committedBmp = cache.committedBitmap
            if (committedBmp == null || committedBmp.width != width || committedBmp.height != height) {
                drawPersistentScene(canvas, width, height, includeActiveWetLayer = true)
                return
            }
            // Fast path: blit ONLY the tiny dirty rectangle (saves >95% pixel bandwidth on low-power E-Ink)
            canvas.save()
            canvas.clipRect(dirtyRect)
            canvas.drawBitmap(committedBmp, dirtyRect, dirtyRect, null)

            if (isDrawing) {
                val effW = effectivePageWidth()
                val effH = effectivePageHeight()
                if ((activeEffectiveTool == DrawingTool.HIGHLIGHTER || activeEffectiveTool == DrawingTool.BRUSH) && activePoints.isNotEmpty()) {
                    canvas.save()
                    canvas.translate(panX, panY)
                    canvas.scale(zoomScale, zoomScale)
                    canvas.clipRect(0f, 0f, effW, effH)
                    val isHigh = activeEffectiveTool == DrawingTool.HIGHLIGHTER
                    uiStrokeRenderer.drawStroke(
                        canvas = canvas,
                        stroke = InkStroke(
                            id = "wet_special",
                            points = activePoints,
                            colorArgb = if (isHigh) highlighterColorArgb else brushColorArgb,
                            widthDp = if (isHigh) highlighterWidthDp else brushWidthDp,
                            usePressure = if (isHigh) false else activeBrushPreset.pressureSensitivity,
                            penStyle = PenStyle.PEN,
                            opacity = if (isHigh) highlighterOpacity else brushOpacity,
                            isHighlighter = isHigh || (!isHigh && activeBrushPreset.kind == BrushKind.HIGHLIGHTER),
                            highlighterTip = if (isHigh) highlighterTip else HighlighterTip.ROUND,
                            brushStyle = if (isHigh) null else brushStyle,
                            brushSnapshot = if (isHigh) null else activeBrushPreset.copy(
                                colorArgb = brushColorArgb,
                                baseSizeDp = brushWidthDp,
                                opacity = brushOpacity
                            ),
                            brushEngineVersion = activeBrushPreset.engineVersion
                        ),
                        density = density,
                        scale = 1f
                    )
                    canvas.restore()
                } else {
                    canvas.save()
                    canvas.clipRect(
                        worldToScreenX(0f),
                        worldToScreenY(0f),
                        worldToScreenX(effW),
                        worldToScreenY(effH)
                    )
                    cache.activeBitmap?.let { abmp ->
                        if (abmp.width == width && abmp.height == height) {
                            canvas.drawBitmap(abmp, dirtyRect, dirtyRect, null)
                        }
                    }
                    if (activePoints.size >= 2) {
                        val prev = activePoints[activePoints.size - 2]
                        val last = activePoints[activePoints.size - 1]
                        val needsTail = activeInkSmoothingPercent() > 0 || activeInkPenStyle() != PenStyle.PEN
                        if (needsTail || currentPredictedPoint != null) {
                            canvas.save()
                            canvas.translate(panX, panY)
                            canvas.scale(zoomScale, zoomScale)
                            if (needsTail) {
                                uiStrokeRenderer.drawTailSegment(
                                    canvas = canvas,
                                    prev = prev,
                                    end = last,
                                    colorArgb = activeInkColorArgb(),
                                    widthDp = activeInkWidthDp(),
                                    usePressure = activeInkUsePressure(),
                                    penStyle = activeInkPenStyle(),
                                    nibAngleDeg = nibAngleDeg,
                                    density = density,
                                    opacity = activeInkOpacity()
                                )
                            }
                            currentPredictedPoint?.let { predicted ->
                                uiStrokeRenderer.drawDirectTail(
                                    canvas = canvas,
                                    start = last,
                                    end = predicted,
                                    colorArgb = activeInkColorArgb(),
                                    widthDp = activeInkWidthDp(),
                                    usePressure = activeInkUsePressure(),
                                    penStyle = activeInkPenStyle(),
                                    nibAngleDeg = nibAngleDeg,
                                    density = density,
                                    opacity = activeInkOpacity()
                                )
                            }
                            canvas.restore()
                        }
                    }
                    canvas.restore()
                }
            }
            canvas.restore()
        }
    }

    override fun drawPersistentScene(
        canvas: Canvas,
        width: Int,
        height: Int,
        includeActiveWetLayer: Boolean
    ) {
        if (width <= 0 || height <= 0) return

        if (eInkFlashClear) {
            canvas.drawColor(Color.BLACK)
            return
        }

        cache.ensureSize(width, height)
        if ((cache.needsBackgroundRebuild || cache.needsCommittedRebuild) && !isPanZooming && !isSingleFingerPanning) {
            val activeStrokes = workingPartialStrokes ?: strokes
            val didFullRebuild = cache.rebuildIfNeeded(
                strokes = activeStrokes,
                pageImages = pageImages,
                layers = layers,
                selectedImageId = selectedImageId,
                locallyErasedIds = locallyErasedIds,
                selectedStrokeIds = selectedStrokeIds,
                baseBitmap = baseBitmap,
                template = template,
                templateSpacing = templateSpacing,
                templateColorArgb = templateColorArgb,
                templateOpacity = templateOpacity,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                highContrastTheme = highContrastTheme,
                density = density,
                zoomScale = zoomScale,
                panX = panX,
                panY = panY,
                renderer = uiStrokeRenderer
            )
            if (didFullRebuild) {
                perfMonitor.recordCacheUpdate(wasFullRebuild = true)
            }
        }

        synchronized(cache.lock) {
            cache.committedBitmap?.let { bmp ->
                if (isPanZooming ||
                    isSingleFingerPanning ||
                    abs(zoomScale - cache.cacheZoom) > 0.001f ||
                    abs(panX - cache.cachePanX) > 0.5f ||
                    abs(panY - cache.cachePanY) > 0.5f
                ) {
                    canvas.drawColor(if (highContrastTheme) Color.WHITE else Color.rgb(232, 230, 223))
                    canvas.save()
                    val relScale = zoomScale / cache.cacheZoom
                    val relTx = panX - cache.cachePanX * relScale
                    val relTy = panY - cache.cachePanY * relScale
                    canvas.translate(relTx, relTy)
                    canvas.scale(relScale, relScale)
                    canvas.drawBitmap(bmp, 0f, 0f, bitmapBlitPaint)
                    canvas.restore()
                } else {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                }
            }

            if (selectedImageId != null) {
                val selImg = pageImages.firstOrNull { it.id == selectedImageId }
                if (selImg != null) {
                    canvas.save()
                    canvas.translate(panX, panY)
                    canvas.scale(zoomScale, zoomScale)
                    canvas.clipRect(0f, 0f, effectivePageWidth(), effectivePageHeight())
                    val dx = if (isDraggingImage) localSelectionDragOffset.x else 0f
                    val dy = if (isDraggingImage) localSelectionDragOffset.y else 0f
                    selectedImageDestRect.set(
                        selImg.x + dx,
                        selImg.y + dy,
                        selImg.x + selImg.width + dx,
                        selImg.y + selImg.height + dy
                    )
                    cache.getOrLoadImageBitmap(selImg.localFilePath)?.let { imgBmp ->
                        canvas.drawBitmap(imgBmp, null, selectedImageDestRect, bitmapBlitPaint)
                    }
                    val accent = if (highContrastTheme) Color.BLACK else Color.rgb(37, 99, 235)
                    selectionStrokePaint.color = accent
                    selectionStrokePaint.strokeWidth = (2.2f * density) / zoomScale
                    selectionStrokePaint.pathEffect = getSelectionDashEffect(zoomScale)
                    canvas.drawRect(selectedImageDestRect, selectionStrokePaint)
                    canvas.restore()
                }
            }

            if (selectedStrokeIds.isNotEmpty()) {
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                reusableSelectedBuffer.clear()
                for (s in strokes) {
                    if (s.id in selectedStrokeIds && s.id !in locallyErasedIds) {
                        reusableSelectedBuffer.add(s)
                    }
                }
                for (s in reusableSelectedBuffer) {
                    uiStrokeRenderer.drawStroke(
                        canvas = canvas,
                        stroke = s,
                        density = density,
                        scale = 1f,
                        offsetX = localSelectionDragOffset.x,
                        offsetY = localSelectionDragOffset.y
                    )
                }
                val bounds = computeCombinedBounds(reusableSelectedBuffer)
                if (bounds != null) {
                    val accent = if (highContrastTheme) Color.BLACK else Color.rgb(37, 99, 235)
                    selectionStrokePaint.color = accent
                    selectionStrokePaint.strokeWidth = (2f * density) / zoomScale
                    selectionStrokePaint.pathEffect = getSelectionDashEffect(zoomScale)
                    canvas.drawRect(
                        bounds.left + localSelectionDragOffset.x,
                        bounds.top + localSelectionDragOffset.y,
                        bounds.right + localSelectionDragOffset.x,
                        bounds.bottom + localSelectionDragOffset.y,
                        selectionStrokePaint
                    )
                }
                canvas.restore()
            }

            if (includeActiveWetLayer && isDrawing) {
                val effW = effectivePageWidth()
                val effH = effectivePageHeight()
                if ((activeEffectiveTool == DrawingTool.HIGHLIGHTER || activeEffectiveTool == DrawingTool.BRUSH) && activePoints.isNotEmpty()) {
                    canvas.save()
                    canvas.translate(panX, panY)
                    canvas.scale(zoomScale, zoomScale)
                    canvas.clipRect(0f, 0f, effW, effH)
                    val isHigh = activeEffectiveTool == DrawingTool.HIGHLIGHTER
                    uiStrokeRenderer.drawStroke(
                        canvas = canvas,
                        stroke = InkStroke(
                            id = "wet_special",
                            points = activePoints,
                            colorArgb = if (isHigh) highlighterColorArgb else brushColorArgb,
                            widthDp = if (isHigh) highlighterWidthDp else brushWidthDp,
                            usePressure = if (isHigh) false else activeBrushPreset.pressureSensitivity,
                            penStyle = PenStyle.PEN,
                            opacity = if (isHigh) highlighterOpacity else brushOpacity,
                            isHighlighter = isHigh || (!isHigh && activeBrushPreset.kind == BrushKind.HIGHLIGHTER),
                            highlighterTip = if (isHigh) highlighterTip else HighlighterTip.ROUND,
                            brushStyle = if (isHigh) null else brushStyle,
                            brushSnapshot = if (isHigh) null else activeBrushPreset.copy(
                                colorArgb = brushColorArgb,
                                baseSizeDp = brushWidthDp,
                                opacity = brushOpacity
                            ),
                            brushEngineVersion = activeBrushPreset.engineVersion
                        ),
                        density = density,
                        scale = 1f
                    )
                    canvas.restore()
                } else {
                    canvas.save()
                    canvas.clipRect(
                        worldToScreenX(0f),
                        worldToScreenY(0f),
                        worldToScreenX(effW),
                        worldToScreenY(effH)
                    )
                    cache.activeBitmap?.let { abmp ->
                        canvas.drawBitmap(abmp, 0f, 0f, null)
                    }
                    if (activePoints.size >= 2) {
                        val prev = activePoints[activePoints.size - 2]
                        val last = activePoints[activePoints.size - 1]
                        val needsTail = activeInkSmoothingPercent() > 0 || activeInkPenStyle() != PenStyle.PEN
                        if (needsTail || currentPredictedPoint != null) {
                            canvas.save()
                            canvas.translate(panX, panY)
                            canvas.scale(zoomScale, zoomScale)
                            if (needsTail) {
                                uiStrokeRenderer.drawTailSegment(
                                    canvas = canvas,
                                    prev = prev,
                                    end = last,
                                    colorArgb = activeInkColorArgb(),
                                    widthDp = activeInkWidthDp(),
                                    usePressure = activeInkUsePressure(),
                                    penStyle = activeInkPenStyle(),
                                    nibAngleDeg = nibAngleDeg,
                                    density = density,
                                    opacity = activeInkOpacity()
                                )
                            }
                            currentPredictedPoint?.let { predicted ->
                                uiStrokeRenderer.drawDirectTail(
                                    canvas = canvas,
                                    start = last,
                                    end = predicted,
                                    colorArgb = activeInkColorArgb(),
                                    widthDp = activeInkWidthDp(),
                                    usePressure = activeInkUsePressure(),
                                    penStyle = activeInkPenStyle(),
                                    nibAngleDeg = nibAngleDeg,
                                    density = density,
                                    opacity = activeInkOpacity()
                                )
                            }
                            canvas.restore()
                        }
                    }
                    canvas.restore()
                }
            }

            if (eraserLassoWorldPoints.size >= 2) {
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                val accent = if (highContrastTheme) Color.BLACK else Color.rgb(220, 38, 38)
                overlayPath.reset()
                overlayPath.moveTo(eraserLassoWorldPoints[0].x, eraserLassoWorldPoints[0].y)
                for (i in 1 until eraserLassoWorldPoints.size) {
                    overlayPath.lineTo(eraserLassoWorldPoints[i].x, eraserLassoWorldPoints[i].y)
                }
                if (eraserLassoWorldPoints.size >= 3) {
                    overlayPath.close()
                }
                selectionFillPaint.color = if (highContrastTheme) {
                    Color.argb(32, 0, 0, 0)
                } else {
                    Color.argb(36, 220, 38, 38)
                }
                canvas.drawPath(overlayPath, selectionFillPaint)

                selectionStrokePaint.color = accent
                selectionStrokePaint.strokeWidth = (2.0f * density) / zoomScale
                selectionStrokePaint.pathEffect = getLassoDashEffect(zoomScale)
                canvas.drawPath(overlayPath, selectionStrokePaint)
                canvas.restore()
            }

            if (lassoWorldPoints.size >= 2) {
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                val accent = if (highContrastTheme) Color.BLACK else Color.rgb(37, 99, 235)
                overlayPath.reset()
                overlayPath.moveTo(lassoWorldPoints[0].x, lassoWorldPoints[0].y)
                for (i in 1 until lassoWorldPoints.size) {
                    overlayPath.lineTo(lassoWorldPoints[i].x, lassoWorldPoints[i].y)
                }
                if (lassoWorldPoints.size >= 3) {
                    overlayPath.close()
                }
                selectionFillPaint.color = if (highContrastTheme) {
                    Color.argb(24, 0, 0, 0)
                } else {
                    Color.argb(28, 37, 99, 235)
                }
                canvas.drawPath(overlayPath, selectionFillPaint)

                selectionStrokePaint.color = accent
                selectionStrokePaint.strokeWidth = (1.8f * density) / zoomScale
                selectionStrokePaint.pathEffect = getLassoDashEffect(zoomScale)
                canvas.drawPath(overlayPath, selectionStrokePaint)
                canvas.restore()
            } else if (rectStartWorld != null && rectEndWorld != null) {
                val s = rectStartWorld!!
                val e = rectEndWorld!!
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                val left = min(s.x, e.x)
                val top = min(s.y, e.y)
                val right = max(s.x, e.x)
                val bottom = max(s.y, e.y)
                val accent = if (highContrastTheme) Color.BLACK else Color.rgb(37, 99, 235)
                selectionFillPaint.color = if (highContrastTheme) {
                    Color.argb(24, 0, 0, 0)
                } else {
                    Color.argb(28, 37, 99, 235)
                }
                canvas.drawRect(left, top, right, bottom, selectionFillPaint)
                selectionStrokePaint.color = accent
                selectionStrokePaint.strokeWidth = (1.8f * density) / zoomScale
                selectionStrokePaint.pathEffect = getLassoDashEffect(zoomScale)
                canvas.drawRect(left, top, right, bottom, selectionStrokePaint)
                canvas.restore()
            }

            eraserCursorWorld?.let { cursor ->
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                eraserCursorPaint.strokeWidth = (1.8f * density) / zoomScale
                canvas.drawCircle(cursor.x, cursor.y, (16f * density) / zoomScale, eraserCursorPaint)
                canvas.restore()
            }

            if (showRawStrokeDiagnostic && !isPanZooming && !isSingleFingerPanning) {
                canvas.save()
                canvas.translate(panX, panY)
                canvas.scale(zoomScale, zoomScale)
                for (s in strokes) {
                    if (s.id in locallyErasedIds) continue
                    val raw = s.rawPoints ?: s.points
                    uiStrokeRenderer.drawRawDiagnosticStroke(
                        canvas = canvas,
                        rawPoints = raw,
                        density = density,
                        zoomScale = zoomScale
                    )
                }
                canvas.restore()
            }
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(event.actionIndex)
        if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
            lastStylusSeenMs = System.currentTimeMillis()
            onStylusActivity?.invoke()
        }
        return super.onHoverEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val touchStartNs = System.nanoTime()
        val action = event.actionMasked
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val toolType = event.getToolType(actionIndex)

        if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
            lastStylusSeenMs = System.currentTimeMillis()
            onStylusActivity?.invoke()
            rollbackAccidentalPalmPanIfRecent()
            // Avoid duplicate stroke capture when Bigme's binder InputListener is actively delivering stylus events
            val bigmeBackend = activeBackend as? BigmeNativeSurfaceBackend
            if (bigmeBackend != null &&
                activeTool == DrawingTool.PEN &&
                toolType == MotionEvent.TOOL_TYPE_STYLUS &&
                (isDaemonStrokeActive || bigmeBackend.isDaemonDeliveringStylusEvents())
            ) {
                return true
            }
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                parent?.requestDisallowInterceptTouchEvent(true)

                val isFingerTouch = toolType == MotionEvent.TOOL_TYPE_FINGER
                val isStylusOrEraser = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
                // Never allow a resting palm/finger to interrupt an active stylus stroke
                if (isFingerTouch && (isDrawing || isDaemonStrokeActive)) {
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                isPanZooming = false
                isSingleFingerPanning = false
                singlePanThresholdCrossed = false
                panPointer0Id = MotionEvent.INVALID_POINTER_ID
                panPointer1Id = MotionEvent.INVALID_POINTER_ID

                // Reject large palm contacts early in BOTH STYLUS and FINGER modes (WITHOUT closing open tool menus!),
                // while keeping thresholds generous enough so a normal fingertip can smoothly pan with 1 finger.
                val touchMajor = event.getTouchMajor(actionIndex)
                val touchSize = event.getSize(actionIndex)
                val palmThresholdPx = if (touchInputMode == TouchInputMode.STYLUS) 56f * density else 76f * density
                val isPalmContact = isFingerTouch &&
                    palmRejectionMode != PalmRejectionMode.OFF &&
                    (touchMajor > palmThresholdPx || touchSize > 0.24f)
                if (isPalmContact) {
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                // When a tool popover is open in STYLUS mode, resting a palm on the canvas
                // MUST NOT close the menu unless it is a clean fingertip tap away from recent stylus activity.
                if (isUiOverlayOpen && isFingerTouch && touchInputMode == TouchInputMode.STYLUS && palmRejectionMode != PalmRejectionMode.OFF) {
                    val stylusRecentlyActive = (System.currentTimeMillis() - lastStylusSeenMs) < 2200L
                    val looksLikePalm = palmRejectionMode == PalmRejectionMode.STYLUS_ONLY ||
                        stylusRecentlyActive ||
                        touchMajor > 34f * density ||
                        touchSize > 0.14f
                    if (looksLikePalm) {
                        perfMonitor.recordPalmRejection()
                        onPalmRejected?.invoke()
                        perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                        return true
                    }
                }

                if (touchInputMode == TouchInputMode.NAVIGATION ||
                    (touchInputMode == TouchInputMode.STYLUS && isFingerTouch)
                ) {
                    // In STYLUS_ONLY palm rejection, block 1-finger panning AND do not dismiss menus on palm contact
                    if (touchInputMode == TouchInputMode.STYLUS && palmRejectionMode == PalmRejectionMode.STYLUS_ONLY) {
                        perfMonitor.recordPalmRejection()
                        onPalmRejected?.invoke()
                        perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                        return true
                    }
                    // In SMART mode, brief 500ms post-stylus guard suppresses trailing palm touches while
                    // allowing responsive 1-finger panning immediately after lifting the pen.
                    val stylusRecentlyActive = isFingerTouch && (System.currentTimeMillis() - lastStylusSeenMs) < 500L
                    if (stylusRecentlyActive && touchInputMode == TouchInputMode.STYLUS && palmRejectionMode != PalmRejectionMode.OFF) {
                        perfMonitor.recordPalmRejection()
                        onPalmRejected?.invoke()
                    } else {
                        if (isUiOverlayOpen) onCanvasInteractStart?.invoke()
                        isSingleFingerPanning = true
                        singlePanThresholdCrossed = (touchInputMode == TouchInputMode.NAVIGATION)
                        preSinglePanX = panX
                        preSinglePanY = panY
                        singlePanStartMs = System.currentTimeMillis()
                        singlePanStartX = event.getX(actionIndex)
                        singlePanStartY = event.getY(actionIndex)
                        lastSinglePanX = singlePanStartX
                        lastSinglePanY = singlePanStartY
                        (activeBackend as? BigmeNativeSurfaceBackend)?.setPenModeActive(false)
                        activePointerId = pointerId
                        activePointerIsStylus = false
                    }
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (!isSinglePointerAllowed(event, actionIndex)) {
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (isUiOverlayOpen && (isStylusOrEraser || !isFingerTouch || palmRejectionMode == PalmRejectionMode.OFF)) {
                    onCanvasInteractStart?.invoke()
                }
                beginToolPointerDown(event, actionIndex, pointerId, toolType)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val ptrTool = event.getToolType(actionIndex)
                val ptrIsStylus = ptrTool == MotionEvent.TOOL_TYPE_STYLUS || ptrTool == MotionEvent.TOOL_TYPE_ERASER
                // CRITICAL FOR E-INK: If the user's palm is already resting on the screen (pointer 0)
                // and the stylus touches down (pointer 1 -> ACTION_POINTER_DOWN), start writing immediately!
                if (ptrIsStylus && !isDrawing) {
                    requestUnbufferedDispatch(event)
                    rollbackAccidentalPalmPanIfRecent(maxWindowMs = 1200L)
                    if (isPanZooming) {
                        isPanZooming = false
                        panPointer0Id = MotionEvent.INVALID_POINTER_ID
                        panPointer1Id = MotionEvent.INVALID_POINTER_ID
                    }
                    if (isUiOverlayOpen) onCanvasInteractStart?.invoke()
                    beginToolPointerDown(event, actionIndex, pointerId, ptrTool)
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                // Never let a resting palm/finger interrupt an active stylus stroke
                if (isDrawing && activePointerIsStylus) {
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (event.pointerCount == 2 && canStartTwoFingerPanZoom(event)) {
                    val shouldStartPinch = isSingleFingerPanning ||
                        !isDrawing ||
                        (event.eventTime - strokeStartTimeMs) < 260L ||
                        strokeTravelWorld < 48f * density
                    if (shouldStartPinch) {
                        val wasDrawing = isDrawing
                        cancelActiveWork()
                        (activeBackend as? BigmeNativeSurfaceBackend)?.setPenModeActive(false)
                        isPanZooming = true
                        panPointer0Id = event.getPointerId(0)
                        panPointer1Id = event.getPointerId(1)
                        prevMidX = (event.getX(0) + event.getX(1)) * 0.5f
                        prevMidY = (event.getY(0) + event.getY(1)) * 0.5f
                        prevSpan = hypot(
                            event.getX(1) - event.getX(0),
                            event.getY(1) - event.getY(0)
                        ).coerceAtLeast(10f)
                        if (wasDrawing) {
                            activeBackend?.cancelWetStroke()
                        } else {
                            activeBackend?.requestMultiBufferRedraw()
                        }
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (isEventCanceledFlagSet(event) && !(isDrawing && activePointerIsStylus)) {
                    val wasDrawing = isDrawing
                    rollbackAccidentalPalmPanIfRecent()
                    cancelActiveWork()
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    if (wasDrawing) activeBackend?.cancelWetStroke() else activeBackend?.requestMultiBufferRedraw()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (isPanZooming && event.pointerCount >= 2) {
                    handlePanZoomMove(event)
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (isSingleFingerPanning) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val sx = event.getX(idx)
                        val sy = event.getY(idx)
                        if (!singlePanThresholdCrossed) {
                            val distFromStart = hypot(sx - singlePanStartX, sy - singlePanStartY)
                            if (distFromStart < 7f * density) {
                                perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                                return true
                            }
                            singlePanThresholdCrossed = true
                            lastSinglePanX = sx
                            lastSinglePanY = sy
                        }
                        panX += (sx - lastSinglePanX)
                        panY += (sy - lastSinglePanY)
                        clampPanBounds()
                        lastSinglePanX = sx
                        lastSinglePanY = sy
                        val now = System.currentTimeMillis()
                        if (now - lastViewportNotifyMs > 120L) {
                            lastViewportNotifyMs = now
                            onViewportChanged?.invoke(zoomScale, Offset(panX, panY))
                        }
                        activeBackend?.requestMultiBufferRedraw()
                    }
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return true
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true

                val idxToolType = event.getToolType(idx)

                when (activeEffectiveTool) {
                    DrawingTool.PEN, DrawingTool.HIGHLIGHTER, DrawingTool.BRUSH -> {
                        if (!isDrawing) return true
                        ensureMotionPredictor()?.record(event)

                        val prevCount = activePoints.size
                        val isStylus = idxToolType == MotionEvent.TOOL_TYPE_STYLUS
                        val histCount = event.historySize
                        for (h in 0 until histCount) {
                            processInkSample(
                                screenX = event.getHistoricalX(idx, h),
                                screenY = event.getHistoricalY(idx, h),
                                rawPressure = event.getHistoricalPressure(idx, h),
                                sampleTimeMs = event.getHistoricalEventTime(h),
                                isStylus = isStylus,
                                tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h),
                                orientation = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, idx, h)
                            )
                        }
                        processInkSample(
                            screenX = event.getX(idx),
                            screenY = event.getY(idx),
                            rawPressure = event.getPressure(idx),
                            sampleTimeMs = event.eventTime,
                            isStylus = isStylus,
                            tilt = event.getAxisValue(MotionEvent.AXIS_TILT, idx),
                            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx)
                        )

                        // Skip transient motion prediction on E-Ink displays to avoid phantom tip ghosting on corners
                        val predicted = if (motionPredictionEnabled && !capabilities.isBigmeDevice && activePoints.size >= 2) {
                            computeSafePredictedPoint(activePoints.last(), activePointerId)
                        } else {
                            null
                        }
                        currentPredictedPoint = predicted

                        val addedPoints = activePoints.size > prevCount
                        if (addedPoints || predicted != null || lastTransientRectScreen != null) {
                            val previousErase = lastTransientRectScreen?.let { RectF(it) }
                            val command = buildDrawCommand(
                                previousCount = prevCount,
                                previousEraseRect = previousErase,
                                predicted = predicted
                            )

                            val newTransientRect = if (activePoints.size >= 2) {
                                computeTransientTailScreenRect(
                                    prev = activePoints[activePoints.size - 2],
                                    last = activePoints[activePoints.size - 1],
                                    predicted = predicted
                                )
                            } else {
                                null
                            }
                            lastTransientRectScreen = newTransientRect

                            val dirtyRectF = computeScreenRectForPoints(command.realBatchPoints, previousErase)
                            if (newTransientRect != null) dirtyRectF.union(newTransientRect)
                            val dirtyInt = dirtyRectF.toIntRect(reusableDirtyRect)
                            cache.markActiveDirty(dirtyInt)

                            activeBackend?.renderWetIncrement(
                                command = command,
                                dirtyScreenRect = dirtyInt
                            )
                        }
                    }

                    DrawingTool.ERASER -> {
                        if (eraserMode == EraserMode.LASSO_AREA) {
                            val minStep = (3.5f * density) / zoomScale
                            val histCount = event.historySize
                            for (h in 0 until histCount) {
                                appendEraserLassoPoint(
                                    screenToWorldX(event.getHistoricalX(idx, h)),
                                    screenToWorldY(event.getHistoricalY(idx, h)),
                                    minStep
                                )
                            }
                            appendEraserLassoPoint(
                                screenToWorldX(event.getX(idx)),
                                screenToWorldY(event.getY(idx)),
                                minStep
                            )
                        } else {
                            val histCount = event.historySize
                            var prevE = lastEraserWorld
                            for (h in 0 until histCount) {
                                val hx = screenToWorldX(event.getHistoricalX(idx, h))
                                val hy = screenToWorldY(event.getHistoricalY(idx, h))
                                val p = prevE ?: Offset(hx, hy)
                                eraseSegment(p.x, p.y, hx, hy)
                                prevE = Offset(hx, hy)
                            }
                            val wx = screenToWorldX(event.getX(idx))
                            val wy = screenToWorldY(event.getY(idx))
                            val p = prevE ?: Offset(wx, wy)
                            eraserCursorWorld = Offset(wx, wy)
                            eraseSegment(p.x, p.y, wx, wy)
                            lastEraserWorld = Offset(wx, wy)
                        }
                        activeBackend?.requestMultiBufferRedraw()
                    }

                    DrawingTool.SELECTOR -> {
                        if (isDraggingSelection || isDraggingImage) {
                            val wx = screenToWorldX(event.getX(idx))
                            val wy = screenToWorldY(event.getY(idx))
                            val prev = lastSelectionDragWorld
                            if (prev != null) {
                                localSelectionDragOffset = Offset(
                                    localSelectionDragOffset.x + (wx - prev.x),
                                    localSelectionDragOffset.y + (wy - prev.y)
                                )
                            }
                            lastSelectionDragWorld = Offset(wx, wy)
                        } else if (selectionMode == SelectionMode.LASSO) {
                            val minStep = (3.5f * density) / zoomScale
                            val histCount = event.historySize
                            for (h in 0 until histCount) {
                                appendLassoPoint(
                                    screenToWorldX(event.getHistoricalX(idx, h)),
                                    screenToWorldY(event.getHistoricalY(idx, h)),
                                    minStep
                                )
                            }
                            appendLassoPoint(
                                screenToWorldX(event.getX(idx)),
                                screenToWorldY(event.getY(idx)),
                                minStep
                            )
                        } else {
                            rectEndWorld = Offset(
                                screenToWorldX(event.getX(idx)),
                                screenToWorldY(event.getY(idx))
                            )
                        }
                        activeBackend?.requestMultiBufferRedraw()
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (isEventCanceledFlagSet(event)) {
                    if (pointerId == activePointerId && !(isDrawing && activePointerIsStylus)) {
                        val wasDrawing = isDrawing
                        rollbackAccidentalPalmPanIfRecent()
                        cancelActiveWork()
                        perfMonitor.recordPalmRejection()
                        onPalmRejected?.invoke()
                        if (wasDrawing) activeBackend?.cancelWetStroke() else activeBackend?.requestMultiBufferRedraw()
                    }
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (isPanZooming) {
                    if (event.pointerCount <= 2) {
                        val remainingIdx = if (actionIndex == 0) 1 else 0
                        if (remainingIdx < event.pointerCount &&
                            (touchInputMode == TouchInputMode.STYLUS || touchInputMode == TouchInputMode.NAVIGATION) &&
                            palmRejectionMode != PalmRejectionMode.STYLUS_ONLY &&
                            event.getToolType(remainingIdx) == MotionEvent.TOOL_TYPE_FINGER
                        ) {
                            // Seamlessly transition from 2-finger pinch to 1-finger pan on the remaining finger
                            isPanZooming = false
                            panPointer0Id = MotionEvent.INVALID_POINTER_ID
                            panPointer1Id = MotionEvent.INVALID_POINTER_ID
                            isSingleFingerPanning = true
                            activePointerId = event.getPointerId(remainingIdx)
                            activePointerIsStylus = false
                            lastSinglePanX = event.getX(remainingIdx)
                            lastSinglePanY = event.getY(remainingIdx)
                            onViewportChanged?.invoke(zoomScale, Offset(panX, panY))
                        } else {
                            finishPanZoom()
                        }
                    }
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (pointerId == activePointerId) {
                    if (isDrawing && (activeEffectiveTool == DrawingTool.PEN ||
                            activeEffectiveTool == DrawingTool.HIGHLIGHTER ||
                            activeEffectiveTool == DrawingTool.BRUSH)
                    ) {
                        processLiftoffSample(event, actionIndex)
                    }
                    commitActiveGesture()
                }
            }

            MotionEvent.ACTION_UP -> {
                if (isEventCanceledFlagSet(event) && !(isDrawing && activePointerIsStylus)) {
                    val wasDrawing = isDrawing
                    rollbackAccidentalPalmPanIfRecent()
                    cancelActiveWork()
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    if (wasDrawing) activeBackend?.cancelWetStroke() else activeBackend?.requestMultiBufferRedraw()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (isPanZooming || isSingleFingerPanning) {
                    finishPanZoom()
                    perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
                    return true
                }

                if (pointerId == activePointerId) {
                    if (isDrawing && (activeEffectiveTool == DrawingTool.PEN ||
                            activeEffectiveTool == DrawingTool.HIGHLIGHTER ||
                            activeEffectiveTool == DrawingTool.BRUSH)
                    ) {
                        val idx = event.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            processLiftoffSample(event, idx)
                        }
                    }
                    commitActiveGesture()
                } else if (isDrawing) {
                    // Unrelated finger lifted while stroke wasn't bound to it
                    cancelActiveWork()
                    activeBackend?.cancelWetStroke()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                if (isPanZooming) {
                    finishPanZoom()
                } else {
                    val wasDrawing = isDrawing
                    rollbackAccidentalPalmPanIfRecent()
                    cancelActiveWork()
                    perfMonitor.recordPalmRejection()
                    onPalmRejected?.invoke()
                    if (wasDrawing) activeBackend?.cancelWetStroke() else activeBackend?.requestMultiBufferRedraw()
                }
            }
        }

        perfMonitor.recordTouchEvent(System.nanoTime() - touchStartNs, event.eventTime)
        return true
    }

    private fun beginToolPointerDown(
        event: MotionEvent,
        pointerIndex: Int,
        pointerId: Int,
        toolType: Int
    ) {
        val isBarrelEraser = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        val effectiveTool = when {
            toolType == MotionEvent.TOOL_TYPE_ERASER || isBarrelEraser -> DrawingTool.ERASER
            else -> activeTool
        }

        val screenX = event.getX(pointerIndex)
        val screenY = event.getY(pointerIndex)
        val worldX = screenToWorldX(screenX)
        val worldY = screenToWorldY(screenY)
        val now = event.eventTime

        // Prevent drawing outside the exportable paper sheet area when zoomed out
        if (effectiveTool == DrawingTool.PEN || effectiveTool == DrawingTool.HIGHLIGHTER || effectiveTool == DrawingTool.BRUSH) {
            if (!isInsidePageBounds(worldX, worldY)) {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                activePointerIsStylus = false
                return
            }
            if (!isActiveLayerEditable()) {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                activePointerIsStylus = false
                onActiveLayerBlocked?.invoke()
                return
            }
        }

        activePointerId = pointerId
        activePointerIsStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        activeEffectiveTool = effectiveTool

        when (effectiveTool) {
            DrawingTool.PEN, DrawingTool.HIGHLIGHTER, DrawingTool.BRUSH -> {
                perfMonitor.setWritingActive(true)
                if (!capabilities.isBigmeDevice) ensureMotionPredictor()?.record(event)
                isDrawing = true
                isDaemonStrokeActive = false
                strokeStartTimeMs = now
                strokeTravelWorld = 0f
                currentPredictedPoint = null
                lastTransientRectScreen = null
                activePoints.clear()
                activeRawPoints.clear()
                cache.clearActiveLayer()

                val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS
                val clampedWx = worldX.coerceIn(0f, effectivePageWidth())
                val clampedWy = worldY.coerceIn(0f, effectivePageHeight())
                val startTilt = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
                val startOrient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
                val firstPoint = smoother.reset(
                    startWorldX = clampedWx,
                    startWorldY = clampedWy,
                    rawPressure = event.getPressure(pointerIndex),
                    timestampMs = now,
                    isStylus = isStylus
                ).copy(tilt = startTilt, orientation = startOrient, timestampMs = now)
                activePoints.add(firstPoint)
                activeRawPoints.add(StrokePoint(clampedWx, clampedWy, firstPoint.pressure, startTilt, startOrient, now))

                // Initialize capacitive spike / liftoff-hook guard for this stroke
                lastAcceptedScreenX = screenX
                lastAcceptedScreenY = screenY
                lastAcceptedSampleMs = now
                avgStylusStepDp = 0f
                acceptedSampleCount = 1
                pendingSpikeScreenX = Float.NaN
                pendingSpikeScreenY = Float.NaN

                val command = buildDrawCommand(
                    previousCount = 0,
                    previousEraseRect = null,
                    predicted = null
                )
                val dirty = computeScreenRectForPoints(listOf(firstPoint), null)
                val dirtyInt = dirty.toIntRect(reusableDirtyRect)
                cache.markActiveDirty(dirtyInt)
                activeBackend?.renderWetIncrement(command, dirtyInt)
            }
            DrawingTool.ERASER -> {
                if (eraserMode == EraserMode.LASSO_AREA) {
                    eraserLassoWorldPoints.clear()
                    eraserLassoWorldPoints.add(StrokePoint(worldX, worldY))
                    eraserCursorWorld = null
                } else {
                    eraserCursorWorld = Offset(worldX, worldY)
                    lastEraserWorld = Offset(worldX, worldY)
                    hasErasedInCurrentGesture = false
                    workingPartialStrokes = null
                    eraseSegment(worldX, worldY, worldX, worldY)
                }
                activeBackend?.requestMultiBufferRedraw()
            }
            DrawingTool.SELECTOR -> {
                val selectedList = strokes.filter { it.id in selectedStrokeIds }
                val selectedBounds = computeCombinedBounds(selectedList)
                val hitImage = pageImages.asReversed().firstOrNull { img ->
                    isLayerEditable(img.layerId) && img.bounds().contains(worldX, worldY)
                }
                if (selectedBounds != null && selectedBounds.contains(worldX, worldY)) {
                    isDraggingSelection = true
                    isDraggingImage = false
                    lastSelectionDragWorld = Offset(worldX, worldY)
                    localSelectionDragOffset = Offset.Zero
                } else if (hitImage != null) {
                    isDraggingImage = true
                    isDraggingSelection = false
                    lastSelectionDragWorld = Offset(worldX, worldY)
                    localSelectionDragOffset = Offset.Zero
                    if (hitImage.id != selectedImageId) {
                        onImageSelected?.invoke(hitImage.id)
                    }
                } else {
                    isDraggingSelection = false
                    isDraggingImage = false
                    if (selectedImageId != null) {
                        onImageSelected?.invoke(null)
                    }
                    lassoWorldPoints.clear()
                    rectStartWorld = null
                    rectEndWorld = null
                    if (selectionMode == SelectionMode.LASSO) {
                        lassoWorldPoints.add(StrokePoint(worldX, worldY))
                    } else {
                        rectStartWorld = Offset(worldX, worldY)
                        rectEndWorld = Offset(worldX, worldY)
                    }
                }
                activeBackend?.requestMultiBufferRedraw()
            }
        }
    }

    /**
     * Guards against the classic active-capacitive liftoff hook (where breaking glass contact
     * emits a low-pressure jump 10–40dp sideways on ACTION_UP / ACTION_POINTER_UP).
     */
    private fun processLiftoffSample(event: MotionEvent, idx: Int) {
        val sx = event.getX(idx)
        val sy = event.getY(idx)
        val rawP = event.getPressure(idx)
        val isStylus = event.getToolType(idx) == MotionEvent.TOOL_TYPE_STYLUS
        val jumpDp = hypot(sx - lastAcceptedScreenX, sy - lastAcceptedScreenY) / density.coerceAtLeast(0.5f)
        if (isStylus && acceptedSampleCount >= 2) {
            val isLowPressureHook = jumpDp > 8f && rawP <= 0.08f
            val isSuddenLiftoffJump = jumpDp > max(16f, avgStylusStepDp * 4.5f)
            if (isLowPressureHook || isSuddenLiftoffJump) {
                return // Discard glitched capacitive liftoff hook!
            }
        }
        processInkSample(
            screenX = sx,
            screenY = sy,
            rawPressure = rawP,
            sampleTimeMs = event.eventTime,
            isStylus = isStylus,
            forceInclude = true,
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT, idx),
            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx)
        )
    }

    private fun isEventCanceledFlagSet(event: MotionEvent): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            (event.flags and MotionEvent.FLAG_CANCELED) == MotionEvent.FLAG_CANCELED
    }

    private fun processInkSample(
        screenX: Float,
        screenY: Float,
        rawPressure: Float,
        sampleTimeMs: Long,
        isStylus: Boolean,
        forceInclude: Boolean = false,
        tilt: Float = 0f,
        orientation: Float = 0f
    ) {
        if (!screenX.isFinite() || !screenY.isFinite()) return

        // 2-sample confirmation guard against active-capacitive single-frame coupling spikes
        // ("líneas raras" shooting out toward the resting palm and snapping back 4ms later).
        if (isStylus && !forceInclude && acceptedSampleCount >= 2) {
            val safeDensity = density.coerceAtLeast(0.5f)
            val stepDp = hypot(screenX - lastAcceptedScreenX, screenY - lastAcceptedScreenY) / safeDensity
            val dtMs = (sampleTimeMs - lastAcceptedSampleMs).coerceAtLeast(1L)
            if (!pendingSpikeScreenX.isNaN()) {
                val distToPendingDp = hypot(screenX - pendingSpikeScreenX, screenY - pendingSpikeScreenY) / safeDensity
                val distToLastDp = stepDp
                if (distToPendingDp < 24f && distToPendingDp < distToLastDp) {
                    // Confirmed real fast flick! Commit the held sample first, then continue with current.
                    val px = pendingSpikeScreenX
                    val py = pendingSpikeScreenY
                    val pp = pendingSpikePressure
                    val pt = pendingSpikeTimeMs
                    val ptilt = pendingSpikeTilt
                    val porient = pendingSpikeOrient
                    pendingSpikeScreenX = Float.NaN
                    pendingSpikeScreenY = Float.NaN
                    commitFilteredSample(px, py, pp, pt, isStylus, false, ptilt, porient)
                } else {
                    // Snapped back near the real nib -> discard the stray electrical spike!
                    pendingSpikeScreenX = Float.NaN
                    pendingSpikeScreenY = Float.NaN
                }
            } else if (stepDp > 28f && dtMs < 20L && avgStylusStepDp < 9f) {
                // Hold suspicious instantaneous jump for 1 sample confirmation (zero lag on normal writing)
                pendingSpikeScreenX = screenX
                pendingSpikeScreenY = screenY
                pendingSpikePressure = rawPressure
                pendingSpikeTimeMs = sampleTimeMs
                pendingSpikeTilt = tilt
                pendingSpikeOrient = orientation
                return
            }
        }

        commitFilteredSample(screenX, screenY, rawPressure, sampleTimeMs, isStylus, forceInclude, tilt, orientation)
    }

    private fun commitFilteredSample(
        screenX: Float,
        screenY: Float,
        rawPressure: Float,
        sampleTimeMs: Long,
        isStylus: Boolean,
        forceInclude: Boolean,
        tilt: Float,
        orientation: Float
    ) {
        val clampedWorldX = screenToWorldX(screenX).coerceIn(0f, effectivePageWidth())
        val clampedWorldY = screenToWorldY(screenY).coerceIn(0f, effectivePageHeight())
        val filtered = smoother.processSample(
            rawWorldX = clampedWorldX,
            rawWorldY = clampedWorldY,
            rawPressure = rawPressure,
            timestampMs = sampleTimeMs,
            isStylus = isStylus,
            density = density,
            zoomScale = zoomScale,
            stabilizationPercent = activeInkStabilizationPercent(),
            forceInclude = forceInclude
        ) ?: return
        val stepDp = hypot(screenX - lastAcceptedScreenX, screenY - lastAcceptedScreenY) / density.coerceAtLeast(0.5f)
        avgStylusStepDp = if (acceptedSampleCount <= 1) stepDp else (avgStylusStepDp * 0.72f + stepDp * 0.28f)
        acceptedSampleCount++
        lastAcceptedScreenX = screenX
        lastAcceptedScreenY = screenY
        lastAcceptedSampleMs = sampleTimeMs

        strokeTravelWorld += filtered.stepDistanceWorld
        activePoints.add(
            filtered.point.copy(
                tilt = tilt,
                orientation = orientation,
                timestampMs = sampleTimeMs
            )
        )
        activeRawPoints.add(
            StrokePoint(clampedWorldX, clampedWorldY, filtered.point.pressure, tilt, orientation, sampleTimeMs)
        )
    }

    private fun computeSafePredictedPoint(lastReal: StrokePoint, pointerId: Int): StrokePoint? {
        val minPredictWorld = (1.0f * density) / zoomScale
        val maxPredictWorld = (20f * density) / zoomScale
        val effW = effectivePageWidth()
        val effH = effectivePageHeight()

        val predictor = ensureMotionPredictor()
        if (predictor != null) {
            var predictedEvent: MotionEvent? = null
            val platformPredicted = try {
                predictedEvent = predictor.predict()
                if (predictedEvent != null) {
                    val pIdx = predictedEvent.findPointerIndex(pointerId)
                    if (pIdx >= 0) {
                        val predWorldX = screenToWorldX(predictedEvent.getX(pIdx))
                        val predWorldY = screenToWorldY(predictedEvent.getY(pIdx))
                        val dx = predWorldX - lastReal.x
                        val dy = predWorldY - lastReal.y
                        val dist = hypot(dx, dy)
                        if (dist >= minPredictWorld && dist.isFinite()) {
                            val scale = if (dist > maxPredictWorld) maxPredictWorld / dist else 1f
                            StrokePoint(
                                x = (lastReal.x + dx * scale).coerceIn(0f, effW),
                                y = (lastReal.y + dy * scale).coerceIn(0f, effH),
                                pressure = lastReal.pressure
                            )
                        } else null
                    } else null
                } else null
            } catch (_: Exception) {
                null
            } finally {
                predictedEvent?.recycle()
            }
            if (platformPredicted != null) return platformPredicted
        }

        // Pure-Kotlin velocity lookahead fallback (10ms) for E-Ink digitizers without platform prediction
        val fallback = smoother.predictTransientPoint(
            lookaheadMs = 10f,
            minDistWorld = minPredictWorld,
            maxDistWorld = (16f * density) / zoomScale
        ) ?: return null
        return fallback.copy(
            x = fallback.x.coerceIn(0f, effW),
            y = fallback.y.coerceIn(0f, effH)
        )
    }

    private fun buildDrawCommand(
        previousCount: Int,
        previousEraseRect: RectF?,
        predicted: StrokePoint?
    ): FrontBufferDrawCommand {
        val newCount = activePoints.size
        val batchPoints = if (newCount > previousCount) {
            val sliceStart = max(0, previousCount - 2)
            ArrayList<StrokePoint>(newCount - sliceStart).apply {
                for (i in sliceStart until newCount) add(activePoints[i])
            }
        } else {
            emptyList()
        }
        val tailStart = if (newCount >= 2) activePoints[newCount - 2] else null
        val tailEnd = if (newCount >= 2) activePoints[newCount - 1] else null

        return FrontBufferDrawCommand(
            previousEraseRectScreen = previousEraseRect,
            realBatchPoints = batchPoints,
            previousTotalPointCount = previousCount,
            realTailStart = tailStart,
            realTailEnd = tailEnd,
            predictedPoint = predicted,
            colorArgb = activeInkColorArgb(),
            widthDp = activeInkWidthDp(),
            usePressure = activeInkUsePressure(),
            penStyle = activeInkPenStyle(),
            nibAngleDeg = nibAngleDeg,
            opacity = activeInkOpacity(),
            isHighlighter = activeEffectiveTool == DrawingTool.HIGHLIGHTER || activeEffectiveTool == DrawingTool.BRUSH,
            density = density,
            zoomScale = zoomScale,
            panX = panX,
            panY = panY,
            smoothingPercent = activeInkSmoothingPercent()
        )
    }

    private fun computeTransientTailScreenRect(
        prev: StrokePoint,
        last: StrokePoint,
        predicted: StrokePoint?
    ): RectF {
        val midX = (prev.x + last.x) * 0.5f
        val midY = (prev.y + last.y) * 0.5f
        var minX = min(worldToScreenX(midX), worldToScreenX(last.x))
        var minY = min(worldToScreenY(midY), worldToScreenY(last.y))
        var maxX = max(worldToScreenX(midX), worldToScreenX(last.x))
        var maxY = max(worldToScreenY(midY), worldToScreenY(last.y))
        if (predicted != null) {
            val px = worldToScreenX(predicted.x)
            val py = worldToScreenY(predicted.y)
            minX = min(minX, px)
            minY = min(minY, py)
            maxX = max(maxX, px)
            maxY = max(maxY, py)
        }
        val pad = activeInkWidthDp() * density * zoomScale * 1.6f + 12f
        return RectF(minX - pad, minY - pad, maxX + pad, maxY + pad)
    }

    private fun computeScreenRectForPoints(points: List<StrokePoint>, unionWith: RectF?): RectF {
        val rect = if (unionWith != null) RectF(unionWith) else RectF()
        var hasRect = unionWith != null && !unionWith.isEmpty
        val pad = activeInkWidthDp() * density * zoomScale * 1.6f + 10f
        for (p in points) {
            val sx = worldToScreenX(p.x)
            val sy = worldToScreenY(p.y)
            if (!hasRect) {
                rect.set(sx - pad, sy - pad, sx + pad, sy + pad)
                hasRect = true
            } else {
                rect.union(sx - pad, sy - pad, sx + pad, sy + pad)
            }
        }
        return rect
    }

    private fun appendLassoPoint(wx: Float, wy: Float, minStep: Float) {
        val last = lassoWorldPoints.lastOrNull()
        if (last == null || hypot(wx - last.x, wy - last.y) >= minStep) {
            lassoWorldPoints.add(StrokePoint(wx, wy))
        }
    }

    private fun appendEraserLassoPoint(wx: Float, wy: Float, minStep: Float) {
        val last = eraserLassoWorldPoints.lastOrNull()
        if (last == null || hypot(wx - last.x, wy - last.y) >= minStep) {
            eraserLassoWorldPoints.add(StrokePoint(wx, wy))
        }
    }

    private fun canStartTwoFingerPanZoom(event: MotionEvent): Boolean {
        if (event.pointerCount < 2) return false
        if (isDaemonStrokeActive) return false
        val t0 = event.getToolType(0)
        val t1 = event.getToolType(1)
        if (t0 != MotionEvent.TOOL_TYPE_FINGER || t1 != MotionEvent.TOOL_TYPE_FINGER) return false
        if (palmRejectionMode != PalmRejectionMode.OFF) {
            // Avoid palm + finger triggering accidental zoom right while writing with stylus
            if ((System.currentTimeMillis() - lastStylusSeenMs) < 300L) return false
            val maxPalmPx = 80f * density
            if (event.getTouchMajor(0) > maxPalmPx || event.getTouchMajor(1) > maxPalmPx) return false
        }
        return true
    }

    private fun handlePanZoomMove(event: MotionEvent) {
        val idx0 = event.findPointerIndex(panPointer0Id).takeIf { it >= 0 } ?: 0
        val idx1 = event.findPointerIndex(panPointer1Id).takeIf { it >= 0 && it != idx0 }
            ?: if (idx0 == 0) 1 else 0
        if (idx0 >= event.pointerCount || idx1 >= event.pointerCount) return

        val x0 = event.getX(idx0)
        val y0 = event.getY(idx0)
        val x1 = event.getX(idx1)
        val y1 = event.getY(idx1)

        val midX = (x0 + x1) * 0.5f
        val midY = (y0 + y1) * 0.5f
        val span = hypot(x1 - x0, y1 - y0).coerceAtLeast(10f)

        val oldZoom = zoomScale
        val rawRatio = if (prevSpan > 10f) span / prevSpan else 1f
        val newZoom = (oldZoom * rawRatio).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val appliedRatio = newZoom / oldZoom

        val dx = midX - prevMidX
        val dy = midY - prevMidY
        panX = midX - (midX - panX) * appliedRatio + dx
        panY = midY - (midY - panY) * appliedRatio + dy
        zoomScale = newZoom

        clampPanBounds()

        prevMidX = midX
        prevMidY = midY
        prevSpan = span

        val now = System.currentTimeMillis()
        if (now - lastViewportNotifyMs > 120L) {
            lastViewportNotifyMs = now
            onViewportChanged?.invoke(zoomScale, Offset(panX, panY))
        }
        activeBackend?.requestMultiBufferRedraw()
    }

    private fun finishPanZoom() {
        isPanZooming = false
        isSingleFingerPanning = false
        panPointer0Id = MotionEvent.INVALID_POINTER_ID
        panPointer1Id = MotionEvent.INVALID_POINTER_ID
        activePointerId = MotionEvent.INVALID_POINTER_ID
        clampPanBounds()
        cache.needsBackgroundRebuild = true
        cache.needsCommittedRebuild = true
        onViewportChanged?.invoke(zoomScale, Offset(panX, panY))
        // Redraw SurfaceView first (rebuilding committedBitmap at the new zoom/pan while overlay is paused),
        // then re-enable Bigme ION overlay so it seeds directly from the freshly rebuilt bitmap without stale flash.
        activeBackend?.requestMultiBufferRedraw()
        (activeBackend as? BigmeNativeSurfaceBackend)?.let { bigme ->
            syncBigmeBackendLiveParams(bigme)
        }
    }

    private fun clampPanBounds() {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val effPageW = if (pageWidthPx > 0f) max(pageWidthPx, w) else w
        val effPageH = if (pageHeightPx > 0f) max(pageHeightPx, h) else h
        val scaledW = effPageW * zoomScale
        val scaledH = effPageH * zoomScale

        val minX = min(w * 0.25f - scaledW, w - scaledW)
        val maxX = max(w * 0.75f, 0f)
        val minY = min(h * 0.25f - scaledH, h - scaledH)
        val maxY = max(h * 0.75f, 0f)

        panX = panX.coerceIn(minX, maxX)
        panY = panY.coerceIn(minY, maxY)
    }

    private fun activeInkColorArgb(): Long = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> highlighterColorArgb
        DrawingTool.BRUSH -> brushColorArgb
        else -> penColorArgb
    }

    private fun activeInkWidthDp(): Float = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> highlighterWidthDp
        DrawingTool.BRUSH -> brushWidthDp
        else -> penWidthDp
    }

    private fun activeInkOpacity(): Float = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> highlighterOpacity
        DrawingTool.BRUSH -> brushOpacity
        else -> 1f
    }

    private fun activeInkUsePressure(): Boolean = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> false
        DrawingTool.BRUSH -> activeBrushPreset.pressureSensitivity
        else -> pressureSensitivity
    }

    private fun activeInkSmoothingPercent(): Int = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> highlighterSmoothingPercent
        DrawingTool.BRUSH -> activeBrushPreset.smoothingPercent
        else -> penSmoothingPercent
    }

    private fun activeInkStabilizationPercent(): Int = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER -> highlighterStabilizationPercent
        DrawingTool.BRUSH -> activeBrushPreset.stabilizationPercent
        else -> penStabilizationPercent
    }

    private fun activeInkPenStyle(): PenStyle = when (activeEffectiveTool) {
        DrawingTool.HIGHLIGHTER, DrawingTool.BRUSH -> PenStyle.PEN
        else -> penStyle
    }

    private fun finalizeCompletedPenStroke() {
        if (!isDrawing || activePoints.isEmpty()) {
            cancelActiveWork()
            return
        }
        val isHigh = activeEffectiveTool == DrawingTool.HIGHLIGHTER
        val isBrush = activeEffectiveTool == DrawingTool.BRUSH
        val isBrushHighlighter = isBrush && activeBrushPreset.kind == BrushKind.HIGHLIGHTER
        // Hold pen-down/pen-up pressure floor for standard Pen so letter ends stay full & natural
        if (!isHigh && !isBrush && activeInkPenStyle() == PenStyle.PEN && activeInkUsePressure()) {
            AdaptiveStrokeSmoother.holdEndPressure(activePoints, holdCount = 3)
        }
        val brushSnap = if (isBrush) {
            activeBrushPreset.copy(
                colorArgb = brushColorArgb,
                baseSizeDp = brushWidthDp,
                opacity = brushOpacity
            )
        } else null
        val completed = InkStroke(
            points = activePoints.toList(),
            colorArgb = activeInkColorArgb(),
            widthDp = activeInkWidthDp(),
            usePressure = activeInkUsePressure(),
            penStyle = activeInkPenStyle(),
            nibAngleDeg = if (isBrush) activeBrushPreset.nibAngleDeg else nibAngleDeg,
            opacity = activeInkOpacity(),
            isHighlighter = isHigh || isBrushHighlighter,
            highlighterTip = if (isHigh) highlighterTip else HighlighterTip.ROUND,
            brushStyle = if (isBrush) (activeBrushPreset.kind.toLegacyArtisticStyle() ?: brushStyle) else null,
            layerId = activeLayerId,
            smoothingPercent = activeInkSmoothingPercent(),
            rawPoints = if (activeRawPoints.isNotEmpty()) activeRawPoints.toList() else null,
            brushSnapshot = brushSnap,
            brushEngineVersion = activeBrushPreset.engineVersion
        )
        val isTopVisibleLayer = layers.lastOrNull { it.visible }?.id == activeLayerId
        // Highlighter strokes sit behind opaque ink, and strokes on lower layers must tuck under upper layers
        val appended = if (!isHigh && !isBrushHighlighter && isTopVisibleLayer) {
            cache.appendStrokeIncremental(
                stroke = completed,
                pageWidthPx = effectivePageWidth(),
                pageHeightPx = effectivePageHeight(),
                density = density,
                zoomScale = zoomScale,
                panX = panX,
                panY = panY,
                renderer = uiStrokeRenderer
            )
        } else {
            false
        }
        if (appended) {
            perfMonitor.recordCacheUpdate(wasFullRebuild = false)
        } else {
            cache.needsCommittedRebuild = true
        }
        cancelActiveWork()
        activeBackend?.commitWetStroke()
        onStrokeCompleted?.invoke(completed)
        updateDiagnosticsContext(extraStrokePoints = completed.points.size)
        perfMonitor.setWritingActive(false)
    }

    private fun commitActiveGesture() {
        var committedStroke = false
        when (activeEffectiveTool) {
            DrawingTool.PEN, DrawingTool.HIGHLIGHTER, DrawingTool.BRUSH -> {
                if (isDrawing && activePoints.isNotEmpty()) {
                    committedStroke = true
                    finalizeCompletedPenStroke()
                }
            }
            DrawingTool.ERASER -> {
                if (eraserMode == EraserMode.LASSO_AREA && eraserLassoWorldPoints.size >= 3) {
                    val editableStrokes = strokes.filter { isLayerEditable(it.layerId) }
                    val lockedStrokes = strokes.filterNot { isLayerEditable(it.layerId) }
                    val updatedEditable = StrokeGeometry.eraseStrokesInsidePolygon(editableStrokes, eraserLassoWorldPoints)
                    if (updatedEditable != null) {
                        cache.needsCommittedRebuild = true
                        onLassoEraseCommitted?.invoke(lockedStrokes + updatedEditable)
                    }
                }
            }
            DrawingTool.SELECTOR -> {
                if (isDraggingSelection) {
                    val delta = localSelectionDragOffset
                    localSelectionDragOffset = Offset.Zero
                    if (delta.x != 0f || delta.y != 0f) {
                        onSelectionMoved?.invoke(delta)
                    }
                } else if (isDraggingImage) {
                    val delta = localSelectionDragOffset
                    localSelectionDragOffset = Offset.Zero
                    if (delta.x != 0f || delta.y != 0f) {
                        onSelectedImageMoved?.invoke(delta)
                    }
                } else if (selectionMode == SelectionMode.LASSO && lassoWorldPoints.isNotEmpty()) {
                    val isTap = lassoWorldPoints.size < 4 || computePathSpan(lassoWorldPoints) < (14f * density) / zoomScale
                    onLassoSelectionCompleted?.invoke(lassoWorldPoints.toList(), isTap)
                } else if (rectStartWorld != null && rectEndWorld != null) {
                    val s = rectStartWorld!!
                    val e = rectEndWorld!!
                    val dx = abs(e.x - s.x)
                    val dy = abs(e.y - s.y)
                    val isTap = dx < (12f * density) / zoomScale && dy < (12f * density) / zoomScale
                    val pad = if (isTap) (14f * density) / zoomScale else 0f
                    val bounds = StrokeBounds(
                        left = min(s.x, e.x) - pad,
                        top = min(s.y, e.y) - pad,
                        right = max(s.x, e.x) + pad,
                        bottom = max(s.y, e.y) + pad
                    )
                    onSelectionBoxCompleted?.invoke(bounds, isTap)
                }
            }
        }
        if (!committedStroke) {
            cancelActiveWork()
            activeBackend?.requestMultiBufferRedraw()
        }
    }

    private fun cancelActiveWork() {
        isDrawing = false
        isDaemonStrokeActive = false
        isSingleFingerPanning = false
        singlePanThresholdCrossed = false
        perfMonitor.setWritingActive(false)
        activePoints.clear()
        activeRawPoints.clear()
        currentPredictedPoint = null
        lastTransientRectScreen = null
        cache.clearActiveLayer()
        eraserCursorWorld = null
        lastEraserWorld = null
        hasErasedInCurrentGesture = false
        workingPartialStrokes = null
        eraserLassoWorldPoints.clear()
        lassoWorldPoints.clear()
        rectStartWorld = null
        rectEndWorld = null
        isDraggingSelection = false
        isDraggingImage = false
        lastSelectionDragWorld = null
        localSelectionDragOffset = Offset.Zero
        activePointerId = MotionEvent.INVALID_POINTER_ID
        activePointerIsStylus = false
        pendingSpikeScreenX = Float.NaN
        pendingSpikeScreenY = Float.NaN
    }

    private fun eraseSegment(ax: Float, ay: Float, bx: Float, by: Float) {
        if (eraserMode == EraserMode.PARTIAL_SEGMENT) {
            val radiusWorld = (14f * density) / zoomScale
            val currentList = workingPartialStrokes ?: strokes
            var modified = false
            val nextList = ArrayList<InkStroke>(currentList.size)
            for (s in currentList) {
                if (!isLayerEditable(s.layerId)) {
                    nextList.add(s)
                    continue
                }
                val split = StrokeGeometry.partialEraseStroke(s, ax, ay, bx, by, radiusWorld, density)
                if (split == null) {
                    nextList.add(s)
                } else {
                    modified = true
                    nextList.addAll(split)
                }
            }
            if (modified) {
                workingPartialStrokes = nextList
                val isFirst = !hasErasedInCurrentGesture
                hasErasedInCurrentGesture = true
                cache.needsCommittedRebuild = true
                onPartialEraseCommitted?.invoke(nextList, isFirst)
            }
        } else {
            eraseAtWorldPoint(bx, by)
        }
    }

    private fun eraseAtWorldPoint(wx: Float, wy: Float) {
        val radiusWorld = (18f * density) / zoomScale
        val hitIds = findStrokesNearPoint(
            strokes = strokes.filter { isLayerEditable(it.layerId) },
            excludedIds = locallyErasedIds,
            x = wx,
            y = wy,
            radiusWorld = radiusWorld,
            density = density
        )
        if (hitIds.isNotEmpty()) {
            locallyErasedIds.addAll(hitIds)
            val isFirst = !hasErasedInCurrentGesture
            hasErasedInCurrentGesture = true
            cache.needsCommittedRebuild = true
            onEraseStrokeHit?.invoke(hitIds, isFirst)
        }
    }

    private fun isSinglePointerAllowed(motionEvent: MotionEvent, index: Int): Boolean {
        val toolType = motionEvent.getToolType(index)
        if (toolType == MotionEvent.TOOL_TYPE_STYLUS ||
            toolType == MotionEvent.TOOL_TYPE_ERASER ||
            toolType == MotionEvent.TOOL_TYPE_MOUSE
        ) {
            return true
        }
        return when (palmRejectionMode) {
            PalmRejectionMode.OFF -> true
            PalmRejectionMode.STYLUS_ONLY -> false
            PalmRejectionMode.SMART -> {
                val palmThresholdPx = 64f * density
                if (motionEvent.getTouchMajor(index) > palmThresholdPx) return false
                val stylusRecentlyUsed = (System.currentTimeMillis() - lastStylusSeenMs) < 2500L
                !stylusRecentlyUsed
            }
        }
    }

    private fun effectivePageWidth(): Float =
        if (pageWidthPx > 0f) pageWidthPx else width.toFloat().coerceAtLeast(1f)

    private fun effectivePageHeight(): Float =
        if (pageHeightPx > 0f) pageHeightPx else height.toFloat().coerceAtLeast(1f)

    private fun isInsidePageBounds(wx: Float, wy: Float): Boolean {
        return wx in 0f..effectivePageWidth() && wy in 0f..effectivePageHeight()
    }

    private fun isActiveLayerEditable(): Boolean {
        val active = layers.firstOrNull { it.id == activeLayerId } ?: layers.lastOrNull() ?: return true
        return active.visible && !active.locked
    }

    private fun isLayerEditable(rawLayerId: String?): Boolean {
        val defaultId = layers.firstOrNull()?.id ?: DocumentPage.DEFAULT_LAYER_ID
        val targetId = if (rawLayerId != null && layers.any { it.id == rawLayerId }) rawLayerId else defaultId
        val layer = layers.firstOrNull { it.id == targetId } ?: return true
        return layer.visible && !layer.locked
    }

    private fun getSelectionDashEffect(zoom: Float): DashPathEffect {
        val qZoom = (zoom * 20f).toInt() / 20f
        if (cachedSelectionDashEffect == null || abs(cachedSelectionDashZoom - qZoom) > 0.01f) {
            cachedSelectionDashZoom = qZoom
            cachedSelectionDashEffect = DashPathEffect(
                floatArrayOf(10f * density / zoom, 6f * density / zoom),
                0f
            )
        }
        return cachedSelectionDashEffect!!
    }

    private fun getLassoDashEffect(zoom: Float): DashPathEffect {
        val qZoom = (zoom * 20f).toInt() / 20f
        if (cachedLassoDashEffect == null || abs(cachedLassoDashZoom - qZoom) > 0.01f) {
            cachedLassoDashZoom = qZoom
            cachedLassoDashEffect = DashPathEffect(
                floatArrayOf(8f * density / zoom, 5f * density / zoom),
                0f
            )
        }
        return cachedLassoDashEffect!!
    }

    private fun emitProbeReport() {
        val report = BigmeEpdBridge.probeStaticCapabilities(
            activeBackendName = activeBackend?.backendType?.displayName ?: "N/A",
            connectionStatus = lastBigmeStatus,
            daemonEventsCount = lastBigmeDaemonEventCount
        )
        onBigmeProbeUpdated?.invoke(report)
    }

    private fun updateDiagnosticsContext(extraStrokePoints: Int = 0) {
        var totalPoints = extraStrokePoints
        for (s in strokes) totalPoints += s.points.size
        val totalStrokes = strokes.size + if (extraStrokePoints > 0) 1 else 0
        perfMonitor.updateEngineContext(
            backendName = activeBackend?.backendType?.displayName ?: "N/A",
            predictionEnabled = motionPredictionEnabled,
            strokeCount = totalStrokes,
            pointCount = totalPoints
        )
    }

    private fun screenToWorldX(sx: Float): Float = (sx - panX) / zoomScale
    private fun screenToWorldY(sy: Float): Float = (sy - panY) / zoomScale
    private fun worldToScreenX(wx: Float): Float = wx * zoomScale + panX
    private fun worldToScreenY(wy: Float): Float = wy * zoomScale + panY

    private fun computePathSpan(pts: List<StrokePoint>): Float {
        if (pts.size < 2) return 0f
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in pts) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return hypot(maxX - minX, maxY - minY)
    }

    private fun RectF.toIntRect(out: Rect): Rect? {
        if (isEmpty) return null
        out.set(
            floor(left).toInt().coerceIn(0, width),
            floor(top).toInt().coerceIn(0, height),
            ceil(right).toInt().coerceIn(0, width),
            ceil(bottom).toInt().coerceIn(0, height)
        )
        return if (out.isEmpty) null else out
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        activeBackend?.release()
        activeBackend = null
        cache.recycle()
    }

    companion object {
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 4.0f
    }
}

private fun findStrokesNearPoint(
    strokes: List<InkStroke>,
    excludedIds: Set<String>,
    x: Float,
    y: Float,
    radiusWorld: Float,
    density: Float
): List<String> {
    val hit = ArrayList<String>()
    for (stroke in strokes) {
        if (stroke.id in excludedIds) continue
        val halfWidthPx = stroke.widthDp * density * 0.5f
        val effectiveRadius = radiusWorld + halfWidthPx
        val box = stroke.boundingBox()
        if (x < box.left - effectiveRadius || x > box.right + effectiveRadius ||
            y < box.top - effectiveRadius || y > box.bottom + effectiveRadius
        ) {
            continue
        }
        val pts = stroke.points
        if (pts.size == 1) {
            if (hypot(pts[0].x - x, pts[0].y - y) <= effectiveRadius) {
                hit.add(stroke.id)
            }
            continue
        }
        var touched = false
        for (i in 1 until pts.size) {
            val dist = pointToSegmentDistance(x, y, pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y)
            if (dist <= effectiveRadius) {
                touched = true
                break
            }
        }
        if (touched) hit.add(stroke.id)
    }
    return hit
}

private fun pointToSegmentDistance(
    px: Float,
    py: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float
): Float {
    val dx = x2 - x1
    val dy = y2 - y1
    val lenSq = dx * dx + dy * dy
    if (lenSq == 0f) return hypot(px - x1, py - y1)
    val t = ((px - x1) * dx + (py - y1) * dy) / lenSq
    val clampedT = t.coerceIn(0f, 1f)
    val projX = x1 + clampedT * dx
    val projY = y1 + clampedT * dy
    return hypot(px - projX, py - projY)
}

private fun computeCombinedBounds(strokes: List<InkStroke>): StrokeBounds? {
    if (strokes.isEmpty()) return null
    var left = Float.MAX_VALUE
    var top = Float.MAX_VALUE
    var right = -Float.MAX_VALUE
    var bottom = -Float.MAX_VALUE
    for (s in strokes) {
        val b = s.boundingBox()
        left = min(left, b.left)
        top = min(top, b.top)
        right = max(right, b.right)
        bottom = max(bottom, b.bottom)
    }
    return StrokeBounds(left, top, right, bottom)
}
