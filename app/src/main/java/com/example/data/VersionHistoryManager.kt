package com.example.data

import com.example.codec.InkopadDocument
import com.example.codec.SvgDocumentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class DocumentVersionEntry(
    val documentId: String,
    val fileName: String,
    val savedAtMs: Long,
    val strokeCount: Int,
    val sizeBytes: Long,
    val reason: String
)

/**
 * Local per-document backup & version history manager (`backups/<documentId>/`).
 * Pure File + Kotlin (zero Android dependencies — unit-testable on JVM & portable to Windows).
 *
 * Guarantees no edit or conflict resolution is ever destructive: prior states are snapshotted
 * atomically as open `.inkopad.svg` files and can be restored with 1 tap.
 */
class VersionHistoryManager(private val rootDir: File) {

    private val backupsRoot: File
        get() = File(rootDir, "backups").apply { mkdirs() }

    private fun docBackupDir(documentId: String): File {
        val safeId = documentId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(64).ifBlank { "doc" }
        return File(backupsRoot, safeId).apply { mkdirs() }
    }

    fun saveBackupVersionSync(
        document: InkopadDocument,
        reason: String = "guardado",
        maxVersionsPerDoc: Int = DEFAULT_MAX_VERSIONS,
        density: Float = 2f
    ): DocumentVersionEntry? {
        return runCatching {
            val dir = docBackupDir(document.documentId)
            val svgBytes = SvgDocumentCodec.encodeToSvg(
                document = document,
                includeTemplateInVisualSvg = true,
                density = density
            ).toByteArray(Charsets.UTF_8)
            val newHash = sha256Hex(svgBytes)

            // Avoid redundant duplicate snapshots if identical to the latest saved version
            val existing = dir.listFiles { f -> f.isFile && f.name.endsWith(".inkopad.svg") }
                ?.sortedByDescending { it.name }
                ?: emptyList()
            val latest = existing.firstOrNull()
            if (latest != null && sha256Hex(latest.readBytes()) == newHash) {
                return parseVersionEntry(document.documentId, latest)
            }

            val now = System.currentTimeMillis()
            val safeReason = reason.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(20).ifBlank { "guardado" }
            val fileName = "${now}_${safeReason}_${document.totalStrokeCount}t.inkopad.svg"
            val target = File(dir, fileName)
            DocumentStorageManager.writeBytesAtomic(target, svgBytes)

            // Prune oldest snapshots beyond maxVersionsPerDoc
            val updated = dir.listFiles { f -> f.isFile && f.name.endsWith(".inkopad.svg") }
                ?.sortedByDescending { it.name }
                ?: emptyList()
            if (updated.size > maxVersionsPerDoc) {
                updated.drop(maxVersionsPerDoc).forEach { old -> runCatching { old.delete() } }
            }

            DocumentVersionEntry(
                documentId = document.documentId,
                fileName = fileName,
                savedAtMs = now,
                strokeCount = document.totalStrokeCount,
                sizeBytes = target.length(),
                reason = safeReason
            )
        }.getOrNull()
    }

    suspend fun saveBackupVersion(
        document: InkopadDocument,
        reason: String = "guardado",
        maxVersionsPerDoc: Int = DEFAULT_MAX_VERSIONS,
        density: Float = 2f
    ): DocumentVersionEntry? = withContext(Dispatchers.IO) {
        saveBackupVersionSync(document, reason, maxVersionsPerDoc, density)
    }

    fun listVersionsSync(documentId: String): List<DocumentVersionEntry> {
        val dir = docBackupDir(documentId)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".inkopad.svg") }
            ?: return emptyList()
        return files
            .sortedByDescending { it.name }
            .map { parseVersionEntry(documentId, it) }
    }

    suspend fun listVersions(documentId: String): List<DocumentVersionEntry> = withContext(Dispatchers.IO) {
        listVersionsSync(documentId)
    }

    fun loadVersionSync(documentId: String, fileName: String): InkopadDocument? {
        val file = File(docBackupDir(documentId), fileName)
        if (!file.exists()) return null
        return runCatching {
            SvgDocumentCodec.decodeFromSvg(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    suspend fun loadVersion(documentId: String, fileName: String): InkopadDocument? = withContext(Dispatchers.IO) {
        loadVersionSync(documentId, fileName)
    }

    private fun parseVersionEntry(documentId: String, file: File): DocumentVersionEntry {
        // Format: <timestampMs>_<reason>_<strokes>t.inkopad.svg
        val base = file.name.removeSuffix(".inkopad.svg")
        val parts = base.split('_')
        val ts = parts.firstOrNull()?.toLongOrNull() ?: file.lastModified()
        val lastToken = parts.lastOrNull() ?: ""
        val strokeCount = if (lastToken.endsWith("t")) {
            lastToken.removeSuffix("t").toIntOrNull() ?: 0
        } else 0
        val reason = if (parts.size >= 3) {
            parts.subList(1, parts.size - 1).joinToString(" ")
        } else {
            "guardado"
        }
        return DocumentVersionEntry(
            documentId = documentId,
            fileName = file.name,
            savedAtMs = ts,
            strokeCount = strokeCount,
            sizeBytes = file.length(),
            reason = reason
        )
    }

    companion object {
        const val DEFAULT_MAX_VERSIONS = 15

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }
    }
}
