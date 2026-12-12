package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.engine.DeviceCapabilities
import com.example.model.AppLanguage
import com.example.model.AppPreferencesState
import com.example.model.AppThemeMode
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BuiltInBrushes
import com.example.model.CompanionApp
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkEngineMode
import com.example.model.PalmRejectionMode
import com.example.model.PaperTemplate
import com.example.model.PenConfig
import com.example.model.PenStyle
import com.example.model.StrokeTuning
import com.example.model.TemplateSpacing
import com.example.model.ToolbarSize
import com.example.model.TouchInputMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "inknote_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val PEN_STYLE = stringPreferencesKey("pen_style")
        val NIB_ANGLE = floatPreferencesKey("nib_angle_deg")
        val SELECTED_WIDTH_INDEX = intPreferencesKey("selected_width_index")
        val WIDTH_0 = floatPreferencesKey("width_0")
        val WIDTH_1 = floatPreferencesKey("width_1")
        val WIDTH_2 = floatPreferencesKey("width_2")

        val SELECTED_COLOR_INDEX = intPreferencesKey("selected_color_index")
        val COLOR_0 = longPreferencesKey("color_0")
        val COLOR_1 = longPreferencesKey("color_1")
        val COLOR_2 = longPreferencesKey("color_2")
        val COLOR_3 = longPreferencesKey("color_3")
        val COLOR_4 = longPreferencesKey("color_4")
        val HIGHLIGHTER_WIDTH = floatPreferencesKey("highlighter_width")
        val HIGHLIGHTER_COLOR = longPreferencesKey("highlighter_color")
        val HIGHLIGHTER_OPACITY = floatPreferencesKey("highlighter_opacity")
        val HIGHLIGHTER_TIP = stringPreferencesKey("highlighter_tip")
        val BRUSH_STYLE = stringPreferencesKey("brush_style")
        val BRUSH_WIDTH = floatPreferencesKey("brush_width")
        val BRUSH_COLOR = longPreferencesKey("brush_color")
        val BRUSH_OPACITY = floatPreferencesKey("brush_opacity")
        val ACTIVE_BRUSH_PRESET_ID = stringPreferencesKey("active_brush_preset_id")
        val BRUSH_PRESETS_JSON = stringPreferencesKey("brush_presets_json")

        val EINK_OPTIMIZED = booleanPreferencesKey("eink_optimized")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast_theme")
        val MONOCHROME_MODE = booleanPreferencesKey("monochrome_mode")
        val TOOLBAR_SIZE = stringPreferencesKey("toolbar_size")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PALM_REJECTION = stringPreferencesKey("palm_rejection_mode")
        val TOUCH_INPUT_MODE = stringPreferencesKey("touch_input_mode")
        val ERASER_MODE = stringPreferencesKey("eraser_mode")
        val PREFERRED_COMPANION = stringPreferencesKey("preferred_companion")
        val OBSIDIAN_VAULT_URI = stringPreferencesKey("obsidian_vault_uri")
        val SYNCTHING_FOLDER_URI = stringPreferencesKey("syncthing_folder_uri")
        val LOCAL_EXPORT_FOLDER_URI = stringPreferencesKey("local_export_folder_uri")
        val INCLUDE_TEMPLATE_EXPORT = booleanPreferencesKey("include_template_export")
        val PRESSURE_SENSITIVITY = booleanPreferencesKey("pressure_sensitivity")
        val INK_ENGINE_MODE = stringPreferencesKey("ink_engine_mode")
        val FRONT_BUFFER_ENABLED = booleanPreferencesKey("front_buffer_enabled")
        val MOTION_PREDICTION_ENABLED = booleanPreferencesKey("motion_prediction_enabled")
        val SHOW_PERFORMANCE_HUD = booleanPreferencesKey("show_performance_hud")
        val SHOW_RAW_STROKE_DIAGNOSTIC = booleanPreferencesKey("show_raw_stroke_diagnostic")
        val DEFAULT_TEMPLATE = stringPreferencesKey("default_template")
        val DEFAULT_SPACING = stringPreferencesKey("default_spacing")

        fun smoothingKey(toolKey: String) = intPreferencesKey("tuning_smooth_$toolKey")
        fun stabilizationKey(toolKey: String) = intPreferencesKey("tuning_stab_$toolKey")
        fun pressureKey(toolKey: String) = booleanPreferencesKey("tuning_press_$toolKey")
    }

    val preferencesFlow: Flow<AppPreferencesState> = context.dataStore.data.map { prefs ->
        val widths = listOf(
            prefs[Keys.WIDTH_0] ?: 2.0f,
            prefs[Keys.WIDTH_1] ?: 4.5f,
            prefs[Keys.WIDTH_2] ?: 9.0f
        )
        val defaults = PenConfig.DEFAULT_PALETTE_ARGB
        val colors = listOf(
            prefs[Keys.COLOR_0] ?: defaults[0],
            prefs[Keys.COLOR_1] ?: defaults[1],
            prefs[Keys.COLOR_2] ?: defaults[2],
            prefs[Keys.COLOR_3] ?: defaults[3],
            prefs[Keys.COLOR_4] ?: defaults[4]
        )
        val penStyle = PenStyle.entries.firstOrNull {
            it.name == prefs[Keys.PEN_STYLE]
        } ?: PenStyle.PEN
        val globalPressureDefault = prefs[Keys.PRESSURE_SENSITIVITY] ?: true
        val toolTunings = buildMap {
            for (toolKey in PenConfig.ALL_TUNING_KEYS) {
                val def = PenConfig.DEFAULT_TOOL_TUNINGS[toolKey] ?: StrokeTuning()
                val smooth = (prefs[Keys.smoothingKey(toolKey)] ?: def.smoothingPercent).coerceIn(0, 100)
                val stab = (prefs[Keys.stabilizationKey(toolKey)] ?: def.stabilizationPercent).coerceIn(0, 100)
                val press = prefs[Keys.pressureKey(toolKey)] ?: if (toolKey == PenConfig.KEY_HIGHLIGHTER) false else globalPressureDefault
                put(toolKey, StrokeTuning(smoothingPercent = smooth, stabilizationPercent = stab, usePressure = press))
            }
        }
        val savedPresets = BrushDefinition.deserializeList(prefs[Keys.BRUSH_PRESETS_JSON])
        val mergedPresets = if (savedPresets.isEmpty()) {
            BuiltInBrushes.ALL
        } else {
            val savedById = savedPresets.associateBy { it.id }
            val builtIns = BuiltInBrushes.ALL.map { factory -> savedById[factory.id] ?: factory }
            val customOnly = savedPresets.filter { !it.isBuiltIn && BuiltInBrushes.forId(it.id) == null }
            builtIns + customOnly
        }
        val activePresetId = prefs[Keys.ACTIVE_BRUSH_PRESET_ID]
            ?.takeIf { id -> mergedPresets.any { it.id == id } }
            ?: BuiltInBrushes.ID_CHARCOAL
        val activePreset = mergedPresets.firstOrNull { it.id == activePresetId } ?: BuiltInBrushes.ALL.first()
        val penConfig = PenConfig(
            penStyle = penStyle,
            nibAngleDeg = (prefs[Keys.NIB_ANGLE] ?: 40f).coerceIn(15f, 75f),
            selectedWidthIndex = (prefs[Keys.SELECTED_WIDTH_INDEX] ?: 1).coerceIn(0, 2),
            widthPresetsDp = widths,
            selectedColorIndex = (prefs[Keys.SELECTED_COLOR_INDEX] ?: 0).coerceIn(0, 4),
            paletteColorsArgb = colors,
            highlighterWidthDp = (prefs[Keys.HIGHLIGHTER_WIDTH] ?: 16.0f).coerceIn(6f, 40f),
            highlighterColorArgb = prefs[Keys.HIGHLIGHTER_COLOR] ?: PenConfig.DEFAULT_HIGHLIGHTER_PALETTE[0],
            highlighterOpacity = (prefs[Keys.HIGHLIGHTER_OPACITY] ?: 0.35f).coerceIn(0.15f, 0.70f),
            highlighterTip = HighlighterTip.entries.firstOrNull {
                it.name == prefs[Keys.HIGHLIGHTER_TIP]
            } ?: HighlighterTip.ROUND,
            brushStyle = activePreset.kind.toLegacyArtisticStyle() ?: ArtisticBrushStyle.entries.firstOrNull {
                it.name == prefs[Keys.BRUSH_STYLE]
            } ?: ArtisticBrushStyle.CHARCOAL,
            brushWidthDp = (prefs[Keys.BRUSH_WIDTH] ?: activePreset.baseSizeDp).coerceIn(1.5f, 52f),
            brushColorArgb = prefs[Keys.BRUSH_COLOR] ?: activePreset.colorArgb,
            brushOpacity = (prefs[Keys.BRUSH_OPACITY] ?: activePreset.opacity).coerceIn(0.10f, 1.0f),
            activeBrushPresetId = activePresetId,
            brushPresets = mergedPresets,
            toolTunings = toolTunings
        )
        val highContrastLegacy = prefs[Keys.HIGH_CONTRAST] ?: false
        val themeMode = AppThemeMode.entries.firstOrNull {
            it.name == prefs[Keys.THEME_MODE]
        } ?: if (highContrastLegacy) AppThemeMode.EINK_HIGH_CONTRAST else AppThemeMode.LIGHT
        val defaultTouchMode = if (DeviceCapabilities.detect().isBigmeDevice) {
            TouchInputMode.STYLUS
        } else {
            TouchInputMode.FINGER
        }
        AppPreferencesState(
            penConfig = penConfig,
            eInkOptimized = prefs[Keys.EINK_OPTIMIZED] ?: true,
            highContrastTheme = themeMode == AppThemeMode.EINK_HIGH_CONTRAST,
            monochromeMode = prefs[Keys.MONOCHROME_MODE] ?: false,
            toolbarSize = ToolbarSize.entries.firstOrNull {
                it.name == prefs[Keys.TOOLBAR_SIZE]
            } ?: ToolbarSize.NORMAL,
            language = AppLanguage.entries.firstOrNull {
                it.name == prefs[Keys.APP_LANGUAGE]
            } ?: AppLanguage.SPANISH,
            themeMode = themeMode,
            palmRejectionMode = PalmRejectionMode.entries.firstOrNull {
                it.name == prefs[Keys.PALM_REJECTION]
            } ?: PalmRejectionMode.SMART,
            touchInputMode = TouchInputMode.entries.firstOrNull {
                it.name == prefs[Keys.TOUCH_INPUT_MODE]
            } ?: defaultTouchMode,
            eraserMode = EraserMode.entries.firstOrNull {
                it.name == prefs[Keys.ERASER_MODE]
            } ?: EraserMode.WHOLE_STROKE,
            preferredCompanion = CompanionApp.entries.firstOrNull {
                it.name == prefs[Keys.PREFERRED_COMPANION]
            } ?: CompanionApp.OBSIDIAN,
            obsidianVaultTreeUri = prefs[Keys.OBSIDIAN_VAULT_URI],
            syncthingFolderTreeUri = prefs[Keys.SYNCTHING_FOLDER_URI],
            localExportFolderTreeUri = prefs[Keys.LOCAL_EXPORT_FOLDER_URI],
            includeTemplateInExport = prefs[Keys.INCLUDE_TEMPLATE_EXPORT] ?: true,
            pressureSensitivity = globalPressureDefault,
            inkEngineMode = InkEngineMode.entries.firstOrNull {
                it.name == prefs[Keys.INK_ENGINE_MODE]
            } ?: InkEngineMode.AUTO,
            frontBufferEnabled = prefs[Keys.FRONT_BUFFER_ENABLED] ?: true,
            motionPredictionEnabled = prefs[Keys.MOTION_PREDICTION_ENABLED] ?: true,
            showPerformanceHud = prefs[Keys.SHOW_PERFORMANCE_HUD] ?: false,
            showRawStrokeDiagnostic = prefs[Keys.SHOW_RAW_STROKE_DIAGNOSTIC] ?: false,
            defaultTemplate = PaperTemplate.entries.firstOrNull {
                it.name == prefs[Keys.DEFAULT_TEMPLATE]
            } ?: PaperTemplate.LINED,
            defaultSpacing = TemplateSpacing.entries.firstOrNull {
                it.name == prefs[Keys.DEFAULT_SPACING]
            } ?: TemplateSpacing.STANDARD
        )
    }

    suspend fun setPenStyle(style: PenStyle) {
        context.dataStore.edit { it[Keys.PEN_STYLE] = style.name }
    }

    suspend fun setNibAngleDeg(angleDeg: Float) {
        context.dataStore.edit { it[Keys.NIB_ANGLE] = angleDeg.coerceIn(15f, 75f) }
    }

    suspend fun selectWidthIndex(index: Int) {
        context.dataStore.edit { it[Keys.SELECTED_WIDTH_INDEX] = index.coerceIn(0, 2) }
    }

    suspend fun updateWidthPreset(index: Int, widthDp: Float) {
        val clamped = widthDp.coerceIn(1f, 28f)
        context.dataStore.edit { prefs ->
            when (index) {
                0 -> prefs[Keys.WIDTH_0] = clamped
                1 -> prefs[Keys.WIDTH_1] = clamped
                2 -> prefs[Keys.WIDTH_2] = clamped
            }
        }
    }

    suspend fun selectColorIndex(index: Int) {
        context.dataStore.edit { it[Keys.SELECTED_COLOR_INDEX] = index.coerceIn(0, 4) }
    }

    suspend fun updatePaletteColor(index: Int, argb: Long) {
        context.dataStore.edit { prefs ->
            when (index) {
                0 -> prefs[Keys.COLOR_0] = argb
                1 -> prefs[Keys.COLOR_1] = argb
                2 -> prefs[Keys.COLOR_2] = argb
                3 -> prefs[Keys.COLOR_3] = argb
                4 -> prefs[Keys.COLOR_4] = argb
            }
        }
    }

    suspend fun resetPaletteToDefaults() {
        val d = PenConfig.DEFAULT_PALETTE_ARGB
        context.dataStore.edit { prefs ->
            prefs[Keys.COLOR_0] = d[0]
            prefs[Keys.COLOR_1] = d[1]
            prefs[Keys.COLOR_2] = d[2]
            prefs[Keys.COLOR_3] = d[3]
            prefs[Keys.COLOR_4] = d[4]
        }
    }

    suspend fun setEInkOptimized(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EINK_OPTIMIZED] = enabled }
    }

    suspend fun setHighlighterWidth(widthDp: Float) {
        context.dataStore.edit { it[Keys.HIGHLIGHTER_WIDTH] = widthDp.coerceIn(6f, 40f) }
    }

    suspend fun setHighlighterColor(argb: Long) {
        context.dataStore.edit { it[Keys.HIGHLIGHTER_COLOR] = argb }
    }

    suspend fun setHighlighterOpacity(opacity: Float) {
        context.dataStore.edit { it[Keys.HIGHLIGHTER_OPACITY] = opacity.coerceIn(0.15f, 0.70f) }
    }

    suspend fun setHighlighterTip(tip: HighlighterTip) {
        context.dataStore.edit { it[Keys.HIGHLIGHTER_TIP] = tip.name }
    }

    suspend fun setHighContrastTheme(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.HIGH_CONTRAST] = enabled
            it[Keys.THEME_MODE] = if (enabled) AppThemeMode.EINK_HIGH_CONTRAST.name else AppThemeMode.LIGHT.name
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit {
            it[Keys.THEME_MODE] = mode.name
            it[Keys.HIGH_CONTRAST] = (mode == AppThemeMode.EINK_HIGH_CONTRAST)
        }
    }

    suspend fun setTouchInputMode(mode: TouchInputMode) {
        context.dataStore.edit { it[Keys.TOUCH_INPUT_MODE] = mode.name }
    }

    suspend fun setEraserMode(mode: EraserMode) {
        context.dataStore.edit { it[Keys.ERASER_MODE] = mode.name }
    }

    suspend fun setPalmRejectionMode(mode: PalmRejectionMode) {
        context.dataStore.edit { it[Keys.PALM_REJECTION] = mode.name }
    }

    suspend fun setPreferredCompanion(app: CompanionApp) {
        context.dataStore.edit { it[Keys.PREFERRED_COMPANION] = app.name }
    }

    suspend fun setObsidianVaultTreeUri(uriString: String?) {
        context.dataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.OBSIDIAN_VAULT_URI)
            } else {
                prefs[Keys.OBSIDIAN_VAULT_URI] = uriString
            }
        }
    }

    suspend fun setSyncthingFolderTreeUri(uriString: String?) {
        context.dataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.SYNCTHING_FOLDER_URI)
            } else {
                prefs[Keys.SYNCTHING_FOLDER_URI] = uriString
            }
        }
    }

    suspend fun setIncludeTemplateInExport(include: Boolean) {
        context.dataStore.edit { it[Keys.INCLUDE_TEMPLATE_EXPORT] = include }
    }

    suspend fun setPressureSensitivity(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRESSURE_SENSITIVITY] = enabled }
    }

    suspend fun setInkEngineMode(mode: InkEngineMode) {
        context.dataStore.edit { it[Keys.INK_ENGINE_MODE] = mode.name }
    }

    suspend fun setFrontBufferEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FRONT_BUFFER_ENABLED] = enabled }
    }

    suspend fun setMotionPredictionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MOTION_PREDICTION_ENABLED] = enabled }
    }

    suspend fun setShowPerformanceHud(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_PERFORMANCE_HUD] = enabled }
    }

    suspend fun setDefaultTemplate(template: PaperTemplate, spacing: TemplateSpacing) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_TEMPLATE] = template.name
            prefs[Keys.DEFAULT_SPACING] = spacing.name
        }
    }

    suspend fun setBrushStyle(style: ArtisticBrushStyle) {
        context.dataStore.edit { it[Keys.BRUSH_STYLE] = style.name }
    }

    suspend fun setBrushWidth(widthDp: Float) {
        context.dataStore.edit { it[Keys.BRUSH_WIDTH] = widthDp.coerceIn(1.5f, 52f) }
    }

    suspend fun setBrushColor(argb: Long) {
        context.dataStore.edit { it[Keys.BRUSH_COLOR] = argb }
    }

    suspend fun setBrushOpacity(opacity: Float) {
        context.dataStore.edit { it[Keys.BRUSH_OPACITY] = opacity.coerceIn(0.10f, 1.0f) }
    }

    suspend fun selectBrushPresetAtomic(
        presetId: String,
        legacyStyle: ArtisticBrushStyle,
        widthDp: Float,
        colorArgb: Long,
        opacity: Float
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_BRUSH_PRESET_ID] = presetId
            prefs[Keys.BRUSH_STYLE] = legacyStyle.name
            prefs[Keys.BRUSH_WIDTH] = widthDp.coerceIn(1.5f, 52f)
            prefs[Keys.BRUSH_COLOR] = colorArgb
            prefs[Keys.BRUSH_OPACITY] = opacity.coerceIn(0.10f, 1.0f)
        }
    }

    suspend fun saveActiveBrushStateAtomic(
        presets: List<BrushDefinition>,
        widthDp: Float,
        colorArgb: Long,
        opacity: Float
    ) {
        val serialized = BrushDefinition.serializeList(presets)
        context.dataStore.edit { prefs ->
            prefs[Keys.BRUSH_PRESETS_JSON] = serialized
            prefs[Keys.BRUSH_WIDTH] = widthDp.coerceIn(1.5f, 52f)
            prefs[Keys.BRUSH_COLOR] = colorArgb
            prefs[Keys.BRUSH_OPACITY] = opacity.coerceIn(0.10f, 1.0f)
        }
    }

    suspend fun saveBrushPresetsAndActiveIdAtomic(
        presets: List<BrushDefinition>,
        activePresetId: String
    ) {
        val serialized = BrushDefinition.serializeList(presets)
        context.dataStore.edit { prefs ->
            prefs[Keys.BRUSH_PRESETS_JSON] = serialized
            prefs[Keys.ACTIVE_BRUSH_PRESET_ID] = activePresetId
        }
    }

    suspend fun setMonochromeMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MONOCHROME_MODE] = enabled }
    }

    suspend fun setToolbarSize(size: ToolbarSize) {
        context.dataStore.edit { it[Keys.TOOLBAR_SIZE] = size.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setLocalExportFolderTreeUri(uriString: String?) {
        context.dataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.LOCAL_EXPORT_FOLDER_URI)
            } else {
                prefs[Keys.LOCAL_EXPORT_FOLDER_URI] = uriString
            }
        }
    }

    suspend fun setShowRawStrokeDiagnostic(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_RAW_STROKE_DIAGNOSTIC] = enabled }
    }

    suspend fun setToolSmoothing(toolKey: String, percent: Int) {
        context.dataStore.edit { it[Keys.smoothingKey(toolKey)] = percent.coerceIn(0, 100) }
    }

    suspend fun setToolStabilization(toolKey: String, percent: Int) {
        context.dataStore.edit { it[Keys.stabilizationKey(toolKey)] = percent.coerceIn(0, 100) }
    }

    suspend fun setToolPressure(toolKey: String, enabled: Boolean) {
        context.dataStore.edit { it[Keys.pressureKey(toolKey)] = enabled }
    }

    suspend fun setToolPressureAtomic(toolKey: String, enabled: Boolean, syncGlobal: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.pressureKey(toolKey)] = enabled
            if (syncGlobal) {
                prefs[Keys.PRESSURE_SENSITIVITY] = enabled
            }
        }
    }

    suspend fun setActiveBrushPresetId(presetId: String) {
        context.dataStore.edit { it[Keys.ACTIVE_BRUSH_PRESET_ID] = presetId }
    }

    suspend fun saveBrushPresets(presets: List<BrushDefinition>) {
        context.dataStore.edit { it[Keys.BRUSH_PRESETS_JSON] = BrushDefinition.serializeList(presets) }
    }
}
