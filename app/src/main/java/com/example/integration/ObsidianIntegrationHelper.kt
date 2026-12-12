package com.example.integration

import java.net.URLDecoder
import java.net.URLEncoder

data class DeepLinkEditRequest(
    val documentId: String?,
    val fileName: String?
)

/**
 * Pure-Kotlin Obsidian & Deep-Link integration helper (zero Android dependencies, 100% unit-testable
 * and reusable in a future Windows desktop version).
 *
 * Enables the complete non-duplicating Obsidian round-trip workflow:
 * 1. Save editable PNG (and open `.inkopad.svg` source) directly into the linked Obsidian Vault via SAF.
 * 2. Embed `![[diagram.png]]` + clickable `[✏️ Editar en Inkopad](inkopad://edit?id=...&file=...)` in any note.
 * 3. Tapping the link reopens the exact editable vector document by persistent `documentId`.
 * 4. Saving updates `diagram.png` IN PLACE so Obsidian refreshes the note preview with zero duplicates.
 */
object ObsidianIntegrationHelper {

    const val DEEP_LINK_SCHEME = "inkopad"
    const val DEEP_LINK_HOST_EDIT = "edit"

    fun buildEditDeepLink(documentId: String, fileName: String): String {
        val encId = urlEncode(documentId)
        val encFile = urlEncode(fileName)
        return "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST_EDIT?id=$encId&file=$encFile"
    }

    fun parseEditDeepLink(uriString: String): DeepLinkEditRequest? {
        val prefix = "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST_EDIT"
        if (!uriString.startsWith(prefix, ignoreCase = true)) return null
        val queryStart = uriString.indexOf('?')
        if (queryStart < 0 || queryStart >= uriString.length - 1) {
            return DeepLinkEditRequest(documentId = null, fileName = null)
        }
        val query = uriString.substring(queryStart + 1)
        var docId: String? = null
        var fileName: String? = null
        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx)
            val rawVal = pair.substring(eqIdx + 1)
            val decoded = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            when (key) {
                "id" -> docId = decoded.takeIf { it.isNotBlank() }
                "file" -> fileName = decoded.takeIf { it.isNotBlank() }
            }
        }
        return DeepLinkEditRequest(documentId = docId, fileName = fileName)
    }

    /**
     * Generates a clean Obsidian Markdown block combining the inline image preview and
     * a 1-tap Inkopad deep link for lossless re-editing.
     */
    fun buildObsidianMarkdownBlock(
        fileName: String,
        documentId: String,
        includeEditLink: Boolean = true
    ): String {
        val embed = "![[$fileName]]"
        if (!includeEditLink) return embed
        val link = buildEditDeepLink(documentId, fileName)
        return "$embed\n[✏️ Editar en Inkopad]($link)"
    }

    /**
     * Builds an official Obsidian `obsidian://new` URI that creates a note pre-populated with
     * the embedded diagram and edit deep link.
     */
    fun buildObsidianNewNoteUri(noteTitle: String, markdownContent: String): String {
        val safeName = noteTitle.removeSuffix(".png").removeSuffix(".inkopad.svg").ifBlank { "Diagrama_Inkopad" }
        return "obsidian://new?name=${urlEncode(safeName)}&content=${urlEncode(markdownContent + "\n")}"
    }

    private fun urlEncode(value: String): String {
        // URLEncoder encodes spaces as '+', whereas URI query/Obsidian links prefer '%20'
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
