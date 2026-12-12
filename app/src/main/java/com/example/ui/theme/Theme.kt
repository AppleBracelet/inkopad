package com.example.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import com.example.model.AppLanguage
import com.example.model.AppThemeMode

/**
 * Zero-animation Indication used in E-Ink mode so tapping tool buttons, colors, and sizes
 * produces crisp 1-frame state updates with ZERO 300ms animated ripple flashes/flicker.
 */
private object NoOpIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            drawContent()
        }
    }

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

data class EInkStyleConfig(
    val eInkOptimized: Boolean = true,
    val highContrast: Boolean = false,
    val monochromeMode: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT
)

val LocalEInkStyle = staticCompositionLocalOf { EInkStyleConfig() }

private val StandardPaperColorScheme = lightColorScheme(
    primary = CobaltAccent,
    onPrimary = PaperSurface,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = InkBlack,
    secondary = InkBlack,
    onSecondary = PaperSurface,
    secondaryContainer = PaperSurfaceVariant,
    onSecondaryContainer = InkBlack,
    tertiary = ApproveGreen,
    onTertiary = PaperSurface,
    background = PaperBackground,
    onBackground = InkBlack,
    surface = PaperSurface,
    onSurface = InkBlack,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkMuted,
    outline = HairlineOutline,
    error = DiscardRed,
    onError = PaperSurface
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0B1220),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFFE5E7EB),
    onSecondary = Color(0xFF111827),
    secondaryContainer = Color(0xFF1F2937),
    onSecondaryContainer = Color(0xFFF3F4F6),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF052E16),
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF334155),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF475569),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

private val HighContrastEInkColorScheme = lightColorScheme(
    primary = HighContrastBlack,
    onPrimary = HighContrastWhite,
    primaryContainer = HighContrastBlack,
    onPrimaryContainer = HighContrastWhite,
    secondary = HighContrastBlack,
    onSecondary = HighContrastWhite,
    secondaryContainer = HighContrastWhite,
    onSecondaryContainer = HighContrastBlack,
    tertiary = HighContrastBlack,
    onTertiary = HighContrastWhite,
    background = HighContrastWhite,
    onBackground = HighContrastBlack,
    surface = HighContrastWhite,
    onSurface = HighContrastBlack,
    surfaceVariant = HighContrastWhite,
    onSurfaceVariant = HighContrastBlack,
    outline = HighContrastBlack,
    error = HighContrastBlack,
    onError = HighContrastWhite
)

private val MonochromeEInkColorScheme = lightColorScheme(
    primary = Color(0xFF1F1F1F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E5E5),
    onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFF333333),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEEEEE),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF222222),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F7F7),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFEFEFEF),
    onSurfaceVariant = Color(0xFF4A4A4A),
    outline = Color(0xFF666666),
    error = Color(0xFF111111),
    onError = Color(0xFFFFFFFF)
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InkNoteTheme(
    eInkOptimized: Boolean = true,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    monochromeMode: Boolean = false,
    language: AppLanguage = AppLanguage.SPANISH,
    content: @Composable () -> Unit
) {
    val highContrast = themeMode == AppThemeMode.EINK_HIGH_CONTRAST
    val colorScheme = when {
        highContrast -> HighContrastEInkColorScheme
        monochromeMode -> MonochromeEInkColorScheme
        themeMode == AppThemeMode.DARK -> DarkColorScheme
        else -> StandardPaperColorScheme
    }

    CompositionLocalProvider(
        LocalEInkStyle provides EInkStyleConfig(
            eInkOptimized = eInkOptimized,
            highContrast = highContrast,
            monochromeMode = monochromeMode,
            themeMode = themeMode
        ),
        LocalStrings provides stringsFor(language)
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = InkNoteTypography
        ) {
            if (eInkOptimized) {
                CompositionLocalProvider(
                    LocalIndication provides NoOpIndication,
                    LocalRippleConfiguration provides null,
                    LocalOverscrollConfiguration provides null,
                    content = content
                )
            } else {
                content()
            }
        }
    }
}
