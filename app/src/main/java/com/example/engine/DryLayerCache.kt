package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import com.example.model.CanvasLayer
import com.example.model.DocumentPage
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.TemplateSpacing
import com.example.ui.canvas.InkStrokeRenderer
import java.io.File
import kotlin.math.abs

/**
 * Separated offscreen layer cache preventing full-document redraws during writing:
 * - Layer 0 (backgroundBitmap): paper + base image + template (rebuilt only on template/viewport change).
 * - Layer 1 (committedBitmap): Layer 0 + dry strokes, updated O(1) incrementally on each pen-up.
 * - Layer 2 (activeBitmap): current real wet stroke only (never predicted points).
 */
class DryLayerCache {

    val lock = Any()

    var backgroundBitmap: Bitmap? = null
        private set
    private var backgroundCanvas: Canvas? = null

    var committedBitmap: Bitmap? = null
        private set
    private var committedCanvas: Canvas? = null

    var activeBitmap: Bitmap? = null
        private set
    var activeCanvas: Canvas? = null
        private set

    var cacheZoom: Float = 1f
        private set
    var cachePanX: Float = 0f
        private set
    var cachePanY: Float = 0f
        private set

    var needsBackgroundRebuild: Boolean = true
    var needsCommittedRebuild: Boolean = true

    // Tracks stroke IDs already drawn incrementally onto committedBitmap so Compose syncState
    // does not trigger a redundant full-document rebuild immediately after pen-up.
    private val incrementallyAppendedIds = LinkedHashSet<String>()
    private var lastSyncedStrokeIds: List<String> = emptyList()

    private val paperPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val pageBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val activeDirtyRect = Rect()
    private var hasActiveDirty = false
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val bitmapBlitPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pageRect = RectF()
    private val baseDestRect = Rect()
    private val imgDestRect = RectF()
    private val imageBitmapCache = HashMap<String, Bitmap>()

    fun getOrLoadImageBitmap(path: String): Bitmap? {
        imageBitmapCache[path]?.let { if (!it.isRecycled) return it }
        val file = File(path)
        if (!file.exists()) return null
        val decoded = runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        imageBitmapCache[path] = decoded
        return decoded
    }

    fun ensureSize(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        var resized = false
        synchronized(lock) {
            if (backgroundBitmap == null || backgroundBitmap?.width != width || backgroundBitmap?.height != height) {
                backgroundBitmap?.recycle()
                backgroundBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                backgroundCanvas = Canvas(backgroundBitmap!!)
                needsBackgroundRebuild = true
                resized = true
            }
            if (committedBitmap == null || committedBitmap?.width != width || committedBitmap?.height != height) {
                committedBitmap?.recycle()
                committedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                committedCanvas = Canvas(committedBitmap!!)
                needsCommittedRebuild = true
                resized = true
            }
            if (activeBitmap == null || activeBitmap?.width != width || activeBitmap?.height != height) {
                activeBitmap?.recycle()
                activeBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                activeCanvas = Canvas(activeBitmap!!)
                activeDirtyRect.setEmpty()
                hasActiveDirty = false
                resized = true
            }
        }
        return resized
    }

    fun markActiveDirty(rect: Rect?) {
        if (rect == null || rect.isEmpty) return
        synchronized(lock) {
            if (!hasActiveDirty) {
                activeDirtyRect.set(rect)
                hasActiveDirty = true
            } else {
                activeDirtyRect.union(rect)
            }
        }
    }

    fun clearActiveLayer() {
        synchronized(lock) {
            val bmp = activeBitmap ?: return
            val ac = activeCanvas ?: return
            if (hasActiveDirty && !activeDirtyRect.isEmpty) {
                // Fast targeted clear (~25KB vs 8.5MB full-screen erase on Bigme E-Ink CPU!)
                val l = (activeDirtyRect.left - 8).coerceIn(0, bmp.width).toFloat()
                val t = (activeDirtyRect.top - 8).coerceIn(0, bmp.height).toFloat()
                val r = (activeDirtyRect.right + 8).coerceIn(0, bmp.width).toFloat()
                val b = (activeDirtyRect.bottom + 8).coerceIn(0, bmp.height).toFloat()
                ac.drawRect(l, t, r, b, clearPaint)
            } else {
                bmp.eraseColor(Color.TRANSPARENT)
            }
            activeDirtyRect.setEmpty()
            hasActiveDirty = false
        }
    }

    /**
     * Appends a single finalized stroke onto the committed bitmap in O(1) without redrawing prior strokes.
     */
    fun appendStrokeIncremental(
        stroke: InkStroke,
        pageWidthPx: Float,
        pageHeightPx: Float,
        density: Float,
        zoomScale: Float,
        panX: Float,
        panY: Float,
        renderer: InkStrokeRenderer
    ): Boolean {
        synchronized(lock) {
            val canvas = committedCanvas ?: return false
            val bmp = committedBitmap ?: return false
            if (needsCommittedRebuild || needsBackgroundRebuild ||
                abs(cacheZoom - zoomScale) > 0.001f ||
                abs(cachePanX - panX) > 0.5f ||
                abs(cachePanY - panY) > 0.5f
            ) {
                return false
            }
            val effW = if (pageWidthPx > 0f) pageWidthPx else bmp.width.toFloat()
            val effH = if (pageHeightPx > 0f) pageHeightPx else bmp.height.toFloat()
            canvas.save()
            canvas.translate(panX, panY)
            canvas.scale(zoomScale, zoomScale)
            // Clip strictly to paper page bounds so strokes never spill outside exportable sheet
            canvas.clipRect(0f, 0f, effW, effH)
            renderer.drawStroke(
                canvas = canvas,
                stroke = stroke,
                density = density,
                scale = 1f
            )
            canvas.restore()
            incrementallyAppendedIds.add(stroke.id)
            return true
        }
    }

    /**
     * Checks whether the updated stroke list from Compose represents ONLY the strokes
     * we already drew incrementally, avoiding an unnecessary O(N) full cache rebuild.
     */
    fun evaluateStrokesSync(newStrokes: List<InkStroke>, selectedIdsChanged: Boolean): Boolean {
        synchronized(lock) {
            val newIds = newStrokes.map { it.id }
            if (selectedIdsChanged) {
                incrementallyAppendedIds.clear()
                lastSyncedStrokeIds = newIds
                return true // rebuild needed
            }
            if (incrementallyAppendedIds.isNotEmpty() &&
                isPureIncrementalAppend(lastSyncedStrokeIds, newIds, incrementallyAppendedIds)
            ) {
                incrementallyAppendedIds.clear()
                lastSyncedStrokeIds = newIds
                return false // skip rebuild!
            }
            val changed = newIds != lastSyncedStrokeIds
            if (changed) {
                incrementallyAppendedIds.clear()
                lastSyncedStrokeIds = newIds
            }
            return changed
        }
    }

    fun rebuildIfNeeded(
        strokes: List<InkStroke>,
        pageImages: List<PageImage>,
        layers: List<CanvasLayer>,
        selectedImageId: String?,
        locallyErasedIds: Set<String>,
        selectedStrokeIds: Set<String>,
        baseBitmap: Bitmap?,
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        templateColorArgb: Long,
        templateOpacity: Float,
        pageWidthPx: Float,
        pageHeightPx: Float,
        highContrastTheme: Boolean,
        density: Float,
        zoomScale: Float,
        panX: Float,
        panY: Float,
        renderer: InkStrokeRenderer
    ): Boolean {
        synchronized(lock) {
            if (!needsBackgroundRebuild && !needsCommittedRebuild) return false
            val bgBmp = backgroundBitmap ?: return false
            val bgCanvas = backgroundCanvas ?: return false
            val comCanvas = committedCanvas ?: return false
            val w = bgBmp.width.toFloat()
            val h = bgBmp.height.toFloat()
            val effPageW = if (pageWidthPx > 0f) pageWidthPx else w
            val effPageH = if (pageHeightPx > 0f) pageHeightPx else h

            if (needsBackgroundRebuild) {
                bgCanvas.drawColor(if (highContrastTheme) Color.WHITE else Color.rgb(225, 222, 215))
                bgCanvas.save()
                bgCanvas.translate(panX, panY)
                bgCanvas.scale(zoomScale, zoomScale)

                pageRect.set(0f, 0f, effPageW, effPageH)
                bgCanvas.drawRect(pageRect, paperPaint)

                // Always draw subtle page border so sheet boundary is unmistakable when zoomed out
                pageBorderPaint.color = if (highContrastTheme) Color.BLACK else Color.rgb(165, 160, 150)
                pageBorderPaint.strokeWidth = (1.5f * density) / zoomScale
                bgCanvas.drawRect(pageRect, pageBorderPaint)

                bgCanvas.save()
                bgCanvas.clipRect(pageRect)
                baseBitmap?.let { base ->
                    baseDestRect.set(0, 0, effPageW.toInt(), effPageH.toInt())
                    bgCanvas.drawBitmap(base, null, baseDestRect, bitmapBlitPaint)
                }

                renderer.drawTemplate(
                    canvas = bgCanvas,
                    width = effPageW,
                    height = effPageH,
                    template = template,
                    spacing = templateSpacing,
                    density = density,
                    scale = 1f,
                    highContrast = highContrastTheme,
                    templateColorArgb = templateColorArgb,
                    templateOpacity = templateOpacity
                )
                bgCanvas.restore()
                bgCanvas.restore()
                needsBackgroundRebuild = false
                needsCommittedRebuild = true
            }

            if (needsCommittedRebuild) {
                comCanvas.drawBitmap(bgBmp, 0f, 0f, null)

                comCanvas.save()
                comCanvas.translate(panX, panY)
                comCanvas.scale(zoomScale, zoomScale)
                comCanvas.clipRect(0f, 0f, effPageW, effPageH)

                // Render visible layers strictly in bottom -> top order
                val resolvedLayers = layers.ifEmpty {
                    listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1"))
                }
                val defaultLayerId = resolvedLayers.first().id
                val validIds = resolvedLayers.map { it.id }.toSet()

                for (layer in resolvedLayers) {
                    if (!layer.visible) continue
                    // 1. Imported page images on this layer
                    for (img in pageImages) {
                        if (img.id == selectedImageId) continue
                        val imgLayer = if (img.layerId != null && img.layerId in validIds) img.layerId else defaultLayerId
                        if (imgLayer != layer.id) continue
                        getOrLoadImageBitmap(img.localFilePath)?.let { imgBmp ->
                            imgDestRect.set(img.x, img.y, img.x + img.width, img.y + img.height)
                            comCanvas.drawBitmap(imgBmp, null, imgDestRect, bitmapBlitPaint)
                        }
                    }
                    // 2. Highlighters on this layer behind opaque/brush strokes
                    for (stroke in strokes) {
                        if (!stroke.isHighlighter) continue
                        if (stroke.id in locallyErasedIds) continue
                        if (stroke.id in selectedStrokeIds) continue
                        val sLayer = if (stroke.layerId != null && stroke.layerId in validIds) stroke.layerId else defaultLayerId
                        if (sLayer != layer.id) continue
                        renderer.drawStroke(
                            canvas = comCanvas,
                            stroke = stroke,
                            density = density,
                            scale = 1f
                        )
                    }
                    // 3. Opaque pen / pencil / calligraphy / artistic brush strokes on this layer
                    for (stroke in strokes) {
                        if (stroke.isHighlighter) continue
                        if (stroke.id in locallyErasedIds) continue
                        if (stroke.id in selectedStrokeIds) continue
                        val sLayer = if (stroke.layerId != null && stroke.layerId in validIds) stroke.layerId else defaultLayerId
                        if (sLayer != layer.id) continue
                        renderer.drawStroke(
                            canvas = comCanvas,
                            stroke = stroke,
                            density = density,
                            scale = 1f
                        )
                    }
                }
                comCanvas.restore()

                cacheZoom = zoomScale
                cachePanX = panX
                cachePanY = panY
                incrementallyAppendedIds.clear()
                needsCommittedRebuild = false
                return true
            }
            return false
        }
    }

    fun recycle() {
        synchronized(lock) {
            backgroundBitmap?.recycle()
            backgroundBitmap = null
            backgroundCanvas = null
            committedBitmap?.recycle()
            committedBitmap = null
            committedCanvas = null
            activeBitmap?.recycle()
            activeBitmap = null
            activeCanvas = null
            imageBitmapCache.values.forEach { runCatching { it.recycle() } }
            imageBitmapCache.clear()
            needsBackgroundRebuild = true
            needsCommittedRebuild = true
            incrementallyAppendedIds.clear()
        }
    }

    companion object {
        /**
         * Pure function (unit-testable) verifying whether [newIds] equals [previousIds]
         * followed solely by stroke IDs already present in [incrementalIds].
         */
        fun isPureIncrementalAppend(
            previousIds: List<String>,
            newIds: List<String>,
            incrementalIds: Set<String>
        ): Boolean {
            if (newIds.size <= previousIds.size) return false
            for (i in previousIds.indices) {
                if (newIds[i] != previousIds[i]) return false
            }
            for (i in previousIds.size until newIds.size) {
                if (newIds[i] !in incrementalIds) return false
            }
            return true
        }
    }
}
