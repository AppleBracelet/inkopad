package com.example.ui.canvas

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.BigmeProbeReport
import com.example.engine.InkPerformanceMonitor
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BuiltInBrushes
import com.example.model.CanvasLayer
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkEngineMode
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PalmRejectionMode
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.SelectionMode
import com.example.model.StrokeBounds
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import com.example.model.TouchInputMode

@Composable
fun InkCanvas(
    strokes: List<InkStroke>,
    pageImages: List<PageImage>,
    layers: List<CanvasLayer>,
    activeLayerId: String,
    selectedImageId: String?,
    baseBitmap: Bitmap?,
    template: PaperTemplate,
    templateSpacing: TemplateSpacing,
    templateColorArgb: Long,
    templateOpacity: Float,
    pageWidthPx: Float,
    pageHeightPx: Float,
    activeTool: DrawingTool,
    eraserMode: EraserMode,
    touchInputMode: TouchInputMode,
    penStyle: PenStyle,
    nibAngleDeg: Float,
    penColorArgb: Long,
    penWidthDp: Float,
    highlighterColorArgb: Long,
    highlighterWidthDp: Float,
    highlighterOpacity: Float,
    highlighterTip: HighlighterTip,
    brushStyle: ArtisticBrushStyle,
    activeBrushPreset: BrushDefinition = BuiltInBrushes.fromLegacyStyle(brushStyle),
    brushColorArgb: Long,
    brushWidthDp: Float,
    brushOpacity: Float,
    pressureSensitivity: Boolean,
    penSmoothingPercent: Int = 0,
    penStabilizationPercent: Int = 0,
    highlighterSmoothingPercent: Int = 10,
    highlighterStabilizationPercent: Int = 0,
    brushSmoothingPercent: Int = 15,
    brushStabilizationPercent: Int = 10,
    brushUsePressure: Boolean = pressureSensitivity,
    showRawStrokeDiagnostic: Boolean = false,
    palmRejectionMode: PalmRejectionMode,
    selectionMode: SelectionMode,
    highContrastTheme: Boolean,
    selectedStrokeIds: Set<String>,
    eInkFlashClear: Boolean,
    inkEngineMode: InkEngineMode,
    motionPredictionEnabled: Boolean,
    isUiOverlayOpen: Boolean,
    hardwareRefreshRequestId: Long,
    zoomScale: Float,
    panOffset: Offset,
    viewportCommandId: Long,
    performanceMonitor: InkPerformanceMonitor,
    onCanvasSizeChanged: (Float, Float) -> Unit,
    onStrokeCompleted: (InkStroke) -> Unit,
    onEraseStrokesAt: (List<String>, Boolean) -> Unit,
    onPartialEraseCommitted: (List<InkStroke>, Boolean) -> Unit,
    onLassoEraseCommitted: (List<InkStroke>) -> Unit,
    onSelectionBoxCompleted: (StrokeBounds, Boolean) -> Unit,
    onLassoSelectionCompleted: (List<StrokePoint>, Boolean) -> Unit,
    onSelectionMoved: (Offset) -> Unit,
    onImageSelected: (String?) -> Unit,
    onSelectedImageMoved: (Offset) -> Unit,
    onViewportChanged: (Float, Offset) -> Unit,
    onPalmRejected: () -> Unit,
    onActiveLayerBlocked: () -> Unit,
    onCanvasInteractStart: () -> Unit,
    onStylusActivity: () -> Unit = {},
    onBigmeProbeUpdated: (BigmeProbeReport) -> Unit,
    onHardwareRefreshFallbackNeeded: () -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag("drawing_canvas"),
        factory = { context ->
            InkSurfaceView(context).apply {
                attachPerformanceMonitor(performanceMonitor)
            }
        },
        update = { view ->
            view.attachPerformanceMonitor(performanceMonitor)
            view.onCanvasSizeChanged = onCanvasSizeChanged
            view.onStrokeCompleted = onStrokeCompleted
            view.onEraseStrokeHit = onEraseStrokesAt
            view.onPartialEraseCommitted = onPartialEraseCommitted
            view.onLassoEraseCommitted = onLassoEraseCommitted
            view.onSelectionBoxCompleted = onSelectionBoxCompleted
            view.onLassoSelectionCompleted = onLassoSelectionCompleted
            view.onSelectionMoved = onSelectionMoved
            view.onImageSelected = onImageSelected
            view.onSelectedImageMoved = onSelectedImageMoved
            view.onViewportChanged = onViewportChanged
            view.onPalmRejected = onPalmRejected
            view.onActiveLayerBlocked = onActiveLayerBlocked
            view.onCanvasInteractStart = onCanvasInteractStart
            view.onStylusActivity = onStylusActivity
            view.onBigmeProbeUpdated = onBigmeProbeUpdated
            view.onHardwareRefreshFallbackNeeded = onHardwareRefreshFallbackNeeded

            view.syncState(
                strokes = strokes,
                pageImages = pageImages,
                layers = layers,
                activeLayerId = activeLayerId,
                selectedImageId = selectedImageId,
                baseBitmap = baseBitmap,
                template = template,
                templateSpacing = templateSpacing,
                templateColorArgb = templateColorArgb,
                templateOpacity = templateOpacity,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                activeTool = activeTool,
                eraserMode = eraserMode,
                touchInputMode = touchInputMode,
                penStyle = penStyle,
                nibAngleDeg = nibAngleDeg,
                penColorArgb = penColorArgb,
                penWidthDp = penWidthDp,
                highlighterColorArgb = highlighterColorArgb,
                highlighterWidthDp = highlighterWidthDp,
                highlighterOpacity = highlighterOpacity,
                highlighterTip = highlighterTip,
                brushStyle = brushStyle,
                activeBrushPreset = activeBrushPreset,
                brushColorArgb = brushColorArgb,
                brushWidthDp = brushWidthDp,
                brushOpacity = brushOpacity,
                pressureSensitivity = pressureSensitivity,
                penSmoothingPercent = penSmoothingPercent,
                penStabilizationPercent = penStabilizationPercent,
                highlighterSmoothingPercent = highlighterSmoothingPercent,
                highlighterStabilizationPercent = highlighterStabilizationPercent,
                brushSmoothingPercent = brushSmoothingPercent,
                brushStabilizationPercent = brushStabilizationPercent,
                brushUsePressure = brushUsePressure,
                showRawStrokeDiagnostic = showRawStrokeDiagnostic,
                palmRejectionMode = palmRejectionMode,
                selectionMode = selectionMode,
                highContrastTheme = highContrastTheme,
                selectedStrokeIds = selectedStrokeIds,
                eInkFlashClear = eInkFlashClear,
                inkEngineMode = inkEngineMode,
                motionPredictionEnabled = motionPredictionEnabled,
                isUiOverlayOpen = isUiOverlayOpen,
                hardwareRefreshRequestId = hardwareRefreshRequestId,
                targetZoom = zoomScale,
                targetPan = panOffset,
                viewportCommandId = viewportCommandId
            )
        }
    )
}
