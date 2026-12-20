package io.github.haperwu.appstartconfirm.entry

import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.SettingsClient
import io.github.haperwu.appstartconfirm.hook.ConfirmDialogFallbackHook
import io.github.haperwu.appstartconfirm.hook.HookUtil
import io.github.haperwu.appstartconfirm.hook.JumpConfirmHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

/**
 * 跳转管理模块入口。
 *
 * 生命周期由 libxposed API 102 驱动：
 * - system_server：安装 Tier1 确认逻辑 Hook；
 * - com.oplus.securitypermission：安装 Tier2 弹窗回退 Hook。
 */
class AppStartConfirmModule : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        AppLog.attach(this)
        HookUtil.attach(this)
        AppLog.i(
            "AppStartConfirm loaded: framework=$frameworkName" +
                " version=$frameworkVersion" +
                " api=$apiVersion" +
                " process=${param.processName}" +
                " systemServer=${param.isSystemServer}"
        )
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (isVerbose()) {
            AppLog.v(
                "package loaded: ${param.packageName} first=${param.isFirstPackage}"
            )
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        try {
            AppLog.i("system_server starting: installing tier1 hook")
            SettingsClient.start()
            val classLoader = param.classLoader
            if (classLoader == null) {
                AppLog.w("system_server class loader unavailable")
                return
            }
            JumpConfirmHook.hook(classLoader)
        } catch (t: Throwable) {
            AppLog.e("system_server startup hook failed", t)
        }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        try {
            if (param.packageName != SECURITY_PERMISSION_PACKAGE) return
            val classLoader = param.classLoader
            if (classLoader == null) {
                AppLog.w("securitypermission class loader unavailable")
                return
            }
            SettingsClient.start()
            ConfirmDialogFallbackHook.hook(classLoader)
        } catch (t: Throwable) {
            AppLog.e("securitypermission package hook failed", t)
        }
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        AppLog.i("hot reloading rejected")
        return false
    }

    private fun isVerbose(): Boolean = try {
        SettingsClient.isVerboseLog()
    } catch (_: Throwable) {
        false
    }

    companion object {
        private const val SECURITY_PERMISSION_PACKAGE = "com.oplus.securitypermission"
    }
}
