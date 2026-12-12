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
    private var lastRawX: Float = 0f
    private var lastRawY: Float = 0f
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
        lastRawX = startWorldX
        lastRawY = startWorldY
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
        zoomScale: Float,
        stabilizationPercent: Int = 0,
        forceInclude: Boolean = false
    ): FilteredSample? {
        val last = lastPoint ?: run {
            val pt = reset(rawWorldX, rawWorldY, rawPressure, timestampMs, isStylus)
            return FilteredSample(pt, 0f, 0f, 0f)
        }

        val rawStepDist = hypot(rawWorldX - lastRawX, rawWorldY - lastRawY)
        val rawDx = rawWorldX - last.x
        val rawDy = rawWorldY - last.y
        val rawDist = hypot(rawDx, rawDy)

        val stab = stabilizationPercent.coerceIn(0, 100) / 100f
        // When stabilization is 0%, only deduplicate sub-pixel digitizer jitter (~0.25dp) so every
        // real hand movement, tight loop, accent, and corner is preserved intact.
        val minDistDp = when {
            isStylus && stab <= 0f -> 0.25f
            isStylus -> 0.25f + 0.30f * stab
            stab <= 0f -> 0.55f
            else -> 0.55f + 0.65f * stab
        }
        val minDistWorld = (minDistDp * density) / zoomScale.coerceAtLeast(0.25f)
        if (!forceInclude && rawStepDist < minDistWorld && rawDist < minDistWorld) return null

        val dt = max(1L, timestampMs - lastTimestampMs).toFloat()
        val safeDensity = density.coerceAtLeast(0.5f)

        val filteredX: Float
        val filteredY: Float
        if (stab <= 0f || forceInclude) {
            // 0% stabilization (or stroke endpoint): keep exact captured stylus coordinates.
            filteredX = rawWorldX
            filteredY = rawWorldY
        } else {
            // Detect turning angle to protect sharp corners and tight loops even when stabilized.
            var cornerFactor = 0f
            val prev = prevPoint
            if (prev != null && rawDist > 1e-4f) {
                val v1x = last.x - prev.x
                val v1y = last.y - prev.y
                val len1 = hypot(v1x, v1y)
                if (len1 > 1e-4f) {
                    val cosTheta = ((v1x * rawDx + v1y * rawDy) / (len1 * rawDist)).coerceIn(-1f, 1f)
                    if (cosTheta < 0.72f) {
                        cornerFactor = ((0.72f - cosTheta) / 0.72f).coerceIn(0f, 1f)
                    }
                }
            }

            // Monotonic stabilization strength: 0% -> alpha=1.0 (raw), 100% -> baseAlpha=0.28 (heavy).
            val baseAlpha = (1f - 0.72f * stab).coerceIn(0.28f, 1f)
            val alpha = (baseAlpha + (1f - baseAlpha) * cornerFactor * 0.85f).coerceIn(baseAlpha, 1f)
            filteredX = last.x + rawDx * alpha
            filteredY = last.y + rawDy * alpha
        }

        val stepDist = hypot(filteredX - last.x, filteredY - last.y)

        val vx = (filteredX - last.x) / dt
        val vy = (filteredY - last.y) / dt
        velocityX = velocityX * 0.40f + vx * 0.60f
        velocityY = velocityY * 0.40f + vy * 0.60f

        val speedDpPerMs = (hypot(velocityX, velocityY) * zoomScale) / safeDensity
        val targetWeight = computeNaturalWeight(rawPressure, speedDpPerMs, isStylus)

        // Clamp single-step pressure spikes (characteristic of active capacitive styluses)
        val deltaW = (targetWeight - smoothedWeight).coerceIn(-0.16f, 0.16f)
        smoothedWeight = (smoothedWeight + deltaW * 0.75f).coerceIn(0.22f, 1.32f)

        val next = StrokePoint(filteredX, filteredY, smoothedWeight)
        prevPoint = last
        lastPoint = next
        lastRawX = rawWorldX
        lastRawY = rawWorldY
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
        return if (isStylus) {
            // Keep stylus pressure purely driven by physical pressure sensor (independent of speed/stabilization)
            normalizeStylusPressure(rawPressure)
        } else {
            (1.08f - (speedDpPerMs * 0.22f)).coerceIn(0.64f, 1.10f)
        }
    }
}
