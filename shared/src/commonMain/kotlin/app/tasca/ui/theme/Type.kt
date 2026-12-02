package app.tasca.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * iPhone-like type: sizes from Apple's text styles (17 body, 15 secondary, 13 footnote, 11 tab labels), tracking that
 * tightens as the size grows and never opens up on small text, and tabular digits so amounts line up in a list.
 */
private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp, fontFeatureSettings = "tnum")

internal val TascaTypography = Typography(
    displayLarge = style(48, 52, FontWeight.Bold, -1.0),
    displayMedium = style(40, 46, FontWeight.Bold, -0.9),
    displaySmall = style(36, 42, FontWeight.Bold, -0.8),
    headlineLarge = style(34, 40, FontWeight.Bold, -0.7),
    headlineMedium = style(28, 34, FontWeight.Bold, -0.5),
    headlineSmall = style(24, 30, FontWeight.Bold, -0.4),
    titleLarge = style(22, 28, FontWeight.SemiBold, -0.3),
    titleMedium = style(17, 22, FontWeight.SemiBold, -0.2),
    titleSmall = style(15, 20, FontWeight.SemiBold, -0.1),
    bodyLarge = style(17, 22, FontWeight.Normal, -0.2),
    bodyMedium = style(15, 20, FontWeight.Normal, -0.1),
    bodySmall = style(13, 18, FontWeight.Normal, 0.0),
    labelLarge = style(15, 20, FontWeight.Medium, -0.1),
    labelMedium = style(13, 18, FontWeight.Medium, 0.0),
    labelSmall = style(11, 14, FontWeight.Medium, 0.1),
)
