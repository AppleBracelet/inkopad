package com.example.codec

import android.graphics.Bitmap
import com.example.model.ArtisticBrushStyle
import com.example.model.BrushDefinition
import com.example.model.CanvasLayer
import com.example.model.DocumentPage
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

data class DecodedInkPayload(
    val drawingId: String?,
    val title: String?,
    val template: PaperTemplate,
    val templateSpacing: TemplateSpacing,
    val strokes: List<InkStroke>,
    val canvasWidth: Float,
    val canvasHeight: Float,
    val pages: List<DocumentPage> = emptyList()
)

/**
 * Encodes and decodes editable vector stroke metadata inside standard PNG zTXt chunks
 * (keyword: "inknote-v1"). Standard image viewers (Obsidian, Joplin, UpNote) display the PNG
 * normally while InkNote recovers every editable stroke when reopened.
 */
object PngVectorCodec {
    private const val CHUNK_KEYWORD = "inknote-v1"
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    fun serializePayload(
        drawingId: String,
        title: String,
        template: PaperTemplate,
        templateSpacing: TemplateSpacing,
        strokes: List<InkStroke>,
        canvasWidth: Float,
        canvasHeight: Float,
        pages: List<DocumentPage> = emptyList()
    ): String {
        val root = JSONObject()
        root.put("version", 2)
        root.put("id", drawingId)
        root.put("title", title)
        root.put("template", template.name)
        root.put("spacing", templateSpacing.name)
        root.put("width", canvasWidth.toDouble())
        root.put("height", canvasHeight.toDouble())
        root.put("strokes", serializeStrokesArray(strokes))

        if (pages.isNotEmpty()) {
            val pagesArray = JSONArray()
            for (page in pages) {
                val pObj = JSONObject()
                pObj.put("id", page.id)
                pObj.put("template", page.template.name)
                pObj.put("spacing", page.templateSpacing.name)
                pObj.put("templateColor", page.templateColorArgb)
                pObj.put("templateOpacity", page.templateOpacity.toDouble())
                pObj.put("pageWidth", page.pageWidthPx.toDouble())
                pObj.put("pageHeight", page.pageHeightPx.toDouble())
                pObj.put("activeLayerId", page.activeLayer().id)
                val layersArr = JSONArray()
                for (layer in page.resolvedLayers()) {
                    val lObj = JSONObject()
                    lObj.put("id", layer.id)
                    lObj.put("name", layer.name)
                    lObj.put("visible", layer.visible)
                    lObj.put("locked", layer.locked)
                    layersArr.put(lObj)
                }
                pObj.put("layers", layersArr)
                pObj.put("strokes", serializeStrokesArray(page.strokes))
                val imgsArr = JSONArray()
                for (img in page.images) {
                    val iObj = JSONObject()
                    iObj.put("id", img.id)
                    iObj.put("path", img.localFilePath)
                    iObj.put("x", img.x.toDouble())
                    iObj.put("y", img.y.toDouble())
                    iObj.put("w", img.width.toDouble())
                    iObj.put("h", img.height.toDouble())
                    if (!img.layerId.isNullOrBlank()) iObj.put("layerId", img.layerId)
                    imgsArr.put(iObj)
                }
                pObj.put("images", imgsArr)
                pagesArray.put(pObj)
            }
            root.put("pages", pagesArray)
        }
        return root.toString()
    }

    private fun serializeStrokesArray(strokes: List<InkStroke>): JSONArray {
        val strokesArray = JSONArray()
        for (stroke in strokes) {
            val obj = JSONObject()
            obj.put("id", stroke.id)
            obj.put("color", stroke.colorArgb)
            obj.put("width", stroke.widthDp.toDouble())
            obj.put("pressure", stroke.usePressure)
            obj.put("style", stroke.penStyle.name)
            obj.put("nibAngle", stroke.nibAngleDeg.toDouble())
            obj.put("opacity", stroke.opacity.toDouble())
            obj.put("highlighter", stroke.isHighlighter)
            obj.put("highlighterTip", stroke.highlighterTip.name)
            if (stroke.brushStyle != null) {
                obj.put("brushStyle", stroke.brushStyle.name)
            }
            if (stroke.brushSnapshot != null) {
                obj.put("brushSnapshot", stroke.brushSnapshot.toJson())
                obj.put("brushEngineVersion", stroke.brushEngineVersion)
            }
            obj.put("smoothingPercent", stroke.smoothingPercent)
            if (!stroke.layerId.isNullOrBlank()) {
                obj.put("layerId", stroke.layerId)
            }
            val pts = JSONArray()
            for (pt in stroke.points) {
                val pArr = JSONArray()
                pArr.put(Math.round(pt.x * 100.0) / 100.0)
                pArr.put(Math.round(pt.y * 100.0) / 100.0)
                pArr.put(Math.round(pt.pressure * 1000.0) / 1000.0)
                if (pt.tilt != 0f || pt.orientation != 0f || pt.timestampMs != 0L) {
                    pArr.put(Math.round(pt.tilt * 1000.0) / 1000.0)
                    pArr.put(Math.round(pt.orientation * 1000.0) / 1000.0)
                    pArr.put(pt.timestampMs)
                }
                pts.put(pArr)
            }
            obj.put("points", pts)
            strokesArray.put(obj)
        }
        return strokesArray
    }

    private fun parseStrokesArray(strokesArray: JSONArray): List<InkStroke> {
        val strokes = ArrayList<InkStroke>(strokesArray.length())
        for (i in 0 until strokesArray.length()) {
            val obj = strokesArray.getJSONObject(i)
            val ptsArray = obj.getJSONArray("points")
            val points = ArrayList<StrokePoint>(ptsArray.length())
            for (j in 0 until ptsArray.length()) {
                val pArr = ptsArray.getJSONArray(j)
                points.add(
                    StrokePoint(
                        x = pArr.getDouble(0).toFloat(),
                        y = pArr.getDouble(1).toFloat(),
                        pressure = if (pArr.length() > 2) pArr.getDouble(2).toFloat() else 1f,
                        tilt = if (pArr.length() > 3) pArr.getDouble(3).toFloat() else 0f,
                        orientation = if (pArr.length() > 4) pArr.getDouble(4).toFloat() else 0f,
                        timestampMs = if (pArr.length() > 5) pArr.optLong(5, 0L) else 0L
                    )
                )
            }
            val styleName = obj.optString("style", PenStyle.PEN.name)
            val style = PenStyle.entries.firstOrNull { it.name == styleName } ?: PenStyle.PEN
            val tipName = obj.optString("highlighterTip", HighlighterTip.ROUND.name)
            val tip = HighlighterTip.entries.firstOrNull { it.name == tipName } ?: HighlighterTip.ROUND
            val parsedBrushSnapshot = obj.optJSONObject("brushSnapshot")?.let { BrushDefinition.fromJson(it) }
            strokes.add(
                InkStroke(
                    id = obj.optString("id"),
                    points = points,
                    colorArgb = obj.getLong("color"),
                    widthDp = obj.getDouble("width").toFloat(),
                    usePressure = obj.optBoolean("pressure", true),
                    penStyle = style,
                    nibAngleDeg = obj.optDouble("nibAngle", 40.0).toFloat(),
                    opacity = obj.optDouble("opacity", 1.0).toFloat(),
                    isHighlighter = obj.optBoolean("highlighter", false),
                    highlighterTip = tip,
                    brushStyle = obj.optString("brushStyle").takeIf { it.isNotBlank() }?.let { bn ->
                        ArtisticBrushStyle.entries.firstOrNull { it.name == bn }
                    },
                    layerId = obj.optString("layerId").takeIf { it.isNotBlank() },
                    smoothingPercent = obj.optInt("smoothingPercent", 15).coerceIn(0, 100),
                    brushSnapshot = parsedBrushSnapshot,
                    brushEngineVersion = obj.optInt("brushEngineVersion", BrushDefinition.CURRENT_ENGINE_VERSION)
                )
            )
        }
        return strokes
    }

    fun deserializePayload(json: String): DecodedInkPayload? {
        return try {
            val root = JSONObject(json)
            val templateName = root.optString("template", PaperTemplate.BLANK.name)
            val template = PaperTemplate.entries.firstOrNull { it.name == templateName }
                ?: PaperTemplate.BLANK
            val spacingName = root.optString("spacing", TemplateSpacing.STANDARD.name)
            val spacing = TemplateSpacing.entries.firstOrNull { it.name == spacingName }
                ?: TemplateSpacing.STANDARD
            val strokes = parseStrokesArray(root.optJSONArray("strokes") ?: JSONArray())

            val parsedPages = ArrayList<DocumentPage>()
            val pagesArray = root.optJSONArray("pages")
            if (pagesArray != null) {
                for (i in 0 until pagesArray.length()) {
                    val pObj = pagesArray.getJSONObject(i)
                    val pTpl = PaperTemplate.entries.firstOrNull { it.name == pObj.optString("template") }
                        ?: template
                    val pSpc = TemplateSpacing.entries.firstOrNull { it.name == pObj.optString("spacing") }
                        ?: spacing
                    val parsedImages = ArrayList<PageImage>()
                    val imgsArr = pObj.optJSONArray("images")
                    if (imgsArr != null) {
                        for (k in 0 until imgsArr.length()) {
                            val iObj = imgsArr.getJSONObject(k)
                            parsedImages.add(
                                PageImage(
                                    id = iObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                                    localFilePath = iObj.optString("path"),
                                    x = iObj.optDouble("x", 0.0).toFloat(),
                                    y = iObj.optDouble("y", 0.0).toFloat(),
                                    width = iObj.optDouble("w", 300.0).toFloat(),
                                    height = iObj.optDouble("h", 300.0).toFloat(),
                                    layerId = iObj.optString("layerId").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                    val parsedLayers = ArrayList<CanvasLayer>()
                    val layersArr = pObj.optJSONArray("layers")
                    if (layersArr != null) {
                        for (l in 0 until layersArr.length()) {
                            val lObj = layersArr.getJSONObject(l)
                            val lId = lObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }
                            parsedLayers.add(
                                CanvasLayer(
                                    id = lId,
                                    name = lObj.optString("name", "Capa ${l + 1}"),
                                    visible = lObj.optBoolean("visible", true),
                                    locked = lObj.optBoolean("locked", false)
                                )
                            )
                        }
                    }
                    val resolvedLayers = parsedLayers.ifEmpty {
                        listOf(CanvasLayer(id = DocumentPage.DEFAULT_LAYER_ID, name = "Capa 1"))
                    }
                    val activeLayerId = pObj.optString("activeLayerId")
                        .takeIf { cand -> resolvedLayers.any { it.id == cand } }
                        ?: resolvedLayers.last().id
                    parsedPages.add(
                        DocumentPage(
                            id = pObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            strokes = parseStrokesArray(pObj.optJSONArray("strokes") ?: JSONArray()),
                            images = parsedImages,
                            layers = resolvedLayers,
                            activeLayerId = activeLayerId,
                            template = pTpl,
                            templateSpacing = pSpc,
                            templateColorArgb = pObj.optLong("templateColor", DocumentPage.DEFAULT_TEMPLATE_COLOR_ARGB),
                            templateOpacity = pObj.optDouble("templateOpacity", 0.75).toFloat(),
                            pageWidthPx = pObj.optDouble("pageWidth", 0.0).toFloat(),
                            pageHeightPx = pObj.optDouble("pageHeight", 0.0).toFloat()
                        )
                    )
                }
            }

            DecodedInkPayload(
                drawingId = root.optString("id").takeIf { it.isNotBlank() },
                title = root.optString("title").takeIf { it.isNotBlank() },
                template = template,
                templateSpacing = spacing,
                strokes = strokes,
                canvasWidth = root.optDouble("width", 1200.0).toFloat(),
                canvasHeight = root.optDouble("height", 1600.0).toFloat(),
                pages = parsedPages
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodePngWithMetadata(bitmap: Bitmap, jsonPayload: String): ByteArray {
        val rawBaos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, rawBaos)
        val rawPng = rawBaos.toByteArray()
        return injectZtxtChunk(rawPng, CHUNK_KEYWORD, jsonPayload)
    }

    fun injectZtxtChunk(pngBytes: ByteArray, keyword: String, text: String): ByteArray {
        if (pngBytes.size < 8 || !pngBytes.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)) {
            return pngBytes
        }
        val out = ByteArrayOutputStream(pngBytes.size + text.length)
        out.write(PNG_SIGNATURE)

        val ztxtChunkData = buildZtxtData(keyword, text)
        var offset = 8
        var inserted = false

        while (offset + 12 <= pngBytes.size) {
            val length = ByteBuffer.wrap(pngBytes, offset, 4).int
            val typeBytes = pngBytes.copyOfRange(offset + 4, offset + 8)
            val type = String(typeBytes, Charsets.US_ASCII)
            val totalChunkLen = 12 + length
            if (length < 0 || offset + totalChunkLen > pngBytes.size) break

            if (type == "IEND" && !inserted) {
                writeChunk(out, "zTXt".toByteArray(Charsets.US_ASCII), ztxtChunkData)
                inserted = true
            }
            // Strip older inknote chunks if re-saving
            val isOldInknoteChunk = (type == "zTXt" || type == "tEXt") &&
                startsWithKeyword(pngBytes, offset + 8, length, keyword)
            if (!isOldInknoteChunk) {
                out.write(pngBytes, offset, totalChunkLen)
            }
            offset += totalChunkLen
        }

        if (!inserted) {
            writeChunk(out, "zTXt".toByteArray(Charsets.US_ASCII), ztxtChunkData)
        }
        return out.toByteArray()
    }

    fun extractPayload(inputStream: InputStream): DecodedInkPayload? {
        return extractPayload(inputStream.readBytes())
    }

    fun extractPayload(pngBytes: ByteArray): DecodedInkPayload? {
        if (pngBytes.size < 8 || !pngBytes.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)) {
            return null
        }
        var offset = 8
        while (offset + 12 <= pngBytes.size) {
            val length = ByteBuffer.wrap(pngBytes, offset, 4).int
            if (length < 0 || offset + 12 + length > pngBytes.size) break
            val type = String(pngBytes, offset + 4, 4, Charsets.US_ASCII)
            val dataStart = offset + 8

            if (type == "zTXt") {
                val payload = parseZtxtData(pngBytes, dataStart, length)
                if (payload != null) {
                    return deserializePayload(payload)
                }
            } else if (type == "tEXt") {
                val payload = parseTextData(pngBytes, dataStart, length)
                if (payload != null) {
                    return deserializePayload(payload)
                }
            } else if (type == "IEND") {
                break
            }
            offset += 12 + length
        }
        return null
    }

    private fun startsWithKeyword(bytes: ByteArray, start: Int, len: Int, keyword: String): Boolean {
        val kwBytes = keyword.toByteArray(Charsets.ISO_8859_1)
        if (len <= kwBytes.size) return false
        for (i in kwBytes.indices) {
            if (bytes[start + i] != kwBytes[i]) return false
        }
        return bytes[start + kwBytes.size] == 0.toByte()
    }

    private fun buildZtxtData(keyword: String, text: String): ByteArray {
        val kwBytes = keyword.toByteArray(Charsets.ISO_8859_1)
        val rawText = text.toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(rawText)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            compressed.write(buf, 0, count)
        }
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(kwBytes)
        out.write(0) // Null separator
        out.write(0) // Compression method 0 (deflate)
        out.write(compressed.toByteArray())
        return out.toByteArray()
    }

    private fun parseZtxtData(bytes: ByteArray, start: Int, len: Int): String? {
        var nullIdx = -1
        for (i in start until start + len) {
            if (bytes[i] == 0.toByte()) {
                nullIdx = i
                break
            }
        }
        if (nullIdx <= start || nullIdx + 2 > start + len) return null
        val kw = String(bytes, start, nullIdx - start, Charsets.ISO_8859_1)
        if (kw != CHUNK_KEYWORD) return null
        val compressionMethod = bytes[nullIdx + 1].toInt()
        if (compressionMethod != 0) return null

        val compressedStart = nullIdx + 2
        val compressedLen = (start + len) - compressedStart
        val inflater = Inflater()
        inflater.setInput(bytes, compressedStart, compressedLen)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        return try {
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0 && inflater.needsInput()) break
                out.write(buf, 0, count)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun parseTextData(bytes: ByteArray, start: Int, len: Int): String? {
        var nullIdx = -1
        for (i in start until start + len) {
            if (bytes[i] == 0.toByte()) {
                nullIdx = i
                break
            }
        }
        if (nullIdx <= start) return null
        val kw = String(bytes, start, nullIdx - start, Charsets.ISO_8859_1)
        if (kw != CHUNK_KEYWORD) return null
        return String(bytes, nullIdx + 1, (start + len) - (nullIdx + 1), Charsets.UTF_8)
    }

    private fun writeChunk(out: ByteArrayOutputStream, typeBytes: ByteArray, data: ByteArray) {
        out.write(ByteBuffer.allocate(4).putInt(data.size).array())
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        out.write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
    }
}
