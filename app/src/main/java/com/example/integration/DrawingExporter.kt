package com.example.integration

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.example.codec.DecodedInkPayload
import com.example.codec.InkopadDocument
import com.example.codec.PngVectorCodec
import com.example.codec.SvgDocumentCodec
import com.example.data.DocumentStorageManager
import com.example.model.CanvasLayer
import com.example.model.CompanionApp
import com.example.model.DocumentPage
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.TemplateSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class LoadedExternalImage(
    val payload: DecodedInkPayload?,
    val baseBitmap: Bitmap?,
    val sourceUri: Uri,
    val displayTitle: String,
    val originalFileName: String? = null
)

data class ExportOutcome(
    val localFile: File,
    val contentUri: Uri,
    val overwrittenExternalUri: Boolean,
    val overwrittenInObsidianVault: Boolean = false,
    val savedToObsidianVault: Boolean,
    val copiedToClipboard: Boolean,
    val obsidianWikiLink: String,
    val obsidianMarkdownEmbed: String = obsidianWikiLink,
    val editDeepLink: String = "",
    val fileName: String
)

private enum class SafWriteStatus {
    FAILED,
    CREATED,
    OVERWRITTEN
}

class DrawingExporter(private val context: Context) {

    val storageManager = DocumentStorageManager(context.filesDir)

    private val sketchesDir: File
        get() = File(context.filesDir, "sketches").apply { mkdirs() }

    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val assetsDir: File
        get() = File(context.filesDir, "assets").apply { mkdirs() }

    /**
     * Copies and downsamples an image picked from Gallery/Files into permanent local app storage
     * so it stays editable, movable, scalable, and exportable on the drawing page.
     */
    suspend fun importImageAsset(
        uri: Uri,
        targetCenterX: Float,
        targetCenterY: Float,
        maxDisplayWidth: Float,
        maxDisplayHeight: Float
    ): PageImage? = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return@withContext null

            var sampleSize = 1
            val maxDim = 1600
            while (srcW / sampleSize > maxDim || srcH / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                ?: return@withContext null

            val assetId = UUID.randomUUID().toString()
            val outFile = File(assetsDir, "img_$assetId.png")
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
            bitmap.recycle()

            val fitScale = minOf(maxDisplayWidth / bmpW, maxDisplayHeight / bmpH, 1f).coerceAtLeast(0.1f)
            val displayW = (bmpW * fitScale).coerceAtLeast(80f)
            val displayH = (bmpH * fitScale).coerceAtLeast(80f)
            PageImage(
                id = assetId,
                localFilePath = outFile.absolutePath,
                x = (targetCenterX - displayW * 0.5f).coerceAtLeast(0f),
                y = (targetCenterY - displayH * 0.5f).coerceAtLeast(0f),
                width = displayW,
                height = displayH
            )
        } catch (_: Exception) {
            null
        }
    }

    fun isAppInstalled(packageName: String?): Boolean {
        if (packageName == null) return false
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    suspend fun loadExternalUri(uri: Uri): LoadedExternalImage? = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val exactFileName = queryExactDisplayName(uri)

            // 1. Check for open Inkopad SVG+JSON vector source first
            if (SvgDocumentCodec.isInkopadSvg(bytes)) {
                val rawDoc = SvgDocumentCodec.decodeFromSvg(String(bytes, Charsets.UTF_8))
                if (rawDoc != null) {
                    val svgDoc = storageManager.materializeEmbeddedImagesSync(rawDoc)
                    val active = svgDoc.activePage
                    return@withContext LoadedExternalImage(
                        payload = DecodedInkPayload(
                            drawingId = svgDoc.documentId,
                            title = svgDoc.title,
                            template = active.template,
                            templateSpacing = active.templateSpacing,
                            strokes = active.strokes,
                            canvasWidth = svgDoc.canvasWidth,
                            canvasHeight = svgDoc.canvasHeight,
                            pages = svgDoc.pages
                        ),
                        baseBitmap = null,
                        sourceUri = uri,
                        displayTitle = svgDoc.title,
                        originalFileName = exactFileName
                    )
                }
            }

            // 2. Check for editable PNG with embedded zTXt vector metadata
            val decodedPayload = PngVectorCodec.extractPayload(bytes)
            val title = exactFileName?.substringBeforeLast('.')
                ?: decodedPayload?.title
                ?: "Dibujo_${SimpleDateFormat("HHmmss", Locale.getDefault()).format(Date())}"
            if (decodedPayload != null) {
                LoadedExternalImage(
                    payload = decodedPayload,
                    baseBitmap = null,
                    sourceUri = uri,
                    displayTitle = title,
                    originalFileName = exactFileName
                )
            } else {
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                LoadedExternalImage(
                    payload = null,
                    baseBitmap = bitmap,
                    sourceUri = uri,
                    displayTitle = title,
                    originalFileName = exactFileName
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveAndEmbed(
        drawingId: String,
        title: String,
        strokes: List<InkStroke>,
        pageImages: List<PageImage> = emptyList(),
        layers: List<CanvasLayer> = listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1")),
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        templateColorArgb: Long = DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB,
        templateOpacity: Float = 0.75f,
        pages: List<DocumentPage> = emptyList(),
        includeTemplateInExport: Boolean,
        highContrast: Boolean,
        canvasWidth: Float,
        canvasHeight: Float,
        density: Float,
        baseBitmap: Bitmap?,
        externalTargetUri: Uri?,
        externalFileName: String? = null,
        obsidianVaultTreeUri: Uri?,
        createInVaultIfMissing: Boolean = true,
        copyToClipboard: Boolean,
        copyMarkdownBlockToClipboard: Boolean = false
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val exportW = canvasWidth.toInt().coerceIn(720, 2400)
        val exportH = canvasHeight.toInt().coerceIn(720, 3200)

        val bitmap = renderDrawingBitmap(
            width = exportW,
            height = exportH,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            density = density,
            strokes = strokes,
            pageImages = pageImages,
            layers = layers,
            template = template,
            templateSpacing = templateSpacing,
            templateColorArgb = templateColorArgb,
            templateOpacity = templateOpacity,
            includeTemplate = includeTemplateInExport,
            highContrast = highContrast,
            baseBitmap = baseBitmap
        )

        val jsonPayload = PngVectorCodec.serializePayload(
            drawingId = drawingId,
            title = title,
            template = template,
            templateSpacing = templateSpacing,
            strokes = strokes,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            pages = pages
        )
        val pngBytes = PngVectorCodec.encodePngWithMetadata(bitmap, jsonPayload)

        val safeTitle = title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(36)
            .ifBlank { "Inkopad" }
        val fileName = externalFileName?.takeIf { it.isNotBlank() } ?: "${safeTitle}.png"

        // 0. Persist open SVG+JSON vector source FIRST as the primary authority (atomic write)
        val resolvedPages = pages.ifEmpty {
            listOf(
                DocumentPage(
                    strokes = strokes,
                    images = pageImages,
                    template = template,
                    templateSpacing = templateSpacing,
                    templateColorArgb = templateColorArgb,
                    templateOpacity = templateOpacity,
                    pageWidthPx = canvasWidth,
                    pageHeightPx = canvasHeight
                )
            )
        }
        storageManager.saveSourceDocumentSync(
            document = InkopadDocument(
                documentId = drawingId,
                title = title,
                updatedAtMs = System.currentTimeMillis(),
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                pages = resolvedPages
            ),
            includeTemplateInVisualSvg = includeTemplateInExport,
            density = density
        )

        val localFile = File(sketchesDir, "$drawingId.png")
        DocumentStorageManager.writeBytesAtomic(localFile, pngBytes)

        val exportCacheFile = File(exportsDir, "${safeTitle}.png")
        DocumentStorageManager.writeBytesAtomic(exportCacheFile, pngBytes)

        val authority = "${context.packageName}.fileprovider"
        val shareUri = FileProvider.getUriForFile(context, authority, exportCacheFile)

        // 1. Overwrite external URI directly if writable (e.g. opened via SAF or writable FileProvider)
        var overwrittenExternal = false
        if (externalTargetUri != null) {
            overwrittenExternal = runCatching {
                context.contentResolver.openOutputStream(externalTargetUri, "wt")?.use { out ->
                    out.write(pngBytes)
                    out.flush()
                    true
                } ?: false
            }.getOrDefault(false)
        }

        // 2. Overwrite existing file in linked Obsidian Vault SAF folder (or create if new drawing)
        var overwrittenInVault = false
        var savedToVault = false
        if (!overwrittenExternal && obsidianVaultTreeUri != null) {
            val safStatus = writeOrOverwriteInSafTree(
                treeUri = obsidianVaultTreeUri,
                primaryFileName = fileName,
                fallbackFileName = "${safeTitle}.png",
                bytes = pngBytes,
                createIfMissing = createInVaultIfMissing
            )
            overwrittenInVault = safStatus == SafWriteStatus.OVERWRITTEN
            savedToVault = safStatus == SafWriteStatus.CREATED || safStatus == SafWriteStatus.OVERWRITTEN
        }

        val editDeepLink = ObsidianIntegrationHelper.buildEditDeepLink(drawingId, fileName)
        val markdownBlock = ObsidianIntegrationHelper.buildObsidianMarkdownBlock(
            fileName = fileName,
            documentId = drawingId,
            includeEditLink = true
        )

        // 3. Copy Markdown embed block (for linked Obsidian Vault) or image URI to Clipboard
        var copied = false
        if (copyToClipboard) {
            copied = withContext(Dispatchers.Main) {
                runCatching {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = if (copyMarkdownBlockToClipboard && savedToVault) {
                        ClipData.newPlainText(fileName, markdownBlock)
                    } else {
                        ClipData.newUri(context.contentResolver, fileName, shareUri)
                    }
                    clipboard.setPrimaryClip(clip)
                    true
                }.getOrDefault(false)
            }
        }

        ExportOutcome(
            localFile = localFile,
            contentUri = shareUri,
            overwrittenExternalUri = overwrittenExternal,
            overwrittenInObsidianVault = overwrittenInVault,
            savedToObsidianVault = savedToVault,
            copiedToClipboard = copied,
            obsidianWikiLink = "![[$fileName]]",
            obsidianMarkdownEmbed = markdownBlock,
            editDeepLink = editDeepLink,
            fileName = fileName
        )
    }

    fun saveBaseBitmap(drawingId: String, bitmap: Bitmap): String {
        val baseFile = File(sketchesDir, "${drawingId}_base.png")
        FileOutputStream(baseFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return baseFile.absolutePath
    }

    fun buildShareIntent(contentUri: Uri, targetApp: CompanionApp, title: String): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val pkg = targetApp.packageName
            if (pkg != null && isAppInstalled(pkg)) {
                setPackage(pkg)
            }
        }
        return if (sendIntent.`package` != null) {
            sendIntent
        } else {
            Intent.createChooser(sendIntent, "Incrustar dibujo en nota")
        }
    }

    fun buildObsidianInsertIntent(noteTitle: String, markdownBlock: String): Intent {
        val uriStr = ObsidianIntegrationHelper.buildObsidianNewNoteUri(noteTitle, markdownBlock)
        return Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun exportEditableSvgShareIntent(
        document: InkopadDocument,
        includeTemplate: Boolean,
        density: Float
    ): Intent = withContext(Dispatchers.IO) {
        val safeTitle = document.title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(36)
            .ifBlank { "Inkopad" }
        val svgFile = File(exportsDir, "${safeTitle}.inkopad.svg")
        val svgText = SvgDocumentCodec.encodeToSvg(
            document = document,
            includeTemplateInVisualSvg = includeTemplate,
            density = density,
            embedLocalImages = true
        )
        DocumentStorageManager.writeBytesAtomic(svgFile, svgText.toByteArray(Charsets.UTF_8))
        val authority = "${context.packageName}.fileprovider"
        val shareUri = FileProvider.getUriForFile(context, authority, svgFile)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/svg+xml"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, "${document.title} (SVG editable Inkopad)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(sendIntent, "Exportar documento vectorial (.inkopad.svg)")
    }

    fun buildLaunchObsidianIntent(): Intent? {
        val pkg = CompanionApp.OBSIDIAN.packageName ?: return null
        return context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
    }

    /**
     * Saves the editable PNG directly into a user-selected local SAF folder (or Android's
     * public Pictures/Inkopad folder via MediaStore when no custom folder is linked yet).
     * Returns a human-readable destination summary or null on failure.
     */
    suspend fun saveToLocalFolder(
        drawingId: String,
        title: String,
        strokes: List<InkStroke>,
        pageImages: List<PageImage>,
        layers: List<CanvasLayer>,
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        templateColorArgb: Long,
        templateOpacity: Float,
        pages: List<DocumentPage>,
        includeTemplateInExport: Boolean,
        highContrast: Boolean,
        canvasWidth: Float,
        canvasHeight: Float,
        density: Float,
        baseBitmap: Bitmap?,
        localFolderTreeUri: Uri?
    ): Pair<File, String>? = withContext(Dispatchers.IO) {
        try {
            val exportW = canvasWidth.toInt().coerceIn(720, 2400)
            val exportH = canvasHeight.toInt().coerceIn(720, 3200)
            val bitmap = renderDrawingBitmap(
                width = exportW,
                height = exportH,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                density = density,
                strokes = strokes,
                pageImages = pageImages,
                layers = layers,
                template = template,
                templateSpacing = templateSpacing,
                templateColorArgb = templateColorArgb,
                templateOpacity = templateOpacity,
                includeTemplate = includeTemplateInExport,
                highContrast = highContrast,
                baseBitmap = baseBitmap
            )
            val jsonPayload = PngVectorCodec.serializePayload(
                drawingId = drawingId,
                title = title,
                template = template,
                templateSpacing = templateSpacing,
                strokes = strokes,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                pages = pages
            )
            val pngBytes = PngVectorCodec.encodePngWithMetadata(bitmap, jsonPayload)
            bitmap.recycle()

            val safeTitle = title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(36).ifBlank { "Inkopad" }
            val fileName = "${safeTitle}.png"

            val resolvedPages = pages.ifEmpty {
                listOf(
                    DocumentPage(
                        strokes = strokes,
                        images = pageImages,
                        layers = layers,
                        template = template,
                        templateSpacing = templateSpacing,
                        templateColorArgb = templateColorArgb,
                        templateOpacity = templateOpacity,
                        pageWidthPx = canvasWidth,
                        pageHeightPx = canvasHeight
                    )
                )
            }
            storageManager.saveSourceDocumentSync(
                document = InkopadDocument(
                    documentId = drawingId,
                    title = title,
                    updatedAtMs = System.currentTimeMillis(),
                    canvasWidth = canvasWidth,
                    canvasHeight = canvasHeight,
                    pages = resolvedPages
                ),
                includeTemplateInVisualSvg = includeTemplateInExport,
                density = density
            )
            val localFile = File(sketchesDir, "$drawingId.png")
            DocumentStorageManager.writeBytesAtomic(localFile, pngBytes)

            if (localFolderTreeUri != null) {
                val status = writeOrOverwriteInSafTree(
                    treeUri = localFolderTreeUri,
                    primaryFileName = fileName,
                    fallbackFileName = fileName,
                    bytes = pngBytes,
                    createIfMissing = true
                )
                if (status != SafWriteStatus.FAILED) {
                    return@withContext localFile to "Carpeta local/$fileName"
                }
            }

            // Fallback: save to public Pictures/Inkopad via MediaStore (API 29+) or app external Pictures/Inkopad
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Inkopad")
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    val written = runCatching {
                        resolver.openOutputStream(uri)?.use { out ->
                            out.write(pngBytes)
                            out.flush()
                            true
                        } ?: false
                    }.getOrDefault(false)
                    if (written) {
                        val doneValues = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                        }
                        runCatching { resolver.update(uri, doneValues, null, null) }
                        return@withContext localFile to "Pictures/Inkopad/$fileName"
                    }
                }
            }

            val fallbackDir = File(
                context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: context.filesDir,
                "Inkopad"
            ).apply { mkdirs() }
            val outFile = File(fallbackDir, fileName)
            DocumentStorageManager.writeBytesAtomic(outFile, pngBytes)
            localFile to outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    suspend fun findAndLoadFromObsidianVault(treeUri: Uri, fileName: String): LoadedExternalImage? =
        withContext(Dispatchers.IO) {
            runCatching {
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val foundUri = findExistingDocumentInSafTree(
                    treeUri = treeUri,
                    parentDocId = treeDocId,
                    targetNames = setOf(fileName.lowercase(Locale.ROOT)),
                    maxDepth = 4
                ) ?: return@withContext null
                loadExternalUri(foundUri)
            }.getOrNull()
        }

    /**
     * Searches the linked SAF folder (and subfolders up to depth 4, skipping `.obsidian`/`.trash`/`.git`)
     * for an existing file matching [primaryFileName] or [fallbackFileName] and overwrites it IN PLACE
     * without creating duplicates. Only creates a new file if none exists and [createIfMissing] is true.
     */
    private fun writeOrOverwriteInSafTree(
        treeUri: Uri,
        primaryFileName: String,
        fallbackFileName: String,
        bytes: ByteArray,
        createIfMissing: Boolean
    ): SafWriteStatus {
        return try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val existingUri = findExistingDocumentInSafTree(
                treeUri = treeUri,
                parentDocId = treeDocId,
                targetNames = setOf(primaryFileName.lowercase(Locale.ROOT), fallbackFileName.lowercase(Locale.ROOT)),
                maxDepth = 4
            )
            if (existingUri != null) {
                val written = context.contentResolver.openOutputStream(existingUri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                    true
                } ?: false
                if (written) return SafWriteStatus.OVERWRITTEN
            }

            if (!createIfMissing) return SafWriteStatus.FAILED

            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "image/png",
                primaryFileName
            ) ?: return SafWriteStatus.FAILED
            context.contentResolver.openOutputStream(createdUri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            }
            SafWriteStatus.CREATED
        } catch (_: Exception) {
            SafWriteStatus.FAILED
        }
    }

    private fun findExistingDocumentInSafTree(
        treeUri: Uri,
        parentDocId: String,
        targetNames: Set<String>,
        maxDepth: Int
    ): Uri? {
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
                    } else if (name.lowercase(Locale.ROOT) in targetNames) {
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
            }
        }
        if (maxDepth > 0) {
            for (subDirId in subDirs) {
                val found = findExistingDocumentInSafTree(treeUri, subDirId, targetNames, maxDepth - 1)
                if (found != null) return found
            }
        }
        return null
    }

    private fun queryExactDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }
                } else null
            }
        }.getOrNull()
    }

    fun renderDrawingBitmap(
        width: Int,
        height: Int,
        canvasWidth: Float,
        canvasHeight: Float,
        density: Float,
        strokes: List<InkStroke>,
        pageImages: List<PageImage> = emptyList(),
        layers: List<CanvasLayer> = listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1")),
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        templateColorArgb: Long = DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB,
        templateOpacity: Float = 0.75f,
        includeTemplate: Boolean,
        highContrast: Boolean,
        baseBitmap: Bitmap?
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val scaleX = if (canvasWidth > 0f) width / canvasWidth else 1f
        val scaleY = if (canvasHeight > 0f) height / canvasHeight else 1f
        val scale = minOf(scaleX, scaleY)

        if (baseBitmap != null) {
            val destRect = android.graphics.Rect(0, 0, width, height)
            canvas.drawBitmap(baseBitmap, null, destRect, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        val renderer = com.example.ui.canvas.InkStrokeRenderer()
        if (includeTemplate && template != PaperTemplate.BLANK) {
            renderer.drawTemplate(
                canvas = canvas,
                width = width.toFloat(),
                height = height.toFloat(),
                template = template,
                spacing = templateSpacing,
                density = density,
                scale = scale,
                highContrast = highContrast,
                templateColorArgb = templateColorArgb,
                templateOpacity = templateOpacity
            )
        }

        // Render visible layers strictly in bottom -> top order
        val resolvedLayers = layers.ifEmpty {
            listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1"))
        }
        val defaultLayerId = resolvedLayers.first().id
        val validIds = resolvedLayers.map { it.id }.toSet()
        val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG)

        for (layer in resolvedLayers) {
            if (!layer.visible) continue
            for (img in pageImages) {
                val imgLayer = if (img.layerId != null && img.layerId in validIds) img.layerId else defaultLayerId
                if (imgLayer != layer.id) continue
                val file = File(img.localFilePath)
                if (!file.exists()) continue
                val imgBmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: continue
                val destRect = android.graphics.RectF(
                    img.x * scale,
                    img.y * scale,
                    (img.x + img.width) * scale,
                    (img.y + img.height) * scale
                )
                canvas.drawBitmap(imgBmp, null, destRect, imgPaint)
                imgBmp.recycle()
            }
            for (stroke in strokes) {
                if (!stroke.isHighlighter) continue
                val sLayer = if (stroke.layerId != null && stroke.layerId in validIds) stroke.layerId else defaultLayerId
                if (sLayer != layer.id) continue
                renderer.drawStroke(canvas = canvas, stroke = stroke, density = density, scale = scale)
            }
            for (stroke in strokes) {
                if (stroke.isHighlighter) continue
                val sLayer = if (stroke.layerId != null && stroke.layerId in validIds) stroke.layerId else defaultLayerId
                if (sLayer != layer.id) continue
                renderer.drawStroke(canvas = canvas, stroke = stroke, density = density, scale = scale)
            }
        }

        return bitmap
    }
}
