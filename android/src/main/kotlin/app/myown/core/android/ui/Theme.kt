package app.myown.core.android.ui

import app.myown.core.android.R
import app.myown.core.android.util.tr
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Sombre par défaut, comme demandé ; Clair et Système restent au choix dans les réglages. */
enum class ThemeMode(private val labelRes: Int) {
    DARK(R.string.core_dark), LIGHT(R.string.core_light), SYSTEM(R.string.core_same_as_phone);
    val label: String get() = tr(labelRes)
}

/** Préférences d'affichage partagées par les écrans de réglages des trois applis. */
class UiPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("myown_ui", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }.getOrDefault(ThemeMode.DARK))
    val theme: StateFlow<ThemeMode> = _theme
    private val _dynamic = MutableStateFlow(prefs.getBoolean("dynamic", true))
    val dynamicColor: StateFlow<Boolean> = _dynamic

    fun setTheme(m: ThemeMode) { prefs.edit().putString("theme", m.name).apply(); _theme.value = m }
    fun setDynamic(b: Boolean) { prefs.edit().putBoolean("dynamic", b).apply(); _dynamic.value = b }
}

// Palette de repli (avant Android 12 ou couleurs du téléphone désactivées) : bleu ardoise sobre.
private val FallbackDark = darkColorScheme(
    primary = Color(0xFFA8C8FF), onPrimary = Color(0xFF05305F), primaryContainer = Color(0xFF254777), onPrimaryContainer = Color(0xFFD5E3FF),
    secondary = Color(0xFFBDC7DC), onSecondary = Color(0xFF273141), secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFD9E3F8),
    tertiary = Color(0xFFDBBCE1), tertiaryContainer = Color(0xFF573E5D), onTertiaryContainer = Color(0xFFF8D8FD),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9), surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474E), onSurfaceVariant = Color(0xFFC4C6D0), outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474E),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191C20), surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A), error = Color(0xFFFFB4AB),
)
private val FallbackLight = lightColorScheme(
    primary = Color(0xFF3D5F90), onPrimary = Color.White, primaryContainer = Color(0xFFD5E3FF), onPrimaryContainer = Color(0xFF001B3C),
    secondary = Color(0xFF555F71), secondaryContainer = Color(0xFFD9E3F8), onSecondaryContainer = Color(0xFF121C2B),
    tertiary = Color(0xFF6F5675), tertiaryContainer = Color(0xFFF8D8FD),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF191C20), surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474E), outline = Color(0xFF74777F),
)

@Composable
fun MyOwnTheme(prefs: UiPrefs, content: @Composable () -> Unit) {
    val mode by prefs.theme.collectAsState()
    val dynamic by prefs.dynamicColor.collectAsState()
    val dark = when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> FallbackDark
        else -> FallbackLight
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) window.navigationBarColor = Color.Transparent.toArgb()
        }
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

/** Couleur `#RRGGBB` d'un agenda → Color (repli sur la couleur primaire). */
fun parseColor(hex: String?, fallback: Color): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex!!))
}.getOrDefault(fallback)
