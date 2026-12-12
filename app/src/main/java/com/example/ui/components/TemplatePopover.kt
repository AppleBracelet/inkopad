package com.example.ui.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.DocumentPage
import com.example.model.PaperTemplate
import com.example.model.TemplateSpacing
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings

@Composable
fun TemplatePopover(
    currentTemplate: PaperTemplate,
    currentSpacing: TemplateSpacing,
    currentTemplateColorArgb: Long,
    currentTemplateOpacity: Float,
    onSelectTemplate: (PaperTemplate, TemplateSpacing) -> Unit,
    onUpdateTemplateStyle: (Long, Float) -> Unit,
    onExpandHeight: () -> Unit,
    onExpandWidth: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp

    Surface(
        modifier = modifier
            .widthIn(max = 390.dp)
            .fillMaxWidth()
            .absorbPopoverBackgroundTouches()
            .testTag("template_popover"),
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
                text = if (strings.isEnglish) "Background & canvas" else "Fondo y lienzo",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 4 Paper templates: Blanco, Rayas, Cuadros, Puntos
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PaperTemplate.entries.forEach { template ->
                    val selected = template == currentTemplate
                    val icon = when (template) {
                        PaperTemplate.BLANK -> Icons.Outlined.CropSquare
                        PaperTemplate.LINED -> Icons.Rounded.HorizontalRule
                        PaperTemplate.GRID -> Icons.Rounded.GridOn
                        PaperTemplate.DOTTED -> Icons.Rounded.Apps
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .height(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTemplate(template, currentSpacing) }
                            .testTag("template_${template.name.lowercase()}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = template.label,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.templateLabel(template),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (currentTemplate != PaperTemplate.BLANK) {
                Text(
                    text = if (strings.isEnglish) "Spacing" else "Separación",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TemplateSpacing.entries.forEach { spacing ->
                        val selected = spacing == currentSpacing
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectTemplate(currentTemplate, spacing) }
                                .testTag("spacing_${spacing.name.lowercase()}"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (eInkStyle.highContrast || selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            tonalElevation = 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = strings.templateSpacingLabel(spacing),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Template grid/line color swatches (1-tap)
                Text(
                    text = if (strings.isEnglish) "Guide color & opacity" else "Color y opacidad de guía",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DocumentPage.TEMPLATE_COLOR_SWATCHES.forEachIndexed { idx, colorArgb ->
                        val selected = colorArgb == currentTemplateColorArgb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .padding(if (selected) 3.dp else 1.5.dp)
                                .clip(CircleShape)
                                .background(Color(colorArgb))
                                .clickable { onUpdateTemplateStyle(colorArgb, currentTemplateOpacity) }
                                .testTag("template_color_$idx")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.25f to "25%", 0.50f to "50%", 0.75f to "75%", 1.0f to "100%").forEach { (op, label) ->
                        val selected = kotlin.math.abs(currentTemplateOpacity - op) < 0.08f
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onUpdateTemplateStyle(currentTemplateColorArgb, op) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (selected || eInkStyle.highContrast) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            tonalElevation = 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = borderWidth, color = MaterialTheme.colorScheme.outline)

            // Expandable canvas controls (add room around existing diagram without creating a new file)
            Text(
                text = if (strings.isEnglish) "Expand current canvas" else "Expandir lienzo actual",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onExpandHeight,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("expand_canvas_height_button"),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (strings.isEnglish) "Taller" else "Más alto", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onExpandWidth,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("expand_canvas_width_button"),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (strings.isEnglish) "Wider" else "Más ancho", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
