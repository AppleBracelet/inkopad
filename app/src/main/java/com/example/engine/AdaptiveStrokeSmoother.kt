package com.example.engine

import com.example.model.StrokePoint
import kotlin.math.hypot
import kotlin.math.max

/**
 * Pure-Kotlin adaptive stroke filter (zero Android UI dependencies, portable to Windows).
 *
 * Phase 2 refinement for small handwriting & active capacitive styluses (Bigme B7 Pro):
 * - Tighter stylus sampling distance (0.45dp) preserves tiny loops (e, a, o, s, r) and accents.
 * - Corner preservation starts earlier (~35 deg turns) so geometric corners and letter vertices
 *   never collapse or round off.
 * - Clamps single-sample pressure spikes (common on active capacitive pens) to avoid ink blobs.
 * - Never injects predicted points into the persistent point stream.
 */
class AdaptiveStrokeSmoother {

    data class FilteredSample(
        val point: StrokePoint,
        val stepDistanceWorld: Float,
        val velocityXWorldPerMs: Float,
        val velocityYWorldPerMs: Float
    )

    private var prevPoint: StrokePoint? = null
    private var lastPoint: StrokePoint? = null
    private var lastTimestampMs: Long = 0L
    private var smoothedWeight: Float = 0.94f
    private var velocityX: Float = 0f
    private var velocityY: Float = 0f

    fun reset(
        startWorldX: Float,
        startWorldY: Float,
        rawPressure: Float,
        timestampMs: Long,
        isStylus: Boolean
    ): StrokePoint {
        val initialWeight = if (isStylus) {
            normalizeStylusPressure(rawPressure)
        } else {
            0.96f
        }
        val first = StrokePoint(startWorldX, startWorldY, initialWeight)
        prevPoint = null
        lastPoint = first
        lastTimestampMs = timestampMs
        smoothedWeight = initialWeight
        velocityX = 0f
        velocityY = 0f
        return first
    }

    fun processSample(
        rawWorldX: Float,
        rawWorldY: Float,
        rawPressure: Float,
        timestampMs: Long,
        isStylus: Boolean,
        density: Float,
        zoomScale: Float
    ): FilteredSample? {
        val last = lastPoint ?: run {
            val pt = reset(rawWorldX, rawWorldY, rawPressure, timestampMs, isStylus)
            return FilteredSample(pt, 0f, 0f, 0f)
        }

        val rawDx = rawWorldX - last.x
        val rawDy = rawWorldY - last.y
        val rawDist = hypot(rawDx, rawDy)

        // Finer threshold for stylus preserves small cursive/print letters without losing loops.
        val minDistDp = if (isStylus) 0.45f else 1.05f
        val minDistWorld = (minDistDp * density) / zoomScale.coerceAtLeast(0.25f)
        if (rawDist < minDistWorld) return null

        val dt = max(1L, timestampMs - lastTimestampMs).toFloat()
        val safeDensity = density.coerceAtLeast(0.5f)
        val rawSpeedDpPerMs = ((rawDist * zoomScale) / safeDensity) / dt

        // Detect turning angle to protect corners and tight loops in small handwriting.
        var cornerFactor = 0f
        val prev = prevPoint
        if (prev != null) {
            val v1x = last.x - prev.x
            val v1y = last.y - prev.y
            val len1 = hypot(v1x, v1y)
            if (len1 > 1e-4f) {
                val cosTheta = ((v1x * rawDx + v1y * rawDy) / (len1 * rawDist)).coerceIn(-1f, 1f)
                // Turns sharper than ~35 deg (cos < 0.82) ramp alpha rapidly toward 1.0.
                if (cosTheta < 0.82f) {
                    cornerFactor = ((0.82f - cosTheta) / 0.82f).coerceIn(0f, 1f)
                }
            }
        }

        // Slow, deliberate writing tracks the physical nib accurately without smoothing drift.
        val slowPrecisionFactor = when {
            rawSpeedDpPerMs <= 0.14f -> 1f
            rawSpeedDpPerMs >= 0.50f -> 0f
            else -> 1f - ((rawSpeedDpPerMs - 0.14f) / 0.36f)
        }

        val baseAlpha = if (isStylus) 0.92f else 0.76f
        val boost = max(cornerFactor, slowPrecisionFactor * 0.90f)
        val alpha = (baseAlpha + (1f - baseAlpha) * boost).coerceIn(baseAlpha, 1f)

        val filteredX = last.x + rawDx * alpha
        val filteredY = last.y + rawDy * alpha
        val stepDist = hypot(filteredX - last.x, filteredY - last.y)

        val vx = (filteredX - last.x) / dt
        val vy = (filteredY - last.y) / dt
        velocityX = velocityX * 0.40f + vx * 0.60f
        velocityY = velocityY * 0.40f + vy * 0.60f

        val speedDpPerMs = (hypot(velocityX, velocityY) * zoomScale) / safeDensity
        val targetWeight = computeNaturalWeight(rawPressure, speedDpPerMs, isStylus)

        // Clamp single-step pressure spikes (characteristic of active capacitive styluses)
        val deltaW = (targetWeight - smoothedWeight).coerceIn(-0.16f, 0.16f)
        smoothedWeight = (smoothedWeight + deltaW * 0.65f).coerceIn(0.22f, 1.32f)

        val next = StrokePoint(filteredX, filteredY, smoothedWeight)
        prevPoint = last
        lastPoint = next
        lastTimestampMs = timestampMs

        return FilteredSample(
            point = next,
            stepDistanceWorld = stepDist,
            velocityXWorldPerMs = velocityX,
            velocityYWorldPerMs = velocityY
        )
    }

    /**
     * Pure-Kotlin transient velocity lookahead fallback for E-Ink devices whose digitizer does not
     * populate Android's MotionEventPredictor. Strictly transient: NEVER saved into the final stroke.
     */
    fun predictTransientPoint(
        lookaheadMs: Float,
        minDistWorld: Float,
        maxDistWorld: Float
    ): StrokePoint? {
        val last = lastPoint ?: return null
        if (prevPoint == null) return null
        val dx = velocityX * lookaheadMs
        val dy = velocityY * lookaheadMs
        val dist = hypot(dx, dy)
        if (!dist.isFinite() || dist < minDistWorld) return null
        val scale = if (dist > maxDistWorld) maxDistWorld / dist else 1f
        return StrokePoint(
            x = last.x + dx * scale,
            y = last.y + dy * scale,
            pressure = last.pressure
        )
    }

    private fun normalizeStylusPressure(rawPressure: Float): Float {
        // Guard against 0.0 / NaN initial pressure reports from some active capacitive styluses
        if (!rawPressure.isFinite() || rawPressure <= 0.02f) return 0.75f
        return rawPressure.coerceIn(0.24f, 1.32f)
    }

    private fun computeNaturalWeight(
        rawPressure: Float,
        speedDpPerMs: Float,
        isStylus: Boolean
    ): Float {
        val velocityFactor = (1.08f - (speedDpPerMs * 0.22f)).coerceIn(0.64f, 1.10f)
        return if (isStylus) {
            val clampedP = normalizeStylusPressure(rawPressure)
            clampedP * 0.85f + velocityFactor * 0.15f
        } else {
            velocityFactor
        }
    }
}
