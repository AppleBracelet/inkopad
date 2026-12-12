package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.InkPerformanceMonitor
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings
import java.util.Locale

/**
 * Optional compact diagnostics overlay (isolated Composable so periodic updates
 * never recompose the canvas or top toolbar).
 */
@Composable
fun PerformanceHud(
    monitor: InkPerformanceMonitor,
    modifier: Modifier = Modifier
) {
    val snap by monitor.snapshot.collectAsStateWithLifecycle()
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current

    Surface(
        modifier = modifier.testTag("performance_hud"),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (eInkStyle.highContrast) 1f else 0.94f),
        border = BorderStroke(
            width = if (eInkStyle.highContrast) 1.6.dp else 1.dp,
            color = MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "${snap.backendName} · Pred: ${if (snap.predictionEnabled) "ON" else "OFF"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = String.format(
                    Locale.US,
                    if (strings.isEnglish) "Touch: %dµs (max %d) · SW Lat: %.1fms" else "Tacto: %dµs (max %d) · Lat. SW: %.1fms",
                    snap.touchProcessAvgUs,
                    snap.touchProcessMaxUs,
                    snap.softwareLatencyAvgMs
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (snap.bigmeDaemonPaintMs > 0f) {
                Text(
                    text = String.format(
                        Locale.US,
                        "Bigme ION kernel→paint: %.1fms",
                        snap.bigmeDaemonPaintMs
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = String.format(
                    Locale.US,
                    "Render: %.2fms (max %.1f) · %d FPS (drop %d)",
                    snap.renderAvgMs,
                    snap.renderMaxMs,
                    snap.fps,
                    snap.droppedFrames
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (strings.isEnglish) {
                    "RAM: ${snap.usedMemoryMb}/${snap.maxMemoryMb}MB · Strokes: ${snap.strokeCount} (${snap.pointCount} pts)"
                } else {
                    "RAM: ${snap.usedMemoryMb}/${snap.maxMemoryMb}MB · Trazos: ${snap.strokeCount} (${snap.pointCount} pts)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (strings.isEnglish) {
                    "Cache: ${snap.incrementalCommits} inc / ${snap.fullRebuilds} full · Save: ${snap.lastSaveDurationMs}ms"
                } else {
                    "Caché: ${snap.incrementalCommits} inc / ${snap.fullRebuilds} full · Guardar: ${snap.lastSaveDurationMs}ms"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (strings.isEnglish) "*SW Lat. excludes physical display refresh" else "*Lat. SW excluye refresco físico de pantalla",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
