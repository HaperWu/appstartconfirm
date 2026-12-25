package io.github.haperwu.appstartconfirm.core

import android.content.Context

/**
 * 外观配置：主题模式与强调色。
 *
 * - 主题模式：system / light / dark
 * - 强调色：空字符串表示跟随 Miuix 默认配色；否则为 "#RRGGBB"
 */
object AppAppearance {

    const val KEY_THEME_MODE = AppConfig.KEY_THEME_MODE
    const val KEY_ACCENT_COLOR = AppConfig.KEY_ACCENT_COLOR

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val DEFAULT_THEME_MODE = THEME_SYSTEM
    const val DEFAULT_ACCENT_COLOR = ""


    fun normalizeThemeMode(raw: String): String =
        when (raw.trim().lowercase()) {
            THEME_LIGHT, THEME_DARK -> raw.trim().lowercase()
            else -> THEME_SYSTEM
        }

    /** 归一化为 "#RRGGBB"；非法输入或空串返回 ""（表示默认配色）。 */
    fun normalizeAccent(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("#")) s = s.substring(1)
        if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
        if (s.length != 6 || !s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return ""
        return "#" + s.uppercase()
    }

    /** 解析为 ARGB Int（0xFFRRGGBB）；非法返回 null。 */
    fun parseColor(hex: String): Int? {
        val normalized = normalizeAccent(hex)
        if (normalized.isEmpty()) return null
        return try {
            0xFF000000.toInt() or normalized.substring(1).toInt(16)
        } catch (_: Throwable) {
            null
        }
    }

    fun readThemeMode(context: Context): String =
        normalizeThemeMode(AppConfig.readString(AppConfig.prefs(context), KEY_THEME_MODE, DEFAULT_THEME_MODE))

    fun readAccentColor(context: Context): String =
        normalizeAccent(AppConfig.readString(AppConfig.prefs(context), KEY_ACCENT_COLOR, DEFAULT_ACCENT_COLOR))




}
