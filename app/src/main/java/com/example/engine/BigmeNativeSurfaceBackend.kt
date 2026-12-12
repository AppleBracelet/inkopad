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
    private val srcBlitPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }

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

    // Tracks whether Bigme's binder InputListener actually fired on this device
    private val daemonEventCounter = AtomicInteger(0)
    @Volatile
    private var lastDaemonEventUptimeMs: Long = 0L

    // Last drawn stroke screen bbox in ION buffer (for silent ghost-free clearing on pen-up)
    private val ionStrokeBbox = Rect()
    private var hasIonStrokeInk = false

    val isDaemonConnected: Boolean get() = isConnected

    /**
     * True when Bigme's binder InputListener has actively delivered pen events recently,
     * telling [InkSurfaceView] to ignore duplicate MotionEvent stylus strokes.
     */
    fun isDaemonDeliveringStylusEvents(): Boolean {
        return isConnected &&
            penModeActive &&
            !uiOverlayBlocking &&
            daemonEventCounter.get() > 0 &&
            (SystemClock.uptimeMillis() - lastDaemonEventUptimeMs) < 10_000L
    }

    fun updateLivePenStyle(widthPx: Float, colorInt: Int) {
        liveStrokeWidthPx = widthPx.coerceAtLeast(1.5f)
        liveStrokeColorInt = colorInt
    }

    fun setPenModeActive(active: Boolean) {
        if (penModeActive == active) return
        penModeActive = active
        applyDaemonGateState()
    }

    override fun onUiOverlayVisibilityChanged(overlayOpen: Boolean) {
        if (uiOverlayBlocking == overlayOpen) return
        uiOverlayBlocking = overlayOpen
        applyDaemonGateState()
        if (!overlayOpen && isSurfaceReady) {
            requestMultiBufferRedraw()
        }
    }

    override fun onHostWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) {
            setDaemonInputAndOverlay(inputEnabled = false, overlayEnabled = false)
        } else if (isSurfaceReady) {
            if (!isConnected) {
                attemptAttach()
            } else {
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
            isConnected = true

            runCatching { setBlend?.invoke(client, true) }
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
     * Hybrid path: when touches arrive through standard Android MotionEvent (for instance,
     * finger drawing or if B7 Pro's active capacitive pen doesn't trigger binder InputListener),
     * we STILL paint directly onto Bigme's ION buffer + trigger fast `MODE_HANDWRITE` partial EPD refresh!
     */
    override fun renderWetIncrement(command: FrontBufferDrawCommand, dirtyScreenRect: Rect?) {
        if (!isSurfaceReady) return
        val startNs = System.nanoTime()

        // 1. Update activeBitmap so canonical scene stays consistent
        if (command.realBatchPoints.isNotEmpty()) {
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
                        opacity = command.opacity
                    )
                    ac.restore()
                }
            }
        }

        // 2. If connected to Bigme's ION Canvas, paint directly to ION + partial MODE_HANDWRITE refresh
        val c = clientObj
        val ionCanvas = if (isConnected && c != null && !uiOverlayBlocking) {
            runCatching { mGetCanvas?.invoke(c) as? Canvas }.getOrNull()
        } else null

        if (ionCanvas != null && command.realBatchPoints.isNotEmpty()) {
            ionCanvas.save()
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
                density = command.density
            )
            ionCanvas.restore()

            if (dirtyScreenRect != null && !dirtyScreenRect.isEmpty) {
                if (!hasIonStrokeInk) {
                    ionStrokeBbox.set(dirtyScreenRect)
                    hasIonStrokeInk = true
                } else {
                    ionStrokeBbox.union(dirtyScreenRect)
                }
                runCatching {
                    mInValidate?.invoke(c, dirtyScreenRect, MODE_HANDWRITE)
                }
            }
        } else {
            // Fallback direct SurfaceView post if ION canvas wasn't available
            renderSceneToSurfaceView(syncIonOverlay = false, forceGu16 = false, includeActive = true)
        }

        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    override fun commitWetStroke() {
        if (!isSurfaceReady) return
        // 1. Blit canonical committedBitmap (with full AA, pressure, calligraphy) onto SurfaceView
        renderSceneToSurfaceView(syncIonOverlay = false, forceGu16 = false, includeActive = false)
        // 2. Silently wipe stroke bbox from ION buffer (NO inValidate) to avoid ghosting & double-pipeline shift
        if (hasIonStrokeInk && !ionStrokeBbox.isEmpty) {
            clearIonRegionSilently(ionStrokeBbox)
            hasIonStrokeInk = false
            ionStrokeBbox.setEmpty()
        }
    }

    override fun cancelWetStroke() {
        if (!isSurfaceReady) return
        renderSceneToSurfaceView(syncIonOverlay = isConnected, forceGu16 = true, includeActive = false)
        hasIonStrokeInk = false
        ionStrokeBbox.setEmpty()
    }

    override fun requestMultiBufferRedraw(dirtyScreenRect: Rect?) {
        if (!isSurfaceReady) return
        // Push canonical scene to SurfaceView and sync ION overlay with clean GU16 update if connected
        renderSceneToSurfaceView(
            syncIonOverlay = isConnected && !uiOverlayBlocking,
            forceGu16 = isConnected && !uiOverlayBlocking,
            dirtyRegion = dirtyScreenRect,
            includeActive = false
        )
    }

    fun triggerHardwareGc16Refresh(): Boolean {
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

    private fun clearIonRegionSilently(region: Rect) {
        val c = clientObj ?: return
        if (!isConnected) return
        runCatching {
            val ionCanvas = mGetCanvas?.invoke(c) as? Canvas ?: return
            ionCanvas.save()
            ionCanvas.clipRect(region)
            ionCanvas.drawColor(Color.WHITE)
            ionCanvas.restore()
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

        if (syncIonOverlay && isConnected) {
            val c = clientObj
            if (c != null) {
                runCatching {
                    val ionCanvas = mGetCanvas?.invoke(c) as? Canvas
                    if (ionCanvas != null) {
                        synchronized(cache.lock) {
                            cache.committedBitmap?.let { bmp ->
                                ionCanvas.drawBitmap(bmp, 0f, 0f, srcBlitPaint)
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
            }
        }
        perfMonitor.recordRenderDuration(System.nanoTime() - startNs)
    }

    private fun disconnectClient() {
        val c = clientObj
        clientObj = null
        isConnected = false
        if (c != null) {
            runCatching { mSetInputEnabled?.invoke(c, false) }
            runCatching { mSetOverlayEnabled?.invoke(c, false) }
            runCatching { mDisconnect?.invoke(c) }
            runCatching { mUnBindView?.invoke(c) }
        }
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
        private var firstMoveOfStroke = false
        private var lastCommitMs = 0L
        private var strokeDownWallNs = 0L
        private val accumDirty = Rect()
        private var hasAccumDirty = false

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

                if (c != null && !isEraser) {
                    val ionCanvas = runCatching { mGetCanvas?.invoke(c) as? Canvas }.getOrNull()
                    if (ionCanvas != null) {
                        when (action) {
                            ACTION_DOWN -> {
                                lastX = x
                                lastY = y
                                firstMoveOfStroke = true
                                hasAccumDirty = false
                                lastCommitMs = nowUptime
                                strokeDownWallNs = daemonWallNs
                                ionPaint.strokeWidth = liveStrokeWidthPx
                                ionPaint.color = liveStrokeColorInt
                            }
                            ACTION_MOVE -> {
                                ionCanvas.drawLine(lastX, lastY, x, y, ionPaint)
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

                                if (!hasIonStrokeInk) {
                                    ionStrokeBbox.set(l, t, r, b)
                                    hasIonStrokeInk = true
                                } else {
                                    ionStrokeBbox.union(l, t, r, b)
                                }

                                if (firstMoveOfStroke || (nowUptime - lastCommitMs) >= COMMIT_INTERVAL_MS) {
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
                            }
                            ACTION_UP, ACTION_LEAVE -> {
                                if (hasAccumDirty) {
                                    runCatching {
                                        mInValidate?.invoke(c, accumDirty, MODE_HANDWRITE)
                                    }
                                    hasAccumDirty = false
                                }
                                lastX = x
                                lastY = y
                                strokeDownWallNs = 0L
                            }
                        }
                    }
                }

                if (count == 1 || count % 50 == 0) {
                    mainHandler.post {
                        onStatusChanged("Conectado (InputListener activo: $count ev.)", count)
                    }
                }

                mainHandler.post {
                    when (action) {
                        ACTION_DOWN -> stylusSink.onBigmeDaemonStrokeBegin(x, y, rawP, nowUptime, isEraser)
                        ACTION_MOVE -> stylusSink.onBigmeDaemonStrokeMove(x, y, rawP, nowUptime)
                        ACTION_UP, ACTION_LEAVE -> stylusSink.onBigmeDaemonStrokeEnd(x, y, rawP, nowUptime)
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
