package dev.nura.app.field.sync.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.nura.app.field.sync.R

/** Inter: the Ember system typeface, neutral and highly legible at small sizes in the field. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private val Base = Typography()

private fun TextStyle.i(weight: FontWeight, spacing: Float? = null) = copy(
    fontFamily = Inter,
    fontWeight = weight,
    letterSpacing = spacing?.sp ?: letterSpacing,
)

/**
 * Ember scale: tight, confident headlines (Headline / H1 / H2 in SemiBold-Bold) over Inter Regular
 * body and Inter Medium labels. Large sizes are tracked in so they read as one shape.
 */
val Typography = Typography(
    displayLarge = Base.displayLarge.i(FontWeight.SemiBold, -1.5f),
    displayMedium = Base.displayMedium.i(FontWeight.SemiBold, -1.2f),
    displaySmall = Base.displaySmall.i(FontWeight.SemiBold, -0.9f),
    headlineLarge = Base.headlineLarge.i(FontWeight.SemiBold, -0.8f),
    headlineMedium = Base.headlineMedium.i(FontWeight.SemiBold, -0.6f),
    headlineSmall = Base.headlineSmall.i(FontWeight.SemiBold, -0.4f),
    titleLarge = Base.titleLarge.i(FontWeight.SemiBold, -0.3f),
    titleMedium = Base.titleMedium.i(FontWeight.SemiBold, -0.1f),
    titleSmall = Base.titleSmall.i(FontWeight.SemiBold, 0f),
    bodyLarge = Base.bodyLarge.i(FontWeight.Normal, 0f).copy(lineHeight = 24.sp),
    bodyMedium = Base.bodyMedium.i(FontWeight.Normal, 0f).copy(lineHeight = 20.sp),
    bodySmall = Base.bodySmall.i(FontWeight.Normal, 0f).copy(lineHeight = 17.sp),
    labelLarge = Base.labelLarge.i(FontWeight.Medium, 0f),
    labelMedium = Base.labelMedium.i(FontWeight.Medium, 0.1f),
    labelSmall = Base.labelSmall.i(FontWeight.Medium, 0.2f),
)
