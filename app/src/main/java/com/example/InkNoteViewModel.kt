package com.example

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.codec.InkopadDocument
import com.example.codec.PngVectorCodec
import com.example.data.DocumentVersionEntry
import com.example.data.DraftRecoveryInfo
import com.example.data.DrawingDatabase
import com.example.data.DrawingEntity
import com.example.data.DrawingRepository
import com.example.data.PreferencesRepository
import com.example.data.SyncedConflictEntry
import com.example.data.SyncedFileEntry
import com.example.data.SyncthingFolderManager
import com.example.data.SyncthingScanResult
import com.example.data.SyncthingWriteResult
import com.example.data.TrashedDrawing
import com.example.data.VersionHistoryManager
import com.example.engine.BigmeEpdBridge
import com.example.engine.BigmeProbeReport
import com.example.engine.InkPerformanceMonitor
import com.example.engine.StrokeGeometry
import com.example.integration.DrawingExporter
import com.example.integration.ExportOutcome
import com.example.integration.JoplinLoopbackBridge
import com.example.integration.ObsidianIntegrationHelper
import com.example.model.AppLanguage
import com.example.model.AppPreferencesState
import com.example.model.AppThemeMode
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BuiltInBrushes
import com.example.model.CanvasLayer
import com.example.model.CompanionApp
import com.example.model.DocumentPage
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkDocumentSnapshot
import com.example.model.InkEngineMode
import com.example.model.PenConfig
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PalmRejectionMode
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.SelectionMode
import com.example.model.StrokeBounds
import com.example.model.StrokePoint
import com.example.model.SyncBadgeState
import com.example.model.TemplateSpacing
import com.example.model.ToolbarSize
import com.example.model.TouchInputMode
import com.example.ui.canvas.InkStrokeRenderer
import com.example.ui.canvas.InkSurfaceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max

sealed class UiEvent {
    data class ShowMessage(
        val message: String,
        val actionLabel: String? = null,
        val actionIntent: Intent? = null
    ) : UiEvent()
    data class LaunchIntent(val intent: Intent) : UiEvent()
    data class FinishEditWithResult(val resultUri: Uri) : UiEvent()
}

data class ViewportState(
    val zoomScale: Float = 1f,
    val panOffset: Offset = Offset.Zero,
    val commandId: Long = 0L
) {
    val isTransformed: Boolean
        get() = kotlin.math.abs(zoomScale - 1f) > 0.02f ||
            kotlin.math.abs(panOffset.x) > 4f ||
            kotlin.math.abs(panOffset.y) > 4f
}

data class PendingSyncConflict(
    val existingUri: Uri,
    val existingFileName: String,
    val remoteDocument: InkopadDocument,
    val remoteHash: String,
    val localDocument: InkopadDocument
)

data class InkCanvasUiState(
    val drawingId: String = UUID.randomUUID().toString(),
    val title: String = defaultTitle(),
    val pages: List<DocumentPage> = listOf(DocumentPage()),
    val currentPageIndex: Int = 0,
    val undoStack: List<InkDocumentSnapshot> = emptyList(),
    val redoStack: List<InkDocumentSnapshot> = emptyList(),
    val activeTool: DrawingTool = DrawingTool.PEN,
    val selectionMode: SelectionMode = SelectionMode.LASSO,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedImageId: String? = null,
    val copiedStrokes: List<InkStroke> = emptyList(),
    val baseBitmap: Bitmap? = null,
    val externalSourceUri: Uri? = null,
    val externalFileName: String? = null,
    val isExternalEditSession: Boolean = false,
    val isSavedDocument: Boolean = false,
    val lastSavedPages: List<DocumentPage> = listOf(DocumentPage()),
    val lastSavedTitle: String = title,
    val canvasWidth: Float = 1200f,
    val canvasHeight: Float = 1600f,
    val hasUnsavedChanges: Boolean = false,
    val pendingRecoveryDraft: DraftRecoveryInfo? = null,
    val pendingDeleteDrawing: DrawingEntity? = null,
    val lastSyncedHash: String? = null,
    val syncedDocumentUri: Uri? = null,
    val syncBadgeState: SyncBadgeState = SyncBadgeState.UNSAVED,
    val pendingSyncConflict: PendingSyncConflict? = null,
    val isVersionHistoryOpen: Boolean = false,
    val isPenMenuOpen: Boolean = false,
    val isHighlighterMenuOpen: Boolean = false,
    val isBrushMenuOpen: Boolean = false,
    val isEraserMenuOpen: Boolean = false,
    val isTemplateMenuOpen: Boolean = false,
    val isLayersMenuOpen: Boolean = false,
    val isLibraryOpen: Boolean = false,
    val isApproveSheetOpen: Boolean = false,
    val isDiscardDialogOpen: Boolean = false,
    val isFullscreen: Boolean = false,
    val eInkFlashClear: Boolean = false,
    val hardwareRefreshRequestId: Long = 0L,
    val isSaving: Boolean = false,
    val lastExportOutcome: ExportOutcome? = null
) {
    val activePage: DocumentPage
        get() = pages.getOrElse(currentPageIndex) { pages.firstOrNull() ?: DocumentPage() }

    val strokes: List<InkStroke> get() = activePage.strokes
    val pageImages: List<PageImage> get() = activePage.images
    val layers: List<CanvasLayer> get() = activePage.resolvedLayers()
    val activeLayerId: String get() = activePage.activeLayer().id
    val template: PaperTemplate get() = activePage.template
    val templateSpacing: TemplateSpacing get() = activePage.templateSpacing
    val templateColorArgb: Long get() = activePage.templateColorArgb
    val templateOpacity: Float get() = activePage.templateOpacity
    val pageWidthPx: Float get() = activePage.pageWidthPx
    val pageHeightPx: Float get() = activePage.pageHeightPx
    val pageCount: Int get() = pages.size
    val totalStrokeCount: Int get() = pages.sumOf { it.strokes.size }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    companion object {
        fun defaultTitle(): String {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
            return "Nota_$stamp"
        }
    }
}

class InkNoteViewModel(application: Application) : AndroidViewModel(application) {

    private val database = DrawingDatabase.getInstance(application)
    private val drawingRepository = DrawingRepository(database.drawingDao())
    val preferencesRepository = PreferencesRepository(application)
    val exporter = DrawingExporter(application)
    val joplinBridge = JoplinLoopbackBridge(application) { incoming ->
        viewModelScope.launch {
            val doc = incoming.svgText?.let { com.example.codec.SvgDocumentCodec.decodeFromSvg(it) }
            val pngPayload = if (doc == null && incoming.pngBytes != null) {
                PngVectorCodec.extractPayload(incoming.pngBytes)
            } else null
            val pages = when {
                doc != null && doc.pages.isNotEmpty() -> doc.pages
                pngPayload != null && pngPayload.pages.isNotEmpty() -> pngPayload.pages
                pngPayload != null -> listOf(
                    DocumentPage(
                        strokes = pngPayload.strokes,
                        template = pngPayload.template,
                        templateSpacing = pngPayload.templateSpacing
                    )
                )
                else -> listOf(DocumentPage())
            }
            val resolvedTitle = doc?.title ?: pngPayload?.title ?: "Joplin_${incoming.session.docId}"
            val resolvedPageIndex = (doc?.currentPageIndex ?: 0).coerceIn(0, pages.lastIndex)
            autosaveJob?.cancel()
            storageManager.clearDraft()
            _uiState.update {
                InkCanvasUiState(
                    drawingId = incoming.session.docId,
                    title = resolvedTitle,
                    pages = pages,
                    currentPageIndex = resolvedPageIndex,
                    isExternalEditSession = true,
                    isSavedDocument = true,
                    lastSavedPages = pages,
                    lastSavedTitle = resolvedTitle,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
            _events.emit(UiEvent.ShowMessage("Editando diagrama de Joplin (${pages.sumOf { it.strokes.size }} trazos)"))
        }
    }
    private val storageManager = exporter.storageManager
    private val versionHistoryManager = VersionHistoryManager(application.filesDir)
    private val syncthingFolderManager = SyncthingFolderManager(application)
    val performanceMonitor = InkPerformanceMonitor()

    private val _preferences = MutableStateFlow(AppPreferencesState())
    val preferences: StateFlow<AppPreferencesState> = _preferences.asStateFlow()

    // Serializes DataStore writes and prevents stale/intermediate DataStore emissions from
    // overwriting in-memory `_preferences` mid-click (which previously caused multi-frame E-Ink menu flicker).
    private val prefWriteMutex = kotlinx.coroutines.sync.Mutex()
    private val inFlightPrefWrites = java.util.concurrent.atomic.AtomicInteger(0)
    private var initialPreferencesLoaded = false

    private fun persistPreference(block: suspend () -> Unit) {
        inFlightPrefWrites.incrementAndGet()
        viewModelScope.launch {
            try {
                prefWriteMutex.lock()
                try {
                    block()
                } finally {
                    prefWriteMutex.unlock()
                }
            } finally {
                inFlightPrefWrites.decrementAndGet()
            }
        }
    }

    private val _trashedDrawings = MutableStateFlow<List<TrashedDrawing>>(emptyList())
    val trashedDrawings: StateFlow<List<TrashedDrawing>> = _trashedDrawings.asStateFlow()

    private val _syncthingScanResult = MutableStateFlow<SyncthingScanResult?>(null)
    val syncthingScanResult: StateFlow<SyncthingScanResult?> = _syncthingScanResult.asStateFlow()

    private val _versionHistory = MutableStateFlow<List<DocumentVersionEntry>>(emptyList())
    val versionHistory: StateFlow<List<DocumentVersionEntry>> = _versionHistory.asStateFlow()

    private var initialSyncthingScanDone = false

    private var autosaveJob: Job? = null
    private var lastAutosavedFingerprint: Int = 0

    private val _viewportState = MutableStateFlow(ViewportState())
    val viewportState: StateFlow<ViewportState> = _viewportState.asStateFlow()

    private val _externalViewportTarget = MutableStateFlow(ViewportState())
    val externalViewportTarget: StateFlow<ViewportState> = _externalViewportTarget.asStateFlow()

    private val _bigmeProbeReport = MutableStateFlow(BigmeEpdBridge.probeStaticCapabilities())
    val bigmeProbeReport: StateFlow<BigmeProbeReport> = _bigmeProbeReport.asStateFlow()

    val savedDrawings: StateFlow<List<DrawingEntity>> = drawingRepository.drawings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _uiState = MutableStateFlow(InkCanvasUiState())
    val uiState: StateFlow<InkCanvasUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var appliedInitialTemplate = false

    init {
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                if (!initialPreferencesLoaded || inFlightPrefWrites.get() == 0) {
                    initialPreferencesLoaded = true
                    if (_preferences.value != prefs) {
                        _preferences.value = prefs
                    }
                }
                performanceMonitor.setEnabled(prefs.showPerformanceHud)
                if (!appliedInitialTemplate) {
                    appliedInitialTemplate = true
                    _uiState.update { state ->
                        if (state.totalStrokeCount == 0 && !state.isExternalEditSession) {
                            val updated = state.updateActivePage {
                                it.copy(
                                    template = prefs.defaultTemplate,
                                    templateSpacing = prefs.defaultSpacing
                                )
                            }
                            updated.copy(lastSavedPages = updated.pages)
                        } else state
                    }
                }
                if (!initialSyncthingScanDone && prefs.syncthingFolderTreeUri != null) {
                    initialSyncthingScanDone = true
                    scanSyncthingFolder()
                }
            }
        }

        // Check for crash-recovery autosave draft and load Trash list on startup (strictly off main thread)
        viewModelScope.launch {
            val draft = storageManager.loadPendingDraft()
            if (draft != null) {
                _uiState.update { state ->
                    if (state.totalStrokeCount == 0 && !state.isExternalEditSession && !state.hasUnsavedChanges) {
                        state.copy(pendingRecoveryDraft = draft)
                    } else state
                }
            }
            refreshTrashList()
        }

        // Debounced non-blocking background autosave (never blocks active handwriting)
        viewModelScope.launch {
            _uiState.collect { state ->
                if (!state.hasUnsavedChanges) return@collect
                val hasContent = state.pages.any { it.strokes.isNotEmpty() || it.images.isNotEmpty() }
                if (!hasContent) return@collect
                val fingerprint = state.pages.hashCode() * 31 + state.title.hashCode()
                if (fingerprint == lastAutosavedFingerprint) return@collect
                autosaveJob?.cancel()
                autosaveJob = viewModelScope.launch(Dispatchers.IO) {
                    delay(1400L)
                    val snapshot = _uiState.value
                    if (!snapshot.hasUnsavedChanges) return@launch
                    val doc = InkopadDocument(
                        documentId = snapshot.drawingId,
                        title = snapshot.title,
                        updatedAtMs = System.currentTimeMillis(),
                        canvasWidth = snapshot.canvasWidth,
                        canvasHeight = snapshot.canvasHeight,
                        currentPageIndex = snapshot.currentPageIndex,
                        pages = snapshot.pages
                    )
                    runCatching {
                        storageManager.saveDraftSync(
                            document = doc,
                            externalSourceUriString = snapshot.externalSourceUri?.toString(),
                            externalFileName = snapshot.externalFileName,
                            isExternalEditSession = snapshot.isExternalEditSession
                        )
                        lastAutosavedFingerprint = snapshot.pages.hashCode() * 31 + snapshot.title.hashCode()
                    }
                }
            }
        }
    }

    val isJoplinBridgeActive: Boolean
        get() = joplinBridge.activeSession != null

    fun onHostWindowFocusGained() {
        joplinBridge.tryConsumeClipboardSource()
    }

    fun approveJoplinBridgeSession(density: Float) {
        approveAndEmbed(
            targetApp = CompanionApp.JOPLIN,
            density = density,
            shareDirectly = false,
            copyToClipboard = false
        )
    }

    override fun onCleared() {
        super.onCleared()
        autosaveJob?.cancel()
        joplinBridge.stopNow()
        performanceMonitor.detach()
    }

    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val joplinSession = JoplinLoopbackBridge.parseIncomingIntent(intent)
        if (joplinSession != null) {
            if (joplinSession.action == "create") {
                startNewDrawing()
                _uiState.update {
                    it.copy(
                        drawingId = joplinSession.docId,
                        isExternalEditSession = true
                    )
                }
            }
            joplinBridge.startSession(joplinSession) { boundOk, err ->
                viewModelScope.launch {
                    val msg = if (boundOk) {
                        "Joplin conectado (127.0.0.1:${joplinSession.bridgePort}) · pulsa ✓ para enviar"
                    } else {
                        "Error al abrir puente 127.0.0.1:${joplinSession.bridgePort}: ${err ?: "desconocido"}"
                    }
                    _events.emit(UiEvent.ShowMessage(msg))
                }
            }
            if (joplinSession.action == "edit") {
                // 1) Try clipboard source first (cross-device / Desktop), 2) fall back to local
                // private editable copy saved in `filesDir/joplin_docs/<docId>.inkopad.svg`
                // (works around Joplin Mobile's "Unsupported encoding: buffer" bug on GET /resources/:id/file).
                viewModelScope.launch {
                    val fromClipNow = joplinBridge.tryConsumeClipboardSource()
                    if (!fromClipNow) {
                        delay(180)
                        val fromClipRetry = joplinBridge.tryConsumeClipboardSource()
                        if (!fromClipRetry) {
                            val fromLocal = withContext(Dispatchers.IO) {
                                joplinBridge.tryLoadLocalEditableCopy(joplinSession)
                            }
                            if (!fromLocal) {
                                delay(250)
                                joplinBridge.tryConsumeClipboardSource()
                            }
                        }
                    }
                }
            }
            return
        }
        val action = intent.action
        val uri: Uri? = when (action) {
            Intent.ACTION_EDIT, Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }

        if (uri != null) {
            val deepLinkReq = ObsidianIntegrationHelper.parseEditDeepLink(uri.toString())
            if (deepLinkReq != null) {
                openFromDeepLink(deepLinkReq.documentId, deepLinkReq.fileName)
                return
            }
            val isExternalEdit = action == Intent.ACTION_EDIT ||
                action == Intent.ACTION_VIEW ||
                action == Intent.ACTION_SEND
            loadFromExternalUri(uri, isEditAction = isExternalEdit)
        }
    }

    private fun openFromDeepLink(documentId: String?, fileName: String?) {
        viewModelScope.launch {
            // 1. Primary local open vector source (.inkopad.svg) by persistent documentId
            if (documentId != null) {
                val localDoc = storageManager.loadSourceDocument(documentId)
                if (localDoc != null) {
                    val pages = localDoc.pages.ifEmpty { listOf(DocumentPage()) }
                    val resolvedFileName = fileName ?: "${localDoc.title}.png"
                    autosaveJob?.cancel()
                    storageManager.clearDraft()
                    _uiState.update {
                        InkCanvasUiState(
                            drawingId = localDoc.documentId,
                            title = localDoc.title,
                            pages = pages,
                            currentPageIndex = localDoc.currentPageIndex.coerceIn(0, pages.lastIndex),
                            externalFileName = resolvedFileName,
                            isExternalEditSession = true,
                            isSavedDocument = true,
                            lastSavedPages = pages,
                            lastSavedTitle = localDoc.title,
                            syncBadgeState = SyncBadgeState.LOCAL_ONLY,
                            hasUnsavedChanges = false
                        )
                    }
                    resetViewport()
                    _events.emit(
                        UiEvent.ShowMessage("Abierto desde enlace de nota (${localDoc.totalStrokeCount} trazos editables)")
                    )
                    return@launch
                }

                // 2. Look up by persistent documentId in linked Syncthing folder
                val syncTreeStr = preferences.value.syncthingFolderTreeUri
                if (syncTreeStr != null) {
                    val scan = syncthingFolderManager.scanFolder(Uri.parse(syncTreeStr))
                    val match = scan.documents.firstOrNull { it.documentId == documentId }
                    if (match != null) {
                        val loaded = syncthingFolderManager.readDocumentWithHash(match.documentUri)
                        if (loaded != null) {
                            val (doc, hash) = loaded
                            val pages = doc.pages.ifEmpty { listOf(DocumentPage()) }
                            storageManager.saveSourceDocument(doc)
                            _uiState.update {
                                InkCanvasUiState(
                                    drawingId = doc.documentId,
                                    title = doc.title,
                                    pages = pages,
                                    currentPageIndex = doc.currentPageIndex.coerceIn(0, pages.lastIndex),
                                    externalFileName = fileName ?: "${doc.title}.png",
                                    isExternalEditSession = true,
                                    isSavedDocument = true,
                                    lastSavedPages = pages,
                                    lastSavedTitle = doc.title,
                                    lastSyncedHash = hash,
                                    syncedDocumentUri = match.documentUri,
                                    syncBadgeState = SyncBadgeState.SAVED_IN_SYNC_FOLDER,
                                    hasUnsavedChanges = false
                                )
                            }
                            resetViewport()
                            _events.emit(
                                UiEvent.ShowMessage("Abierto desde Syncthing por enlace (${doc.totalStrokeCount} trazos)")
                            )
                            return@launch
                        }
                    }
                }
            }

            // 3. Look up by exact filename in linked Obsidian Vault folder
            val vaultStr = preferences.value.obsidianVaultTreeUri
            if (vaultStr != null && !fileName.isNullOrBlank()) {
                val loaded = exporter.findAndLoadFromObsidianVault(Uri.parse(vaultStr), fileName)
                if (loaded != null) {
                    val payload = loaded.payload
                    val pages = when {
                        payload != null && payload.pages.isNotEmpty() -> payload.pages
                        payload != null -> listOf(
                            DocumentPage(
                                strokes = payload.strokes,
                                template = payload.template,
                                templateSpacing = payload.templateSpacing
                            )
                        )
                        else -> listOf(DocumentPage(template = PaperTemplate.BLANK))
                    }
                    val resolvedId = payload?.drawingId ?: documentId ?: UUID.randomUUID().toString()
                    _uiState.update {
                        InkCanvasUiState(
                            drawingId = resolvedId,
                            title = loaded.displayTitle,
                            pages = pages,
                            currentPageIndex = 0,
                            baseBitmap = loaded.baseBitmap,
                            externalSourceUri = loaded.sourceUri,
                            externalFileName = loaded.originalFileName ?: fileName,
                            isExternalEditSession = true,
                            isSavedDocument = true,
                            lastSavedPages = pages,
                            lastSavedTitle = loaded.displayTitle,
                            hasUnsavedChanges = false
                        )
                    }
                    resetViewport()
                    _events.emit(
                        UiEvent.ShowMessage("Abierto desde tu bóveda de Obsidian (${pages.sumOf { it.strokes.size }} trazos editables)")
                    )
                    return@launch
                }
            }

            _events.emit(
                UiEvent.ShowMessage("No se encontró ese diagrama aquí. Vincula tu carpeta de Obsidian o Syncthing en Ajustes.")
            )
        }
    }

    private fun loadFromExternalUri(uri: Uri, isEditAction: Boolean) {
        viewModelScope.launch {
            val loaded = exporter.loadExternalUri(uri)
            if (loaded == null) {
                _events.emit(UiEvent.ShowMessage("No se pudo abrir la imagen seleccionada"))
                return@launch
            }
            val existingRecord = drawingRepository.getByExternalUri(uri.toString())
            val payload = loaded.payload
            val drawingId = payload?.drawingId ?: existingRecord?.id ?: UUID.randomUUID().toString()
            val baseBmp = loaded.baseBitmap ?: existingRecord?.baseImagePath?.let { path ->
                withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                }
            }
            val loadedPages = when {
                payload != null && payload.pages.isNotEmpty() -> payload.pages
                payload != null -> listOf(
                    DocumentPage(
                        strokes = payload.strokes,
                        template = payload.template,
                        templateSpacing = payload.templateSpacing
                    )
                )
                else -> listOf(DocumentPage(template = PaperTemplate.BLANK))
            }

            _uiState.update {
                InkCanvasUiState(
                    drawingId = drawingId,
                    title = loaded.displayTitle,
                    pages = loadedPages,
                    currentPageIndex = 0,
                    baseBitmap = baseBmp,
                    externalSourceUri = uri,
                    externalFileName = loaded.originalFileName,
                    isExternalEditSession = isEditAction,
                    isSavedDocument = true,
                    lastSavedPages = loadedPages,
                    lastSavedTitle = loaded.displayTitle,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
            val notice = if (payload != null) {
                "Imagen cargada (${loadedPages.size} pág., ${loadedPages.sumOf { it.strokes.size }} trazos editables)"
            } else {
                "Imagen abierta para anotar y editar"
            }
            _events.emit(UiEvent.ShowMessage(notice))
        }
    }

    fun openSavedDrawing(entity: DrawingEntity) {
        viewModelScope.launch {
            // 1. Open primary vector source (.inkopad.svg) first when available
            val sourceDoc = storageManager.loadSourceDocument(entity.id)
            val baseBmp = entity.baseImagePath?.let { path ->
                withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                }
            }

            val loadedPages = if (sourceDoc != null && sourceDoc.pages.isNotEmpty()) {
                // Backward recovery: drawings saved by v1.5–v1.7 omitted `brushSnapshot` in .inkopad.svg
                // while still embedding it inside the companion PNG zTXt chunk. Restore it automatically
                // so previously saved artistic drawings immediately regain their exact opacity & texture.
                val needsBrushRecovery = sourceDoc.pages.any { page ->
                    page.strokes.any { it.brushStyle != null && it.brushSnapshot == null }
                }
                if (needsBrushRecovery) {
                    val pngFile = File(entity.filePath)
                    val pngPayload = if (pngFile.exists()) {
                        runCatching {
                            val bytes = withContext(Dispatchers.IO) { pngFile.readBytes() }
                            PngVectorCodec.extractPayload(bytes)
                        }.getOrNull()
                    } else null
                    val pngStrokesById = buildMap {
                        pngPayload?.pages?.forEach { p ->
                            p.strokes.forEach { s ->
                                if (s.brushSnapshot != null) put(s.id, s)
                            }
                        }
                        pngPayload?.strokes?.forEach { s ->
                            if (s.brushSnapshot != null) put(s.id, s)
                        }
                    }
                    if (pngStrokesById.isNotEmpty()) {
                        sourceDoc.pages.map { page ->
                            page.copy(
                                strokes = page.strokes.map { stroke ->
                                    if (stroke.brushSnapshot == null) {
                                        val recovered = pngStrokesById[stroke.id]
                                        if (recovered != null) {
                                            stroke.copy(
                                                brushSnapshot = recovered.brushSnapshot,
                                                brushEngineVersion = recovered.brushEngineVersion,
                                                smoothingPercent = recovered.smoothingPercent,
                                                points = if (recovered.points.size == stroke.points.size) {
                                                    recovered.points
                                                } else {
                                                    stroke.points
                                                }
                                            )
                                        } else stroke
                                    } else stroke
                                }
                            )
                        }
                    } else {
                        sourceDoc.pages
                    }
                } else {
                    sourceDoc.pages
                }
            } else {
                // 2. Seamless backward-compatible fallback to PNG zTXt chunk
                val file = File(entity.filePath)
                if (!file.exists()) {
                    _events.emit(UiEvent.ShowMessage("Archivo local no encontrado"))
                    return@launch
                }
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                val payload = PngVectorCodec.extractPayload(bytes)
                when {
                    payload != null && payload.pages.isNotEmpty() -> payload.pages
                    payload != null -> listOf(
                        DocumentPage(
                            strokes = payload.strokes,
                            template = payload.template,
                            templateSpacing = payload.templateSpacing
                        )
                    )
                    else -> listOf(
                        DocumentPage(
                            template = PaperTemplate.entries.firstOrNull { it.name == entity.templateName }
                                ?: PaperTemplate.LINED
                        )
                    )
                }
            }

            autosaveJob?.cancel()
            storageManager.clearDraft()
            _uiState.update {
                InkCanvasUiState(
                    drawingId = entity.id,
                    title = entity.title,
                    pages = loadedPages,
                    currentPageIndex = (sourceDoc?.currentPageIndex ?: 0).coerceIn(0, loadedPages.lastIndex),
                    baseBitmap = baseBmp,
                    externalSourceUri = entity.externalUriString?.let { Uri.parse(it) },
                    isExternalEditSession = entity.externalUriString != null,
                    isSavedDocument = true,
                    lastSavedPages = loadedPages,
                    lastSavedTitle = entity.title,
                    isLibraryOpen = false,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
        }
    }

    fun startNewDrawing() {
        val prefs = preferences.value
        val freshPages = listOf(
            DocumentPage(
                template = prefs.defaultTemplate,
                templateSpacing = prefs.defaultSpacing
            )
        )
        autosaveJob?.cancel()
        viewModelScope.launch { storageManager.clearDraft() }
        _uiState.value = InkCanvasUiState(
            pages = freshPages,
            isSavedDocument = false,
            lastSavedPages = freshPages,
            hasUnsavedChanges = false
        )
        resetViewport()
    }

    fun recoverPendingDraft() {
        val draft = _uiState.value.pendingRecoveryDraft ?: return
        val doc = draft.document
        val pages = doc.pages.ifEmpty { listOf(DocumentPage()) }
        _uiState.update {
            InkCanvasUiState(
                drawingId = doc.documentId,
                title = doc.title,
                pages = pages,
                currentPageIndex = doc.currentPageIndex.coerceIn(0, pages.lastIndex),
                externalSourceUri = draft.externalSourceUriString?.let { Uri.parse(it) },
                externalFileName = draft.externalFileName,
                isExternalEditSession = draft.isExternalEditSession,
                isSavedDocument = false,
                lastSavedPages = pages,
                lastSavedTitle = doc.title,
                hasUnsavedChanges = true,
                pendingRecoveryDraft = null
            )
        }
        resetViewport()
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("Borrador recuperado (${doc.totalStrokeCount} trazos editables)"))
        }
    }

    fun dismissPendingDraft() {
        autosaveJob?.cancel()
        _uiState.update { it.copy(pendingRecoveryDraft = null) }
        viewModelScope.launch {
            storageManager.clearDraft()
        }
    }

    fun updateCanvasSize(width: Float, height: Float) {
        if (width > 0f && height > 0f) {
            _uiState.update { it.copy(canvasWidth = width, canvasHeight = height) }
        }
    }

    // --- Page Management & Expandable Canvas ---

    fun addPage() {
        val prefs = preferences.value
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val current = state.activePage
            val newPage = DocumentPage(
                template = current.template,
                templateSpacing = current.templateSpacing,
                templateColorArgb = current.templateColorArgb,
                templateOpacity = current.templateOpacity
            )
            val updatedPages = state.pages + newPage
            state.copy(
                pages = updatedPages,
                currentPageIndex = updatedPages.lastIndex,
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
        resetViewport()
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("Página ${_uiState.value.pageCount} añadida"))
        }
    }

    fun goToPage(index: Int) {
        _uiState.update { state ->
            val target = index.coerceIn(0, state.pages.lastIndex)
            if (target == state.currentPageIndex) return@update state
            state.copy(
                currentPageIndex = target,
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false,
                isLayersMenuOpen = false
            )
        }
        resetViewport()
    }

    fun deleteCurrentPage() {
        _uiState.update { state ->
            if (state.pages.size <= 1) return@update state
            val snap = state.toSnapshot()
            val updated = state.pages.toMutableList().apply { removeAt(state.currentPageIndex) }
            val nextIdx = state.currentPageIndex.coerceAtMost(updated.lastIndex)
            state.copy(
                pages = updated,
                currentPageIndex = nextIdx,
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
        resetViewport()
    }

    fun expandCurrentPageHeight() {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val curW = max(state.activePage.pageWidthPx, state.canvasWidth)
            val curH = max(state.activePage.pageHeightPx, state.canvasHeight)
            val addH = (state.canvasHeight * 0.65f).coerceAtLeast(480f)
            state.updateActivePage {
                it.copy(pageWidthPx = curW, pageHeightPx = (curH + addH).coerceAtMost(9600f))
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("Lienzo expandido hacia abajo (desplaza para ver más espacio)"))
        }
    }

    fun expandCurrentPageWidth() {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val curW = max(state.activePage.pageWidthPx, state.canvasWidth)
            val curH = max(state.activePage.pageHeightPx, state.canvasHeight)
            val addW = (state.canvasWidth * 0.65f).coerceAtLeast(480f)
            state.updateActivePage {
                it.copy(pageWidthPx = (curW + addW).coerceAtMost(9600f), pageHeightPx = curH)
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("Lienzo expandido hacia la derecha"))
        }
    }

    // --- Tool Selection & Popovers ---

    fun onPenToolClick() {
        _uiState.update { state ->
            if (state.activeTool == DrawingTool.PEN) {
                state.copy(
                    isPenMenuOpen = !state.isPenMenuOpen,
                    isHighlighterMenuOpen = false,
                    isBrushMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            } else {
                state.copy(
                    activeTool = DrawingTool.PEN,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isBrushMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            }
        }
    }

    fun onHighlighterToolClick() {
        _uiState.update { state ->
            if (state.activeTool == DrawingTool.HIGHLIGHTER) {
                state.copy(
                    isHighlighterMenuOpen = !state.isHighlighterMenuOpen,
                    isPenMenuOpen = false,
                    isBrushMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            } else {
                state.copy(
                    activeTool = DrawingTool.HIGHLIGHTER,
                    isHighlighterMenuOpen = false,
                    isPenMenuOpen = false,
                    isBrushMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            }
        }
    }

    fun onBrushToolClick() {
        _uiState.update { state ->
            if (state.activeTool == DrawingTool.BRUSH) {
                state.copy(
                    isBrushMenuOpen = !state.isBrushMenuOpen,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            } else {
                state.copy(
                    activeTool = DrawingTool.BRUSH,
                    isBrushMenuOpen = false,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            }
        }
    }

    fun onEraserToolClick() {
        _uiState.update { state ->
            if (state.activeTool == DrawingTool.ERASER) {
                state.copy(
                    isEraserMenuOpen = !state.isEraserMenuOpen,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isBrushMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            } else {
                state.copy(
                    activeTool = DrawingTool.ERASER,
                    isEraserMenuOpen = false,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isBrushMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null
                )
            }
        }
    }

    fun selectTool(tool: DrawingTool) {
        _uiState.update { state ->
            state.copy(
                activeTool = tool,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false,
                isLayersMenuOpen = false,
                selectedStrokeIds = if (tool == DrawingTool.SELECTOR) state.selectedStrokeIds else emptySet(),
                selectedImageId = if (tool == DrawingTool.SELECTOR) state.selectedImageId else null
            )
        }
    }

    fun setSelectionMode(mode: SelectionMode) {
        _uiState.update { it.copy(selectionMode = mode) }
    }

    fun toggleFullscreen() {
        _uiState.update {
            it.copy(
                isFullscreen = !it.isFullscreen,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false,
                isLayersMenuOpen = false
            )
        }
    }

    // --- Viewport & Fit to Screen ---

    fun updateViewport(zoom: Float, pan: Offset) {
        val clamped = ViewportState(
            zoomScale = zoom.coerceIn(InkSurfaceView.MIN_ZOOM, InkSurfaceView.MAX_ZOOM),
            panOffset = pan
        )
        _viewportState.value = clamped
    }

    fun zoomBy(factor: Float) {
        val cur = _viewportState.value
        val canvasState = _uiState.value
        val oldZoom = cur.zoomScale
        val newZoom = (oldZoom * factor).coerceIn(InkSurfaceView.MIN_ZOOM, InkSurfaceView.MAX_ZOOM)
        val ratio = newZoom / oldZoom
        val cx = canvasState.canvasWidth * 0.5f
        val cy = canvasState.canvasHeight * 0.5f
        val newPanX = cx - (cx - cur.panOffset.x) * ratio
        val newPanY = cy - (cy - cur.panOffset.y) * ratio
        val nextId = _externalViewportTarget.value.commandId + 1L
        val target = ViewportState(
            zoomScale = newZoom,
            panOffset = Offset(newPanX, newPanY),
            commandId = nextId
        )
        _viewportState.value = target
        _externalViewportTarget.value = target
    }

    fun fitDrawingToScreen(density: Float) {
        val state = _uiState.value
        val fit = StrokeGeometry.computeFitViewport(
            strokes = state.strokes,
            viewportWidth = state.canvasWidth,
            viewportHeight = state.canvasHeight,
            pageWidth = state.pageWidthPx,
            pageHeight = state.pageHeightPx,
            minZoom = InkSurfaceView.MIN_ZOOM,
            maxZoom = InkSurfaceView.MAX_ZOOM,
            marginPx = 28f * density
        )
        val nextId = _externalViewportTarget.value.commandId + 1L
        val target = ViewportState(
            zoomScale = fit.zoomScale,
            panOffset = Offset(fit.panX, fit.panY),
            commandId = nextId
        )
        _viewportState.value = target
        _externalViewportTarget.value = target
    }

    fun resetViewport() {
        val nextId = _externalViewportTarget.value.commandId + 1L
        val target = ViewportState(zoomScale = 1f, panOffset = Offset.Zero, commandId = nextId)
        _viewportState.value = target
        _externalViewportTarget.value = target
    }

    fun dismissPopovers() {
        _uiState.update {
            if (it.isPenMenuOpen || it.isHighlighterMenuOpen || it.isBrushMenuOpen || it.isEraserMenuOpen || it.isTemplateMenuOpen || it.isLayersMenuOpen) {
                it.copy(
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isBrushMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    isLayersMenuOpen = false
                )
            } else it
        }
    }

    fun toggleTemplateMenu() {
        _uiState.update {
            it.copy(
                isTemplateMenuOpen = !it.isTemplateMenuOpen,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isLayersMenuOpen = false
            )
        }
    }

    // --- Canvas Layers (add, reorder, show/hide, lock/unlock, delete) ---

    fun toggleLayersMenu() {
        _uiState.update {
            it.copy(
                isLayersMenuOpen = !it.isLayersMenuOpen,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false
            )
        }
    }

    fun selectLayer(layerId: String) {
        _uiState.update { state ->
            state.updateActivePage { page ->
                if (page.resolvedLayers().any { it.id == layerId }) {
                    page.copy(activeLayerId = layerId)
                } else page
            }
        }
    }

    fun addLayer() {
        val isEn = preferences.value.language == AppLanguage.ENGLISH
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val curLayers = state.activePage.resolvedLayers()
            val prefix = if (isEn) "Layer" else "Capa"
            val newLayer = CanvasLayer(
                id = UUID.randomUUID().toString(),
                name = "$prefix ${curLayers.size + 1}",
                visible = true,
                locked = false
            )
            state.updateActivePage { page ->
                page.copy(
                    layers = curLayers + newLayer,
                    activeLayerId = newLayer.id
                )
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun toggleLayerVisibility(layerId: String) {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val curLayers = state.activePage.resolvedLayers()
            val updated = curLayers.map { l ->
                if (l.id == layerId) l.copy(visible = !l.visible) else l
            }
            state.updateActivePage { page -> page.copy(layers = updated) }.copy(
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun toggleLayerLock(layerId: String) {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val curLayers = state.activePage.resolvedLayers()
            val updated = curLayers.map { l ->
                if (l.id == layerId) l.copy(locked = !l.locked) else l
            }
            state.updateActivePage { page -> page.copy(layers = updated) }.copy(
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun moveLayerUp(layerId: String) {
        _uiState.update { state ->
            val curLayers = state.activePage.resolvedLayers().toMutableList()
            val idx = curLayers.indexOfFirst { it.id == layerId }
            if (idx < 0 || idx >= curLayers.lastIndex) return@update state
            val snap = state.toSnapshot()
            val item = curLayers.removeAt(idx)
            curLayers.add(idx + 1, item)
            state.updateActivePage { it.copy(layers = curLayers) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun moveLayerDown(layerId: String) {
        _uiState.update { state ->
            val curLayers = state.activePage.resolvedLayers().toMutableList()
            val idx = curLayers.indexOfFirst { it.id == layerId }
            if (idx <= 0) return@update state
            val snap = state.toSnapshot()
            val item = curLayers.removeAt(idx)
            curLayers.add(idx - 1, item)
            state.updateActivePage { it.copy(layers = curLayers) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun deleteLayer(layerId: String) {
        _uiState.update { state ->
            val curLayers = state.activePage.resolvedLayers()
            if (curLayers.size <= 1) return@update state
            val snap = state.toSnapshot()
            val remainingLayers = curLayers.filterNot { it.id == layerId }
            val nextActive = if (state.activeLayerId == layerId) remainingLayers.last().id else state.activeLayerId
            state.updateActivePage { page ->
                page.copy(
                    layers = remainingLayers,
                    activeLayerId = nextActive,
                    strokes = page.strokes.filterNot { page.resolveLayerId(it.layerId) == layerId },
                    images = page.images.filterNot { page.resolveLayerId(it.layerId) == layerId }
                )
            }.copy(
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun onActiveLayerBlocked() {
        val isEn = preferences.value.language == AppLanguage.ENGLISH
        viewModelScope.launch {
            _events.emit(
                UiEvent.ShowMessage(
                    if (isEn) "Active layer is locked or hidden" else "La capa activa está bloqueada u oculta"
                )
            )
        }
    }

    fun setTemplate(template: PaperTemplate, spacing: TemplateSpacing = _uiState.value.templateSpacing) {
        _uiState.update { state ->
            if (state.template == template && state.templateSpacing == spacing) return@update state
            val snap = state.toSnapshot()
            state.updateActivePage {
                it.copy(template = template, templateSpacing = spacing)
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
        viewModelScope.launch {
            preferencesRepository.setDefaultTemplate(template, spacing)
        }
    }

    fun setTemplateStyle(colorArgb: Long, opacity: Float) {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            state.updateActivePage {
                it.copy(
                    templateColorArgb = colorArgb,
                    templateOpacity = opacity.coerceIn(0.15f, 1f)
                )
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    // --- Stroke Creation, Erasing & Vector Selection Editing ---

    fun onStrokeCompleted(stroke: InkStroke) {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            state.updateActivePage {
                it.copy(strokes = it.strokes + stroke)
            }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun onEraseStrokes(idsToRemove: List<String>, isFirstHitInGesture: Boolean) {
        if (idsToRemove.isEmpty()) return
        val idSet = idsToRemove.toSet()
        _uiState.update { state ->
            if (state.strokes.none { it.id in idSet }) return@update state
            val newUndo = if (isFirstHitInGesture) {
                (state.undoStack + state.toSnapshot()).takeLast(50)
            } else {
                state.undoStack
            }
            state.updateActivePage {
                it.copy(strokes = it.strokes.filterNot { s -> s.id in idSet })
            }.copy(
                selectedStrokeIds = state.selectedStrokeIds - idSet,
                undoStack = newUndo,
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun onPartialEraseStrokes(updatedStrokes: List<InkStroke>, isFirstHitInGesture: Boolean) {
        _uiState.update { state ->
            val newUndo = if (isFirstHitInGesture) {
                (state.undoStack + state.toSnapshot()).takeLast(50)
            } else {
                state.undoStack
            }
            val validIds = updatedStrokes.map { it.id }.toSet()
            state.updateActivePage {
                it.copy(strokes = updatedStrokes)
            }.copy(
                selectedStrokeIds = state.selectedStrokeIds.intersect(validIds),
                undoStack = newUndo,
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun onLassoEraseStrokes(updatedStrokes: List<InkStroke>) {
        _uiState.update { state ->
            val snap = state.toSnapshot()
            val validIds = updatedStrokes.map { it.id }.toSet()
            state.updateActivePage {
                it.copy(strokes = updatedStrokes)
            }.copy(
                selectedStrokeIds = state.selectedStrokeIds.intersect(validIds),
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    // --- Page Image Import & Vector-Style Placement ---

    fun importImageToCurrentPage(uri: Uri) {
        val state = _uiState.value
        val vp = _viewportState.value
        val effPageW = max(state.pageWidthPx, state.canvasWidth).coerceAtLeast(600f)
        val effPageH = max(state.pageHeightPx, state.canvasHeight).coerceAtLeast(600f)
        val centerX = (((state.canvasWidth * 0.5f) - vp.panOffset.x) / vp.zoomScale)
            .coerceIn(effPageW * 0.15f, effPageW * 0.85f)
        val centerY = (((state.canvasHeight * 0.5f) - vp.panOffset.y) / vp.zoomScale)
            .coerceIn(effPageH * 0.15f, effPageH * 0.85f)
        val maxW = (effPageW * 0.65f).coerceAtLeast(240f)
        val maxH = (effPageH * 0.55f).coerceAtLeast(240f)

        viewModelScope.launch {
            val imported = exporter.importImageAsset(
                uri = uri,
                targetCenterX = centerX,
                targetCenterY = centerY,
                maxDisplayWidth = maxW,
                maxDisplayHeight = maxH
            )
            if (imported == null) {
                _events.emit(UiEvent.ShowMessage("No se pudo importar la imagen"))
                return@launch
            }
            _uiState.update { current ->
                val snap = current.toSnapshot()
                val tagged = imported.copy(layerId = current.activeLayerId)
                current.updateActivePage { page ->
                    page.copy(images = page.images + tagged)
                }.copy(
                    activeTool = DrawingTool.SELECTOR,
                    selectedStrokeIds = emptySet(),
                    selectedImageId = imported.id,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false,
                    undoStack = (current.undoStack + snap).takeLast(50),
                    redoStack = emptyList(),
                    hasUnsavedChanges = true
                )
            }
            _events.emit(UiEvent.ShowMessage("Imagen añadida: arrástrala o ajústala y pulsa Soltar"))
        }
    }

    fun selectImage(imageId: String?) {
        _uiState.update { state ->
            state.copy(
                selectedImageId = imageId,
                selectedStrokeIds = if (imageId != null) emptySet() else state.selectedStrokeIds
            )
        }
    }

    fun onSelectedImageMoved(delta: Offset) {
        _uiState.update { state ->
            val selId = state.selectedImageId ?: return@update state
            if (delta.x == 0f && delta.y == 0f) return@update state
            val snap = state.toSnapshot()
            val effW = max(state.pageWidthPx, state.canvasWidth)
            val effH = max(state.pageHeightPx, state.canvasHeight)
            val updated = state.pageImages.map { img ->
                if (img.id == selId) {
                    val moved = img.translated(delta.x, delta.y)
                    moved.copy(
                        x = moved.x.coerceIn(0f, (effW - moved.width).coerceAtLeast(0f)),
                        y = moved.y.coerceIn(0f, (effH - moved.height).coerceAtLeast(0f))
                    )
                } else img
            }
            state.updateActivePage { it.copy(images = updated) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun scaleSelectedImage(factor: Float) {
        _uiState.update { state ->
            val selId = state.selectedImageId ?: return@update state
            val snap = state.toSnapshot()
            val maxW = max(state.pageWidthPx, state.canvasWidth)
            val maxH = max(state.pageHeightPx, state.canvasHeight)
            val updated = state.pageImages.map { img ->
                if (img.id == selId) {
                    img.scaledAroundCenter(factor).let { s ->
                        val clampedW = s.width.coerceIn(60f, maxW)
                        val ratio = clampedW / s.width.coerceAtLeast(1f)
                        val clampedH = (s.height * ratio).coerceIn(60f, maxH)
                        s.copy(
                            width = clampedW,
                            height = clampedH,
                            x = s.x.coerceIn(0f, (maxW - clampedW).coerceAtLeast(0f)),
                            y = s.y.coerceIn(0f, (maxH - clampedH).coerceAtLeast(0f))
                        )
                    }
                } else img
            }
            state.updateActivePage { it.copy(images = updated) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun deleteSelectedImage() {
        _uiState.update { state ->
            val selId = state.selectedImageId ?: return@update state
            val snap = state.toSnapshot()
            state.updateActivePage { page ->
                page.copy(images = page.images.filterNot { it.id == selId })
            }.copy(
                selectedImageId = null,
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun onSelectionBoxCompleted(bounds: StrokeBounds, isTap: Boolean) {
        _uiState.update { state ->
            val editable = state.strokes.filter { state.activePage.isLayerEditable(it.layerId) }
            val matching = if (isTap) {
                editable.lastOrNull { StrokeGeometry.doesStrokeIntersectRect(it, bounds) }
                    ?.let { setOf(it.id) } ?: emptySet()
            } else {
                editable.filter { StrokeGeometry.doesStrokeIntersectRect(it, bounds) }
                    .map { it.id }
                    .toSet()
            }
            state.copy(selectedStrokeIds = matching)
        }
    }

    fun onLassoSelectionCompleted(polygon: List<StrokePoint>, isTap: Boolean) {
        _uiState.update { state ->
            val editable = state.strokes.filter { state.activePage.isLayerEditable(it.layerId) }
            val matching = if (isTap && polygon.isNotEmpty()) {
                val p = polygon.first()
                val tapBounds = StrokeBounds(p.x - 24f, p.y - 24f, p.x + 24f, p.y + 24f)
                editable.lastOrNull { StrokeGeometry.doesStrokeIntersectRect(it, tapBounds) }
                    ?.let { setOf(it.id) } ?: emptySet()
            } else {
                editable.filter { stroke ->
                    InkStrokeRenderer.isStrokeInsideLasso(stroke, polygon)
                }.map { it.id }.toSet()
            }
            state.copy(selectedStrokeIds = matching)
        }
    }

    fun onSelectionMoved(delta: Offset) {
        _uiState.update { state ->
            if (state.selectedStrokeIds.isEmpty() || (delta.x == 0f && delta.y == 0f)) {
                return@update state
            }
            val snap = state.toSnapshot()
            val updatedStrokes = state.strokes.map { stroke ->
                if (stroke.id in state.selectedStrokeIds) stroke.translated(delta.x, delta.y) else stroke
            }
            state.updateActivePage { it.copy(strokes = updatedStrokes) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun scaleSelectedStrokes(factor: Float) {
        transformSelectedStrokes { selected -> StrokeGeometry.scaleStrokesAroundCenter(selected, factor) }
    }

    fun rotateSelectedStrokes(degrees: Float) {
        transformSelectedStrokes { selected -> StrokeGeometry.rotateStrokesAroundCenter(selected, degrees) }
    }

    fun recolorSelectedStrokes(colorArgb: Long) {
        transformSelectedStrokes { selected ->
            selected.map {
                it.copy(
                    colorArgb = colorArgb,
                    brushSnapshot = it.brushSnapshot?.copy(colorArgb = colorArgb)
                )
            }
        }
    }

    fun adjustSelectedStrokesWidth(deltaDp: Float) {
        transformSelectedStrokes { selected ->
            selected.map {
                val nextW = (it.widthDp + deltaDp).coerceIn(1f, 52f)
                it.copy(
                    widthDp = nextW,
                    brushSnapshot = it.brushSnapshot?.copy(baseSizeDp = nextW)
                )
            }
        }
    }

    private fun transformSelectedStrokes(transform: (List<InkStroke>) -> List<InkStroke>) {
        _uiState.update { state ->
            if (state.selectedStrokeIds.isEmpty()) return@update state
            val selected = state.strokes.filter { it.id in state.selectedStrokeIds }
            if (selected.isEmpty()) return@update state
            val snap = state.toSnapshot()
            val transformedById = transform(selected).associateBy { it.id }
            val updated = state.strokes.map { transformedById[it.id] ?: it }
            state.updateActivePage { it.copy(strokes = updated) }.copy(
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun copySelectedStrokes() {
        val state = _uiState.value
        val selected = state.strokes.filter { it.id in state.selectedStrokeIds }
        if (selected.isEmpty()) return
        _uiState.update { it.copy(copiedStrokes = selected) }
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("${selected.size} trazos copiados (puedes pegar incluso en otra página)"))
        }
    }

    fun pasteCopiedStrokes() {
        _uiState.update { state ->
            if (state.copiedStrokes.isEmpty()) return@update state
            val snap = state.toSnapshot()
            val clones = state.copiedStrokes.map {
                it.copy(id = UUID.randomUUID().toString()).translated(24f, 24f)
            }
            state.updateActivePage { it.copy(strokes = it.strokes + clones) }.copy(
                activeTool = DrawingTool.SELECTOR,
                selectedStrokeIds = clones.map { it.id }.toSet(),
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun deleteSelectedStrokes() {
        _uiState.update { state ->
            if (state.selectedStrokeIds.isEmpty()) return@update state
            val snap = state.toSnapshot()
            state.updateActivePage {
                it.copy(strokes = it.strokes.filterNot { s -> s.id in state.selectedStrokeIds })
            }.copy(
                selectedStrokeIds = emptySet(),
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun duplicateSelectedStrokes() {
        _uiState.update { state ->
            val selected = state.strokes.filter { it.id in state.selectedStrokeIds }
            if (selected.isEmpty()) return@update state
            val snap = state.toSnapshot()
            val clones = selected.map {
                it.copy(id = UUID.randomUUID().toString()).translated(24f, 24f)
            }
            state.updateActivePage { it.copy(strokes = it.strokes + clones) }.copy(
                selectedStrokeIds = clones.map { it.id }.toSet(),
                undoStack = (state.undoStack + snap).takeLast(50),
                redoStack = emptyList(),
                hasUnsavedChanges = true
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedStrokeIds = emptySet(), selectedImageId = null) }
    }

    // --- Undo / Redo ---

    fun undo() {
        _uiState.update { state ->
            val prev = state.undoStack.lastOrNull() ?: return@update state
            val currentSnap = state.toSnapshot()
            state.copy(
                pages = prev.pages,
                currentPageIndex = prev.currentPageIndex.coerceIn(0, prev.pages.lastIndex),
                undoStack = state.undoStack.dropLast(1),
                redoStack = (state.redoStack + currentSnap).takeLast(50),
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                hasUnsavedChanges = true
            )
        }
    }

    fun redo() {
        _uiState.update { state ->
            val next = state.redoStack.lastOrNull() ?: return@update state
            val currentSnap = state.toSnapshot()
            state.copy(
                pages = next.pages,
                currentPageIndex = next.currentPageIndex.coerceIn(0, next.pages.lastIndex),
                undoStack = (state.undoStack + currentSnap).takeLast(50),
                redoStack = state.redoStack.dropLast(1),
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                hasUnsavedChanges = true
            )
        }
    }

    fun onPalmRejected() {
        performanceMonitor.recordPalmRejection()
    }

    fun updateBigmeProbeReport(report: BigmeProbeReport) {
        _bigmeProbeReport.value = report
    }

    fun triggerEInkRefresh() {
        _uiState.update { it.copy(hardwareRefreshRequestId = it.hardwareRefreshRequestId + 1L) }
    }

    fun triggerSoftwareFlashFallback() {
        viewModelScope.launch {
            _uiState.update { it.copy(eInkFlashClear = true) }
            delay(110)
            _uiState.update { it.copy(eInkFlashClear = false) }
        }
    }

    // --- Pen, Highlighter, Eraser & Settings Preferences ---

    fun setPenStyle(style: PenStyle) {
        _preferences.update { it.copy(penConfig = it.penConfig.copy(penStyle = style)) }
        persistPreference { preferencesRepository.setPenStyle(style) }
    }

    fun setNibAngleDeg(angleDeg: Float) {
        val clamped = angleDeg.coerceIn(15f, 75f)
        _preferences.update { it.copy(penConfig = it.penConfig.copy(nibAngleDeg = clamped)) }
        persistPreference { preferencesRepository.setNibAngleDeg(clamped) }
    }

    fun selectWidthSlot(index: Int) {
        val clamped = index.coerceIn(0, 2)
        _preferences.update { it.copy(penConfig = it.penConfig.copy(selectedWidthIndex = clamped)) }
        persistPreference { preferencesRepository.selectWidthIndex(clamped) }
    }

    fun updateWidthSlot(index: Int, widthDp: Float) {
        val clamped = widthDp.coerceIn(1f, 28f)
        _preferences.update { state ->
            val updated = state.penConfig.widthPresetsDp.toMutableList()
            if (index in updated.indices) updated[index] = clamped
            state.copy(penConfig = state.penConfig.copy(widthPresetsDp = updated))
        }
        persistPreference { preferencesRepository.updateWidthPreset(index, clamped) }
    }

    fun selectColorSlot(index: Int) {
        val clamped = index.coerceIn(0, 4)
        _preferences.update { it.copy(penConfig = it.penConfig.copy(selectedColorIndex = clamped)) }
        persistPreference { preferencesRepository.selectColorIndex(clamped) }
    }

    fun updateColorSlot(index: Int, argb: Long) {
        _preferences.update { state ->
            val updated = state.penConfig.paletteColorsArgb.toMutableList()
            if (index in updated.indices) updated[index] = argb
            state.copy(penConfig = state.penConfig.copy(paletteColorsArgb = updated))
        }
        persistPreference { preferencesRepository.updatePaletteColor(index, argb) }
    }

    fun resetPaletteDefaults() {
        _preferences.update {
            it.copy(penConfig = it.penConfig.copy(paletteColorsArgb = com.example.model.PenConfig.DEFAULT_PALETTE_ARGB))
        }
        persistPreference { preferencesRepository.resetPaletteToDefaults() }
    }

    fun setHighlighterWidth(widthDp: Float) {
        val clamped = widthDp.coerceIn(6f, 40f)
        _preferences.update { it.copy(penConfig = it.penConfig.copy(highlighterWidthDp = clamped)) }
        persistPreference { preferencesRepository.setHighlighterWidth(clamped) }
    }

    fun setHighlighterColor(argb: Long) {
        _preferences.update { it.copy(penConfig = it.penConfig.copy(highlighterColorArgb = argb)) }
        persistPreference { preferencesRepository.setHighlighterColor(argb) }
    }

    fun setHighlighterOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.15f, 0.70f)
        _preferences.update { it.copy(penConfig = it.penConfig.copy(highlighterOpacity = clamped)) }
        persistPreference { preferencesRepository.setHighlighterOpacity(clamped) }
    }

    fun setHighlighterTip(tip: HighlighterTip) {
        _preferences.update { it.copy(penConfig = it.penConfig.copy(highlighterTip = tip)) }
        persistPreference { preferencesRepository.setHighlighterTip(tip) }
    }

    fun setBrushStyle(style: ArtisticBrushStyle) {
        val targetId = BuiltInBrushes.fromLegacyStyle(style).id
        selectBrushPreset(targetId)
    }

    fun selectBrushPreset(presetId: String) {
        val current = _preferences.value.penConfig
        val preset = current.brushPresets.firstOrNull { it.id == presetId } ?: return
        val legacyStyle = preset.kind.toLegacyArtisticStyle() ?: current.brushStyle
        _preferences.update {
            it.copy(
                penConfig = it.penConfig.copy(
                    activeBrushPresetId = preset.id,
                    brushStyle = legacyStyle,
                    brushWidthDp = preset.baseSizeDp,
                    brushColorArgb = preset.colorArgb,
                    brushOpacity = preset.opacity
                )
            )
        }
        persistPreference {
            preferencesRepository.selectBrushPresetAtomic(
                presetId = preset.id,
                legacyStyle = legacyStyle,
                widthDp = preset.baseSizeDp,
                colorArgb = preset.colorArgb,
                opacity = preset.opacity
            )
        }
    }

    fun updateActiveBrushPreset(transform: (BrushDefinition) -> BrushDefinition) {
        val current = _preferences.value.penConfig
        val active = current.activeBrushPreset()
        val updatedPreset = transform(active)
        val updatedList = current.brushPresets.map { if (it.id == active.id) updatedPreset else it }
        _preferences.update {
            it.copy(
                penConfig = it.penConfig.copy(
                    brushPresets = updatedList,
                    brushWidthDp = updatedPreset.baseSizeDp,
                    brushColorArgb = updatedPreset.colorArgb,
                    brushOpacity = updatedPreset.opacity
                )
            )
        }
        persistPreference {
            preferencesRepository.saveActiveBrushStateAtomic(
                presets = updatedList,
                widthDp = updatedPreset.baseSizeDp,
                colorArgb = updatedPreset.colorArgb,
                opacity = updatedPreset.opacity
            )
        }
    }

    fun duplicateActiveBrushPreset() {
        val current = _preferences.value.penConfig
        val active = current.activeBrushPreset()
        val copy = active.copy(
            id = "custom_${java.util.UUID.randomUUID().toString().take(8)}",
            name = "${active.name} ★",
            isBuiltIn = false
        )
        val updatedList = current.brushPresets + copy
        _preferences.update {
            it.copy(
                penConfig = it.penConfig.copy(
                    brushPresets = updatedList,
                    activeBrushPresetId = copy.id
                )
            )
        }
        persistPreference {
            preferencesRepository.saveBrushPresetsAndActiveIdAtomic(updatedList, copy.id)
        }
    }

    fun deleteCustomBrushPreset(presetId: String) {
        val current = _preferences.value.penConfig
        val target = current.brushPresets.firstOrNull { it.id == presetId } ?: return
        if (target.isBuiltIn) return
        val updatedList = current.brushPresets.filterNot { it.id == presetId }
        val nextActive = if (current.activeBrushPresetId == presetId) {
            BuiltInBrushes.forKind(target.kind).id
        } else {
            current.activeBrushPresetId
        }
        _preferences.update {
            it.copy(
                penConfig = it.penConfig.copy(
                    brushPresets = updatedList,
                    activeBrushPresetId = nextActive
                )
            )
        }
        persistPreference {
            preferencesRepository.saveBrushPresetsAndActiveIdAtomic(updatedList, nextActive)
        }
    }

    fun restoreActiveBrushDefaults() {
        val current = _preferences.value.penConfig
        val active = current.activeBrushPreset()
        val factory = BuiltInBrushes.forKind(active.kind)
        val restored = factory.copy(
            id = active.id,
            name = if (active.isBuiltIn) factory.name else active.name,
            isBuiltIn = active.isBuiltIn
        )
        updateActiveBrushPreset { restored }
    }

    fun setBrushWidth(widthDp: Float) {
        val clamped = widthDp.coerceIn(1.5f, 52f)
        updateActiveBrushPreset { it.copy(baseSizeDp = clamped) }
    }

    fun setBrushColor(argb: Long) {
        updateActiveBrushPreset { it.copy(colorArgb = argb) }
    }

    fun setBrushOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.10f, 1.0f)
        updateActiveBrushPreset { it.copy(opacity = clamped) }
    }

    fun setMonochromeMode(enabled: Boolean) {
        _preferences.update { it.copy(monochromeMode = enabled) }
        persistPreference { preferencesRepository.setMonochromeMode(enabled) }
    }

    fun setToolbarSize(size: ToolbarSize) {
        _preferences.update { it.copy(toolbarSize = size) }
        persistPreference { preferencesRepository.setToolbarSize(size) }
    }

    fun setLanguage(language: AppLanguage) {
        _preferences.update { it.copy(language = language) }
        persistPreference { preferencesRepository.setLanguage(language) }
    }

    fun exportEditableSvg(density: Float) {
        val state = _uiState.value
        val prefs = preferences.value
        viewModelScope.launch {
            val doc = InkopadDocument(
                documentId = state.drawingId,
                title = state.title,
                updatedAtMs = System.currentTimeMillis(),
                canvasWidth = max(state.pageWidthPx, state.canvasWidth),
                canvasHeight = max(state.pageHeightPx, state.canvasHeight),
                currentPageIndex = state.currentPageIndex,
                pages = state.pages
            )
            storageManager.saveSourceDocument(doc, prefs.includeTemplateInExport, density)
            val shareIntent = exporter.exportEditableSvgShareIntent(doc, prefs.includeTemplateInExport, density)
            _uiState.update { it.copy(isApproveSheetOpen = false) }
            _events.emit(UiEvent.LaunchIntent(shareIntent))
        }
    }

    fun copyEditDeepLinkToClipboard(context: android.content.Context) {
        val state = _uiState.value
        val safeName = state.externalFileName ?: "${state.title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "Inkopad" }}.png"
        val link = ObsidianIntegrationHelper.buildEditDeepLink(state.drawingId, safeName)
        val markdown = "[✏️ Editar en Inkopad]($link)"
        runCatching {
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Enlace Inkopad", markdown))
        }
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("Enlace de edición copiado (pégalo en Joplin, UpNote u Obsidian)"))
        }
    }

    fun setEraserMode(mode: EraserMode) {
        _preferences.update { it.copy(eraserMode = mode) }
        persistPreference { preferencesRepository.setEraserMode(mode) }
    }

    fun setTouchInputMode(mode: TouchInputMode) {
        _preferences.update { it.copy(touchInputMode = mode) }
        persistPreference { preferencesRepository.setTouchInputMode(mode) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        _preferences.update {
            it.copy(themeMode = mode, highContrastTheme = mode == AppThemeMode.EINK_HIGH_CONTRAST)
        }
        persistPreference { preferencesRepository.setThemeMode(mode) }
    }

    fun setEInkOptimized(enabled: Boolean) {
        _preferences.update { it.copy(eInkOptimized = enabled) }
        persistPreference { preferencesRepository.setEInkOptimized(enabled) }
    }

    fun setHighContrastTheme(enabled: Boolean) {
        setThemeMode(if (enabled) AppThemeMode.EINK_HIGH_CONTRAST else AppThemeMode.LIGHT)
    }

    fun setPalmRejectionMode(mode: PalmRejectionMode) {
        _preferences.update { it.copy(palmRejectionMode = mode) }
        persistPreference { preferencesRepository.setPalmRejectionMode(mode) }
    }

    fun setPreferredCompanion(app: CompanionApp) {
        _preferences.update { it.copy(preferredCompanion = app) }
        persistPreference { preferencesRepository.setPreferredCompanion(app) }
    }

    fun setObsidianVaultUri(uri: Uri?) {
        _preferences.update { it.copy(obsidianVaultTreeUri = uri?.toString()) }
        persistPreference { preferencesRepository.setObsidianVaultTreeUri(uri?.toString()) }
    }

    fun setSyncthingFolderUri(uri: Uri?) {
        if (uri != null && SyncthingFolderManager.isUnsafeNoteAppInternalUri(uri.toString())) {
            viewModelScope.launch {
                _events.emit(
                    UiEvent.ShowMessage("No selecciones carpetas internas de Joplin/UpNote; elige una carpeta dedicada de Syncthing.")
                )
            }
            return
        }
        _preferences.update { it.copy(syncthingFolderTreeUri = uri?.toString()) }
        viewModelScope.launch {
            preferencesRepository.setSyncthingFolderTreeUri(uri?.toString())
            if (uri != null) {
                scanSyncthingFolder()
                _events.emit(UiEvent.ShowMessage("Carpeta Syncthing vinculada (solo archivos portátiles .inkopad.svg)"))
            } else {
                _syncthingScanResult.value = null
            }
        }
    }

    fun scanSyncthingFolder() {
        val treeStr = preferences.value.syncthingFolderTreeUri ?: return
        val treeUri = Uri.parse(treeStr)
        viewModelScope.launch {
            val result = syncthingFolderManager.scanFolder(treeUri)
            _syncthingScanResult.value = result
            val current = _uiState.value
            val matching = result.documents.firstOrNull { it.documentId == current.drawingId }
            if (matching != null &&
                current.lastSyncedHash != null &&
                matching.contentHash != current.lastSyncedHash
            ) {
                _uiState.update { it.copy(syncBadgeState = SyncBadgeState.CONFLICT_DETECTED) }
            }
        }
    }

    fun openSyncedDocument(entry: SyncedFileEntry) {
        viewModelScope.launch {
            val loaded = syncthingFolderManager.readDocumentWithHash(entry.documentUri)
            if (loaded == null) {
                _events.emit(UiEvent.ShowMessage("No se pudo abrir el archivo sincronizado (podría estar incompleto)"))
                return@launch
            }
            val (rawDoc, hash) = loaded
            val doc = storageManager.materializeEmbeddedImagesSync(rawDoc)
            val pages = doc.pages.ifEmpty { listOf(DocumentPage()) }
            // Keep local source authority synchronized & regenerate Library record
            storageManager.saveSourceDocument(doc)
            val localPngPath = File(getApplication<Application>().filesDir, "sketches/${doc.documentId}.png").absolutePath
            drawingRepository.upsert(
                DrawingEntity(
                    id = doc.documentId,
                    title = doc.title,
                    filePath = localPngPath,
                    companionTarget = preferences.value.preferredCompanion.name,
                    templateName = doc.activePage.template.name,
                    strokeCount = doc.totalStrokeCount,
                    updatedAt = doc.updatedAtMs
                )
            )
            autosaveJob?.cancel()
            storageManager.clearDraft()
            _uiState.update {
                InkCanvasUiState(
                    drawingId = doc.documentId,
                    title = doc.title,
                    pages = pages,
                    currentPageIndex = doc.currentPageIndex.coerceIn(0, pages.lastIndex),
                    isSavedDocument = true,
                    lastSavedPages = pages,
                    lastSavedTitle = doc.title,
                    lastSyncedHash = hash,
                    syncedDocumentUri = entry.documentUri,
                    syncBadgeState = SyncBadgeState.SAVED_IN_SYNC_FOLDER,
                    isLibraryOpen = false,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
            _events.emit(UiEvent.ShowMessage("Abierto desde carpeta Syncthing (${doc.totalStrokeCount} trazos editables)"))
        }
    }

    fun importConflictFileAsCopy(conflict: SyncedConflictEntry) {
        viewModelScope.launch {
            val loaded = syncthingFolderManager.readDocumentWithHash(conflict.documentUri)
            if (loaded == null) {
                _events.emit(UiEvent.ShowMessage("Archivo de conflicto ilegible o incompleto"))
                return@launch
            }
            val (remoteDoc, _) = loaded
            val copyId = UUID.randomUUID().toString()
            val copyTitle = "${remoteDoc.title} (conflicto)"
            val copyDoc = remoteDoc.copy(
                documentId = copyId,
                title = copyTitle,
                updatedAtMs = System.currentTimeMillis()
            )
            storageManager.saveSourceDocument(copyDoc)
            val localPngPath = File(getApplication<Application>().filesDir, "sketches/$copyId.png").absolutePath
            drawingRepository.upsert(
                DrawingEntity(
                    id = copyId,
                    title = copyTitle,
                    filePath = localPngPath,
                    companionTarget = preferences.value.preferredCompanion.name,
                    templateName = copyDoc.activePage.template.name,
                    strokeCount = copyDoc.totalStrokeCount,
                    updatedAt = copyDoc.updatedAtMs
                )
            )
            val pages = copyDoc.pages.ifEmpty { listOf(DocumentPage()) }
            _uiState.update {
                InkCanvasUiState(
                    drawingId = copyId,
                    title = copyTitle,
                    pages = pages,
                    currentPageIndex = copyDoc.currentPageIndex.coerceIn(0, pages.lastIndex),
                    isSavedDocument = true,
                    lastSavedPages = pages,
                    lastSavedTitle = copyTitle,
                    syncBadgeState = SyncBadgeState.LOCAL_ONLY,
                    isLibraryOpen = false,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
            _events.emit(UiEvent.ShowMessage("Conflicto importado como copia segura: \"$copyTitle\""))
        }
    }

    fun resolveConflictKeepBoth() {
        val conflict = _uiState.value.pendingSyncConflict ?: return
        val treeStr = preferences.value.syncthingFolderTreeUri ?: return
        val treeUri = Uri.parse(treeStr)
        viewModelScope.launch {
            versionHistoryManager.saveBackupVersion(conflict.localDocument, reason = "conflicto_local")
            versionHistoryManager.saveBackupVersion(conflict.remoteDocument, reason = "conflicto_remoto")
            when (val res = syncthingFolderManager.saveSimultaneousCopy(treeUri, conflict.localDocument)) {
                is SyncthingWriteResult.Saved -> {
                    _uiState.update {
                        it.copy(
                            pendingSyncConflict = null,
                            lastSyncedHash = res.contentHash,
                            syncedDocumentUri = res.documentUri,
                            syncBadgeState = SyncBadgeState.SAVED_IN_SYNC_FOLDER,
                            hasUnsavedChanges = false
                        )
                    }
                    scanSyncthingFolder()
                    _events.emit(UiEvent.ShowMessage("Ambas versiones conservadas: tu copia se guardó como ${res.fileName}"))
                }
                else -> {
                    _uiState.update { it.copy(pendingSyncConflict = null) }
                    _events.emit(UiEvent.ShowMessage("Tu copia local está a salvo en Inkopad, pero no se pudo escribir en Syncthing"))
                }
            }
        }
    }

    fun resolveConflictUseRemote() {
        val conflict = _uiState.value.pendingSyncConflict ?: return
        viewModelScope.launch {
            versionHistoryManager.saveBackupVersion(conflict.localDocument, reason = "antes_remoto")
            val remote = conflict.remoteDocument
            val pages = remote.pages.ifEmpty { listOf(DocumentPage()) }
            storageManager.saveSourceDocument(remote)
            _uiState.update {
                it.copy(
                    title = remote.title,
                    pages = pages,
                    currentPageIndex = remote.currentPageIndex.coerceIn(0, pages.lastIndex),
                    lastSavedPages = pages,
                    lastSavedTitle = remote.title,
                    lastSyncedHash = conflict.remoteHash,
                    syncedDocumentUri = conflict.existingUri,
                    syncBadgeState = SyncBadgeState.SAVED_IN_SYNC_FOLDER,
                    pendingSyncConflict = null,
                    hasUnsavedChanges = false
                )
            }
            resetViewport()
            _events.emit(UiEvent.ShowMessage("Versión del otro dispositivo cargada (tu versión anterior quedó en Historial)"))
        }
    }

    fun resolveConflictOverwriteRemote() {
        val conflict = _uiState.value.pendingSyncConflict ?: return
        val treeStr = preferences.value.syncthingFolderTreeUri ?: return
        val treeUri = Uri.parse(treeStr)
        viewModelScope.launch {
            versionHistoryManager.saveBackupVersion(conflict.remoteDocument, reason = "respaldo_remoto")
            when (val res = syncthingFolderManager.writeDocumentCheckingConflict(
                treeUri = treeUri,
                document = conflict.localDocument,
                expectedBaseHash = conflict.remoteHash,
                knownDocumentUri = conflict.existingUri,
                forceOverwrite = true
            )) {
                is SyncthingWriteResult.Saved -> {
                    _uiState.update {
                        it.copy(
                            pendingSyncConflict = null,
                            lastSyncedHash = res.contentHash,
                            syncedDocumentUri = res.documentUri,
                            syncBadgeState = SyncBadgeState.SAVED_IN_SYNC_FOLDER,
                            hasUnsavedChanges = false
                        )
                    }
                    scanSyncthingFolder()
                    _events.emit(UiEvent.ShowMessage("Tu versión fue guardada en Syncthing (la versión remota se respaldó en Historial)"))
                }
                else -> {
                    _uiState.update { it.copy(pendingSyncConflict = null) }
                    _events.emit(UiEvent.ShowMessage("No se pudo sobrescribir el archivo en la carpeta Syncthing"))
                }
            }
        }
    }

    fun dismissSyncConflict() {
        _uiState.update { it.copy(pendingSyncConflict = null) }
    }

    fun openVersionHistory() {
        val docId = _uiState.value.drawingId
        viewModelScope.launch {
            _versionHistory.value = versionHistoryManager.listVersions(docId)
            _uiState.update {
                it.copy(
                    isVersionHistoryOpen = true,
                    isLibraryOpen = false,
                    isPenMenuOpen = false,
                    isHighlighterMenuOpen = false,
                    isEraserMenuOpen = false,
                    isTemplateMenuOpen = false
                )
            }
        }
    }

    fun closeVersionHistory() {
        _uiState.update { it.copy(isVersionHistoryOpen = false) }
    }

    fun restoreVersion(entry: DocumentVersionEntry) {
        viewModelScope.launch {
            val current = _uiState.value
            val currentDoc = InkopadDocument(
                documentId = current.drawingId,
                title = current.title,
                canvasWidth = current.canvasWidth,
                canvasHeight = current.canvasHeight,
                currentPageIndex = current.currentPageIndex,
                pages = current.pages
            )
            // Always snapshot current state before restoring an older version
            versionHistoryManager.saveBackupVersion(currentDoc, reason = "antes_restaurar")

            val loaded = versionHistoryManager.loadVersion(entry.documentId, entry.fileName)
            if (loaded == null) {
                _events.emit(UiEvent.ShowMessage("No se pudo cargar esa versión del historial"))
                return@launch
            }
            val pages = loaded.pages.ifEmpty { listOf(DocumentPage()) }
            _uiState.update { state ->
                state.copy(
                    title = loaded.title,
                    pages = pages,
                    currentPageIndex = loaded.currentPageIndex.coerceIn(0, pages.lastIndex),
                    undoStack = (state.undoStack + state.toSnapshot()).takeLast(50),
                    redoStack = emptyList(),
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null,
                    hasUnsavedChanges = true,
                    isVersionHistoryOpen = false
                )
            }
            resetViewport()
            _events.emit(UiEvent.ShowMessage("Versión restaurada (${loaded.totalStrokeCount} trazos) · guarda para confirmar"))
        }
    }

    fun setIncludeTemplateInExport(include: Boolean) {
        _preferences.update { it.copy(includeTemplateInExport = include) }
        persistPreference { preferencesRepository.setIncludeTemplateInExport(include) }
    }

    fun setPressureSensitivity(enabled: Boolean) {
        val penKey = PenConfig.penKey(_preferences.value.penConfig.penStyle)
        _preferences.update { prefs ->
            val current = prefs.penConfig.tuningForKey(penKey)
            val nextTunings = prefs.penConfig.toolTunings + (penKey to current.copy(usePressure = enabled))
            prefs.copy(
                pressureSensitivity = enabled,
                penConfig = prefs.penConfig.copy(toolTunings = nextTunings)
            )
        }
        persistPreference {
            preferencesRepository.setToolPressureAtomic(penKey, enabled, syncGlobal = true)
        }
    }

    fun setToolSmoothing(toolKey: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        _preferences.update { prefs ->
            val current = prefs.penConfig.tuningForKey(toolKey)
            val nextTunings = prefs.penConfig.toolTunings + (toolKey to current.copy(smoothingPercent = clamped))
            prefs.copy(penConfig = prefs.penConfig.copy(toolTunings = nextTunings))
        }
        persistPreference { preferencesRepository.setToolSmoothing(toolKey, clamped) }
    }

    fun setToolStabilization(toolKey: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        _preferences.update { prefs ->
            val current = prefs.penConfig.tuningForKey(toolKey)
            val nextTunings = prefs.penConfig.toolTunings + (toolKey to current.copy(stabilizationPercent = clamped))
            prefs.copy(penConfig = prefs.penConfig.copy(toolTunings = nextTunings))
        }
        persistPreference { preferencesRepository.setToolStabilization(toolKey, clamped) }
    }

    fun setToolPressure(toolKey: String, enabled: Boolean) {
        _preferences.update { prefs ->
            val current = prefs.penConfig.tuningForKey(toolKey)
            val nextTunings = prefs.penConfig.toolTunings + (toolKey to current.copy(usePressure = enabled))
            prefs.copy(
                pressureSensitivity = if (toolKey.startsWith("PEN_")) enabled else prefs.pressureSensitivity,
                penConfig = prefs.penConfig.copy(toolTunings = nextTunings)
            )
        }
        persistPreference {
            preferencesRepository.setToolPressureAtomic(
                toolKey = toolKey,
                enabled = enabled,
                syncGlobal = toolKey.startsWith("PEN_")
            )
        }
    }

    fun setShowRawStrokeDiagnostic(enabled: Boolean) {
        _preferences.update { it.copy(showRawStrokeDiagnostic = enabled) }
        persistPreference { preferencesRepository.setShowRawStrokeDiagnostic(enabled) }
    }

    fun setLocalExportFolderUri(uri: Uri?) {
        _preferences.update { it.copy(localExportFolderTreeUri = uri?.toString()) }
        viewModelScope.launch {
            preferencesRepository.setLocalExportFolderTreeUri(uri?.toString())
            if (uri != null) {
                _events.emit(UiEvent.ShowMessage("Carpeta local vinculada para guardar dibujos"))
            }
        }
    }

    @Volatile
    private var lastStylusActivityUptimeMs: Long = 0L

    fun recordStylusActivity() {
        lastStylusActivityUptimeMs = android.os.SystemClock.uptimeMillis()
    }

    fun wasStylusRecentlyActive(windowMs: Long = 1800L): Boolean {
        val last = lastStylusActivityUptimeMs
        if (last <= 0L) return false
        return (android.os.SystemClock.uptimeMillis() - last) < windowMs
    }

    fun setInkEngineMode(mode: InkEngineMode) {
        _preferences.update { it.copy(inkEngineMode = mode) }
        persistPreference { preferencesRepository.setInkEngineMode(mode) }
    }

    fun setMotionPredictionEnabled(enabled: Boolean) {
        _preferences.update { it.copy(motionPredictionEnabled = enabled) }
        persistPreference { preferencesRepository.setMotionPredictionEnabled(enabled) }
    }

    fun setShowPerformanceHud(enabled: Boolean) {
        _preferences.update { it.copy(showPerformanceHud = enabled) }
        performanceMonitor.setEnabled(enabled)
        persistPreference { preferencesRepository.setShowPerformanceHud(enabled) }
    }

    // --- Sheet / Dialog visibility ---

    fun setLibraryOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isLibraryOpen = open,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false
            )
        }
    }

    fun openApproveSheet() {
        _uiState.update {
            it.copy(
                isApproveSheetOpen = true,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false
            )
        }
    }

    fun closeApproveSheet() {
        _uiState.update { it.copy(isApproveSheetOpen = false) }
    }

    fun openDiscardDialog() {
        val state = _uiState.value
        val hasContentOnPage = state.strokes.isNotEmpty() || state.pageImages.isNotEmpty()
        // If there are neither unsaved changes nor content on canvas, close safely without deleting anything
        if (!state.hasUnsavedChanges && !hasContentOnPage) {
            if (state.isSavedDocument || state.isExternalEditSession) {
                startNewDrawing()
                viewModelScope.launch {
                    _events.emit(UiEvent.ShowMessage("Sesión cerrada · tu dibujo guardado permanece intacto"))
                }
            } else {
                viewModelScope.launch {
                    _events.emit(UiEvent.ShowMessage("El lienzo ya está vacío"))
                }
            }
            return
        }
        _uiState.update {
            it.copy(
                isDiscardDialogOpen = true,
                isPenMenuOpen = false,
                isHighlighterMenuOpen = false,
                isBrushMenuOpen = false,
                isEraserMenuOpen = false,
                isTemplateMenuOpen = false,
                isLayersMenuOpen = false
            )
        }
    }

    fun clearCurrentPageCanvas() {
        var didClear = false
        _uiState.update { state ->
            val page = state.activePage
            if (page.strokes.isEmpty() && page.images.isEmpty()) {
                return@update state.copy(isDiscardDialogOpen = false)
            }
            didClear = true
            val snapshot = InkDocumentSnapshot(state.pages, state.currentPageIndex)
            val clearedPage = page.copy(strokes = emptyList(), images = emptyList())
            val nextPages = state.pages.toMutableList().apply {
                set(state.currentPageIndex, clearedPage)
            }
            state.copy(
                pages = nextPages,
                undoStack = (state.undoStack + snapshot).takeLast(50),
                redoStack = emptyList(),
                selectedStrokeIds = emptySet(),
                selectedImageId = null,
                hasUnsavedChanges = true,
                isDiscardDialogOpen = false
            )
        }
        if (didClear) {
            viewModelScope.launch {
                _events.emit(UiEvent.ShowMessage("Lienzo borrado · puedes deshacer con ↶"))
            }
        }
    }

    fun saveToLocalFolder(density: Float) {
        val state = _uiState.value
        val prefs = preferences.value
        if (state.isSaving) return
        viewModelScope.launch {
            val saveStartMs = android.os.SystemClock.elapsedRealtime()
            _uiState.update { it.copy(isSaving = true) }
            try {
                val basePath = state.baseBitmap?.let { bmp ->
                    withContext(Dispatchers.IO) { exporter.saveBaseBitmap(state.drawingId, bmp) }
                }
                val exportW = max(state.pageWidthPx, state.canvasWidth)
                val exportH = max(state.pageHeightPx, state.canvasHeight)
                val folderUri = prefs.localExportFolderTreeUri?.let { Uri.parse(it) }
                val result = exporter.saveToLocalFolder(
                    drawingId = state.drawingId,
                    title = state.title,
                    strokes = state.strokes,
                    pageImages = state.pageImages,
                    layers = state.layers,
                    template = state.template,
                    templateSpacing = state.templateSpacing,
                    templateColorArgb = state.templateColorArgb,
                    templateOpacity = state.templateOpacity,
                    pages = state.pages,
                    includeTemplateInExport = prefs.includeTemplateInExport,
                    highContrast = prefs.highContrastTheme,
                    canvasWidth = exportW,
                    canvasHeight = exportH,
                    density = density,
                    baseBitmap = state.baseBitmap,
                    localFolderTreeUri = folderUri
                )
                if (result == null) {
                    _uiState.update { it.copy(isSaving = false) }
                    _events.emit(UiEvent.ShowMessage("No se pudo guardar en la carpeta local"))
                    return@launch
                }
                val (localFile, savedLocation) = result
                drawingRepository.upsert(
                    DrawingEntity(
                        id = state.drawingId,
                        title = state.title,
                        filePath = localFile.absolutePath,
                        baseImagePath = basePath,
                        externalUriString = state.externalSourceUri?.toString(),
                        companionTarget = CompanionApp.GENERAL.name,
                        templateName = state.template.name,
                        strokeCount = state.totalStrokeCount,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                storageManager.clearDraft()
                performanceMonitor.recordSaveDuration(android.os.SystemClock.elapsedRealtime() - saveStartMs)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isApproveSheetOpen = false,
                        hasUnsavedChanges = false,
                        isSavedDocument = true,
                        lastSavedTitle = it.title,
                        lastSavedPages = it.pages,
                        syncBadgeState = if (it.syncBadgeState == SyncBadgeState.UNSAVED) SyncBadgeState.LOCAL_ONLY else it.syncBadgeState
                    )
                }
                _events.emit(UiEvent.ShowMessage("Guardado en $savedLocation"))
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _events.emit(UiEvent.ShowMessage("Error al guardar: ${e.message ?: "desconocido"}"))
            }
        }
    }

    fun closeDiscardDialog() {
        _uiState.update { it.copy(isDiscardDialogOpen = false) }
    }

    fun saveFromDiscardDialog() {
        _uiState.update {
            it.copy(
                isDiscardDialogOpen = false,
                isApproveSheetOpen = true
            )
        }
    }

    fun updateTitle(newTitle: String) {
        _uiState.update { it.copy(title = newTitle) }
    }

    fun approveAndEmbed(
        targetApp: CompanionApp,
        density: Float,
        shareDirectly: Boolean,
        copyToClipboard: Boolean = true,
        createNewObsidianNote: Boolean = false
    ) {
        val state = _uiState.value
        val prefs = preferences.value
        if (state.isSaving) return

        viewModelScope.launch {
            val saveStartMs = android.os.SystemClock.elapsedRealtime()
            _uiState.update { it.copy(isSaving = true) }
            try {
                val activeJoplinSession = joplinBridge.activeSession
                if (activeJoplinSession != null) {
                    val currentDoc = InkopadDocument(
                        documentId = activeJoplinSession.docId,
                        title = state.title,
                        updatedAtMs = System.currentTimeMillis(),
                        canvasWidth = max(state.pageWidthPx, state.canvasWidth),
                        canvasHeight = max(state.pageHeightPx, state.canvasHeight),
                        currentPageIndex = state.currentPageIndex,
                        pages = state.pages
                    )
                    val returnIntent = withContext(Dispatchers.IO) {
                        joplinBridge.publishDocumentResult(
                            document = currentDoc,
                            includeTemplate = prefs.includeTemplateInExport,
                            density = density
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            isApproveSheetOpen = false,
                            hasUnsavedChanges = false
                        )
                    }
                    if (returnIntent != null) {
                        _events.emit(UiEvent.LaunchIntent(returnIntent))
                    }
                    return@launch
                }
                val basePath = state.baseBitmap?.let { bmp ->
                    withContext(Dispatchers.IO) { exporter.saveBaseBitmap(state.drawingId, bmp) }
                }
                val vaultUri = prefs.obsidianVaultTreeUri?.let { Uri.parse(it) }
                val shouldTargetVault = vaultUri != null &&
                    (targetApp == CompanionApp.OBSIDIAN || state.isExternalEditSession)
                val exportW = max(state.pageWidthPx, state.canvasWidth)
                val exportH = max(state.pageHeightPx, state.canvasHeight)
                val outcome = exporter.saveAndEmbed(
                    drawingId = state.drawingId,
                    title = state.title,
                    strokes = state.strokes,
                    pageImages = state.pageImages,
                    layers = state.layers,
                    template = state.template,
                    templateSpacing = state.templateSpacing,
                    templateColorArgb = state.templateColorArgb,
                    templateOpacity = state.templateOpacity,
                    pages = state.pages,
                    includeTemplateInExport = prefs.includeTemplateInExport,
                    highContrast = prefs.highContrastTheme,
                    canvasWidth = exportW,
                    canvasHeight = exportH,
                    density = density,
                    baseBitmap = state.baseBitmap,
                    externalTargetUri = state.externalSourceUri,
                    externalFileName = state.externalFileName,
                    obsidianVaultTreeUri = if (shouldTargetVault) vaultUri else null,
                    createInVaultIfMissing = !state.isExternalEditSession || targetApp == CompanionApp.OBSIDIAN,
                    copyToClipboard = copyToClipboard,
                    copyMarkdownBlockToClipboard = (targetApp == CompanionApp.OBSIDIAN && vaultUri != null)
                )

                drawingRepository.upsert(
                    DrawingEntity(
                        id = state.drawingId,
                        title = state.title,
                        filePath = outcome.localFile.absolutePath,
                        baseImagePath = basePath,
                        externalUriString = state.externalSourceUri?.toString(),
                        companionTarget = targetApp.name,
                        templateName = state.template.name,
                        strokeCount = state.totalStrokeCount,
                        updatedAt = System.currentTimeMillis()
                    )
                )

                performanceMonitor.recordSaveDuration(android.os.SystemClock.elapsedRealtime() - saveStartMs)

                // Always create an automatic version-history backup snapshot locally
                val currentDoc = InkopadDocument(
                    documentId = state.drawingId,
                    title = state.title,
                    updatedAtMs = System.currentTimeMillis(),
                    canvasWidth = exportW,
                    canvasHeight = exportH,
                    currentPageIndex = state.currentPageIndex,
                    pages = state.pages
                )
                versionHistoryManager.saveBackupVersion(currentDoc, reason = "guardado", density = density)

                // Sync portable .inkopad.svg to external Syncthing folder (with external change / conflict guard!)
                var nextSyncedHash = state.lastSyncedHash
                var nextSyncedUri = state.syncedDocumentUri
                var nextBadge = SyncBadgeState.LOCAL_ONLY
                var detectedConflict: PendingSyncConflict? = null
                var syncthingSavedName: String? = null

                val syncTreeStr = prefs.syncthingFolderTreeUri
                if (syncTreeStr != null) {
                    val syncTreeUri = Uri.parse(syncTreeStr)
                    when (val syncRes = syncthingFolderManager.writeDocumentCheckingConflict(
                        treeUri = syncTreeUri,
                        document = currentDoc,
                        expectedBaseHash = state.lastSyncedHash,
                        knownDocumentUri = state.syncedDocumentUri,
                        forceOverwrite = false,
                        includeTemplateInVisualSvg = prefs.includeTemplateInExport,
                        density = density
                    )) {
                        is SyncthingWriteResult.Saved -> {
                            nextSyncedHash = syncRes.contentHash
                            nextSyncedUri = syncRes.documentUri
                            nextBadge = SyncBadgeState.SAVED_IN_SYNC_FOLDER
                            syncthingSavedName = syncRes.fileName
                            scanSyncthingFolder()
                        }
                        is SyncthingWriteResult.ConflictDetected -> {
                            versionHistoryManager.saveBackupVersion(syncRes.remoteDocument, reason = "remoto")
                            nextBadge = SyncBadgeState.CONFLICT_DETECTED
                            detectedConflict = PendingSyncConflict(
                                existingUri = syncRes.existingUri,
                                existingFileName = syncRes.existingFileName,
                                remoteDocument = syncRes.remoteDocument,
                                remoteHash = syncRes.remoteHash,
                                localDocument = currentDoc
                            )
                        }
                        is SyncthingWriteResult.Error -> {
                            nextBadge = SyncBadgeState.LOCAL_ONLY
                        }
                    }
                }

                autosaveJob?.cancel()
                storageManager.clearDraft()
                lastAutosavedFingerprint = 0

                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isApproveSheetOpen = false,
                        isSavedDocument = true,
                        lastSavedPages = state.pages,
                        lastSavedTitle = state.title,
                        lastSyncedHash = nextSyncedHash,
                        syncedDocumentUri = nextSyncedUri,
                        syncBadgeState = nextBadge,
                        pendingSyncConflict = detectedConflict,
                        hasUnsavedChanges = false,
                        lastExportOutcome = outcome
                    )
                }

                if (detectedConflict != null) {
                    _events.emit(UiEvent.ShowMessage("Conflicto detectado en Syncthing: elige cómo conservar tus cambios"))
                    return@launch
                }

                val obsidianLaunchIntent = exporter.buildLaunchObsidianIntent()

                when {
                    createNewObsidianNote && outcome.savedToObsidianVault -> {
                        val insertIntent = exporter.buildObsidianInsertIntent(
                            noteTitle = state.title,
                            markdownBlock = outcome.obsidianMarkdownEmbed
                        )
                        _events.emit(UiEvent.LaunchIntent(insertIntent))
                    }
                    !shareDirectly && (outcome.overwrittenExternalUri || outcome.overwrittenInObsidianVault) -> {
                        val suffix = if (syncthingSavedName != null) " + Syncthing" else ""
                        _events.emit(
                            UiEvent.ShowMessage(
                                message = "Cambios guardados en el archivo original (${outcome.fileName})$suffix",
                                actionLabel = if (outcome.overwrittenInObsidianVault && obsidianLaunchIntent != null) "Volver a Obsidian" else null,
                                actionIntent = if (outcome.overwrittenInObsidianVault) obsidianLaunchIntent else null
                            )
                        )
                        if (outcome.overwrittenExternalUri) {
                            _events.emit(UiEvent.FinishEditWithResult(outcome.contentUri))
                        }
                    }
                    !shareDirectly && state.isExternalEditSession -> {
                        val hint = if (vaultUri == null) {
                            "Guardado local en Inkopad. Vincula tu carpeta de Obsidian para actualizar el archivo original sin crear copias."
                        } else {
                            "Guardado local en Inkopad. No se encontró '${outcome.fileName}' en la carpeta vinculada (verifica la carpeta seleccionada)."
                        }
                        _events.emit(UiEvent.ShowMessage(hint))
                    }
                    shareDirectly -> {
                        val shareIntent = exporter.buildShareIntent(
                            contentUri = outcome.contentUri,
                            targetApp = targetApp,
                            title = state.title
                        )
                        _events.emit(UiEvent.LaunchIntent(shareIntent))
                    }
                    outcome.savedToObsidianVault -> {
                        val suffix = if (syncthingSavedName != null) " + Syncthing" else ""
                        _events.emit(
                            UiEvent.ShowMessage(
                                message = "Guardado en bóveda$suffix · pega el enlace en tu nota de Obsidian",
                                actionLabel = if (obsidianLaunchIntent != null) "Abrir Obsidian" else null,
                                actionIntent = obsidianLaunchIntent
                            )
                        )
                    }
                    syncthingSavedName != null -> {
                        _events.emit(
                            UiEvent.ShowMessage("Guardado local y en carpeta Syncthing ($syncthingSavedName · pendiente de tu app Syncthing)")
                        )
                    }
                    outcome.copiedToClipboard -> {
                        _events.emit(
                            UiEvent.ShowMessage("Guardado local y copiado: pega directamente en ${targetApp.label}")
                        )
                    }
                    else -> {
                        _events.emit(UiEvent.ShowMessage("Guardado local en biblioteca (${outcome.fileName})"))
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _events.emit(UiEvent.ShowMessage("Error al guardar: ${e.message ?: "desconocido"}"))
            }
        }
    }

    fun discardChanges() {
        autosaveJob?.cancel()
        joplinBridge.cancelActiveSession()
        viewModelScope.launch { storageManager.clearDraft() }
        val wasSaved = _uiState.value.isSavedDocument
        _uiState.update { state ->
            if (state.isSavedDocument) {
                // Revert safely to last saved state — NEVER delete or wipe an already-saved document!
                state.copy(
                    title = state.lastSavedTitle,
                    pages = state.lastSavedPages,
                    currentPageIndex = state.currentPageIndex.coerceIn(0, state.lastSavedPages.lastIndex),
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null,
                    hasUnsavedChanges = false,
                    isDiscardDialogOpen = false
                )
            } else {
                val fresh = listOf(
                    DocumentPage(
                        template = state.template,
                        templateSpacing = state.templateSpacing
                    )
                )
                state.copy(
                    pages = fresh,
                    currentPageIndex = 0,
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    selectedStrokeIds = emptySet(),
                    selectedImageId = null,
                    hasUnsavedChanges = false,
                    isDiscardDialogOpen = false
                )
            }
        }
        viewModelScope.launch {
            val msg = if (wasSaved) {
                "Cambios descartados · se restauró la última versión guardada"
            } else {
                "Cambios sin guardar descartados"
            }
            _events.emit(UiEvent.ShowMessage(msg))
        }
    }

    fun requestDeleteSavedDrawing(entity: DrawingEntity) {
        _uiState.update { it.copy(pendingDeleteDrawing = entity) }
    }

    fun cancelDeleteSavedDrawing() {
        _uiState.update { it.copy(pendingDeleteDrawing = null) }
    }

    fun confirmDeleteSavedDrawing() {
        val target = _uiState.value.pendingDeleteDrawing ?: return
        _uiState.update { it.copy(pendingDeleteDrawing = null) }
        deleteSavedDrawing(target)
    }

    fun deleteSavedDrawing(entity: DrawingEntity) {
        viewModelScope.launch {
            val current = _uiState.value
            val fallbackDoc = if (current.drawingId == entity.id) {
                InkopadDocument(
                    documentId = current.drawingId,
                    title = current.title,
                    pages = current.lastSavedPages
                )
            } else null

            storageManager.moveToTrash(entity, fallbackDocument = fallbackDoc)
            drawingRepository.deleteRecordOnly(entity.id)
            refreshTrashList()
            if (_uiState.value.drawingId == entity.id) {
                startNewDrawing()
            }
            _events.emit(UiEvent.ShowMessage("Dibujo movido a la Papelera (recuperable)"))
        }
    }

    fun restoreTrashedDrawing(trashId: String) {
        viewModelScope.launch {
            val restored = storageManager.restoreFromTrash(trashId)
            if (restored != null) {
                drawingRepository.upsert(restored.entity)
                refreshTrashList()
                _events.emit(UiEvent.ShowMessage("Dibujo '${restored.entity.title}' restaurado"))
            } else {
                _events.emit(UiEvent.ShowMessage("No se pudo restaurar el dibujo"))
            }
        }
    }

    fun permanentlyDeleteTrashedDrawing(trashId: String) {
        viewModelScope.launch {
            storageManager.permanentlyDeleteFromTrash(trashId)
            refreshTrashList()
            _events.emit(UiEvent.ShowMessage("Dibujo eliminado definitivamente"))
        }
    }

    private suspend fun refreshTrashList() {
        _trashedDrawings.value = storageManager.listTrashedDocuments()
    }

    private fun InkCanvasUiState.updateActivePage(transform: (DocumentPage) -> DocumentPage): InkCanvasUiState {
        val idx = currentPageIndex.coerceIn(0, pages.lastIndex)
        val updatedPages = pages.toMutableList()
        updatedPages[idx] = transform(updatedPages[idx])
        return copy(pages = updatedPages)
    }

    private fun InkCanvasUiState.toSnapshot(): InkDocumentSnapshot =
        InkDocumentSnapshot(
            pages = pages,
            currentPageIndex = currentPageIndex
        )
}
