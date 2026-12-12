package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.PendingSyncConflict
import com.example.data.DocumentVersionEntry
import com.example.data.DraftRecoveryInfo
import com.example.data.DrawingEntity
import com.example.data.SyncedConflictEntry
import com.example.data.SyncedFileEntry
import com.example.data.SyncthingScanResult
import com.example.data.TrashedDrawing
import com.example.engine.BigmeProbeReport
import com.example.model.AppLanguage
import com.example.model.AppPreferencesState
import com.example.model.AppThemeMode
import com.example.model.CompanionApp
import com.example.model.InkEngineMode
import com.example.model.PalmRejectionMode
import com.example.model.ToolbarSize
import com.example.model.TouchInputMode
import com.example.ui.theme.LocalEInkStyle
import com.example.ui.theme.LocalStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiscardConfirmDialog(
    isSavedDocument: Boolean,
    hasUnsavedChanges: Boolean = true,
    hasCanvasContent: Boolean = true,
    onSaveChanges: () -> Unit,
    onClearCanvas: () -> Unit = {},
    onDiscardChanges: () -> Unit,
    onDismiss: () -> Unit
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = if (hasUnsavedChanges) {
                    strings.unsavedChangesTitle
                } else if (strings.isEnglish) {
                    "Canvas options"
                } else {
                    "Opciones del lienzo"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = if (strings.isEnglish) {
                    when {
                        hasUnsavedChanges && isSavedDocument -> "You can save, clear the entire canvas (undoable), or discard unsaved changes without deleting your original drawing."
                        hasUnsavedChanges -> "You have unsaved changes on this canvas. What would you like to do?"
                        else -> "What would you like to do with this canvas?"
                    }
                } else {
                    when {
                        hasUnsavedChanges && isSavedDocument -> "Puedes guardar, borrar todo el lienzo (se puede deshacer) o descartar los cambios sin eliminar tu dibujo original."
                        hasUnsavedChanges -> "Tienes cambios sin guardar en este lienzo. ¿Qué deseas hacer?"
                        else -> "¿Qué deseas hacer con este lienzo?"
                    }
                },
                style = MaterialTheme.typography.bodyLarge
            )
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasUnsavedChanges) {
                    Button(
                        onClick = onSaveChanges,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unsaved_save_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.saveChangesAction)
                    }
                }
                if (hasCanvasContent) {
                    OutlinedButton(
                        onClick = onClearCanvas,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_clear_canvas_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            width = if (eInkStyle.highContrast) 2.dp else 1.dp,
                            color = MaterialTheme.colorScheme.error
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (strings.isEnglish) "Clear entire canvas" else "Borrar todo el lienzo")
                    }
                }
                if (hasUnsavedChanges) {
                    OutlinedButton(
                        onClick = onDiscardChanges,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_discard_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            width = if (eInkStyle.highContrast) 2.dp else 1.dp,
                            color = MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.discardChangesAction)
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unsaved_continue_button")
                ) {
                    Text(strings.continueEditingAction)
                }
            }
        }
    )
}

@Composable
fun DraftRecoveryDialog(
    draft: DraftRecoveryInfo,
    onRecover: () -> Unit,
    onDismissDraft: () -> Unit
) {
    val strings = LocalStrings.current
    val formatter = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismissDraft,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        icon = {
            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(28.dp))
        },
        title = {
            Text(
                text = strings.draftRecoveryTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = if (strings.isEnglish) {
                    "An unsaved autosave draft of \"${draft.document.title}\" was found (${draft.document.totalStrokeCount} strokes · ${formatter.format(Date(draft.savedAtMs))}). Recover it?"
                } else {
                    "Se encontró un borrador automático sin guardar de \"${draft.document.title}\" (${draft.document.totalStrokeCount} trazos · ${formatter.format(Date(draft.savedAtMs))}). ¿Deseas recuperarlo?"
                },
                style = MaterialTheme.typography.bodyLarge
            )
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRecover,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recover_draft_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.recoverDraftAction)
                }
                TextButton(
                    onClick = onDismissDraft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dismiss_draft_button")
                ) {
                    Text(strings.dismissDraftAction)
                }
            }
        }
    )
}

@Composable
fun DeleteDrawingConfirmDialog(
    drawingTitle: String,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = strings.moveToTrashTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = if (strings.isEnglish) {
                    "\"$drawingTitle\" will be moved to Trash. You can restore it from the Trash tab at any time."
                } else {
                    "\"$drawingTitle\" se moverá a la Papelera. Podrás restaurarlo desde la pestaña Papelera si cambias de opinión."
                },
                style = MaterialTheme.typography.bodyLarge
            )
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onConfirmDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_move_to_trash_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = if (eInkStyle.highContrast) 2.dp else 1.dp,
                        color = MaterialTheme.colorScheme.error
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.moveToTrashAction)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.cancel)
                }
            }
        }
    )
}

@Composable
fun ApproveEmbedDialog(
    title: String,
    isExternalEditSession: Boolean,
    isSaving: Boolean,
    preferredCompanion: CompanionApp,
    includeTemplateInExport: Boolean,
    hasObsidianVaultLinked: Boolean,
    hasLocalExportFolderLinked: Boolean = false,
    isAppInstalled: (String?) -> Boolean,
    onTitleChanged: (String) -> Unit,
    onSelectCompanion: (CompanionApp) -> Unit,
    onToggleIncludeTemplate: (Boolean) -> Unit,
    onPickObsidianVaultFolder: () -> Unit,
    onPickLocalExportFolder: () -> Unit = {},
    onSaveToLocalFolder: () -> Unit = {},
    onCreateObsidianNote: () -> Unit,
    onExportEditableSvg: () -> Unit,
    onCopyEditDeepLink: () -> Unit,
    onSaveAndEmbed: (CompanionApp, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    var selectedTarget by remember(preferredCompanion) { mutableStateOf(preferredCompanion) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = if (isExternalEditSession) strings.saveChangesTitle else strings.saveOrEmbedTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isExternalEditSession) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        tonalElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (strings.isEnglish) {
                                    if (hasObsidianVaultLinked) {
                                        "The original file in your Obsidian folder will be updated in place without duplicates."
                                    } else {
                                        "Editing external file: link your Obsidian folder once to overwrite the original file in place."
                                    }
                                } else if (hasObsidianVaultLinked) {
                                    "Se actualizará el archivo original en tu carpeta de Obsidian sin crear copias duplicadas."
                                } else {
                                    "Editando archivo externo: vincula tu carpeta de Obsidian una sola vez para sobrescribir el archivo original sin duplicarlo."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!hasObsidianVaultLinked) {
                                    OutlinedButton(
                                    onClick = onPickObsidianVaultFolder,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dialog_link_obsidian_vault_button"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(strings.linkObsidianVault)
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = title,
                        onValueChange = onTitleChanged,
                        label = { Text(strings.drawingNameLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drawing_title_input")
                    )

                    Text(
                        text = strings.embedTargetLabel,
                        style = MaterialTheme.typography.labelLarge
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CompanionApp.entries.forEach { app ->
                            val selected = app == selectedTarget
                            val installed = isAppInstalled(app.packageName)
                            val subtitle = if (strings.isEnglish) {
                                when (app) {
                                    CompanionApp.OBSIDIAN -> if (hasObsidianVaultLinked) "Vault linked · saves & updates without duplicates" else if (installed) "Installed · link your vault to update in place" else "Share PNG or copy link"
                                    CompanionApp.JOPLIN -> if (installed) "Installed · share/paste" else "Send PNG or copy to clipboard"
                                    CompanionApp.UPNOTE -> if (installed) "Installed · share/paste" else "Send PNG or copy to clipboard"
                                    CompanionApp.GENERAL -> "Save editable PNG and share"
                                }
                            } else {
                                when (app) {
                                    CompanionApp.OBSIDIAN -> if (hasObsidianVaultLinked) "Bóveda vinculada · guarda y actualiza sin duplicar" else if (installed) "Instalada · vincula tu carpeta para actualizar sin duplicar" else "Compartir PNG o copiar enlace"
                                    CompanionApp.JOPLIN -> if (installed) "Instalada · compartir/pegar" else "Enviar PNG o copiar al portapapeles"
                                    CompanionApp.UPNOTE -> if (installed) "Instalada · compartir/pegar" else "Enviar PNG o copiar al portapapeles"
                                    CompanionApp.GENERAL -> "Guardar PNG editable y compartir"
                                }
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedTarget = app
                                        onSelectCompanion(app)
                                    }
                                    .testTag("target_${app.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        text = strings.companionLabel(app),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (selectedTarget == CompanionApp.OBSIDIAN && !hasObsidianVaultLinked) {
                        OutlinedButton(
                            onClick = onPickObsidianVaultFolder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialog_link_obsidian_vault_button"),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.linkObsidianVault)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.includeTemplateSwitch,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = includeTemplateInExport,
                        onCheckedChange = onToggleIncludeTemplate
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveToLocalFolder,
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_to_local_folder_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (strings.isEnglish) {
                                if (hasLocalExportFolderLinked) "Save to local folder" else "Save locally (Pictures)"
                            } else {
                                if (hasLocalExportFolderLinked) "Guardar en carpeta local" else "Guardar en carpeta local"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onPickLocalExportFolder,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("pick_local_export_folder_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (hasLocalExportFolderLinked) strings.changeFolder else strings.pickFolder)
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val saveDirectlyWithoutShare = isExternalEditSession ||
                    (selectedTarget == CompanionApp.OBSIDIAN && hasObsidianVaultLinked)
                Button(
                    onClick = { onSaveAndEmbed(selectedTarget, !saveDirectlyWithoutShare) },
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_embed_share_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = if (saveDirectlyWithoutShare) Icons.Rounded.Check else Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isExternalEditSession -> strings.saveChangesAction
                            selectedTarget == CompanionApp.OBSIDIAN && hasObsidianVaultLinked -> strings.saveToObsidianAndCopy
                            strings.isEnglish -> "Embed in ${strings.companionLabel(selectedTarget)}"
                            else -> "Incrustar en ${strings.companionLabel(selectedTarget)}"
                        }
                    )
                }

                if (!isExternalEditSession && selectedTarget == CompanionApp.OBSIDIAN && hasObsidianVaultLinked) {
                    OutlinedButton(
                        onClick = onCreateObsidianNote,
                        enabled = !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_obsidian_new_note_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.createObsidianNote)
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (isExternalEditSession) {
                                onSaveAndEmbed(selectedTarget, true)
                            } else {
                                onSaveAndEmbed(selectedTarget, false)
                            }
                        },
                        enabled = !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_save_copy_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isExternalEditSession) Icons.Rounded.Share else Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isExternalEditSession) strings.saveCopyOrShare
                            else strings.saveAndCopyClipboard
                        )
                    }
                }

                TextButton(
                    onClick = onExportEditableSvg,
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_editable_svg_button")
                ) {
                    Text(strings.exportSvgAction)
                }

                if (selectedTarget == CompanionApp.JOPLIN || selectedTarget == CompanionApp.UPNOTE) {
                    TextButton(
                        onClick = onCopyEditDeepLink,
                        enabled = !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_edit_deeplink_button")
                    ) {
                        Text(
                            if (strings.isEnglish) "Copy edit link for ${selectedTarget.label}"
                            else "Copiar enlace de edición para ${selectedTarget.label}"
                        )
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.cancel)
                }
            }
        }
    )
}

@Composable
fun SyncConflictDialog(
    conflict: PendingSyncConflict,
    onKeepBoth: () -> Unit,
    onUseRemote: () -> Unit,
    onOverwriteRemote: () -> Unit,
    onDismiss: () -> Unit
) {
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        icon = {
            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(28.dp))
        },
        title = {
            Text(
                text = strings.syncConflictTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (strings.isEnglish) {
                        "\"${conflict.existingFileName}\" was modified on another device while you were editing it here. Nothing will be overwritten without your choice."
                    } else {
                        "El archivo \"${conflict.existingFileName}\" fue modificado en otro dispositivo mientras lo editabas aquí. No se sobrescribirá nada sin tu decisión."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (strings.isEnglish) {
                                "Your local version: ${conflict.localDocument.totalStrokeCount} strokes (${conflict.localDocument.pages.size} pg.)"
                            } else {
                                "Tu versión local: ${conflict.localDocument.totalStrokeCount} trazos (${conflict.localDocument.pages.size} pág.)"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = if (strings.isEnglish) {
                                "Remote version (Syncthing): ${conflict.remoteDocument.totalStrokeCount} strokes (${conflict.remoteDocument.pages.size} pg.)"
                            } else {
                                "Versión remota (Syncthing): ${conflict.remoteDocument.totalStrokeCount} trazos (${conflict.remoteDocument.pages.size} pág.)"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onKeepBoth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_keep_both_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(strings.keepBothVersions)
                }
                OutlinedButton(
                    onClick = onUseRemote,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_use_remote_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(strings.useRemoteVersion)
                }
                OutlinedButton(
                    onClick = onOverwriteRemote,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_overwrite_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        if (eInkStyle.highContrast) 2.dp else 1.dp,
                        MaterialTheme.colorScheme.error
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(strings.overwriteWithLocal)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.decideLater)
                }
            }
        }
    )
}

@Composable
fun VersionHistoryDialog(
    documentTitle: String,
    versions: List<DocumentVersionEntry>,
    onRestoreVersion: (DocumentVersionEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalStrings.current
    val formatter = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        icon = {
            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(26.dp))
        },
        title = {
            Text(
                text = strings.versionHistoryTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (strings.isEnglish) {
                        "Local backup snapshots for \"$documentTitle\". Restoring an older version first backs up your current state."
                    } else {
                        "Copias de seguridad locales de \"$documentTitle\". Restaurar una versión anterior guarda primero una copia del estado actual."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (versions.isEmpty()) {
                    Text(
                        text = if (strings.isEnglish) {
                            "No saved versions for this drawing yet. Tap Done (✓) to create the first backup snapshot."
                        } else {
                            "Aún no hay versiones guardadas de este dibujo. Pulsa Listo (✓) para crear la primera copia en el historial."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(versions, key = { it.fileName }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                tonalElevation = 0.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = formatter.format(Date(entry.savedAtMs)),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = if (strings.isEnglish) "${entry.strokeCount} strokes · ${entry.reason}" else "${entry.strokeCount} trazos · ${entry.reason}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { onRestoreVersion(entry) },
                                        modifier = Modifier.testTag("restore_version_${entry.fileName}")
                                    ) {
                                        Text(strings.restore)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryAndSettingsSheet(
    preferences: AppPreferencesState,
    savedDrawings: List<DrawingEntity>,
    trashedDrawings: List<TrashedDrawing>,
    syncthingScanResult: SyncthingScanResult?,
    bigmeProbeReport: BigmeProbeReport,
    onDismiss: () -> Unit,
    onNewDrawing: () -> Unit,
    onOpenDrawing: (DrawingEntity) -> Unit,
    onDeleteDrawing: (DrawingEntity) -> Unit,
    onRestoreTrashed: (String) -> Unit,
    onPermanentlyDeleteTrashed: (String) -> Unit,
    onOpenVersionHistory: () -> Unit,
    onPickExternalImage: () -> Unit,
    onPickObsidianVaultFolder: () -> Unit,
    onClearObsidianVaultFolder: () -> Unit,
    onPickSyncthingFolder: () -> Unit,
    onClearSyncthingFolder: () -> Unit,
    onScanSyncthingFolder: () -> Unit,
    onOpenSyncedDocument: (SyncedFileEntry) -> Unit,
    onImportConflictCopy: (SyncedConflictEntry) -> Unit,
    onSetEInkOptimized: (Boolean) -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetMonochromeMode: (Boolean) -> Unit,
    onSetToolbarSize: (ToolbarSize) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onTriggerEInkRefresh: () -> Unit,
    onSetTouchInputMode: (TouchInputMode) -> Unit,
    onSetPalmRejectionMode: (PalmRejectionMode) -> Unit,
    onSetPressureSensitivity: (Boolean) -> Unit,
    onSetInkEngineMode: (InkEngineMode) -> Unit,
    onSetMotionPredictionEnabled: (Boolean) -> Unit,
    onSetShowPerformanceHud: (Boolean) -> Unit,
    onSetShowRawStrokeDiagnostic: (Boolean) -> Unit = {},
    onCopyDiagnostics: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val eInkStyle = LocalEInkStyle.current
    val strings = LocalStrings.current
    var selectedTab by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Segmented Tabs: Ajustes / Dibujos / Papelera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    strings.tabSettings,
                    "${strings.tabDrawings} (${savedDrawings.size})",
                    "${strings.tabTrash} (${trashedDrawings.size})"
                ).forEachIndexed { idx, label ->
                    val selected = selectedTab == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedTab = idx }
                            .testTag("sheet_tab_$idx"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            if (selectedTab == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Language switcher (Instant Español / English)
                    Text(
                        text = strings.languageTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            val selected = preferences.language == lang
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetLanguage(lang) }
                                    .testTag("language_${lang.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Text(
                                    text = lang.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // E-Ink & Bigme B7 Pro Optimization
                    SettingToggleRow(
                        title = strings.einkModeTitle,
                        subtitle = strings.einkModeSubtitle,
                        checked = preferences.eInkOptimized,
                        testTag = "switch_eink_mode",
                        onCheckedChange = onSetEInkOptimized
                    )

                    SettingToggleRow(
                        title = strings.monochromeTitle,
                        subtitle = strings.monochromeSubtitle,
                        checked = preferences.monochromeMode,
                        testTag = "switch_monochrome_mode",
                        onCheckedChange = onSetMonochromeMode
                    )

                    Text(
                        text = strings.toolbarSizeTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToolbarSize.entries.forEach { sizeOption ->
                            val selected = preferences.toolbarSize == sizeOption
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetToolbarSize(sizeOption) }
                                    .testTag("toolbar_size_${sizeOption.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Text(
                                    text = strings.toolbarSizeLabel(sizeOption),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp)
                                )
                            }
                        }
                    }

                    // Theme selector: Claro / Oscuro / E-Ink Alto Contraste
                    Text(
                        text = if (strings.isEnglish) "Visual theme" else "Tema visual",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = mode == preferences.themeMode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetThemeMode(mode) }
                                    .testTag("theme_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    Text(
                                        text = strings.themeLabel(mode),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Touch input mode: Stylus / Dedo / Navegar
                    Text(
                        text = if (strings.isEnglish) "Touch mode" else "Modo táctil",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TouchInputMode.entries.forEach { mode ->
                            val selected = mode == preferences.touchInputMode
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetTouchInputMode(mode) }
                                    .testTag("touch_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = strings.touchModeLabel(mode),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = strings.touchModeDesc(mode),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onTriggerEInkRefresh()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("button_eink_refresh"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (strings.isEnglish) "Refresh E-Ink display (clear ghosting)" else "Refrescar pantalla E-Ink (limpiar ghosting)")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Stylus & Palm Rejection
                    Text(
                        text = if (strings.isEnglish) "Palm Rejection" else "Rechazo de palma (Palm Rejection)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PalmRejectionMode.entries.forEach { mode ->
                            val selected = mode == preferences.palmRejectionMode
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetPalmRejectionMode(mode) }
                                    .testTag("palm_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = strings.palmModeLabel(mode),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = strings.palmModeDesc(mode),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    SettingToggleRow(
                        title = if (strings.isEnglish) "Stylus pressure sensitivity" else "Sensibilidad a la presión del stylus",
                        subtitle = if (strings.isEnglish) "Modulates stroke thickness according to pen pressure" else "Modula el grosor del trazo según la presión del lápiz",
                        checked = preferences.pressureSensitivity,
                        testTag = "switch_pressure",
                        onCheckedChange = onSetPressureSensitivity
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text(
                        text = if (strings.isEnglish) "Ink engine & diagnostics" else "Motor de escritura y diagnóstico",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InkEngineMode.entries.forEach { mode ->
                            val selected = mode == preferences.inkEngineMode
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSetInkEngineMode(mode) }
                                    .testTag("engine_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (eInkStyle.highContrast || selected) 1.8.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                tonalElevation = 0.dp
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = strings.inkEngineLabel(mode),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = strings.inkEngineDesc(mode),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    SettingToggleRow(
                        title = if (strings.isEnglish) "Motion Prediction" else "Predicción de movimiento (Motion Prediction)",
                        subtitle = if (strings.isEnglish) {
                            "Visually predicts the stroke tip without saving predicted points (recommended for OLED/LCD; automatically skipped on E-Ink)"
                        } else {
                            "Anticipa la punta visualmente sin guardar puntos predichos (recomendado en OLED/LCD; desactivado automáticamente en E-Ink)"
                        },
                        checked = preferences.motionPredictionEnabled,
                        testTag = "switch_motion_prediction",
                        onCheckedChange = onSetMotionPredictionEnabled
                    )

                    SettingToggleRow(
                        title = if (strings.isEnglish) "Performance diagnostics HUD" else "Panel de diagnóstico de rendimiento",
                        subtitle = if (strings.isEnglish) {
                            "Shows touch time, render latency, cache stats, and memory usage (updates on pen-up to stay E-Ink friendly)"
                        } else {
                            "Muestra tiempos de tacto, renderizado, latencia de software, caché y uso de memoria (se actualiza al soltar el lápiz para no interferir en E-Ink)"
                        },
                        checked = preferences.showPerformanceHud,
                        testTag = "switch_performance_hud",
                        onCheckedChange = onSetShowPerformanceHud
                    )

                    SettingToggleRow(
                        title = if (strings.isEnglish) "Diagnostic: compare raw vs processed" else "Diagnóstico: comparar raw vs procesado",
                        subtitle = if (strings.isEnglish) {
                            "Draws original captured stylus points (blue dots / red line) over the processed stroke"
                        } else {
                            "Superpone los puntos originales del stylus (puntos azules / línea roja) sobre el trazo procesado"
                        },
                        checked = preferences.showRawStrokeDiagnostic,
                        testTag = "switch_raw_stroke_diagnostic",
                        onCheckedChange = onSetShowRawStrokeDiagnostic
                    )

                    // Bigme / E-Ink Hardware Capability Diagnostic Card
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bigme_probe_card"),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        tonalElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (strings.isEnglish) "E-Ink / Bigme Hardware Probe" else "Sonda de hardware E-Ink / Bigme",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = if (strings.isEnglish) "Device: ${bigmeProbeReport.deviceLabel}" else "Equipo: ${bigmeProbeReport.deviceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (strings.isEnglish) "Active engine: ${bigmeProbeReport.activeBackendName}" else "Motor activo: ${bigmeProbeReport.activeBackendName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "HandwrittenClient: ${if (bigmeProbeReport.handwrittenClientFound) (if (strings.isEnglish) "PRESENT" else "PRESENTE") else "NO"} · ${bigmeProbeReport.handwrittenStatus}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "XrzEinkManager: ${if (bigmeProbeReport.xrzEinkManagerFound) (if (strings.isEnglish) "PRESENT" else "PRESENTE") else "NO"} · ${if (strings.isEnglish) "Daemon events" else "Eventos daemon"}: ${bigmeProbeReport.daemonInputEventsCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            var copiedDiag by remember { mutableStateOf(false) }
                            OutlinedButton(
                                onClick = {
                                    onCopyDiagnostics(bigmeProbeReport.toCopyableText())
                                    copiedDiag = true
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .testTag("copy_bigme_diagnostics_button"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (strings.isEnglish) {
                                        if (copiedDiag) "Diagnostics copied to clipboard" else "Copy Bigme diagnostics"
                                    } else {
                                        if (copiedDiag) "Diagnóstico copiado al portapapeles" else "Copiar diagnóstico Bigme"
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Obsidian Vault SAF folder
                    Text(
                        text = if (strings.isEnglish) "Obsidian Vault (Attachments folder)" else "Bóveda de Obsidian (Carpeta de adjuntos)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    val vaultUri = preferences.obsidianVaultTreeUri
                    Text(
                        text = if (vaultUri != null) {
                            if (strings.isEnglish) {
                                "Linked folder: ${Uri.parse(vaultUri).lastPathSegment ?: vaultUri}"
                            } else {
                                "Carpeta vinculada: ${Uri.parse(vaultUri).lastPathSegment ?: vaultUri}"
                            }
                        } else {
                            if (strings.isEnglish) {
                                "Link your vault's attachments folder to save PNGs directly without extra steps."
                            } else {
                                "Vincula la carpeta de adjuntos de tu bóveda para guardar PNGs directamente sin pasos extra."
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickObsidianVaultFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_obsidian_vault_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (vaultUri != null) strings.changeFolder else strings.pickFolder)
                        }
                        if (vaultUri != null) {
                            TextButton(onClick = onClearObsidianVaultFolder) {
                                Text(strings.removeFolder)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Syncthing Local-First Sync Folder
                    Text(
                        text = strings.syncthingTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                    val syncUri = preferences.syncthingFolderTreeUri
                    Text(
                        text = if (syncUri != null) {
                            if (strings.isEnglish) {
                                "Syncthing folder: ${Uri.parse(syncUri).lastPathSegment ?: syncUri}. Saves portable .inkopad.svg sources (your external Syncthing app handles syncing)."
                            } else {
                                "Carpeta Syncthing: ${Uri.parse(syncUri).lastPathSegment ?: syncUri}. Guarda fuentes portátiles .inkopad.svg (tu app Syncthing externa realiza el envío entre dispositivos)."
                            }
                        } else {
                            if (strings.isEnglish) {
                                "Choose a folder accessible by your external Syncthing app. Never syncs SQLite databases or internal Joplin/UpNote folders."
                            } else {
                                "Elige una carpeta accesible para tu cliente Syncthing externo. Nunca sincroniza bases de datos SQLite ni carpetas internas de Joplin/UpNote."
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickSyncthingFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_syncthing_folder_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (syncUri != null) strings.changeFolder else strings.pickFolder)
                        }
                        if (syncUri != null) {
                            OutlinedButton(
                                onClick = onScanSyncthingFolder,
                                modifier = Modifier.testTag("scan_syncthing_button"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Scan folder", modifier = Modifier.size(18.dp))
                            }
                            TextButton(onClick = onClearSyncthingFolder) {
                                Text(strings.removeFolder)
                            }
                        }
                    }

                    if (syncUri != null && syncthingScanResult != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("syncthing_status_card"),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            tonalElevation = 0.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (strings.isEnglish) {
                                        "In Syncthing folder: ${syncthingScanResult.documents.size} .inkopad.svg drawings" +
                                            if (syncthingScanResult.skippedIncompleteCount > 0) {
                                                " · ${syncthingScanResult.skippedIncompleteCount} syncing"
                                            } else ""
                                    } else {
                                        "En carpeta Syncthing: ${syncthingScanResult.documents.size} dibujos .inkopad.svg" +
                                            if (syncthingScanResult.skippedIncompleteCount > 0) {
                                                " · ${syncthingScanResult.skippedIncompleteCount} en transferencia"
                                            } else ""
                                    },
                                    style = MaterialTheme.typography.labelMedium
                                )
                                if (syncthingScanResult.conflicts.isNotEmpty()) {
                                    Text(
                                        text = if (strings.isEnglish) {
                                            "Syncthing conflicts detected (${syncthingScanResult.conflicts.size}):"
                                        } else {
                                            "Conflictos de Syncthing detectados (${syncthingScanResult.conflicts.size}):"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    syncthingScanResult.conflicts.take(4).forEach { conflict ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (strings.isEnglish) "${conflict.title} (${conflict.strokeCount} strokes)" else "${conflict.title} (${conflict.strokeCount} trazos)",
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(onClick = { onImportConflictCopy(conflict) }) {
                                                Text(strings.importCopyAction, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                                syncthingScanResult.documents.take(5).forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (strings.isEnglish) "${entry.title} (${entry.strokeCount} strokes)" else "${entry.title} (${entry.strokeCount} trazos)",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { onOpenSyncedDocument(entry) }) {
                                            Text(strings.openAction, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (selectedTab == 1) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onNewDrawing()
                                onDismiss()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("new_drawing_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.newCanvas)
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onPickExternalImage()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_external_image_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.openImage)
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenVersionHistory,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_version_history_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.versionHistoryButton)
                    }

                    if (savedDrawings.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            tonalElevation = 0.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Draw,
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = strings.emptyLibraryTitle,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (strings.isEnglish) {
                                        "Draw and tap ✓ to save or embed in Obsidian, Joplin, UpNote, or a local folder. You can reopen drawings here or from your notes to keep editing strokes."
                                    } else {
                                        "Dibuja y pulsa ✓ para guardar o incrustar en Obsidian, Joplin, UpNote o una carpeta local. Podrás reabrirlos aquí o desde tus notas para seguir editando los trazos."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val formatter = remember {
                            SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(savedDrawings, key = { it.id }) { item ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onOpenDrawing(item) }
                                        .testTag("saved_drawing_${item.id}"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        if (eInkStyle.highContrast) 1.5.dp else 1.dp,
                                        MaterialTheme.colorScheme.outline
                                    ),
                                    tonalElevation = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (strings.isEnglish) {
                                                    "${item.strokeCount} strokes · ${item.companionTarget} · ${formatter.format(Date(item.updatedAt))}"
                                                } else {
                                                    "${item.strokeCount} trazos · ${item.companionTarget} · ${formatter.format(Date(item.updatedAt))}"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onDeleteDrawing(item) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Delete,
                                                contentDescription = strings.moveToTrashAction
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Tab 2: Recoverable Trash (Papelera)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (trashedDrawings.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            tonalElevation = 0.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestoreFromTrash,
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = strings.emptyTrashTitle,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (strings.isEnglish) {
                                        "When you delete a drawing from your library, it is kept here so you can restore it anytime."
                                    } else {
                                        "Cuando elimines un dibujo desde tu biblioteca, se guardará aquí para que puedas recuperarlo en cualquier momento."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val formatter = remember {
                            SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(trashedDrawings, key = { it.id }) { item ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("trashed_drawing_${item.id}"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        if (eInkStyle.highContrast) 1.5.dp else 1.dp,
                                        MaterialTheme.colorScheme.outline
                                    ),
                                    tonalElevation = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (strings.isEnglish) {
                                                    "${item.strokeCount} strokes · deleted ${formatter.format(Date(item.deletedAtMs))}"
                                                } else {
                                                    "${item.strokeCount} trazos · eliminado ${formatter.format(Date(item.deletedAtMs))}"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRestoreTrashed(item.id) },
                                            modifier = Modifier.testTag("restore_trash_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.RestoreFromTrash,
                                                contentDescription = strings.restore
                                            )
                                        }
                                        IconButton(
                                            onClick = { onPermanentlyDeleteTrashed(item.id) },
                                            modifier = Modifier.testTag("delete_trash_forever_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteForever,
                                                contentDescription = strings.delete,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
