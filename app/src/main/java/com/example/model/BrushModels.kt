package com.example.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The 11 built-in writing and artistic brush families supported by Inkopad's modular brush engine.
 */
enum class BrushKind(
    val labelEs: String,
    val labelEn: String,
    val shortLabelEs: String,
    val shortLabelEn: String,
    val descriptionEs: String,
    val descriptionEn: String,
    val supportsFastIonPreview: Boolean
) {
    BALLPOINT_PEN(
        "Bolígrafo", "Ballpoint Pen", "Bolígrafo", "Ballpoint",
        "Trazo limpio y preciso de tinta seca", "Crisp oil-ink precision stroke", true
    ),
    FOUNTAIN_PEN(
        "Pluma estilográfica", "Fountain Pen", "Estilográfica", "Fountain",
        "Flujo expresivo con puntas finas y variación por presión", "Expressive tapered nib with pressure & speed response", true
    ),
    CALLIGRAPHY_PEN(
        "Pluma caligráfica", "Calligraphy Pen", "Caligráfica", "Calligraphy",
        "Plumilla biselada con ángulo ajustable", "Flat chisel nib with adjustable angle", true
    ),
    INK_BRUSH(
        "Pincel de tinta", "Ink Brush", "Pincel tinta", "Ink Brush",
        "Pincel sumi-e flexible de trazo fino a grueso", "Flexible sumi-e brush from hairline to bold belly", true
    ),
    GRAPHITE_PENCIL(
        "Lápiz de grafito", "Graphite Pencil", "Grafito", "Graphite",
        "Grano de papel fino sensible a presión e inclinación", "Fine paper-tooth graphite with pressure & tilt shading", true
    ),
    COLORED_PENCIL(
        "Lápiz de color", "Colored Pencil", "Lápiz color", "Color Pencil",
        "Textura cerosa suave ideal para superponer capas", "Soft wax-grain pencil for layered shading", false
    ),
    CHARCOAL(
        "Carboncillo", "Charcoal", "Carboncillo", "Charcoal",
        "Textura seca y granulada con bordes orgánicos", "Coarse dry-media grain with organic scatter", false
    ),
    CRAYON(
        "Crayón", "Crayon", "Crayón", "Crayon",
        "Trazo ceroso grueso que respeta los valles del papel", "Heavy waxy texture catching rough paper tooth", false
    ),
    HIGHLIGHTER(
        "Resaltador", "Highlighter", "Resaltador", "Highlighter",
        "Trazo translúcido uniforme sin oscurecer uniones", "Uniform translucent marker without dark joint overlaps", false
    ),
    WATERCOLOR(
        "Acuarela", "Watercolor", "Acuarela", "Watercolor",
        "Lavado translúcido con bordes húmedos sutiles", "Translucent wash with delicate wet-edge darkening", false
    ),
    PASTEL(
        "Pastel", "Pastel", "Pastel", "Pastel",
        "Tiza aterciopelada densa para sombrear suavemente", "Velvety dense chalk for smooth shading", false
    );

    fun toLegacyArtisticStyle(): ArtisticBrushStyle? = when (this) {
        CHARCOAL -> ArtisticBrushStyle.CHARCOAL
        WATERCOLOR -> ArtisticBrushStyle.WATERCOLOR
        INK_BRUSH -> ArtisticBrushStyle.INK_BRUSH
        PASTEL -> ArtisticBrushStyle.SOFT_PASTEL
        else -> null
    }
}

enum class BrushTextureType(val labelEs: String, val labelEn: String) {
    NONE("Sin textura", "None"),
    PAPER_FINE("Papel fino", "Fine paper"),
    WAX_GRAIN("Grano cera", "Wax grain"),
    CHARCOAL_COARSE("Carboncillo", "Coarse grain"),
    CHALK_SOFT("Tiza suave", "Soft chalk"),
    WATERCOLOR_PAPER("Papel húmedo", "Wet paper")
}

/**
 * Versioned, fully serializable brush preset & stroke snapshot definition.
 * Every artistic stroke stores its own [BrushDefinition] snapshot + [engineVersion] so documents
 * remain 100% editable and visually identical across future engine updates.
 */
data class BrushDefinition(
    val id: String = UUID.randomUUID().toString(),
    val engineVersion: Int = CURRENT_ENGINE_VERSION,
    val kind: BrushKind = BrushKind.CHARCOAL,
    val name: String = kind.labelEs,
    val isBuiltIn: Boolean = false,
    val baseSizeDp: Float = 12f,
    val colorArgb: Long = 0xFF1F2937L,
    val opacity: Float = 0.90f,
    val flow: Float = 1.0f,
    val hardness: Float = 0.85f,
    val spacingRatio: Float = 0.16f,
    val nibAngleDeg: Float = 40f,
    val nibAspectRatio: Float = 1.0f,
    val texture: BrushTextureType = BrushTextureType.NONE,
    val textureStrength: Float = 0f,
    val scatter: Float = 0f,
    val pressureSensitivity: Boolean = true,
    val pressureSizeStrength: Float = 0.65f,
    val pressureOpacityStrength: Float = 0f,
    val velocitySensitivity: Float = 0f,
    val tiltSensitivity: Float = 0f,
    val smoothingPercent: Int = 10,
    val stabilizationPercent: Int = 0,
    val taperStartDp: Float = 0f,
    val taperEndDp: Float = 0f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("v", engineVersion)
        put("kind", kind.name)
        put("name", name)
        put("builtIn", isBuiltIn)
        put("size", baseSizeDp.toDouble())
        put("color", colorArgb)
        put("opacity", opacity.toDouble())
        put("flow", flow.toDouble())
        put("hardness", hardness.toDouble())
        put("spacing", spacingRatio.toDouble())
        put("nibAngle", nibAngleDeg.toDouble())
        put("nibAspect", nibAspectRatio.toDouble())
        put("texture", texture.name)
        put("texStrength", textureStrength.toDouble())
        put("scatter", scatter.toDouble())
        put("pressOn", pressureSensitivity)
        put("pressSize", pressureSizeStrength.toDouble())
        put("pressOp", pressureOpacityStrength.toDouble())
        put("velSens", velocitySensitivity.toDouble())
        put("tiltSens", tiltSensitivity.toDouble())
        put("smooth", smoothingPercent)
        put("stab", stabilizationPercent)
        put("taperS", taperStartDp.toDouble())
        put("taperE", taperEndDp.toDouble())
    }

    companion object {
        const val CURRENT_ENGINE_VERSION = 1

        fun fromJson(obj: JSONObject): BrushDefinition? {
            val kindName = obj.optString("kind")
            val kind = BrushKind.entries.firstOrNull { it.name == kindName } ?: return null
            val fallback = BuiltInBrushes.forKind(kind)
            val texName = obj.optString("texture", fallback.texture.name)
            val texture = BrushTextureType.entries.firstOrNull { it.name == texName } ?: fallback.texture
            return BrushDefinition(
                id = obj.optString("id").ifBlank { fallback.id },
                engineVersion = obj.optInt("v", CURRENT_ENGINE_VERSION).coerceAtLeast(1),
                kind = kind,
                name = obj.optString("name").ifBlank { fallback.name },
                isBuiltIn = obj.optBoolean("builtIn", false),
                baseSizeDp = obj.optDouble("size", fallback.baseSizeDp.toDouble()).toFloat().coerceIn(1f, 64f),
                colorArgb = obj.optLong("color", fallback.colorArgb),
                opacity = obj.optDouble("opacity", fallback.opacity.toDouble()).toFloat().coerceIn(0.05f, 1f),
                flow = obj.optDouble("flow", fallback.flow.toDouble()).toFloat().coerceIn(0.1f, 1f),
                hardness = obj.optDouble("hardness", fallback.hardness.toDouble()).toFloat().coerceIn(0.05f, 1f),
                spacingRatio = obj.optDouble("spacing", fallback.spacingRatio.toDouble()).toFloat().coerceIn(0.05f, 0.8f),
                nibAngleDeg = obj.optDouble("nibAngle", fallback.nibAngleDeg.toDouble()).toFloat().coerceIn(0f, 180f),
                nibAspectRatio = obj.optDouble("nibAspect", fallback.nibAspectRatio.toDouble()).toFloat().coerceIn(0.15f, 1f),
                texture = texture,
                textureStrength = obj.optDouble("texStrength", fallback.textureStrength.toDouble()).toFloat().coerceIn(0f, 1f),
                scatter = obj.optDouble("scatter", fallback.scatter.toDouble()).toFloat().coerceIn(0f, 1f),
                pressureSensitivity = obj.optBoolean("pressOn", fallback.pressureSensitivity),
                pressureSizeStrength = obj.optDouble("pressSize", fallback.pressureSizeStrength.toDouble()).toFloat().coerceIn(0f, 1f),
                pressureOpacityStrength = obj.optDouble("pressOp", fallback.pressureOpacityStrength.toDouble()).toFloat().coerceIn(0f, 1f),
                velocitySensitivity = obj.optDouble("velSens", fallback.velocitySensitivity.toDouble()).toFloat().coerceIn(0f, 1f),
                tiltSensitivity = obj.optDouble("tiltSens", fallback.tiltSensitivity.toDouble()).toFloat().coerceIn(0f, 1f),
                smoothingPercent = obj.optInt("smooth", fallback.smoothingPercent).coerceIn(0, 100),
                stabilizationPercent = obj.optInt("stab", fallback.stabilizationPercent).coerceIn(0, 100),
                taperStartDp = obj.optDouble("taperS", fallback.taperStartDp.toDouble()).toFloat().coerceIn(0f, 40f),
                taperEndDp = obj.optDouble("taperE", fallback.taperEndDp.toDouble()).toFloat().coerceIn(0f, 40f)
            )
        }

        fun serializeList(list: List<BrushDefinition>): String {
            val arr = JSONArray()
            for (b in list) arr.put(b.toJson())
            return arr.toString()
        }

        fun deserializeList(json: String?): List<BrushDefinition> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                val out = ArrayList<BrushDefinition>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { fromJson(it) }?.let { out.add(it) }
                }
                out
            }.getOrDefault(emptyList())
        }
    }
}

object BuiltInBrushes {
    const val ID_BALLPOINT = "builtin_ballpoint"
    const val ID_FOUNTAIN = "builtin_fountain"
    const val ID_CALLIGRAPHY = "builtin_calligraphy"
    const val ID_INK_BRUSH = "builtin_ink_brush"
    const val ID_GRAPHITE = "builtin_graphite"
    const val ID_COLORED_PENCIL = "builtin_colored_pencil"
    const val ID_CHARCOAL = "builtin_charcoal"
    const val ID_CRAYON = "builtin_crayon"
    const val ID_HIGHLIGHTER = "builtin_highlighter"
    const val ID_WATERCOLOR = "builtin_watercolor"
    const val ID_PASTEL = "builtin_pastel"

    val ALL: List<BrushDefinition> = listOf(
        BrushDefinition(
            id = ID_BALLPOINT,
            kind = BrushKind.BALLPOINT_PEN,
            name = "Bolígrafo",
            isBuiltIn = true,
            baseSizeDp = 3.0f,
            colorArgb = 0xFF111111L,
            opacity = 0.98f,
            flow = 1.0f,
            hardness = 0.96f,
            spacingRatio = 0.12f,
            nibAngleDeg = 0f,
            nibAspectRatio = 1.0f,
            texture = BrushTextureType.NONE,
            textureStrength = 0f,
            scatter = 0f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.30f,
            pressureOpacityStrength = 0.12f,
            velocitySensitivity = 0.12f,
            tiltSensitivity = 0f,
            smoothingPercent = 0,
            stabilizationPercent = 0,
            taperStartDp = 3f,
            taperEndDp = 4f
        ),
        BrushDefinition(
            id = ID_FOUNTAIN,
            kind = BrushKind.FOUNTAIN_PEN,
            name = "Estilográfica",
            isBuiltIn = true,
            baseSizeDp = 4.5f,
            colorArgb = 0xFF1E3A8AL,
            opacity = 1.0f,
            flow = 1.0f,
            hardness = 0.95f,
            spacingRatio = 0.10f,
            nibAngleDeg = 35f,
            nibAspectRatio = 0.72f,
            texture = BrushTextureType.NONE,
            textureStrength = 0f,
            scatter = 0f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.72f,
            pressureOpacityStrength = 0f,
            velocitySensitivity = 0.32f,
            tiltSensitivity = 0.25f,
            smoothingPercent = 5,
            stabilizationPercent = 0,
            taperStartDp = 7f,
            taperEndDp = 10f
        ),
        BrushDefinition(
            id = ID_CALLIGRAPHY,
            kind = BrushKind.CALLIGRAPHY_PEN,
            name = "Caligráfica",
            isBuiltIn = true,
            baseSizeDp = 8.0f,
            colorArgb = 0xFF111111L,
            opacity = 1.0f,
            flow = 1.0f,
            hardness = 0.98f,
            spacingRatio = 0.08f,
            nibAngleDeg = 40f,
            nibAspectRatio = 0.26f,
            texture = BrushTextureType.NONE,
            textureStrength = 0f,
            scatter = 0f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.40f,
            pressureOpacityStrength = 0f,
            velocitySensitivity = 0.10f,
            tiltSensitivity = 0.20f,
            smoothingPercent = 10,
            stabilizationPercent = 0,
            taperStartDp = 2f,
            taperEndDp = 3f
        ),
        BrushDefinition(
            id = ID_INK_BRUSH,
            kind = BrushKind.INK_BRUSH,
            name = "Pincel tinta",
            isBuiltIn = true,
            baseSizeDp = 11.0f,
            colorArgb = 0xFF111111L,
            opacity = 0.98f,
            flow = 1.0f,
            hardness = 0.92f,
            spacingRatio = 0.10f,
            nibAngleDeg = 0f,
            nibAspectRatio = 1.0f,
            texture = BrushTextureType.NONE,
            textureStrength = 0f,
            scatter = 0f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.92f,
            pressureOpacityStrength = 0.08f,
            velocitySensitivity = 0.45f,
            tiltSensitivity = 0.30f,
            smoothingPercent = 10,
            stabilizationPercent = 5,
            taperStartDp = 12f,
            taperEndDp = 16f
        ),
        BrushDefinition(
            id = ID_GRAPHITE,
            kind = BrushKind.GRAPHITE_PENCIL,
            name = "Grafito",
            isBuiltIn = true,
            baseSizeDp = 4.0f,
            colorArgb = 0xFF27272AL,
            opacity = 0.86f,
            flow = 0.85f,
            hardness = 0.65f,
            spacingRatio = 0.14f,
            nibAngleDeg = 35f,
            nibAspectRatio = 0.78f,
            texture = BrushTextureType.PAPER_FINE,
            textureStrength = 0.75f,
            scatter = 0.08f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.42f,
            pressureOpacityStrength = 0.55f,
            velocitySensitivity = 0.10f,
            tiltSensitivity = 0.75f,
            smoothingPercent = 0,
            stabilizationPercent = 0,
            taperStartDp = 4f,
            taperEndDp = 6f
        ),
        BrushDefinition(
            id = ID_COLORED_PENCIL,
            kind = BrushKind.COLORED_PENCIL,
            name = "Lápiz color",
            isBuiltIn = true,
            baseSizeDp = 6.5f,
            colorArgb = 0xFFDC2626L,
            opacity = 0.82f,
            flow = 0.80f,
            hardness = 0.60f,
            spacingRatio = 0.15f,
            nibAngleDeg = 35f,
            nibAspectRatio = 0.82f,
            texture = BrushTextureType.WAX_GRAIN,
            textureStrength = 0.72f,
            scatter = 0.10f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.38f,
            pressureOpacityStrength = 0.50f,
            velocitySensitivity = 0.08f,
            tiltSensitivity = 0.65f,
            smoothingPercent = 5,
            stabilizationPercent = 0,
            taperStartDp = 4f,
            taperEndDp = 6f
        ),
        BrushDefinition(
            id = ID_CHARCOAL,
            kind = BrushKind.CHARCOAL,
            name = "Carboncillo",
            isBuiltIn = true,
            baseSizeDp = 14.0f,
            colorArgb = 0xFF1F2937L,
            opacity = 0.88f,
            flow = 0.78f,
            hardness = 0.38f,
            spacingRatio = 0.18f,
            nibAngleDeg = 30f,
            nibAspectRatio = 0.65f,
            texture = BrushTextureType.CHARCOAL_COARSE,
            textureStrength = 0.88f,
            scatter = 0.24f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.65f,
            pressureOpacityStrength = 0.48f,
            velocitySensitivity = 0.15f,
            tiltSensitivity = 0.85f,
            smoothingPercent = 10,
            stabilizationPercent = 5,
            taperStartDp = 6f,
            taperEndDp = 8f
        ),
        BrushDefinition(
            id = ID_CRAYON,
            kind = BrushKind.CRAYON,
            name = "Crayón",
            isBuiltIn = true,
            baseSizeDp = 15.0f,
            colorArgb = 0xFFEA580CL,
            opacity = 0.92f,
            flow = 0.86f,
            hardness = 0.48f,
            spacingRatio = 0.16f,
            nibAngleDeg = 25f,
            nibAspectRatio = 0.74f,
            texture = BrushTextureType.WAX_GRAIN,
            textureStrength = 0.90f,
            scatter = 0.16f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.45f,
            pressureOpacityStrength = 0.35f,
            velocitySensitivity = 0.10f,
            tiltSensitivity = 0.60f,
            smoothingPercent = 10,
            stabilizationPercent = 5,
            taperStartDp = 4f,
            taperEndDp = 5f
        ),
        BrushDefinition(
            id = ID_HIGHLIGHTER,
            kind = BrushKind.HIGHLIGHTER,
            name = "Resaltador",
            isBuiltIn = true,
            baseSizeDp = 18.0f,
            colorArgb = 0xFFFACC15L,
            opacity = 0.36f,
            flow = 1.0f,
            hardness = 0.95f,
            spacingRatio = 0.10f,
            nibAngleDeg = 0f,
            nibAspectRatio = 0.60f,
            texture = BrushTextureType.NONE,
            textureStrength = 0f,
            scatter = 0f,
            pressureSensitivity = false,
            pressureSizeStrength = 0f,
            pressureOpacityStrength = 0f,
            velocitySensitivity = 0f,
            tiltSensitivity = 0f,
            smoothingPercent = 5,
            stabilizationPercent = 0,
            taperStartDp = 0f,
            taperEndDp = 0f
        ),
        BrushDefinition(
            id = ID_WATERCOLOR,
            kind = BrushKind.WATERCOLOR,
            name = "Acuarela",
            isBuiltIn = true,
            baseSizeDp = 18.0f,
            colorArgb = 0xFF0284C7L,
            opacity = 0.56f,
            flow = 0.68f,
            hardness = 0.25f,
            spacingRatio = 0.14f,
            nibAngleDeg = 0f,
            nibAspectRatio = 0.92f,
            texture = BrushTextureType.WATERCOLOR_PAPER,
            textureStrength = 0.58f,
            scatter = 0.06f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.68f,
            pressureOpacityStrength = 0.32f,
            velocitySensitivity = 0.18f,
            tiltSensitivity = 0.40f,
            smoothingPercent = 15,
            stabilizationPercent = 5,
            taperStartDp = 8f,
            taperEndDp = 10f
        ),
        BrushDefinition(
            id = ID_PASTEL,
            kind = BrushKind.PASTEL,
            name = "Pastel",
            isBuiltIn = true,
            baseSizeDp = 16.0f,
            colorArgb = 0xFF7C3AEDL,
            opacity = 0.84f,
            flow = 0.74f,
            hardness = 0.30f,
            spacingRatio = 0.16f,
            nibAngleDeg = 20f,
            nibAspectRatio = 0.72f,
            texture = BrushTextureType.CHALK_SOFT,
            textureStrength = 0.82f,
            scatter = 0.18f,
            pressureSensitivity = true,
            pressureSizeStrength = 0.50f,
            pressureOpacityStrength = 0.42f,
            velocitySensitivity = 0.10f,
            tiltSensitivity = 0.80f,
            smoothingPercent = 10,
            stabilizationPercent = 5,
            taperStartDp = 5f,
            taperEndDp = 7f
        )
    )

    fun forKind(kind: BrushKind): BrushDefinition =
        ALL.first { it.kind == kind }

    fun forId(id: String): BrushDefinition? =
        ALL.firstOrNull { it.id == id }

    fun fromLegacyStyle(style: ArtisticBrushStyle): BrushDefinition = when (style) {
        ArtisticBrushStyle.CHARCOAL -> forKind(BrushKind.CHARCOAL)
        ArtisticBrushStyle.WATERCOLOR -> forKind(BrushKind.WATERCOLOR)
        ArtisticBrushStyle.INK_BRUSH -> forKind(BrushKind.INK_BRUSH)
        ArtisticBrushStyle.SOFT_PASTEL -> forKind(BrushKind.PASTEL)
    }
}
