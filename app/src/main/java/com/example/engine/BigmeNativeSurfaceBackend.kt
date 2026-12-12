package com.example.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import com.example.ui.canvas.InkStrokeRenderer
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

/**
 * Callback marshaled onto the main UI thread when Bigme's native daemon delivers stylus input.
 */
interface BigmeDaemonStylusSink {
    fun onBigmeDaemonStrokeBegin(viewX: Float, viewY: Float, pressure: Float, timestampMs: Long, isEraser: Boolean)
    fun onBigmeDaemonStrokeMove(viewX: Float, viewY: Float, pressure: Float, timestampMs: Long)
    fun onBigmeDaemonStrokeEnd(viewX: Float, viewY: Float, pressure: Float, timestampMs: Long)
}

/**
 * Original, zero-root Bigme E-Ink backend communicating reflectively with `com.xrz.HandwrittenClient`
 * when present in Bigme's Android framework boot classpath.
 *
 * Key safety guarantees for Bigme B7 Pro Color:
 * 1. Zero root / zero invasive permissions; every reflective call is guarded with runCatching.
 * 2. Caches Method references once on attach (zero reflection lookup on stroke move hot path).
 * 3. Automatically disables daemon overlay whenever Compose menus/dialogs/popovers open or when
 *    non-pen tools (Eraser/Selector/Pinch-Zoom) are active.
 * 4. Dual-capture resilience: if the B7 Pro's active capacitive pen dispatches events through
 *    `InputListener`, the binder thread paints directly to the ION buffer; if the B7 Pro routes
 *    stylus events only through standard Android MotionEvents, `renderWetIncrement` STILL uses
 *    the ION buffer + `MODE_HANDWRITE` partial EPD refresh!
 * 5. If `com.xrz.HandwrittenClient` is absent or blocked by Android 14 firmware policy, notifies
 *    [onFallbackRequired] immediately so the host switches seamlessly to [IncrementalCanvasBackend].
 */
class BigmeNativeSurfaceBackend(
    context: Context,
    private val cache: DryLayerCache,
    private val sceneDrawer: InkSceneDrawer,
    private val perfMonitor: InkPerformanceMonitor,
    private val stylusSink: BigmeDaemonStylusSink,
    private val onStatusChanged: (status: String, daemonEventCount: Int) -> Unit,
    private val onFallbackRequired: (reason: String) -> Unit
) : InkRenderBackend {

    override val backendType: InkBackendType = InkBackendType.BIGME_EINK_NATIVE

    private val surfaceView = SurfaceView(context).apply {
        setZOrderOnTop(false)
    }
    override val view: View get() = surfaceView

    private val mainHandler = Handler(Looper.getMainLooper())
    private val fallbackRenderer = InkStrokeRenderer()
    private val surfaceLock = Any()
    private val ionCanvasLock = Any()
    private val ionBboxLock = Any()
    private val partialLockRect = Rect()
    private val srcBlitPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }

    @Volatile
    private var binderStrokeInProgress = false

    // Reflective handle + cached Method pointers (resolved once on attach)
    private var clientObj: Any? = null
    private var mGetCanvas: Method? = null
    private var mInValidate: Method? = null
    private var mSetInputEnabled: Method? = null
    private var mSetOverlayEnabled: Method? = null
    private var mSetBlendEnabled: Method? = null
    private var mUpdateLayout: Method? = null
    private var mUpdateRotation: Method? = null
    private var mDisconnect: Method? = null
    private var mUnBindView: Method? = null
    @Volatile
    private var cachedIonCanvas: Canvas? = null

    @Volatile
    private var isSurfaceReady = false
    @Volatile
    private var isConnected = false
    @Volatile
    private var isAttaching = false
    @Volatile
    private var uiOverlayBlocking = false
    @Volatile
    private var penModeActive = true

    // Live style mirrored to binder thread for fast ION stroke painting
    @Volatile
    private var liveStrokeWidthPx: Float = 6f
    @Volatile
    private var liveStrokeColorInt: Int = Color.BLACK
    @Volatile
    private var liveUsePressure: Boolean = true
    @Volatile
    private var liveActiveLayerEditable: Boolean = true
    @Volatile
    private var livePageClipLeft: Float = 0f
    @Volatile
    private var livePageClipTop: Float = 0f
    @Volatile
    private var livePageClipRight: Float = 0f
    @Volatile
    private var livePageClipBottom: Float = 0f

    // Tracks whether Bigme's binder InputListener actually fired on this device
    private val daemonEventCounter = AtomicInteger(0)
    @Volatile
    private var lastDaemonEventUptimeMs: Long = 0L

    // Lock-free queue coalescing binder touch samples onto a single main-thread drain runnable
    // (eliminates 225 lambda allocations/sec and Looper message flooding during fast writing).
    private data class DaemonTouchEvent(
        val action: Int,
        val x: Float,
        val y: Float,
        val pressure: Float,
        val timestampMs: Long,
        val isEraser: Boolean
    )
    private val daemonEventQueue = ConcurrentLinkedQueue<DaemonTouchEvent>()
    private val drainScheduled = AtomicBoolean(false)
    private val drainDaemonEventsRunnable: Runnable = Runnable {
        drainScheduled.set(false)
        while (true) {
            val ev = daemonEventQueue.poll() ?: break
            when (ev.action) {
                ACTION_DOWN -> stylusSink.onBigmeDaemonStrokeBegin(ev.x, ev.y, ev.pressure, ev.timestampMs, ev.isEraser)
                ACTION_MOVE -> stylusSink.onBigmeDaemonStrokeMove(ev.x, ev.y, ev.pressure, ev.timestampMs)
                ACTION_UP, ACTION_LEAVE -> stylusSink.onBigmeDaemonStrokeEnd(ev.x, ev.y, ev.pressure, ev.timestampMs)
            }
        }
        // Handle race where a new event arrived just before drainScheduled became false
        if (!daemonEventQueue.isEmpty() && drainScheduled.compareAndSet(false, true)) {
            mainHandler.post(drainDaemonEventsRunnable)
        }
    }

    // Debounced SurfaceView + ION sync so consecutive rapid letters NEVER trigger full-screen
    // SurfaceFlinger composes or contend on ionCanvasLock while the user is writing a word.
    @Volatile
    private var pendingSurfaceCommit = false
    private val pendingSurfaceCommitRunnable = Runnable {
        flushPendingSurfaceCommit(allowSkipIfDrawing = true)
    }

    // Last drawn stroke screen bbox in ION buffer (for silent canonical sync on pen-up pause)
    private val ionStrokeBbox = Rect()
    private var hasIonStrokeInk = false

    // Warmup counter for partial lockCanvas fallback (used for Highlighter / Artistic Brushes)
    private var fullFrameWarmupRemaining = 2

    val isDaemonConnected: Boolean get() = isConnected

    /**
     * True once Bigme's binder InputListener has delivered at least one pen event in this session
     * while ION pen mode is active. No artificial idle timeout, so Android MotionEvent can NEVER
     * collide with HandwrittenClient and corrupt strokes after a reading/thinking pause!
     */
    fun isDaemonDeliveringStylusEvents(): Boolean {
        return isConnected &&
            penModeActive &&
            !uiOverlayBlocking &&
            daemonEventCounter.get() > 0
    }

    fun updateLivePenStyle(widthPx: Float, colorInt: Int, usePressure: Boolean = liveUsePressure) {
        liveStrokeWidthPx = widthPx.coerceAtLeast(1.5f)
        liveStrokeColorInt = colorInt
        liveUsePressure = usePressure
    }

    fun updatePageClipRect(left: Float, top: Float, right: Float, bottom: Float) {
        livePageClipLeft = left
        livePageClipTop = top
        livePageClipRight = right
        livePageClipBottom = bottom
    }

    fun setActiveLayerEditable(editable: Boolean) {
        liveActiveLayerEditable = editable
    }

    fun setPenModeActive(active: Boolean) {
        if (penModeActive == active) return
        if (!active && pendingSurfaceCommit) {
            // Flush accumulated ION strokes to SurfaceView BEFORE turning off the overlay so ink never flickers
            flushPendingSurfaceCommit(allowSkipIfDrawing = false, syncIon = false)
        }
        penModeActive = active
        if (active && isConnected && !uiOverlayBlocking) {
            // Seed ION buffer with current canonical bitmap before re-enabling overlay
            // so stale pre-pan/pre-erase pixels never flash on top of SurfaceView.
            syncIonFromCommitted(dirtyRegion = null, forceGu16 = false)
        }
        applyDaemonGateState()
    }

    override fun onUiOverlayVisibilityChanged(overlayOpen: Boolean) {
        if (uiOverlayBlocking == overlayOpen) return
        if (overlayOpen && pendingSurfaceCommit) {
            flushPendingSurfaceCommit(allowSkipIfDrawing = false, syncIon = false)
        }
        uiOverlayBlocking = overlayOpen
        if (!overlayOpen && isConnected && penModeActive) {
            syncIonFromCommitted(dirtyRegion = null, forceGu16 = false)
        }
        applyDaemonGateState()
        if (!overlayOpen && isSurfaceReady) {
            fullFrameWarmupRemaining = 2
            requestMultiBufferRedraw()
        }
    }

    override fun onHostWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) {
            if (pendingSurfaceCommit) {
                flushPendingSurfaceCommit(allowSkipIfDrawing = false, syncIon = false)
            }
            setDaemonInputAndOverlay(inputEnabled = false, overlayEnabled = false)
        } else if (isSurfaceReady) {
            fullFrameWarmupRemaining = 2
            if (!isConnected) {
                attemptAttach()
            } else {
                if (penModeActive && !uiOverlayBlocking) {
                    syncIonFromCommitted(dirtyRegion = null, forceGu16 = false)
                }
                applyDaemonGateState()
                requestMultiBufferRedraw()
            }
        }
    }

    private fun applyDaemonGateState() {
        val allowDaemon = isConnected && penModeActive && !uiOverlayBlocking
        setDaemonInputAndOverlay(inputEnabled = allowDaemon, overlayEnabled = allowDaemon)
    }

    private fun setDaemonInputAndOverlay(inputEnabled: Boolean, overlayEnabled: Boolean) {
        val c = clientObj ?: return
        runCatching { mSetInputEnabled?.invoke(c, inputEnabled) }
        runCatching { mSetOverlayEnabled?.invoke(c, overlayEnabled) }
    }

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            attemptAttach()
            renderSceneToSurfaceView(syncIonOverlay = isConnected, forceGu16 = false)
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            isSurfaceReady = width > 0 && height > 0
            if (isSurfaceReady) {
                if (!isConnected) {
                    attemptAttach()
                } else {
                    val c = clientObj
                    runCatching { mUpdateLayout?.invoke(c) }
                    runCatching { mUpdateRotation?.invoke(c) }
                }
                renderSceneToSurfaceView(syncIonOverlay = isConnected, forceGu16 = false)
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            disconnectClient()
        }
    }

    init {
        surfaceView.holder.addCallback(holderCallback)
    }

    private fun attemptAttach() {
        if (isConnected || isAttaching || !isSurfaceReady) return
        val w = surfaceView.width
        val h = surfaceView.height
        if (w <= 0 || h <= 0) return

        isAttaching = true
        try {
            val cls = Class.forName(BigmeEpdBridge.HANDWRITTEN_CLIENT_CLASS)
            val listenerCls = Class.forName(BigmeEpdBridge.INPUT_LISTENER_CLASS)

            val client = cls.getConstructor(Context::class.java).newInstance(surfaceView.context)
            val bindView = cls.getMethod("bindView", View::class.java)
            val registerListener = cls.getMethod("registerInputListener", listenerCls)
            val connect = cls.getMethod("connect", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)

            val getCanvas = cls.getMethod("getCanvas")
            val inValidate = cls.getMethod("inValidate", Rect::class.java, Int::class.javaPrimitiveType)
            val setInput = cls.getMethod("setInputEnabled", Boolean::class.javaPrimitiveType)
            val setOverlay = cls.getMethod("setOverlayEnabled", Boolean::class.javaPrimitiveType)
            val setBlend = runCatching { cls.getMethod("setBlendEnabled", Boolean::class.javaPrimitiveType) }.getOrNull()
            val updateLayout = runCatching { cls.getMethod("updateLayout") }.getOrNull()
            val updateRotation = runCatching { cls.getMethod("updateRotation") }.getOrNull()
            val disconnect = runCatching { cls.getMethod("disconnect") }.getOrNull()
            val unBind = runCatching { cls.getMethod("unBindView") }.getOrNull()

            bindView.invoke(client, surfaceView)

            val proxy = Proxy.newProxyInstance(
                cls.classLoader,
                arrayOf(listenerCls),
                BinderInputHandler()
            )
            registerListener.invoke(client, proxy)

            val connected = (connect.invoke(client, w, h) as? Boolean) == true
            if (!connected) {
                runCatching { disconnect?.invoke(client) }
                runCatching { unBind?.invoke(client) }
                val reason = "HandwrittenClient.connect($w, $h) devolvió false"
                onStatusChanged(reason, daemonEventCounter.get())
                onFallbackRequired(reason)
                return
            }

            runCatching { updateLayout?.invoke(client) }
            runCatching { updateRotation?.invoke(client) }

            clientObj = client
            mGetCanvas = getCanvas
            mInValidate = inValidate
            mSetInputEnabled = setInput
            mSetOverlayEnabled = setOverlay
            mSetBlendEnabled = setBlend
            mUpdateLayout = updateLayout
            mUpdateRotation = updateRotation
            mDisconnect = disconnect
            mUnBindView = unBind
            cachedIonCanvas = runCatching { getCanvas.invoke(client) as? Canvas }.getOrNull()
            isConnected = true

            runCatching { setBlend?.invoke(client, true) }
            BigmeEpdBridge.setSurfaceViewRefreshMode(surfaceView, BigmeEpdBridge.EINK_HANDWRITE_MODE)
            // Seed the newly allocated ION buffer with the canonical committed scene before enabling overlay
            syncIonFromCommitted(dirtyRegion = null, forceGu16 = false)
            applyDaemonGateState()

            onStatusChanged("Conectado (ION ${w}×${h} activo)", daemonEventCounter.get())
        } catch (t: Throwable) {
            val cause = (t as? InvocationTargetException)?.cause ?: t
            val reason = "${cause.javaClass.simpleName}: ${cause.message ?: "bloqueado por firmware"}"
            disconnectClient()
            onStatusChanged("Fallback ($reason)", daemonEventCounter.get())
            onFallbackRequired(reason)
        } finally {
            isAttaching = false
        }
    }

    /**
     * Hybrid path:
     * - When `penModeActive` and connected to Bigme's ION overlay (e.g. finger drawing in FINGER mode
     *   or fallback stylus MotionEvents), paints directly onto Bigme's ION buffer + `MODE_HANDWRITE`.
     * - When `!penModeActive` or `command.isHighlighter` (Highlighter / Artistic Brush where the ION
     *   overlay is intentionally paused), pushes ONLY the small dirty rectangle directly via
     *   `SurfaceHolder.lockCanvas(dirtyRect)` for smooth low-CPU E-Ink updates.
     */
    override fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?) {
        if (!isSurfaceReady) return
        val startNs = System.nanoTime()

        // 1. Update activeBitmap so canonical scene stays consistent (skip for live highlighter/brush)
        if (!command.isHighlighter && command.realBatchPoints.isNotEmpty()) {
            synchronized(cache.lock) {
                cache.activeCanvas?.let { ac ->
                    ac.save()
                    ac.translate(command.panX, command.panY)
                    ac.scale(command.zoomScale, command.zoomScale)
                    fallbackRenderer.drawIncrementalBatch(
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

        // 2. If pen mode + ION overlay are active, paint directly to ION + partial MODE_HANDWRITE refresh
        val c = clientObj
        val useIonOverlay = isConnected && c != null && penModeActive && !uiOverlayBlocking && !command.isHighlighter
        val ionCanvas = if (useIonOverlay) {
            runCatching { mGetCanvas?.invoke(c) as? Canvas }.getOrNull()
        } else null

        if (ionCanvas != null && command.realBatchPoints.isNotEmpty()) {
            synchronized(ionCanvasLock) {
                ionCanvas.save()
                if (livePageClipRight > livePageClipLeft && livePageClipBottom > livePageClipTop) {
                    ionCanvas.clipRect(livePageClipLeft, livePageClipTop, livePageClipRight, livePageClipBottom)
                }
                ionCanvas.translate(command.panX, command.panY)
                ionCanvas.scale(command.zoomScale, command.zoomScale)
                fallbackRenderer.drawIncrementalBatch(
                    canvas = ionCanvas,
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
                ionCanvas.restore()
            }

            if (dirtyScreenRect != null && !dirtyScreenRect.isEmpty) {
                synchronized(ionBboxLock) {
                    if (!hasIonStrokeInk) {
                        ionStrokeBbox.set(dirtyScreenRect)
                        hasIonStrokeInk = true
                    } else {
                        ionStrokeBbox.union(dirtyScreenRect)
                    }
                }
                runCatching {
                    mInValidate?.invoke(c, dirtyScreenRect, MODE_HANDWRITE)
                }
            }
        } else {
            // Fast partial dirty-rect SurfaceView update for Highlighter / Artistic Brushes / fallback
            renderWetDirtyRectToSurfaceView(dirtyScreenRect)
        }

        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    override fun commitWetStroke() {
        if (!isSurfaceReady) return
        fullFrameWarmupRemaining = 2
        // When Bigme's ION overlay is actively displaying the live pen ink and committedBitmap
        // was already updated incrementally in RAM, defer the full-screen SurfaceView commit +
        // silent ION sync until the user pauses (~450ms). This eliminates full-screen SurfaceFlinger
        // composes and ionCanvasLock contention between consecutive rapid letters!
        val canDeferOnIon = isConnected &&
            penModeActive &&
            !uiOverlayBlocking &&
            !cache.needsCommittedRebuild &&
            !cache.needsBackgroundRebuild
        if (canDeferOnIon) {
            pendingSurfaceCommit = true
            mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
            mainHandler.postDelayed(pendingSurfaceCommitRunnable, SURFACE_COMMIT_IDLE_MS)
            return
        }
        flushPendingSurfaceCommit(allowSkipIfDrawing = true, syncIon = isConnected && penModeActive && !uiOverlayBlocking)
    }

    private fun flushPendingSurfaceCommit(
        allowSkipIfDrawing: Boolean,
        syncIon: Boolean = isConnected && penModeActive && !uiOverlayBlocking
    ) {
        mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
        if (allowSkipIfDrawing && binderStrokeInProgress) {
            // User already started the next rapid letter; keep pending flag so next pen-up flushes.
            return
        }
        pendingSurfaceCommit = false
        if (!isSurfaceReady) return
        // 1. Blit canonical committedBitmap onto SurfaceView once during writing pause
        renderSceneToSurfaceView(syncIonOverlay = false, forceGu16 = false, includeActive = false)
        // 2. Silently sync ONLY the accumulated strokes' bbox in ION from committedBitmap (PorterDuff.SRC, NO inValidate)
        val regionToSync = synchronized(ionBboxLock) {
            if ((!allowSkipIfDrawing || !binderStrokeInProgress) && hasIonStrokeInk && !ionStrokeBbox.isEmpty) {
                val copy = Rect(ionStrokeBbox)
                hasIonStrokeInk = false
                ionStrokeBbox.setEmpty()
                copy
            } else null
        }
        if (syncIon && regionToSync != null && (!allowSkipIfDrawing || !binderStrokeInProgress)) {
            syncIonFromCommitted(dirtyRegion = regionToSync, forceGu16 = false)
        }
    }

    override fun cancelWetStroke() {
        mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
        pendingSurfaceCommit = false
        if (!isSurfaceReady) return
        fullFrameWarmupRemaining = 2
        val syncIon = isConnected && penModeActive && !uiOverlayBlocking
        renderSceneToSurfaceView(syncIonOverlay = syncIon, forceGu16 = syncIon, includeActive = false)
        synchronized(ionBboxLock) {
            hasIonStrokeInk = false
            ionStrokeBbox.setEmpty()
        }
    }

    override fun requestMultiBufferRedraw(dirtyScreenRect: Rect?) {
        mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
        pendingSurfaceCommit = false
        if (!isSurfaceReady) return
        fullFrameWarmupRemaining = 2
        // Only sync ION + GU16 when the ION overlay is actively displayed (never spam GU16 during
        // live pan/zoom, eraser gestures, selection drags, or when Compose overlays are open).
        val syncIon = isConnected && penModeActive && !uiOverlayBlocking
        renderSceneToSurfaceView(
            syncIonOverlay = syncIon,
            forceGu16 = syncIon,
            dirtyRegion = dirtyScreenRect,
            includeActive = false
        )
    }

    fun triggerHardwareGc16Refresh(): Boolean {
        mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
        pendingSurfaceCommit = false
        val c = clientObj ?: return false
        if (!isConnected || !isSurfaceReady) return false
        return runCatching {
            val rect = Rect(0, 0, surfaceView.width, surfaceView.height)
            if (rect.isEmpty) return@runCatching false
            renderSceneToSurfaceView(syncIonOverlay = true, forceGu16 = false)
            mInValidate?.invoke(c, rect, MODE_GC16)
            true
        }.getOrDefault(false)
    }

    private fun syncIonFromCommitted(dirtyRegion: Rect?, forceGu16: Boolean) {
        val c = clientObj ?: return
        if (!isConnected) return
        runCatching {
            val ionCanvas = mGetCanvas?.invoke(c) as? Canvas ?: return
            synchronized(ionCanvasLock) {
                synchronized(cache.lock) {
                    val bmp = cache.committedBitmap ?: return
                    if (dirtyRegion != null && !dirtyRegion.isEmpty) {
                        val clipped = Rect(
                            dirtyRegion.left.coerceIn(0, bmp.width),
                            dirtyRegion.top.coerceIn(0, bmp.height),
                            dirtyRegion.right.coerceIn(0, bmp.width),
                            dirtyRegion.bottom.coerceIn(0, bmp.height)
                        )
                        if (!clipped.isEmpty) {
                            ionCanvas.save()
                            ionCanvas.clipRect(clipped)
                            ionCanvas.drawBitmap(bmp, clipped, clipped, srcBlitPaint)
                            ionCanvas.restore()
                        }
                    } else {
                        ionCanvas.drawBitmap(bmp, 0f, 0f, srcBlitPaint)
                    }
                }
            }
            if (forceGu16) {
                val rect = dirtyRegion ?: Rect(0, 0, surfaceView.width, surfaceView.height)
                if (!rect.isEmpty) {
                    mInValidate?.invoke(c, rect, MODE_GU16)
                }
            }
        }
    }

    private fun renderWetDirtyRectToSurfaceView(dirtyScreenRect: Rect?) {
        synchronized(surfaceLock) {
            val w = surfaceView.width
            val h = surfaceView.height
            if (!isSurfaceReady || w <= 0 || h <= 0) return
            val holder = surfaceView.holder
            if (dirtyScreenRect == null || dirtyScreenRect.isEmpty || fullFrameWarmupRemaining > 0) {
                var surfaceCanvas: Canvas? = null
                try {
                    surfaceCanvas = holder.lockCanvas()
                    if (surfaceCanvas != null) {
                        sceneDrawer.drawPersistentScene(
                            canvas = surfaceCanvas,
                            width = surfaceCanvas.width,
                            height = surfaceCanvas.height,
                            includeActiveWetLayer = true
                        )
                    }
                } catch (_: Throwable) {
                    // Surface may be tearing down concurrently
                } finally {
                    if (surfaceCanvas != null) {
                        runCatching { holder.unlockCanvasAndPost(surfaceCanvas) }
                    }
                }
                if (fullFrameWarmupRemaining > 0) fullFrameWarmupRemaining--
            } else {
                partialLockRect.set(
                    (dirtyScreenRect.left - 4).coerceIn(0, w),
                    (dirtyScreenRect.top - 4).coerceIn(0, h),
                    (dirtyScreenRect.right + 4).coerceIn(0, w),
                    (dirtyScreenRect.bottom + 4).coerceIn(0, h)
                )
                if (partialLockRect.isEmpty) return
                var surfaceCanvas: Canvas? = null
                try {
                    surfaceCanvas = holder.lockCanvas(partialLockRect)
                    if (surfaceCanvas != null) {
                        sceneDrawer.drawWetSceneInDirtyRect(
                            canvas = surfaceCanvas,
                            width = w,
                            height = h,
                            dirtyRect = partialLockRect
                        )
                    }
                } catch (_: Throwable) {
                    // Surface may be tearing down concurrently
                } finally {
                    if (surfaceCanvas != null) {
                        runCatching { holder.unlockCanvasAndPost(surfaceCanvas) }
                    }
                }
            }
        }
    }

    private fun renderSceneToSurfaceView(
        syncIonOverlay: Boolean,
        forceGu16: Boolean,
        dirtyRegion: Rect? = null,
        includeActive: Boolean = false
    ) {
        if (!isSurfaceReady) return
        val startNs = System.nanoTime()
        synchronized(surfaceLock) {
            val holder = surfaceView.holder
            var surfaceCanvas: Canvas? = null
            try {
                surfaceCanvas = holder.lockCanvas()
                if (surfaceCanvas != null) {
                    sceneDrawer.drawPersistentScene(
                        canvas = surfaceCanvas,
                        width = surfaceCanvas.width,
                        height = surfaceCanvas.height,
                        includeActiveWetLayer = includeActive
                    )
                }
            } catch (_: Throwable) {
                // Surface may be tearing down concurrently
            } finally {
                if (surfaceCanvas != null) {
                    runCatching { holder.unlockCanvasAndPost(surfaceCanvas) }
                }
            }
        }

        if (syncIonOverlay && isConnected) {
            syncIonFromCommitted(dirtyRegion = dirtyRegion, forceGu16 = forceGu16)
        }
        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    private fun disconnectClient() {
        mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
        pendingSurfaceCommit = false
        daemonEventQueue.clear()
        cachedIonCanvas = null
        val c = clientObj
        clientObj = null
        isConnected = false
        if (c != null) {
            runCatching { mSetInputEnabled?.invoke(c, false) }
            runCatching { mSetOverlayEnabled?.invoke(c, false) }
            runCatching { mDisconnect?.invoke(c) }
            runCatching { mUnBindView?.invoke(c) }
        }
        BigmeEpdBridge.setSurfaceViewRefreshMode(surfaceView, BigmeEpdBridge.EINK_DEFAULT_MODE)
        mGetCanvas = null
        mInValidate = null
        mSetInputEnabled = null
        mSetOverlayEnabled = null
        mSetBlendEnabled = null
        mUpdateLayout = null
        mUpdateRotation = null
        mDisconnect = null
        mUnBindView = null
    }

    override fun release() {
        surfaceView.holder.removeCallback(holderCallback)
        isSurfaceReady = false
        disconnectClient()
    }

    /**
     * Binder-thread InvocationHandler for `com.xrz.HandwrittenClient$InputListener`.
     * Paints immediately to the shared ION Canvas with non-AA strokes (avoiding EPD train-track ghosts),
     * batches partial `MODE_HANDWRITE` refreshes at ~16ms, and forwards points to the main thread.
     */
    private inner class BinderInputHandler : InvocationHandler {
        private val ionPaint = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var lastX = 0f
        private var lastY = 0f
        private var lastIonPressure = 0.6f
        private var avgStepDist = 0f
        private var strokeSampleCount = 0
        private var pendingOutlierX = Float.NaN
        private var pendingOutlierY = Float.NaN
        private var strokePaintingToIon = false
        private var firstMoveOfStroke = false
        private var lastCommitMs = 0L
        private var strokeDownWallNs = 0L
        private val accumDirty = Rect()
        private var hasAccumDirty = false

        private fun resolveIonCanvas(client: Any): Canvas? {
            val cached = cachedIonCanvas
            if (cached != null) return cached
            val fresh = runCatching { mGetCanvas?.invoke(client) as? Canvas }.getOrNull()
            cachedIonCanvas = fresh
            return fresh
        }

        private fun isInsideLivePageClip(x: Float, y: Float): Boolean {
            val l = livePageClipLeft
            val t = livePageClipTop
            val r = livePageClipRight
            val b = livePageClipBottom
            if (r <= l || b <= t) return true
            return x in l..r && y in t..b
        }

        override fun invoke(proxy: Any?, method: Method, args: Array<out Any?>?): Any? {
            if (method.name == "onInputTouch" && args != null && args.size >= 5) {
                if (!penModeActive || uiOverlayBlocking || !isConnected) {
                    return 0
                }
                val action = (args[0] as? Int) ?: return 0
                val x = ((args[1] as? Int) ?: 0).toFloat()
                val y = ((args[2] as? Int) ?: 0).toFloat()
                val rawP = ((args[3] as? Int) ?: 2048).toFloat() / 4096f
                val tool = (args[4] as? Int) ?: TOOL_PEN

                // Ignore pure finger events here so Android's normal MotionEvent handles pinch-zoom/pan cleanly
                if (tool == TOOL_FINGER) return 0

                val count = daemonEventCounter.incrementAndGet()
                val nowUptime = SystemClock.uptimeMillis()
                lastDaemonEventUptimeMs = nowUptime

                val daemonWallNs = if (args.size >= 6) {
                    when (val rawTs = args[5]) {
                        is Long -> rawTs
                        is Int -> rawTs.toLong()
                        else -> 0L
                    }
                } else 0L

                val isEraser = (tool == TOOL_RUBBER)
                val c = clientObj
                var emitX = x
                var emitY = y
                var skipForwardToUi = false

                if (c != null && !isEraser) {
                    val ionCanvas = resolveIonCanvas(c)
                    if (ionCanvas != null) {
                        when (action) {
                            ACTION_DOWN -> {
                                binderStrokeInProgress = true
                                // Cancel any deferred SurfaceView flush immediately so the new stroke
                                // gets 100% uncontended EPD HAL bandwidth.
                                mainHandler.removeCallbacks(pendingSurfaceCommitRunnable)
                                lastX = x
                                lastY = y
                                avgStepDist = 0f
                                strokeSampleCount = 1
                                pendingOutlierX = Float.NaN
                                pendingOutlierY = Float.NaN
                                lastIonPressure = if (rawP <= 0.01f) 0.6f else rawP.coerceIn(0.15f, 1.2f)
                                strokePaintingToIon = liveActiveLayerEditable && isInsideLivePageClip(x, y)
                                firstMoveOfStroke = true
                                hasAccumDirty = false
                                lastCommitMs = nowUptime
                                strokeDownWallNs = daemonWallNs
                                ionPaint.strokeWidth = (
                                    liveStrokeWidthPx * InkStrokeRenderer.inkWeightFactor(lastIonPressure, liveUsePressure)
                                ).coerceAtLeast(1.2f)
                                ionPaint.color = liveStrokeColorInt
                                if (strokePaintingToIon) {
                                    // Paint initial dot AND invalidate immediately so stroke starts,
                                    // short flicks, periods, and "i" dots appear at t=0 without waiting for MOVE.
                                    val pad = ionPaint.strokeWidth.toInt() + 3
                                    synchronized(ionCanvasLock) {
                                        val clipL = livePageClipLeft
                                        val clipT = livePageClipTop
                                        val clipR = livePageClipRight
                                        val clipB = livePageClipBottom
                                        if (clipR > clipL && clipB > clipT) {
                                            ionCanvas.save()
                                            ionCanvas.clipRect(clipL, clipT, clipR, clipB)
                                            ionCanvas.drawPoint(x, y, ionPaint)
                                            ionCanvas.restore()
                                        } else {
                                            ionCanvas.drawPoint(x, y, ionPaint)
                                        }
                                    }
                                    val dotL = x.toInt() - pad
                                    val dotT = y.toInt() - pad
                                    val dotR = x.toInt() + pad
                                    val dotB = y.toInt() + pad
                                    accumDirty.set(dotL, dotT, dotR, dotB)
                                    synchronized(ionBboxLock) {
                                        if (!hasIonStrokeInk) {
                                            ionStrokeBbox.set(dotL, dotT, dotR, dotB)
                                            hasIonStrokeInk = true
                                        } else {
                                            ionStrokeBbox.union(dotL, dotT, dotR, dotB)
                                        }
                                    }
                                    runCatching {
                                        mInValidate?.invoke(c, accumDirty, MODE_HANDWRITE)
                                    }
                                    hasAccumDirty = false
                                }
                            }
                            ACTION_MOVE -> {
                                val dx = x - lastX
                                val dy = y - lastY
                                val stepDist = kotlin.math.hypot(dx, dy)
                                // Skip zero-delta duplicates so ION and main-thread queue stay clean
                                if (stepDist < 0.5f) {
                                    skipForwardToUi = true
                                } else if (strokeSampleCount >= 2 && stepDist > 85f && avgStepDist < 14f) {
                                    // Active capacitive pen single-sample spike guard: require confirmation
                                    // from a second nearby sample before accepting a massive instantaneous jump.
                                    if (pendingOutlierX.isNaN() ||
                                        kotlin.math.hypot(x - pendingOutlierX, y - pendingOutlierY) > 45f
                                    ) {
                                        pendingOutlierX = x
                                        pendingOutlierY = y
                                        skipForwardToUi = true
                                    } else {
                                        pendingOutlierX = Float.NaN
                                        pendingOutlierY = Float.NaN
                                    }
                                } else {
                                    pendingOutlierX = Float.NaN
                                    pendingOutlierY = Float.NaN
                                }

                                if (!skipForwardToUi && strokePaintingToIon) {
                                    avgStepDist = if (strokeSampleCount <= 1) stepDist else (avgStepDist * 0.7f + stepDist * 0.3f)
                                    strokeSampleCount++
                                    val clampedP = if (rawP <= 0.01f) lastIonPressure else rawP.coerceIn(0.15f, 1.2f)
                                    lastIonPressure = lastIonPressure * 0.30f + clampedP * 0.70f
                                    ionPaint.strokeWidth = (
                                        liveStrokeWidthPx * InkStrokeRenderer.inkWeightFactor(lastIonPressure, liveUsePressure)
                                    ).coerceAtLeast(1.2f)
                                    ionPaint.color = liveStrokeColorInt

                                    synchronized(ionCanvasLock) {
                                        val clipL = livePageClipLeft
                                        val clipT = livePageClipTop
                                        val clipR = livePageClipRight
                                        val clipB = livePageClipBottom
                                        if (clipR > clipL && clipB > clipT) {
                                            ionCanvas.save()
                                            ionCanvas.clipRect(clipL, clipT, clipR, clipB)
                                            ionCanvas.drawLine(lastX, lastY, x, y, ionPaint)
                                            ionCanvas.restore()
                                        } else {
                                            ionCanvas.drawLine(lastX, lastY, x, y, ionPaint)
                                        }
                                    }

                                    val pad = ionPaint.strokeWidth.toInt() + 4
                                    val l = min(lastX, x).toInt() - pad
                                    val t = min(lastY, y).toInt() - pad
                                    val r = max(lastX, x).toInt() + pad
                                    val b = max(lastY, y).toInt() + pad

                                    if (!hasAccumDirty) {
                                        accumDirty.set(l, t, r, b)
                                        hasAccumDirty = true
                                    } else {
                                        accumDirty.union(l, t, r, b)
                                    }

                                    synchronized(ionBboxLock) {
                                        if (!hasIonStrokeInk) {
                                            ionStrokeBbox.set(l, t, r, b)
                                            hasIonStrokeInk = true
                                        } else {
                                            ionStrokeBbox.union(l, t, r, b)
                                        }
                                    }

                                    val shouldFlush = (firstMoveOfStroke && (stepDist >= 5f || (nowUptime - lastCommitMs) >= 8L)) ||
                                        (nowUptime - lastCommitMs) >= COMMIT_INTERVAL_MS
                                    if (shouldFlush) {
                                        val wasFirst = firstMoveOfStroke
                                        firstMoveOfStroke = false
                                        runCatching {
                                            mInValidate?.invoke(c, accumDirty, MODE_HANDWRITE)
                                        }
                                        if (wasFirst && strokeDownWallNs > 0L) {
                                            val elapsedMs = ((System.currentTimeMillis() * 1_000_000L) - strokeDownWallNs) / 1_000_000f
                                            if (elapsedMs in 0f..5000f) {
                                                perfMonitor.recordBigmeDaemonPaintMs(elapsedMs)
                                            }
                                        }
                                        hasAccumDirty = false
                                        lastCommitMs = nowUptime
                                    }
                                    lastX = x
                                    lastY = y
                                } else if (!skipForwardToUi) {
                                    lastX = x
                                    lastY = y
                                }
                            }
                            ACTION_UP, ACTION_LEAVE -> {
                                // Active capacitive pen liftoff hook guard: as the tip breaks capacitance
                                // on rapid lift, raw /dev/input can emit a stray jump with near-zero pressure.
                                // Clamp the endpoint to the last clean coordinate so letters never get hooks.
                                val liftJump = kotlin.math.hypot(x - lastX, y - lastY)
                                if (strokeSampleCount >= 2 && liftJump > 14f && rawP <= 0.05f) {
                                    emitX = lastX
                                    emitY = lastY
                                }
                                if (strokePaintingToIon && hasAccumDirty) {
                                    runCatching {
                                        mInValidate?.invoke(c, accumDirty, MODE_HANDWRITE)
                                    }
                                    hasAccumDirty = false
                                }
                                strokePaintingToIon = false
                                binderStrokeInProgress = false
                                lastX = emitX
                                lastY = emitY
                                strokeDownWallNs = 0L
                                pendingOutlierX = Float.NaN
                                pendingOutlierY = Float.NaN
                            }
                        }
                    }
                }

                // Report daemon activation ONCE (never mid-stroke!) so Compose never recomposes
                // and triggers SurfaceFlinger/EPD HAL stalls while the user is writing fast.
                if (count == 1) {
                    mainHandler.post {
                        onStatusChanged("Conectado (InputListener activo)", count)
                    }
                }

                if (!skipForwardToUi) {
                    daemonEventQueue.add(
                        DaemonTouchEvent(
                            action = action,
                            x = emitX,
                            y = emitY,
                            pressure = rawP,
                            timestampMs = nowUptime,
                            isEraser = isEraser
                        )
                    )
                    if (drainScheduled.compareAndSet(false, true)) {
                        mainHandler.post(drainDaemonEventsRunnable)
                    }
                }
                return 0
            }
            return when (method.name) {
                "toString" -> "InkNote.BigmeBinderInputHandler"
                "hashCode" -> System.identityHashCode(this)
                "equals" -> args?.getOrNull(0) === proxy
                else -> null
            }
        }
    }

    companion object {
        private const val COMMIT_INTERVAL_MS = 16L
        private const val SURFACE_COMMIT_IDLE_MS = 450L

        private const val ACTION_DOWN = 1
        private const val ACTION_MOVE = 2
        private const val ACTION_UP = 3
        private const val ACTION_LEAVE = 4

        private const val TOOL_PEN = 0
        private const val TOOL_RUBBER = 1
        private const val TOOL_FINGER = 2

        const val MODE_HANDWRITE = 1029
        const val MODE_GU16 = 132
        const val MODE_GC16 = 4
    }
}
