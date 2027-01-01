package com.tunelle.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.themeColorOrNull
import com.materialkolor.rememberDynamicColorScheme
import com.tunelle.data.subsonic.Subsonic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import com.tunelle.data.settings.AppSettings
import com.tunelle.data.settings.AppFont
import com.tunelle.data.settings.ThemeMode
import com.tunelle.data.settings.TitleFont
import com.tunelle.data.settings.effective
import com.tunelle.ui.components.LocalFocusRingColor
import com.tunelle.ui.theme.LocalDotTitles
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colour read from the playing song's cover, or null with nothing playing. */
internal val LocalArtworkSeed = staticCompositionLocalOf<Color?> { null }

/**
 * The desktop's theme: calm neutral greys with white as the accent, as a Mac
 * music app looks, so the covers bring the colour; a light version in light
 * mode, and the chosen typeface. The phone's true-black setting is left to
 * the player here: a whole desktop window of black is harsh on a big screen.
 */
@Composable
fun DesktopTheme(artworkSeed: Color? = null, content: @Composable () -> Unit) {
    val settings by AppSettings.theme.collectAsState()
    val dark = when (settings.mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    val scheme = studioScheme(dark)
    val type = rememberType(settings)
    MaterialTheme(colorScheme = scheme, typography = type, shapes = AppShapes) {
        CompositionLocalProvider(
            LocalArtworkSeed provides artworkSeed,
            LocalDotTitles provides (settings.effective().titleFont == TitleFont.DOT_MATRIX),
            LocalFocusRingColor provides railAccent(),
            content = content,
        )
    }
}

/** The desktop's own greys, the ones every page and bar is drawn from. */
internal object Studio {
    val Page = Color(0xFF1E1E20)
    val Sidebar = Color(0xFF171719)
    val Raised = Color(0xFF2A2A2D)
    val Secondary = Color(0xFF8E8E93)
    val Divider = Color(0xFF2C2C2E)
    val Destructive = Color(0xFFFF453A)
}

internal fun studioScheme(dark: Boolean): ColorScheme = if (dark) {
    val page = Studio.Page
    darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        primaryContainer = Color.White.copy(alpha = 0.16f),
        onPrimaryContainer = Color.White,
        secondary = Color(0xFFD1D1D6),
        onSecondary = Color.Black,
        secondaryContainer = Studio.Raised,
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFD1D1D6),
        tertiaryContainer = Studio.Raised,
        onTertiaryContainer = Color.White,
        background = page,
        onBackground = Color.White,
        surface = page,
        onSurface = Color.White,
        surfaceVariant = Studio.Raised,
        onSurfaceVariant = Studio.Secondary,
        surfaceContainerLowest = Color(0xFF121214),
        surfaceContainerLow = Studio.Sidebar,
        surfaceContainer = Color(0xFF232325),
        surfaceContainerHigh = Studio.Raised,
        surfaceContainerHighest = Color(0xFF353538),
        outline = Color(0xFF48484A),
        outlineVariant = Studio.Divider,
        error = Studio.Destructive,
        surfaceTint = Color.White,
    )
} else {
    lightColorScheme(
        primary = Color.Black,
        onPrimary = Color.White,
        primaryContainer = Color.Black.copy(alpha = 0.08f),
        onPrimaryContainer = Color.Black,
        secondary = Color(0xFF3A3A3C),
        secondaryContainer = Color(0xFFE5E5EA),
        onSecondaryContainer = Color.Black,
        tertiary = Color(0xFF3A3A3C),
        tertiaryContainer = Color(0xFFE5E5EA),
        onTertiaryContainer = Color.Black,
        background = Color(0xFFFAFAFC),
        onBackground = Color(0xFF1C1C1E),
        surface = Color(0xFFFAFAFC),
        onSurface = Color(0xFF1C1C1E),
        surfaceVariant = Color(0xFFE5E5EA),
        onSurfaceVariant = Color(0xFF6E6E73),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF0F0F3),
        surfaceContainer = Color(0xFFEBEBEF),
        surfaceContainerHigh = Color(0xFFE5E5EA),
        surfaceContainerHighest = Color(0xFFDCDCE0),
        outline = Color(0xFFC7C7CC),
        outlineVariant = Color(0xFFE0E0E5),
        error = Color(0xFFFF3B30),
        surfaceTint = Color.Black,
    )
}

/**
 * The player's own dark scheme, seeded from the cover as on the phone, so it
 * reads as a dark, immersive surface whatever the app's theme is.
 */
@Composable
internal fun PlayerTheme(seed: Color?, content: @Composable () -> Unit) {
    val settings by AppSettings.theme.collectAsState()
    val scheme = rememberDynamicColorScheme(
        seedColor = seed ?: Color(settings.effective().seedColor),
        isDark = true,
        isAmoled = settings.pureBlack,
        style = PaletteStyle.Vibrant,
    )
    val amoled = settings.playerBackground == com.tunelle.data.settings.PlayerBackground.AMOLED
    MaterialTheme(
        colorScheme = if (amoled) scheme.toPureBlack() else scheme.animated(),
        typography = rememberType(settings),
        shapes = AppShapes,
    ) {
        CompositionLocalProvider(LocalDotTitles provides (settings.effective().titleFont == TitleFont.DOT_MATRIX), content = content)
    }
}

@Composable
private fun rememberType(settings: com.tunelle.data.settings.ThemeSettings): Typography {
    val family = when (settings.effective().font) {
        AppFont.GEIST -> Geist
        AppFont.SPACE_GROTESK -> SpaceGrotesk
        AppFont.OUTFIT -> Outfit
        AppFont.SERIF -> FontFamily.Serif
        AppFont.MONO -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    return remember(family, settings.textWeight) { readableType(family, settings.textWeight.minimum) }
}

/** As on the phone: true black, with greys that don't lean toward the accent. */
private fun ColorScheme.toPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF242426),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0E0E0F),
    surfaceContainer = Color(0xFF1B1B1D),
    surfaceContainerHigh = Color(0xFF232325),
    surfaceContainerHighest = Color(0xFF2D2D30),
    onSurface = Color(0xFFF2F2F3),
    onBackground = Color(0xFFF2F2F3),
    onSurfaceVariant = Color(0xFF9A9AA0),
    outline = Color(0xFF4A4A4F),
    outlineVariant = Color(0xFF2E2E32),
)

/** The scheme with every colour easing to its new value, so a change of seed fades rather than snaps. */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    val spec = tween<Color>(durationMillis = 600)
    @Composable
    fun Color.a() = animateColorAsState(this, spec, label = "scheme").value
    return copy(
        primary = primary.a(),
        onPrimary = onPrimary.a(),
        primaryContainer = primaryContainer.a(),
        onPrimaryContainer = onPrimaryContainer.a(),
        secondary = secondary.a(),
        onSecondary = onSecondary.a(),
        secondaryContainer = secondaryContainer.a(),
        onSecondaryContainer = onSecondaryContainer.a(),
        tertiary = tertiary.a(),
        tertiaryContainer = tertiaryContainer.a(),
        onTertiaryContainer = onTertiaryContainer.a(),
        background = background.a(),
        onBackground = onBackground.a(),
        surface = surface.a(),
        onSurface = onSurface.a(),
        surfaceVariant = surfaceVariant.a(),
        onSurfaceVariant = onSurfaceVariant.a(),
        surfaceContainerLowest = surfaceContainerLowest.a(),
        surfaceContainerLow = surfaceContainerLow.a(),
        surfaceContainer = surfaceContainer.a(),
        surfaceContainerHigh = surfaceContainerHigh.a(),
        surfaceContainerHighest = surfaceContainerHighest.a(),
        outline = outline.a(),
        outlineVariant = outlineVariant.a(),
    )
}

private val seedCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
private const val NO_COLOR = 0

/**
 * A cover's dominant usable colour, for seeding a scheme, read the way the
 * phone reads it (material-kolor's theme colour of a small copy). Null until
 * read and for covers without one; each cover is read once.
 */
@Composable
internal fun rememberArtworkSeed(url: String?): Color? {
    val context = LocalPlatformContext.current
    var seed by remember(url) { mutableStateOf(url?.let(seedCache::get)?.takeIf { it != NO_COLOR }?.let(::Color)) }
    LaunchedEffect(url) {
        if (url == null || seedCache.containsKey(url)) return@LaunchedEffect
        val result = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(Subsonic.resolveCover(url)).size(128).build())
        val bitmap = (result as? SuccessResult)?.image?.toBitmap()
        val argb = bitmap?.let {
            withContext(Dispatchers.Default) { runCatching { it.asComposeImageBitmap().themeColorOrNull()?.toArgb() }.getOrNull() }
        }
        seedCache[url] = argb ?: NO_COLOR
        seed = argb?.let(::Color)
    }
    return seed
}

/** One variable font file from the app's resources, instanced at the weights the app uses. */
private fun variableFont(name: String, file: String, weights: List<Int>): FontFamily {
    val data = Thread.currentThread().contextClassLoader.getResourceAsStream("font/$file")!!.use { it.readBytes() }
    return FontFamily(
        weights.map { w -> Font("$name-$w", data, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
    )
}

/** Outfit, Tunelle's typeface (SIL Open Font License; see third_party/outfit), one variable file. */
private val Outfit by lazy { variableFont("Outfit", "outfit_variable.ttf", listOf(400, 500, 600, 700, 800)) }

/** Geist, the Signal look's typeface (SIL Open Font License; see third_party/geist). */
private val Geist by lazy { variableFont("Geist", "geist_variable.ttf", listOf(400, 500, 600, 700)) }

/** Space Grotesk, the Vivid look's typeface (SIL Open Font License; see third_party/space-grotesk). */
private val SpaceGrotesk by lazy { variableFont("SpaceGrotesk", "space_grotesk_variable.ttf", listOf(400, 500, 600, 700)) }

/** Doto, the dot-matrix face of the Signal look's numbers (SIL Open Font License; see third_party/doto), heavy so the dots read. */
private val DotMatrix by lazy { variableFont("Doto", "doto_variable.ttf", listOf(900)) }

/** [style] for a song's time: like a dot-matrix display in the Signal look, as on the phone, and as it was in the rest. */
@Composable
internal fun timeStyle(style: TextStyle): TextStyle =
    if (!LocalDotTitles.current) style.copy(fontFeatureSettings = "tnum")
    else style.copy(fontFamily = DotMatrix, fontWeight = FontWeight.Black, fontSize = style.fontSize * 1.2f, letterSpacing = 0.5.sp)

private val base = Typography()

private fun TextStyle.outfit(weight: FontWeight? = null, spacing: Float? = null) =
    copy(fontFamily = Outfit, fontWeight = weight ?: fontWeight, letterSpacing = spacing?.sp ?: letterSpacing)

private val Type: Typography by lazy {
    Typography(
        displayLarge = base.displayLarge.outfit(FontWeight.Bold, -1.2f),
        displayMedium = base.displayMedium.outfit(FontWeight.Bold, -1f),
        displaySmall = base.displaySmall.outfit(FontWeight.Bold, -0.6f),
        headlineLarge = base.headlineLarge.outfit(FontWeight.Bold, -0.4f),
        headlineMedium = base.headlineMedium.outfit(FontWeight.SemiBold, -0.3f),
        headlineSmall = base.headlineSmall.outfit(FontWeight.SemiBold, -0.2f),
        titleLarge = base.titleLarge.outfit(FontWeight.SemiBold, -0.1f),
        titleMedium = base.titleMedium.outfit(FontWeight.Medium),
        titleSmall = base.titleSmall.outfit(FontWeight.Medium),
        bodyLarge = base.bodyLarge.outfit(),
        bodyMedium = base.bodyMedium.outfit(),
        bodySmall = base.bodySmall.outfit(),
        labelLarge = base.labelLarge.outfit(FontWeight.Medium),
        labelMedium = base.labelMedium.outfit(FontWeight.Medium),
        labelSmall = base.labelSmall.outfit(FontWeight.Medium),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private fun readableType(family: FontFamily, minimum: Int): Typography {
    fun TextStyle.readable() = copy(fontFamily = family, fontWeight = FontWeight(maxOf(fontWeight?.weight ?: 400, minimum)))
    return Typography(
        displayLarge = Type.displayLarge.readable(), displayMedium = Type.displayMedium.readable(), displaySmall = Type.displaySmall.readable(),
        headlineLarge = Type.headlineLarge.readable(), headlineMedium = Type.headlineMedium.readable(), headlineSmall = Type.headlineSmall.readable(),
        titleLarge = Type.titleLarge.readable(), titleMedium = Type.titleMedium.readable(), titleSmall = Type.titleSmall.readable(),
        bodyLarge = Type.bodyLarge.readable(), bodyMedium = Type.bodyMedium.readable(), bodySmall = Type.bodySmall.readable(),
        labelLarge = Type.labelLarge.readable(), labelMedium = Type.labelMedium.readable(), labelSmall = Type.labelSmall.readable(),
    )
}
