package com.example.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.ArtisticBrushStyle
import com.example.model.CompanionApp
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkEngineMode
import com.example.model.PalmRejectionMode
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.SelectionMode
import com.example.model.SyncBadgeState
import com.example.model.TemplateSpacing
import com.example.model.ToolbarSize
import com.example.model.TouchInputMode

data class AppStrings(
    val isEnglish: Boolean,
    val done: String,
    val cancel: String,
    val close: String,
    val restore: String,
    val delete: String,
    val release: String,
    val paste: String,
    val copy: String,
    val duplicate: String,
    val pageShort: String,
    val layers: String,
    val newLayer: String,
    val layerHidden: String,
    val layerLocked: String,
    val layerActive: String,
    val layerMoveUp: String,
    val layerMoveDown: String,
    val layerToggleVisible: String,
    val layerToggleLock: String,
    val layerDelete: String,
    val barExitFullscreen: String,
    val strokeToolTitle: String,
    val widthProfilesTitle: String,
    val widthThin: String,
    val widthMedium: String,
    val widthThick: String,
    val pressureSensitivity: String,
    val paletteTitle: String,
    val changeColor: String,
    val moreColors: String,
    val closePalette: String,
    val resetColors: String,
    val highlighterTitle: String,
    val tipShape: String,
    val colorLabel: String,
    val brushColorLabel: String,
    val widthLabel: String,
    val sizeLabel: String,
    val opacityLabel: String,
    val opacitySoft: String,
    val opacityMedium: String,
    val opacityStrong: String,
    val artisticBrushesTitle: String,
    val eraserModeTitle: String,
    val tabSettings: String,
    val tabDrawings: String,
    val tabTrash: String,
    val languageTitle: String,
    val einkModeTitle: String,
    val einkModeSubtitle: String,
    val monochromeTitle: String,
    val monochromeSubtitle: String,
    val toolbarSizeTitle: String,
    val newCanvas: String,
    val openImage: String,
    val versionHistoryButton: String,
    val emptyLibraryTitle: String,
    val emptyTrashTitle: String,
    val saveChangesTitle: String,
    val saveOrEmbedTitle: String,
    val saveChangesAction: String,
    val discardChangesAction: String,
    val continueEditingAction: String,
    val unsavedChangesTitle: String,
    val exportSvgAction: String,
    val linkObsidianVault: String,
    val saveToObsidianAndCopy: String,
    val createObsidianNote: String,
    val saveAndCopyClipboard: String,
    val saveCopyOrShare: String,
    val includeTemplateSwitch: String,
    val drawingNameLabel: String,
    val embedTargetLabel: String,
    val moveToTrashTitle: String,
    val moveToTrashAction: String,
    val draftRecoveryTitle: String,
    val recoverDraftAction: String,
    val dismissDraftAction: String,
    val syncConflictTitle: String,
    val keepBothVersions: String,
    val useRemoteVersion: String,
    val overwriteWithLocal: String,
    val decideLater: String,
    val versionHistoryTitle: String,
    val syncthingTitle: String,
    val pickFolder: String,
    val changeFolder: String,
    val removeFolder: String,
    val openAction: String,
    val importCopyAction: String,
    val imageDragLabel: String
) {
    fun penStyleLabel(style: PenStyle): String = if (!isEnglish) style.label else when (style) {
        PenStyle.PEN -> "Pen"
        PenStyle.PENCIL -> "Pencil"
        PenStyle.CALLIGRAPHY -> "Calligraphy"
    }

    fun brushStyleLabel(style: ArtisticBrushStyle): String = if (!isEnglish) style.label else when (style) {
        ArtisticBrushStyle.CHARCOAL -> "Charcoal"
        ArtisticBrushStyle.WATERCOLOR -> "Watercolor"
        ArtisticBrushStyle.INK_BRUSH -> "Ink Brush"
        ArtisticBrushStyle.SOFT_PASTEL -> "Soft Pastel"
    }

    fun brushStyleDesc(style: ArtisticBrushStyle): String = if (!isEnglish) style.description else when (style) {
        ArtisticBrushStyle.CHARCOAL -> "Dry grainy texture for expressive sketches"
        ArtisticBrushStyle.WATERCOLOR -> "Soft translucent wash with wet edges"
        ArtisticBrushStyle.INK_BRUSH -> "Flexible calligraphy brush from hairline to bold"
        ArtisticBrushStyle.SOFT_PASTEL -> "Velvety soft chalk for smooth shading"
    }

    fun highlighterTipLabel(tip: HighlighterTip): String = if (!isEnglish) tip.label else when (tip) {
        HighlighterTip.ROUND -> "Round"
        HighlighterTip.RECTANGULAR -> "Rectangular"
    }

    fun eraserModeLabel(mode: EraserMode): String = if (!isEnglish) mode.label else when (mode) {
        EraserMode.WHOLE_STROKE -> "Whole stroke"
        EraserMode.PARTIAL_SEGMENT -> "Partial"
        EraserMode.LASSO_AREA -> "Lasso"
    }

    fun eraserModeDesc(mode: EraserMode): String = if (!isEnglish) mode.description else when (mode) {
        EraserMode.WHOLE_STROKE -> "Erases the entire stroke on contact"
        EraserMode.PARTIAL_SEGMENT -> "Trims only the touched part while keeping the rest editable"
        EraserMode.LASSO_AREA -> "Draw a lasso to precisely erase enclosed area or strokes"
    }

    fun selectionModeLabel(mode: SelectionMode): String = if (!isEnglish) mode.label else when (mode) {
        SelectionMode.LASSO -> "Lasso"
        SelectionMode.RECTANGLE -> "Rectangle"
    }

    fun toolbarSizeLabel(size: ToolbarSize): String = if (!isEnglish) size.label else when (size) {
        ToolbarSize.COMPACT -> "Compact"
        ToolbarSize.NORMAL -> "Normal"
        ToolbarSize.LARGE -> "Large"
    }

    fun syncBadgeLabel(state: SyncBadgeState): String = if (!isEnglish) state.label else when (state) {
        SyncBadgeState.UNSAVED -> "Unsaved"
        SyncBadgeState.LOCAL_ONLY -> "Saved locally"
        SyncBadgeState.SAVED_IN_SYNC_FOLDER -> "In Syncthing"
        SyncBadgeState.CONFLICT_DETECTED -> "Conflict"
    }

    fun templateLabel(t: PaperTemplate): String = if (!isEnglish) t.label else when (t) {
        PaperTemplate.BLANK -> "Blank"
        PaperTemplate.LINED -> "Lined"
        PaperTemplate.GRID -> "Grid"
        PaperTemplate.DOTTED -> "Dotted"
    }

    fun themeLabel(mode: AppThemeMode): String = if (!isEnglish) mode.label else when (mode) {
        AppThemeMode.LIGHT -> "Light"
        AppThemeMode.DARK -> "Dark"
        AppThemeMode.EINK_HIGH_CONTRAST -> "E-Ink High Contrast"
    }

    fun touchModeLabel(mode: TouchInputMode): String = if (!isEnglish) mode.label else when (mode) {
        TouchInputMode.STYLUS -> "Stylus"
        TouchInputMode.FINGER -> "Finger"
        TouchInputMode.NAVIGATION -> "Pan / Zoom"
    }

    fun touchModeDesc(mode: TouchInputMode): String = if (!isEnglish) mode.description else when (mode) {
        TouchInputMode.STYLUS -> "Stylus draws; 1 finger pans and 2 fingers zoom"
        TouchInputMode.FINGER -> "1 finger draws; 2 fingers pan and zoom"
        TouchInputMode.NAVIGATION -> "1 finger pans and 2 fingers zoom without drawing"
    }

    fun palmModeLabel(mode: PalmRejectionMode): String = if (!isEnglish) mode.label else when (mode) {
        PalmRejectionMode.SMART -> "Smart"
        PalmRejectionMode.STYLUS_ONLY -> "Stylus Only (Max palm)"
        PalmRejectionMode.OFF -> "Off"
    }

    fun palmModeDesc(mode: PalmRejectionMode): String = if (!isEnglish) mode.description else when (mode) {
        PalmRejectionMode.SMART -> "Rejects palms and blocks accidental drift while/after writing with stylus"
        PalmRejectionMode.STYLUS_ONLY -> "Draws with stylus only; blocks palm/1-finger drift (2-finger pan/zoom still works)"
        PalmRejectionMode.OFF -> "Allows drawing freely with finger or stylus"
    }

    fun inkEngineLabel(mode: InkEngineMode): String = if (!isEnglish) mode.label else when (mode) {
        InkEngineMode.AUTO -> "Automatic (Recommended)"
        InkEngineMode.DIRECT_SURFACE -> "Direct Surface (Fast E-Ink)"
        InkEngineMode.BIGME_NATIVE -> "Bigme Native ION (Experimental)"
        InkEngineMode.FRONT_BUFFER -> "Android Front-Buffer"
        InkEngineMode.CANVAS_INCREMENTAL -> "Incremental Canvas (Natural)"
    }

    fun inkEngineDesc(mode: InkEngineMode): String = if (!isEnglish) {
        when (mode) {
            InkEngineMode.AUTO -> "Canvas natural sin parpadeo en Bigme E-Ink · Front-Buffer en Samsung/Android"
            InkEngineMode.BIGME_NATIVE -> "Canal EPD nativo experimental del fabricante (puede causar parpadeos en menús)"
            else -> mode.description
        }
    } else when (mode) {
        InkEngineMode.AUTO -> "Natural flicker-free Canvas on Bigme E-Ink · Front-Buffer on Samsung/Android"
        InkEngineMode.DIRECT_SURFACE -> "Direct SurfaceView with partial clipping for E-Ink hardware"
        InkEngineMode.BIGME_NATIVE -> "Experimental Bigme ION overlay daemon (may flicker on menus)"
        InkEngineMode.FRONT_BUFFER -> "GPU Front-Buffer (API 29+, ideal for 60–120 Hz OLED/LCD)"
        InkEngineMode.CANVAS_INCREMENTAL -> "Natural flicker-free layered Canvas compatible with all devices"
    }

    fun templateSpacingLabel(spacing: TemplateSpacing): String = if (!isEnglish) spacing.label else when (spacing) {
        TemplateSpacing.COMPACT -> "Narrow"
        TemplateSpacing.STANDARD -> "Standard"
        TemplateSpacing.WIDE -> "Wide"
        TemplateSpacing.EXTRA_WIDE -> "Extra wide"
    }

    fun companionLabel(app: CompanionApp): String = if (!isEnglish) app.label else when (app) {
        CompanionApp.OBSIDIAN -> "Obsidian"
        CompanionApp.JOPLIN -> "Joplin"
        CompanionApp.UPNOTE -> "UpNote"
        CompanionApp.GENERAL -> "Share / File"
    }

    fun colorFamilyLabel(id: String, fallbackEs: String): String = if (!isEnglish) fallbackEs else when (id) {
        "neutrals" -> "Grays"
        "red" -> "Red"
        "orange" -> "Orange"
        "yellow" -> "Yellow"
        "green" -> "Green"
        "cyan" -> "Cyan"
        "blue" -> "Blue"
        "purple" -> "Purple"
        "pink" -> "Pink"
        else -> fallbackEs
    }
}

val SpanishStrings = AppStrings(
    isEnglish = false,
    done = "Listo",
    cancel = "Cancelar",
    close = "Cerrar",
    restore = "Restaurar",
    delete = "Borrar",
    release = "Soltar",
    paste = "Pegar",
    copy = "Copiar",
    duplicate = "Dupl.",
    pageShort = "Pág",
    layers = "Capas",
    newLayer = "Nueva capa",
    layerHidden = "Oculta",
    layerLocked = "Bloqueada",
    layerActive = "Activa",
    layerMoveUp = "Subir capa",
    layerMoveDown = "Bajar capa",
    layerToggleVisible = "Mostrar u ocultar capa",
    layerToggleLock = "Bloquear o desbloquear capa",
    layerDelete = "Eliminar capa",
    barExitFullscreen = "Barra",
    strokeToolTitle = "Herramienta de trazo",
    widthProfilesTitle = "Grosor (3 perfiles)",
    widthThin = "Fino",
    widthMedium = "Medio",
    widthThick = "Grueso",
    pressureSensitivity = "Sensibilidad a la presión",
    paletteTitle = "Paleta (5 colores)",
    changeColor = "Cambiar color",
    moreColors = "Más colores",
    closePalette = "Cerrar paleta",
    resetColors = "Restaurar",
    highlighterTitle = "Resaltador",
    tipShape = "Forma de punta",
    colorLabel = "Color",
    brushColorLabel = "Color del pincel",
    widthLabel = "Grosor",
    sizeLabel = "Tamaño",
    opacityLabel = "Opacidad",
    opacitySoft = "Suave",
    opacityMedium = "Media",
    opacityStrong = "Intensa",
    artisticBrushesTitle = "Pinceles artísticos (Sketchbook)",
    eraserModeTitle = "Modo de borrador",
    tabSettings = "Ajustes",
    tabDrawings = "Dibujos",
    tabTrash = "Papelera",
    languageTitle = "Idioma / Language",
    einkModeTitle = "Modo E-Ink (Bigme B7 Pro)",
    einkModeSubtitle = "Elimina animaciones, desenfoques y sombras para refresco instantáneo sin ghosting",
    monochromeTitle = "Modo monocromático",
    monochromeSubtitle = "Interfaz en escala de grises puros para pantallas de tinta electrónica",
    toolbarSizeTitle = "Tamaño de la barra superior",
    newCanvas = "Nuevo lienzo",
    openImage = "Abrir imagen",
    versionHistoryButton = "Historial de versiones del dibujo actual",
    emptyLibraryTitle = "Aún no hay dibujos guardados",
    emptyTrashTitle = "La Papelera está vacía",
    saveChangesTitle = "Guardar cambios",
    saveOrEmbedTitle = "Guardar o incrustar dibujo",
    saveChangesAction = "Guardar cambios",
    discardChangesAction = "Descartar cambios",
    continueEditingAction = "Continuar editando",
    unsavedChangesTitle = "Cambios sin guardar",
    exportSvgAction = "Exportar fuente abierta (.inkopad.svg)",
    linkObsidianVault = "Vincular carpeta de Obsidian",
    saveToObsidianAndCopy = "Guardar en bóveda y copiar enlace",
    createObsidianNote = "Crear nota nueva en Obsidian",
    saveAndCopyClipboard = "Guardar y copiar al portapapeles",
    saveCopyOrShare = "Guardar como copia / compartir",
    includeTemplateSwitch = "Incluir plantilla (rayas/cuadros)",
    drawingNameLabel = "Nombre del dibujo",
    embedTargetLabel = "Destino de incrustación",
    moveToTrashTitle = "Mover a la Papelera",
    moveToTrashAction = "Mover a la Papelera",
    draftRecoveryTitle = "Borrador recuperable",
    recoverDraftAction = "Recuperar borrador",
    dismissDraftAction = "Descartar borrador",
    syncConflictTitle = "Conflicto de sincronización",
    keepBothVersions = "Conservar ambas versiones (Recomendado)",
    useRemoteVersion = "Cargar versión del otro dispositivo",
    overwriteWithLocal = "Sobrescribir con mi versión",
    decideLater = "Decidir después",
    versionHistoryTitle = "Historial de versiones",
    syncthingTitle = "Sincronización Syncthing (Local-First)",
    pickFolder = "Elegir carpeta",
    changeFolder = "Cambiar carpeta",
    removeFolder = "Quitar",
    openAction = "Abrir",
    importCopyAction = "Importar copia",
    imageDragLabel = "Imagen (arrastra)"
)

val EnglishStrings = AppStrings(
    isEnglish = true,
    done = "Done",
    cancel = "Cancel",
    close = "Close",
    restore = "Restore",
    delete = "Delete",
    release = "Done",
    paste = "Paste",
    copy = "Copy",
    duplicate = "Dupl.",
    pageShort = "Pg",
    layers = "Layers",
    newLayer = "New layer",
    layerHidden = "Hidden",
    layerLocked = "Locked",
    layerActive = "Active",
    layerMoveUp = "Move layer up",
    layerMoveDown = "Move layer down",
    layerToggleVisible = "Show or hide layer",
    layerToggleLock = "Lock or unlock layer",
    layerDelete = "Delete layer",
    barExitFullscreen = "Bar",
    strokeToolTitle = "Drawing tool",
    widthProfilesTitle = "Width (3 presets)",
    widthThin = "Fine",
    widthMedium = "Medium",
    widthThick = "Bold",
    pressureSensitivity = "Pressure sensitivity",
    paletteTitle = "Palette (5 colors)",
    changeColor = "Change color",
    moreColors = "More colors",
    closePalette = "Close palette",
    resetColors = "Reset",
    highlighterTitle = "Highlighter",
    tipShape = "Tip shape",
    colorLabel = "Color",
    brushColorLabel = "Brush color",
    widthLabel = "Width",
    sizeLabel = "Size",
    opacityLabel = "Opacity",
    opacitySoft = "Soft",
    opacityMedium = "Medium",
    opacityStrong = "Strong",
    artisticBrushesTitle = "Artistic Brushes (Sketchbook)",
    eraserModeTitle = "Eraser mode",
    tabSettings = "Settings",
    tabDrawings = "Drawings",
    tabTrash = "Trash",
    languageTitle = "Language / Idioma",
    einkModeTitle = "E-Ink Mode (Bigme B7 Pro)",
    einkModeSubtitle = "Removes animations, blurs, and shadows for crisp, ghost-free refreshes",
    monochromeTitle = "Monochrome mode",
    monochromeSubtitle = "Pure grayscale interface chrome for E-Ink displays",
    toolbarSizeTitle = "Top toolbar size",
    newCanvas = "New canvas",
    openImage = "Open image",
    versionHistoryButton = "Version history for current drawing",
    emptyLibraryTitle = "No saved drawings yet",
    emptyTrashTitle = "Trash is empty",
    saveChangesTitle = "Save changes",
    saveOrEmbedTitle = "Save or embed drawing",
    saveChangesAction = "Save changes",
    discardChangesAction = "Discard changes",
    continueEditingAction = "Continue editing",
    unsavedChangesTitle = "Unsaved changes",
    exportSvgAction = "Export open source (.inkopad.svg)",
    linkObsidianVault = "Link Obsidian vault folder",
    saveToObsidianAndCopy = "Save to vault & copy link",
    createObsidianNote = "Create new Obsidian note",
    saveAndCopyClipboard = "Save & copy to clipboard",
    saveCopyOrShare = "Save copy / share",
    includeTemplateSwitch = "Include paper template (lines/grid)",
    drawingNameLabel = "Drawing name",
    embedTargetLabel = "Target app",
    moveToTrashTitle = "Move to Trash",
    moveToTrashAction = "Move to Trash",
    draftRecoveryTitle = "Recoverable draft",
    recoverDraftAction = "Recover draft",
    dismissDraftAction = "Discard draft",
    syncConflictTitle = "Sync conflict detected",
    keepBothVersions = "Keep both versions (Recommended)",
    useRemoteVersion = "Load version from other device",
    overwriteWithLocal = "Overwrite with my version",
    decideLater = "Decide later",
    versionHistoryTitle = "Version history",
    syncthingTitle = "Syncthing Sync (Local-First)",
    pickFolder = "Pick folder",
    changeFolder = "Change folder",
    removeFolder = "Unlink",
    openAction = "Open",
    importCopyAction = "Import copy",
    imageDragLabel = "Image (drag)"
)

fun stringsFor(language: AppLanguage): AppStrings = when (language) {
    AppLanguage.SPANISH -> SpanishStrings
    AppLanguage.ENGLISH -> EnglishStrings
}

val LocalStrings = staticCompositionLocalOf { SpanishStrings }
