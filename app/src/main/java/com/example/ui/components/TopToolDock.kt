package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.ModeEdit
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.DrawingTool
import com.example.model.PaperTemplate
import com.example.model.PenConfig
import com.example.model.PenStyle
import com.example.model.ToolbarSize
import com.example.ui.theme.ApproveGreen
import com.example.ui.theme.DiscardRed
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings

@Composable
fun TopToolDock(
    activeTool: DrawingTool,
    penConfig: PenConfig,
    activeTemplate: PaperTemplate,
    toolbarSize: ToolbarSize = ToolbarSize.NORMAL,
    canUndo: Boolean,
    canRedo: Boolean,
    isPenMenuOpen: Boolean,
    isHighlighterMenuOpen: Boolean,
    isBrushMenuOpen: Boolean,
    isEraserMenuOpen: Boolean,
    isTemplateMenuOpen: Boolean,
    onOpenLibrary: () -> Unit,
    onPenClick: () -> Unit,
    onHighlighterClick: () -> Unit,
    onBrushClick: () -> Unit,
    onEraserClick: () -> Unit,
    onSelectTool: (DrawingTool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTemplateClick: () -> Unit,
    onImportImageClick: () -> Unit,
    onDiscardClick: () -> Unit,
    onApproveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eInkStyle = LocalEInkStyle.current
    val borderColor = MaterialTheme.colorScheme.outline
    val borderWidth = if (eInkStyle.highContrast) 2.dp else 1.dp

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isWide = maxWidth >= 500.dp
                val isUltraCompact = maxWidth < 380.dp
                val baseButton = when {
                    isWide -> 36.dp
                    isUltraCompact -> 29.dp
                    else -> 33.dp
                }
                val buttonSize = (baseButton.value * toolbarSize.scaleFactor).coerceIn(27f, 46f).dp
                val baseIcon = when {
                    isWide -> 18.dp
                    isUltraCompact -> 15.dp
                    else -> 17.dp
                }
                val iconSize = (baseIcon.value * toolbarSize.scaleFactor).coerceIn(14f, 23f).dp
                val hPadding = if (isWide) 6.dp else 4.dp
                val itemGap = when {
                    isWide -> 3.dp
                    isUltraCompact -> 2.dp
                    else -> 2.dp
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPadding, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isWide) 5.dp else 3.dp)
                ) {
                    // Left group: Library + Drawing tools (horizontally scrollable on narrow phones, full row on Bigme B7 Pro)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(itemGap)
                    ) {
                        DockIconButton(
                            icon = Icons.Rounded.FolderOpen,
                            contentDescription = "Notas y ajustes",
                            selected = false,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "library_button",
                            onClick = onOpenLibrary
                        )

                        DockVerticalDivider(borderColor)

                        PenDockButton(
                            selected = activeTool == DrawingTool.PEN,
                            menuOpen = isPenMenuOpen,
                            penConfig = penConfig,
                            highContrast = eInkStyle.highContrast,
                            compact = !isWide,
                            buttonHeight = buttonSize,
                            onClick = onPenClick
                        )

                        DockIconButton(
                            icon = Icons.Rounded.BorderColor,
                            contentDescription = "Resaltador",
                            selected = activeTool == DrawingTool.HIGHLIGHTER || isHighlighterMenuOpen,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "tool_highlighter",
                            onClick = onHighlighterClick
                        )

                        DockIconButton(
                            icon = Icons.Rounded.Brush,
                            contentDescription = "Pinceles artísticos",
                            selected = activeTool == DrawingTool.BRUSH || isBrushMenuOpen,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "tool_brush",
                            onClick = onBrushClick
                        )

                        DockIconButton(
                            icon = if (activeTool == DrawingTool.ERASER) Icons.Rounded.AutoFixNormal else Icons.Outlined.AutoFixNormal,
                            contentDescription = "Borrador",
                            selected = activeTool == DrawingTool.ERASER || isEraserMenuOpen,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "tool_eraser",
                            onClick = onEraserClick
                        )

                        DockIconButton(
                            icon = if (activeTool == DrawingTool.SELECTOR) Icons.Rounded.SelectAll else Icons.Outlined.SelectAll,
                            contentDescription = "Selector",
                            selected = activeTool == DrawingTool.SELECTOR,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "tool_selector",
                            onClick = { onSelectTool(DrawingTool.SELECTOR) }
                        )

                        DockVerticalDivider(borderColor)

                        DockIconButton(
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "Deshacer",
                            selected = false,
                            enabled = canUndo,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "action_undo",
                            onClick = onUndo
                        )

                        DockIconButton(
                            icon = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = "Rehacer",
                            selected = false,
                            enabled = canRedo,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "action_redo",
                            onClick = onRedo
                        )

                        val templateIcon = when (activeTemplate) {
                            PaperTemplate.LINED -> Icons.Rounded.HorizontalRule
                            PaperTemplate.GRID -> Icons.Rounded.GridOn
                            PaperTemplate.DOTTED -> Icons.Rounded.Apps
                            PaperTemplate.BLANK -> Icons.Outlined.GridOn
                        }
                        DockIconButton(
                            icon = templateIcon,
                            contentDescription = "Plantilla de papel",
                            selected = isTemplateMenuOpen,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "action_templates",
                            onClick = onTemplateClick
                        )

                        DockIconButton(
                            icon = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Importar imagen al lienzo",
                            selected = false,
                            enabled = true,
                            highContrast = eInkStyle.highContrast,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            testTag = "action_import_image",
                            onClick = onImportImageClick
                        )
                    }

                    // Right group: Discard (X) & Approve (✓)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isWide) 4.dp else 3.dp)
                    ) {
                        ActionDecisionButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Descartar o eliminar dibujo",
                            isApprove = false,
                            showLabel = false,
                            highContrast = eInkStyle.highContrast,
                            buttonHeight = buttonSize,
                            testTag = "discard_button",
                            onClick = onDiscardClick
                        )

                        ActionDecisionButton(
                            icon = Icons.Rounded.Check,
                            contentDescription = "Aprobar dibujo para guardar o incrustar",
                            isApprove = true,
                            showLabel = false,
                            highContrast = eInkStyle.highContrast,
                            buttonHeight = buttonSize,
                            testTag = "approve_button",
                            onClick = onApproveClick
                        )
                    }
                }
            }
            HorizontalDivider(thickness = borderWidth, color = borderColor)
        }
    }
}

@Composable
private fun PenDockButton(
    selected: Boolean,
    menuOpen: Boolean,
    penConfig: PenConfig,
    highContrast: Boolean,
    compact: Boolean,
    buttonHeight: Dp,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val bgColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fgColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val border = BorderStroke(
        width = if (highContrast || selected) 1.6.dp else 1.dp,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    )

    Surface(
        modifier = Modifier
            .height(buttonHeight)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("tool_pen"),
        shape = shape,
        color = bgColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 5.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp)
        ) {
            val penIcon = when {
                penConfig.penStyle == PenStyle.CALLIGRAPHY -> Icons.Rounded.HistoryEdu
                penConfig.penStyle == PenStyle.PENCIL -> Icons.Rounded.ModeEdit
                selected -> Icons.Rounded.Create
                else -> Icons.Outlined.Create
            }
            Icon(
                imageVector = penIcon,
                contentDescription = penConfig.penStyle.label,
                tint = fgColor,
                modifier = Modifier.size(if (compact) 16.dp else 18.dp)
            )
            val dotDp = (4.5f + (penConfig.activeWidthDp / 24f) * 6.5f).dp
            Box(
                modifier = Modifier
                    .size(if (compact) 12.dp else 14.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color.White else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(dotDp)
                        .clip(CircleShape)
                        .background(Color(penConfig.activeColorArgb))
                        .border(0.75.dp, Color.Black.copy(alpha = 0.25f), CircleShape)
                )
            }
            if (!compact) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = if (menuOpen) "Cerrar opciones de bolígrafo" else "Opciones de bolígrafo",
                    tint = fgColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun DockIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    enabled: Boolean,
    highContrast: Boolean,
    buttonSize: Dp,
    iconSize: Dp,
    testTag: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val bgColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fgColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (highContrast) 0.28f else 0.32f)
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = BorderStroke(
        width = if (highContrast) 1.5.dp else 1.dp,
        color = when {
            selected -> MaterialTheme.colorScheme.primary
            !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.outline
        }
    )

    Surface(
        modifier = Modifier
            .size(buttonSize)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = bgColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fgColor,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun ActionDecisionButton(
    icon: ImageVector,
    contentDescription: String,
    isApprove: Boolean,
    showLabel: Boolean,
    highContrast: Boolean,
    buttonHeight: Dp,
    testTag: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val bgColor = when {
        highContrast && isApprove -> Color.Black
        highContrast && !isApprove -> Color.White
        isApprove -> ApproveGreen
        else -> MaterialTheme.colorScheme.surface
    }
    val fgColor = when {
        highContrast && isApprove -> Color.White
        highContrast && !isApprove -> Color.Black
        isApprove -> Color.White
        else -> DiscardRed
    }
    val borderColor = when {
        highContrast -> Color.Black
        isApprove -> ApproveGreen
        else -> DiscardRed
    }

    Surface(
        modifier = Modifier
            .height(buttonHeight)
            .then(if (!showLabel) Modifier.width(buttonHeight) else Modifier)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = bgColor,
        border = BorderStroke(if (highContrast) 2.dp else 1.2.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = if (showLabel) Modifier.padding(horizontal = 10.dp) else Modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fgColor,
                modifier = Modifier.size(19.dp)
            )
            if (showLabel) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = LocalStrings.current.done,
                    style = MaterialTheme.typography.labelLarge,
                    color = fgColor
                )
            }
        }
    }
}

@Composable
private fun DockVerticalDivider(color: Color) {
    Box(
        modifier = Modifier
            .padding(horizontal = 1.dp)
            .width(1.dp)
            .height(18.dp)
            .background(color)
    )
}
