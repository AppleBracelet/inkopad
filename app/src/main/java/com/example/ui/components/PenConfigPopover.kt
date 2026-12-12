package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.ModeEdit
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.AdaptiveStrokeSmoother
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BrushKind
import com.example.model.BrushTextureType
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PenConfig
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.ui.canvas.InkStrokeRenderer
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Redesigned compact E-Ink-friendly Pen & Calligraphy popover.
 * Keeps style, thickness slots, and colors in tight single rows (~185dp tall default)
 * with collapsible fine-tuning + live scratchpad and compact spectrum color picker.
 */
@Composable
fun PenConfigPopover(
    penConfig: PenConfig,
    pressureSensitivity: Boolean,
    onSelectPenStyle: (PenStyle) -> Unit,
    onUpdateNibAngle: (Float) -> Unit,
    onSelectWidthSlot: (Int) -> Unit,
    onUpdateWidthSlot: (Int, Float) -> Unit,
    onSelectColorSlot: (Int) -> Unit,
    onUpdateColorSlot: (Int, Long) -> Unit,
    onResetPalette: () -> Unit,
    onTogglePressureSensitivity: (Boolean) -> Unit,
    onUpdateSmoothing: (Int) -> Unit = {},
    onUpdateStabilization: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 1.8.dp else 1.dp
    var showColorCustomizer by remember { mutableStateOf(false) }
    var showFineTuning by remember { mutableStateOf(false) }

    val selectedWidth = penConfig.activeWidthDp
    val selectedColorArgb = penConfig.activeColorArgb
    val activePenTuning = penConfig.activePenTuning()

    Surface(
        modifier = modifier
            .widthIn(max = 308.dp)
            .fillMaxWidth()
            .absorbPopoverBackgroundTouches()
            .testTag("pen_config_popover"),
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Compact Pen Style segmented chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PenStyle.entries.forEach { style ->
                    val isSelected = penConfig.penStyle == style
                    val icon = when (style) {
                        PenStyle.PEN -> Icons.Rounded.Create
                        PenStyle.PENCIL -> Icons.Rounded.ModeEdit
                        PenStyle.CALLIGRAPHY -> Icons.Rounded.HistoryEdu
                    }
                    TapOptionButton(
                        selected = isSelected,
                        highContrast = eInkStyle.highContrast,
                        testTag = "pen_style_${style.name.lowercase()}",
                        onClick = { onSelectPenStyle(style) },
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = strings.penStyleLabel(style),
                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = strings.penStyleLabel(style),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Calligraphy Nib Angle compact inline pills
            if (penConfig.penStyle == PenStyle.CALLIGRAPHY) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${penConfig.nibAngleDeg.roundToInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    listOf(20f, 30f, 40f, 55f, 70f).forEach { angle ->
                        val active = abs(penConfig.nibAngleDeg - angle) < 3f
                        TapOptionButton(
                            selected = active,
                            highContrast = eInkStyle.highContrast,
                            testTag = "nib_angle_${angle.toInt()}",
                            onClick = { onUpdateNibAngle(angle) },
                            modifier = Modifier
                                .weight(1f)
                                .height(25.dp)
                        ) {
                            Text(
                                text = "${angle.toInt()}°",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Row 2: Compact Thickness slots + stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                penConfig.widthPresetsDp.forEachIndexed { index, widthVal ->
                    val isSelected = index == penConfig.selectedWidthIndex
                    val dotSize = (5f + (widthVal / 24f) * 10f).dp
                    TapOptionButton(
                        selected = isSelected,
                        highContrast = eInkStyle.highContrast,
                        testTag = "thickness_slot_$index",
                        onClick = { onSelectWidthSlot(index) },
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.onPrimary
                                    else Color(selectedColorArgb)
                                )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${(widthVal * 10).roundToInt() / 10f}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                StepButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Reducir grosor",
                    highContrast = eInkStyle.highContrast,
                    testTag = "pen_width_minus",
                    onClick = {
                        onUpdateWidthSlot(penConfig.selectedWidthIndex, (selectedWidth - 0.5f).coerceAtLeast(1f))
                    }
                )
                StepButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Aumentar grosor",
                    highContrast = eInkStyle.highContrast,
                    testTag = "pen_width_plus",
                    onClick = {
                        onUpdateWidthSlot(penConfig.selectedWidthIndex, (selectedWidth + 0.5f).coerceAtMost(24f))
                    }
                )
            }

            // Quick tap thickness micro chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf(1.5f, 3.0f, 5.0f, 8.0f, 12.0f, 18.0f).forEach { preset ->
                    val active = abs(selectedWidth - preset) < 0.25f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "quick_width_${preset.toInt()}",
                        onClick = { onUpdateWidthSlot(penConfig.selectedWidthIndex, preset) },
                        modifier = Modifier
                            .weight(1f)
                            .height(24.dp)
                    ) {
                        Text(
                            text = if (preset % 1f == 0f) "${preset.toInt()}" else "$preset",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

            // Row 3: Compact 1-line Color Swatches + Spectrum toggle button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                penConfig.paletteColorsArgb.forEachIndexed { index, argb ->
                    CompactColorDot(
                        argb = argb,
                        selected = index == penConfig.selectedColorIndex,
                        testTag = "palette_color_$index",
                        onClick = { onSelectColorSlot(index) }
                    )
                }
                CompactIconChip(
                    icon = Icons.Rounded.Palette,
                    active = showColorCustomizer,
                    highContrast = eInkStyle.highContrast,
                    contentDescription = if (showColorCustomizer) strings.closePalette else strings.changeColor,
                    testTag = "customize_color_button",
                    onClick = { showColorCustomizer = !showColorCustomizer }
                )
            }

            if (showColorCustomizer) {
                Figura1SpectrumColorPicker(
                    currentColorArgb = selectedColorArgb,
                    onColorSelected = { newArgb ->
                        onUpdateColorSlot(penConfig.selectedColorIndex, newArgb)
                    },
                    onResetAll = onResetPalette
                )
            }

            // Row 4: Collapsible Fine-Tuning & Scratchpad bar (keeps popover compact by default!)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { showFineTuning = !showFineTuning }
                    .testTag("pen_fine_tuning_toggle"),
                shape = RoundedCornerShape(7.dp),
                color = if (showFineTuning) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val summary = if (strings.isEnglish) {
                            "Smooth ${activePenTuning.smoothingPercent}% · Stab ${activePenTuning.stabilizationPercent}% · Test"
                        } else {
                            "Suav. ${activePenTuning.smoothingPercent}% · Estab. ${activePenTuning.stabilizationPercent}% · Prueba"
                        }
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (showFineTuning) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showFineTuning) {
                StrokeDynamicsAndScratchpadSection(
                    smoothingPercent = activePenTuning.smoothingPercent,
                    stabilizationPercent = activePenTuning.stabilizationPercent,
                    usePressure = pressureSensitivity,
                    showPressureToggle = true,
                    onUpdateSmoothing = onUpdateSmoothing,
                    onUpdateStabilization = onUpdateStabilization,
                    onTogglePressure = onTogglePressureSensitivity,
                    previewColorArgb = selectedColorArgb,
                    previewWidthDp = selectedWidth,
                    previewPenStyle = penConfig.penStyle,
                    previewNibAngleDeg = penConfig.nibAngleDeg,
                    previewOpacity = 1f,
                    previewIsHighlighter = false,
                    previewHighlighterTip = HighlighterTip.ROUND,
                    previewBrushStyle = null,
                    previewBrushSnapshot = null,
                    testTagPrefix = "pen"
                )
            }
        }
    }
}

@Composable
fun HighlighterConfigPopover(
    penConfig: PenConfig,
    onSelectColor: (Long) -> Unit,
    onUpdateWidth: (Float) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    onSelectTip: (HighlighterTip) -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 1.8.dp else 1.dp
    var showColorSpectrum by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .widthIn(max = 296.dp)
            .fillMaxWidth()
            .absorbPopoverBackgroundTouches()
            .testTag("highlighter_config_popover"),
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Row 1: Tip shape (Round vs Rectangular)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                HighlighterTip.entries.forEach { tip ->
                    val selected = penConfig.highlighterTip == tip
                    TapOptionButton(
                        selected = selected,
                        highContrast = eInkStyle.highContrast,
                        testTag = "highlighter_tip_${tip.name.lowercase()}",
                        onClick = { onSelectTip(tip) },
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                    ) {
                        val indicatorShape = if (tip == HighlighterTip.ROUND) CircleShape else RoundedCornerShape(2.dp)
                        Box(
                            modifier = Modifier
                                .size(width = if (tip == HighlighterTip.ROUND) 10.dp else 12.dp, height = 10.dp)
                                .clip(indicatorShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = strings.highlighterTipLabel(tip),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Row 2: Compact 1-line colors + spectrum toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PenConfig.DEFAULT_HIGHLIGHTER_PALETTE.forEachIndexed { idx, argb ->
                    CompactColorDot(
                        argb = argb,
                        selected = penConfig.highlighterColorArgb == argb,
                        testTag = "highlighter_color_$idx",
                        onClick = { onSelectColor(argb) }
                    )
                }
                CompactIconChip(
                    icon = Icons.Rounded.Palette,
                    active = showColorSpectrum,
                    highContrast = eInkStyle.highContrast,
                    contentDescription = if (showColorSpectrum) strings.closePalette else strings.moreColors,
                    testTag = "highlighter_customize_color_button",
                    onClick = { showColorSpectrum = !showColorSpectrum }
                )
            }

            if (showColorSpectrum) {
                Figura1SpectrumColorPicker(
                    currentColorArgb = penConfig.highlighterColorArgb,
                    onColorSelected = onSelectColor,
                    onResetAll = { onSelectColor(PenConfig.DEFAULT_HIGHLIGHTER_PALETTE[0]) }
                )
            }

            // Row 3: Compact thickness presets + stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(10f, 16f, 24f, 32f).forEach { w ->
                    val active = abs(penConfig.highlighterWidthDp - w) < 1.5f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "highlighter_width_${w.toInt()}",
                        onClick = { onUpdateWidth(w) },
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                    ) {
                        Text(
                            text = "${w.toInt()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                StepButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Reducir grosor resaltador",
                    highContrast = eInkStyle.highContrast,
                    onClick = { onUpdateWidth((penConfig.highlighterWidthDp - 2f).coerceAtLeast(6f)) }
                )
                StepButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Aumentar grosor resaltador",
                    highContrast = eInkStyle.highContrast,
                    onClick = { onUpdateWidth((penConfig.highlighterWidthDp + 2f).coerceAtMost(40f)) }
                )
            }

            // Row 4: Compact opacity presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    0.22f to strings.opacitySoft,
                    0.35f to strings.opacityMedium,
                    0.52f to strings.opacityStrong
                ).forEach { (op, label) ->
                    val active = abs(penConfig.highlighterOpacity - op) < 0.05f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "highlighter_op_${(op * 100).toInt()}",
                        onClick = { onUpdateOpacity(op) },
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact 3-tab Artistic Brush Studio popover supporting all 11 built-in brushes,
 * custom presets (duplicate / delete / restore), full parameter tuning, and live scratchpad.
 */
@Composable
fun BrushConfigPopover(
    penConfig: PenConfig,
    onSelectBrushPreset: (String) -> Unit,
    onUpdateActiveBrush: ((BrushDefinition) -> BrushDefinition) -> Unit,
    onDuplicatePreset: () -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onRestoreDefaults: () -> Unit,
    onSelectColor: (Long) -> Unit,
    onUpdateWidth: (Float) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 1.8.dp else 1.dp
    var activeTab by remember { mutableIntStateOf(0) }
    var showColorSpectrum by remember { mutableStateOf(false) }

    val activePreset = penConfig.activeBrushPreset()
    val presets = penConfig.brushPresets

    Surface(
        modifier = modifier
            .widthIn(max = 336.dp)
            .fillMaxWidth()
            .absorbPopoverBackgroundTouches()
            .testTag("brush_config_popover"),
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Compact 3-tab switcher: Pinceles | Ajustes | Prueba
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabs = if (strings.isEnglish) {
                    listOf("Brushes (${presets.size})", "Tune", "Test")
                } else {
                    listOf("Pinceles (${presets.size})", "Ajustes", "Prueba")
                }
                tabs.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    TapOptionButton(
                        selected = selected,
                        highContrast = eInkStyle.highContrast,
                        testTag = "brush_tab_$idx",
                        onClick = { activeTab = idx },
                        modifier = Modifier
                            .weight(1f)
                            .height(27.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            when (activeTab) {
                0 -> {
                    // Tab 0: Compact 3-column grid of all 11 brushes + custom presets
                    presets.chunked(3).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowPresets.forEach { preset ->
                                val selected = preset.id == activePreset.id
                                val legacyTag = if (preset.isBuiltIn) {
                                    preset.kind.toLegacyArtisticStyle()?.let { "brush_style_${it.name.lowercase()}" }
                                } else null
                                val tag = legacyTag ?: "brush_preset_${preset.id}"
                                val chipLabel = if (preset.isBuiltIn) {
                                    if (strings.isEnglish) preset.kind.shortLabelEn else preset.kind.shortLabelEs
                                } else {
                                    preset.name
                                }
                                TapOptionButton(
                                    selected = selected,
                                    highContrast = eInkStyle.highContrast,
                                    testTag = tag,
                                    onClick = { onSelectBrushPreset(preset.id) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(28.dp)
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            repeat(3 - rowPresets.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    // Active brush 1-line description
                    Text(
                        text = if (strings.isEnglish) activePreset.kind.descriptionEn else activePreset.kind.descriptionEs,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                    // Compact 1-row Size presets + stepper
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${penConfig.brushWidthDp.roundToInt()}dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        listOf(4f, 10f, 18f, 30f).forEach { w ->
                            val active = abs(penConfig.brushWidthDp - w) < 1.5f
                            TapOptionButton(
                                selected = active,
                                highContrast = eInkStyle.highContrast,
                                testTag = "brush_width_${w.toInt()}",
                                onClick = { onUpdateWidth(w) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(25.dp)
                            ) {
                                Text(
                                    text = "${w.toInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        StepButton(
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Reducir pincel",
                            highContrast = eInkStyle.highContrast,
                            onClick = { onUpdateWidth((penConfig.brushWidthDp - 2f).coerceAtLeast(1.5f)) }
                        )
                        StepButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Aumentar pincel",
                            highContrast = eInkStyle.highContrast,
                            onClick = { onUpdateWidth((penConfig.brushWidthDp + 2f).coerceAtMost(52f)) }
                        )
                    }

                    // Compact 1-row Opacity presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0.40f to "40%", 0.72f to "72%", 0.95f to "95%").forEach { (op, label) ->
                            val active = abs(penConfig.brushOpacity - op) < 0.08f
                            TapOptionButton(
                                selected = active,
                                highContrast = eInkStyle.highContrast,
                                testTag = "brush_op_${(op * 100).toInt()}",
                                onClick = { onUpdateOpacity(op) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(25.dp)
                            ) {
                                Text(
                                    text = if (strings.isEnglish) "Opacity $label" else "Opacidad $label",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Compact 1-row Colors + Spectrum toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0xFF1F2937L, 0xFF78350FL, 0xFF0E7490L, 0xFF15803DL, 0xFFBE123CL).forEachIndexed { idx, argb ->
                            CompactColorDot(
                                argb = argb,
                                selected = penConfig.brushColorArgb == argb,
                                testTag = "brush_color_$idx",
                                onClick = { onSelectColor(argb) }
                            )
                        }
                        CompactIconChip(
                            icon = Icons.Rounded.Palette,
                            active = showColorSpectrum,
                            highContrast = eInkStyle.highContrast,
                            contentDescription = if (showColorSpectrum) "Cerrar paleta" else "Más colores",
                            testTag = "brush_customize_color_button",
                            onClick = { showColorSpectrum = !showColorSpectrum }
                        )
                    }

                    if (showColorSpectrum) {
                        Figura1SpectrumColorPicker(
                            currentColorArgb = penConfig.brushColorArgb,
                            onColorSelected = onSelectColor,
                            onResetAll = { onSelectColor(0xFF1F2937L) }
                        )
                    }
                }

                1 -> {
                    // Tab 1: Presets actions (Duplicate / Restore / Delete custom) + Full brush parameters
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TapOptionButton(
                            selected = false,
                            highContrast = eInkStyle.highContrast,
                            testTag = "brush_duplicate_preset",
                            onClick = onDuplicatePreset,
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (strings.isEnglish) "Duplicate" else "Duplicar",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        TapOptionButton(
                            selected = false,
                            highContrast = eInkStyle.highContrast,
                            testTag = "brush_restore_defaults",
                            onClick = onRestoreDefaults,
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (strings.isEnglish) "Restore" else "Restaurar",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (!activePreset.isBuiltIn) {
                            TapOptionButton(
                                selected = false,
                                highContrast = eInkStyle.highContrast,
                                testTag = "brush_delete_preset",
                                onClick = { onDeleteCustomPreset(activePreset.id) },
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(26.dp)
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Eliminar preset", modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    // Texture selector (2 compact rows of 3)
                    Text(
                        text = if (strings.isEnglish) "Texture" else "Textura",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BrushTextureType.entries.chunked(3).forEach { rowTex ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            rowTex.forEach { tex ->
                                val selected = activePreset.texture == tex
                                TapOptionButton(
                                    selected = selected,
                                    highContrast = eInkStyle.highContrast,
                                    testTag = "brush_tex_${tex.name.lowercase()}",
                                    onClick = {
                                        onUpdateActiveBrush {
                                            it.copy(
                                                texture = tex,
                                                textureStrength = if (tex == BrushTextureType.NONE) 0f else it.textureStrength.coerceAtLeast(0.65f)
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(24.dp)
                                ) {
                                    Text(
                                        text = if (strings.isEnglish) tex.labelEn else tex.labelEs,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Hardness + Flow compact rows
                    CompactRatioChipsRow(
                        label = if (strings.isEnglish) "Hardness" else "Dureza",
                        value = activePreset.hardness,
                        options = listOf(0.25f to "25%", 0.50f to "50%", 0.75f to "75%", 0.96f to "100%"),
                        highContrast = eInkStyle.highContrast,
                        testTagPrefix = "brush_hardness",
                        onSelect = { v -> onUpdateActiveBrush { it.copy(hardness = v) } }
                    )

                    CompactRatioChipsRow(
                        label = if (strings.isEnglish) "Velocity" else "Velocidad",
                        value = activePreset.velocitySensitivity,
                        options = listOf(0f to "OFF", 0.25f to "25%", 0.50f to "50%", 0.85f to "85%"),
                        highContrast = eInkStyle.highContrast,
                        testTagPrefix = "brush_velocity",
                        onSelect = { v -> onUpdateActiveBrush { it.copy(velocitySensitivity = v) } }
                    )

                    CompactRatioChipsRow(
                        label = if (strings.isEnglish) "Tilt" else "Inclinación",
                        value = activePreset.tiltSensitivity,
                        options = listOf(0f to "OFF", 0.35f to "35%", 0.70f to "70%", 1.0f to "100%"),
                        highContrast = eInkStyle.highContrast,
                        testTagPrefix = "brush_tilt",
                        onSelect = { v -> onUpdateActiveBrush { it.copy(tiltSensitivity = v) } }
                    )

                    if (activePreset.kind == BrushKind.CALLIGRAPHY_PEN || activePreset.kind == BrushKind.FOUNTAIN_PEN || activePreset.nibAspectRatio < 0.95f) {
                        CompactRatioChipsRow(
                            label = if (strings.isEnglish) "Angle" else "Ángulo",
                            value = activePreset.nibAngleDeg / 90f,
                            options = listOf(0f to "0°", 30f / 90f to "30°", 45f / 90f to "45°", 65f / 90f to "65°"),
                            highContrast = eInkStyle.highContrast,
                            testTagPrefix = "brush_angle",
                            onSelect = { v -> onUpdateActiveBrush { it.copy(nibAngleDeg = (v * 90f).roundToInt().toFloat()) } }
                        )
                    }

                    // Independent Smoothing (0-100%) & Stabilization (0-100%)
                    PercentTuningRow(
                        title = if (strings.isEnglish) "Smoothing" else "Suavizado",
                        percent = activePreset.smoothingPercent,
                        highContrast = eInkStyle.highContrast,
                        testTagPrefix = "brush_smoothing",
                        onChange = { pct -> onUpdateActiveBrush { it.copy(smoothingPercent = pct) } }
                    )
                    PercentTuningRow(
                        title = if (strings.isEnglish) "Stabilization" else "Estabilización",
                        percent = activePreset.stabilizationPercent,
                        highContrast = eInkStyle.highContrast,
                        testTagPrefix = "brush_stabilization",
                        onChange = { pct -> onUpdateActiveBrush { it.copy(stabilizationPercent = pct) } }
                    )

                    // Pressure toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUpdateActiveBrush { it.copy(pressureSensitivity = !it.pressureSensitivity) } },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.pressureSensitivity,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        EInkReadyToggle(
                            checked = activePreset.pressureSensitivity,
                            onCheckedChange = { on -> onUpdateActiveBrush { it.copy(pressureSensitivity = on) } },
                            modifier = Modifier.testTag("brush_pressure_switch")
                        )
                    }
                }

                else -> {
                    // Tab 2: Live interactive scratchpad using the exact 11-brush engine
                    var clearCounter by remember { mutableIntStateOf(0) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activePreset.name} · ${penConfig.brushWidthDp.roundToInt()}dp",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TapOptionButton(
                            selected = false,
                            highContrast = eInkStyle.highContrast,
                            testTag = "brush_scratchpad_clear",
                            onClick = { clearCounter++ },
                            modifier = Modifier.height(25.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (strings.isEnglish) "Clear" else "Limpiar",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .testTag("brush_test_scratchpad"),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White,
                        border = BorderStroke(if (eInkStyle.highContrast) 1.5.dp else 1.dp, MaterialTheme.colorScheme.outline),
                        tonalElevation = 0.dp
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth(),
                            factory = { ctx -> BrushTestScratchpadView(ctx) },
                            update = { pad ->
                                pad.updateConfig(
                                    colorArgb = penConfig.brushColorArgb,
                                    widthDp = penConfig.brushWidthDp,
                                    penStyle = PenStyle.PEN,
                                    nibAngleDeg = activePreset.nibAngleDeg,
                                    opacity = penConfig.brushOpacity,
                                    isHighlighter = activePreset.kind == BrushKind.HIGHLIGHTER,
                                    highlighterTip = HighlighterTip.ROUND,
                                    brushStyle = activePreset.kind.toLegacyArtisticStyle(),
                                    brushSnapshot = activePreset.copy(
                                        colorArgb = penConfig.brushColorArgb,
                                        baseSizeDp = penConfig.brushWidthDp,
                                        opacity = penConfig.brushOpacity
                                    ),
                                    usePressure = activePreset.pressureSensitivity,
                                    smoothingPercent = activePreset.smoothingPercent,
                                    stabilizationPercent = activePreset.stabilizationPercent,
                                    clearSignal = clearCounter
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EraserConfigPopover(
    currentMode: EraserMode,
    onSelectMode: (EraserMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 1.8.dp else 1.dp

    Surface(
        modifier = modifier
            .widthIn(max = 264.dp)
            .fillMaxWidth()
            .absorbPopoverBackgroundTouches()
            .testTag("eraser_config_popover"),
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            EraserMode.entries.forEach { mode ->
                val selected = mode == currentMode
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectMode(mode) }
                        .testTag("eraser_mode_${mode.name.lowercase()}"),
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (eInkStyle.highContrast || selected) 1.5.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    tonalElevation = 0.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)) {
                        Text(
                            text = strings.eraserModeLabel(mode),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.eraserModeDesc(mode),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * Prevents stray taps on 4dp gaps/borders inside floating tool popovers from falling through
 * to the underlying [com.example.ui.canvas.InkSurfaceView] and accidentally closing the menu.
 * Runs in [PointerEventPass.Main] (child -> parent) so child buttons and verticalScroll still get first crack.
 */
internal fun Modifier.absorbPopoverBackgroundTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            event.changes.forEach { it.consume() }
        }
    }
}

/**
 * Zero-animation toggle switch for E-Ink displays (renders crisp 1-frame state transition
 * with no 150ms spring/color animation); uses standard Material3 [Switch] on conventional displays.
 */
@Composable
private fun EInkReadyToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    if (!eInkStyle.eInkOptimized) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier
        )
        return
    }
    val trackColor = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val thumbColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Box(
        modifier = modifier
            .width(42.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor)
            .border(if (eInkStyle.highContrast) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
private fun CompactColorDot(
    argb: Long,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .border(
                width = if (selected) 2.2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = CircleShape
            )
            .padding(if (selected) 3.dp else 1.5.dp)
            .clip(CircleShape)
            .background(Color(argb))
            .clickable(onClick = onClick)
            .testTag(testTag)
    )
}

@Composable
private fun CompactIconChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    highContrast: Boolean,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(7.dp)
    Surface(
        modifier = Modifier
            .size(28.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (highContrast || active) 1.5.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun CompactRatioChipsRow(
    label: String,
    value: Float,
    options: List<Pair<Float, String>>,
    highContrast: Boolean,
    testTagPrefix: String,
    onSelect: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(62.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        options.forEachIndexed { idx, (optVal, optLabel) ->
            val active = abs(value - optVal) < 0.12f
            TapOptionButton(
                selected = active,
                highContrast = highContrast,
                testTag = "${testTagPrefix}_$idx",
                onClick = { onSelect(optVal) },
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
            ) {
                Text(
                    text = optLabel,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/**
 * Compact "Figura 1" two-step E-Ink & OLED spectrum color picker:
 * Tightened height so picking shades never takes over the canvas.
 */
@Composable
private fun Figura1SpectrumColorPicker(
    currentColorArgb: Long,
    onColorSelected: (Long) -> Unit,
    onResetAll: () -> Unit
) {
    val families = PenConfig.SPECTRUM_FAMILIES
    val initialFamilyIndex = remember(currentColorArgb) {
        families.indexOfFirst { fam -> currentColorArgb in fam.spectrumGrid }
            .takeIf { it >= 0 } ?: 0
    }
    var selectedFamilyIndex by remember { mutableStateOf(initialFamilyIndex) }
    val activeFamily = families.getOrElse(selectedFamilyIndex) { families.first() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .padding(6.dp)
            .testTag("tap_color_grid"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(currentColorArgb))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                )
                val strings = LocalStrings.current
                val hex = String.format("#%06X", (currentColorArgb.toInt() and 0xFFFFFF))
                Text(
                    text = "${strings.colorFamilyLabel(activeFamily.id, activeFamily.label)} $hex",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onResetAll)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Reset", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        // Step 1: Compact contiguous hue bar ("Figura 1")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(5.dp))
                .testTag("figura1_hue_bar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            families.forEachIndexed { index, family ->
                val isFamilySelected = index == selectedFamilyIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .background(Color(family.barColorArgb))
                        .then(
                            if (isFamilySelected) {
                                Modifier
                                    .border(2.dp, Color.White)
                                    .padding(1.dp)
                                    .border(1.5.dp, Color.Black)
                            } else {
                                Modifier
                            }
                        )
                        .clickable { selectedFamilyIndex = index }
                        .testTag("hue_family_${family.id}")
                )
            }
        }

        // Step 2: Compact 2D spectrum grid
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("spectrum_shade_grid"),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            activeFamily.spectrumGrid.chunked(6).forEachIndexed { rowIdx, rowColors ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    rowColors.forEachIndexed { colIdx, swatch ->
                        val active = swatch == currentColorArgb
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .border(
                                    width = if (active) 2.2.dp else 0.8.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .padding(if (active) 1.5.dp else 0.5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(swatch))
                                .clickable { onColorSelected(swatch) }
                                .testTag("spectrum_shade_${activeFamily.id}_${rowIdx}_$colIdx")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TapOptionButton(
    selected: Boolean,
    highContrast: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(7.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (highContrast || selected) 1.4.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            content()
        }
    }
}

@Composable
private fun StepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highContrast: Boolean,
    testTag: String = "",
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(6.dp)
    Surface(
        modifier = Modifier
            .size(26.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (highContrast) 1.4.dp else 1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun StrokeDynamicsAndScratchpadSection(
    smoothingPercent: Int,
    stabilizationPercent: Int,
    usePressure: Boolean,
    showPressureToggle: Boolean,
    onUpdateSmoothing: (Int) -> Unit,
    onUpdateStabilization: (Int) -> Unit,
    onTogglePressure: (Boolean) -> Unit,
    previewColorArgb: Long,
    previewWidthDp: Float,
    previewPenStyle: PenStyle,
    previewNibAngleDeg: Float,
    previewOpacity: Float,
    previewIsHighlighter: Boolean,
    previewHighlighterTip: HighlighterTip,
    previewBrushStyle: ArtisticBrushStyle?,
    previewBrushSnapshot: BrushDefinition?,
    testTagPrefix: String
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    var clearScratchpadCounter by remember { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        PercentTuningRow(
            title = if (strings.isEnglish) "Smoothing" else "Suavizado",
            percent = smoothingPercent,
            highContrast = eInkStyle.highContrast,
            testTagPrefix = "${testTagPrefix}_smoothing",
            onChange = onUpdateSmoothing
        )

        PercentTuningRow(
            title = if (strings.isEnglish) "Stabilization" else "Estabilización",
            percent = stabilizationPercent,
            highContrast = eInkStyle.highContrast,
            testTagPrefix = "${testTagPrefix}_stabilization",
            onChange = onUpdateStabilization
        )

        if (showPressureToggle) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTogglePressure(!usePressure) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.pressureSensitivity,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                EInkReadyToggle(
                    checked = usePressure,
                    onCheckedChange = onTogglePressure,
                    modifier = Modifier.testTag(
                        if (testTagPrefix == "pen") "popover_pressure_switch"
                        else "${testTagPrefix}_pressure_switch"
                    )
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (strings.isEnglish) "Test pad" else "Zona de prueba",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable { clearScratchpadCounter++ }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("${testTagPrefix}_scratchpad_clear"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = if (strings.isEnglish) "Clear" else "Limpiar",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .testTag("${testTagPrefix}_test_scratchpad"),
            shape = RoundedCornerShape(8.dp),
            color = Color.White,
            border = BorderStroke(if (eInkStyle.highContrast) 1.5.dp else 1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp
        ) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx -> BrushTestScratchpadView(ctx) },
                update = { pad ->
                    pad.updateConfig(
                        colorArgb = previewColorArgb,
                        widthDp = previewWidthDp,
                        penStyle = previewPenStyle,
                        nibAngleDeg = previewNibAngleDeg,
                        opacity = previewOpacity,
                        isHighlighter = previewIsHighlighter,
                        highlighterTip = previewHighlighterTip,
                        brushStyle = previewBrushStyle,
                        brushSnapshot = previewBrushSnapshot,
                        usePressure = usePressure,
                        smoothingPercent = smoothingPercent,
                        stabilizationPercent = stabilizationPercent,
                        clearSignal = clearScratchpadCounter
                    )
                }
            )
        }
    }
}

@Composable
private fun PercentTuningRow(
    title: String,
    percent: Int,
    highContrast: Boolean,
    testTagPrefix: String,
    onChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$title: ${if (percent == 0) "OFF" else "$percent%"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StepButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Reducir $title",
                    highContrast = highContrast,
                    testTag = "${testTagPrefix}_minus",
                    onClick = { onChange((percent - 10).coerceAtLeast(0)) }
                )
                StepButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Aumentar $title",
                    highContrast = highContrast,
                    testTag = "${testTagPrefix}_plus",
                    onClick = { onChange((percent + 10).coerceAtMost(100)) }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(0 to "OFF", 15 to "15%", 35 to "35%", 65 to "65%", 100 to "100%").forEach { (preset, label) ->
                val active = abs(percent - preset) <= 4
                TapOptionButton(
                    selected = active,
                    highContrast = highContrast,
                    testTag = "${testTagPrefix}_$preset",
                    onClick = { onChange(preset) },
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/**
 * Lightweight interactive scratchpad hosted inside Pen / Brush popovers so the user can
 * immediately test smoothing, stabilization, pressure, and any of the 11 artistic brushes
 * using the exact same [AdaptiveStrokeSmoother] + [InkStrokeRenderer] pipeline.
 */
private class BrushTestScratchpadView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val renderer = InkStrokeRenderer()
    private val smoother = AdaptiveStrokeSmoother()
    private val completedStrokes = ArrayList<InkStroke>()
    private val activePoints = ArrayList<StrokePoint>(128)
    private var isDrawing = false

    private var colorArgb: Long = 0xFF111111L
    private var widthDp: Float = 4.5f
    private var penStyle: PenStyle = PenStyle.PEN
    private var nibAngleDeg: Float = 40f
    private var opacity: Float = 1f
    private var isHighlighter: Boolean = false
    private var highlighterTip: HighlighterTip = HighlighterTip.ROUND
    private var brushStyle: ArtisticBrushStyle? = null
    private var brushSnapshot: BrushDefinition? = null
    private var usePressure: Boolean = true
    private var smoothingPercent: Int = 0
    private var stabilizationPercent: Int = 0
    private var lastClearSignal: Int = 0

    fun updateConfig(
        colorArgb: Long,
        widthDp: Float,
        penStyle: PenStyle,
        nibAngleDeg: Float,
        opacity: Float,
        isHighlighter: Boolean,
        highlighterTip: HighlighterTip,
        brushStyle: ArtisticBrushStyle?,
        brushSnapshot: BrushDefinition?,
        usePressure: Boolean,
        smoothingPercent: Int,
        stabilizationPercent: Int,
        clearSignal: Int
    ) {
        this.colorArgb = colorArgb
        this.widthDp = widthDp
        this.penStyle = penStyle
        this.nibAngleDeg = nibAngleDeg
        this.opacity = opacity
        this.isHighlighter = isHighlighter
        this.highlighterTip = highlighterTip
        this.brushStyle = brushStyle
        this.brushSnapshot = brushSnapshot
        this.usePressure = usePressure
        this.smoothingPercent = smoothingPercent.coerceIn(0, 100)
        this.stabilizationPercent = stabilizationPercent.coerceIn(0, 100)
        if (clearSignal != lastClearSignal) {
            lastClearSignal = clearSignal
            completedStrokes.clear()
            activePoints.clear()
            isDrawing = false
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val isStylus = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                requestUnbufferedDispatch(event)
                isDrawing = true
                activePoints.clear()
                val first = smoother.reset(event.x, event.y, event.pressure, event.eventTime, isStylus).copy(
                    tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                    orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                    timestampMs = event.eventTime
                )
                activePoints.add(first)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isDrawing) return true
                for (h in 0 until event.historySize) {
                    smoother.processSample(
                        rawWorldX = event.getHistoricalX(h),
                        rawWorldY = event.getHistoricalY(h),
                        rawPressure = event.getHistoricalPressure(h),
                        timestampMs = event.getHistoricalEventTime(h),
                        isStylus = isStylus,
                        density = density,
                        zoomScale = 1f,
                        stabilizationPercent = stabilizationPercent
                    )?.let {
                        activePoints.add(
                            it.point.copy(
                                tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h),
                                orientation = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, 0, h),
                                timestampMs = event.getHistoricalEventTime(h)
                            )
                        )
                    }
                }
                smoother.processSample(
                    rawWorldX = event.x,
                    rawWorldY = event.y,
                    rawPressure = event.pressure,
                    timestampMs = event.eventTime,
                    isStylus = isStylus,
                    density = density,
                    zoomScale = 1f,
                    stabilizationPercent = stabilizationPercent
                )?.let {
                    activePoints.add(
                        it.point.copy(
                            tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                            timestampMs = event.eventTime
                        )
                    )
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDrawing) {
                    smoother.processSample(
                        rawWorldX = event.x,
                        rawWorldY = event.y,
                        rawPressure = event.pressure,
                        timestampMs = event.eventTime,
                        isStylus = isStylus,
                        density = density,
                        zoomScale = 1f,
                        stabilizationPercent = stabilizationPercent,
                        forceInclude = true
                    )?.let {
                        activePoints.add(
                            it.point.copy(
                                tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                                orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                                timestampMs = event.eventTime
                            )
                        )
                    }
                    if (activePoints.isNotEmpty()) {
                        completedStrokes.add(buildCurrentStroke(activePoints.toList()))
                        if (completedStrokes.size > 24) completedStrokes.removeAt(0)
                    }
                    activePoints.clear()
                    isDrawing = false
                    invalidate()
                }
            }
        }
        return true
    }

    private fun buildCurrentStroke(pts: List<StrokePoint>): InkStroke = InkStroke(
        points = pts,
        colorArgb = colorArgb,
        widthDp = widthDp,
        usePressure = usePressure,
        penStyle = penStyle,
        nibAngleDeg = nibAngleDeg,
        opacity = opacity,
        isHighlighter = isHighlighter,
        highlighterTip = highlighterTip,
        brushStyle = brushStyle,
        smoothingPercent = smoothingPercent,
        brushSnapshot = brushSnapshot,
        brushEngineVersion = brushSnapshot?.engineVersion ?: BrushDefinition.CURRENT_ENGINE_VERSION
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(android.graphics.Color.WHITE)
        for (s in completedStrokes) {
            renderer.drawStroke(canvas, s, density, scale = 1f)
        }
        if (isDrawing && activePoints.isNotEmpty()) {
            renderer.drawStroke(canvas, buildCurrentStroke(activePoints), density, scale = 1f)
        }
    }
}
