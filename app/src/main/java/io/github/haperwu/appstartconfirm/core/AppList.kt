package io.github.haperwu.appstartconfirm.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** 可供规则选择的应用（包名 + 显示名 + 展示用元数据）。 */
data class AppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean = false,
    val hasLauncher: Boolean = false
)

/**
 * 查询设备上全部已安装应用（不限于带桌面图标的 launcher 应用）。
 *
 * 依赖 Manifest 声明的 QUERY_ALL_PACKAGES + ColorOS 私有权限
 * com.android.permission.GET_INSTALLED_APPS：只按 MAIN/LAUNCHER 过滤只能
 * 拿到约 50 个包，而跳转来源/目标经常是没有桌面入口的应用（系统组件、
 * 服务类应用等）；在 ColorOS 上缺少 GET_INSTALLED_APPS 时
 * getInstalledApplications 会被系统裁剪为仅返回自身，此时自动回退到
 * launcher 查询，避免出现空列表。
 * 排序：有桌面入口的排前、用户应用优先于系统应用，同组内按 label 排序。
 */
object AppList {

    const val PERM_GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS"

    /**
     * 是否尚未授予 ColorOS 的读取应用列表运行时权限。
     *
     * 该权限由 ColorOS 系统声明（对普通应用不可见，getPermissionInfo 会抛
     * NameNotFoundException），只能用 checkSelfPermission 判定；其它 ROM 上
     * 该权限不存在时返回的同样是 DENIED，但那边 getInstalledApplications 能
     * 正常返回列表，调用方只在列表为空时才会真正发起申请/提示。
     */
    fun needsAppListPermission(context: Context): Boolean = try {
        context.checkSelfPermission(PERM_GET_INSTALLED_APPS) != PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /** 枚举结果：apps 为可用应用列表，fullAccess 表示系统是否返回了完整清单（未被裁剪为仅自身）。 */
    data class Result(val apps: List<AppInfo>, val fullAccess: Boolean)

    fun loadInstalledApps(context: Context): List<AppInfo> = loadInstalledAppsResult(context).apps

    fun loadInstalledAppsResult(context: Context): Result {
        val pm = context.packageManager
        val launcherPackages = launcherPackages(pm)
        val installed = try {
            pm.getInstalledApplications(0)
        } catch (t: Throwable) {
            AppLog.w("getInstalledApplications failed", t)
            emptyList()
        }
        val full = installed.filter { it.packageName != AppConfig.PACKAGE }
        if (full.isEmpty()) {
            // 被系统裁剪（无 GET_INSTALLED_APPS）时退回桌面入口列表。
            AppLog.w("installed app list empty (missing GET_INSTALLED_APPS?), fallback to launcher")
            return Result(launcherApps(pm, launcherPackages), fullAccess = false)
        }
        val seen = HashSet<String>(installed.size)
        val result = ArrayList<Pair<AppInfo, Boolean>>(installed.size)
        for (appInfo in installed) {
            val pkg = appInfo.packageName ?: continue
            if (pkg == AppConfig.PACKAGE) continue
            if (!seen.add(pkg)) continue
            val label = try {
                pm.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() } ?: pkg
            } catch (_: Throwable) {
                pkg
            }
            val system = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            result.add(
                AppInfo(
                    packageName = pkg,
                    label = label,
                    isSystem = system,
                    hasLauncher = pkg in launcherPackages
                ) to system
            )
        }
        return Result(sort(result), fullAccess = true)
    }

    private fun sort(items: List<Pair<AppInfo, Boolean>>): List<AppInfo> {
        val sorted = items.sortedWith(
            compareBy<Pair<AppInfo, Boolean>>(
                { if (it.first.hasLauncher) 0 else 1 },
                { if (it.second) 1 else 0 },
                { it.first.label.lowercase() },
                { it.first.packageName }
            )
        )
        return sorted.map { it.first }
    }

    private fun launcherApps(pm: PackageManager, launcherPackages: Set<String>): List<AppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            // 不能用 MATCH_DEFAULT_ONLY：ColorOS 上大量桌面入口（如音乐）的
            // MAIN/LAUNCHER filter 没有声明 CATEGORY_DEFAULT，带上该 flag 会被
            // 过滤掉，导致有桌面图标的应用被误标为「无桌面入口」。
            pm.queryIntentActivities(intent, 0)
        } catch (t: Throwable) {
            AppLog.w("query launchable activities failed", t)
            return emptyList()
        }
        val seen = HashSet<String>(resolved.size)
        val result = ArrayList<Pair<AppInfo, Boolean>>(resolved.size)
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == AppConfig.PACKAGE) continue
            if (!seen.add(pkg)) continue
            val appInfo = ai.applicationInfo
            val label = if (appInfo == null) pkg else try {
                pm.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() } ?: pkg
            } catch (_: Throwable) {
                pkg
            }
            val system = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            result.add(
                AppInfo(pkg, label, isSystem = system, hasLauncher = true) to system
            )
        }
        return sort(result)
    }

    private fun launcherPackages(pm: PackageManager): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try {
            pm.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toHashSet()
        } catch (t: Throwable) {
            AppLog.w("query launchable activities failed", t)
            emptySet()
        }
    }
}

/** 契约要求的顶层入口：等价于 [AppList.loadInstalledApps]。 */
fun loadInstalledApps(context: Context): List<AppInfo> = AppList.loadInstalledApps(context)
