package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.codec.PngVectorCodec
import com.example.model.BrushDefinition
import com.example.model.BrushKind
import com.example.model.BuiltInBrushes
import com.example.model.DocumentPage
import com.example.model.HighlighterTip
import com.example.model.InkStroke
import com.example.model.PageImage
import com.example.model.PaperTemplate
import com.example.model.PenStyle
import com.example.model.StrokePoint
import com.example.model.TemplateSpacing
import com.example.ui.canvas.InkStrokeRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appNameMatchesInkopad() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Inkopad", appName)
    }

    @Test
    fun pngVectorCodec_preservesCalligraphyAndEditableStrokes() {
        val samplePng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
        )
        val strokes = listOf(
            InkStroke(
                id = "s1",
                points = listOf(StrokePoint(12.5f, 24.0f, 0.75f), StrokePoint(80.25f, 95.5f, 0.9f)),
                colorArgb = 0xFF1D4ED8L,
                widthDp = 6.5f,
                usePressure = true,
                penStyle = PenStyle.CALLIGRAPHY,
                nibAngleDeg = 55f
            )
        )
        val json = PngVectorCodec.serializePayload(
            drawingId = "doc-123",
            title = "Caligrafia Obsidian",
            template = PaperTemplate.GRID,
            templateSpacing = TemplateSpacing.COMPACT,
            strokes = strokes,
            canvasWidth = 1080f,
            canvasHeight = 1440f
        )
        val encoded = PngVectorCodec.injectZtxtChunk(samplePng, "inknote-v1", json)
        val decoded = PngVectorCodec.extractPayload(encoded)

        assertNotNull(decoded)
        assertEquals(PenStyle.CALLIGRAPHY, decoded!!.strokes[0].penStyle)
        assertEquals(55f, decoded.strokes[0].nibAngleDeg, 0.01f)
        assertEquals(0xFF1D4ED8L, decoded.strokes[0].colorArgb)
        assertNull(PngVectorCodec.extractPayload(samplePng))
    }

    @Test
    fun freeformLasso_selectsOnlyStrokesInsidePolygon() {
        val lassoPolygon = listOf(
            StrokePoint(0f, 0f),
            StrokePoint(100f, 0f),
            StrokePoint(100f, 100f),
            StrokePoint(0f, 100f)
        )
        val insideStroke = InkStroke(
            id = "inside",
            points = listOf(StrokePoint(25f, 25f), StrokePoint(50f, 50f), StrokePoint(75f, 75f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )
        val outsideStroke = InkStroke(
            id = "outside",
            points = listOf(StrokePoint(150f, 150f), StrokePoint(200f, 200f)),
            colorArgb = 0xFF111111L,
            widthDp = 4f
        )

        assertTrue(InkStrokeRenderer.isStrokeInsideLasso(insideStroke, lassoPolygon))
        assertFalse(InkStrokeRenderer.isStrokeInsideLasso(outsideStroke, lassoPolygon))
    }

    @Test
    fun dockCalligraphyFreeformSelectorAndZoomControlsWork() {
        composeTestRule.onNodeWithTag("tool_pen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tool_eraser").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tool_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("action_undo").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("action_redo").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("viewport_zoom_bar").performScrollTo().assertIsDisplayed()

        // Open pen popover and switch to Calligraphy
        composeTestRule.onNodeWithTag("tool_pen").performClick()
        composeTestRule.onNodeWithTag("pen_config_popover").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pen_style_pen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pen_style_calligraphy").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("nib_angle_40").assertIsDisplayed()

        // Activate selector and verify Freeform (Forma libre) & Rectangle switcher
        composeTestRule.onNodeWithTag("tool_selector").performClick()
        composeTestRule.onNodeWithTag("selector_mode_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("selector_mode_lasso").assertIsDisplayed()
        composeTestRule.onNodeWithTag("selector_mode_rectangle").assertIsDisplayed()

        // Test zoom controls (now in top navigation strip)
        composeTestRule.onNodeWithTag("zoom_in_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("zoom_reset_button").performScrollTo().performClick()
    }

    @Test
    fun performanceHudAndLowLatencySettingsToggleSafely() {
        composeTestRule.onNodeWithTag("library_button").performClick()
        composeTestRule.onNodeWithTag("engine_mode_auto").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_mode_direct_surface").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_mode_bigme_native").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("switch_motion_prediction").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("switch_performance_hud").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("bigme_probe_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("performance_hud").assertExists()
    }

    @Test
    fun phase3ToolsMultiPageTapColorGridAndPartialEraserWork() {
        // Pencil + "Figura 1" hue bar + 2D spectrum shade grid (no sliders!) inside Pen popover
        composeTestRule.onNodeWithTag("tool_pen").performClick()
        composeTestRule.onNodeWithTag("pen_style_pencil").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("customize_color_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("figura1_hue_bar").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("hue_family_cyan").performClick()
        composeTestRule.onNodeWithTag("spectrum_shade_grid").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectrum_shade_cyan_1_1").performClick()

        // Highlighter popover + Rectangular tip + Figura 1 spectrum color picker
        composeTestRule.onNodeWithTag("tool_highlighter").performClick()
        composeTestRule.onNodeWithTag("tool_highlighter").performClick()
        composeTestRule.onNodeWithTag("highlighter_config_popover").assertIsDisplayed()
        composeTestRule.onNodeWithTag("highlighter_tip_rectangular").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("highlighter_customize_color_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("figura1_hue_bar").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("hue_family_pink").performClick()
        composeTestRule.onNodeWithTag("spectrum_shade_pink_1_0").performClick()

        // Eraser popover: Partial + Lasso Area modes
        composeTestRule.onNodeWithTag("tool_eraser").performClick()
        composeTestRule.onNodeWithTag("tool_eraser").performClick()
        composeTestRule.onNodeWithTag("eraser_mode_partial_segment").assertIsDisplayed()
        composeTestRule.onNodeWithTag("eraser_mode_lasso_area").assertIsDisplayed().performClick()

        // Import image button in top toolbar
        composeTestRule.onNodeWithTag("action_import_image").performScrollTo().assertIsDisplayed()

        // Dotted template & expandable canvas
        composeTestRule.onNodeWithTag("action_templates").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("template_dotted").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("expand_canvas_height_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("action_templates").performScrollTo().performClick()

        // Multi-page controls (now in top bar): starts at 1 page, adding page updates bar
        composeTestRule.onNodeWithTag("page_navigation_bar").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("page_add_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("page_prev_button").performScrollTo().assertIsDisplayed().performClick()

        // Approve dialog exposes 1-tap Obsidian Vault linking so edits overwrite in place without duplicates
        composeTestRule.onNodeWithTag("approve_button").performClick()
        composeTestRule.onNodeWithTag("target_obsidian").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("dialog_link_obsidian_vault_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_embed_share_button").assertIsDisplayed()
    }

    @Test
    fun libraryHasRecoverableTrashTab() {
        composeTestRule.onNodeWithTag("library_button").performClick()
        composeTestRule.onNodeWithTag("sheet_tab_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_tab_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_tab_2").assertIsDisplayed().performClick()
    }

    @Test
    fun phase5SyncthingSettingsAndVersionHistoryUiWork() {
        composeTestRule.onNodeWithTag("status_sync_badge_chip").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_button").performClick()
        composeTestRule.onNodeWithTag("pick_syncthing_folder_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_tab_1").performClick()
        composeTestRule.onNodeWithTag("open_version_history_button").assertIsDisplayed().performClick()
    }

    @Test
    fun phase6ManifestResolvesInkopadEditDeepLink() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("inkopad://edit?id=doc-1&file=Nota.png"))
        val resolved = context.packageManager.resolveActivity(intent, 0)
        assertNotNull("Expected MainActivity to resolve inkopad://edit deep link", resolved)
        assertEquals(MainActivity::class.java.name, resolved!!.activityInfo.name)
    }

    @Test
    fun phase7ArtisticBrushesToolbarSizeMonochromeAndSvgExportWork() {
        // Artistic Sketchbook Brushes button right next to Highlighter
        composeTestRule.onNodeWithTag("tool_brush").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("tool_brush").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("brush_config_popover").assertIsDisplayed()
        composeTestRule.onNodeWithTag("brush_style_watercolor").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("brush_style_charcoal").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("brush_customize_color_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("figura1_hue_bar").performScrollTo().assertIsDisplayed()

        // Approve dialog exposes direct editable SVG export
        composeTestRule.onNodeWithTag("approve_button").performClick()
        composeTestRule.onNodeWithTag("export_editable_svg_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("target_joplin").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("copy_edit_deeplink_button").assertIsDisplayed()

        // Settings: Monochrome E-Ink toggle & Toolbar Size presets
        composeTestRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.onNodeWithTag("library_button").performClick()
        composeTestRule.onNodeWithTag("switch_monochrome_mode").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("toolbar_size_compact").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("toolbar_size_large").performScrollTo().assertIsDisplayed().performClick()
    }

    @Test
    fun topBarRemovesRedundantChipsAndSupportsLayersAndEnglishUi() {
        // 1. Verify redundant "Stylus" and "E-Ink Alto Contraste" chips are removed from the top bar
        composeTestRule.onNodeWithTag("status_touch_mode_chip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("status_contrast_chip").assertDoesNotExist()

        // 2. Layers panel: add layer, hide/show, lock/unlock, reorder down
        composeTestRule.onNodeWithTag("status_layers_chip").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("layers_popover").assertIsDisplayed()
        composeTestRule.onNodeWithTag("add_layer_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("layer_toggle_visible_1").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("layer_toggle_lock_1").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("layer_move_down_1").assertIsDisplayed().performClick()

        // Close layers popover and switch UI language to English
        composeTestRule.onNodeWithTag("status_layers_chip").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("library_button").performClick()
        composeTestRule.onNodeWithTag("language_english").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Settings").assertIsDisplayed()

        // Switch back to Spanish so DataStore remains clean for subsequent tests
        composeTestRule.onNodeWithTag("language_spanish").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Ajustes").assertIsDisplayed()
    }

    @Test
    fun codecV2_preservesMultiplePagesHighlighterAndDottedTemplate() {
        val samplePng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
        )
        val page1 = DocumentPage(
            id = "p1",
            strokes = listOf(
                InkStroke(
                    id = "h1",
                    points = listOf(StrokePoint(10f, 10f), StrokePoint(90f, 10f)),
                    colorArgb = 0xFFFACC15L,
                    widthDp = 16f,
                    usePressure = false,
                    opacity = 0.35f,
                    isHighlighter = true,
                    highlighterTip = HighlighterTip.RECTANGULAR
                ),
                InkStroke(
                    id = "pencil-1",
                    points = listOf(StrokePoint(15f, 40f), StrokePoint(85f, 60f)),
                    colorArgb = 0xFF333333L,
                    widthDp = 3.5f,
                    penStyle = PenStyle.PENCIL
                )
            ),
            images = listOf(
                PageImage(
                    id = "img-1",
                    localFilePath = "/data/assets/img-1.png",
                    x = 50f,
                    y = 80f,
                    width = 300f,
                    height = 200f
                )
            ),
            template = PaperTemplate.DOTTED,
            templateSpacing = TemplateSpacing.WIDE,
            pageWidthPx = 1200f,
            pageHeightPx = 2200f
        )
        val page2 = DocumentPage(
            id = "p2",
            strokes = listOf(
                InkStroke(
                    id = "s2",
                    points = listOf(StrokePoint(20f, 30f), StrokePoint(80f, 90f)),
                    colorArgb = 0xFF111111L,
                    widthDp = 4f
                )
            ),
            template = PaperTemplate.GRID,
            templateSpacing = TemplateSpacing.STANDARD
        )

        val json = PngVectorCodec.serializePayload(
            drawingId = "multi-doc",
            title = "Diagrama Multipagina",
            template = page1.template,
            templateSpacing = page1.templateSpacing,
            strokes = page1.strokes,
            canvasWidth = 1200f,
            canvasHeight = 2200f,
            pages = listOf(page1, page2)
        )
        val encoded = PngVectorCodec.injectZtxtChunk(samplePng, "inknote-v1", json)
        val decoded = PngVectorCodec.extractPayload(encoded)

        assertNotNull(decoded)
        assertEquals(2, decoded!!.pages.size)
        assertEquals(PaperTemplate.DOTTED, decoded.pages[0].template)
        assertTrue(decoded.pages[0].strokes[0].isHighlighter)
        assertEquals(HighlighterTip.RECTANGULAR, decoded.pages[0].strokes[0].highlighterTip)
        assertEquals(PenStyle.PENCIL, decoded.pages[0].strokes[1].penStyle)
        assertEquals(1, decoded.pages[0].images.size)
        assertEquals("/data/assets/img-1.png", decoded.pages[0].images[0].localFilePath)
        assertEquals(0.35f, decoded.pages[0].strokes[0].opacity, 0.01f)
        assertEquals(2200f, decoded.pages[0].pageHeightPx, 0.5f)
        assertEquals("s2", decoded.pages[1].strokes[0].id)
    }

    @Test
    fun brushEngineV1_preserves11BrushSnapshotAndTiltThroughCodec() {
        val watercolor = BuiltInBrushes.forKind(BrushKind.WATERCOLOR).copy(
            baseSizeDp = 22f,
            colorArgb = 0xFF0E7490L,
            tiltSensitivity = 0.65f
        )
        val stroke = InkStroke(
            id = "art-wc-1",
            points = listOf(
                StrokePoint(10f, 20f, pressure = 0.5f, tilt = 0.45f, orientation = 1.1f, timestampMs = 100L),
                StrokePoint(90f, 65f, pressure = 0.9f, tilt = 0.55f, orientation = 1.2f, timestampMs = 116L)
            ),
            colorArgb = watercolor.colorArgb,
            widthDp = watercolor.baseSizeDp,
            opacity = watercolor.opacity,
            brushSnapshot = watercolor,
            brushEngineVersion = BrushDefinition.CURRENT_ENGINE_VERSION
        )
        val json = PngVectorCodec.serializePayload(
            drawingId = "art-doc",
            title = "Acuarela",
            template = PaperTemplate.BLANK,
            templateSpacing = TemplateSpacing.STANDARD,
            strokes = listOf(stroke),
            canvasWidth = 1000f,
            canvasHeight = 1400f
        )
        val decoded = PngVectorCodec.deserializePayload(json)
        assertNotNull(decoded)
        val restored = decoded!!.strokes.first()
        val snap = restored.brushSnapshot
        assertNotNull(snap)
        assertEquals(BrushKind.WATERCOLOR, snap!!.kind)
        assertEquals(22f, snap.baseSizeDp, 0.01f)
        assertEquals(0.65f, snap.tiltSensitivity, 0.01f)
        assertEquals(0.45f, restored.points[0].tilt, 0.01f)
        assertEquals(116L, restored.points[1].timestampMs)
    }
}
