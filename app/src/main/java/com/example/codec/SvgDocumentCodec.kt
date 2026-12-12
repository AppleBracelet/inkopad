package com.example.codec

import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.BrushKind
import com.example.model.BrushTextureType
import com.example.model.BuiltInBrushes
import com.example.model.CanvasLayer
import com.example.model.DocumentPage
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import java.io.File
import java.util.Base64
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Canonical, platform-independent Inkopad vector document model.
 * Preserves every stroke's original world coordinates, pressure, tool style, order,
 * multi-page layout, canvas dimensions, background configuration, and format version.
 */
data class InkopadDocument(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val documentId: String,
    val title: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val canvasWidth: Float = 1200f,
    val canvasHeight: Float = 1600f,
    val currentPageIndex: Int = 0,
    val pages: List<DocumentPage> = listOf(DocumentPage())
) {
    val activePage: DocumentPage
        get() = pages.getOrElse(currentPageIndex) { pages.firstOrNull() ?: DocumentPage() }

    val totalStrokeCount: Int
        get() = pages.sumOf { it.strokes.size }

    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

/**
 * Open, portable SVG + embedded canonical JSON source codec (`.inkopad.svg`).
 *
 * Design advantages:
 * 1. Valid standard SVG 1.1: renders visually in browsers, Obsidian, and future Windows tools.
 * 2. Lossless editability: embeds the complete canonical Inkopad JSON inside
 *    `<metadata id="inkopad-source-v1"><![CDATA[...]]></metadata>` so every stroke ID,
 *    coordinate, pressure sample, tool type, page, and background setting is 100% recoverable.
 * 3. Zero Android framework dependencies: runs identically on Android, JVM tests, and Windows.
 */
object SvgDocumentCodec {

    private const val METADATA_START = "<metadata id=\"inkopad-source-v1\"><![CDATA["
    private const val METADATA_END = "]]></metadata>"
    private const val CDATA_END_ESCAPE = "]]]]><![CDATA[>"
    private const val MAX_EMBED_IMAGE_BYTES = 2 * 1024 * 1024 // 2 MB cap per image for portable SVG

    fun encodeToSvg(
        document: InkopadDocument,
        includeTemplateInVisualSvg: Boolean = true,
        density: Float = 2f,
        embedLocalImages: Boolean = true
    ): String {
        val portableDoc = if (embedLocalImages) {
            attachEmbeddedImageData(document)
        } else {
            document
        }
        val page = portableDoc.activePage
        val viewW = max(page.pageWidthPx, portableDoc.canvasWidth).coerceAtLeast(320f)
        val viewH = max(page.pageHeightPx, portableDoc.canvasHeight).coerceAtLeast(320f)
        val json = serializeDocumentJson(portableDoc)
        val safeCdataJson = json.replace("]]>", CDATA_END_ESCAPE)

        val sb = StringBuilder(4096 + page.strokes.size * 128)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" version=\"1.1\" ")
        sb.append("width=\"").append(fmt(viewW)).append("\" ")
        sb.append("height=\"").append(fmt(viewH)).append("\" ")
        sb.append("viewBox=\"0 0 ").append(fmt(viewW)).append(' ').append(fmt(viewH)).append("\">\n")
        sb.append("  <title>").append(escapeXml(portableDoc.title)).append("</title>\n")
        sb.append("  ").append(METADATA_START).append(safeCdataJson).append(METADATA_END).append('\n')

        // Visual paper background (kept strictly separated from strokes in its own SVG group)
        sb.append("  <g id=\"inkopad-background\">\n")
        sb.append("    <rect x=\"0\" y=\"0\" width=\"").append(fmt(viewW))
            .append("\" height=\"").append(fmt(viewH)).append("\" fill=\"#FFFFFF\" />\n")
        if (includeTemplateInVisualSvg && page.template != PaperTemplate.BLANK) {
            appendTemplateSvg(sb, page, viewW, viewH, density)
        }
        sb.append("  </g>\n")

        // Visual embedded images (rendered behind strokes so diagrams display identically across devices)
        val visibleLayers = page.resolvedLayers().filter { it.visible }
        val visibleLayerIds = visibleLayers.map { it.id }.toSet()
        val visibleImages = page.images.filter {
            !it.embeddedPngBase64.isNullOrBlank() && page.resolveLayerId(it.layerId) in visibleLayerIds
        }
        if (visibleImages.isNotEmpty()) {
            sb.append("  <g id=\"inkopad-images\">\n")
            for (layer in visibleLayers) {
                for (img in visibleImages) {
                    if (page.resolveLayerId(img.layerId) != layer.id) continue
                    val b64 = img.embeddedPngBase64 ?: continue
                    sb.append("    <image data-image-id=\"").append(escapeXml(img.id))
                        .append("\" x=\"").append(fmt(img.x))
                        .append("\" y=\"").append(fmt(img.y))
                        .append("\" width=\"").append(fmt(img.width))
                        .append("\" height=\"").append(fmt(img.height))
                        .append("\" href=\"data:image/png;base64,").append(b64)
                        .append("\" preserveAspectRatio=\"none\" />\n")
                }
            }
            sb.append("  </g>\n")
        }

        // Visual vector strokes grouped by visible layer order (bottom -> top)
        sb.append("  <g id=\"inkopad-strokes\">\n")
        for (layer in visibleLayers) {
            sb.append("    <g data-layer-id=\"").append(escapeXml(layer.id))
                .append("\" data-layer-name=\"").append(escapeXml(layer.name)).append("\">\n")
            for (stroke in page.strokes) {
                if (page.resolveLayerId(stroke.layerId) != layer.id) continue
                if (stroke.isHighlighter) appendStrokeSvg(sb, stroke, density)
            }
            for (stroke in page.strokes) {
                if (page.resolveLayerId(stroke.layerId) != layer.id) continue
                if (!stroke.isHighlighter) appendStrokeSvg(sb, stroke, density)
            }
            sb.append("    </g>\n")
        }
        sb.append("  </g>\n")
        sb.append("</svg>\n")
        return sb.toString()
    }

    private fun attachEmbeddedImageData(document: InkopadDocument): InkopadDocument {
        var changed = false
        val updatedPages = document.pages.map { page ->
            if (page.images.isEmpty()) return@map page
            val updatedImages = page.images.map { img ->
                if (!img.embeddedPngBase64.isNullOrBlank()) return@map img
                val file = File(img.localFilePath)
                if (file.exists() && file.length() in 1..MAX_EMBED_IMAGE_BYTES) {
                    val b64 = runCatching {
                        Base64.getEncoder().encodeToString(file.readBytes())
                    }.getOrNull()
                    if (b64 != null) {
                        changed = true
                        img.copy(embeddedPngBase64 = b64)
                    } else img
                } else img
            }
            page.copy(images = updatedImages)
        }
        return if (changed) document.copy(pages = updatedPages) else document
    }

    fun decodeFromSvg(svgContent: String): InkopadDocument? {
        val startIdx = svgContent.indexOf(METADATA_START)
        if (startIdx < 0) return null
        val payloadStart = startIdx + METADATA_START.length
        val endIdx = svgContent.indexOf(METADATA_END, payloadStart)
        if (endIdx < 0) return null
        val rawCdata = svgContent.substring(payloadStart, endIdx)
            .replace(CDATA_END_ESCAPE, "]]>")
        return deserializeDocumentJson(rawCdata)
    }

    fun isInkopadSvg(bytes: ByteArray): Boolean {
        if (bytes.size < 32) return false
        val header = String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8)
        return header.contains("<svg") && (header.contains("inkopad-source-v1") || String(bytes, Charsets.UTF_8).contains(METADATA_START))
    }

    fun serializeDocumentJson(doc: InkopadDocument): String {
        val sb = StringBuilder(1024)
        sb.append('{')
        sb.append("\"formatVersion\":").append(doc.formatVersion).append(',')
        sb.append("\"documentId\":\"").append(SimpleJson.escape(doc.documentId)).append("\",")
        sb.append("\"title\":\"").append(SimpleJson.escape(doc.title)).append("\",")
        sb.append("\"createdAtMs\":").append(doc.createdAtMs).append(',')
        sb.append("\"updatedAtMs\":").append(doc.updatedAtMs).append(',')
        sb.append("\"canvasWidth\":").append(round2(doc.canvasWidth)).append(',')
        sb.append("\"canvasHeight\":").append(round2(doc.canvasHeight)).append(',')
        sb.append("\"currentPageIndex\":").append(doc.currentPageIndex).append(',')
        sb.append("\"pages\":[")
        doc.pages.forEachIndexed { pIdx, page ->
            if (pIdx > 0) sb.append(',')
            appendPageJson(sb, page)
        }
        sb.append("]}")
        return sb.toString()
    }

    fun deserializeDocumentJson(json: String): InkopadDocument? {
        val root = SimpleJson.parseObject(json) ?: return null
        val formatVersion = (root["formatVersion"] as? Number)?.toInt() ?: 1
        val documentId = (root["documentId"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val title = (root["title"] as? String) ?: "Sin título"
        val createdAtMs = (root["createdAtMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
        val updatedAtMs = (root["updatedAtMs"] as? Number)?.toLong() ?: createdAtMs
        val canvasWidth = (root["canvasWidth"] as? Number)?.toFloat() ?: 1200f
        val canvasHeight = (root["canvasHeight"] as? Number)?.toFloat() ?: 1600f
        val currentPageIndex = (root["currentPageIndex"] as? Number)?.toInt() ?: 0

        @Suppress("UNCHECKED_CAST")
        val rawPages = root["pages"] as? List<Map<String, Any?>> ?: emptyList()
        val pages = rawPages.mapNotNull { parsePageMap(it) }.ifEmpty { listOf(DocumentPage()) }

        return InkopadDocument(
            formatVersion = formatVersion,
            documentId = documentId,
            title = title,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            currentPageIndex = currentPageIndex.coerceIn(0, pages.lastIndex),
            pages = pages
        )
    }

    private fun appendPageJson(sb: StringBuilder, page: DocumentPage) {
        sb.append('{')
        sb.append("\"id\":\"").append(SimpleJson.escape(page.id)).append("\",")
        sb.append("\"template\":\"").append(page.template.name).append("\",")
        sb.append("\"templateSpacing\":\"").append(page.templateSpacing.name).append("\",")
        sb.append("\"templateColorArgb\":").append(page.templateColorArgb).append(',')
        sb.append("\"templateOpacity\":").append(round3(page.templateOpacity)).append(',')
        sb.append("\"pageWidthPx\":").append(round2(page.pageWidthPx)).append(',')
        sb.append("\"pageHeightPx\":").append(round2(page.pageHeightPx)).append(',')
        sb.append("\"activeLayerId\":\"").append(SimpleJson.escape(page.activeLayer().id)).append("\",")
        sb.append("\"layers\":[")
        page.resolvedLayers().forEachIndexed { lIdx, layer ->
            if (lIdx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"").append(SimpleJson.escape(layer.id)).append("\",")
            sb.append("\"name\":\"").append(SimpleJson.escape(layer.name)).append("\",")
            sb.append("\"visible\":").append(layer.visible).append(',')
            sb.append("\"locked\":").append(layer.locked)
            sb.append('}')
        }
        sb.append("],\"strokes\":[")
        page.strokes.forEachIndexed { sIdx, stroke ->
            if (sIdx > 0) sb.append(',')
            appendStrokeJson(sb, stroke)
        }
        sb.append("],\"images\":[")
        page.images.forEachIndexed { iIdx, img ->
            if (iIdx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"").append(SimpleJson.escape(img.id)).append("\",")
            sb.append("\"localFilePath\":\"").append(SimpleJson.escape(img.localFilePath)).append("\",")
            sb.append("\"x\":").append(round2(img.x)).append(',')
            sb.append("\"y\":").append(round2(img.y)).append(',')
            sb.append("\"width\":").append(round2(img.width)).append(',')
            sb.append("\"height\":").append(round2(img.height))
            if (!img.embeddedPngBase64.isNullOrBlank()) {
                sb.append(",\"embeddedPngBase64\":\"").append(SimpleJson.escape(img.embeddedPngBase64)).append('"')
            }
            if (!img.layerId.isNullOrBlank()) {
                sb.append(",\"layerId\":\"").append(SimpleJson.escape(img.layerId)).append('"')
            }
            sb.append('}')
        }
        sb.append("]}")
    }

    private fun appendStrokeJson(sb: StringBuilder, stroke: InkStroke) {
        sb.append('{')
        sb.append("\"id\":\"").append(SimpleJson.escape(stroke.id)).append("\",")
        sb.append("\"colorArgb\":").append(stroke.colorArgb).append(',')
        sb.append("\"widthDp\":").append(round2(stroke.widthDp)).append(',')
        sb.append("\"usePressure\":").append(stroke.usePressure).append(',')
        sb.append("\"penStyle\":\"").append(stroke.penStyle.name).append("\",")
        sb.append("\"nibAngleDeg\":").append(round2(stroke.nibAngleDeg)).append(',')
        sb.append("\"opacity\":").append(round3(stroke.opacity)).append(',')
        sb.append("\"isHighlighter\":").append(stroke.isHighlighter).append(',')
        sb.append("\"highlighterTip\":\"").append(stroke.highlighterTip.name).append("\",")
        if (stroke.brushStyle != null) {
            sb.append("\"brushStyle\":\"").append(stroke.brushStyle.name).append("\",")
        }
        if (stroke.brushSnapshot != null) {
            sb.append("\"brushSnapshot\":")
            appendBrushJson(sb, stroke.brushSnapshot)
            sb.append(',')
            sb.append("\"brushEngineVersion\":").append(stroke.brushEngineVersion).append(',')
        }
        sb.append("\"smoothingPercent\":").append(stroke.smoothingPercent).append(',')
        if (!stroke.layerId.isNullOrBlank()) {
            sb.append("\"layerId\":\"").append(SimpleJson.escape(stroke.layerId)).append("\",")
        }
        sb.append("\"points\":[")
        stroke.points.forEachIndexed { idx, pt ->
            if (idx > 0) sb.append(',')
            sb.append('[').append(round2(pt.x)).append(',').append(round2(pt.y)).append(',').append(round3(pt.pressure))
            if (pt.tilt != 0f || pt.orientation != 0f || pt.timestampMs != 0L) {
                sb.append(',').append(round3(pt.tilt))
                    .append(',').append(round3(pt.orientation))
                    .append(',').append(pt.timestampMs)
            }
            sb.append(']')
        }
        sb.append("]}")
    }

    private fun appendBrushJson(sb: StringBuilder, b: BrushDefinition) {
        sb.append('{')
        sb.append("\"id\":\"").append(SimpleJson.escape(b.id)).append("\",")
        sb.append("\"v\":").append(b.engineVersion).append(',')
        sb.append("\"kind\":\"").append(b.kind.name).append("\",")
        sb.append("\"name\":\"").append(SimpleJson.escape(b.name)).append("\",")
        sb.append("\"builtIn\":").append(b.isBuiltIn).append(',')
        sb.append("\"size\":").append(round2(b.baseSizeDp)).append(',')
        sb.append("\"color\":").append(b.colorArgb).append(',')
        sb.append("\"opacity\":").append(round3(b.opacity)).append(',')
        sb.append("\"flow\":").append(round3(b.flow)).append(',')
        sb.append("\"hardness\":").append(round3(b.hardness)).append(',')
        sb.append("\"spacing\":").append(round3(b.spacingRatio)).append(',')
        sb.append("\"nibAngle\":").append(round2(b.nibAngleDeg)).append(',')
        sb.append("\"nibAspect\":").append(round3(b.nibAspectRatio)).append(',')
        sb.append("\"texture\":\"").append(b.texture.name).append("\",")
        sb.append("\"texStrength\":").append(round3(b.textureStrength)).append(',')
        sb.append("\"scatter\":").append(round3(b.scatter)).append(',')
        sb.append("\"pressOn\":").append(b.pressureSensitivity).append(',')
        sb.append("\"pressSize\":").append(round3(b.pressureSizeStrength)).append(',')
        sb.append("\"pressOp\":").append(round3(b.pressureOpacityStrength)).append(',')
        sb.append("\"velSens\":").append(round3(b.velocitySensitivity)).append(',')
        sb.append("\"tiltSens\":").append(round3(b.tiltSensitivity)).append(',')
        sb.append("\"smooth\":").append(b.smoothingPercent).append(',')
        sb.append("\"stab\":").append(b.stabilizationPercent).append(',')
        sb.append("\"taperS\":").append(round2(b.taperStartDp)).append(',')
        sb.append("\"taperE\":").append(round2(b.taperEndDp))
        sb.append('}')
    }

    @Suppress("UNCHECKED_CAST")
    private fun parsePageMap(map: Map<String, Any?>): DocumentPage? {
        val id = (map["id"] as? String)?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
        val templateName = map["template"] as? String ?: PaperTemplate.LINED.name
        val spacingName = map["templateSpacing"] as? String ?: TemplateSpacing.STANDARD.name
        val template = PaperTemplate.entries.firstOrNull { it.name == templateName } ?: PaperTemplate.LINED
        val spacing = TemplateSpacing.entries.firstOrNull { it.name == spacingName } ?: TemplateSpacing.STANDARD
        val templateColor = (map["templateColorArgb"] as? Number)?.toLong() ?: DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB
        val templateOpacity = (map["templateOpacity"] as? Number)?.toFloat() ?: 0.75f
        val pageWidth = (map["pageWidthPx"] as? Number)?.toFloat() ?: 0f
        val pageHeight = (map["pageHeightPx"] as? Number)?.toFloat() ?: 0f

        val rawLayers = map["layers"] as? List<Map<String, Any?>> ?: emptyList()
        val parsedLayers = rawLayers.mapNotNull { lMap ->
            val lId = (lMap["id"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CanvasLayer(
                id = lId,
                name = (lMap["name"] as? String)?.takeIf { it.isNotBlank() } ?: "Capa",
                visible = lMap["visible"] as? Boolean ?: true,
                locked = lMap["locked"] as? Boolean ?: false
            )
        }.ifEmpty { listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1")) }
        val activeLayerId = (map["activeLayerId"] as? String)
            ?.takeIf { idCandidate -> parsedLayers.any { it.id == idCandidate } }
            ?: parsedLayers.last().id

        val rawStrokes = map["strokes"] as? List<Map<String, Any?>> ?: emptyList()
        val strokes = rawStrokes.mapNotNull { parseStrokeMap(it) }

        val rawImages = map["images"] as? List<Map<String, Any?>> ?: emptyList()
        val images = rawImages.mapNotNull { imgMap ->
            val path = imgMap["localFilePath"] as? String ?: return@mapNotNull null
            PageImage(
                id = (imgMap["id"] as? String)?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                localFilePath = path,
                x = (imgMap["x"] as? Number)?.toFloat() ?: 0f,
                y = (imgMap["y"] as? Number)?.toFloat() ?: 0f,
                width = (imgMap["width"] as? Number)?.toFloat() ?: 200f,
                height = (imgMap["height"] as? Number)?.toFloat() ?: 200f,
                embeddedPngBase64 = (imgMap["embeddedPngBase64"] as? String)?.takeIf { it.isNotBlank() },
                layerId = (imgMap["layerId"] as? String)?.takeIf { it.isNotBlank() }
            )
        }

        return DocumentPage(
            id = id,
            strokes = strokes,
            images = images,
            layers = parsedLayers,
            activeLayerId = activeLayerId,
            template = template,
            templateSpacing = spacing,
            templateColorArgb = templateColor,
            templateOpacity = templateOpacity,
            pageWidthPx = pageWidth,
            pageHeightPx = pageHeight
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseStrokeMap(map: Map<String, Any?>): InkStroke? {
        val rawPts = map["points"] as? List<List<Any?>> ?: return null
        val points = ArrayList<StrokePoint>(rawPts.size)
        for (p in rawPts) {
            if (p.size < 2) continue
            val x = (p[0] as? Number)?.toFloat() ?: continue
            val y = (p[1] as? Number)?.toFloat() ?: continue
            val pressure = if (p.size >= 3) (p[2] as? Number)?.toFloat() ?: 0.65f else 0.65f
            val tilt = if (p.size >= 4) (p[3] as? Number)?.toFloat() ?: 0f else 0f
            val orientation = if (p.size >= 5) (p[4] as? Number)?.toFloat() ?: 0f else 0f
            val timestampMs = if (p.size >= 6) (p[5] as? Number)?.toLong() ?: 0L else 0L
            points.add(StrokePoint(x = x, y = y, pressure = pressure, tilt = tilt, orientation = orientation, timestampMs = timestampMs))
        }
        if (points.isEmpty()) return null
        val id = (map["id"] as? String)?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
        val colorArgb = (map["colorArgb"] as? Number)?.toLong() ?: 0xFF111111L
        val widthDp = (map["widthDp"] as? Number)?.toFloat() ?: 4f
        val usePressure = map["usePressure"] as? Boolean ?: true
        val styleName = map["penStyle"] as? String ?: PenStyle.PEN.name
        val penStyle = PenStyle.entries.firstOrNull { it.name == styleName } ?: PenStyle.PEN
        val nibAngle = (map["nibAngleDeg"] as? Number)?.toFloat() ?: 40f
        val opacity = (map["opacity"] as? Number)?.toFloat() ?: 1f
        val isHighlighter = map["isHighlighter"] as? Boolean ?: false
        val tipName = map["highlighterTip"] as? String ?: HighlighterTip.ROUND.name
        val tip = HighlighterTip.entries.firstOrNull { it.name == tipName } ?: HighlighterTip.ROUND
        val brushName = map["brushStyle"] as? String
        val brushStyle = brushName?.let { bn -> ArtisticBrushStyle.entries.firstOrNull { it.name == bn } }
        val brushSnapshot = (map["brushSnapshot"] as? Map<String, Any?>)?.let { parseBrushMap(it) }
        val brushEngineVersion = (map["brushEngineVersion"] as? Number)?.toInt() ?: BrushDefinition.CURRENT_ENGINE_VERSION
        val smoothingPercent = ((map["smoothingPercent"] as? Number)?.toInt() ?: 0).coerceIn(0, 100)

        return InkStroke(
            id = id,
            points = points,
            colorArgb = colorArgb,
            widthDp = widthDp,
            usePressure = usePressure,
            penStyle = penStyle,
            nibAngleDeg = nibAngle,
            opacity = opacity,
            isHighlighter = isHighlighter,
            highlighterTip = tip,
            brushStyle = brushStyle,
            layerId = (map["layerId"] as? String)?.takeIf { it.isNotBlank() },
            smoothingPercent = smoothingPercent,
            brushSnapshot = brushSnapshot,
            brushEngineVersion = brushEngineVersion
        )
    }

    private fun parseBrushMap(map: Map<String, Any?>): BrushDefinition? {
        val kindName = map["kind"] as? String ?: return null
        val kind = BrushKind.entries.firstOrNull { it.name == kindName } ?: return null
        val fb = BuiltInBrushes.forKind(kind)
        val texName = map["texture"] as? String ?: fb.texture.name
        val texture = BrushTextureType.entries.firstOrNull { it.name == texName } ?: fb.texture
        return BrushDefinition(
            id = (map["id"] as? String)?.takeIf { it.isNotBlank() } ?: fb.id,
            engineVersion = ((map["v"] as? Number)?.toInt() ?: BrushDefinition.CURRENT_ENGINE_VERSION).coerceAtLeast(1),
            kind = kind,
            name = (map["name"] as? String)?.takeIf { it.isNotBlank() } ?: fb.name,
            isBuiltIn = map["builtIn"] as? Boolean ?: false,
            baseSizeDp = ((map["size"] as? Number)?.toFloat() ?: fb.baseSizeDp).coerceIn(1f, 64f),
            colorArgb = (map["color"] as? Number)?.toLong() ?: fb.colorArgb,
            opacity = ((map["opacity"] as? Number)?.toFloat() ?: fb.opacity).coerceIn(0.05f, 1f),
            flow = ((map["flow"] as? Number)?.toFloat() ?: fb.flow).coerceIn(0.1f, 1f),
            hardness = ((map["hardness"] as? Number)?.toFloat() ?: fb.hardness).coerceIn(0.05f, 1f),
            spacingRatio = ((map["spacing"] as? Number)?.toFloat() ?: fb.spacingRatio).coerceIn(0.05f, 0.8f),
            nibAngleDeg = ((map["nibAngle"] as? Number)?.toFloat() ?: fb.nibAngleDeg).coerceIn(0f, 180f),
            nibAspectRatio = ((map["nibAspect"] as? Number)?.toFloat() ?: fb.nibAspectRatio).coerceIn(0.15f, 1f),
            texture = texture,
            textureStrength = ((map["texStrength"] as? Number)?.toFloat() ?: fb.textureStrength).coerceIn(0f, 1f),
            scatter = ((map["scatter"] as? Number)?.toFloat() ?: fb.scatter).coerceIn(0f, 1f),
            pressureSensitivity = map["pressOn"] as? Boolean ?: fb.pressureSensitivity,
            pressureSizeStrength = ((map["pressSize"] as? Number)?.toFloat() ?: fb.pressureSizeStrength).coerceIn(0f, 1f),
            pressureOpacityStrength = ((map["pressOp"] as? Number)?.toFloat() ?: fb.pressureOpacityStrength).coerceIn(0f, 1f),
            velocitySensitivity = ((map["velSens"] as? Number)?.toFloat() ?: fb.velocitySensitivity).coerceIn(0f, 1f),
            tiltSensitivity = ((map["tiltSens"] as? Number)?.toFloat() ?: fb.tiltSensitivity).coerceIn(0f, 1f),
            smoothingPercent = ((map["smooth"] as? Number)?.toInt() ?: fb.smoothingPercent).coerceIn(0, 100),
            stabilizationPercent = ((map["stab"] as? Number)?.toInt() ?: fb.stabilizationPercent).coerceIn(0, 100),
            taperStartDp = ((map["taperS"] as? Number)?.toFloat() ?: fb.taperStartDp).coerceIn(0f, 40f),
            taperEndDp = ((map["taperE"] as? Number)?.toFloat() ?: fb.taperEndDp).coerceIn(0f, 40f)
        )
    }

    private fun appendTemplateSvg(
        sb: StringBuilder,
        page: DocumentPage,
        width: Float,
        height: Float,
        density: Float
    ) {
        val step = (page.templateSpacing.stepDp * density).coerceAtLeast(10f)
        val hexColor = argbToHexRgb(page.templateColorArgb)
        val op = fmt(page.templateOpacity.coerceIn(0.15f, 1f))
        val sw = fmt(max(1f, density))
        when (page.template) {
            PaperTemplate.LINED -> {
                var y = step
                while (y < height) {
                    sb.append("    <line x1=\"0\" y1=\"").append(fmt(y))
                        .append("\" x2=\"").append(fmt(width)).append("\" y2=\"").append(fmt(y))
                        .append("\" stroke=\"").append(hexColor).append("\" stroke-opacity=\"").append(op)
                        .append("\" stroke-width=\"").append(sw).append("\" />\n")
                    y += step
                }
            }
            PaperTemplate.GRID -> {
                var x = step
                while (x < width) {
                    sb.append("    <line x1=\"").append(fmt(x)).append("\" y1=\"0\" x2=\"")
                        .append(fmt(x)).append("\" y2=\"").append(fmt(height))
                        .append("\" stroke=\"").append(hexColor).append("\" stroke-opacity=\"").append(op)
                        .append("\" stroke-width=\"").append(sw).append("\" />\n")
                    x += step
                }
                var y = step
                while (y < height) {
                    sb.append("    <line x1=\"0\" y1=\"").append(fmt(y))
                        .append("\" x2=\"").append(fmt(width)).append("\" y2=\"").append(fmt(y))
                        .append("\" stroke=\"").append(hexColor).append("\" stroke-opacity=\"").append(op)
                        .append("\" stroke-width=\"").append(sw).append("\" />\n")
                    y += step
                }
            }
            PaperTemplate.DOTTED -> {
                val r = fmt(max(1.2f, 1.4f * density))
                var y = step
                while (y < height) {
                    var x = step
                    while (x < width) {
                        sb.append("    <circle cx=\"").append(fmt(x)).append("\" cy=\"").append(fmt(y))
                            .append("\" r=\"").append(r).append("\" fill=\"").append(hexColor)
                            .append("\" fill-opacity=\"").append(op).append("\" />\n")
                        x += step
                    }
                    y += step
                }
            }
            PaperTemplate.BLANK -> Unit
        }
    }

    private fun appendStrokeSvg(sb: StringBuilder, stroke: InkStroke, density: Float) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        val hex = argbToHexRgb(stroke.colorArgb)
        val effectiveOpacity = when {
            stroke.isHighlighter -> stroke.opacity.coerceIn(0.12f, 0.70f)
            stroke.brushStyle == ArtisticBrushStyle.WATERCOLOR -> (stroke.opacity * 0.42f).coerceIn(0.12f, 0.65f)
            stroke.brushStyle == ArtisticBrushStyle.SOFT_PASTEL -> (stroke.opacity * 0.72f).coerceIn(0.15f, 0.90f)
            stroke.brushStyle == ArtisticBrushStyle.CHARCOAL -> (stroke.opacity * 0.85f).coerceIn(0.15f, 0.95f)
            stroke.penStyle == PenStyle.PENCIL -> (stroke.opacity * 0.82f).coerceIn(0.1f, 1f)
            else -> stroke.opacity.coerceIn(0.05f, 1f)
        }
        val strokeW = (stroke.widthDp * density).coerceAtLeast(1.2f)
        val cap = if (stroke.isHighlighter && stroke.highlighterTip == HighlighterTip.RECTANGULAR) "square" else "round"
        val join = if (stroke.isHighlighter && stroke.highlighterTip == HighlighterTip.RECTANGULAR) "bevel" else "round"

        if (pts.size == 1) {
            val p = pts[0]
            sb.append("    <circle data-stroke-id=\"").append(escapeXml(stroke.id))
                .append("\" cx=\"").append(fmt(p.x)).append("\" cy=\"").append(fmt(p.y))
                .append("\" r=\"").append(fmt(strokeW * 0.5f))
                .append("\" fill=\"").append(hex)
                .append("\" fill-opacity=\"").append(fmt(effectiveOpacity)).append("\" />\n")
            return
        }

        sb.append("    <path data-stroke-id=\"").append(escapeXml(stroke.id))
            .append("\" data-tool=\"").append(
                when {
                    stroke.isHighlighter -> "HIGHLIGHTER"
                    stroke.brushStyle != null -> "BRUSH_${stroke.brushStyle.name}"
                    else -> stroke.penStyle.name
                }
            )
            .append("\" d=\"M").append(fmt(pts[0].x)).append(' ').append(fmt(pts[0].y))
        if (pts.size == 2) {
            sb.append(" L").append(fmt(pts[1].x)).append(' ').append(fmt(pts[1].y))
        } else {
            for (i in 1 until pts.size - 1) {
                val ctrl = pts[i]
                val next = pts[i + 1]
                val midX = (ctrl.x + next.x) * 0.5f
                val midY = (ctrl.y + next.y) * 0.5f
                sb.append(" Q").append(fmt(ctrl.x)).append(' ').append(fmt(ctrl.y))
                    .append(' ').append(fmt(midX)).append(' ').append(fmt(midY))
            }
            val last = pts[pts.size - 1]
            sb.append(" L").append(fmt(last.x)).append(' ').append(fmt(last.y))
        }
        sb.append("\" fill=\"none\" stroke=\"").append(hex)
            .append("\" stroke-width=\"").append(fmt(strokeW))
            .append("\" stroke-linecap=\"").append(cap)
            .append("\" stroke-linejoin=\"").append(join)
            .append("\" stroke-opacity=\"").append(fmt(effectiveOpacity)).append("\" />\n")
    }

    private fun argbToHexRgb(argb: Long): String {
        val rgb = (argb and 0xFFFFFFL).toInt()
        return String.format(Locale.US, "#%06X", rgb)
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
    private fun round2(v: Float): Double = (v * 100.0).roundToLong() / 100.0
    private fun round3(v: Float): Double = (v * 1000.0).roundToLong() / 1000.0
}
