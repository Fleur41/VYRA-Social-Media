package com.vyra.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Brand colours that stay the same in both themes. White text on [Action] passes WCAG AA. */
object VyraColors {
    val Violet = Color(0xFF6C3AF3)
    val Verified = Color(0xFF2F8CFF)

    /** Something that worked or is on: this device, a download that is ready. Readable on light and dark. */
    val Success = Color(0xFF22B35E)
    val Action = Brush.horizontalGradient(listOf(Color(0xFF7C35F0), Color(0xFF501CEA)))
    val Night = Brush.verticalGradient(listOf(Color(0xFF151434), Color(0xFF05071A)))

    /** Magenta to violet to blue: unseen story rings and the wordmark on Home. */
    val Spectrum = listOf(Color(0xFFC03AF3), Violet, Verified)
}

private val Dark = darkColorScheme(
    primary = Color(0xFFB39DFF),
    onPrimary = Color(0xFF1D0A5C),
    primaryContainer = Color(0xFF3A22A0),
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Color(0xFF8FB4FF),
    onSecondary = Color(0xFF06245C),
    secondaryContainer = Color(0xFF232759),
    onSecondaryContainer = Color(0xFFDDE1FF),
    tertiary = Color(0xFFF29BFF),
    onTertiary = Color(0xFF4B0A58),
    background = Color(0xFF05071A),
    onBackground = Color(0xFFF2F2FC),
    surface = Color(0xFF05071A),
    onSurface = Color(0xFFF2F2FC),
    surfaceVariant = Color(0xFF1A1D42),
    onSurfaceVariant = Color(0xFFB6B8D6),
    surfaceContainerLowest = Color(0xFF020316),
    surfaceContainerLow = Color(0xFF0A0C24),
    surfaceContainer = Color(0xFF0E1130),
    surfaceContainerHigh = Color(0xFF161940),
    surfaceContainerHighest = Color(0xFF1E2250),
    outline = Color(0xFF7478A6),
    outlineVariant = Color(0xFF2A2E5C),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF5C0014),
)

private val Light = lightColorScheme(
    primary = Color(0xFF501CEA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7DEFF),
    onPrimaryContainer = Color(0xFF1D0A5C),
    secondary = Color(0xFF2A56C6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E4FA),
    onSecondaryContainer = Color(0xFF15183A),
    tertiary = Color(0xFF9A2BB0),
    onTertiary = Color.White,
    background = Color(0xFFFBFBFF),
    onBackground = Color(0xFF0D0F24),
    surface = Color(0xFFFBFBFF),
    onSurface = Color(0xFF0D0F24),
    surfaceVariant = Color(0xFFE9EAF9),
    onSurfaceVariant = Color(0xFF53567A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F5FD),
    surfaceContainer = Color(0xFFF0F0FB),
    surfaceContainerHigh = Color(0xFFE9EAF9),
    surfaceContainerHighest = Color(0xFFE1E2F4),
    outline = Color(0xFF777A9E),
    outlineVariant = Color(0xFFD5D7EC),
    error = Color(0xFFC0142F),
    onError = Color.White,
)

private val Type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val Corners = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun VyraTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = Type,
        shapes = Corners,
        content = content,
    )
}
