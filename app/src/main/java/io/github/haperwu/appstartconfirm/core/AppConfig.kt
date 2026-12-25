package io.github.haperwu.appstartconfirm.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

/**
 * 配置项与读写工具（模块 App 进程 / Provider / Receiver 共用）。
 *
 * 存储放在设备保护存储（device-protected storage）里：模块声明了
 * directBootAware，开机解锁前 Hook 进程也可能触发历史记录写入，
 * 放在凭据加密存储里会在解锁前读不到。
 */
object AppConfig {

    const val PACKAGE = "io.github.haperwu.appstartconfirm"
    const val PREF_NAME = "settings"
    const val AUTHORITY = "io.github.haperwu.appstartconfirm.settings"
    const val KEY_ALL = "__all__"
    const val REMOTE_GROUP = "appstartconfirm_settings"
    const val ACTION_CONFIG_CHANGED = "io.github.haperwu.appstartconfirm.ACTION_CONFIG_CHANGED"
    const val EXTRA_KEYS = "keys"
    const val EXTRA_TEXT = "text"

    const val KEY_ENABLED = "enabled"        // Boolean，默认 true
    const val KEY_RULES = "rules"            // String（JSON 数组），默认空数组
    const val KEY_VERBOSE_LOG = "verbose_log" // Boolean，默认 false
    const val KEY_APPLIST_PERM_ASKED = "applist_perm_asked" // Boolean，是否已自动请求过 ColorOS 读取应用列表权限
    const val KEY_THEME_MODE = "theme_mode"  // String，system / light / dark
    const val KEY_ACCENT_COLOR = "accent_color" // String，空串表示 Miuix 默认；否则 "#RRGGBB"
    const val KEY_HIDE_LAUNCHER = "hide_launcher" // Boolean，隐藏桌面图标（仍可从 LSPosed 模块入口打开）

    const val DEFAULT_ENABLED = true
    const val DEFAULT_RULES = "[]"
    const val DEFAULT_VERBOSE_LOG = false
    const val DEFAULT_APPLIST_PERM_ASKED = false
    const val DEFAULT_THEME_MODE = "system"
    const val DEFAULT_ACCENT_COLOR = ""
    const val DEFAULT_HIDE_LAUNCHER = false

    /** 全部配置项默认值（同时用于按声明类型解析 Provider / 广播里的值）。 */
    val DEFAULTS: Map<String, Any> = mapOf(
        KEY_ENABLED to DEFAULT_ENABLED,
        KEY_RULES to DEFAULT_RULES,
        KEY_VERBOSE_LOG to DEFAULT_VERBOSE_LOG,
        KEY_APPLIST_PERM_ASKED to DEFAULT_APPLIST_PERM_ASKED,
        KEY_THEME_MODE to DEFAULT_THEME_MODE,
        KEY_ACCENT_COLOR to DEFAULT_ACCENT_COLOR,
        KEY_HIDE_LAUNCHER to DEFAULT_HIDE_LAUNCHER
    )

    val ALL_KEYS: List<String> = DEFAULTS.keys.toList()

    /** 设备保护存储下的 SharedPreferences；兼容不支持该 API 的 Context。 */
    fun prefs(context: Context): SharedPreferences {
        val storage = try {
            context.createDeviceProtectedStorageContext()
        } catch (_: Throwable) {
            context
        }
        return storage.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    /** 全部配置的通知 URI（Hook 进程用它注册 ContentObserver）。 */
    fun notifyUri(): Uri = Uri.parse("content://$AUTHORITY/$KEY_ALL")

    /** 通知 Hook 进程刷新配置（失败忽略：还有轮询与远端通道兜底）。 */
    fun notifyChanged(context: Context) {
        try {
            context.contentResolver.notifyChange(notifyUri(), null)
        } catch (_: Throwable) {
        }
    }

    /** 把任意类型的偏好值折算成 int（供 Provider / 广播传输）。 */
    fun toInt(value: Any?): Int = when (value) {
        null -> 0
        is Boolean -> if (value) 1 else 0
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: if (value.trim().equals("true", ignoreCase = true)) 1 else 0
        else -> 0
    }

    /** 读取布尔型配置，缺失时返回默认值。 */
    fun readBool(p: SharedPreferences, key: String, def: Boolean): Boolean {
        if (!p.contains(key)) return def
        return when (val value = p.all[key]) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> when (value.trim().lowercase()) {
                "1", "true" -> true
                "0", "false" -> false
                else -> def
            }
            else -> def
        }
    }

    /** 读取字符串型配置，缺失时返回默认值。 */
    fun readString(p: SharedPreferences, key: String, def: String): String {
        if (!p.contains(key)) return def
        return when (val value = p.all[key]) {
            null -> def
            is String -> value
            else -> value.toString()
        }
    }

    /** 给任意 key 写入 String（只改该 key）。 */
    fun writeString(context: Context, key: String, value: String) {
        try {
            prefs(context).edit().putString(key, value).apply()
        } catch (_: Throwable) {
        }
    }

    /** 给任意 key 写入 Boolean（只改该 key）。 */
    fun writeBool(context: Context, key: String, value: Boolean) {
        if (key == KEY_VERBOSE_LOG) AppLog.verbose = value
        try {
            prefs(context).edit().putBoolean(key, value).apply()
        } catch (_: Throwable) {
        }
    }

    /** 测试/诊断：清空全部配置，并尽量把「默认配置」同步到 Hook 进程。 */
    fun resetAll(context: Context) {
        try {
            prefs(context).edit().clear().commit()
        } catch (_: Throwable) {
        }
        AppLog.verbose = DEFAULT_VERBOSE_LOG
        notifyChanged(context)
        try {
            RemoteSettings.publishCurrent(context)
        } catch (_: Throwable) {
        }
    }
}
