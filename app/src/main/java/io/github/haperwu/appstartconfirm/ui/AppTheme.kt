package io.github.haperwu.appstartconfirm.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import io.github.haperwu.appstartconfirm.core.AppAppearance
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 单主题根：Miuix 0.9.5-rc01 + ThemeController。
 *
 * - 未设置强调色：用 System / Light / Dark 三种基础模式；
 * - 设置了强调色：用 MonetSystem / MonetLight / MonetDark 并以 keyColor 作为种子生成整套配色
 *   （ThemeController 只在 Monet* 模式读取 keyColor）。
 *
 * @param themeMode 主题模式：system / light / dark（见 [AppAppearance]）
 * @param accentColor 强调色 "#RRGGBB"，空串表示跟随 Miuix 默认配色
 * @param content 页面内容（Scaffold 等）放在此作用域内以读取 MiuixTheme.colorScheme / textStyles。
 */
@Composable
fun AppTheme(
    themeMode: String = AppAppearance.THEME_SYSTEM,
    accentColor: String = AppAppearance.DEFAULT_ACCENT_COLOR,
    content: @Composable () -> Unit
) {
    val mode = AppAppearance.normalizeThemeMode(themeMode)
    val accent = AppAppearance.normalizeAccent(accentColor)
    val argb = AppAppearance.parseColor(accent)
    val controller = remember(mode, accent) {
        val scheme = if (argb != null) {
            when (mode) {
                AppAppearance.THEME_LIGHT -> ColorSchemeMode.MonetLight
                AppAppearance.THEME_DARK -> ColorSchemeMode.MonetDark
                else -> ColorSchemeMode.MonetSystem
            }
        } else {
            when (mode) {
                AppAppearance.THEME_LIGHT -> ColorSchemeMode.Light
                AppAppearance.THEME_DARK -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.System
            }
        }
        if (argb != null) {
            ThemeController(colorSchemeMode = scheme, keyColor = Color(argb))
        } else {
            ThemeController(colorSchemeMode = scheme)
        }
    }
    MiuixTheme(controller = controller) {
        content()
    }
}
