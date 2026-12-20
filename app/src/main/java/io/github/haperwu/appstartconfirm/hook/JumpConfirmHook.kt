package io.github.haperwu.appstartconfirm.hook

import android.content.pm.ActivityInfo
import android.util.Pair
import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.HistoryEntry
import io.github.haperwu.appstartconfirm.core.HistoryStore
import io.github.haperwu.appstartconfirm.core.JumpAction
import io.github.haperwu.appstartconfirm.core.RuleMatcher
import io.github.haperwu.appstartconfirm.core.SettingsClient
import java.lang.reflect.Method

/**
 * Tier1：system_server 内 OplusAppStartConfirmManager 确认逻辑接管。
 *
 * 目标声明：
 * checkStartActivityForConfirm(
 *   ActivityRecord, ActivityInfo, Intent, int, int, String,
 *   ActivityOptions, ProfilerInfo, boolean
 * ) -> android.util.Pair
 *
 * args 索引：0 ActivityRecord / 1 ActivityInfo / 2 Intent /
 * 3 requestCode / 4 realCallingUid / 5 callerPkg / 6 ActivityOptions /
 * 7 ProfilerInfo / 8 abort。
 */
object JumpConfirmHook {

    private const val TARGET_CLASS = "com.android.server.wm.OplusAppStartConfirmManager"
    private const val METHOD_NAME = "checkStartActivityForConfirm"
    private const val PARAM_COUNT = 9
    private const val HOOK_ID = "appstartconfirm-tier1"

    @Volatile
    private var installed = false

    fun hook(classLoader: ClassLoader) {
        if (installed) {
            AppLog.i("tier1 hook already installed")
            return
        }
        try {
            val clazz = try {
                Class.forName(TARGET_CLASS, false, classLoader)
            } catch (t: Throwable) {
                AppLog.w("tier1 target class not found: $TARGET_CLASS")
                return
            }
            val method = findTargetMethod(clazz, classLoader)
            if (method == null) {
                AppLog.w("tier1 target method not found: $TARGET_CLASS#$METHOD_NAME")
                return
            }
            val ok = HookUtil.hook(method, HOOK_ID) { call -> handle(call) }
            if (ok) {
                installed = true
                AppLog.i("tier1 hook installed: $TARGET_CLASS#$METHOD_NAME")
            } else {
                AppLog.w("tier1 hook install returned false")
            }
        } catch (t: Throwable) {
            AppLog.e("tier1 hook setup failed", t)
        }
    }

    private fun findTargetMethod(clazz: Class<*>, classLoader: ClassLoader): Method? {
        return try {
            val activityRecord = Class.forName("com.android.server.wm.ActivityRecord", false, classLoader)
            val activityInfo = Class.forName("android.content.pm.ActivityInfo", false, classLoader)
            val intent = Class.forName("android.content.Intent", false, classLoader)
            val activityOptions = Class.forName("android.app.ActivityOptions", false, classLoader)
            val profilerInfo = Class.forName("android.app.ProfilerInfo", false, classLoader)
            HookUtil.findMethodExact(
                clazz,
                METHOD_NAME,
                activityRecord,
                activityInfo,
                intent,
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                String::class.java,
                activityOptions,
                profilerInfo,
                Boolean::class.javaPrimitiveType!!
            )
        } catch (t: Throwable) {
            AppLog.w("tier1 exact signature lookup failed, scanning by name: $t")
            HookUtil.findMethodByName(clazz, METHOD_NAME, PARAM_COUNT)
        } ?: HookUtil.findMethodByName(clazz, METHOD_NAME, PARAM_COUNT)
    }

    private fun handle(call: HookCall): Any? {
        // 先执行一次原方法，后续只使用这个结果；保留原返回值用于异常兜底。
        val orig: Any? = try {
            call.proceed()
        } catch (t: Throwable) {
            AppLog.e("tier1 original method threw", t)
            // 已调用过 chain.proceed()，不再重复调用，避免原逻辑执行两次。
            return null
        }

        var callerPkg: String? = null
        var targetPkg: String? = null
        var action: JumpAction? = null
        try {
            // 系统无需确认：保持原生放行。
            if (orig == null) return null

            // 仅处理系统原有的确认弹窗（Pair(first != null)）；显式拦截或恶意拦截不干预。
            if (orig is Pair<*, *>) {
                if (orig.second == true && orig.first == null) return orig
                if (orig.first == null) return orig
            } else {
                return orig
            }

            if (!SettingsClient.isEnabled()) return orig

            callerPkg = resolveCallerPackage(call)
            targetPkg = resolveTargetPackage(call.arg(1))
            if (callerPkg.isNullOrBlank() || targetPkg.isNullOrBlank()) {
                AppLog.v("tier1 package unresolved: caller=$callerPkg target=$targetPkg")
                return orig
            }

            action = RuleMatcher.find(SettingsClient.rules(), callerPkg, targetPkg)
            if (action == null) {
                AppLog.v("tier1 no rule: $callerPkg -> $targetPkg")
                return orig
            }

            when (action) {
                JumpAction.ALLOW -> {
                    recordHistory(callerPkg, targetPkg, "ALLOW")
                    AppLog.i("tier1 ALLOW $callerPkg -> $targetPkg")
                    return null
                }
                JumpAction.DENY -> {
                    recordHistory(callerPkg, targetPkg, "DENY")
                    AppLog.i("tier1 DENY $callerPkg -> $targetPkg")
                    return Pair<Any?, Any?>(null, java.lang.Boolean.TRUE)
                }
            }
            return orig
        } catch (t: Throwable) {
            AppLog.e(
                "tier1 handler error: orig=${orig?.javaClass?.name} caller=$callerPkg " +
                    "target=$targetPkg action=$action",
                t
            )
            return orig
        }
    }

    private fun resolveCallerPackage(call: HookCall): String? {
        val direct = call.arg(5) as? String
        if (!direct.isNullOrBlank()) return direct

        val activityRecord = call.arg(0)
        readPackageFromObject(activityRecord)?.let { return it }

        // ActivityRecord 的 packageName 为空时，用 sourceIntent.component 的包名兜底。
        val sourceIntent = call.arg(2) as? android.content.Intent
        sourceIntent?.component?.packageName?.takeIf { it.isNotBlank() }?.let { return it }

        // 最后尝试 realCallingUid 的包名解析（只读，失败返回 null）。
        val uid = (call.arg(4) as? Number)?.toInt() ?: return null
        return resolvePackageByUid(uid)
    }

    private fun resolveTargetPackage(activityInfoObj: Any?): String? {
        val info = activityInfoObj as? ActivityInfo ?: return readPackageFromObject(activityInfoObj)
        return info.applicationInfo?.packageName?.takeIf { it.isNotBlank() }
            ?: info.packageName?.takeIf { it.isNotBlank() }
            ?: readPackageFromObject(activityInfoObj)
    }

    private fun readPackageFromObject(target: Any?): String? {
        if (target == null) return null
        // 反射读取 packageName / package 字段，再尝试 getPackageName() / getPackage()。
        val field = HookUtil.readField(target, "packageName") as? String
        if (!field.isNullOrBlank()) return field
        val packageField = HookUtil.readField(target, "package") as? String
        if (!packageField.isNullOrBlank()) return packageField
        val method = (HookUtil.invokeNoArg(target, "getPackageName") as? String)
            ?: (HookUtil.invokeNoArg(target, "getPackage") as? String)
        return method?.takeIf { it.isNotBlank() }
    }

    private fun resolvePackageByUid(uid: Int): String? = try {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val thread = HookUtil.invokeNoArg(null, "currentActivityThread")
            ?: activityThreadClass.getDeclaredMethod("currentActivityThread").let {
                it.isAccessible = true
                it.invoke(null)
            }
        val context = if (thread != null) HookUtil.invokeNoArg(thread, "getSystemContext") else null
        val pm = if (context != null) HookUtil.invokeNoArg(context, "getPackageManager") else null
        val packages = if (pm != null) {
            val getPackagesForUid = HookUtil.findMethodExact(pm.javaClass, "getPackagesForUid", Int::class.javaPrimitiveType!!)
            @Suppress("UNCHECKED_CAST")
            getPackagesForUid?.invoke(pm, uid) as? Array<String>
        } else {
            null
        }
        packages?.firstOrNull { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    private fun recordHistory(source: String, target: String, action: String) {
        try {
            HistoryStore.recordFromHook(
                HistoryEntry(System.currentTimeMillis(), source, target, action, "system")
            )
        } catch (t: Throwable) {
            AppLog.w("tier1 history record failed: $t")
        }
    }
}
