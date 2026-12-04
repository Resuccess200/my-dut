package com.zhchmmx.idutmaterial.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import com.zhchmmx.idutmaterial.data.AccentColor
import com.zhchmmx.idutmaterial.data.AppearanceStore
import com.zhchmmx.idutmaterial.data.ThemeMode

val DutBlue = Color(0xFF0056A6)
val DutBlueDark = Color(0xFFA8C8FF)

private val LightColors = lightColorScheme(
    primary = DutBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF545F71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8E3F8),
    onSecondaryContainer = Color(0xFF111C2B),
    tertiary = Color(0xFF6D5677),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6D9FF),
    onTertiaryContainer = Color(0xFF271430),
    background = Color(0xFFFBF8FD),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFFBF8FD),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF44474E),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0)
)

private val DarkColors = darkColorScheme(
    primary = DutBlueDark,
    onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF00458C),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFBCC7DB),
    onSecondary = Color(0xFF263141),
    secondaryContainer = Color(0xFF3C4858),
    onSecondaryContainer = Color(0xFFD8E3F8),
    tertiary = Color(0xFFD9BDDF),
    onTertiary = Color(0xFF3D2846),
    tertiaryContainer = Color(0xFF543E5D),
    onTertiaryContainer = Color(0xFFF6D9FF),
    background = Color(0xFF121316),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF121316),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF44474E),
    onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474E)
)

@Composable
fun IdutTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val appearance = AppearanceStore.state(context).value

    val dark = when (appearance.mode) {
        ThemeMode.SYSTEM -> darkTheme
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val base = if (dark) DarkColors else LightColors
    val colorScheme = when {
        appearance.accent == AccentColor.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        appearance.accent == AccentColor.WALLPAPER -> base
        appearance.accent == AccentColor.CUSTOM ->
            withAccent(base, Color(appearance.customAccent), dark)

        else -> withAccent(base, Color(appearance.accent.argb), dark)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = context.findActivity() ?: return@SideEffect
            val window = activity.window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MaterialTheme.typography,
        content = content
    )
}

/** 用一个种子色替换主题里的主色系，其余沿用原来的中性色。 */
private fun withAccent(base: ColorScheme, seed: Color, dark: Boolean): ColorScheme {
    val primary = if (dark) lerp(seed, Color.White, 0.38f) else seed
    val container = if (dark) {
        lerp(seed, Color.Black, 0.45f)
    } else {
        lerp(seed, Color.White, 0.80f)
    }
    val onPrimary = inkOn(primary)
    val onContainer = inkOn(container)

    // secondary 系也要跟着种子色走，否则底部导航的选中指示、FilledTonal 按钮这些
    // 仍然是默认的蓝灰色，看起来就是"改了强调色但一半没变"。
    val secondary = if (dark) lerp(seed, Color.White, 0.62f) else lerp(seed, Color.Black, 0.18f)
    val secondaryContainer = if (dark) lerp(seed, Color.Black, 0.52f) else lerp(seed, Color.White, 0.82f)
    val tertiary = if (dark) lerp(seed, Color.White, 0.46f) else lerp(seed, Color.Black, 0.32f)
    val tertiaryContainer = if (dark) lerp(seed, Color.Black, 0.58f) else lerp(seed, Color.White, 0.88f)

    // 底部导航栏的底色来自 surfaceContainer（Material3 默认是一层偏蓝紫的中性色），
    // 不跟着种子走，所以换强调色后底栏永远是那个蓝灰。这里把整套 surface 容器色
    // 按种子色重新调一遍，既保持中性，又带一点当前强调色的色相。
    fun tint(amount: Float): Color = lerp(base.surface, seed, if (dark) amount * 2.2f else amount)
    val surfaceContainerLowest = tint(0.02f)
    val surfaceContainerLow = tint(0.04f)
    val surfaceContainer = tint(0.08f)
    val surfaceContainerHigh = tint(0.11f)
    val surfaceContainerHighest = tint(0.14f)
    val surfaceVariant = lerp(base.surfaceVariant, seed, if (dark) 0.16f else 0.10f)

    return base.copy(
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        surfaceVariant = surfaceVariant,
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        inversePrimary = if (dark) seed else lerp(seed, Color.White, 0.4f),
        secondary = secondary,
        onSecondary = inkOn(secondary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = inkOn(secondaryContainer),
        tertiary = tertiary,
        onTertiary = inkOn(tertiary),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = inkOn(tertiaryContainer)
    )
}

/** 深底配白字，浅底配近黑字，保证对比度。 */
private fun inkOn(background: Color): Color =
    if (background.luminance() > 0.55f) Color(0xFF14161A) else Color.White

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
