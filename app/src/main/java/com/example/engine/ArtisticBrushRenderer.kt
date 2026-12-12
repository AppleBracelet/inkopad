package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.model.BrushDefinition
import com.example.model.BrushKind
import com.example.model.BrushTextureType
import com.example.model.InkStroke
import com.example.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Modular, clean-room Kotlin brush engine for Inkopad's 11 writing & artistic brushes.
 *
 * Algorithmic foundations (implemented purely on android.graphics.Canvas, zero JNI/NDK):
 * - Arc-length dab stamping with configurable spacing ratio (Krita / MyPaint principles).
 * - Deterministic world-anchored procedural paper grain textures (`BitmapShader` in world coords
 *   so pan/zoom/export/reopen never shimmer or drift).
 * - Deterministic per-stroke PRNG (`xorshift32` seeded by `stroke.id.hashCode()`) for scatter & tooth.
 * - Variable-width pressure + velocity + start/end taper envelopes (Perfect Freehand principles).
 * - Tilt-responsive lateral shading for Graphite Pencil, Colored Pencil, Charcoal, Crayon & Pastel.
 * - Lightweight 2-pass Wet-Edge Watercolor rendering inside stroke bounds (fast on Bigme B7 Pro E-Ink).
 */
class ArtisticBrushRenderer {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dabPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val quadPath = Path()
    private val dabRect = RectF()
    private val shaderMatrix = Matrix()

    // Cached deterministic procedural textures keyed by (textureType, rgbColorInt)
    private data class ShaderKey(val texture: BrushTextureType, val rgb: Int)
    private data class CachedShader(val bitmap: Bitmap, val shader: BitmapShader)
    private val shaderCache = LinkedHashMap<ShaderKey, CachedShader>(16, 0.75f, true)

    fun drawStroke(
        canvas: Canvas,
        stroke: InkStroke,
        brush: BrushDefinition,
        density: Float,
        scale: Float = 1f,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        eInkOptimized: Boolean = false
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return

        // Use stroke's editable overrides (colorArgb / widthDp / opacity) so recolor & resize always work!
        val effectiveColor = stroke.colorArgb
        val baseWidthPx = (stroke.widthDp.coerceAtLeast(0.8f)) * density * scale
        val baseOpacity = stroke.opacity.coerceIn(0.05f, 1.0f)

        when (brush.kind) {
            BrushKind.BALLPOINT_PEN -> drawVariableInkStroke(
                canvas, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                density, scale, offsetX, offsetY, isFountain = false, isInkBrush = false
            )
            BrushKind.FOUNTAIN_PEN -> drawVariableInkStroke(
                canvas, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                density, scale, offsetX, offsetY, isFountain = true, isInkBrush = false
            )
            BrushKind.INK_BRUSH -> drawVariableInkStroke(
                canvas, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                density, scale, offsetX, offsetY, isFountain = false, isInkBrush = true
            )
            BrushKind.CALLIGRAPHY_PEN -> drawCalligraphyStroke(
                canvas, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                scale, offsetX, offsetY
            )
            BrushKind.HIGHLIGHTER -> drawHighlighterStroke(
                canvas, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                scale, offsetX, offsetY
            )
            BrushKind.WATERCOLOR -> drawWatercolorStroke(
                canvas, stroke.id, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                density, scale, offsetX, offsetY, eInkOptimized
            )
            BrushKind.GRAPHITE_PENCIL,
            BrushKind.COLORED_PENCIL,
            BrushKind.CHARCOAL,
            BrushKind.CRAYON,
            BrushKind.PASTEL -> drawTexturedDabStroke(
                canvas, stroke.id, pts, brush, effectiveColor, baseWidthPx, baseOpacity,
                density, scale, offsetX, offsetY, eInkOptimized
            )
        }
    }

    /**
     * Tapered variable-width renderer for Ballpoint Pen, Fountain Pen, and Sumi-e Ink Brush.
     * Combines physical stylus pressure, stroke velocity thinning, nib-angle aspect (for Fountain Pen),
     * and arc-length start/end tapers for organic entry and exit tails.
     */
    private fun drawVariableInkStroke(
        canvas: Canvas,
        pts: List<StrokePoint>,
        brush: BrushDefinition,
        colorArgb: Long,
        baseWidthPx: Float,
        baseOpacity: Float,
        density: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        isFountain: Boolean,
        isInkBrush: Boolean
    ) {
        val rawRgb = colorArgb.toInt()
        val r = Color.red(rawRgb)
        val g = Color.green(rawRgb)
        val b = Color.blue(rawRgb)

        if (pts.size == 1) {
            val p = pts[0]
            val pFactor = pressureWidthFactor(p.pressure, brush)
            val alpha = ((baseOpacity * pressureOpacityFactor(p.pressure, brush)) * 255f).toInt().coerceIn(20, 255)
            fillPaint.color = Color.argb(alpha, r, g, b)
            fillPaint.shader = null
            canvas.drawCircle(
                (p.x + offsetX) * scale,
                (p.y + offsetY) * scale,
                (baseWidthPx * pFactor * 0.5f).coerceAtLeast(0.75f),
                fillPaint
            )
            return
        }

        // Precompute cumulative arc length for natural start/end tapers
        val cumDist = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            cumDist[i] = cumDist[i - 1] + hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        val totalLen = cumDist[pts.lastIndex].coerceAtLeast(0.01f)
        val taperStartWorld = brush.taperStartDp * density
        val taperEndWorld = brush.taperEndDp * density

        val nibRad = (brush.nibAngleDeg * PI / 180.0)
        val nibCos = cos(nibRad).toFloat()
        val nibSin = sin(nibRad).toFloat()

        strokePaint.shader = null
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND

        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val c = pts[i]
            val segLen = (cumDist[i] - cumDist[i - 1]).coerceAtLeast(0.001f)
            val midDist = (cumDist[i - 1] + cumDist[i]) * 0.5f

            val avgP = (a.pressure + c.pressure) * 0.5f
            val pWidth = pressureWidthFactor(avgP, brush)
            val pAlpha = pressureOpacityFactor(avgP, brush)

            // Velocity thinning: faster strokes become crisply thinner (classic fountain / sumi-e feel)
            val dtMs = if (c.timestampMs > a.timestampMs) (c.timestampMs - a.timestampMs).toFloat() else 8f
            val speedDpPerMs = (segLen / density.coerceAtLeast(0.5f)) / dtMs.coerceAtLeast(1f)
            val velFactor = if (brush.velocitySensitivity > 0.01f) {
                val thin = (speedDpPerMs * 0.22f * brush.velocitySensitivity).coerceIn(0f, 0.55f)
                1f - thin
            } else 1f

            // Subtle directional nib modulation for Fountain Pen
            val nibFactor = if (isFountain && brush.nibAspectRatio < 0.98f) {
                val dx = (c.x - a.x) / segLen
                val dy = (c.y - a.y) / segLen
                val cross = abs(dx * nibSin - dy * nibCos)
                brush.nibAspectRatio + (1f - brush.nibAspectRatio) * cross
            } else 1f

            // Natural start & end tapers based on real arc distance
            val startTaper = if (taperStartWorld > 0.5f && midDist < taperStartWorld) {
                val t = (midDist / taperStartWorld).coerceIn(0f, 1f)
                val minStart = if (isInkBrush) 0.24f else 0.48f
                minStart + (1f - minStart) * t
            } else 1f
            val distFromEnd = (totalLen - midDist).coerceAtLeast(0f)
            val endTaper = if (taperEndWorld > 0.5f && distFromEnd < taperEndWorld) {
                val t = (distFromEnd / taperEndWorld).coerceIn(0f, 1f)
                val minEnd = if (isInkBrush) 0.16f else 0.40f
                minEnd + (1f - minEnd) * t
            } else 1f

            val width = (baseWidthPx * pWidth * velFactor * nibFactor * startTaper * endTaper).coerceAtLeast(1.0f)
            val alpha = (baseOpacity * pAlpha * brush.flow * 255f).toInt().coerceIn(18, 255)

            strokePaint.color = Color.argb(alpha, r, g, b)
            strokePaint.strokeWidth = width
            canvas.drawLine(
                (a.x + offsetX) * scale,
                (a.y + offsetY) * scale,
                (c.x + offsetX) * scale,
                (c.y + offsetY) * scale,
                strokePaint
            )
        }
    }

    /**
     * Angled flat chisel-nib calligraphy ribbon.
     */
    private fun drawCalligraphyStroke(
        canvas: Canvas,
        pts: List<StrokePoint>,
        brush: BrushDefinition,
        colorArgb: Long,
        baseWidthPx: Float,
        baseOpacity: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        val rawRgb = colorArgb.toInt()
        val alpha = (baseOpacity * 255f).toInt().coerceIn(20, 255)
        val colorInt = Color.argb(alpha, Color.red(rawRgb), Color.green(rawRgb), Color.blue(rawRgb))
        val rad = brush.nibAngleDeg * PI / 180.0
        val nx = cos(rad).toFloat()
        val ny = sin(rad).toFloat()

        fillPaint.color = colorInt
        fillPaint.shader = null
        strokePaint.color = colorInt
        strokePaint.shader = null
        strokePaint.strokeCap = Paint.Cap.ROUND

        if (pts.size == 1) {
            val p = pts[0]
            val half = baseWidthPx * pressureWidthFactor(p.pressure, brush) * 0.5f
            val cx = (p.x + offsetX) * scale
            val cy = (p.y + offsetY) * scale
            strokePaint.strokeWidth = (half * 2f * brush.nibAspectRatio).coerceAtLeast(1.2f)
            canvas.drawLine(cx - nx * half, cy - ny * half, cx + nx * half, cy + ny * half, strokePaint)
            return
        }

        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val ax = (a.x + offsetX) * scale
            val ay = (a.y + offsetY) * scale
            val bx = (b.x + offsetX) * scale
            val by = (b.y + offsetY) * scale
            val halfA = (baseWidthPx * pressureWidthFactor(a.pressure, brush) * 0.5f).coerceAtLeast(1.0f)
            val halfB = (baseWidthPx * pressureWidthFactor(b.pressure, brush) * 0.5f).coerceAtLeast(1.0f)

            quadPath.reset()
            quadPath.moveTo(ax - nx * halfA, ay - ny * halfA)
            quadPath.lineTo(ax + nx * halfA, ay + ny * halfA)
            quadPath.lineTo(bx + nx * halfB, by + ny * halfB)
            quadPath.lineTo(bx - nx * halfB, by - ny * halfB)
            quadPath.close()
            canvas.drawPath(quadPath, fillPaint)

            // Crisp rounded nib tip cap so joints never leave hairline gaps
            val edgeW = (max(halfA, halfB) * 2f * brush.nibAspectRatio).coerceAtLeast(1.0f)
            strokePaint.strokeWidth = edgeW
            canvas.drawLine(bx - nx * halfB, by - ny * halfB, bx + nx * halfB, by + ny * halfB, strokePaint)
        }
    }

    /**
     * Continuous non-overlapping translucent highlighter path.
     */
    private fun drawHighlighterStroke(
        canvas: Canvas,
        pts: List<StrokePoint>,
        brush: BrushDefinition,
        colorArgb: Long,
        baseWidthPx: Float,
        baseOpacity: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ) {
        val rawRgb = colorArgb.toInt()
        val alpha = (baseOpacity.coerceIn(0.12f, 0.70f) * 255f).toInt().coerceIn(20, 190)
        val colorInt = Color.argb(alpha, Color.red(rawRgb), Color.green(rawRgb), Color.blue(rawRgb))
        val isSquare = brush.nibAspectRatio < 0.85f

        strokePaint.shader = null
        strokePaint.color = colorInt
        strokePaint.strokeWidth = baseWidthPx.coerceAtLeast(4f)
        strokePaint.strokeCap = if (isSquare) Paint.Cap.SQUARE else Paint.Cap.ROUND
        strokePaint.strokeJoin = if (isSquare) Paint.Join.BEVEL else Paint.Join.ROUND

        if (pts.size == 1) {
            fillPaint.shader = null
            fillPaint.color = colorInt
            val cx = (pts[0].x + offsetX) * scale
            val cy = (pts[0].y + offsetY) * scale
            val half = strokePaint.strokeWidth * 0.5f
            if (isSquare) {
                canvas.drawRect(cx - half * 0.65f, cy - half, cx + half * 0.65f, cy + half, fillPaint)
            } else {
                canvas.drawCircle(cx, cy, half, fillPaint)
            }
            return
        }

        quadPath.reset()
        quadPath.moveTo((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale)
        for (i in 1 until pts.size) {
            quadPath.lineTo((pts[i].x + offsetX) * scale, (pts[i].y + offsetY) * scale)
        }
        canvas.drawPath(quadPath, strokePaint)
    }

    /**
     * Krita-inspired lightweight 2-pass Wet-Edge Watercolor:
     * 1. Translucent textured interior wash (anchored in world coords).
     * 2. Subtle darkened wet-edge pigment accumulation rim along stroke silhouette.
     * Fast enough for Bigme B7 Pro CPU rendering with zero fluid simulation stall.
     */
    private fun drawWatercolorStroke(
        canvas: Canvas,
        strokeId: String,
        pts: List<StrokePoint>,
        brush: BrushDefinition,
        colorArgb: Long,
        baseWidthPx: Float,
        baseOpacity: Float,
        density: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        eInkOptimized: Boolean
    ) {
        val rawRgb = colorArgb.toInt()
        val r = Color.red(rawRgb)
        val g = Color.green(rawRgb)
        val b = Color.blue(rawRgb)
        val op = baseOpacity.coerceIn(0.15f, 0.90f)

        val shader = if (brush.texture != BrushTextureType.NONE && brush.textureStrength > 0.05f) {
            getWorldAlignedShader(brush.texture, rawRgb, scale, offsetX, offsetY)
        } else null

        if (pts.size == 1) {
            val p = pts[0]
            val cx = (p.x + offsetX) * scale
            val cy = (p.y + offsetY) * scale
            val rad = (baseWidthPx * pressureWidthFactor(p.pressure, brush) * 0.55f).coerceAtLeast(2f)
            fillPaint.shader = shader
            fillPaint.color = Color.argb((op * 145f).toInt().coerceIn(24, 195), r, g, b)
            canvas.drawCircle(cx, cy, rad, fillPaint)
            fillPaint.shader = null
            // Wet-edge rim
            strokePaint.shader = null
            strokePaint.color = Color.argb((op * 125f).toInt().coerceIn(22, 165), (r * 0.82f).toInt(), (g * 0.82f).toInt(), (b * 0.82f).toInt())
            strokePaint.strokeWidth = (1.6f * density * scale).coerceAtLeast(1.2f)
            canvas.drawCircle(cx, cy, rad, strokePaint)
            return
        }

        // Build smooth watercolor ribbon path
        quadPath.reset()
        quadPath.moveTo((pts[0].x + offsetX) * scale, (pts[0].y + offsetY) * scale)
        for (i in 1 until pts.size - 1) {
            val c = pts[i]
            val n = pts[i + 1]
            quadPath.quadTo(
                (c.x + offsetX) * scale,
                (c.y + offsetY) * scale,
                ((c.x + n.x) * 0.5f + offsetX) * scale,
                ((c.y + n.y) * 0.5f + offsetY) * scale
            )
        }
        val last = pts.last()
        quadPath.lineTo((last.x + offsetX) * scale, (last.y + offsetY) * scale)

        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND

        // Pass 1: Soft outer water bleed halo
        strokePaint.shader = null
        strokePaint.color = Color.argb((op * 52f).toInt().coerceIn(14, 95), r, g, b)
        strokePaint.strokeWidth = baseWidthPx * 1.30f
        canvas.drawPath(quadPath, strokePaint)

        // Pass 2: Wet-edge darkened rim (simulates pigment pooling at drying boundary)
        val darkR = (r * 0.78f).toInt()
        val darkG = (g * 0.78f).toInt()
        val darkB = (b * 0.78f).toInt()
        strokePaint.color = Color.argb((op * 115f).toInt().coerceIn(22, 165), darkR, darkG, darkB)
        strokePaint.strokeWidth = baseWidthPx * 1.06f
        canvas.drawPath(quadPath, strokePaint)

        // Pass 3: Translucent textured interior pigment wash
        strokePaint.shader = shader
        strokePaint.color = Color.argb((op * 155f).toInt().coerceIn(30, 205), r, g, b)
        strokePaint.strokeWidth = baseWidthPx * 0.90f
        canvas.drawPath(quadPath, strokePaint)

        // Pass 4: Subtle pressure-modulated pigment bloom dabs along stroke (skipped if tiny)
        if (!eInkOptimized && brush.pressureSensitivity && pts.size >= 3) {
            var seed = strokeId.hashCode() xor 0x24A91F3B
            dabPaint.shader = shader
            for (i in 1 until pts.size step 2) {
                seed = xorshift32(seed)
                val p = pts[i]
                val pf = pressureWidthFactor(p.pressure, brush)
                val jitter = (((seed and 0xFF) / 255f) - 0.5f) * baseWidthPx * 0.24f
                dabPaint.color = Color.argb((op * 65f * pf).toInt().coerceIn(12, 110), r, g, b)
                canvas.drawCircle(
                    (p.x + offsetX) * scale + jitter,
                    (p.y + offsetY) * scale - jitter * 0.6f,
                    (baseWidthPx * pf * 0.42f).coerceAtLeast(1.5f),
                    dabPaint
                )
            }
            dabPaint.shader = null
        }
        strokePaint.shader = null
    }

    /**
     * Arc-length dab stamper for dry & textured media:
     * Graphite Pencil, Colored Pencil, Charcoal, Crayon, and Soft Pastel.
     *
     * Features:
     * - Even spacing by arc distance (`step = max(minStep, diameter * spacingRatio)`).
     * - Deterministic world-anchored paper grain texture (`BitmapShader`).
     * - Tilt shading: higher stylus tilt widens the elliptical footprint and softens opacity.
     * - Deterministic organic scatter seeded from `strokeId.hashCode()`.
     */
    private fun drawTexturedDabStroke(
        canvas: Canvas,
        strokeId: String,
        pts: List<StrokePoint>,
        brush: BrushDefinition,
        colorArgb: Long,
        baseWidthPx: Float,
        baseOpacity: Float,
        density: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        eInkOptimized: Boolean
    ) {
        val rawRgb = colorArgb.toInt()
        val r = Color.red(rawRgb)
        val g = Color.green(rawRgb)
        val b = Color.blue(rawRgb)

        val texType = if (brush.texture != BrushTextureType.NONE && brush.textureStrength > 0.05f) {
            brush.texture
        } else {
            BrushTextureType.NONE
        }
        val shader = if (texType != BrushTextureType.NONE) {
            getWorldAlignedShader(texType, rawRgb, scale, offsetX, offsetY)
        } else null

        var seed = strokeId.hashCode() xor 0x5F3759DF
        if (seed == 0) seed = 0x13579BDF

        // Slightly coarser spacing on E-Ink preserves crisp paper grain while keeping CPU draw < 1ms
        val spacingRatio = (brush.spacingRatio * if (eInkOptimized) 1.25f else 1.0f).coerceIn(0.08f, 0.55f)
        val minStepPx = (1.1f * density * scale).coerceAtLeast(1.0f)

        // Precompute total arc length for natural start/end tapers
        val cumDist = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            cumDist[i] = cumDist[i - 1] + hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        val totalLen = cumDist[pts.lastIndex].coerceAtLeast(0.01f)
        val taperStartWorld = brush.taperStartDp * density
        val taperEndWorld = brush.taperEndDp * density

        dabPaint.shader = shader
        val isDrySoft = brush.kind == BrushKind.CHARCOAL || brush.kind == BrushKind.PASTEL

        fun stampDab(wx: Float, wy: Float, pressure: Float, tilt: Float, orientation: Float, distAlong: Float) {
            seed = xorshift32(seed)
            val n1 = ((seed and 0xFF) / 255f) - 0.5f
            seed = xorshift32(seed)
            val n2 = ((seed and 0xFF) / 255f) - 0.5f

            val pWidth = pressureWidthFactor(pressure, brush)
            val pAlpha = pressureOpacityFactor(pressure, brush)

            // Tilt shading: tilted stylus widens footprint up to 2.2x and softens density like real pencil/charcoal
            val tiltNorm = (tilt / 1.15f).coerceIn(0f, 1f) * brush.tiltSensitivity
            val tiltWidthBoost = 1f + tiltNorm * 1.15f
            val tiltAlphaScale = 1f - tiltNorm * 0.35f

            val startTaper = if (taperStartWorld > 0.5f && distAlong < taperStartWorld) {
                0.45f + 0.55f * (distAlong / taperStartWorld).coerceIn(0f, 1f)
            } else 1f
            val distFromEnd = (totalLen - distAlong).coerceAtLeast(0f)
            val endTaper = if (taperEndWorld > 0.5f && distFromEnd < taperEndWorld) {
                0.35f + 0.65f * (distFromEnd / taperEndWorld).coerceIn(0f, 1f)
            } else 1f

            val diam = (baseWidthPx * pWidth * tiltWidthBoost * startTaper * endTaper).coerceAtLeast(1.4f)
            val scatterPx = diam * brush.scatter * 0.65f
            val sx = (wx + offsetX) * scale + n1 * scatterPx
            val sy = (wy + offsetY) * scale + n2 * scatterPx

            val alpha = (baseOpacity * brush.flow * pAlpha * tiltAlphaScale * 255f).toInt().coerceIn(18, 255)
            dabPaint.color = Color.argb(alpha, r, g, b)

            val aspect = (brush.nibAspectRatio * (1f - tiltNorm * 0.30f)).coerceIn(0.28f, 1.0f)
            val rx = diam * 0.5f
            val ry = (diam * aspect) * 0.5f
            val rotDeg = if (orientation != 0f && tiltNorm > 0.1f) {
                (orientation * 180f / PI.toFloat())
            } else {
                brush.nibAngleDeg + n1 * 18f * brush.scatter
            }

            // Soft dusty outer halo for Charcoal & Pastel when hardness is low
            if (isDrySoft && brush.hardness < 0.7f && diam >= 4f) {
                val outerAlpha = (alpha * (1f - brush.hardness) * 0.34f).toInt().coerceIn(8, 90)
                dabPaint.color = Color.argb(outerAlpha, r, g, b)
                canvas.save()
                canvas.rotate(rotDeg, sx, sy)
                dabRect.set(sx - rx * 1.28f, sy - ry * 1.28f, sx + rx * 1.28f, sy + ry * 1.28f)
                canvas.drawOval(dabRect, dabPaint)
                canvas.restore()
                dabPaint.color = Color.argb(alpha, r, g, b)
            }

            if (aspect >= 0.94f) {
                canvas.drawCircle(sx, sy, rx, dabPaint)
            } else {
                canvas.save()
                canvas.rotate(rotDeg, sx, sy)
                dabRect.set(sx - rx, sy - ry, sx + rx, sy + ry)
                canvas.drawOval(dabRect, dabPaint)
                canvas.restore()
            }
        }

        // Stamp initial point
        val p0 = pts[0]
        stampDab(p0.x, p0.y, p0.pressure, p0.tilt, p0.orientation, 0f)

        var carryDistPx = 0f
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val c = pts[i]
            val segWorld = cumDist[i] - cumDist[i - 1]
            val segPx = segWorld * scale
            if (segPx <= 0.01f) continue

            val avgP = (a.pressure + c.pressure) * 0.5f
            val approxDiam = (baseWidthPx * pressureWidthFactor(avgP, brush)).coerceAtLeast(2f)
            val stepPx = max(minStepPx, approxDiam * spacingRatio)

            var posPx = stepPx - carryDistPx
            while (posPx <= segPx) {
                val t = (posPx / segPx).coerceIn(0f, 1f)
                val wx = a.x + (c.x - a.x) * t
                val wy = a.y + (c.y - a.y) * t
                val p = a.pressure + (c.pressure - a.pressure) * t
                val tilt = a.tilt + (c.tilt - a.tilt) * t
                val orient = a.orientation + (c.orientation - a.orientation) * t
                stampDab(wx, wy, p, tilt, orient, cumDist[i - 1] + segWorld * t)
                posPx += stepPx
            }
            carryDistPx = (segPx - (posPx - stepPx)).coerceIn(0f, stepPx)
        }
        dabPaint.shader = null
    }

    private fun pressureWidthFactor(pressure: Float, brush: BrushDefinition): Float {
        if (!brush.pressureSensitivity || brush.pressureSizeStrength <= 0.01f) return 1.0f
        val p = pressure.coerceIn(0.10f, 1.35f)
        val s = brush.pressureSizeStrength.coerceIn(0f, 1f)
        // Smooth power curve: light touch narrows proportionally to s, firm touch swells naturally
        val minW = 1f - 0.76f * s
        val maxW = 1f + 0.58f * s
        val norm = ((p - 0.10f) / 1.15f).coerceIn(0f, 1f)
        return (minW + (maxW - minW) * norm).coerceIn(0.18f, 1.85f)
    }

    private fun pressureOpacityFactor(pressure: Float, brush: BrushDefinition): Float {
        if (!brush.pressureSensitivity || brush.pressureOpacityStrength <= 0.01f) return 1.0f
        val p = pressure.coerceIn(0.10f, 1.25f)
        val s = brush.pressureOpacityStrength.coerceIn(0f, 1f)
        val minOp = 1f - 0.72f * s
        val norm = ((p - 0.10f) / 1.0f).coerceIn(0f, 1f)
        return (minOp + (1f - minOp) * norm).coerceIn(0.20f, 1.0f)
    }

    /**
     * Returns a deterministic procedural paper-grain [BitmapShader] aligned to WORLD coordinates
     * via [shaderMatrix] so panning or zooming never shifts the grain relative to the strokes.
     */
    private fun getWorldAlignedShader(
        texture: BrushTextureType,
        rgbColorInt: Int,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ): BitmapShader {
        val opaqueRgb = rgbColorInt or (0xFF shl 24)
        val key = ShaderKey(texture, opaqueRgb)
        val cached = shaderCache[key] ?: run {
            if (shaderCache.size >= 16) {
                val eldestKey = shaderCache.keys.firstOrNull()
                if (eldestKey != null) {
                    shaderCache.remove(eldestKey)?.bitmap?.recycle()
                }
            }
            val created = buildProceduralTexture(texture, opaqueRgb)
            shaderCache[key] = created
            created
        }
        shaderMatrix.reset()
        shaderMatrix.setScale(scale, scale)
        shaderMatrix.postTranslate(offsetX * scale, offsetY * scale)
        cached.shader.setLocalMatrix(shaderMatrix)
        return cached.shader
    }

    private fun buildProceduralTexture(texture: BrushTextureType, opaqueRgb: Int): CachedShader {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val r = Color.red(opaqueRgb)
        val g = Color.green(opaqueRgb)
        val b = Color.blue(opaqueRgb)
        val pixels = IntArray(size * size)
        var seed = when (texture) {
            BrushTextureType.PAPER_FINE -> 0x5A3C7E19
            BrushTextureType.WAX_GRAIN -> 0x4B82D1A7
            BrushTextureType.CHARCOAL_COARSE -> 0x319F5B2D
            BrushTextureType.CHALK_SOFT -> 0x7E4B91C3
            BrushTextureType.WATERCOLOR_PAPER -> 0x19C4A7E5
            BrushTextureType.NONE -> 0x12345678
        }

        for (y in 0 until size) {
            for (x in 0 until size) {
                seed = xorshift32(seed)
                val fine = (seed and 0xFF) / 255f
                val cell2 = (((x / 2) * 31 + (y / 2) * 17) and 7) / 7f
                val cell4 = (((x / 4) * 19 + (y / 4) * 29) and 7) / 7f
                val alpha = when (texture) {
                    BrushTextureType.PAPER_FINE -> when {
                        fine < 0.25f -> 0
                        fine < 0.48f -> 115
                        fine < 0.74f -> 205
                        else -> 248
                    }
                    BrushTextureType.WAX_GRAIN -> {
                        val mix = fine * 0.62f + cell2 * 0.38f
                        when {
                            mix < 0.32f -> 0
                            mix < 0.50f -> 95
                            mix < 0.72f -> 215
                            else -> 255
                        }
                    }
                    BrushTextureType.CHARCOAL_COARSE -> {
                        val mix = fine * 0.58f + cell2 * 0.27f + cell4 * 0.15f
                        when {
                            mix < 0.38f -> 0
                            mix < 0.56f -> 90
                            mix < 0.78f -> 205
                            else -> 255
                        }
                    }
                    BrushTextureType.CHALK_SOFT -> {
                        val mix = fine * 0.75f + cell2 * 0.25f
                        when {
                            mix < 0.18f -> 38
                            mix < 0.46f -> 148
                            else -> 232
                        }
                    }
                    BrushTextureType.WATERCOLOR_PAPER -> {
                        val mix = fine * 0.45f + cell4 * 0.55f
                        (155f + mix * 95f).toInt().coerceIn(135, 250)
                    }
                    BrushTextureType.NONE -> 255
                }
                pixels[y * size + x] = Color.argb(alpha, r, g, b)
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return CachedShader(bmp, BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }

    private fun xorshift32(s: Int): Int {
        var x = s
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        return x
    }

    fun release() {
        for (entry in shaderCache.values) {
            entry.bitmap.recycle()
        }
        shaderCache.clear()
    }
}
