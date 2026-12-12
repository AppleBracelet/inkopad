package com.example.data

import com.example.codec.InkopadDocument
import com.example.codec.SimpleJson
import com.example.codec.SvgDocumentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

data class DraftRecoveryInfo(
    val document: InkopadDocument,
    val externalSourceUriString: String?,
    val externalFileName: String?,
    val isExternalEditSession: Boolean,
    val savedAtMs: Long
)

data class TrashedDrawing(
    val id: String,
    val title: String,
    val strokeCount: Int,
    val companionTarget: String,
    val templateName: String,
    val deletedAtMs: Long,
    val originalUpdatedAtMs: Long,
    val externalUriString: String? = null
)

data class RestoredDrawingResult(
    val entity: DrawingEntity,
    val document: InkopadDocument
)

/**
 * Local-first, atomic vector source storage manager.
 *
 * File layout under [rootDir] (defaults to `context.filesDir`):
 * - `sources/<documentId>.inkopad.svg` — Primary open vector authority (visual SVG + embedded JSON).
 * - `drafts/autosave_current.inkopad.svg` + `autosave_meta.json` — Non-blocking crash-recovery draft.
 * - `trash/<documentId>.inkopad.svg` + `<documentId>.trash.json` — Soft-deleted recoverable documents.
 *
 * Pure File + Kotlin implementation (zero Android Context coupling inside) so it can be unit tested
 * directly on JVM and shared in a future Windows desktop build.
 */
class DocumentStorageManager(private val rootDir: File) {

    private val sourcesDir: File
        get() = File(rootDir, "sources").apply { mkdirs() }

    private val draftsDir: File
        get() = File(rootDir, "drafts").apply { mkdirs() }

    private val trashDir: File
        get() = File(rootDir, "trash").apply { mkdirs() }

    private val sketchesDir: File
        get() = File(rootDir, "sketches").apply { mkdirs() }

    private val assetsDir: File
        get() = File(rootDir, "assets").apply { mkdirs() }

    /**
     * Materializes any portable Base64-embedded images inside a synced/imported [InkopadDocument]
     * into local `assets/` files if the original `localFilePath` does not exist on this device
     * (enabling multi-device Syncthing & Windows portability for imported gallery photos!).
     */
    fun materializeEmbeddedImagesSync(document: InkopadDocument): InkopadDocument {
        var changed = false
        val updatedPages = document.pages.map { page ->
            if (page.images.isEmpty()) return@map page
            val updatedImages = page.images.map { img ->
                val localFile = File(img.localFilePath)
                if (!localFile.exists() && !img.embeddedPngBase64.isNullOrBlank()) {
                    val outFile = File(assetsDir, "img_${img.id}.png")
                    val ok = runCatching {
                        val decoded = Base64.getDecoder().decode(img.embeddedPngBase64)
                        writeBytesAtomic(outFile, decoded)
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        changed = true
                        img.copy(localFilePath = outFile.absolutePath)
                    } else img
                } else img
            }
            page.copy(images = updatedImages)
        }
        return if (changed) document.copy(pages = updatedPages) else document
    }

    fun getSourceFile(documentId: String): File = File(sourcesDir, "$documentId.inkopad.svg")

    fun saveSourceDocumentSync(
        document: InkopadDocument,
        includeTemplateInVisualSvg: Boolean = true,
        density: Float = 2f
    ): File {
        val svg = SvgDocumentCodec.encodeToSvg(
            document = document,
            includeTemplateInVisualSvg = includeTemplateInVisualSvg,
            density = density
        )
        val target = getSourceFile(document.documentId)
        writeBytesAtomic(target, svg.toByteArray(Charsets.UTF_8))
        return target
    }

    suspend fun saveSourceDocument(
        document: InkopadDocument,
        includeTemplateInVisualSvg: Boolean = true,
        density: Float = 2f
    ): File = withContext(Dispatchers.IO) {
        saveSourceDocumentSync(document, includeTemplateInVisualSvg, density)
    }

    fun loadSourceDocumentSync(documentId: String): InkopadDocument? {
        val file = getSourceFile(documentId)
        if (!file.exists()) return null
        return runCatching {
            val decoded = SvgDocumentCodec.decodeFromSvg(file.readText(Charsets.UTF_8)) ?: return null
            materializeEmbeddedImagesSync(decoded)
        }.getOrNull()
    }

    suspend fun loadSourceDocument(documentId: String): InkopadDocument? = withContext(Dispatchers.IO) {
        loadSourceDocumentSync(documentId)
    }

    // --- Non-blocking Autosave & Crash Recovery ---

    fun saveDraftSync(
        document: InkopadDocument,
        externalSourceUriString: String?,
        externalFileName: String?,
        isExternalEditSession: Boolean,
        density: Float = 2f
    ) {
        val svg = SvgDocumentCodec.encodeToSvg(
            document = document,
            includeTemplateInVisualSvg = true,
            density = density
        )
        val draftSvg = File(draftsDir, DRAFT_SVG_NAME)
        writeBytesAtomic(draftSvg, svg.toByteArray(Charsets.UTF_8))

        val now = System.currentTimeMillis()
        val metaJson = buildString {
            append('{')
            append("\"savedAtMs\":").append(now).append(',')
            append("\"isExternalEditSession\":").append(isExternalEditSession).append(',')
            if (externalSourceUriString != null) {
                append("\"externalSourceUri\":\"").append(SimpleJson.escape(externalSourceUriString)).append("\",")
            }
            if (externalFileName != null) {
                append("\"externalFileName\":\"").append(SimpleJson.escape(externalFileName)).append("\",")
            }
            append("\"documentId\":\"").append(SimpleJson.escape(document.documentId)).append('"')
            append('}')
        }
        writeBytesAtomic(File(draftsDir, DRAFT_META_NAME), metaJson.toByteArray(Charsets.UTF_8))
    }

    suspend fun saveDraft(
        document: InkopadDocument,
        externalSourceUriString: String?,
        externalFileName: String?,
        isExternalEditSession: Boolean,
        density: Float = 2f
    ) = withContext(Dispatchers.IO) {
        saveDraftSync(document, externalSourceUriString, externalFileName, isExternalEditSession, density)
    }

    fun loadPendingDraftSync(): DraftRecoveryInfo? {
        val draftSvg = File(draftsDir, DRAFT_SVG_NAME)
        if (!draftSvg.exists()) return null
        val doc = runCatching {
            SvgDocumentCodec.decodeFromSvg(draftSvg.readText(Charsets.UTF_8))
        }.getOrNull() ?: return null

        // Ignore empty drafts that have no strokes and no imported images
        val hasContent = doc.pages.any { it.strokes.isNotEmpty() || it.images.isNotEmpty() }
        if (!hasContent) return null

        val metaFile = File(draftsDir, DRAFT_META_NAME)
        val metaMap = if (metaFile.exists()) {
            runCatching { SimpleJson.parseObject(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else null

        val savedAt = (metaMap?.get("savedAtMs") as? Number)?.toLong() ?: draftSvg.lastModified()
        val externalUri = metaMap?.get("externalSourceUri") as? String
        val externalName = metaMap?.get("externalFileName") as? String
        val isExternal = metaMap?.get("isExternalEditSession") as? Boolean ?: false

        return DraftRecoveryInfo(
            document = doc,
            externalSourceUriString = externalUri,
            externalFileName = externalName,
            isExternalEditSession = isExternal,
            savedAtMs = savedAt
        )
    }

    suspend fun loadPendingDraft(): DraftRecoveryInfo? = withContext(Dispatchers.IO) {
        loadPendingDraftSync()
    }

    fun clearDraftSync() {
        runCatching { File(draftsDir, DRAFT_SVG_NAME).delete() }
        runCatching { File(draftsDir, DRAFT_META_NAME).delete() }
    }

    suspend fun clearDraft() = withContext(Dispatchers.IO) {
        clearDraftSync()
    }

    // --- Soft-Delete Trash & 1-Tap Recovery ---

    fun moveToTrashSync(entity: DrawingEntity, fallbackDocument: InkopadDocument? = null): Boolean {
        return runCatching {
            val sourceFile = getSourceFile(entity.id)
            val trashSourceFile = File(trashDir, "${entity.id}.inkopad.svg")

            when {
                sourceFile.exists() -> {
                    writeBytesAtomic(trashSourceFile, sourceFile.readBytes())
                    sourceFile.delete()
                }
                fallbackDocument != null -> {
                    val svg = SvgDocumentCodec.encodeToSvg(fallbackDocument)
                    writeBytesAtomic(trashSourceFile, svg.toByteArray(Charsets.UTF_8))
                }
            }

            // Preserve PNG preview in trash too so legacy PNG-only drawings remain recoverable
            val pngFile = File(entity.filePath)
            if (pngFile.exists()) {
                val trashPng = File(trashDir, "${entity.id}.png")
                writeBytesAtomic(trashPng, pngFile.readBytes())
                pngFile.delete()
            }

            val deletedAt = System.currentTimeMillis()
            val metaJson = buildString {
                append('{')
                append("\"id\":\"").append(SimpleJson.escape(entity.id)).append("\",")
                append("\"title\":\"").append(SimpleJson.escape(entity.title)).append("\",")
                append("\"strokeCount\":").append(entity.strokeCount).append(',')
                append("\"companionTarget\":\"").append(SimpleJson.escape(entity.companionTarget)).append("\",")
                append("\"templateName\":\"").append(SimpleJson.escape(entity.templateName)).append("\",")
                append("\"deletedAtMs\":").append(deletedAt).append(',')
                append("\"originalUpdatedAtMs\":").append(entity.updatedAt)
                if (entity.externalUriString != null) {
                    append(",\"externalUriString\":\"").append(SimpleJson.escape(entity.externalUriString)).append('"')
                }
                append('}')
            }
            writeBytesAtomic(File(trashDir, "${entity.id}.trash.json"), metaJson.toByteArray(Charsets.UTF_8))
            true
        }.getOrDefault(false)
    }

    suspend fun moveToTrash(entity: DrawingEntity, fallbackDocument: InkopadDocument? = null): Boolean =
        withContext(Dispatchers.IO) { moveToTrashSync(entity, fallbackDocument) }

    fun listTrashedDocumentsSync(): List<TrashedDrawing> {
        val metaFiles = trashDir.listFiles { f -> f.isFile && f.name.endsWith(".trash.json") }
            ?: return emptyList()
        return metaFiles.mapNotNull { file ->
            val map = runCatching { SimpleJson.parseObject(file.readText(Charsets.UTF_8)) }.getOrNull()
                ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            TrashedDrawing(
                id = id,
                title = map["title"] as? String ?: "Sin título",
                strokeCount = (map["strokeCount"] as? Number)?.toInt() ?: 0,
                companionTarget = map["companionTarget"] as? String ?: "OBSIDIAN",
                templateName = map["templateName"] as? String ?: "LINED",
                deletedAtMs = (map["deletedAtMs"] as? Number)?.toLong() ?: file.lastModified(),
                originalUpdatedAtMs = (map["originalUpdatedAtMs"] as? Number)?.toLong() ?: file.lastModified(),
                externalUriString = map["externalUriString"] as? String
            )
        }.sortedByDescending { it.deletedAtMs }
    }

    suspend fun listTrashedDocuments(): List<TrashedDrawing> = withContext(Dispatchers.IO) {
        listTrashedDocumentsSync()
    }

    fun restoreFromTrashSync(trashId: String): RestoredDrawingResult? {
        val metaFile = File(trashDir, "$trashId.trash.json")
        if (!metaFile.exists()) return null
        val map = runCatching { SimpleJson.parseObject(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return null

        val trashSource = File(trashDir, "$trashId.inkopad.svg")
        val trashPng = File(trashDir, "$trashId.png")
        val restoredSource = getSourceFile(trashId)
        val restoredPng = File(sketchesDir, "$trashId.png")

        var doc: InkopadDocument? = null
        if (trashSource.exists()) {
            val bytes = trashSource.readBytes()
            doc = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8))
            writeBytesAtomic(restoredSource, bytes)
            trashSource.delete()
        }
        if (trashPng.exists()) {
            writeBytesAtomic(restoredPng, trashPng.readBytes())
            trashPng.delete()
        }
        metaFile.delete()

        val title = map["title"] as? String ?: doc?.title ?: "Sin título"
        val resolvedDoc = doc ?: InkopadDocument(documentId = trashId, title = title)
        val entity = DrawingEntity(
            id = trashId,
            title = title,
            filePath = restoredPng.absolutePath,
            baseImagePath = null,
            externalUriString = map["externalUriString"] as? String,
            companionTarget = map["companionTarget"] as? String ?: "OBSIDIAN",
            templateName = map["templateName"] as? String ?: resolvedDoc.activePage.template.name,
            strokeCount = resolvedDoc.totalStrokeCount.coerceAtLeast((map["strokeCount"] as? Number)?.toInt() ?: 0),
            updatedAt = System.currentTimeMillis()
        )
        return RestoredDrawingResult(entity = entity, document = resolvedDoc)
    }

    suspend fun restoreFromTrash(trashId: String): RestoredDrawingResult? = withContext(Dispatchers.IO) {
        restoreFromTrashSync(trashId)
    }

    fun permanentlyDeleteFromTrashSync(trashId: String) {
        runCatching { File(trashDir, "$trashId.inkopad.svg").delete() }
        runCatching { File(trashDir, "$trashId.png").delete() }
        runCatching { File(trashDir, "$trashId.trash.json").delete() }
    }

    suspend fun permanentlyDeleteFromTrash(trashId: String) = withContext(Dispatchers.IO) {
        permanentlyDeleteFromTrashSync(trashId)
    }

    companion object {
        private const val DRAFT_SVG_NAME = "autosave_current.inkopad.svg"
        private const val DRAFT_META_NAME = "autosave_meta.json"

        /**
         * Writes [bytes] safely via temporary file + fsync + atomic replace so an unexpected crash
         * or power loss mid-write can never truncate or corrupt the existing file.
         */
        fun writeBytesAtomic(targetFile: File, bytes: ByteArray) {
            targetFile.parentFile?.mkdirs()
            val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
            FileOutputStream(tmpFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmpFile.renameTo(targetFile)) {
                // Fallback on filesystems where renameTo fails over an existing file (e.g., Windows JVM)
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
            }
        }
    }
}
