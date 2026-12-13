package com.example.integration

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.codec.InkopadDocument
import com.example.codec.PngVectorCodec
import com.example.codec.SvgDocumentCodec
import com.example.data.DocumentStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Isolated, zero-dependency Android loopback bridge for Joplin Mobile <-> Inkopad.
 *
 * - Does NOT touch the handwriting engine, brushes, or Bigme B7 Pro rendering backend.
 * - Binds strictly to 127.0.0.1 (loopback only, 100% offline).
 * - Reuses inkopad's existing FileProvider (`${applicationId}.fileprovider` -> `cacheDir/exports/`),
 *   `SvgDocumentCodec`, and `PngVectorCodec`.
 * - Stages exported files in `cacheDir/exports/joplin_bridge/` (strictly outside Syncthing folders)
 *   and deletes them immediately upon receiving `POST /api/v1/sessions/{id}/ack` from Joplin.
 */
data class JoplinBridgeSession(
    val sessionId: String,
    val token: String,
    val action: String,         // "create" | "edit"
    val noteId: String,
    val docId: String,
    val resourceId: String?,
    val preferredFormat: String, // "svg" | "png"
    val bridgePort: Int,
    val callbackUrl: String
)

data class JoplinIncomingSource(
    val session: JoplinBridgeSession,
    val mime: String,
    val svgText: String?,
    val pngBytes: ByteArray?
)

class JoplinLoopbackBridge(
    private val context: Context,
    private val onSourceReceived: (JoplinIncomingSource) -> Unit
) {
    companion object {
        const val JOPLIN_PACKAGE = "net.cozic.joplin"
        const val DEFAULT_PORT = 27182
        private const val SHUTDOWN_GRACE_MS = 60_000L

        /**
         * Parses both:
         * - `http://inkopad.local/joplin?source=joplin&action=...&sessionId=...&token=...`
         * - `inkopad://edit?source=joplin&action=...&sessionId=...&token=...`
         */
        fun parseIncomingIntent(intent: Intent?): JoplinBridgeSession? {
            val uri = intent?.data ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val isJoplinHttp = scheme == "http" && host == "inkopad.local" && (uri.path?.startsWith("/joplin") == true)
            val isJoplinCustom = scheme == "inkopad" && host == "edit" && uri.getQueryParameter("source") == "joplin"
            if (!isJoplinHttp && !isJoplinCustom) return null

            val sessionId = uri.getQueryParameter("sessionId")?.takeIf { it.isNotBlank() } ?: return null
            val token = uri.getQueryParameter("token")?.takeIf { it.isNotBlank() } ?: return null
            val noteId = uri.getQueryParameter("noteId")?.takeIf { it.isNotBlank() } ?: return null
            val action = uri.getQueryParameter("action")?.takeIf { it == "edit" || it == "create" } ?: "create"
            val docId = uri.getQueryParameter("id")?.takeIf { it.isNotBlank() } ?: "doc_${sessionId.takeLast(8)}"
            val resourceId = uri.getQueryParameter("resourceId")?.takeIf { it.isNotBlank() }
            val format = uri.getQueryParameter("format")?.lowercase()?.takeIf { it == "png" || it == "svg" } ?: "svg"
            val port = uri.getQueryParameter("bridgePort")?.toIntOrNull()?.coerceIn(1024, 65535) ?: DEFAULT_PORT
            val callback = uri.getQueryParameter("callback")?.takeIf { it.isNotBlank() }
                ?: "joplin://x-callback-url/openNote?id=$noteId"

            return JoplinBridgeSession(
                sessionId = sessionId,
                token = token,
                action = action,
                noteId = noteId,
                docId = docId,
                resourceId = resourceId,
                preferredFormat = format,
                bridgePort = port,
                callbackUrl = callback
            )
        }
    }

    private data class SessionRuntime(
        val session: JoplinBridgeSession,
        @Volatile var status: String, // awaiting_source | editing | saved | cancelled
        @Volatile var resultJson: String? = null,
        @Volatile var stagedFile: File? = null,
        @Volatile var stagedUri: Uri? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = ConcurrentHashMap<String, SessionRuntime>()

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var acceptJob: Job? = null
    @Volatile
    private var shutdownJob: Job? = null
    @Volatile
    private var boundPort: Int = -1

    @Volatile
    var activeSession: JoplinBridgeSession? = null
        private set

    @Volatile
    var lastBindError: String? = null
        private set

    val isListening: Boolean
        get() = serverSocket?.let { !it.isClosed && it.isBound } == true

    fun startSession(session: JoplinBridgeSession, onServerReady: ((Boolean, String?) -> Unit)? = null) {
        shutdownJob?.cancel()
        activeSession = session
        val initialStatus = if (session.action == "edit") "awaiting_source" else "editing"
        sessions[session.sessionId] = SessionRuntime(session = session, status = initialStatus)
        // Always bind ServerSocket + prune stale temp files (>10 min) on Dispatchers.IO
        scope.launch {
            pruneExpiredStagingDirs()
            val ok = ensureServerRunning(session.bridgePort)
            onServerReady?.invoke(ok, lastBindError)
        }
    }

    private fun pruneExpiredStagingDirs(maxAgeMs: Long = 10 * 60 * 1000L) {
        runCatching {
            val root = File(context.cacheDir, "exports/joplin_bridge")
            val cutoff = System.currentTimeMillis() - maxAgeMs
            root.listFiles()?.forEach { child ->
                if (child.isDirectory && child.lastModified() < cutoff) {
                    child.deleteRecursively()
                }
            }
        }
    }

    fun cancelActiveSession() {
        val current = activeSession ?: return
        sessions[current.sessionId]?.status = "cancelled"
        activeSession = null
        scheduleGracefulShutdown()
    }

    /**
     * Exports the current InkopadDocument into an ephemeral staging file inside
     * `cacheDir/exports/joplin_bridge/` (reusing inkopad's existing FileProvider `shared_exports`),
     * grants temporary read URI permission to `net.cozic.joplin`, marks the session `saved`,
     * and returns an Intent to jump straight back to the originating Joplin note.
     */
    fun publishDocumentResult(
        document: InkopadDocument,
        includeTemplate: Boolean,
        density: Float,
        pngBytesOverride: ByteArray? = null
    ): Intent? {
        val session = activeSession ?: return null
        val runtime = sessions[session.sessionId] ?: return null

        val bridgeDir = File(context.cacheDir, "exports/joplin_bridge/${session.sessionId}").apply { mkdirs() }
        val usePng = session.preferredFormat == "png" && pngBytesOverride != null
        val fileName = if (usePng) "inkopad-${session.docId}.png" else "inkopad-${session.docId}.svg"
        val mime = if (usePng) "image/png" else "image/svg+xml"
        val outFile = File(bridgeDir, fileName)

        val payloadBytes: ByteArray = if (usePng) {
            pngBytesOverride!!
        } else {
            SvgDocumentCodec.encodeToSvg(
                document = document.copy(documentId = session.docId),
                includeTemplateInVisualSvg = includeTemplate,
                density = density,
                embedLocalImages = true
            ).toByteArray(Charsets.UTF_8)
        }

        val svgTextForCache = if (!usePng) String(payloadBytes, Charsets.UTF_8) else null
        if (svgTextForCache != null) {
            saveLocalEditableCopy(session.docId, payloadBytes)
        }
        DocumentStorageManager.writeBytesAtomic(outFile, payloadBytes)

        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, outFile)

        // Grant read-only permission exclusively to Joplin Android so FsDriverRN.copy can read content://
        runCatching {
            context.grantUriPermission(
                JOPLIN_PACKAGE,
                contentUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val sha256 = sha256Hex(payloadBytes)
        val resultObj = JSONObject().apply {
            put("__inkopadBridgeResult", 1)
            put("sessionId", session.sessionId)
            put("token", session.token)
            put("docId", session.docId)
            put("title", fileName)
            put("mime", mime)
            put("exportUri", contentUri.toString())
            put("fallbackPath", outFile.absolutePath)
            put("sha256", sha256)
            put("sizeBytes", payloadBytes.size)
        }
        val resultJsonString = resultObj.toString()

        runtime.stagedFile = outFile
        runtime.stagedUri = contentUri
        runtime.resultJson = resultJsonString
        runtime.status = "saved"

        // Zero-socket Clipboard handoff: works 100% offline on Android 14 / Bigme B7 Pro even when
        // Joplin's sandboxed WebView or background freezer blocks fetch('http://127.0.0.1:27182').
        writeClipboardTextOnMain(resultJsonString)

        // Ensure the loopback server is still listening right before returning to Joplin (secondary channel)
        ensureServerRunning(session.bridgePort)
        // Keep loopback server alive briefly while Joplin resumes and calls /result + /ack
        scheduleGracefulShutdown()

        return Intent(Intent.ACTION_VIEW, Uri.parse(session.callbackUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    /**
     * Zero-socket Clipboard source receiver for `action == "edit"`:
     * Called when Inkopad's Activity has window focus (required on Android 10+ to read clipboard).
     * If Joplin placed a matching `__inkopadBridgeSource` JSON packet in the clipboard, loads it
     * immediately and clears the clipboard.
     */
    fun tryConsumeClipboardSource(): Boolean {
        val session = activeSession ?: return false
        if (session.action != "edit") return false
        val runtime = sessions[session.sessionId] ?: return false
        if (runtime.status != "awaiting_source") return false

        val text = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()?.trim() ?: return false

        if (!text.startsWith("{") || !text.contains("__inkopadBridgeSource")) return false
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return false
        if (json.optInt("__inkopadBridgeSource", 0) != 1) return false
        if (json.optString("sessionId") != session.sessionId) return false
        if (json.optString("token") != session.token) return false

        val mime = json.optString("mime", "image/svg+xml")
        val svgData = json.optString("svgData", "").takeIf { it.isNotBlank() }
        val b64 = json.optString("binaryBase64", "").takeIf { it.isNotBlank() }
        val pngBytes = b64?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }
        if (svgData == null && pngBytes == null) return false

        runtime.status = "editing"
        writeClipboardTextOnMain("")
        onSourceReceived(
            JoplinIncomingSource(
                session = session,
                mime = mime,
                svgText = svgData,
                pngBytes = pngBytes
            )
        )
        return true
    }

    /**
     * Persists a private local editable copy of Joplin-originated documents inside
     * `filesDir/joplin_docs/<docId>.inkopad.svg` (strictly outside Syncthing folders) so that
     * when Joplin Mobile cannot export raw bytes via `GET /resources/:id/file`
     * ("Unsupported encoding: buffer"), Inkopad can immediately reopen every stroke losslessly.
     */
    private fun saveLocalEditableCopy(docId: String, svgBytes: ByteArray) {
        runCatching {
            val safeId = docId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            val file = File(File(context.filesDir, "joplin_docs").apply { mkdirs() }, "$safeId.inkopad.svg")
            DocumentStorageManager.writeBytesAtomic(file, svgBytes)
        }
    }

    /**
     * Loads the local editable copy for `docId` (when Joplin Mobile's `GET /resources/:id/file`
     * could not transmit the bytes over the bridge).
     */
    fun tryLoadLocalEditableCopy(session: JoplinBridgeSession): Boolean {
        val runtime = sessions[session.sessionId] ?: return false
        if (runtime.status != "awaiting_source") return false
        val safeId = session.docId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val persistentFile = File(File(context.filesDir, "joplin_docs"), "$safeId.inkopad.svg")
        val file = if (persistentFile.exists()) {
            persistentFile
        } else {
            // Fallback: recover recent staging export from cacheDir for drawings created prior to joplin_docs
            File(context.cacheDir, "exports/joplin_bridge")
                .listFiles()
                ?.mapNotNull { dir ->
                    File(dir, "inkopad-${session.docId}.svg").takeIf { it.exists() }
                }
                ?.maxByOrNull { it.lastModified() }
                ?: return false
        }
        val svgText = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return false
        runtime.status = "editing"
        onSourceReceived(
            JoplinIncomingSource(
                session = session,
                mime = "image/svg+xml",
                svgText = svgText,
                pngBytes = null
            )
        )
        return true
    }

    private fun writeClipboardTextOnMain(text: String) {
        val action = Runnable {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("inkopad_bridge", text))
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            Handler(Looper.getMainLooper()).post(action)
        }
    }

    fun stopNow() {
        shutdownJob?.cancel()
        acceptJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = -1
    }

    private fun scheduleGracefulShutdown() {
        shutdownJob?.cancel()
        shutdownJob = scope.launch {
            delay(SHUTDOWN_GRACE_MS)
            if (sessions.isEmpty() || sessions.values.all { it.status == "saved" || it.status == "cancelled" }) {
                stopNow()
            }
        }
    }

    @Synchronized
    private fun ensureServerRunning(port: Int): Boolean {
        if (serverSocket != null && boundPort == port && serverSocket?.isClosed == false && serverSocket?.isBound == true) {
            lastBindError = null
            return true
        }
        stopNow()
        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 16)
            }
        } catch (e: Exception) {
            lastBindError = "${e.javaClass.simpleName}: ${e.message ?: "bind failed"}"
            return false
        }
        lastBindError = null
        serverSocket = socket
        boundPort = port

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    continue
                }
                launch { handleClient(client) }
            }
        }
        return true
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val output = s.getOutputStream()

            val headerBytes = readUntilHeaderEnd(input) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull()?.split(" ") ?: return
            if (requestLine.size < 2) return

            val method = requestLine[0].uppercase()
            val rawPath = requestLine[1].substringBefore("?")
            val headers = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeResponse(output, 204, "")
                return
            }

            if (method == "GET" && rawPath == "/health") {
                val body = JSONObject()
                    .put("ok", true)
                    .put("app", "inkopad")
                    .put("port", boundPort)
                    .toString()
                writeResponse(output, 200, body)
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 12 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
            val bodyText = if (bodyBytes.isNotEmpty()) String(bodyBytes, Charsets.UTF_8) else ""

            val regex = Regex("^/api/v1/sessions/([^/]+)/(status|source|result|ack)$")
            val match = regex.matchEntire(rawPath)
            if (match == null) {
                writeResponse(output, 404, """{"error":"not_found"}""")
                return
            }

            val sid = URLDecoder.decode(match.groupValues[1], "UTF-8")
            val op = match.groupValues[2]
            val runtime = sessions[sid]
            if (runtime == null) {
                writeResponse(output, 404, """{"error":"unknown_session"}""")
                return
            }

            val authHeader = headers["authorization"]
            if (authHeader != "Bearer ${runtime.session.token}") {
                writeResponse(output, 401, """{"error":"unauthorized"}""")
                return
            }

            when {
                method == "GET" && op == "status" -> {
                    val resp = JSONObject()
                        .put("sessionId", sid)
                        .put("action", runtime.session.action)
                        .put("status", runtime.status)
                        .put("docId", runtime.session.docId)
                        .toString()
                    writeResponse(output, 200, resp)
                }

                method == "POST" && op == "source" -> {
                    val json = JSONObject(bodyText)
                    val mime = json.optString("mime", "image/svg+xml")
                    val svgData = json.optString("svgData", "").takeIf { it.isNotBlank() }
                    val b64 = json.optString("binaryBase64", "").takeIf { it.isNotBlank() }
                    val pngBytes = b64?.let { Base64.decode(it, Base64.DEFAULT) }
                    runtime.status = "editing"
                    onSourceReceived(
                        JoplinIncomingSource(
                            session = runtime.session,
                            mime = mime,
                            svgText = svgData,
                            pngBytes = pngBytes
                        )
                    )
                    writeResponse(output, 200, """{"ok":true,"status":"editing"}""")
                }

                method == "GET" && op == "result" -> {
                    val resJson = runtime.resultJson
                    if (runtime.status != "saved" || resJson == null) {
                        writeResponse(output, 409, """{"error":"not_saved_yet"}""")
                    } else {
                        writeResponse(output, 200, resJson)
                    }
                }

                method == "POST" && op == "ack" -> {
                    runtime.stagedUri?.let { uri ->
                        runCatching {
                            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    runtime.stagedFile?.parentFile?.deleteRecursively()
                    sessions.remove(sid)
                    if (activeSession?.sessionId == sid) {
                        activeSession = null
                    }
                    writeResponse(output, 200, """{"ok":true,"acked":true,"stagingCleaned":true}""")
                    if (sessions.isEmpty()) {
                        scope.launch {
                            delay(350)
                            if (sessions.isEmpty()) stopNow()
                        }
                    }
                }

                else -> writeResponse(output, 405, """{"error":"method_not_allowed"}""")
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream(512)
        var state = 0
        while (out.size() < 32 * 1024) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else 0
                else -> 0
            }
            if (state == 4) return out.toByteArray()
        }
        return null
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(buffer, offset, length - offset)
            if (n < 0) break
            offset += n
        }
        return if (offset == length) buffer else buffer.copyOf(offset)
    }

    private fun writeResponse(output: java.io.OutputStream, status: Int, jsonBody: String) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            409 -> "Conflict"
            else -> "Error"
        }
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Private-Network: true\r\n")
            append("Access-Control-Allow-Headers: Authorization, Content-Type, Accept\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            if (bytes.isNotEmpty()) {
                append("Content-Type: application/json; charset=utf-8\r\n")
            }
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
