package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.codec.InkopadDocument
import com.example.codec.SvgDocumentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SyncedFileEntry(
    val documentId: String,
    val title: String,
    val fileName: String,
    val documentUri: Uri,
    val contentHash: String,
    val strokeCount: Int,
    val pageCount: Int,
    val updatedAtMs: Long
)

data class SyncedConflictEntry(
    val fileName: String,
    val documentUri: Uri,
    val documentId: String?,
    val title: String,
    val strokeCount: Int,
    val lastModifiedMs: Long
)

data class SyncthingScanResult(
    val documents: List<SyncedFileEntry> = emptyList(),
    val conflicts: List<SyncedConflictEntry> = emptyList(),
    val skippedIncompleteCount: Int = 0,
    val invalidCorruptCount: Int = 0,
    val scannedAtMs: Long = System.currentTimeMillis()
)

sealed class SyncthingWriteResult {
    data class Saved(
        val documentUri: Uri,
        val fileName: String,
        val contentHash: String,
        val createdNewFile: Boolean
    ) : SyncthingWriteResult()

    data class ConflictDetected(
        val existingUri: Uri,
        val existingFileName: String,
        val remoteDocument: InkopadDocument,
        val remoteHash: String
    ) : SyncthingWriteResult()

    data class Error(val message: String) : SyncthingWriteResult()
}

/**
 * Local-first Syncthing-compatible SAF folder manager.
 *
 * Key guarantees:
 * - Syncs ONLY portable `.inkopad.svg` source files (never active SQLite DBs or Joplin/UpNote internals).
 * - Matches documents by persistent `documentId` independent of file path or renames.
 * - Ignores incomplete Syncthing transfer files (`.syncthing.*.tmp`, `~syncthing~*.tmp`).
 * - Detects external edits via SHA-256 content hash before overwriting (never silently clobbers another device's edits).
 * - Detects and surfaces Syncthing `*.sync-conflict-*` files for safe manual resolution.
 */
class SyncthingFolderManager(private val context: Context) {

    suspend fun scanFolder(treeUri: Uri): SyncthingScanResult = withContext(Dispatchers.IO) {
        val docs = ArrayList<SyncedFileEntry>()
        val conflicts = ArrayList<SyncedConflictEntry>()
        var skippedIncomplete = 0
        var invalidCorrupt = 0

        runCatching {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            scanRecursive(
                treeUri = treeUri,
                parentDocId = treeDocId,
                maxDepth = 3,
                docs = docs,
                conflicts = conflicts,
                onSkippedIncomplete = { skippedIncomplete++ },
                onInvalidCorrupt = { invalidCorrupt++ }
            )
        }

        SyncthingScanResult(
            documents = docs.sortedByDescending { it.updatedAtMs },
            conflicts = conflicts.sortedByDescending { it.lastModifiedMs },
            skippedIncompleteCount = skippedIncomplete,
            invalidCorruptCount = invalidCorrupt,
            scannedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun readDocumentWithHash(docUri: Uri): Pair<InkopadDocument, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(docUri)?.use { it.readBytes() }
                ?: return@withContext null
            val doc = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8))
                ?: return@withContext null
            doc to VersionHistoryManager.sha256Hex(bytes)
        }.getOrNull()
    }

    /**
     * Writes [document] to the linked Syncthing SAF folder with external change detection.
     * If a file for `document.documentId` already exists and its SHA-256 hash differs from
     * [expectedBaseHash] (and [forceOverwrite] is false), returns [SyncthingWriteResult.ConflictDetected]
     * instead of silently overwriting modifications from another device.
     */
    suspend fun writeDocumentCheckingConflict(
        treeUri: Uri,
        document: InkopadDocument,
        expectedBaseHash: String?,
        knownDocumentUri: Uri? = null,
        forceOverwrite: Boolean = false,
        includeTemplateInVisualSvg: Boolean = true,
        density: Float = 2f
    ): SyncthingWriteResult = withContext(Dispatchers.IO) {
        try {
            val svgBytes = SvgDocumentCodec.encodeToSvg(
                document = document,
                includeTemplateInVisualSvg = includeTemplateInVisualSvg,
                density = density
            ).toByteArray(Charsets.UTF_8)
            val newHash = VersionHistoryManager.sha256Hex(svgBytes)

            // 1. Locate existing file by knownDocumentUri or persistent documentId inside the Syncthing folder
            val existing = findExistingByDocumentId(treeUri, document.documentId, knownDocumentUri)
            if (existing != null) {
                val (existingUri, existingName, existingBytes) = existing
                val currentDiskHash = VersionHistoryManager.sha256Hex(existingBytes)
                val remoteDoc = SvgDocumentCodec.decodeFromSvg(String(existingBytes, Charsets.UTF_8))

                // If the file on disk changed externally compared to what we opened/saved last, DO NOT overwrite silently!
                if (!forceOverwrite &&
                    remoteDoc != null &&
                    currentDiskHash != newHash &&
                    (expectedBaseHash == null || currentDiskHash != expectedBaseHash)
                ) {
                    return@withContext SyncthingWriteResult.ConflictDetected(
                        existingUri = existingUri,
                        existingFileName = existingName,
                        remoteDocument = remoteDoc,
                        remoteHash = currentDiskHash
                    )
                }

                val written = context.contentResolver.openOutputStream(existingUri, "wt")?.use { out ->
                    out.write(svgBytes)
                    out.flush()
                    true
                } ?: false
                return@withContext if (written) {
                    SyncthingWriteResult.Saved(
                        documentUri = existingUri,
                        fileName = existingName,
                        contentHash = newHash,
                        createdNewFile = false
                    )
                } else {
                    SyncthingWriteResult.Error("No se pudo escribir en $existingName")
                }
            }

            // 2. New document in Syncthing folder: create portable `<title>__<shortId>.inkopad.svg`
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val fileName = buildPortableFileName(document.title, document.documentId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "image/svg+xml",
                fileName
            ) ?: return@withContext SyncthingWriteResult.Error("No se pudo crear el archivo en la carpeta Syncthing")

            context.contentResolver.openOutputStream(createdUri, "wt")?.use { out ->
                out.write(svgBytes)
                out.flush()
            }
            SyncthingWriteResult.Saved(
                documentUri = createdUri,
                fileName = fileName,
                contentHash = newHash,
                createdNewFile = true
            )
        } catch (e: Exception) {
            SyncthingWriteResult.Error(e.message ?: "Error al escribir en carpeta Syncthing")
        }
    }

    /**
     * Saves a simultaneous non-destructive copy with a fresh documentId so BOTH versions are preserved.
     */
    suspend fun saveSimultaneousCopy(
        treeUri: Uri,
        document: InkopadDocument,
        includeTemplateInVisualSvg: Boolean = true,
        density: Float = 2f
    ): SyncthingWriteResult = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val copyDoc = document.copy(
            documentId = UUID.randomUUID().toString(),
            title = "${document.title} (copia $stamp)",
            updatedAtMs = System.currentTimeMillis()
        )
        writeDocumentCheckingConflict(
            treeUri = treeUri,
            document = copyDoc,
            expectedBaseHash = null,
            knownDocumentUri = null,
            forceOverwrite = true,
            includeTemplateInVisualSvg = includeTemplateInVisualSvg,
            density = density
        )
    }

    suspend fun deleteDocument(docUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, docUri)
        }.getOrDefault(false)
    }

    private fun findExistingByDocumentId(
        treeUri: Uri,
        documentId: String,
        knownDocumentUri: Uri?
    ): Triple<Uri, String, ByteArray>? {
        // Fast path: check knownDocumentUri first
        if (knownDocumentUri != null) {
            val fast = runCatching {
                val bytes = context.contentResolver.openInputStream(knownDocumentUri)?.use { it.readBytes() }
                if (bytes != null) {
                    val decoded = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8))
                    if (decoded?.documentId == documentId) {
                        val name = queryName(knownDocumentUri) ?: buildPortableFileName(decoded.title, documentId)
                        Triple(knownDocumentUri, name, bytes)
                    } else null
                } else null
            }.getOrNull()
            if (fast != null) return fast
        }

        // Full path-independent lookup by persistent documentId across the Syncthing tree
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        return findByIdRecursive(treeUri, treeDocId, documentId, maxDepth = 3)
    }

    private fun findByIdRecursive(
        treeUri: Uri,
        parentDocId: String,
        targetDocId: String,
        maxDepth: Int
    ): Triple<Uri, String, ByteArray>? {
        if (maxDepth < 0) return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val subDirs = ArrayList<String>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".")) subDirs.add(docId)
                    } else if (isInkopadSourceFile(name) && !isSyncthingConflictFile(name)) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val bytes = runCatching {
                            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        }.getOrNull() ?: continue
                        val decoded = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8)) ?: continue
                        if (decoded.documentId == targetDocId) {
                            return Triple(uri, name, bytes)
                        }
                    }
                }
            }
        }
        if (maxDepth > 0) {
            for (sub in subDirs) {
                val found = findByIdRecursive(treeUri, sub, targetDocId, maxDepth - 1)
                if (found != null) return found
            }
        }
        return null
    }

    private fun scanRecursive(
        treeUri: Uri,
        parentDocId: String,
        maxDepth: Int,
        docs: MutableList<SyncedFileEntry>,
        conflicts: MutableList<SyncedConflictEntry>,
        onSkippedIncomplete: () -> Unit,
        onInvalidCorrupt: () -> Unit
    ) {
        if (maxDepth < 0) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val subDirs = ArrayList<String>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    val lastMod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".")) subDirs.add(docId)
                        continue
                    }

                    if (isIncompleteSyncthingTempFile(name)) {
                        onSkippedIncomplete()
                        continue
                    }

                    if (!isInkopadSourceFile(name)) continue

                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val bytes = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        onInvalidCorrupt()
                        continue
                    }
                    val decoded = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8))
                    if (decoded == null) {
                        onInvalidCorrupt()
                        continue
                    }

                    if (isSyncthingConflictFile(name)) {
                        conflicts.add(
                            SyncedConflictEntry(
                                fileName = name,
                                documentUri = uri,
                                documentId = decoded.documentId,
                                title = decoded.title,
                                strokeCount = decoded.totalStrokeCount,
                                lastModifiedMs = maxOf(lastMod, decoded.updatedAtMs)
                            )
                        )
                    } else {
                        docs.add(
                            SyncedFileEntry(
                                documentId = decoded.documentId,
                                title = decoded.title,
                                fileName = name,
                                documentUri = uri,
                                contentHash = VersionHistoryManager.sha256Hex(bytes),
                                strokeCount = decoded.totalStrokeCount,
                                pageCount = decoded.pages.size,
                                updatedAtMs = maxOf(lastMod, decoded.updatedAtMs)
                            )
                        )
                    }
                }
            }
        }
        if (maxDepth > 0) {
            for (sub in subDirs) {
                scanRecursive(treeUri, sub, maxDepth - 1, docs, conflicts, onSkippedIncomplete, onInvalidCorrupt)
            }
        }
    }

    private fun queryName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
    }

    companion object {
        /**
         * Detects temporary files still being downloaded/transferred by Syncthing so Inkopad never
         * attempts to parse an incomplete file.
         */
        fun isIncompleteSyncthingTempFile(fileName: String): Boolean {
            val lower = fileName.lowercase(Locale.ROOT)
            return lower.startsWith(".syncthing.") ||
                lower.startsWith("~syncthing~") ||
                lower.endsWith(".tmp")
        }

        /**
         * Detects Syncthing conflict files (`name.sync-conflict-YYYYMMDD-HHMMSS-DEVICE.inkopad.svg`).
         */
        fun isSyncthingConflictFile(fileName: String): Boolean {
            return fileName.lowercase(Locale.ROOT).contains(".sync-conflict-")
        }

        fun isInkopadSourceFile(fileName: String): Boolean {
            if (isIncompleteSyncthingTempFile(fileName)) return false
            return fileName.lowercase(Locale.ROOT).endsWith(".inkopad.svg")
        }

        fun buildPortableFileName(title: String, documentId: String): String {
            val safeTitle = title
                .replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
                .trim()
                .replace(Regex("\\s+"), "_")
                .take(36)
                .ifBlank { "Inkopad" }
            val shortId = documentId.replace("-", "").take(8).ifBlank { "doc" }
            return "${safeTitle}__${shortId}.inkopad.svg"
        }

        /**
         * Warns against pointing Syncthing directly at Joplin or UpNote private app directories.
         */
        fun isUnsafeNoteAppInternalUri(treeUriString: String): Boolean {
            val lower = treeUriString.lowercase(Locale.ROOT)
            return lower.contains("net.cozic.joplin") ||
                lower.contains("com.getupnote") ||
                lower.contains("android/data/")
        }
    }
}
