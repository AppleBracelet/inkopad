package com.example.ui.canvas

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.example.engine.AdaptiveStrokeSmoother
import com.example.engine.ArtisticBrushRenderer
import com.example.model.ArtisticBrushStyle
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Shared high-performance Android Canvas renderer for both live low-latency drawing
 * and lossless PNG export. Produces natural tapered ink for [PenStyle.PEN] and
 * angled chisel-nib ribbons for [PenStyle.CALLIGRAPHY].
 */
class InkStrokeRenderer {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val nibEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val highlighterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val pencilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private var cachedPencilColorInt: Int = Int.MIN_VALUE
    private var cachedPencilShader: BitmapShader? = null
    private var cachedPencilBitmap: Bitmap? = null

    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var cachedCharcoalColorInt: Int = Int.MIN_VALUE
    private var cachedCharcoalShader: BitmapShader? = null
    private var cachedCharcoalBitmap: Bitmap? = null
    private var cachedPastelColorInt: Int = Int.MIN_VALUE
    private var cachedPastelShader: BitmapShader? = null
    private var cachedPastelBitmap: Bitmap? = null

    private val artisticBrushRenderer = ArtisticBrushRenderer()
    private val quadPath = Path()

    private fun getPencilShader(colorInt: Int): BitmapShader {
        val existing = cachedPencilShader
        if (existing != null && cachedPencilColorInt == colorInt) return existing
        cachedPencilBitmap?.recycle()

        // Procedural 64x64 deterministic graphite paper-grain texture tinted to colorInt
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val baseA = Color.alpha(colorInt)
        val pixels = IntArray(size * size)
        var seed = 0x5A3C7E19
        for (i in pixels.indices) {
            // Fast xorshift32 PRNG for organic paper tooth grain
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val noise = (seed and 0xFF) / 255f
            // Create authentic paper-grain valleys (transparent gaps) and graphite peaks
            val grainAlpha = when {
                noise < 0.24f -> 0
                noise < 0.45f -> (baseA * 0.42f).toInt()
                noise < 0.72f -> (baseA * 0.76f).toInt()
                else -> (baseA * 0.94f).toInt()
            }
            pixels[i] = Color.argb(grainAlpha, r, g, b)
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        cachedPencilBitmap = bmp
        cachedPencilShader = shader
        cachedPencilColorInt = colorInt
        return shader
    }

    private fun getCharcoalShader(colorInt: Int): BitmapShader {
        val existing = cachedCharcoalShader
        if (existing != null && cachedCharcoalColorInt == colorInt) return existing
        cachedCharcoalBitmap?.recycle()

        // Coarse dry-media charcoal grain (48x48) with expressive paper valleys
        val size = 48
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val baseA = Color.alpha(colorInt)
        val pixels = IntArray(size * size)
        var seed = 0x319F5B2D
        for (y in 0 until size) {
            for (x in 0 until size) {
                seed = seed xor (seed shl 13)
                seed = seed xor (seed ushr 17)
                seed = seed xor (seed shl 5)
                val n = (seed and 0xFF) / 255f
                // Combine coarse 2x2 block rhythm with fine grit for authentic charcoal tooth
                val coarse = (((x / 2) * 31 + (y / 2) * 17) and 7) / 7f
                val mix = n * 0.72f + coarse * 0.28f
                val a = when {
                    mix < 0.34f -> 0
                    mix < 0.54f -> (baseA * 0.35f).toInt()
                    mix < 0.78f -> (baseA * 0.78f).toInt()
                    else -> baseA
                }
                pixels[y * size + x] = Color.argb(a, r, g, b)
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        cachedCharcoalBitmap = bmp
        cachedCharcoalShader = shader
        cachedCharcoalColorInt = colorInt
        return shader
    }

    private fun getPastelShader(colorInt: Int): BitmapShader {
        val existing = cachedPastelShader
        if (existing != null && cachedPastelColorInt == colorInt) return existing
        cachedPastelBitmap?.recycle()

        // Velvety dense chalk/pastel stipple (64x64)
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val r = Color.red(colorInt)
        val g = Color.green(colorInt)
        val b = Color.blue(colorInt)
        val baseA = Color.alpha(colorInt)
        val pixels = IntArray(size * size)
        var seed = 0x7E4B91C3
        for (i in pixels.indices) {
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val n = (seed and 0xFF) / 255f
            val a = when {
                n < 0.16f -> (baseA * 0.18f).toInt()
                n < 0.48f -> (baseA * 0.58f).toInt()
                else -> (baseA * 0.88f).toInt()
            }
            pixels[i] = Color.argb(a, r, g, b)
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        cachedPastelBitmap = bmp
        cachedPastelShader = shader
        cachedPastelColorInt = colorInt
        return shader
    }

    fun drawTemplate(
        canvas: Canvas,
        width: Float,
        height: Float,
        template: PaperTemplate,
        spacing: TemplateSpacing,
        density: Float,
        scale: Float,
        highContrast: Boolean,
        templateColorArgb: Long = com.example.model.DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB,
        templateOpacity: Float = 0.75f
    ) {
        if (template == PaperTemplate.BLANK) return
        val stepPx = spacing.stepDp * density * scale
        if (stepPx < 4f) return

        val baseColor = if (highContrast) Color.rgb(120, 128, 140) else templateColorArgb.toInt()
        val alpha = (templateOpacity.coerceIn(0.15f, 1f) * 255f).toInt()
        val resolvedColor = Color.argb(alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        linePaint.color = resolvedColor
        linePaint.strokeWidth = (1.0f * density * scale).coerceAtLeast(1f)

        when (template) {
            PaperTemplate.LINED -> {
                var y = stepPx
                while (y < height) {
                    canvas.drawLine(0f, y, width, y, linePaint)
                    y += stepPx
                }
                val marginBase = if (highContrast) Color.rgb(90, 98, 110) else Color.rgb(225, 165, 165)
                linePaint.color = Color.argb(alpha, Color.red(marginBase), Color.green(marginBase), Color.blue(marginBase))
                linePaint.strokeWidth = (1.3f * density * scale).coerceAtLeast(1.2f)
                val marginX = 48f * density * scale
                if (marginX < width * 0.25f) {
                    canvas.drawLine(marginX, 0f, marginX, height, linePaint)
                }
            }
            PaperTemplate.GRID -> {
                var x = stepPx
                while (x < width) {
                    canvas.drawLine(x, 0f, x, height, linePaint)
                    x += stepPx
                }
                var y = stepPx
                while (y < height) {
                    canvas.drawLine(0f, y, width, y, linePaint)
                    y += stepPx
                }
            }
            PaperTemplate.DOTTED -> {
                fillPaint.color = resolvedColor
                val dotRadius = (1.4f * density * scale).coerceAtLeast(1.3f)
                var y = stepPx
                while (y < height) {
                    var x = stepPx
                    while (x < width) {
                        canvas.drawCircle(x, y, dotRadius, fillPaint)
                        x += stepPx
                    }
                    y += stepPx
                }
            }
            PaperTemplate.BLANK -> Unit
        }
    }

    private fun applyOpacity(colorArgb: Long, opacity: Float): Int {
        val raw = colorArgb.toInt()
        if (opacity >= 0.99f) return raw
        val baseAlpha = Color.alpha(raw)
        val outAlpha = (baseAlpha * opacity.coerceIn(0.05f, 1f)).toInt().coerceIn(8, 255)
        return Color.argb(outAlpha, Color.red(raw), Color.green(raw), Color.blue(raw))
    }

    fun drawStroke(
        canvas: Canvas,
        stroke: InkStroke,
        density: Float,
        scale: Float = 1f,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ) {
        val rawPts = stroke.points
        if (rawPts.isEmpty()) return
        // Apply arc-length-invariant EMA (xnotes-android MIT) when user dials Smoothing > 0% on Pen;
        // at 0% smoothing, `pts === rawPts` (100% exact raw coordinates, zero modification).
        val pts = if (stroke.smoothingPercent > 0 && stroke.penStyle == PenStyle.PEN &&
            stroke.brushSnapshot == null && stroke.brushStyle == null && !stroke.isHighlighter && rawPts.size >= 3
        ) {
            val lambdaWorld = (stroke.smoothingPercent.coerceIn(0, 100) / 100.0) * 3.0 * density
            AdaptiveStrokeSmoother.emaByArc(rawPts, lambdaWorld)
        } else {
            rawPts
        }
        val effectiveOpacity = if (stroke.isHighlighter) stroke.opacity.coerceIn(0.12f, 0.70f) else stroke.opacity
        val colorInt = applyOpacity(stroke.colorArgb, effectiveOpacity)
        val baseWidthPx = stroke.widthDp * density * scale

        // Modular 11-brush engine (versioned BrushDefinition snapshot takes priority)
        val brushSnapshot = stroke.brushSnapshot
        if (brushSnapshot != null) {
            artisticBrushRenderer.drawStroke(
                canvas = canvas,
                stroke = stroke,
                brush = brushSnapshot,
                density = density,
                scale = scale,
                offsetX = offsetX,
                offsetY = offsetY
            )
            return
        }

        // Legacy Artistic Sketchbook Brushes (Charcoal, Watercolor, Ink Brush, Soft Pastel)
        if (stroke.brushStyle != null) {
            drawArtisticBrushStroke(
                canvas = canvas,
                stroke = stroke,
                brushStyle = stroke.brushStyle,
                density = density,
                scale = scale,
                offsetX = offsetX,
                offsetY = offsetY
            )
            return
        }

        // Highlighters render as a single continuous path so translucent alpha never double-darkens at segment joints!
        if (stroke.isHighlighter) {
            drawContinuousHighlighterStroke(
                canvas = canvas,
                pts = pts,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                tip = stroke.highlighterTip,
                scale = scale,
                offsetX = offsetX,
                offsetY = offsetY
            )
            return
        }

        if (pts.size == 1) {
            val p = pts[0]
            drawSingleDot(
                canvas = canvas,
                x = (p.x + offsetX) * scale,
                y = (p.y + offsetY) * scale,
                pressure = p.pressure,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                usePressure = stroke.usePressure,
                penStyle = stroke.penStyle,
                nibAngleDeg = stroke.nibAngleDeg
            )
            return
        }

        // 0% smoothing fast path for standard Pen: exact raw polyline matching Bigme ION live ink
        // pixel-for-pixel with zero midpoint interpolation and zero shape shift on pen-up.
        if (stroke.smoothingPercent <= 0 && stroke.penStyle == PenStyle.PEN) {
            strokePaint.color = colorInt
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.strokeJoin = Paint.Join.ROUND
            if (!stroke.usePressure) {
                strokePaint.strokeWidth = baseWidthPx.coerceAtLeast(1.2f)
                quadPath.reset()
                quadPath.moveTo((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale)
                for (i in 1 until pts.size) {
                    quadPath.lineTo((pts[i].x + offsetX) * scale, (pts[i].y + offsetY) * scale)
                }
                canvas.drawPath(quadPath, strokePaint)
            } else {
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]
                    val b = pts[i]
                    val avgP = (a.pressure + b.pressure) * 0.5f
                    strokePaint.strokeWidth = (baseWidthPx * inkWeightFactor(avgP, true)).coerceAtLeast(1.2f)
                    canvas.drawLine(
                        (a.x + offsetX) * scale,
                        (a.y + offsetY) * scale,
                        (b.x + offsetX) * scale,
                        (b.y + offsetY) * scale,
                        strokePaint
                    )
                }
            }
            return
        }

        if (pts.size == 2) {
            val a = pts[0]
            val b = pts[1]
            drawCurveSegment(
                canvas = canvas,
                x0 = (a.x + offsetX) * scale,
                y0 = (a.y + offsetY) * scale,
                p0 = a.pressure,
                cx = ((a.x + b.x) * 0.5f + offsetX) * scale,
                cy = ((a.y + b.y) * 0.5f + offsetY) * scale,
                x1 = (b.x + offsetX) * scale,
                y1 = (b.y + offsetY) * scale,
                p1 = b.pressure,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                usePressure = stroke.usePressure,
                penStyle = stroke.penStyle,
                nibAngleDeg = stroke.nibAngleDeg
            )
            return
        }

        // First half-segment: pts[0] -> mid(0, 1)
        val firstMidX = (pts[0].x + pts[1].x) * 0.5f
        val firstMidY = (pts[0].y + pts[1].y) * 0.5f
        val firstMidP = (pts[0].pressure + pts[1].pressure) * 0.5f
        drawCurveSegment(
            canvas = canvas,
            x0 = (pts[0].x + offsetX) * scale,
            y0 = (pts[0].y + offsetY) * scale,
            p0 = pts[0].pressure,
            cx = ((pts[0].x + firstMidX) * 0.5f + offsetX) * scale,
            cy = ((pts[0].y + firstMidY) * 0.5f + offsetY) * scale,
            x1 = (firstMidX + offsetX) * scale,
            y1 = (firstMidY + offsetY) * scale,
            p1 = firstMidP,
            colorInt = colorInt,
            baseWidthPx = baseWidthPx,
            usePressure = stroke.usePressure,
            penStyle = stroke.penStyle,
            nibAngleDeg = stroke.nibAngleDeg
        )

        // Smooth quadratic Bezier segments through consecutive midpoints
        for (i in 1 until pts.size - 1) {
            val prev = pts[i - 1]
            val ctrl = pts[i]
            val next = pts[i + 1]

            val startX = (prev.x + ctrl.x) * 0.5f
            val startY = (prev.y + ctrl.y) * 0.5f
            val startP = (prev.pressure + ctrl.pressure) * 0.5f

            val endX = (ctrl.x + next.x) * 0.5f
            val endY = (ctrl.y + next.y) * 0.5f
            val endP = (ctrl.pressure + next.pressure) * 0.5f

            drawCornerFaithfulSpan(
                canvas = canvas,
                startX = (startX + offsetX) * scale,
                startY = (startY + offsetY) * scale,
                startP = startP,
                ctrlX = (ctrl.x + offsetX) * scale,
                ctrlY = (ctrl.y + offsetY) * scale,
                ctrlP = ctrl.pressure,
                endX = (endX + offsetX) * scale,
                endY = (endY + offsetY) * scale,
                endP = endP,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                usePressure = stroke.usePressure,
                penStyle = stroke.penStyle,
                nibAngleDeg = stroke.nibAngleDeg,
                density = density * scale,
                smoothingPercent = stroke.smoothingPercent
            )
        }

        // Tail half-segment: mid(n-2, n-1) -> pts[n-1]
        val secondLast = pts[pts.size - 2]
        val last = pts[pts.size - 1]
        val tailStartX = (secondLast.x + last.x) * 0.5f
        val tailStartY = (secondLast.y + last.y) * 0.5f
        val tailStartP = (secondLast.pressure + last.pressure) * 0.5f
        drawCurveSegment(
            canvas = canvas,
            x0 = (tailStartX + offsetX) * scale,
            y0 = (tailStartY + offsetY) * scale,
            p0 = tailStartP,
            cx = ((tailStartX + last.x) * 0.5f + offsetX) * scale,
            cy = ((tailStartY + last.y) * 0.5f + offsetY) * scale,
            x1 = (last.x + offsetX) * scale,
            y1 = (last.y + offsetY) * scale,
            p1 = last.pressure,
            colorInt = colorInt,
            baseWidthPx = baseWidthPx,
            usePressure = stroke.usePressure,
            penStyle = stroke.penStyle,
            nibAngleDeg = stroke.nibAngleDeg
        )
    }

    /**
     * Renders all newly added incremental quadratic Bezier spans from a single MotionEvent
     * (including all historical samples) onto an active canvas without redrawing prior spans.
     *
     * [batchPoints] must contain `activePoints.subList(max(0, previousTotalCount - 2), newTotalCount)`.
     */
    fun drawIncrementalBatch(
        canvas: Canvas,
        batchPoints: List<StrokePoint>,
        previousTotalCount: Int,
        colorArgb: Long,
        widthDp: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        density: Float,
        opacity: Float = 1f,
        smoothingPercent: Int = 15
    ) {
        if (batchPoints.isEmpty()) return
        val baseIndex = max(0, previousTotalCount - 2)
        val newTotalCount = baseIndex + batchPoints.size
        if (newTotalCount <= previousTotalCount) return

        val colorInt = applyOpacity(colorArgb, opacity)
        val baseWidthPx = widthDp * density

        // 0% smoothing exact polyline fast path for standard Pen: matches final drawStroke()
        // pixel-for-pixel so wet ink NEVER shifts or pops when lifting the stylus.
        if (smoothingPercent <= 0 && penStyle == PenStyle.PEN) {
            strokePaint.color = colorInt
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.strokeJoin = Paint.Join.ROUND
            for (c in (previousTotalCount + 1)..newTotalCount) {
                if (c == 1) {
                    val p = batchPoints[0]
                    drawSingleDot(
                        canvas = canvas,
                        x = p.x,
                        y = p.y,
                        pressure = p.pressure,
                        colorInt = colorInt,
                        baseWidthPx = baseWidthPx,
                        usePressure = usePressure,
                        penStyle = penStyle,
                        nibAngleDeg = nibAngleDeg
                    )
                } else {
                    val a = batchPoints[c - 2 - baseIndex]
                    val b = batchPoints[c - 1 - baseIndex]
                    val avgP = (a.pressure + b.pressure) * 0.5f
                    strokePaint.strokeWidth = (baseWidthPx * inkWeightFactor(avgP, usePressure)).coerceAtLeast(1.2f)
                    canvas.drawLine(a.x, a.y, b.x, b.y, strokePaint)
                }
            }
            return
        }

        for (c in (previousTotalCount + 1)..newTotalCount) {
            when (c) {
                1 -> {
                    val p = batchPoints[0]
                    drawSingleDot(
                        canvas = canvas,
                        x = p.x,
                        y = p.y,
                        pressure = p.pressure,
                        colorInt = colorInt,
                        baseWidthPx = baseWidthPx,
                        usePressure = usePressure,
                        penStyle = penStyle,
                        nibAngleDeg = nibAngleDeg
                    )
                }
                2 -> {
                    val a = batchPoints[0]
                    val b = batchPoints[1]
                    val midX = (a.x + b.x) * 0.5f
                    val midY = (a.y + b.y) * 0.5f
                    val midP = (a.pressure + b.pressure) * 0.5f
                    drawCurveSegment(
                        canvas = canvas,
                        x0 = a.x,
                        y0 = a.y,
                        p0 = a.pressure,
                        cx = (a.x + midX) * 0.5f,
                        cy = (a.y + midY) * 0.5f,
                        x1 = midX,
                        y1 = midY,
                        p1 = midP,
                        colorInt = colorInt,
                        baseWidthPx = baseWidthPx,
                        usePressure = usePressure,
                        penStyle = penStyle,
                        nibAngleDeg = nibAngleDeg
                    )
                }
                else -> {
                    val prev = batchPoints[c - 3 - baseIndex]
                    val ctrl = batchPoints[c - 2 - baseIndex]
                    val next = batchPoints[c - 1 - baseIndex]

                    val startX = (prev.x + ctrl.x) * 0.5f
                    val startY = (prev.y + ctrl.y) * 0.5f
                    val startP = (prev.pressure + ctrl.pressure) * 0.5f

                    val endX = (ctrl.x + next.x) * 0.5f
                    val endY = (ctrl.y + next.y) * 0.5f
                    val endP = (ctrl.pressure + next.pressure) * 0.5f

                    drawCornerFaithfulSpan(
                        canvas = canvas,
                        startX = startX,
                        startY = startY,
                        startP = startP,
                        ctrlX = ctrl.x,
                        ctrlY = ctrl.y,
                        ctrlP = ctrl.pressure,
                        endX = endX,
                        endY = endY,
                        endP = endP,
                        colorInt = colorInt,
                        baseWidthPx = baseWidthPx,
                        usePressure = usePressure,
                        penStyle = penStyle,
                        nibAngleDeg = nibAngleDeg,
                        density = density,
                        smoothingPercent = smoothingPercent
                    )
                }
            }
        }
    }

    /**
     * Draws a seamless direct segment from [start] to [end] (used for transient predicted tips
     * so there is zero visual gap between the last real point and the predicted coordinate).
     */
    fun drawDirectTail(
        canvas: Canvas,
        start: StrokePoint,
        end: StrokePoint,
        colorArgb: Long,
        widthDp: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        density: Float,
        opacity: Float = 1f
    ) {
        drawCurveSegment(
            canvas = canvas,
            x0 = start.x,
            y0 = start.y,
            p0 = start.pressure,
            cx = (start.x + end.x) * 0.5f,
            cy = (start.y + end.y) * 0.5f,
            x1 = end.x,
            y1 = end.y,
            p1 = end.pressure,
            colorInt = applyOpacity(colorArgb, opacity),
            baseWidthPx = widthDp * density,
            usePressure = usePressure,
            penStyle = penStyle,
            nibAngleDeg = nibAngleDeg
        )
    }

    /**
     * Renders only the newest incremental quadratic Bezier span onto an active offscreen canvas.
     * Used during ACTION_MOVE for sub-millisecond live drawing.
     */
    fun drawIncrementalSpan(
        canvas: Canvas,
        points: List<StrokePoint>,
        colorArgb: Long,
        widthDp: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        density: Float
    ) {
        val count = points.size
        if (count == 0) return
        val colorInt = colorArgb.toInt()
        val baseWidthPx = widthDp * density

        if (count == 1) {
            val p = points[0]
            drawSingleDot(
                canvas = canvas,
                x = p.x,
                y = p.y,
                pressure = p.pressure,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                usePressure = usePressure,
                penStyle = penStyle,
                nibAngleDeg = nibAngleDeg
            )
            return
        }

        if (count == 2) {
            val a = points[0]
            val b = points[1]
            val midX = (a.x + b.x) * 0.5f
            val midY = (a.y + b.y) * 0.5f
            val midP = (a.pressure + b.pressure) * 0.5f
            drawCurveSegment(
                canvas = canvas,
                x0 = a.x,
                y0 = a.y,
                p0 = a.pressure,
                cx = (a.x + midX) * 0.5f,
                cy = (a.y + midY) * 0.5f,
                x1 = midX,
                y1 = midY,
                p1 = midP,
                colorInt = colorInt,
                baseWidthPx = baseWidthPx,
                usePressure = usePressure,
                penStyle = penStyle,
                nibAngleDeg = nibAngleDeg
            )
            return
        }

        val prev = points[count - 3]
        val ctrl = points[count - 2]
        val next = points[count - 1]

        val startX = (prev.x + ctrl.x) * 0.5f
        val startY = (prev.y + ctrl.y) * 0.5f
        val startP = (prev.pressure + ctrl.pressure) * 0.5f

        val endX = (ctrl.x + next.x) * 0.5f
        val endY = (ctrl.y + next.y) * 0.5f
        val endP = (ctrl.pressure + next.pressure) * 0.5f

        drawCurveSegment(
            canvas = canvas,
            x0 = startX,
            y0 = startY,
            p0 = startP,
            cx = ctrl.x,
            cy = ctrl.y,
            x1 = endX,
            y1 = endY,
            p1 = endP,
            colorInt = colorInt,
            baseWidthPx = baseWidthPx,
            usePressure = usePressure,
            penStyle = penStyle,
            nibAngleDeg = nibAngleDeg
        )
    }

    /**
     * Draws the tiny tail from the last midpoint to the final touch point (or predicted tip).
     */
    fun drawTailSegment(
        canvas: Canvas,
        prev: StrokePoint,
        end: StrokePoint,
        colorArgb: Long,
        widthDp: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        density: Float,
        opacity: Float = 1f
    ) {
        val startX = (prev.x + end.x) * 0.5f
        val startY = (prev.y + end.y) * 0.5f
        val startP = (prev.pressure + end.pressure) * 0.5f
        drawCurveSegment(
            canvas = canvas,
            x0 = startX,
            y0 = startY,
            p0 = startP,
            cx = (startX + end.x) * 0.5f,
            cy = (startY + end.y) * 0.5f,
            x1 = end.x,
            y1 = end.y,
            p1 = end.pressure,
            colorInt = applyOpacity(colorArgb, opacity),
            baseWidthPx = widthDp * density,
            usePressure = usePressure,
            penStyle = penStyle,
            nibAngleDeg = nibAngleDeg
        )
    }

    private fun drawContinuousHighlighterStroke(
        canvas: Canvas,
        pts: List<StrokePoint>,
        colorInt: Int,
        baseWidthPx: Float,
        tip: HighlighterTip,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        val strokeW = baseWidthPx.coerceAtLeast(4f)
        if (pts.size == 1) {
            fillPaint.color = colorInt
            val cx = (pts[0].x + offsetX) * scale
            val cy = (pts[0].y + offsetY) * scale
            val half = strokeW * 0.5f
            if (tip == HighlighterTip.RECTANGULAR) {
                canvas.drawRect(cx - half * 0.65f, cy - half, cx + half * 0.65f, cy + half, fillPaint)
            } else {
                canvas.drawCircle(cx, cy, half, fillPaint)
            }
            return
        }
        quadPath.reset()
        quadPath.moveTo((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale)
        for (i in 1 until pts.size - 1) {
            val ctrl = pts[i]
            val next = pts[i + 1]
            val midX = ((ctrl.x + next.x) * 0.5f + offsetX) * scale
            val midY = ((ctrl.y + next.y) * 0.5f + offsetY) * scale
            quadPath.quadTo(
                (ctrl.x + offsetX) * scale,
                (ctrl.y + offsetY) * scale,
                midX,
                midY
            )
        }
        val last = pts[pts.size - 1]
        quadPath.lineTo((last.x + offsetX) * scale, (last.y + offsetY) * scale)

        highlighterPaint.color = colorInt
        highlighterPaint.strokeWidth = strokeW
        if (tip == HighlighterTip.RECTANGULAR) {
            highlighterPaint.strokeCap = Paint.Cap.SQUARE
            highlighterPaint.strokeJoin = Paint.Join.BEVEL
        } else {
            highlighterPaint.strokeCap = Paint.Cap.ROUND
            highlighterPaint.strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(quadPath, highlighterPaint)
    }

    private fun drawArtisticBrushStroke(
        canvas: Canvas,
        stroke: InkStroke,
        brushStyle: ArtisticBrushStyle,
        density: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        val baseWidthPx = (stroke.widthDp * density * scale).coerceAtLeast(2f)
        val rawColor = stroke.colorArgb.toInt()
        val r = Color.red(rawColor)
        val g = Color.green(rawColor)
        val b = Color.blue(rawColor)
        val op = stroke.opacity.coerceIn(0.15f, 1.0f)

        when (brushStyle) {
            ArtisticBrushStyle.WATERCOLOR -> {
                // Continuous layered translucent wash: soft outer wet halo + pigmented inner wash
                buildSmoothQuadPath(pts, scale, offsetX, offsetY)
                brushPaint.shader = null
                brushPaint.strokeCap = Paint.Cap.ROUND
                brushPaint.strokeJoin = Paint.Join.ROUND
                if (pts.size == 1) {
                    val cx = (pts[0].x + offsetX) * scale
                    val cy = (pts[0].y + offsetY) * scale
                    fillPaint.color = Color.argb((op * 65f).toInt().coerceIn(10, 120), r, g, b)
                    canvas.drawCircle(cx, cy, baseWidthPx * 0.62f, fillPaint)
                    fillPaint.color = Color.argb((op * 105f).toInt().coerceIn(14, 170), r, g, b)
                    canvas.drawCircle(cx, cy, baseWidthPx * 0.45f, fillPaint)
                    return
                }
                brushPaint.color = Color.argb((op * 55f).toInt().coerceIn(8, 110), r, g, b)
                brushPaint.strokeWidth = baseWidthPx * 1.22f
                canvas.drawPath(quadPath, brushPaint)

                brushPaint.color = Color.argb((op * 98f).toInt().coerceIn(14, 175), r, g, b)
                brushPaint.strokeWidth = baseWidthPx * 0.92f
                canvas.drawPath(quadPath, brushPaint)
            }

            ArtisticBrushStyle.CHARCOAL -> {
                val tintColor = Color.argb((op * 255f).toInt().coerceIn(30, 255), r, g, b)
                brushPaint.shader = getCharcoalShader(tintColor)
                brushPaint.strokeCap = Paint.Cap.ROUND
                brushPaint.strokeJoin = Paint.Join.ROUND
                if (pts.size == 1) {
                    val p = pts[0]
                    brushPaint.alpha = (op * 235f).toInt().coerceIn(40, 245)
                    brushPaint.strokeWidth = baseWidthPx * (0.75f + p.pressure.coerceIn(0.2f, 1.3f) * 0.45f)
                    canvas.drawPoint((p.x + offsetX) * scale, (p.y + offsetY) * scale, brushPaint)
                    brushPaint.shader = null
                    return
                }
                // Soft wider dusty under-pass
                buildSmoothQuadPath(pts, scale, offsetX, offsetY)
                brushPaint.alpha = (op * 105f).toInt().coerceIn(25, 140)
                brushPaint.strokeWidth = baseWidthPx * 1.24f
                canvas.drawPath(quadPath, brushPaint)

                // Expressive pressure-modulated charcoal core
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]
                    val c = pts[i]
                    val avgP = ((a.pressure + c.pressure) * 0.5f).coerceIn(0.25f, 1.3f)
                    val w = baseWidthPx * (if (stroke.usePressure) (0.55f + avgP * 0.65f) else 1.0f)
                    brushPaint.strokeWidth = w.coerceAtLeast(1.6f)
                    brushPaint.alpha = (op * (135f + avgP * 105f)).toInt().coerceIn(45, 250)
                    canvas.drawLine(
                        (a.x + offsetX) * scale,
                        (a.y + offsetY) * scale,
                        (c.x + offsetX) * scale,
                        (c.y + offsetY) * scale,
                        brushPaint
                    )
                }
                brushPaint.shader = null
            }

            ArtisticBrushStyle.SOFT_PASTEL -> {
                val tintColor = Color.argb((op * 245f).toInt().coerceIn(30, 245), r, g, b)
                brushPaint.shader = getPastelShader(tintColor)
                brushPaint.strokeCap = Paint.Cap.ROUND
                brushPaint.strokeJoin = Paint.Join.ROUND
                if (pts.size == 1) {
                    val p = pts[0]
                    brushPaint.alpha = (op * 210f).toInt().coerceIn(35, 230)
                    brushPaint.strokeWidth = baseWidthPx * 1.15f
                    canvas.drawPoint((p.x + offsetX) * scale, (p.y + offsetY) * scale, brushPaint)
                    brushPaint.shader = null
                    return
                }
                buildSmoothQuadPath(pts, scale, offsetX, offsetY)
                brushPaint.alpha = (op * 95f).toInt().coerceIn(20, 125)
                brushPaint.strokeWidth = baseWidthPx * 1.32f
                canvas.drawPath(quadPath, brushPaint)

                brushPaint.alpha = (op * 215f).toInt().coerceIn(40, 235)
                brushPaint.strokeWidth = baseWidthPx * 0.96f
                canvas.drawPath(quadPath, brushPaint)
                brushPaint.shader = null
            }

            ArtisticBrushStyle.INK_BRUSH -> {
                // Expressive sumi-e / flexible brush pen: hairline entry/exit to full pressure belly
                val colorInt = Color.argb((op * 255f).toInt().coerceIn(35, 255), r, g, b)
                strokePaint.color = colorInt
                strokePaint.strokeCap = Paint.Cap.ROUND
                strokePaint.strokeJoin = Paint.Join.ROUND
                if (pts.size == 1) {
                    fillPaint.color = colorInt
                    val w = baseWidthPx * (0.28f + pts[0].pressure.coerceIn(0.15f, 1.35f) * 1.15f)
                    canvas.drawCircle((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale, w * 0.5f, fillPaint)
                    return
                }
                val lastIdx = pts.lastIndex
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]
                    val c = pts[i]
                    val avgP = ((a.pressure + c.pressure) * 0.5f).coerceIn(0.15f, 1.35f)
                    // Natural brush taper at start & end tips
                    val tipTaper = when {
                        i <= 2 -> 0.55f + (i / 3f) * 0.45f
                        i >= lastIdx - 1 -> 0.45f + ((lastIdx - i + 1) / 3f) * 0.55f
                        else -> 1.0f
                    }
                    val pressureFactor = if (stroke.usePressure) {
                        (0.22f + avgP * 1.28f).coerceIn(0.20f, 1.85f)
                    } else {
                        1.0f
                    }
                    strokePaint.strokeWidth = (baseWidthPx * pressureFactor * tipTaper).coerceAtLeast(1.2f)
                    canvas.drawLine(
                        (a.x + offsetX) * scale,
                        (a.y + offsetY) * scale,
                        (c.x + offsetX) * scale,
                        (c.y + offsetY) * scale,
                        strokePaint
                    )
                }
            }
        }
    }

    private fun buildSmoothQuadPath(
        pts: List<StrokePoint>,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        quadPath.reset()
        quadPath.moveTo((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale)
        for (i in 1 until pts.size - 1) {
            val ctrl = pts[i]
            val next = pts[i + 1]
            val midX = ((ctrl.x + next.x) * 0.5f + offsetX) * scale
            val midY = ((ctrl.y + next.y) * 0.5f + offsetY) * scale
            quadPath.quadTo(
                (ctrl.x + offsetX) * scale,
                (ctrl.y + offsetY) * scale,
                midX,
                midY
            )
        }
        val last = pts[pts.size - 1]
        quadPath.lineTo((last.x + offsetX) * scale, (last.y + offsetY) * scale)
    }

    /**
     * Renders a span through `(start -> ctrl -> end)` with user-controlled [smoothingPercent] (0..100).
     *
     * - `0%`: exact straight polyline passing directly through `ctrl` (zero Bezier rounding).
     * - `1..99%`: straight up to `(1 - blend)` of the corner, then a localized micro-fillet Bezier
     *   over only `blend` of the corner so fast handwriting loops, accents, and vertices stay faithful.
     * - `100%`: full midpoint quadratic Bezier smoothing (still protecting sharp corners > ~44 deg).
     */
    private fun drawCornerFaithfulSpan(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        startP: Float,
        ctrlX: Float,
        ctrlY: Float,
        ctrlP: Float,
        endX: Float,
        endY: Float,
        endP: Float,
        colorInt: Int,
        baseWidthPx: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        density: Float,
        smoothingPercent: Int = 15
    ) {
        val blend = (smoothingPercent.coerceIn(0, 100)) / 100f
        val v1x = ctrlX - startX
        val v1y = ctrlY - startY
        val v2x = endX - ctrlX
        val v2y = endY - ctrlY
        val len1 = hypot(v1x, v1y)
        val len2 = hypot(v2x, v2y)

        // Protect corners sharper than ~44 deg (cos < 0.72) when smoothing is mild/moderate
        val sharpCosThreshold = if (blend >= 0.85f) 0.45f else 0.72f
        val isSharpTurn = if (len1 > 0.05f && len2 > 0.05f) {
            val cosTheta = ((v1x * v2x + v1y * v2y) / (len1 * len2)).coerceIn(-1f, 1f)
            cosTheta < sharpCosThreshold
        } else {
            false
        }
        val isShortDetail = (len1 + len2) < (3.8f * density)

        if (blend <= 0.01f || isSharpTurn || isShortDetail) {
            // Pass directly through the sampled vertex `ctrl` so small letters & corners stay crisp
            drawCurveSegment(
                canvas = canvas,
                x0 = startX, y0 = startY, p0 = startP,
                cx = (startX + ctrlX) * 0.5f, cy = (startY + ctrlY) * 0.5f,
                x1 = ctrlX, y1 = ctrlY, p1 = ctrlP,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
            drawCurveSegment(
                canvas = canvas,
                x0 = ctrlX, y0 = ctrlY, p0 = ctrlP,
                cx = (ctrlX + endX) * 0.5f, cy = (ctrlY + endY) * 0.5f,
                x1 = endX, y1 = endY, p1 = endP,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
        } else if (blend >= 0.98f) {
            drawCurveSegment(
                canvas = canvas,
                x0 = startX, y0 = startY, p0 = startP,
                cx = ctrlX, cy = ctrlY,
                x1 = endX, y1 = endY, p1 = endP,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
        } else {
            // Localized corner fillet: straight from start->pA, micro-Bezier pA->(ctrl)->pB, straight pB->end
            val pAx = ctrlX + (startX - ctrlX) * blend
            val pAy = ctrlY + (startY - ctrlY) * blend
            val pAp = ctrlP + (startP - ctrlP) * blend
            val pBx = ctrlX + (endX - ctrlX) * blend
            val pBy = ctrlY + (endY - ctrlY) * blend
            val pBp = ctrlP + (endP - ctrlP) * blend

            drawCurveSegment(
                canvas = canvas,
                x0 = startX, y0 = startY, p0 = startP,
                cx = (startX + pAx) * 0.5f, cy = (startY + pAy) * 0.5f,
                x1 = pAx, y1 = pAy, p1 = pAp,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
            drawCurveSegment(
                canvas = canvas,
                x0 = pAx, y0 = pAy, p0 = pAp,
                cx = ctrlX, cy = ctrlY,
                x1 = pBx, y1 = pBy, p1 = pBp,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
            drawCurveSegment(
                canvas = canvas,
                x0 = pBx, y0 = pBy, p0 = pBp,
                cx = (pBx + endX) * 0.5f, cy = (pBy + endY) * 0.5f,
                x1 = endX, y1 = endY, p1 = endP,
                colorInt = colorInt, baseWidthPx = baseWidthPx,
                usePressure = usePressure, penStyle = penStyle, nibAngleDeg = nibAngleDeg
            )
        }
    }

    /**
     * Diagnostic overlay: draws original raw stylus polyline + sample vertices on top of processed
     * strokes so the user can visually compare original hand input vs processed rendering.
     */
    fun drawRawDiagnosticStroke(
        canvas: Canvas,
        rawPoints: List<StrokePoint>,
        density: Float,
        zoomScale: Float
    ) {
        if (rawPoints.isEmpty()) return
        val invZoom = 1f / zoomScale.coerceAtLeast(0.25f)
        linePaint.color = Color.argb(215, 220, 38, 38)
        linePaint.strokeWidth = 1.1f * density * invZoom
        if (rawPoints.size >= 2) {
            for (i in 1 until rawPoints.size) {
                canvas.drawLine(
                    rawPoints[i - 1].x,
                    rawPoints[i - 1].y,
                    rawPoints[i].x,
                    rawPoints[i].y,
                    linePaint
                )
            }
        }
        fillPaint.color = Color.argb(230, 37, 99, 235)
        val dotR = 1.6f * density * invZoom
        for (p in rawPoints) {
            canvas.drawCircle(p.x, p.y, dotR, fillPaint)
        }
    }

    private fun drawSingleDot(
        canvas: Canvas,
        x: Float,
        y: Float,
        pressure: Float,
        colorInt: Int,
        baseWidthPx: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float
    ) {
        val w = (baseWidthPx * inkWeightFactor(pressure, usePressure)).coerceAtLeast(1.2f)
        if (penStyle == PenStyle.CALLIGRAPHY) {
            val rad = nibAngleDeg * (PI / 180.0)
            val halfLen = (w * 0.72f).coerceAtLeast(2f)
            val hx = (cos(rad) * halfLen).toFloat()
            val hy = (-sin(rad) * halfLen).toFloat()
            nibEdgePaint.color = colorInt
            nibEdgePaint.strokeWidth = max(1.3f, w * 0.16f)
            canvas.drawLine(x - hx, y - hy, x + hx, y + hy, nibEdgePaint)
        } else if (penStyle == PenStyle.PENCIL) {
            pencilPaint.shader = getPencilShader(colorInt)
            pencilPaint.alpha = if (usePressure) {
                (115 + pressure.coerceIn(0.25f, 1.25f) * 115f).toInt().coerceIn(95, 240)
            } else {
                205
            }
            pencilPaint.strokeWidth = (w * 1.05f).coerceAtLeast(1.3f)
            canvas.drawPoint(x, y, pencilPaint)
        } else {
            fillPaint.color = colorInt
            canvas.drawCircle(x, y, w * 0.5f, fillPaint)
        }
    }

    private fun drawCurveSegment(
        canvas: Canvas,
        x0: Float,
        y0: Float,
        p0: Float,
        cx: Float,
        cy: Float,
        x1: Float,
        y1: Float,
        p1: Float,
        colorInt: Int,
        baseWidthPx: Float,
        usePressure: Boolean,
        penStyle: PenStyle,
        nibAngleDeg: Float
    ) {
        val d1 = hypot(cx - x0, cy - y0)
        val d2 = hypot(x1 - cx, y1 - cy)
        val approxLen = d1 + d2
        if (approxLen < 0.05f) return

        val stepPx = if (penStyle == PenStyle.CALLIGRAPHY) 3.5f else 4.0f
        val steps = ceil(approxLen / stepPx).toInt().coerceIn(1, 16)

        if (penStyle == PenStyle.CALLIGRAPHY) {
            fillPaint.color = colorInt
            nibEdgePaint.color = colorInt
            val rad = nibAngleDeg * (PI / 180.0)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            var prevX = x0
            var prevY = y0
            var prevW = (baseWidthPx * inkWeightFactor(p0, usePressure)).coerceAtLeast(1.6f)
            var prevHalf = prevW * 0.72f
            var prevHx = cosA * prevHalf
            var prevHy = -sinA * prevHalf

            for (s in 1..steps) {
                val t = s.toFloat() / steps
                val inv = 1f - t
                val bx = inv * inv * x0 + 2f * inv * t * cx + t * t * x1
                val by = inv * inv * y0 + 2f * inv * t * cy + t * t * y1
                val bp = p0 + (p1 - p0) * t

                val curW = (baseWidthPx * inkWeightFactor(bp, usePressure)).coerceAtLeast(1.6f)
                val curHalf = curW * 0.72f
                val curHx = cosA * curHalf
                val curHy = -sinA * curHalf

                quadPath.reset()
                quadPath.moveTo(prevX - prevHx, prevY - prevHy)
                quadPath.lineTo(prevX + prevHx, prevY + prevHy)
                quadPath.lineTo(bx + curHx, by + curHy)
                quadPath.lineTo(bx - curHx, by - curHy)
                quadPath.close()
                canvas.drawPath(quadPath, fillPaint)

                // Draw crisp nib edge only on thin parallel moves or segment end to cut Canvas calls ~50%
                val segDx = bx - prevX
                val segDy = by - prevY
                val segLen = hypot(segDx, segDy)
                val perpProj = abs(segDx * sinA + segDy * cosA)
                if (s == steps || (segLen > 0.01f && perpProj < segLen * 0.35f)) {
                    nibEdgePaint.strokeWidth = max(1.25f, curW * 0.16f)
                    canvas.drawLine(bx - curHx, by - curHy, bx + curHx, by + curHy, nibEdgePaint)
                }

                prevX = bx
                prevY = by
                prevHx = curHx
                prevHy = curHy
            }
        } else if (penStyle == PenStyle.PENCIL) {
            pencilPaint.shader = getPencilShader(colorInt)
            val w0 = (baseWidthPx * inkWeightFactor(p0, usePressure) * 1.05f).coerceAtLeast(1.3f)
            val w1 = (baseWidthPx * inkWeightFactor(p1, usePressure) * 1.05f).coerceAtLeast(1.3f)
            val avgP = ((p0 + p1) * 0.5f).coerceIn(0.25f, 1.25f)
            // Pressure controls graphite darkness naturally
            pencilPaint.alpha = if (usePressure) {
                (115 + avgP * 115f).toInt().coerceIn(95, 240)
            } else {
                205
            }

            if (abs(w1 - w0) < 0.25f && steps <= 4) {
                quadPath.reset()
                quadPath.moveTo(x0, y0)
                quadPath.quadTo(cx, cy, x1, y1)
                pencilPaint.strokeWidth = (w0 + w1) * 0.5f
                canvas.drawPath(quadPath, pencilPaint)
                return
            }

            var prevX = x0
            var prevY = y0
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                val inv = 1f - t
                val bx = inv * inv * x0 + 2f * inv * t * cx + t * t * x1
                val by = inv * inv * y0 + 2f * inv * t * cy + t * t * y1
                pencilPaint.strokeWidth = w0 + (w1 - w0) * t
                canvas.drawLine(prevX, prevY, bx, by, pencilPaint)
                prevX = bx
                prevY = by
            }
        } else {
            strokePaint.color = colorInt
            val w0 = (baseWidthPx * inkWeightFactor(p0, usePressure)).coerceAtLeast(1.1f)
            val w1 = (baseWidthPx * inkWeightFactor(p1, usePressure)).coerceAtLeast(1.1f)

            if (abs(w1 - w0) < 0.25f && steps <= 4) {
                // Fast constant-width quadratic path
                quadPath.reset()
                quadPath.moveTo(x0, y0)
                quadPath.quadTo(cx, cy, x1, y1)
                strokePaint.strokeWidth = (w0 + w1) * 0.5f
                canvas.drawPath(quadPath, strokePaint)
                return
            }

            var prevX = x0
            var prevY = y0
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                val inv = 1f - t
                val bx = inv * inv * x0 + 2f * inv * t * cx + t * t * x1
                val by = inv * inv * y0 + 2f * inv * t * cy + t * t * y1
                strokePaint.strokeWidth = w0 + (w1 - w0) * t
                canvas.drawLine(prevX, prevY, bx, by, strokePaint)
                prevX = bx
                prevY = by
            }
        }
    }

    companion object {
        /**
         * Maps combined pressure/velocity weight into a natural ink width multiplier.
         */
        fun inkWeightFactor(pressure: Float, usePressure: Boolean): Float {
            if (!usePressure) return 1f
            return (0.50f + pressure.coerceIn(0.15f, 1.4f) * 0.65f)
        }

        /**
         * Ray-casting point-in-polygon check used for freeform lasso selection.
         */
        fun isPointInPolygon(x: Float, y: Float, polygon: List<StrokePoint>): Boolean {
            if (polygon.size < 3) return false
            var inside = false
            var j = polygon.size - 1
            for (i in polygon.indices) {
                val xi = polygon[i].x
                val yi = polygon[i].y
                val xj = polygon[j].x
                val yj = polygon[j].y
                val intersect = ((yi > y) != (yj > y)) &&
                    (x < (xj - xi) * (y - yi) / ((yj - yi) + 1e-6f) + xi)
                if (intersect) inside = !inside
                j = i
            }
            return inside
        }

        /**
         * Returns true if a stroke has at least 35% of its points (or its midpoint) inside
         * the freeform lasso polygon.
         */
        fun isStrokeInsideLasso(stroke: InkStroke, polygon: List<StrokePoint>): Boolean {
            if (polygon.size < 3 || stroke.points.isEmpty()) return false
            var insideCount = 0
            val pts = stroke.points
            val stride = max(1, pts.size / 24)
            var sampled = 0
            var idx = 0
            while (idx < pts.size) {
                sampled++
                if (isPointInPolygon(pts[idx].x, pts[idx].y, polygon)) {
                    insideCount++
                }
                idx += stride
            }
            if (insideCount == 0) return false
            return (insideCount.toFloat() / sampled.toFloat()) >= 0.3f
        }
    }
}
