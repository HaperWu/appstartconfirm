package io.github.haperwu.appstartconfirm.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 单主题根：Miuix 0.9.5-rc01 + ThemeController。
 *
 * @param content 页面内容（Scaffold 等）放在此作用域内以读取 MiuixTheme.colorScheme / textStyles。
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val controller = remember { ThemeController(ColorSchemeMode.System) }
    MiuixTheme(controller = controller) {
        content()
    }
}
