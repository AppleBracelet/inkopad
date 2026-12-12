package com.example.engine

import com.example.model.StrokePoint
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Natural, distortion-free handwriting filter for Inkopad.
 *
 * Algorithmic foundations (pure Kotlin, zero Android UI dependencies):
 * - At 0% stabilization & 0% smoothing (default for Pen): 100% exact raw coordinate passthrough
 *   with sub-pixel duplicate guard only (~0.05dp), preserving sharp corners, tiny cursive loops,
 *   dots, accents, and fast turns identically to the physical stylus motion.
 * - Speed-adaptive 1-Euro Filter stabilization (Casiez, Roussel & Vogel, CHI 2012; adapted from
 *   shardulvs/xnotes-android Stabilizer, MIT License): steadies slow hand tremor while raising
 *   cutoff frequency automatically on fast strokes so rapid writing never lags or rounds off.
 * - Arc-length-invariant continuous EMA (`emaStep`, adapted from shardulvs/xnotes-android
 *   StrokeEngine, MIT License) + `holdEndPressure` to prevent active-capacitive pen-down/up pinch.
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

    // 1-Euro filter state (in world units, velocity in world units/sec)
    private var euroX: Double = 0.0
    private var euroY: Double = 0.0
    private var euroVx: Double = 0.0
    private var euroVy: Double = 0.0
    private var euroNibX: Double = 0.0
    private var euroNibY: Double = 0.0

    // Velocity in world px / ms (used only for optional transient lookahead on OLED displays)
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
        val first = StrokePoint(startWorldX, startWorldY, initialWeight, timestampMs = timestampMs)
        prevPoint = null
        lastPoint = first
        lastRawX = startWorldX
        lastRawY = startWorldY
        lastTimestampMs = timestampMs
        smoothedWeight = initialWeight
        euroX = startWorldX.toDouble()
        euroY = startWorldY.toDouble()
        euroVx = 0.0
        euroVy = 0.0
        euroNibX = startWorldX.toDouble()
        euroNibY = startWorldY.toDouble()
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
        // Preserve every real hand movement: at 0% stabilization only skip sub-pixel duplicate hits
        // (~0.25dp keeps Phase1 noise dedup contract while preserving tiny 1px-2px letter details).
        val minDistDp = when {
            isStylus && stab <= 0f -> 0.25f
            isStylus -> 0.25f + 0.25f * stab
            stab <= 0f -> 0.50f
            else -> 0.50f + 0.55f * stab
        }
        val safeZoom = zoomScale.coerceAtLeast(0.25f)
        val safeDensity = density.coerceAtLeast(0.5f)
        val minDistWorld = (minDistDp * safeDensity) / safeZoom
        if (!forceInclude && rawStepDist < minDistWorld && rawDist < minDistWorld) return null

        val dtMs = max(1L, timestampMs - lastTimestampMs).toDouble()
        val dtSec = (dtMs / 1000.0).coerceAtLeast(1e-4)

        val filteredX: Float
        val filteredY: Float
        if (stab <= 0f || forceInclude) {
            // 0% stabilization (or stroke endpoint): 100% exact raw stylus coordinates, zero lag.
            filteredX = rawWorldX
            filteredY = rawWorldY
            euroX = rawWorldX.toDouble()
            euroY = rawWorldY.toDouble()
            euroNibX = rawWorldX.toDouble()
            euroNibY = rawWorldY.toDouble()
        } else {
            // True 1-Euro Filter (Casiez et al. / xnotes-android MIT):
            // Slow shaky hand -> smooth; fast stroke -> cutoff rises automatically so fast letters stay crisp!
            val px = rawWorldX.toDouble()
            val py = rawWorldY.toDouble()
            val speedScale = (safeZoom / safeDensity).toDouble() // dp per world px
            // Trail in dp scales monotonically with stabilizationPercent (0..18dp)
            val trailDp = 2.0 + 16.0 * stab.toDouble()
            val crossoverDpPerSec = 2.0 * PI * 9.0
            val beta = speedScale / (2.0 * PI * trailDp)
            val minCutoff = crossoverDpPerSec / (2.0 * PI * trailDp)

            val ad = onePoleAlpha(dtSec, 8.0)
            euroVx += ad * ((px - euroNibX) / dtSec - euroVx)
            euroVy += ad * ((py - euroNibY) / dtSec - euroVy)
            euroNibX = px
            euroNibY = py

            val cutoff = minCutoff + beta * hypot(euroVx, euroVy)
            val a = onePoleAlpha(dtSec, cutoff)
            euroX += a * (px - euroX)
            euroY += a * (py - euroY)

            filteredX = euroX.toFloat()
            filteredY = euroY.toFloat()
        }

        val stepDist = hypot(filteredX - last.x, filteredY - last.y)

        val vx = (filteredX - last.x) / dtMs.toFloat()
        val vy = (filteredY - last.y) / dtMs.toFloat()
        velocityX = velocityX * 0.40f + vx * 0.60f
        velocityY = velocityY * 0.40f + vy * 0.60f

        val speedDpPerMs = (hypot(velocityX, velocityY) * safeZoom) / safeDensity
        val targetWeight = computeNaturalWeight(rawPressure, speedDpPerMs, isStylus)

        // Clamp single-step capacitive pressure spikes to avoid ink blobs
        val deltaW = (targetWeight - smoothedWeight).coerceIn(-0.16f, 0.16f)
        smoothedWeight = (smoothedWeight + deltaW * 0.75f).coerceIn(0.24f, 1.32f)

        val next = StrokePoint(filteredX, filteredY, smoothedWeight, timestampMs = timestampMs)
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
     * Pure-Kotlin transient velocity lookahead fallback for OLED/LCD devices whose digitizer does not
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

    private fun onePoleAlpha(dtSec: Double, cutoffHz: Double): Double {
        val r = 2.0 * PI * cutoffHz * dtSec
        return r / (r + 1.0)
    }

    private fun normalizeStylusPressure(rawPressure: Float): Float {
        if (!rawPressure.isFinite() || rawPressure <= 0.02f) return 0.75f
        return rawPressure.coerceIn(0.24f, 1.32f)
    }

    private fun computeNaturalWeight(
        rawPressure: Float,
        speedDpPerMs: Float,
        isStylus: Boolean
    ): Float {
        return if (isStylus) {
            normalizeStylusPressure(rawPressure)
        } else {
            (1.08f - (speedDpPerMs * 0.22f)).coerceIn(0.64f, 1.10f)
        }
    }

    companion object {
        /**
         * Arc-length-invariant one-pole EMA (adapted from shardulvs/xnotes-android StrokeEngine, MIT).
         * Returns a smoothed copy when `lambdaWorld > 0`, or exact input when `lambdaWorld <= 0`.
         */
        fun emaByArc(points: List<StrokePoint>, lambdaWorld: Double): List<StrokePoint> {
            if (points.size <= 2 || lambdaWorld <= 0.0) return points
            val out = ArrayList<StrokePoint>(points.size)
            out.add(points[0])
            var prevOutX = points[0].x.toDouble()
            var prevOutY = points[0].y.toDouble()
            for (i in 1 until points.size - 1) {
                val prev = points[i - 1]
                val cur = points[i]
                val d = hypot((cur.x - prev.x).toDouble(), (cur.y - prev.y).toDouble())
                if (d > 1e-6) {
                    val decay = exp(-d / lambdaWorld)
                    val factor = lambdaWorld * (1.0 - decay) / d
                    prevOutX = decay * prevOutX + cur.x - decay * prev.x - (cur.x - prev.x) * factor
                    prevOutY = decay * prevOutY + cur.y - decay * prev.y - (cur.y - prev.y) * factor
                }
                out.add(cur.copy(x = prevOutX.toFloat(), y = prevOutY.toFloat()))
            }
            // Anchor exact final point so endpoints never drift
            out.add(points.last())
            return out
        }

        /**
         * Holds the pen's first/last few samples up to the settled interior pressure floor
         * (adapted from shardulvs/xnotes-android StrokeEngine.holdEndPressure, MIT), preventing
         * active capacitive styluses from pinching letter starts/ends into thin needles.
         */
        fun holdEndPressure(points: MutableList<StrokePoint>, holdCount: Int = 3) {
            val n = points.size
            val w = min(holdCount, (n - 1) / 2)
            if (w < 1) return
            val headFloor = points[w].pressure
            for (i in 0 until w) {
                if (points[i].pressure < headFloor) {
                    points[i] = points[i].copy(pressure = headFloor)
                }
            }
            val tailFloor = points[n - 1 - w].pressure
            for (i in n - w until n) {
                if (points[i].pressure < tailFloor) {
                    points[i] = points[i].copy(pressure = tailFloor)
                }
            }
        }
    }
}
