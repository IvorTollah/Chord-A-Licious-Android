// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Daylight palette: light surfaces; the accent follows the phone's wallpaper on Android 12 and later.
object Cal {
    var bg by mutableStateOf(Color(0xFFF6F2FA))
    var panel by mutableStateOf(Color(0xFFFFFFFF))
    var card by mutableStateOf(Color(0xFFECE8F0))
    var cardActive by mutableStateOf(Color(0xFFDCD2F0))
    var border by mutableStateOf(Color(0xFFCAC4D0))
    var steel by mutableStateOf(Color(0xFF6750A4))
    var steelDark by mutableStateOf(Color(0xFF4F378B))
    var highlight by mutableStateOf(Color(0xFF6750A4))
    var text by mutableStateOf(Color(0xFF1D1B20))
    var muted by mutableStateOf(Color(0xFF49454F))
    var good by mutableStateOf(Color(0xFF1B7F4B))
    var bad by mutableStateOf(Color(0xFFB3261E))
    var scheme by mutableStateOf(lightColorScheme())
    private var wpListener: Any? = null
    /** Read the wallpaper's own colours (not the system's saved palette, which some phones refresh only now and then) and recolour the app from them. */
    fun refreshFromWallpaper(ctx: android.content.Context) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                val wc = android.app.WallpaperManager.getInstance(ctx).getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM)
                if (wc != null) {
                    var best: FloatArray? = null; var bestScore = 0f
                    for (c in listOfNotNull(wc.primaryColor, wc.secondaryColor, wc.tertiaryColor)) {
                        val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), hsv)
                        val score = hsv[1] * hsv[2]; if (score > bestScore) { bestScore = score; best = hsv }
                    }
                    if (best != null && bestScore > 0.08f) {      // a wallpaper with no colour at all (grey) keeps the usual purple
                        val sat = best[1].coerceIn(0.40f, 0.62f)
                        fromPrimary(Color(android.graphics.Color.HSVToColor(floatArrayOf(best[0], sat, 0.60f))), null)
                        return
                    }
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) { val d = androidx.compose.material3.dynamicLightColorScheme(ctx); fromPrimary(d.primary, d) } else fromPrimary(Color(0xFF6750A4), null)
        } catch (_: Throwable) {}
    }
    /** Follow the wallpaper while the app is open: Android tells us when it changes. */
    fun watchWallpaper(ctx: android.content.Context, on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 27) return
        try {
            val wm = android.app.WallpaperManager.getInstance(ctx)
            (wpListener as? android.app.WallpaperManager.OnColorsChangedListener)?.let { wm.removeOnColorsChangedListener(it) }; wpListener = null
            if (on) {
                val l = android.app.WallpaperManager.OnColorsChangedListener { _, _ -> refreshFromWallpaper(ctx) }
                wm.addOnColorsChangedListener(l, android.os.Handler(android.os.Looper.getMainLooper())); wpListener = l
            }
        } catch (_: Throwable) {}
    }
    fun tint(p: Color, amt: Float) = androidx.compose.ui.graphics.lerp(Color.White, p, amt)
    fun fromPrimary(p: Color, s: androidx.compose.material3.ColorScheme?) {
        steel = p; steelDark = androidx.compose.ui.graphics.lerp(p, Color.Black, 0.25f); highlight = p
        bg = s?.surface ?: tint(p, 0.07f); card = s?.surfaceContainerHigh ?: tint(p, 0.12f); cardActive = s?.secondaryContainer ?: tint(p, 0.25f)
        panel = Color.White; border = s?.outlineVariant ?: tint(p, 0.3f)
        scheme = lightColorScheme(primary = p, onPrimary = Color.White, secondary = p, onSecondary = Color.White, background = bg, onBackground = text,
            surface = bg, onSurface = text, surfaceVariant = card, onSurfaceVariant = muted, outline = border, error = bad, onError = Color.White,
            secondaryContainer = cardActive, onSecondaryContainer = text, surfaceContainerHigh = card, primaryContainer = cardActive, onPrimaryContainer = text)
    }
}

/** Poppins: rounder and livelier than the system font. Each weight is its own file, so bold is never faked. */
val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal), Font(R.font.poppins_medium, FontWeight.Medium), Font(R.font.poppins_medium, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold), Font(R.font.poppins_bold, FontWeight.ExtraBold), Font(R.font.poppins_bold, FontWeight.Black))

private fun poppinsTypography(): Typography {
    val b = Typography()
    return Typography(
        displayLarge = b.displayLarge.copy(fontFamily = Poppins), displayMedium = b.displayMedium.copy(fontFamily = Poppins), displaySmall = b.displaySmall.copy(fontFamily = Poppins),
        headlineLarge = b.headlineLarge.copy(fontFamily = Poppins), headlineMedium = b.headlineMedium.copy(fontFamily = Poppins), headlineSmall = b.headlineSmall.copy(fontFamily = Poppins),
        titleLarge = b.titleLarge.copy(fontFamily = Poppins), titleMedium = b.titleMedium.copy(fontFamily = Poppins), titleSmall = b.titleSmall.copy(fontFamily = Poppins),
        bodyLarge = b.bodyLarge.copy(fontFamily = Poppins), bodyMedium = b.bodyMedium.copy(fontFamily = Poppins), bodySmall = b.bodySmall.copy(fontFamily = Poppins),
        labelLarge = b.labelLarge.copy(fontFamily = Poppins), labelMedium = b.labelMedium.copy(fontFamily = Poppins), labelSmall = b.labelSmall.copy(fontFamily = Poppins))
}

@Composable
fun CalTheme(content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.remember {
        Cal.refreshFromWallpaper(ctx)
        0
    }
    MaterialTheme(colorScheme = Cal.scheme, typography = poppinsTypography(), content = content)
}

/** A panel with the website's rounded, thin-bordered look. */
@Composable
fun Panel(modifier: Modifier = Modifier, pad: androidx.compose.ui.unit.Dp = 16.dp, space: androidx.compose.ui.unit.Dp = 10.dp, glow: Boolean = false, tint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val bg = if (tint == null) androidx.compose.ui.graphics.SolidColor(Cal.panel) else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint.copy(alpha = 0.34f).compositeOver(Cal.panel), tint.copy(alpha = 0.16f).compositeOver(Cal.panel)))
    Column(modifier.clip(shape).background(bg).then(if (tint != null) Modifier.border(1.5.dp, tint.copy(alpha = 0.35f), shape) else Modifier).padding(pad), verticalArrangement = Arrangement.spacedBy(space), content = content)
}
