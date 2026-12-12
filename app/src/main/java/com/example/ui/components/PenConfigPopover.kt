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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.ModeEdit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.AdaptiveStrokeSmoother
import com.example.model.ArtisticBrushStyle
import com.example.model.EraserMode
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PenConfig
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.ui.canvas.InkStrokeRenderer
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings
import kotlin.math.roundToInt

/**
 * E-Ink-friendly Pen & Calligraphy configuration popover:
 * Zero drag-sliders required — uses tap-first presets, +/- steppers, and a curated
 * 18-color Kaleido 3 grid for fast, ghost-free customization.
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
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp
    var showColorCustomizer by remember { mutableStateOf(false) }

    val selectedWidth = penConfig.activeWidthDp
    val selectedColorArgb = penConfig.activeColorArgb

    Surface(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .testTag("pen_config_popover"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Section 0: Pen Style (Bolígrafo, Lápiz, Caligrafía)
            Text(
                text = strings.strokeToolTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            .height(40.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = strings.penStyleLabel(style),
                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = strings.penStyleLabel(style),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Calligraphy Nib Angle selector (tap presets + -5°/+5° steppers)
            if (penConfig.penStyle == PenStyle.CALLIGRAPHY) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Ángulo plumilla: ${penConfig.nibAngleDeg.roundToInt()}°",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StepButton(
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Reducir ángulo",
                            highContrast = eInkStyle.highContrast,
                            onClick = { onUpdateNibAngle((penConfig.nibAngleDeg - 5f).coerceAtLeast(15f)) }
                        )
                        StepButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Aumentar ángulo",
                            highContrast = eInkStyle.highContrast,
                            onClick = { onUpdateNibAngle((penConfig.nibAngleDeg + 5f).coerceAtMost(75f)) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(20f, 30f, 40f, 55f, 70f).forEach { angle ->
                        val active = kotlin.math.abs(penConfig.nibAngleDeg - angle) < 3f
                        TapOptionButton(
                            selected = active,
                            highContrast = eInkStyle.highContrast,
                            testTag = "nib_angle_${angle.toInt()}",
                            onClick = { onUpdateNibAngle(angle) },
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            Text(
                                text = "${angle.toInt()}°",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = borderWidth, color = MaterialTheme.colorScheme.outline)

            // Section 1: 3 Customizable Thickness Presets + Tap-first +/- & quick chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.widthProfilesTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StepButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "Reducir grosor",
                        highContrast = eInkStyle.highContrast,
                        testTag = "pen_width_minus",
                        onClick = {
                            onUpdateWidthSlot(
                                penConfig.selectedWidthIndex,
                                (selectedWidth - 0.5f).coerceAtLeast(1f)
                            )
                        }
                    )
                    Text(
                        text = "${(selectedWidth * 10).roundToInt() / 10f} dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    StepButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Aumentar grosor",
                        highContrast = eInkStyle.highContrast,
                        testTag = "pen_width_plus",
                        onClick = {
                            onUpdateWidthSlot(
                                penConfig.selectedWidthIndex,
                                (selectedWidth + 0.5f).coerceAtMost(24f)
                            )
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val labels = listOf(strings.widthThin, strings.widthMedium, strings.widthThick)
                penConfig.widthPresetsDp.forEachIndexed { index, widthVal ->
                    val isSelected = index == penConfig.selectedWidthIndex
                    val dotSize = (6f + (widthVal / 24f) * 16f).dp
                    TapOptionButton(
                        selected = isSelected,
                        highContrast = eInkStyle.highContrast,
                        testTag = "thickness_slot_$index",
                        onClick = { onSelectWidthSlot(index) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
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
                        Spacer(modifier = Modifier.size(6.dp))
                        Column {
                            Text(
                                text = labels.getOrElse(index) { "N${index + 1}" },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${(widthVal * 10).roundToInt() / 10f}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Quick tap thickness presets (zero slider dragging on E-Ink!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(1.5f, 3.0f, 5.0f, 8.0f, 12.0f, 18.0f).forEach { preset ->
                    val active = kotlin.math.abs(selectedWidth - preset) < 0.25f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "quick_width_${preset.toInt()}",
                        onClick = { onUpdateWidthSlot(penConfig.selectedWidthIndex, preset) },
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                    ) {
                        Text(
                            text = if (preset % 1f == 0f) "${preset.toInt()}" else "$preset",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Independent Smoothing (0-100%), Stabilization (0-100%), Pressure + Live Test Scratchpad
            val activePenTuning = penConfig.activePenTuning()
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
                testTagPrefix = "pen"
            )

            HorizontalDivider(thickness = borderWidth, color = MaterialTheme.colorScheme.outline)

            // Section 2: 5-Color Customizable Palette (1-tap Kaleido 3 grid, NO sliders!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.paletteTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = { showColorCustomizer = !showColorCustomizer },
                    modifier = Modifier.testTag("customize_color_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (showColorCustomizer) strings.closePalette else strings.changeColor,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                penConfig.paletteColorsArgb.forEachIndexed { index, argb ->
                    val isSelected = index == penConfig.selectedColorIndex
                    val swatchColor = Color(argb)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .padding(if (isSelected) 4.dp else 2.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .clickable { onSelectColorSlot(index) }
                            .testTag("palette_color_$index")
                    )
                }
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
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp
    var showColorSpectrum by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .testTag("highlighter_config_popover"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.highlighterTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Tip shape: Round vs Rectangular (chisel-square)
            Text(
                text = strings.tipShape,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            .height(38.dp)
                    ) {
                        val indicatorShape = if (tip == HighlighterTip.ROUND) CircleShape else RoundedCornerShape(2.dp)
                        Box(
                            modifier = Modifier
                                .size(width = if (tip == HighlighterTip.ROUND) 12.dp else 14.dp, height = 12.dp)
                                .clip(indicatorShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = strings.highlighterTipLabel(tip),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.colorLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { showColorSpectrum = !showColorSpectrum },
                    modifier = Modifier.testTag("highlighter_customize_color_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (showColorSpectrum) strings.closePalette else strings.moreColors,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PenConfig.DEFAULT_HIGHLIGHTER_PALETTE.forEachIndexed { idx, argb ->
                    val selected = penConfig.highlighterColorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .padding(if (selected) 4.dp else 2.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .clickable { onSelectColor(argb) }
                            .testTag("highlighter_color_$idx")
                    )
                }
            }

            if (showColorSpectrum) {
                Figura1SpectrumColorPicker(
                    currentColorArgb = penConfig.highlighterColorArgb,
                    onColorSelected = onSelectColor,
                    onResetAll = { onSelectColor(PenConfig.DEFAULT_HIGHLIGHTER_PALETTE[0]) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Grosor: ${penConfig.highlighterWidthDp.roundToInt()} dp",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(10f, 16f, 24f, 32f).forEach { w ->
                    val active = kotlin.math.abs(penConfig.highlighterWidthDp - w) < 1.5f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "highlighter_width_${w.toInt()}",
                        onClick = { onUpdateWidth(w) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text(
                            text = "${w.toInt()} dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Text(
                text = "Opacidad",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0.22f to "Suave", 0.35f to "Media", 0.52f to "Intensa").forEach { (op, label) ->
                    val active = kotlin.math.abs(penConfig.highlighterOpacity - op) < 0.05f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "highlighter_op_${(op * 100).toInt()}",
                        onClick = { onUpdateOpacity(op) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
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
 * Artistic Sketchbook Brush popover (Carboncillo, Acuarela, Pincel tinta, Pastel)
 * with tap-first thickness/opacity presets and the "Figura 1" spectrum color picker.
 */
@Composable
fun BrushConfigPopover(
    penConfig: PenConfig,
    onSelectBrushStyle: (ArtisticBrushStyle) -> Unit,
    onSelectColor: (Long) -> Unit,
    onUpdateWidth: (Float) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    onUpdateSmoothing: (Int) -> Unit = {},
    onUpdateStabilization: (Int) -> Unit = {},
    onTogglePressure: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp
    var showColorSpectrum by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .testTag("brush_config_popover"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.artisticBrushesTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 2x2 grid of artistic brushes
            ArtisticBrushStyle.entries.chunked(2).forEach { rowBrushes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowBrushes.forEach { style ->
                        val selected = penConfig.brushStyle == style
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectBrushStyle(style) }
                                .testTag("brush_style_${style.name.lowercase()}"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            tonalElevation = 0.dp
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(
                                    text = strings.brushStyleLabel(style),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.brushStyleDesc(style),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tamaño: ${penConfig.brushWidthDp.roundToInt()} dp",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StepButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "Reducir pincel",
                        highContrast = eInkStyle.highContrast,
                        onClick = { onUpdateWidth((penConfig.brushWidthDp - 2f).coerceAtLeast(3f)) }
                    )
                    StepButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Aumentar pincel",
                        highContrast = eInkStyle.highContrast,
                        onClick = { onUpdateWidth((penConfig.brushWidthDp + 2f).coerceAtMost(44f)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(6f, 12f, 20f, 32f).forEach { w ->
                    val active = kotlin.math.abs(penConfig.brushWidthDp - w) < 1.5f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "brush_width_${w.toInt()}",
                        onClick = { onUpdateWidth(w) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text(
                            text = "${w.toInt()} dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0.40f to "Suave", 0.72f to "Media", 0.95f to "Fuerte").forEach { (op, label) ->
                    val active = kotlin.math.abs(penConfig.brushOpacity - op) < 0.08f
                    TapOptionButton(
                        selected = active,
                        highContrast = eInkStyle.highContrast,
                        testTag = "brush_op_${(op * 100).toInt()}",
                        onClick = { onUpdateOpacity(op) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Color del pincel",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { showColorSpectrum = !showColorSpectrum },
                    modifier = Modifier.testTag("brush_customize_color_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (showColorSpectrum) "Cerrar paleta" else "Más colores",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(0xFF1F2937L, 0xFF78350FL, 0xFF0E7490L, 0xFF15803DL, 0xFFBE123CL).forEachIndexed { idx, argb ->
                    val selected = penConfig.brushColorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .padding(if (selected) 4.dp else 2.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .clickable { onSelectColor(argb) }
                            .testTag("brush_color_$idx")
                    )
                }
            }

            if (showColorSpectrum) {
                Figura1SpectrumColorPicker(
                    currentColorArgb = penConfig.brushColorArgb,
                    onColorSelected = onSelectColor,
                    onResetAll = { onSelectColor(0xFF1F2937L) }
                )
            }

            HorizontalDivider(thickness = borderWidth, color = MaterialTheme.colorScheme.outline)

            val activeBrushTuning = penConfig.activeBrushTuning()
            StrokeDynamicsAndScratchpadSection(
                smoothingPercent = activeBrushTuning.smoothingPercent,
                stabilizationPercent = activeBrushTuning.stabilizationPercent,
                usePressure = activeBrushTuning.usePressure,
                showPressureToggle = true,
                onUpdateSmoothing = onUpdateSmoothing,
                onUpdateStabilization = onUpdateStabilization,
                onTogglePressure = onTogglePressure,
                previewColorArgb = penConfig.brushColorArgb,
                previewWidthDp = penConfig.brushWidthDp,
                previewPenStyle = PenStyle.PEN,
                previewNibAngleDeg = penConfig.nibAngleDeg,
                previewOpacity = penConfig.brushOpacity,
                previewIsHighlighter = false,
                previewHighlighterTip = HighlighterTip.ROUND,
                previewBrushStyle = penConfig.brushStyle,
                testTagPrefix = "brush"
            )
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
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp

    Surface(
        modifier = modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .testTag("eraser_config_popover"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = strings.eraserModeTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            EraserMode.entries.forEach { mode ->
                val selected = mode == currentMode
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectMode(mode) }
                        .testTag("eraser_mode_${mode.name.lowercase()}"),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    tonalElevation = 0.dp
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = strings.eraserModeLabel(mode),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.eraserModeDesc(mode),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * "Figura 1" two-step E-Ink & OLED spectrum color picker:
 * 1. Top contiguous hue bar: tap a color family (Grises, Rojo, Naranja, Amarillo, Verde, Cian/Turquesa, Azul, Morado, Rosa).
 * 2. Bottom 2D shade grid: displays light/pastel, vivid/Kaleido-friendly, and dark tones for the chosen family.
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
            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("tap_color_grid"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header: Selected color preview + family name + hex + reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(currentColorArgb))
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(5.dp))
                )
                val hex = String.format("#%06X", (currentColorArgb.toInt() and 0xFFFFFF))
                Text(
                    text = "${activeFamily.label} ($hex)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(onClick = onResetAll) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Restaurar", style = MaterialTheme.typography.labelMedium)
            }
        }

        // Step 1: Contiguous horizontal hue bar ("Figura 1")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                .testTag("figura1_hue_bar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            families.forEachIndexed { index, family ->
                val isFamilySelected = index == selectedFamilyIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .background(Color(family.barColorArgb))
                        .then(
                            if (isFamilySelected) {
                                Modifier
                                    .border(3.dp, Color.White)
                                    .padding(2.dp)
                                    .border(2.dp, Color.Black)
                            } else {
                                Modifier
                            }
                        )
                        .clickable { selectedFamilyIndex = index }
                        .testTag("hue_family_${family.id}")
                )
            }
        }

        // Step 2: 2D spectrum grid of tones & saturation for the selected family
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("spectrum_shade_grid"),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            activeFamily.spectrumGrid.chunked(6).forEachIndexed { rowIdx, rowColors ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    rowColors.forEachIndexed { colIdx, swatch ->
                        val active = swatch == currentColorArgb
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (active) 3.dp else 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .padding(if (active) 2.dp else 1.dp)
                                .clip(RoundedCornerShape(4.dp))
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
    val shape = RoundedCornerShape(9.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (highContrast || selected) 1.6.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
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
    val shape = RoundedCornerShape(8.dp)
    Surface(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (highContrast) 1.6.dp else 1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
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
    testTagPrefix: String
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    var clearScratchpadCounter by remember { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 1. Smoothing (0-100%, 0% = raw polyline)
        PercentTuningRow(
            title = if (strings.isEnglish) "Smoothing" else "Suavizado",
            percent = smoothingPercent,
            highContrast = eInkStyle.highContrast,
            testTagPrefix = "${testTagPrefix}_smoothing",
            onChange = onUpdateSmoothing
        )

        // 2. Stabilization (0-100%, 0% = zero coordinate lag)
        PercentTuningRow(
            title = if (strings.isEnglish) "Stabilization" else "Estabilización",
            percent = stabilizationPercent,
            highContrast = eInkStyle.highContrast,
            testTagPrefix = "${testTagPrefix}_stabilization",
            onChange = onUpdateStabilization
        )

        // 3. Independent Pressure Sensitivity toggle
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = usePressure,
                    onCheckedChange = onTogglePressure,
                    modifier = Modifier.testTag(
                        if (testTagPrefix == "pen") "popover_pressure_switch"
                        else "${testTagPrefix}_pressure_switch"
                    )
                )
            }
        }

        // 4. Mini interactive test scratchpad
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (strings.isEnglish) "Test pad (write here)" else "Zona de prueba (escribe aquí)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { clearScratchpadCounter++ },
                modifier = Modifier.testTag("${testTagPrefix}_scratchpad_clear")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = if (strings.isEnglish) "Clear" else "Limpiar",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .testTag("${testTagPrefix}_test_scratchpad"),
            shape = RoundedCornerShape(10.dp),
            color = Color.White,
            border = BorderStroke(if (eInkStyle.highContrast) 1.8.dp else 1.dp, MaterialTheme.colorScheme.outline),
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
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$title: ${if (percent == 0) "OFF (0%)" else "$percent%"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf(0 to "OFF", 15 to "15%", 35 to "35%", 65 to "65%", 100 to "100%").forEach { (preset, label) ->
                val active = kotlin.math.abs(percent - preset) <= 4
                TapOptionButton(
                    selected = active,
                    highContrast = highContrast,
                    testTag = "${testTagPrefix}_$preset",
                    onClick = { onChange(preset) },
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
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
 * immediately test smoothing, stabilization, pressure, and width using the exact same
 * [AdaptiveStrokeSmoother] and [InkStrokeRenderer] pipeline before applying to the main canvas.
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
    private var usePressure: Boolean = true
    private var smoothingPercent: Int = 10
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
                val first = smoother.reset(event.x, event.y, event.pressure, event.eventTime, isStylus)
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
                    )?.let { activePoints.add(it.point) }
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
                )?.let { activePoints.add(it.point) }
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
                    )?.let { activePoints.add(it.point) }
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
        smoothingPercent = smoothingPercent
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
