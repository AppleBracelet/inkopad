package com.example.model

import java.util.UUID

enum class DrawingTool {
    PEN,
    HIGHLIGHTER,
    BRUSH,
    ERASER,
    SELECTOR
}

enum class PenStyle(val label: String) {
    PEN("Bolígrafo"),
    PENCIL("Lápiz"),
    CALLIGRAPHY("Caligrafía")
}

enum class ArtisticBrushStyle(val label: String, val description: String) {
    CHARCOAL("Carboncillo", "Textura seca y granulada para bocetos expresivos"),
    WATERCOLOR("Acuarela", "Trazo translúcido suave con bordes húmedos"),
    INK_BRUSH("Pincel tinta", "Pincel caligráfico flexible de punta fina a gruesa"),
    SOFT_PASTEL("Pastel", "Tiza suave aterciopelada para sombrear")
}

enum class ToolbarSize(val label: String, val scaleFactor: Float) {
    COMPACT("Compacta", 0.88f),
    NORMAL("Normal", 1.0f),
    LARGE("Grande", 1.15f)
}

enum class HighlighterTip(val label: String) {
    ROUND("Redonda"),
    RECTANGULAR("Rectangular")
}

enum class EraserMode(val label: String, val description: String) {
    WHOLE_STROKE("Trazo completo", "Borra el trazo entero al tocarlo"),
    PARTIAL_SEGMENT("Parcial", "Recorta solo la parte tocada conservando el resto editable"),
    LASSO_AREA("Lazo", "Encierra con un lazo el área o trazos exactos a borrar")
}

enum class SelectionMode(val label: String) {
    LASSO("Lazo"),
    RECTANGLE("Rectángulo")
}

enum class TouchInputMode(val label: String, val description: String) {
    STYLUS("Stylus", "El lápiz dibuja; 1 dedo desplaza y 2 dedos hacen zoom"),
    FINGER("Dedo", "Un dedo dibuja; dos dedos desplazan y hacen zoom"),
    NAVIGATION("Navegar", "1 dedo desplaza y 2 dedos hacen zoom sin crear trazos")
}

enum class AppThemeMode(val label: String) {
    LIGHT("Claro"),
    DARK("Oscuro"),
    EINK_HIGH_CONTRAST("E-Ink Alto Contraste")
}

enum class AppLanguage(val label: String) {
    SPANISH("Español"),
    ENGLISH("English")
}

data class CanvasLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Capa 1",
    val visible: Boolean = true,
    val locked: Boolean = false
)

enum class PaperTemplate(val label: String) {
    BLANK("Blanco"),
    LINED("Rayas"),
    GRID("Cuadros"),
    DOTTED("Puntos")
}

enum class TemplateSpacing(val label: String, val stepDp: Float) {
    COMPACT("Estrecho", 20f),
    STANDARD("Estándar", 28f),
    WIDE("Amplio", 38f),
    EXTRA_WIDE("Muy amplio", 50f)
}

enum class CompanionApp(val label: String, val packageName: String?) {
    OBSIDIAN("Obsidian", "md.obsidian"),
    JOPLIN("Joplin", "net.cozic.joplin"),
    UPNOTE("UpNote", "com.getupnote.android"),
    GENERAL("Compartir / Archivo", null)
}

enum class InkEngineMode(val label: String, val description: String) {
    AUTO(
        "Automático",
        "Bigme E-Ink Nativo en Bigme · Front-Buffer en Samsung/Android"
    ),
    DIRECT_SURFACE(
        "Direct Surface (E-Ink rápido)",
        "Superficie directa con recorte parcial (ideal para Bigme y dispositivos E-Ink ligeros)"
    ),
    BIGME_NATIVE(
        "Bigme E-Ink Nativo",
        "Canal EPD del fabricante (respaldo automático a Direct Surface si Android 14 lo bloquea)"
    ),
    FRONT_BUFFER(
        "Front-Buffer Android",
        "Búfer frontal GPU (API 29+, ideal para OLED/LCD de 60–120 Hz)"
    ),
    CANVAS_INCREMENTAL(
        "Canvas Incremental",
        "Renderizado por capas incremental compatible con todos los dispositivos"
    )
}

enum class PalmRejectionMode(val label: String, val description: String) {
    SMART(
        "Inteligente",
        "Rechaza palmas y bloquea movimiento accidental durante/tras escribir con stylus"
    ),
    STYLUS_ONLY(
        "Solo Stylus (Máx. palma)",
        "Solo dibuja con lápiz; bloquea palma/1 dedo y permite mover/zoom solo con 2 dedos"
    ),
    OFF(
        "Desactivado",
        "Permite dibujar libremente con dedo o stylus"
    )
}

data class StrokeTuning(
    val smoothingPercent: Int = 0,
    val stabilizationPercent: Int = 0,
    val usePressure: Boolean = true
)

data class StrokePoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 1f,
    val tilt: Float = 0f,
    val orientation: Float = 0f,
    val timestampMs: Long = 0L
)

data class InkStroke(
    val id: String = UUID.randomUUID().toString(),
    val points: List<StrokePoint>,
    val colorArgb: Long,
    val widthDp: Float,
    val usePressure: Boolean = true,
    val penStyle: PenStyle = PenStyle.PEN,
    val nibAngleDeg: Float = 40f,
    val opacity: Float = 1f,
    val isHighlighter: Boolean = false,
    val highlighterTip: HighlighterTip = HighlighterTip.ROUND,
    val brushStyle: ArtisticBrushStyle? = null,
    val layerId: String? = null,
    val smoothingPercent: Int = 15,
    val rawPoints: List<StrokePoint>? = null,
    val brushSnapshot: BrushDefinition? = null,
    val brushEngineVersion: Int = BrushDefinition.CURRENT_ENGINE_VERSION
) {
    val cachedBounds: StrokeBounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        computeBounds()
    }

    fun translated(dx: Float, dy: Float): InkStroke =
        copy(
            points = points.map { StrokePoint(it.x + dx, it.y + dy, it.pressure) },
            rawPoints = rawPoints?.map { StrokePoint(it.x + dx, it.y + dy, it.pressure) }
        )

    fun boundingBox(): StrokeBounds = cachedBounds

    private fun computeBounds(): StrokeBounds {
        if (points.isEmpty()) return StrokeBounds(0f, 0f, 0f, 0f)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (pt in points) {
            if (pt.x < minX) minX = pt.x
            if (pt.y < minY) minY = pt.y
            if (pt.x > maxX) maxX = pt.x
            if (pt.y > maxY) maxY = pt.y
        }
        val pad = widthDp * 1.8f + 8f
        return StrokeBounds(minX - pad, minY - pad, maxX + pad, maxY + pad)
    }
}

data class StrokeBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun intersects(other: StrokeBounds): Boolean {
        return left <= other.right && right >= other.left &&
            top <= other.bottom && bottom >= other.top
    }

    fun contains(x: Float, y: Float): Boolean {
        return x in left..right && y in top..bottom
    }
}

/**
 * Imported gallery/file image embedded onto a page (positionable, scalable, removable,
 * rendered behind ink so the user can annotate directly over diagrams and photos).
 */
data class PageImage(
    val id: String = UUID.randomUUID().toString(),
    val localFilePath: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val embeddedPngBase64: String? = null,
    val layerId: String? = null
) {
    fun bounds(): StrokeBounds = StrokeBounds(x, y, x + width, y + height)

    fun translated(dx: Float, dy: Float): PageImage = copy(x = x + dx, y = y + dy)

    fun scaledAroundCenter(factor: Float): PageImage {
        val cx = x + width * 0.5f
        val cy = y + height * 0.5f
        val newW = (width * factor).coerceIn(64f, 4000f)
        val newH = (height * factor).coerceIn(64f, 4000f)
        return copy(x = cx - newW * 0.5f, y = cy - newH * 0.5f, width = newW, height = newH)
    }
}

data class DocumentPage(
    val id: String = UUID.randomUUID().toString(),
    val strokes: List<InkStroke> = emptyList(),
    val images: List<PageImage> = emptyList(),
    val layers: List<CanvasLayer> = listOf(CanvasLayer(id = DEFAULT_LAYER_ID, name = "Capa 1")),
    val activeLayerId: String = DEFAULT_LAYER_ID,
    val template: PaperTemplate = PaperTemplate.LINED,
    val templateSpacing: TemplateSpacing = TemplateSpacing.STANDARD,
    val templateColorArgb: Long = DEFAULT_TEMPLATE_COLOR_ARGB,
    val templateOpacity: Float = 0.75f,
    val pageWidthPx: Float = 0f,
    val pageHeightPx: Float = 0f
) {
    fun resolvedLayers(): List<CanvasLayer> =
        layers.ifEmpty { listOf(CanvasLayer(id = DEFAULT_LAYER_ID, name = "Capa 1")) }

    fun activeLayer(): CanvasLayer {
        val list = resolvedLayers()
        return list.firstOrNull { it.id == activeLayerId } ?: list.last()
    }

    fun resolveLayerId(rawLayerId: String?): String {
        val list = resolvedLayers()
        return if (rawLayerId != null && list.any { it.id == rawLayerId }) {
            rawLayerId
        } else {
            list.first().id
        }
    }

    fun isLayerEditable(rawLayerId: String?): Boolean {
        val list = resolvedLayers()
        val targetId = resolveLayerId(rawLayerId)
        val layer = list.firstOrNull { it.id == targetId } ?: return true
        return layer.visible && !layer.locked
    }

    companion object {
        const val DEFAULT_LAYER_ID: String = "layer_default"
        const val DEFAULT_TEMPLATE_COLOR_ARGB: Long = 0xFFCBD5E1L
        val TEMPLATE_COLOR_SWATCHES: List<Long> = listOf(
            0xFFCBD5E1L,
            0xFF94A3B8L,
            0xFF475569L,
            0xFF93C5FDL,
            0xFF86EFACL,
            0xFFFCA5A5L
        )
    }
}

data class InkDocumentSnapshot(
    val pages: List<DocumentPage>,
    val currentPageIndex: Int
)

/**
 * Color family descriptor for the "Figura 1" two-step spectrum color picker:
 * Tap a primary hue bar block -> reveals a full 2D grid of brightness & saturation shades
 * so users on both Kaleido 3 E-Ink and OLED displays can pick light, vivid, cyan/turquoise,
 * pastel, or dark shades with 1 tap (zero sliders).
 */
data class ColorFamily(
    val id: String,
    val label: String,
    val barColorArgb: Long,
    val spectrumGrid: List<Long> // 24 shades (4 rows x 6 cols) or 12 shades for neutrals
)

data class PenConfig(
    val penStyle: PenStyle = PenStyle.PEN,
    val nibAngleDeg: Float = 40f,
    val selectedWidthIndex: Int = 1,
    val widthPresetsDp: List<Float> = listOf(2.0f, 4.5f, 9.0f),
    val selectedColorIndex: Int = 0,
    val paletteColorsArgb: List<Long> = DEFAULT_PALETTE_ARGB,
    val highlighterWidthDp: Float = 16.0f,
    val highlighterColorArgb: Long = DEFAULT_HIGHLIGHTER_PALETTE[0],
    val highlighterOpacity: Float = 0.35f,
    val highlighterTip: HighlighterTip = HighlighterTip.ROUND,
    val brushStyle: ArtisticBrushStyle = ArtisticBrushStyle.CHARCOAL,
    val brushWidthDp: Float = 14.0f,
    val brushColorArgb: Long = 0xFF1F2937L,
    val brushOpacity: Float = 0.85f,
    val activeBrushPresetId: String = BuiltInBrushes.ID_CHARCOAL,
    val brushPresets: List<BrushDefinition> = BuiltInBrushes.ALL,
    val toolTunings: Map<String, StrokeTuning> = DEFAULT_TOOL_TUNINGS
) {
    val activeWidthDp: Float
        get() = widthPresetsDp.getOrElse(selectedWidthIndex) { 4.5f }

    val activeColorArgb: Long
        get() = paletteColorsArgb.getOrElse(selectedColorIndex) { DEFAULT_PALETTE_ARGB[0] }

    fun activeBrushPreset(): BrushDefinition =
        brushPresets.firstOrNull { it.id == activeBrushPresetId }
            ?: BuiltInBrushes.fromLegacyStyle(brushStyle)

    fun tuningForKey(key: String): StrokeTuning =
        toolTunings[key] ?: DEFAULT_TOOL_TUNINGS[key] ?: StrokeTuning()

    fun activePenTuning(): StrokeTuning = tuningForKey(penKey(penStyle))

    fun activeBrushTuning(): StrokeTuning = tuningForKey(brushKey(brushStyle))

    fun highlighterTuning(): StrokeTuning = tuningForKey(KEY_HIGHLIGHTER)

    companion object {
        const val KEY_HIGHLIGHTER = "HIGHLIGHTER"
        fun penKey(style: PenStyle): String = "PEN_${style.name}"
        fun brushKey(style: ArtisticBrushStyle): String = "BRUSH_${style.name}"

        val ALL_TUNING_KEYS: List<String> =
            PenStyle.entries.map { penKey(it) } +
                ArtisticBrushStyle.entries.map { brushKey(it) } +
                listOf(KEY_HIGHLIGHTER)

        val DEFAULT_TOOL_TUNINGS: Map<String, StrokeTuning> = mapOf(
            penKey(PenStyle.PEN) to StrokeTuning(smoothingPercent = 0, stabilizationPercent = 0, usePressure = true),
            penKey(PenStyle.PENCIL) to StrokeTuning(smoothingPercent = 0, stabilizationPercent = 0, usePressure = true),
            penKey(PenStyle.CALLIGRAPHY) to StrokeTuning(smoothingPercent = 10, stabilizationPercent = 0, usePressure = true),
            brushKey(ArtisticBrushStyle.CHARCOAL) to StrokeTuning(smoothingPercent = 10, stabilizationPercent = 5, usePressure = true),
            brushKey(ArtisticBrushStyle.WATERCOLOR) to StrokeTuning(smoothingPercent = 15, stabilizationPercent = 5, usePressure = true),
            brushKey(ArtisticBrushStyle.INK_BRUSH) to StrokeTuning(smoothingPercent = 10, stabilizationPercent = 5, usePressure = true),
            brushKey(ArtisticBrushStyle.SOFT_PASTEL) to StrokeTuning(smoothingPercent = 10, stabilizationPercent = 5, usePressure = true),
            KEY_HIGHLIGHTER to StrokeTuning(smoothingPercent = 5, stabilizationPercent = 0, usePressure = false)
        )
        val DEFAULT_PALETTE_ARGB: List<Long> = listOf(
            0xFF111111L, // Negro
            0xFF1D4ED8L, // Azul
            0xFFDC2626L, // Rojo
            0xFF15803DL, // Verde
            0xFFEA580CL  // Naranja
        )

        val DEFAULT_PALETTE_NAMES: List<String> = listOf(
            "Negro",
            "Azul",
            "Rojo",
            "Verde",
            "Naranja"
        )

        val DEFAULT_HIGHLIGHTER_PALETTE: List<Long> = listOf(
            0xFFFACC15L, // Amarillo
            0xFF4ADE80L, // Verde lima
            0xFF38BDF8L, // Celeste
            0xFFFB7185L, // Rosa
            0xFFFB923CL  // Naranja
        )

        /**
         * "Figura 1" hue bar + per-family 2D tone/saturation grids designed for clear visual
         * differentiation on both Kaleido 3 color E-Ink and Samsung OLED screens.
         */
        val SPECTRUM_FAMILIES: List<ColorFamily> = listOf(
            ColorFamily(
                id = "neutral",
                label = "Grises",
                barColorArgb = 0xFF111111L,
                spectrumGrid = listOf(
                    // Row 1: Pure grayscale ramp (matches Figura 1!)
                    0xFF000000L, 0xFF333333L, 0xFF666666L, 0xFF999999L, 0xFFCCCCCCL, 0xFFFFFFFFL,
                    // Row 2: Warm & cool dark neutrals (sepia / slate / charcoal)
                    0xFF1E293BL, 0xFF475569L, 0xFF94A3B8L, 0xFF451A03L, 0xFF78350FL, 0xFFA16207L
                )
            ),
            ColorFamily(
                id = "red",
                label = "Rojo",
                barColorArgb = 0xFFEF4444L,
                spectrumGrid = listOf(
                    0xFFFECACAL, 0xFFFCA5A5L, 0xFFF87171L, 0xFFFB7185L, 0xFFFDA4AFL, 0xFFFFE4E6L,
                    0xFFEF4444L, 0xFFDC2626L, 0xFFE11D48L, 0xFFF43F5EL, 0xFFFF2D55L, 0xFFFF5252L,
                    0xFFB91C1CL, 0xFF991B1BL, 0xFFBE123CL, 0xFF9F1239L, 0xFF7F1D1DL, 0xFF5C0B0BL
                )
            ),
            ColorFamily(
                id = "orange",
                label = "Naranja",
                barColorArgb = 0xFFF97316L,
                spectrumGrid = listOf(
                    0xFFFFEDD5L, 0xFFFED7AAL, 0xFFFDBA74L, 0xFFFB923CL, 0xFFFCA311L, 0xFFFFB703L,
                    0xFFF97316L, 0xFFEA580CL, 0xFFFF6D00L, 0xFFFF5722L, 0xFFD97706L, 0xFFF59E0BL,
                    0xFFC2410CL, 0xFF9A3412L, 0xFF7C2D12L, 0xFF92400EL, 0xFF78350FL, 0xFF431407L
                )
            ),
            ColorFamily(
                id = "yellow",
                label = "Amarillo",
                barColorArgb = 0xFFFACC15L,
                spectrumGrid = listOf(
                    0xFFFEF9C3L, 0xFFFEF08AL, 0xFFFDE047L, 0xFFFACC15L, 0xFFFFEE58L, 0xFFFFF59DL,
                    0xFFEAB308L, 0xFFF59E0BL, 0xFFFFD600L, 0xFFD4E157L, 0xFFC0CA33L, 0xFFCDDC39L,
                    0xFFCA8A04L, 0xFFA16207L, 0xFF854D0EL, 0xFF9E9D24L, 0xFF827717L, 0xFF422006L
                )
            ),
            ColorFamily(
                id = "green",
                label = "Verde",
                barColorArgb = 0xFF22C55EL,
                spectrumGrid = listOf(
                    0xFFDCFCE7L, 0xFFBBF7D0L, 0xFF86EFACL, 0xFF4ADE80L, 0xFFA3E635L, 0xFFBEF264L,
                    0xFF22C55EL, 0xFF16A34AL, 0xFF10B981L, 0xFF34D399L, 0xFF84CC16L, 0xFF65A30DL,
                    0xFF15803DL, 0xFF166534L, 0xFF047857L, 0xFF065F46L, 0xFF4D7C0FL, 0xFF14532DL
                )
            ),
            ColorFamily(
                id = "cyan",
                label = "Cian / Turquesa",
                barColorArgb = 0xFF06B6D4L,
                spectrumGrid = listOf(
                    0xFFCFFAFEL, 0xFFA5F3FCL, 0xFF67E8F9L, 0xFF5EEAD4L, 0xFF99F6E4L, 0xFF7DD3FCL,
                    0xFF22D3EEL, 0xFF06B6D4L, 0xFF14B8A6L, 0xFF2DD4BFL, 0xFF00BCD4L, 0xFF38BDF8L,
                    0xFF0891B2L, 0xFF0E7490L, 0xFF0D9488L, 0xFF0F766EL, 0xFF0284C7L, 0xFF155E75L
                )
            ),
            ColorFamily(
                id = "blue",
                label = "Azul",
                barColorArgb = 0xFF2563EBL,
                spectrumGrid = listOf(
                    0xFFDBEAFEL, 0xFFBFDBFEL, 0xFF93C5FDL, 0xFF60A5FAL, 0xFF818CF8L, 0xFFA5B4FCL,
                    0xFF3B82F6L, 0xFF2563EBL, 0xFF1D4ED8L, 0xFF0EA5E9L, 0xFF4F46E5L, 0xFF6366F1L,
                    0xFF1E40AFL, 0xFF1E3A8AL, 0xFF172554L, 0xFF0369A1L, 0xFF3730A3L, 0xFF0C4A6EL
                )
            ),
            ColorFamily(
                id = "purple",
                label = "Morado",
                barColorArgb = 0xFF9333EAL,
                spectrumGrid = listOf(
                    0xFFF3E8FFL, 0xFFE9D5FFL, 0xFFD8B4FEL, 0xFFC084FCL, 0xFFA78BFAL, 0xFFC4B5FDL,
                    0xFFA855F7L, 0xFF9333EAL, 0xFF8B5CF6L, 0xFF7C3AEDL, 0xFFC026D3L, 0xFFD946EFL,
                    0xFF7E22CEL, 0xFF6B21A8L, 0xFF581C87L, 0xFF5B21B6L, 0xFF86198FL, 0xFF3B0764L
                )
            ),
            ColorFamily(
                id = "pink",
                label = "Rosa",
                barColorArgb = 0xFFEC4899L,
                spectrumGrid = listOf(
                    0xFFFCE7F3L, 0xFFFBCFE8L, 0xFFF9A8D4L, 0xFFF472B6L, 0xFFF0ABFCL, 0xFFE879F9L,
                    0xFFEC4899L, 0xFFDB2777L, 0xFFFF4081L, 0xFFF43F5EL, 0xFFD946EFL, 0xFFE11D48L,
                    0xFFBE185DL, 0xFF9D174DL, 0xFF831843L, 0xFFA21CAFL, 0xFF701A75L, 0xFF500724L
                )
            )
        )
    }
}

enum class SyncBadgeState(val label: String) {
    UNSAVED("Sin guardar"),
    LOCAL_ONLY("Guardado local"),
    SAVED_IN_SYNC_FOLDER("En carpeta Syncthing"),
    CONFLICT_DETECTED("Conflicto")
}

data class AppPreferencesState(
    val penConfig: PenConfig = PenConfig(),
    val eInkOptimized: Boolean = true,
    val highContrastTheme: Boolean = false,
    val monochromeMode: Boolean = false,
    val toolbarSize: ToolbarSize = ToolbarSize.NORMAL,
    val language: AppLanguage = AppLanguage.SPANISH,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val palmRejectionMode: PalmRejectionMode = PalmRejectionMode.SMART,
    val touchInputMode: TouchInputMode = TouchInputMode.STYLUS,
    val eraserMode: EraserMode = EraserMode.WHOLE_STROKE,
    val preferredCompanion: CompanionApp = CompanionApp.OBSIDIAN,
    val obsidianVaultTreeUri: String? = null,
    val syncthingFolderTreeUri: String? = null,
    val localExportFolderTreeUri: String? = null,
    val includeTemplateInExport: Boolean = true,
    val pressureSensitivity: Boolean = true,
    val inkEngineMode: InkEngineMode = InkEngineMode.AUTO,
    val frontBufferEnabled: Boolean = true,
    val motionPredictionEnabled: Boolean = true,
    val showPerformanceHud: Boolean = false,
    val showRawStrokeDiagnostic: Boolean = false,
    val defaultTemplate: PaperTemplate = PaperTemplate.LINED,
    val defaultSpacing: TemplateSpacing = TemplateSpacing.STANDARD
)
