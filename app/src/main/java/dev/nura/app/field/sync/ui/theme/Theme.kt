package dev.nura.app.field.sync.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = BurntSienna,
    onPrimary = White,
    primaryContainer = SiennaTint,
    onPrimaryContainer = OnSiennaTint,
    inversePrimary = TerracottaLight,
    secondary = Charcoal,
    onSecondary = White,
    secondaryContainer = SandyCream,
    onSecondaryContainer = OnSandyCream,
    tertiary = AmberDeep,
    onTertiary = White,
    tertiaryContainer = AmberTint,
    onTertiaryContainer = OnAmberTint,
    background = Paper,
    onBackground = Charcoal,
    surface = Paper,
    onSurface = Charcoal,
    surfaceVariant = PaperHigh,
    onSurfaceVariant = WarmGrayInk,
    surfaceTint = Color.Transparent,
    inverseSurface = Charcoal,
    inverseOnSurface = SandyCream,
    error = ErrorLight,
    onError = White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    surfaceBright = White,
    surfaceDim = PaperHighest,
    surfaceContainerLowest = White,
    surfaceContainerLow = PaperLow,
    surfaceContainer = PaperContainer,
    surfaceContainerHigh = PaperHigh,
    surfaceContainerHighest = PaperHighest,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    scrim = Color.Black,
)

private val DarkColorScheme = darkColorScheme(
    primary = TerracottaLight,
    onPrimary = OnTerracottaLight,
    primaryContainer = SiennaNight,
    onPrimaryContainer = OnSiennaNight,
    inversePrimary = BurntSienna,
    secondary = SandNight,
    onSecondary = OnSandNight,
    secondaryContainer = SandContainerNight,
    onSecondaryContainer = SandyCream,
    tertiary = Amber,
    onTertiary = OnAmber,
    tertiaryContainer = AmberNight,
    onTertiaryContainer = OnAmberNight,
    background = Ember900,
    onBackground = CreamInk,
    surface = Ember900,
    onSurface = CreamInk,
    surfaceVariant = Ember750,
    onSurfaceVariant = CreamInkMuted,
    surfaceTint = Color.Transparent,
    inverseSurface = CreamInk,
    inverseOnSurface = Ember850,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    surfaceBright = Ember700,
    surfaceDim = Ember950,
    surfaceContainerLowest = Ember950,
    surfaceContainerLow = Ember850,
    surfaceContainer = Ember800,
    surfaceContainerHigh = Ember750,
    surfaceContainerHighest = Ember700,
    outline = OutlineDark,
    outlineVariant = Ember600,
    scrim = Color.Black,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Colours outside the Material scheme: brand header, card surface and semantic status tones. */
@Immutable
data class ExtendedColors(
    /** Flat Burnt Sienna field behind brand headers (sign-in, home). */
    val header: Color,
    val onHeader: Color,
    /** Logo tile on the header and the icon inside it. */
    val brandMark: Color,
    val onBrandMark: Color,
    /** Card surface. Always equal to a surfaceContainer* role so `contentColorFor` resolves to onSurface. */
    val card: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    /** Neutral status colour (leave, inactive). */
    val neutral: Color,
)

private val LightExtended = ExtendedColors(
    header = BurntSienna,
    onHeader = White,
    brandMark = White,
    onBrandMark = BurntSienna,
    card = White,
    success = SuccessLight,
    successContainer = SuccessContainerLight,
    onSuccessContainer = OnSuccessContainerLight,
    warning = AmberDeep,
    warningContainer = AmberTint,
    onWarningContainer = OnAmberTint,
    neutral = WarmGrayInk,
)

private val DarkExtended = ExtendedColors(
    header = HeaderNight,
    onHeader = White,
    brandMark = SandyCream,
    onBrandMark = HeaderNight,
    card = Ember800,
    success = SuccessDark,
    successContainer = SuccessContainerDark,
    onSuccessContainer = OnSuccessContainerDark,
    warning = Amber,
    warningContainer = AmberNight,
    onWarningContainer = OnAmberNight,
    neutral = CreamInkMuted,
)

val LocalExtendedColors = staticCompositionLocalOf { LightExtended }

object FieldSyncColors {
    val extended: ExtendedColors
        @Composable get() = LocalExtendedColors.current
}

@Composable
fun FieldSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    CompositionLocalProvider(LocalExtendedColors provides if (darkTheme) DarkExtended else LightExtended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
        ) {
            // Compose defaults LocalContentColor to black; text drawn outside a Surface (screens that
            // paint their own background) would be invisible in dark mode without this.
            CompositionLocalProvider(LocalContentColor provides colorScheme.onBackground, content = content)
        }
    }
}
