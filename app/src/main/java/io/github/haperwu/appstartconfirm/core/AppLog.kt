package io.github.haperwu.appstartconfirm.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

/**
 * 统一日志出口。
 *
 * - TAG 固定为 [TAG]（"AppStartConfirm"），`adb logcat -s AppStartConfirm` 可直接观察。
 * - 框架已 attach 时同时走 `XposedInterface.log`（模块管理器日志）；
 *   模块 App 进程里没有框架接口，只写 Logcat。
 * - [v] 是否输出由 verbose 开关控制：Hook 进程由 [SettingsClient.isVerboseLog] 驱动，
 *   模块 App 进程由 [verbose]（Application 读取配置后设置）驱动。
 */
object AppLog {

    const val TAG = "AppStartConfirm"

    @Volatile
    private var framework: XposedInterface? = null

    /** 模块 App 进程里由配置项 verbose_log 设置的开关。 */
    @Volatile
    var verbose: Boolean = false

    fun attach(fx: XposedInterface) {
        framework = fx
    }

    /** 供 SettingsClient 等组件取得当前进程里的框架接口；模块 App 进程返回 null。 */
    fun framework(): XposedInterface? = framework

    fun v(msg: String) {
        if (verbose || SettingsClient.isVerboseLog()) write(Log.DEBUG, msg, null)
    }

    fun i(msg: String) = write(Log.INFO, msg, null)

    fun w(msg: String, t: Throwable? = null) = write(Log.WARN, msg, t)

    fun e(msg: String, t: Throwable? = null) = write(Log.ERROR, msg, t)

    private fun write(level: Int, msg: String, t: Throwable?) {
        val fx = framework
        if (fx != null) {
            try {
                if (t != null) fx.log(level, TAG, msg, t) else fx.log(level, TAG, msg)
            } catch (_: Throwable) {
                // 框架接口异常时退回 Logcat
            }
        }
        try {
            if (t != null) {
                Log.println(level, TAG, msg + "\n" + Log.getStackTraceString(t))
            } else {
                Log.println(level, TAG, msg)
            }
        } catch (_: Throwable) {
        }
    }
}
