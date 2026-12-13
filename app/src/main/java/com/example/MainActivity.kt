package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LineWeight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DrawingTool
import com.example.model.PenConfig
import com.example.model.SelectionMode
import com.example.model.SyncBadgeState
import com.example.ui.canvas.InkCanvas
import com.example.ui.components.ApproveEmbedDialog
import com.example.ui.components.BrushConfigPopover
import com.example.ui.components.DeleteDrawingConfirmDialog
import com.example.ui.components.DiscardConfirmDialog
import com.example.ui.components.DraftRecoveryDialog
import com.example.ui.components.EraserConfigPopover
import com.example.ui.components.HighlighterConfigPopover
import com.example.ui.components.LayersPopover
import com.example.ui.components.LibraryAndSettingsSheet
import com.example.ui.components.PenConfigPopover
import com.example.ui.components.PerformanceHud
import com.example.ui.components.SyncConflictDialog
import com.example.ui.components.TemplatePopover
import com.example.ui.components.TopToolDock
import com.example.ui.components.VersionHistoryDialog
import com.example.ui.theme.InkNoteTheme
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val viewModel: InkNoteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }
        setContent {
            InkNoteApp(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.onHostWindowFocusGained()
        }
    }
}

@Composable
fun InkNoteApp(viewModel: InkNoteViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val savedDrawings by viewModel.savedDrawings.collectAsStateWithLifecycle()
    val trashedDrawings by viewModel.trashedDrawings.collectAsStateWithLifecycle()
    val syncthingScanResult by viewModel.syncthingScanResult.collectAsStateWithLifecycle()
    val versionHistory by viewModel.versionHistory.collectAsStateWithLifecycle()
    val externalViewport by viewModel.externalViewportTarget.collectAsStateWithLifecycle()
    val bigmeProbeReport by viewModel.bigmeProbeReport.collectAsStateWithLifecycle()

    // Remembered stable callbacks prevent AndroidView.update churn on recomposition
    val onCanvasSizeChanged = remember(viewModel) { { w: Float, h: Float -> viewModel.updateCanvasSize(w, h) } }
    val onStrokeCompleted = remember(viewModel) { { stroke: com.example.model.InkStroke -> viewModel.onStrokeCompleted(stroke) } }
    val onEraseStrokesAt = remember(viewModel) { { ids: List<String>, first: Boolean -> viewModel.onEraseStrokes(ids, first) } }
    val onPartialEraseCommitted = remember(viewModel) { { updated: List<com.example.model.InkStroke>, first: Boolean -> viewModel.onPartialEraseStrokes(updated, first) } }
    val onLassoEraseCommitted = remember(viewModel) { { updated: List<com.example.model.InkStroke> -> viewModel.onLassoEraseStrokes(updated) } }
    val onSelectionBoxCompleted = remember(viewModel) { { b: com.example.model.StrokeBounds, tap: Boolean -> viewModel.onSelectionBoxCompleted(b, tap) } }
    val onLassoSelectionCompleted = remember(viewModel) { { poly: List<com.example.model.StrokePoint>, tap: Boolean -> viewModel.onLassoSelectionCompleted(poly, tap) } }
    val onSelectionMoved = remember(viewModel) { { delta: androidx.compose.ui.geometry.Offset -> viewModel.onSelectionMoved(delta) } }
    val onImageSelected = remember(viewModel) { { id: String? -> viewModel.selectImage(id) } }
    val onSelectedImageMoved = remember(viewModel) { { delta: androidx.compose.ui.geometry.Offset -> viewModel.onSelectedImageMoved(delta) } }
    val onViewportChanged = remember(viewModel) { { z: Float, p: androidx.compose.ui.geometry.Offset -> viewModel.updateViewport(z, p) } }
    val onPalmRejected = remember(viewModel) { { viewModel.onPalmRejected() } }
    val onActiveLayerBlocked = remember(viewModel) { { viewModel.onActiveLayerBlocked() } }
    val onCanvasInteractStart = remember(viewModel) { { viewModel.dismissPopovers() } }
    val onStylusActivity = remember(viewModel) { { viewModel.recordStylusActivity() } }
    val onBigmeProbeUpdated = remember(viewModel) { { report: com.example.engine.BigmeProbeReport -> viewModel.updateBigmeProbeReport(report) } }
    val onHardwareRefreshFallbackNeeded = remember(viewModel) { { viewModel.triggerSoftwareFlashFallback() } }

    val isAnyOverlayOpen = uiState.isPenMenuOpen ||
        uiState.isHighlighterMenuOpen ||
        uiState.isBrushMenuOpen ||
        uiState.isEraserMenuOpen ||
        uiState.isTemplateMenuOpen ||
        uiState.isLayersMenuOpen ||
        uiState.isLibraryOpen ||
        uiState.isApproveSheetOpen ||
        uiState.isDiscardDialogOpen ||
        uiState.pendingRecoveryDraft != null ||
        uiState.pendingDeleteDrawing != null ||
        uiState.pendingSyncConflict != null ||
        uiState.isVersionHistoryOpen

    val context = LocalContext.current
    val density = LocalDensity.current.density
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(uiState.isFullscreen) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (uiState.isFullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val openLocalExportFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.setLocalExportFolderUri(uri)
        }
    }

    val openVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.setObsidianVaultUri(uri)
        }
    }

    val openSyncthingFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.setSyncthingFolderUri(uri)
        }
    }

    val openImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.handleIncomingIntent(
                Intent(Intent.ACTION_EDIT).apply { setData(uri) }
            )
        }
    }

    val importPageImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importImageToCurrentPage(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> {
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = event.actionLabel,
                        duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed && event.actionIntent != null) {
                        runCatching { context.startActivity(event.actionIntent) }
                    }
                }
                is UiEvent.LaunchIntent -> {
                    val launched = runCatching { context.startActivity(event.intent) }.isSuccess
                    if (!launched && event.intent.data?.scheme.equals("joplin", ignoreCase = true)) {
                        val fallback = context.packageManager.getLaunchIntentForPackage(
                            com.example.integration.JoplinLoopbackBridge.JOPLIN_PACKAGE
                        )
                        if (fallback != null) {
                            runCatching { context.startActivity(fallback) }
                        }
                    }
                }
                is UiEvent.FinishEditWithResult -> {
                    val activity = context as? Activity
                    if (activity != null) {
                        val resultIntent = Intent().apply {
                            setData(event.resultUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        activity.setResult(Activity.RESULT_OK, resultIntent)
                    }
                }
            }
        }
    }

    // Always-on Back guard prevents Bigme's native left-to-right edge "Go Back" gesture from
    // kicking the user out of the app mid-stroke (ignores Back within 1.8s of stylus activity
    // and requires a deliberate double-Back within 2s to exit).
    BackHandler(enabled = true) {
        when {
            uiState.pendingSyncConflict != null -> viewModel.dismissSyncConflict()
            uiState.isVersionHistoryOpen -> viewModel.closeVersionHistory()
            uiState.pendingDeleteDrawing != null -> viewModel.cancelDeleteSavedDrawing()
            uiState.isDiscardDialogOpen -> viewModel.closeDiscardDialog()
            uiState.isApproveSheetOpen -> viewModel.closeApproveSheet()
            uiState.isLibraryOpen -> viewModel.setLibraryOpen(false)
            isAnyOverlayOpen -> viewModel.dismissPopovers()
            uiState.isFullscreen -> viewModel.toggleFullscreen()
            viewModel.wasStylusRecentlyActive(1800L) -> {
                // Swallow accidental edge-back gesture triggered while writing with stylus
            }
            else -> {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    (context as? Activity)?.finish()
                } else {
                    lastBackPressMs = now
                    val msg = if (preferences.language == com.example.model.AppLanguage.ENGLISH) {
                        "Press Back again to exit"
                    } else {
                        "Pulsa Atrás otra vez para salir"
                    }
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                    }
                }
            }
        }
    }

    InkNoteTheme(
        eInkOptimized = preferences.eInkOptimized,
        themeMode = preferences.themeMode,
        monochromeMode = preferences.monochromeMode,
        language = preferences.language
    ) {
        val strings = LocalStrings.current
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                )
            },
            topBar = {
                if (!uiState.isFullscreen) {
                    TopToolDock(
                        activeTool = uiState.activeTool,
                        penConfig = preferences.penConfig,
                        activeTemplate = uiState.template,
                        toolbarSize = preferences.toolbarSize,
                        canUndo = uiState.canUndo,
                        canRedo = uiState.canRedo,
                        isPenMenuOpen = uiState.isPenMenuOpen,
                        isHighlighterMenuOpen = uiState.isHighlighterMenuOpen,
                        isBrushMenuOpen = uiState.isBrushMenuOpen,
                        isEraserMenuOpen = uiState.isEraserMenuOpen,
                        isTemplateMenuOpen = uiState.isTemplateMenuOpen,
                        onOpenLibrary = { viewModel.setLibraryOpen(true) },
                        onPenClick = { viewModel.onPenToolClick() },
                        onHighlighterClick = { viewModel.onHighlighterToolClick() },
                        onBrushClick = { viewModel.onBrushToolClick() },
                        onEraserClick = { viewModel.onEraserToolClick() },
                        onSelectTool = { viewModel.selectTool(it) },
                        onUndo = { viewModel.undo() },
                        onRedo = { viewModel.redo() },
                        onTemplateClick = { viewModel.toggleTemplateMenu() },
                        onImportImageClick = { importPageImageLauncher.launch(arrayOf("image/*")) },
                        onDiscardClick = { viewModel.openDiscardDialog() },
                        onApproveClick = {
                            if (viewModel.isJoplinBridgeActive) {
                                viewModel.approveJoplinBridgeSession(density)
                            } else {
                                viewModel.openApproveSheet()
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Compact Top Navigation, Zoom, Layers & Sync Strip (hidden in fullscreen)
                if (!uiState.isFullscreen) {
                    CompanionStatusBar(
                        viewModel = viewModel,
                        density = density,
                        currentPageIndex = uiState.currentPageIndex,
                        pageCount = uiState.pageCount,
                        layerCount = uiState.layers.size,
                        isLayersMenuOpen = uiState.isLayersMenuOpen,
                        syncBadgeState = if (uiState.hasUnsavedChanges) SyncBadgeState.UNSAVED else uiState.syncBadgeState,
                        eInkOptimized = preferences.eInkOptimized,
                        onPrevPage = { viewModel.goToPage(uiState.currentPageIndex - 1) },
                        onNextPage = { viewModel.goToPage(uiState.currentPageIndex + 1) },
                        onAddPage = { viewModel.addPage() },
                        onDeletePage = { viewModel.deleteCurrentPage() },
                        onToggleLayers = { viewModel.toggleLayersMenu() },
                        onSyncBadgeClick = { viewModel.openVersionHistory() },
                        onTriggerRefresh = { viewModel.triggerEInkRefresh() },
                        onToggleFullscreen = { viewModel.toggleFullscreen() }
                    )
                }

                // Canvas + Overlay Popovers
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val activePenTuning = preferences.penConfig.activePenTuning()
                    val activeBrushTuning = preferences.penConfig.activeBrushTuning()
                    val activeHighlighterTuning = preferences.penConfig.highlighterTuning()
                    InkCanvas(
                        strokes = uiState.strokes,
                        pageImages = uiState.pageImages,
                        layers = uiState.layers,
                        activeLayerId = uiState.activeLayerId,
                        selectedImageId = uiState.selectedImageId,
                        baseBitmap = uiState.baseBitmap,
                        template = uiState.template,
                        templateSpacing = uiState.templateSpacing,
                        templateColorArgb = uiState.templateColorArgb,
                        templateOpacity = uiState.templateOpacity,
                        pageWidthPx = uiState.pageWidthPx,
                        pageHeightPx = uiState.pageHeightPx,
                        activeTool = uiState.activeTool,
                        eraserMode = preferences.eraserMode,
                        touchInputMode = preferences.touchInputMode,
                        penStyle = preferences.penConfig.penStyle,
                        nibAngleDeg = preferences.penConfig.nibAngleDeg,
                        penColorArgb = preferences.penConfig.activeColorArgb,
                        penWidthDp = preferences.penConfig.activeWidthDp,
                        highlighterColorArgb = preferences.penConfig.highlighterColorArgb,
                        highlighterWidthDp = preferences.penConfig.highlighterWidthDp,
                        highlighterOpacity = preferences.penConfig.highlighterOpacity,
                        highlighterTip = preferences.penConfig.highlighterTip,
                        brushStyle = preferences.penConfig.brushStyle,
                        activeBrushPreset = preferences.penConfig.activeBrushPreset(),
                        brushColorArgb = preferences.penConfig.brushColorArgb,
                        brushWidthDp = preferences.penConfig.brushWidthDp,
                        brushOpacity = preferences.penConfig.brushOpacity,
                        pressureSensitivity = activePenTuning.usePressure,
                        penSmoothingPercent = activePenTuning.smoothingPercent,
                        penStabilizationPercent = activePenTuning.stabilizationPercent,
                        highlighterSmoothingPercent = activeHighlighterTuning.smoothingPercent,
                        highlighterStabilizationPercent = activeHighlighterTuning.stabilizationPercent,
                        brushSmoothingPercent = activeBrushTuning.smoothingPercent,
                        brushStabilizationPercent = activeBrushTuning.stabilizationPercent,
                        brushUsePressure = activeBrushTuning.usePressure,
                        showRawStrokeDiagnostic = preferences.showRawStrokeDiagnostic,
                        palmRejectionMode = preferences.palmRejectionMode,
                        selectionMode = uiState.selectionMode,
                        highContrastTheme = preferences.highContrastTheme,
                        selectedStrokeIds = uiState.selectedStrokeIds,
                        eInkFlashClear = uiState.eInkFlashClear,
                        inkEngineMode = preferences.inkEngineMode,
                        motionPredictionEnabled = preferences.motionPredictionEnabled,
                        isUiOverlayOpen = isAnyOverlayOpen,
                        hardwareRefreshRequestId = uiState.hardwareRefreshRequestId,
                        zoomScale = externalViewport.zoomScale,
                        panOffset = externalViewport.panOffset,
                        viewportCommandId = externalViewport.commandId,
                        performanceMonitor = viewModel.performanceMonitor,
                        onCanvasSizeChanged = onCanvasSizeChanged,
                        onStrokeCompleted = onStrokeCompleted,
                        onEraseStrokesAt = onEraseStrokesAt,
                        onPartialEraseCommitted = onPartialEraseCommitted,
                        onLassoEraseCommitted = onLassoEraseCommitted,
                        onSelectionBoxCompleted = onSelectionBoxCompleted,
                        onLassoSelectionCompleted = onLassoSelectionCompleted,
                        onSelectionMoved = onSelectionMoved,
                        onImageSelected = onImageSelected,
                        onSelectedImageMoved = onSelectedImageMoved,
                        onViewportChanged = onViewportChanged,
                        onPalmRejected = onPalmRejected,
                        onActiveLayerBlocked = onActiveLayerBlocked,
                        onCanvasInteractStart = onCanvasInteractStart,
                        onStylusActivity = onStylusActivity,
                        onBigmeProbeUpdated = onBigmeProbeUpdated,
                        onHardwareRefreshFallbackNeeded = onHardwareRefreshFallbackNeeded,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Exit Fullscreen compact button
                    if (uiState.isFullscreen) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.toggleFullscreen() }
                                .testTag("exit_fullscreen_button"),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                            tonalElevation = 0.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.FullscreenExit, contentDescription = strings.barExitFullscreen, modifier = Modifier.size(16.dp))
                                Text(strings.barExitFullscreen, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    if (preferences.showPerformanceHud) {
                        PerformanceHud(
                            monitor = viewModel.performanceMonitor,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = if (uiState.isFullscreen) 48.dp else 8.dp, end = 8.dp)
                        )
                    }

                    // Pen & Calligraphy Popover (compact floating panel)
                    if (uiState.isPenMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.TopStart
                        ) {
                            val penToolKey = PenConfig.penKey(preferences.penConfig.penStyle)
                            PenConfigPopover(
                                penConfig = preferences.penConfig,
                                pressureSensitivity = preferences.penConfig.activePenTuning().usePressure,
                                onSelectPenStyle = { viewModel.setPenStyle(it) },
                                onUpdateNibAngle = { viewModel.setNibAngleDeg(it) },
                                onSelectWidthSlot = { viewModel.selectWidthSlot(it) },
                                onUpdateWidthSlot = { idx, w -> viewModel.updateWidthSlot(idx, w) },
                                onSelectColorSlot = { viewModel.selectColorSlot(it) },
                                onUpdateColorSlot = { idx, argb -> viewModel.updateColorSlot(idx, argb) },
                                onResetPalette = { viewModel.resetPaletteDefaults() },
                                onTogglePressureSensitivity = { viewModel.setToolPressure(penToolKey, it) },
                                onUpdateSmoothing = { viewModel.setToolSmoothing(penToolKey, it) },
                                onUpdateStabilization = { viewModel.setToolStabilization(penToolKey, it) }
                            )
                        }
                    }

                    // Highlighter Popover
                    if (uiState.isHighlighterMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.TopStart
                        ) {
                            HighlighterConfigPopover(
                                penConfig = preferences.penConfig,
                                onSelectColor = { viewModel.setHighlighterColor(it) },
                                onUpdateWidth = { viewModel.setHighlighterWidth(it) },
                                onUpdateOpacity = { viewModel.setHighlighterOpacity(it) },
                                onSelectTip = { viewModel.setHighlighterTip(it) }
                            )
                        }
                    }

                    // 11-Brush Artistic Studio Popover
                    if (uiState.isBrushMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.TopStart
                        ) {
                            BrushConfigPopover(
                                penConfig = preferences.penConfig,
                                onSelectBrushPreset = { viewModel.selectBrushPreset(it) },
                                onUpdateActiveBrush = { viewModel.updateActiveBrushPreset(it) },
                                onDuplicatePreset = { viewModel.duplicateActiveBrushPreset() },
                                onDeleteCustomPreset = { viewModel.deleteCustomBrushPreset(it) },
                                onRestoreDefaults = { viewModel.restoreActiveBrushDefaults() },
                                onSelectColor = { viewModel.setBrushColor(it) },
                                onUpdateWidth = { viewModel.setBrushWidth(it) },
                                onUpdateOpacity = { viewModel.setBrushOpacity(it) }
                            )
                        }
                    }

                    // Eraser Mode Popover (Whole Stroke vs Partial)
                    if (uiState.isEraserMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.TopStart
                        ) {
                            EraserConfigPopover(
                                currentMode = preferences.eraserMode,
                                onSelectMode = {
                                    viewModel.setEraserMode(it)
                                    viewModel.dismissPopovers()
                                }
                            )
                        }
                    }

                    // Canvas Layers Popover (reorder, show/hide, lock/unlock, add/delete)
                    if (uiState.isLayersMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            LayersPopover(
                                layers = uiState.layers,
                                activeLayerId = uiState.activeLayerId,
                                onSelectLayer = { viewModel.selectLayer(it) },
                                onAddLayer = { viewModel.addLayer() },
                                onMoveLayerUp = { viewModel.moveLayerUp(it) },
                                onMoveLayerDown = { viewModel.moveLayerDown(it) },
                                onToggleVisibility = { viewModel.toggleLayerVisibility(it) },
                                onToggleLock = { viewModel.toggleLayerLock(it) },
                                onDeleteLayer = { viewModel.deleteLayer(it) }
                            )
                        }
                    }

                    // Template (Blanco / Rayas / Cuadros / Puntos) & Expandable Canvas Popover
                    if (uiState.isTemplateMenuOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            TemplatePopover(
                                currentTemplate = uiState.template,
                                currentSpacing = uiState.templateSpacing,
                                currentTemplateColorArgb = uiState.templateColorArgb,
                                currentTemplateOpacity = uiState.templateOpacity,
                                onSelectTemplate = { tpl, spacing ->
                                    viewModel.setTemplate(tpl, spacing)
                                },
                                onUpdateTemplateStyle = { color, op ->
                                    viewModel.setTemplateStyle(color, op)
                                },
                                onExpandHeight = { viewModel.expandCurrentPageHeight() },
                                onExpandWidth = { viewModel.expandCurrentPageWidth() }
                            )
                        }
                    }

                    // Floating Selector Mode or Full Vector Selection Action Bar
                    if (uiState.activeTool == DrawingTool.SELECTOR) {
                        if (uiState.selectedImageId != null) {
                            ImageSelectionActionBar(
                                onScaleDown = { viewModel.scaleSelectedImage(0.85f) },
                                onScaleUp = { viewModel.scaleSelectedImage(1.18f) },
                                onDelete = { viewModel.deleteSelectedImage() },
                                onClear = { viewModel.clearSelection() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .padding(bottom = 14.dp, start = 8.dp, end = 8.dp)
                            )
                        } else if (uiState.selectedStrokeIds.isNotEmpty()) {
                            SelectionActionBar(
                                selectedCount = uiState.selectedStrokeIds.size,
                                paletteColors = preferences.penConfig.paletteColorsArgb,
                                onScaleDown = { viewModel.scaleSelectedStrokes(0.85f) },
                                onScaleUp = { viewModel.scaleSelectedStrokes(1.18f) },
                                onRotateLeft = { viewModel.rotateSelectedStrokes(-15f) },
                                onRotateRight = { viewModel.rotateSelectedStrokes(15f) },
                                onRecolor = { viewModel.recolorSelectedStrokes(it) },
                                onWidthMinus = { viewModel.adjustSelectedStrokesWidth(-1f) },
                                onWidthPlus = { viewModel.adjustSelectedStrokesWidth(1f) },
                                onCopy = { viewModel.copySelectedStrokes() },
                                onDuplicate = { viewModel.duplicateSelectedStrokes() },
                                onDelete = { viewModel.deleteSelectedStrokes() },
                                onClear = { viewModel.clearSelection() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .padding(bottom = 14.dp, start = 8.dp, end = 8.dp)
                            )
                        } else {
                            SelectorModeBar(
                                currentMode = uiState.selectionMode,
                                hasCopiedStrokes = uiState.copiedStrokes.isNotEmpty(),
                                onSelectMode = { viewModel.setSelectionMode(it) },
                                onPaste = { viewModel.pasteCopiedStrokes() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
                            )
                        }
                    }
                }
            }
        }

        if (uiState.isDiscardDialogOpen) {
            DiscardConfirmDialog(
                isSavedDocument = uiState.isSavedDocument,
                hasUnsavedChanges = uiState.hasUnsavedChanges,
                hasCanvasContent = uiState.strokes.isNotEmpty() || uiState.pageImages.isNotEmpty(),
                onSaveChanges = { viewModel.saveFromDiscardDialog() },
                onClearCanvas = { viewModel.clearCurrentPageCanvas() },
                onDiscardChanges = { viewModel.discardChanges() },
                onDismiss = { viewModel.closeDiscardDialog() }
            )
        }

        uiState.pendingRecoveryDraft?.let { draft ->
            DraftRecoveryDialog(
                draft = draft,
                onRecover = { viewModel.recoverPendingDraft() },
                onDismissDraft = { viewModel.dismissPendingDraft() }
            )
        }

        uiState.pendingDeleteDrawing?.let { target ->
            DeleteDrawingConfirmDialog(
                drawingTitle = target.title,
                onConfirmDelete = { viewModel.confirmDeleteSavedDrawing() },
                onDismiss = { viewModel.cancelDeleteSavedDrawing() }
            )
        }

        uiState.pendingSyncConflict?.let { conflict ->
            SyncConflictDialog(
                conflict = conflict,
                onKeepBoth = { viewModel.resolveConflictKeepBoth() },
                onUseRemote = { viewModel.resolveConflictUseRemote() },
                onOverwriteRemote = { viewModel.resolveConflictOverwriteRemote() },
                onDismiss = { viewModel.dismissSyncConflict() }
            )
        }

        if (uiState.isVersionHistoryOpen) {
            VersionHistoryDialog(
                documentTitle = uiState.title,
                versions = versionHistory,
                onRestoreVersion = { viewModel.restoreVersion(it) },
                onDismiss = { viewModel.closeVersionHistory() }
            )
        }

        if (uiState.isApproveSheetOpen) {
            ApproveEmbedDialog(
                title = uiState.title,
                isExternalEditSession = uiState.isExternalEditSession,
                isSaving = uiState.isSaving,
                preferredCompanion = preferences.preferredCompanion,
                includeTemplateInExport = preferences.includeTemplateInExport,
                hasObsidianVaultLinked = preferences.obsidianVaultTreeUri != null,
                hasLocalExportFolderLinked = preferences.localExportFolderTreeUri != null,
                isAppInstalled = { pkg -> viewModel.exporter.isAppInstalled(pkg) },
                onTitleChanged = { viewModel.updateTitle(it) },
                onSelectCompanion = { viewModel.setPreferredCompanion(it) },
                onToggleIncludeTemplate = { viewModel.setIncludeTemplateInExport(it) },
                onPickObsidianVaultFolder = { openVaultLauncher.launch(null) },
                onPickLocalExportFolder = { openLocalExportFolderLauncher.launch(null) },
                onSaveToLocalFolder = { viewModel.saveToLocalFolder(density) },
                onCreateObsidianNote = {
                    viewModel.approveAndEmbed(
                        targetApp = com.example.model.CompanionApp.OBSIDIAN,
                        density = density,
                        shareDirectly = false,
                        createNewObsidianNote = true
                    )
                },
                onExportEditableSvg = { viewModel.exportEditableSvg(density) },
                onCopyEditDeepLink = { viewModel.copyEditDeepLinkToClipboard(context) },
                onSaveAndEmbed = { app, shareDirectly ->
                    viewModel.approveAndEmbed(
                        targetApp = app,
                        density = density,
                        shareDirectly = shareDirectly
                    )
                },
                onDismiss = { viewModel.closeApproveSheet() }
            )
        }

        if (uiState.isLibraryOpen) {
            LibraryAndSettingsSheet(
                preferences = preferences,
                savedDrawings = savedDrawings,
                trashedDrawings = trashedDrawings,
                syncthingScanResult = syncthingScanResult,
                bigmeProbeReport = bigmeProbeReport,
                onDismiss = { viewModel.setLibraryOpen(false) },
                onNewDrawing = { viewModel.startNewDrawing() },
                onOpenDrawing = { viewModel.openSavedDrawing(it) },
                onDeleteDrawing = { viewModel.requestDeleteSavedDrawing(it) },
                onRestoreTrashed = { viewModel.restoreTrashedDrawing(it) },
                onPermanentlyDeleteTrashed = { viewModel.permanentlyDeleteTrashedDrawing(it) },
                onOpenVersionHistory = { viewModel.openVersionHistory() },
                onPickExternalImage = { openImageLauncher.launch(arrayOf("image/*", "image/svg+xml")) },
                onPickObsidianVaultFolder = { openVaultLauncher.launch(null) },
                onClearObsidianVaultFolder = { viewModel.setObsidianVaultUri(null) },
                onPickSyncthingFolder = { openSyncthingFolderLauncher.launch(null) },
                onClearSyncthingFolder = { viewModel.setSyncthingFolderUri(null) },
                onScanSyncthingFolder = { viewModel.scanSyncthingFolder() },
                onOpenSyncedDocument = { viewModel.openSyncedDocument(it) },
                onImportConflictCopy = { viewModel.importConflictFileAsCopy(it) },
                onSetEInkOptimized = { viewModel.setEInkOptimized(it) },
                onSetThemeMode = { viewModel.setThemeMode(it) },
                onSetMonochromeMode = { viewModel.setMonochromeMode(it) },
                onSetToolbarSize = { viewModel.setToolbarSize(it) },
                onSetLanguage = { viewModel.setLanguage(it) },
                onTriggerEInkRefresh = { viewModel.triggerEInkRefresh() },
                onSetTouchInputMode = { viewModel.setTouchInputMode(it) },
                onSetPalmRejectionMode = { viewModel.setPalmRejectionMode(it) },
                onSetPressureSensitivity = { viewModel.setPressureSensitivity(it) },
                onSetInkEngineMode = { viewModel.setInkEngineMode(it) },
                onSetMotionPredictionEnabled = { viewModel.setMotionPredictionEnabled(it) },
                onSetShowPerformanceHud = { viewModel.setShowPerformanceHud(it) },
                onSetShowRawStrokeDiagnostic = { viewModel.setShowRawStrokeDiagnostic(it) },
                onCopyDiagnostics = { text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Inkopad Bigme Diagnostics", text))
                }
            )
        }
    }
}

@Composable
private fun CompanionStatusBar(
    viewModel: InkNoteViewModel,
    density: Float,
    currentPageIndex: Int,
    pageCount: Int,
    layerCount: Int,
    isLayersMenuOpen: Boolean,
    syncBadgeState: SyncBadgeState,
    eInkOptimized: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    onToggleLayers: () -> Unit,
    onSyncBadgeClick: () -> Unit,
    onTriggerRefresh: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderColor = MaterialTheme.colorScheme.outline

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PageNavigationBar(
                currentPageIndex = currentPageIndex,
                pageCount = pageCount,
                onPrevPage = onPrevPage,
                onNextPage = onNextPage,
                onAddPage = onAddPage,
                onDeletePage = onDeletePage
            )

            IsolatedViewportZoomBar(
                viewModel = viewModel,
                density = density
            )

            StatusPillChip(
                icon = Icons.Rounded.Layers,
                label = if (layerCount > 1) "${strings.layers} ($layerCount)" else strings.layers,
                active = isLayersMenuOpen,
                highContrast = eInkStyle.highContrast,
                testTag = "status_layers_chip",
                onClick = onToggleLayers
            )

            if (eInkOptimized) {
                StatusPillChip(
                    icon = Icons.Rounded.Refresh,
                    label = "E-Ink",
                    active = false,
                    highContrast = eInkStyle.highContrast,
                    testTag = "status_refresh_chip",
                    onClick = onTriggerRefresh
                )
            }

            StatusPillChip(
                icon = Icons.Rounded.Fullscreen,
                label = "Full",
                active = false,
                highContrast = eInkStyle.highContrast,
                testTag = "status_fullscreen_chip",
                onClick = onToggleFullscreen
            )

            StatusPillChip(
                icon = if (syncBadgeState == SyncBadgeState.SAVED_IN_SYNC_FOLDER) Icons.Rounded.Sync else Icons.Rounded.History,
                label = strings.syncBadgeLabel(syncBadgeState),
                active = syncBadgeState == SyncBadgeState.CONFLICT_DETECTED,
                highContrast = eInkStyle.highContrast,
                testTag = "status_sync_badge_chip",
                onClick = onSyncBadgeClick
            )
        }
        HorizontalDivider(
            thickness = if (eInkStyle.highContrast) 1.5.dp else 1.dp,
            color = borderColor
        )
    }
}

@Composable
private fun PageNavigationBar(
    currentPageIndex: Int,
    pageCount: Int,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    Surface(
        modifier = modifier
            .height(28.dp)
            .testTag("page_navigation_bar"),
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (eInkStyle.highContrast) 1.5.dp else 1.dp,
            color = MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            if (pageCount > 1) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(enabled = currentPageIndex > 0, onClick = onPrevPage)
                        .testTag("page_prev_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Página anterior",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (currentPageIndex > 0) 1f else 0.3f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = "${LocalStrings.current.pageShort} ${currentPageIndex + 1}/$pageCount",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .testTag("page_indicator_text")
            )

            if (pageCount > 1) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(enabled = currentPageIndex < pageCount - 1, onClick = onNextPage)
                        .testTag("page_next_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Página siguiente",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (currentPageIndex < pageCount - 1) 1f else 0.3f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onAddPage)
                    .testTag("page_add_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
                    contentDescription = "Agregar página",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }

            if (pageCount > 1) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(onClick = onDeletePage)
                        .testTag("page_delete_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Eliminar página actual",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectorModeBar(
    currentMode: SelectionMode,
    hasCopiedStrokes: Boolean,
    onSelectMode: (SelectionMode) -> Unit,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    Surface(
        modifier = modifier.testTag("selector_mode_bar"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (eInkStyle.highContrast) 2.dp else 1.dp,
            color = MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SelectionMode.entries.forEach { mode ->
                val icon = if (mode == SelectionMode.LASSO) {
                    Icons.Rounded.Gesture
                } else {
                    Icons.Rounded.CropSquare
                }
                StatusPillChip(
                    icon = icon,
                    label = LocalStrings.current.selectionModeLabel(mode),
                    active = currentMode == mode,
                    highContrast = eInkStyle.highContrast,
                    testTag = "selector_mode_${mode.name.lowercase()}",
                    onClick = { onSelectMode(mode) }
                )
            }
            if (hasCopiedStrokes) {
                StatusPillChip(
                    icon = Icons.Rounded.ContentPaste,
                    label = LocalStrings.current.paste,
                    active = false,
                    highContrast = eInkStyle.highContrast,
                    testTag = "selection_paste_button",
                    onClick = onPaste
                )
            }
        }
    }
}

@Composable
private fun IsolatedViewportZoomBar(
    viewModel: InkNoteViewModel,
    density: Float,
    modifier: Modifier = Modifier
) {
    val viewport by viewModel.viewportState.collectAsStateWithLifecycle()
    ViewportZoomBar(
        zoomScale = viewport.zoomScale,
        isTransformed = viewport.isTransformed,
        onZoomOut = { viewModel.zoomBy(0.8f) },
        onReset = { viewModel.resetViewport() },
        onFit = { viewModel.fitDrawingToScreen(density) },
        onZoomIn = { viewModel.zoomBy(1.25f) },
        modifier = modifier
    )
}

@Composable
private fun ViewportZoomBar(
    zoomScale: Float,
    isTransformed: Boolean,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    onFit: () -> Unit,
    onZoomIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val pct = (zoomScale * 100f).roundToInt()

    Surface(
        modifier = modifier
            .height(28.dp)
            .testTag("viewport_zoom_bar"),
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (eInkStyle.highContrast) 1.5.dp else 1.dp,
            color = MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onZoomOut)
                    .testTag("zoom_out_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Alejar", modifier = Modifier.size(15.dp))
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onReset)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("zoom_reset_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (isTransformed) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Restablecer 100%",
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onZoomIn)
                    .testTag("zoom_in_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Acercar", modifier = Modifier.size(15.dp))
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onFit)
                    .testTag("zoom_fit_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.FitScreen,
                    contentDescription = "Ajustar dibujo a pantalla",
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusPillChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    highContrast: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(7.dp)
    Surface(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (highContrast || active) 1.4.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    paletteColors: List<Long>,
    onScaleDown: () -> Unit,
    onScaleUp: () -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onRecolor: (Long) -> Unit,
    onWidthMinus: () -> Unit,
    onWidthPlus: () -> Unit,
    onCopy: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    var showColorRow by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showColorRow) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(if (eInkStyle.highContrast) 1.8.dp else 1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    (paletteColors + PenConfig.SPECTRUM_FAMILIES.map { it.barColorArgb }).distinct().take(8).forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable {
                                    onRecolor(argb)
                                    showColorRow = false
                                }
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.testTag("selection_action_bar"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (eInkStyle.highContrast) 2.dp else 1.dp,
                color = MaterialTheme.colorScheme.outline
            ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val strings = LocalStrings.current
                Text(
                    text = "$selectedCount sel.",
                    style = MaterialTheme.typography.labelMedium
                )
                StatusPillChip(Icons.Rounded.ZoomOut, if (strings.isEnglish) "S-" else "Esc-", false, eInkStyle.highContrast, "selection_scale_down", onScaleDown)
                StatusPillChip(Icons.Rounded.ZoomIn, if (strings.isEnglish) "S+" else "Esc+", false, eInkStyle.highContrast, "selection_scale_up", onScaleUp)
                StatusPillChip(Icons.AutoMirrored.Rounded.RotateLeft, "-15°", false, eInkStyle.highContrast, "selection_rotate_left", onRotateLeft)
                StatusPillChip(Icons.AutoMirrored.Rounded.RotateRight, "+15°", false, eInkStyle.highContrast, "selection_rotate_right", onRotateRight)
                StatusPillChip(Icons.Rounded.Palette, strings.colorLabel, showColorRow, eInkStyle.highContrast, "selection_color_button") {
                    showColorRow = !showColorRow
                }
                StatusPillChip(Icons.Rounded.LineWeight, if (strings.isEnglish) "W-" else "G-", false, eInkStyle.highContrast, "selection_width_minus", onWidthMinus)
                StatusPillChip(Icons.Rounded.LineWeight, if (strings.isEnglish) "W+" else "G+", false, eInkStyle.highContrast, "selection_width_plus", onWidthPlus)
                StatusPillChip(Icons.Rounded.ContentCopy, strings.copy, false, eInkStyle.highContrast, "selection_copy_button", onCopy)
                StatusPillChip(Icons.Rounded.CropFree, strings.duplicate, false, eInkStyle.highContrast, "selection_duplicate_button", onDuplicate)
                StatusPillChip(Icons.Rounded.Delete, strings.delete, false, eInkStyle.highContrast, "selection_delete_button", onDelete)
                StatusPillChip(Icons.Rounded.Close, strings.release, false, eInkStyle.highContrast, "selection_clear_button", onClear)
            }
        }
    }
}

@Composable
private fun ImageSelectionActionBar(
    onScaleDown: () -> Unit,
    onScaleUp: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    Surface(
        modifier = modifier.testTag("image_selection_action_bar"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (eInkStyle.highContrast) 2.dp else 1.dp,
            color = MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val strings = LocalStrings.current
            Text(
                text = strings.imageDragLabel,
                style = MaterialTheme.typography.labelMedium
            )
            StatusPillChip(Icons.Rounded.ZoomOut, if (strings.isEnglish) "S-" else "Esc-", false, eInkStyle.highContrast, "image_scale_down", onScaleDown)
            StatusPillChip(Icons.Rounded.ZoomIn, if (strings.isEnglish) "S+" else "Esc+", false, eInkStyle.highContrast, "image_scale_up", onScaleUp)
            StatusPillChip(Icons.Rounded.Delete, strings.delete, false, eInkStyle.highContrast, "image_delete_button", onDelete)
            StatusPillChip(Icons.Rounded.Close, strings.release, false, eInkStyle.highContrast, "image_clear_button", onClear)
        }
    }
}
