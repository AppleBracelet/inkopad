package com.example.engine

import com.example.model.InkStroke
import com.example.model.StrokeBounds
import com.example.model.StrokePoint
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-Kotlin vector geometry operations (zero Android dependencies, ready for Windows portability).
 * Handles partial stroke erasing, vector scaling/rotation/recoloring, accurate rect intersection,
 * and fit-to-content viewport calculations.
 */
object StrokeGeometry {

    /**
     * Erases ONLY the portion of [stroke] touched by a segment from `(ax, ay)` to `(bx, by)`
     * within [radiusWorld]. Returns:
     * - `null` if the stroke was NOT touched (zero allocation fast path).
     * - Empty list if the entire stroke was erased.
     * - 1 or more split [InkStroke] fragments preserving original style, color, pressure, and editability.
     */
    fun partialEraseStroke(
        stroke: InkStroke,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        radiusWorld: Float,
        density: Float
    ): List<InkStroke>? {
        val halfWidthPx = stroke.widthDp * density * 0.5f
        val effectiveRadius = radiusWorld + halfWidthPx
        val box = stroke.boundingBox()
        val segMinX = min(ax, bx) - effectiveRadius
        val segMaxX = max(ax, bx) + effectiveRadius
        val segMinY = min(ay, by) - effectiveRadius
        val segMaxY = max(ay, by) + effectiveRadius

        if (box.right < segMinX || box.left > segMaxX || box.bottom < segMinY || box.top > segMaxY) {
            return null
        }

        val pts = stroke.points
        if (pts.isEmpty()) return null
        if (pts.size == 1) {
            val d = pointToSegmentDistance(pts[0].x, pts[0].y, ax, ay, bx, by)
            return if (d <= effectiveRadius) emptyList() else null
        }

        // Subdivide long segments slightly so partial erase cuts cleanly even on fast straight lines
        val densePoints = densifyIfNeeded(pts, maxStep = max(4f, effectiveRadius * 0.45f))
        val keep = BooleanArray(densePoints.size) { true }
        var anyErased = false

        for (i in densePoints.indices) {
            val p = densePoints[i]
            val d = pointToSegmentDistance(p.x, p.y, ax, ay, bx, by)
            if (d <= effectiveRadius) {
                keep[i] = false
                anyErased = true
            }
        }

        if (!anyErased) return null

        val fragments = ArrayList<InkStroke>()
        var current = ArrayList<StrokePoint>()
        for (i in densePoints.indices) {
            if (keep[i]) {
                current.add(densePoints[i])
            } else if (current.isNotEmpty()) {
                if (current.size >= 2) {
                    fragments.add(
                        stroke.copy(
                            id = UUID.randomUUID().toString(),
                            points = current
                        )
                    )
                }
                current = ArrayList()
            }
        }
        if (current.size >= 2) {
            fragments.add(
                stroke.copy(
                    id = UUID.randomUUID().toString(),
                    points = current
                )
            )
        }
        return fragments
    }

    /**
     * Lasso Area Eraser with exact segment-polygon clipping:
     * clips every stroke segment precisely at the polygon boundary so NOTHING outside
     * the drawn lasso region is ever erased, even on long straight or fast strokes.
     * Returns `null` if no stroke was modified.
     */
    fun eraseStrokesInsidePolygon(
        strokes: List<InkStroke>,
        polygon: List<StrokePoint>
    ): List<InkStroke>? {
        if (polygon.size < 3 || strokes.isEmpty()) return null
        var polyMinX = Float.MAX_VALUE
        var polyMinY = Float.MAX_VALUE
        var polyMaxX = -Float.MAX_VALUE
        var polyMaxY = -Float.MAX_VALUE
        for (p in polygon) {
            if (p.x < polyMinX) polyMinX = p.x
            if (p.y < polyMinY) polyMinY = p.y
            if (p.x > polyMaxX) polyMaxX = p.x
            if (p.y > polyMaxY) polyMaxY = p.y
        }
        val polyBounds = StrokeBounds(polyMinX, polyMinY, polyMaxX, polyMaxY)

        var anyModified = false
        val result = ArrayList<InkStroke>(strokes.size)
        val polyCount = polygon.size
        val params = ArrayList<Float>(8)

        for (stroke in strokes) {
            if (!stroke.boundingBox().intersects(polyBounds)) {
                result.add(stroke)
                continue
            }
            val pts = stroke.points
            if (pts.isEmpty()) continue
            if (pts.size == 1) {
                if (isPointInPolygon(pts[0].x, pts[0].y, polygon)) {
                    anyModified = true
                } else {
                    result.add(stroke)
                }
                continue
            }

            var strokeTouched = false
            val strokeFragments = ArrayList<InkStroke>()
            var current = ArrayList<StrokePoint>()

            for (i in 1 until pts.size) {
                val a = pts[i - 1]
                val b = pts[i]

                // Fast check if this segment's bounding box doesn't even overlap polygon bounds
                val segMinX = min(a.x, b.x)
                val segMaxX = max(a.x, b.x)
                val segMinY = min(a.y, b.y)
                val segMaxY = max(a.y, b.y)
                if (segMaxX < polyMinX || segMinX > polyMaxX || segMaxY < polyMinY || segMinY > polyMaxY) {
                    appendClippedSegment(current, a, b)
                    continue
                }

                params.clear()
                params.add(0f)
                params.add(1f)
                var prevPoly = polygon[polyCount - 1]
                for (k in 0 until polyCount) {
                    val curPoly = polygon[k]
                    val t = segmentIntersectionParam(
                        a.x, a.y, b.x, b.y,
                        prevPoly.x, prevPoly.y, curPoly.x, curPoly.y
                    )
                    if (t != null) params.add(t)
                    prevPoly = curPoly
                }
                params.sort()

                for (pIdx in 0 until params.size - 1) {
                    val t0 = params[pIdx]
                    val t1 = params[pIdx + 1]
                    if (t1 - t0 < 1e-4f) continue
                    val tm = (t0 + t1) * 0.5f
                    val mx = a.x + (b.x - a.x) * tm
                    val my = a.y + (b.y - a.y) * tm
                    if (!isPointInPolygon(mx, my, polygon)) {
                        val pStart = lerpPoint(a, b, t0)
                        val pEnd = lerpPoint(a, b, t1)
                        appendClippedSegment(current, pStart, pEnd)
                    } else {
                        strokeTouched = true
                        if (current.size >= 2) {
                            strokeFragments.add(
                                stroke.copy(id = UUID.randomUUID().toString(), points = current)
                            )
                        }
                        current = ArrayList()
                    }
                }
            }

            if (!strokeTouched) {
                result.add(stroke)
            } else {
                anyModified = true
                if (current.size >= 2) {
                    strokeFragments.add(
                        stroke.copy(id = UUID.randomUUID().toString(), points = current)
                    )
                }
                result.addAll(strokeFragments)
            }
        }
        return if (anyModified) result else null
    }

    private fun lerpPoint(a: StrokePoint, b: StrokePoint, t: Float): StrokePoint {
        if (t <= 0f) return a
        if (t >= 1f) return b
        return StrokePoint(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            pressure = a.pressure + (b.pressure - a.pressure) * t
        )
    }

    private fun appendClippedSegment(target: MutableList<StrokePoint>, start: StrokePoint, end: StrokePoint) {
        val last = target.lastOrNull()
        if (last == null || hypot(start.x - last.x, start.y - last.y) > 0.15f) {
            target.add(start)
        }
        if (hypot(end.x - start.x, end.y - start.y) > 0.05f) {
            target.add(end)
        }
    }

    private fun segmentIntersectionParam(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float
    ): Float? {
        val rX = bx - ax
        val rY = by - ay
        val sX = dx - cx
        val sY = dy - cy
        val denom = rX * sY - rY * sX
        if (abs(denom) < 1e-6f) return null
        val qpx = cx - ax
        val qpy = cy - ay
        val t = (qpx * sY - qpy * sX) / denom
        val u = (qpx * rY - qpy * rX) / denom
        return if (t > 1e-4f && t < 1f - 1e-4f && u >= -1e-4f && u <= 1f + 1e-4f) t else null
    }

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
     * Scales selected vector strokes uniformly around their combined centroid,
     * preserving relative proportions and adjusting width proportionally.
     */
    fun scaleStrokesAroundCenter(strokes: List<InkStroke>, factor: Float): List<InkStroke> {
        if (strokes.isEmpty() || factor <= 0.05f) return strokes
        val bounds = combinedBounds(strokes) ?: return strokes
        val cx = bounds.centerX
        val cy = bounds.centerY
        return strokes.map { s ->
            s.copy(
                widthDp = (s.widthDp * factor).coerceIn(1f, 48f),
                points = s.points.map { p ->
                    StrokePoint(
                        x = cx + (p.x - cx) * factor,
                        y = cy + (p.y - cy) * factor,
                        pressure = p.pressure
                    )
                }
            )
        }
    }

    /**
     * Rotates selected vector strokes around their combined centroid by [degrees].
     */
    fun rotateStrokesAroundCenter(strokes: List<InkStroke>, degrees: Float): List<InkStroke> {
        if (strokes.isEmpty() || degrees == 0f) return strokes
        val bounds = combinedBounds(strokes) ?: return strokes
        val cx = bounds.centerX
        val cy = bounds.centerY
        val rad = degrees * (PI / 180.0)
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        return strokes.map { s ->
            s.copy(
                points = s.points.map { p ->
                    val dx = p.x - cx
                    val dy = p.y - cy
                    StrokePoint(
                        x = cx + dx * cosA - dy * sinA,
                        y = cy + dx * sinA + dy * cosA,
                        pressure = p.pressure
                    )
                }
            )
        }
    }

    /**
     * Checks actual stroke-point/segment intersection against [rect] (avoiding false positives
     * caused by curved stroke bounding boxes).
     */
    fun doesStrokeIntersectRect(stroke: InkStroke, rect: StrokeBounds): Boolean {
        if (!stroke.boundingBox().intersects(rect)) return false
        val pts = stroke.points
        if (pts.isEmpty()) return false
        for (p in pts) {
            if (rect.contains(p.x, p.y)) return true
        }
        // Check segment intersections with rectangle edges for long lines crossing through rect
        for (i in 1 until pts.size) {
            if (segmentIntersectsRect(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, rect)) {
                return true
            }
        }
        return false
    }

    fun combinedBounds(strokes: List<InkStroke>): StrokeBounds? {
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

    data class FitViewportResult(
        val zoomScale: Float,
        val panX: Float,
        val panY: Float
    )

    /**
     * Computes zoom and pan to center and fit all strokes (or the page if empty) inside the viewport.
     */
    fun computeFitViewport(
        strokes: List<InkStroke>,
        viewportWidth: Float,
        viewportHeight: Float,
        pageWidth: Float,
        pageHeight: Float,
        minZoom: Float,
        maxZoom: Float,
        marginPx: Float
    ): FitViewportResult {
        if (viewportWidth <= 0f || viewportHeight <= 0f) {
            return FitViewportResult(1f, 0f, 0f)
        }
        val content = combinedBounds(strokes) ?: StrokeBounds(
            0f,
            0f,
            pageWidth.coerceAtLeast(viewportWidth),
            pageHeight.coerceAtLeast(viewportHeight)
        )
        val availW = (viewportWidth - marginPx * 2f).coerceAtLeast(64f)
        val availH = (viewportHeight - marginPx * 2f).coerceAtLeast(64f)
        val contentW = content.width.coerceAtLeast(24f)
        val contentH = content.height.coerceAtLeast(24f)

        val zoom = min(availW / contentW, availH / contentH).coerceIn(minZoom, maxZoom)
        val panX = viewportWidth * 0.5f - content.centerX * zoom
        val panY = viewportHeight * 0.5f - content.centerY * zoom
        return FitViewportResult(zoom, panX, panY)
    }

    fun pointToSegmentDistance(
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
        if (lenSq < 1e-6f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    private fun densifyIfNeeded(pts: List<StrokePoint>, maxStep: Float): List<StrokePoint> {
        var needsSubdivision = false
        for (i in 1 until pts.size) {
            if (hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y) > maxStep) {
                needsSubdivision = true
                break
            }
        }
        if (!needsSubdivision) return pts
        val out = ArrayList<StrokePoint>(pts.size * 2)
        out.add(pts[0])
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val d = hypot(b.x - a.x, b.y - a.y)
            if (d > maxStep) {
                val steps = (d / maxStep).toInt().coerceIn(2, 32)
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    out.add(
                        StrokePoint(
                            x = a.x + (b.x - a.x) * t,
                            y = a.y + (b.y - a.y) * t,
                            pressure = a.pressure + (b.pressure - a.pressure) * t
                        )
                    )
                }
            } else {
                out.add(b)
            }
        }
        return out
    }

    private fun segmentIntersectsRect(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        r: StrokeBounds
    ): Boolean {
        // Liang-Barsky clipping test
        val dx = x2 - x1
        val dy = y2 - y1
        var t0 = 0f
        var t1 = 1f
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x1 - r.left, r.right - x1, y1 - r.top, r.bottom - y1)
        for (i in 0..3) {
            if (p[i] == 0f) {
                if (q[i] < 0f) return false
            } else {
                val t = q[i] / p[i]
                if (p[i] < 0f) {
                    if (t > t1) return false
                    if (t > t0) t0 = t
                } else {
                    if (t < t0) return false
                    if (t < t1) t1 = t
                }
            }
        }
        return t0 <= t1
    }
}
