package io.github.haperwu.appstartconfirm

import android.app.Application
import io.github.haperwu.appstartconfirm.core.AppConfig
import io.github.haperwu.appstartconfirm.core.AppLauncher
import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.RemoteSettings

/**
 * 模块 App 的 Application。
 *
 * 1. 按配置应用桌面入口显隐（[AppLauncher]）；
 * 2. 注册 libxposed 框架服务监听（拿到 binder 后立即把配置写入框架远端存储）；
 * 3. 启动时把当前配置推到所有下发通道（远端配置 + 广播）；
 * 4. 按配置初始化 verbose 日志开关（AppLog.verbose）。
 *
 * 模块 App 进程可能被 ColorOS 后台管控杀掉，配置必须先落到框架托管的远端存储，
 * 不能只存在本地 SharedPreferences。
 */
class AppStartConfirmApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppLauncher.apply(this)
        try {
            AppLog.verbose = AppConfig.readBool(
                AppConfig.prefs(this),
                AppConfig.KEY_VERBOSE_LOG,
                AppConfig.DEFAULT_VERBOSE_LOG
            )
        } catch (_: Throwable) {
        }
        RemoteSettings.register(this)
        RemoteSettings.publishCurrent(this)
        AppLog.i("application created, settings published (verbose=${AppLog.verbose})")
    }
}
