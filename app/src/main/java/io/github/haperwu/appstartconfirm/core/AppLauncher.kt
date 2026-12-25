package io.github.haperwu.appstartconfirm.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * 桌面入口（`.ui.ConfigActivityLauncher`）显隐控制。
 *
 * - 隐藏时通过 PackageManager 把 launcher alias 设为 DISABLED，桌面与抽屉不再显示图标；
 * - 设置入口 `.ui.ConfigActivity` 仍保留 LSPosed 的 MODULE_SETTINGS intent-filter，
 *   因此隐藏后依然可以从 LSPosed 管理器打开模块界面；
 * - 每次进程启动（[AppStartConfirmApplication]）都会按当前配置重新应用一次，
 *   既保证隐藏状态持久生效，也能修复旧版本遗留的禁用状态。
 */
object AppLauncher {

    private const val LAUNCHER_ALIAS = "io.github.haperwu.appstartconfirm.ui.ConfigActivityLauncher"

    fun isHidden(context: Context): Boolean =
        AppConfig.readBool(AppConfig.prefs(context), AppConfig.KEY_HIDE_LAUNCHER, AppConfig.DEFAULT_HIDE_LAUNCHER)

    /** 保存隐藏开关并立即应用到 launcher alias。 */
    fun setHidden(context: Context, hidden: Boolean): Boolean {
        AppConfig.writeBool(context, AppConfig.KEY_HIDE_LAUNCHER, hidden)
        return apply(context)
    }

    /** 按当前配置设置 launcher alias 的启用/禁用状态。 */
    fun apply(context: Context): Boolean {
        val hidden = isHidden(context)
        return try {
            val pm = context.packageManager
            val component = ComponentName(context.packageName, LAUNCHER_ALIAS)
            val state = pm.getComponentEnabledSetting(component)
            val target = if (hidden) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            val needsChange = when {
                hidden -> state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                else -> state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED &&
                    state != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            }
            if (needsChange) {
                pm.setComponentEnabledSetting(component, target, PackageManager.DONT_KILL_APP)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
