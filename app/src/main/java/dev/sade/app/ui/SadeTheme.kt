package dev.sade.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.sade.app.R

val Editorial = FontFamily(Font(R.font.cormorant))
val Humanist = FontFamily(Font(R.font.hanken))
private val Paper = lightColorScheme(
    primary = Color(0xFF657350), onPrimary = Color(0xFFFAF8F1),
    primaryContainer = Color(0xFFE6E9DD), onPrimaryContainer = Color(0xFF45503A),
    background = Color(0xFFF5F2EA), onBackground = Color(0xFF292D27),
    surface = Color(0xFFF5F2EA), onSurface = Color(0xFF292D27),
    surfaceVariant = Color(0xFFECE9E0), onSurfaceVariant = Color(0xFF77796F),
    outline = Color(0xFFDAD9CE), outlineVariant = Color(0xFFE4E2D8),
    inverseSurface = Color(0xFF292D27), inverseOnSurface = Color(0xFFF5F2EA), inversePrimary = Color(0xFFC2CDAA),
    error = Color(0xFFAC4939)
)
private val Night = darkColorScheme(
    primary = Color(0xFFC2CDAA), onPrimary = Color(0xFF242C1C),
    primaryContainer = Color(0xFF2C3526), onPrimaryContainer = Color(0xFFD6DFC5),
    background = Color(0xFF10120F), onBackground = Color(0xFFEAE8DF),
    surface = Color(0xFF10120F), onSurface = Color(0xFFEAE8DF),
    surfaceVariant = Color(0xFF1C1F19), onSurfaceVariant = Color(0xFFA3A799),
    outline = Color(0xFF3B4035), outlineVariant = Color(0xFF2C3028),
    inverseSurface = Color(0xFFEAE8DF), inverseOnSurface = Color(0xFF10120F), inversePrimary = Color(0xFF657350),
    error = Color(0xFFFFB4A5)
)

@Composable
fun SadeTheme(dark: Boolean, content: @Composable () -> Unit) {
    val normal = TextStyle(fontFamily = Humanist, fontWeight = FontWeight.Normal)
    MaterialTheme(colorScheme = if (dark) Night else Paper, typography = Typography(
        bodyLarge = normal.copy(fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = normal.copy(fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = normal.copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = normal.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
        labelMedium = normal.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        labelSmall = normal.copy(fontSize = 10.sp, letterSpacing = 1.sp),
        titleLarge = normal.copy(fontSize = 22.sp),
        titleMedium = normal.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium),
        titleSmall = normal.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
        headlineLarge = TextStyle(fontFamily = Editorial, fontSize = 46.sp, lineHeight = 48.sp),
        headlineMedium = TextStyle(fontFamily = Editorial, fontSize = 34.sp, lineHeight = 38.sp),
        headlineSmall = TextStyle(fontFamily = Editorial, fontSize = 28.sp, lineHeight = 33.sp)
    ), content = content)
}
