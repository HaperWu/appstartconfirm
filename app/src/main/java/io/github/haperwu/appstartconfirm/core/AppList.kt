package io.github.haperwu.appstartconfirm.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** 可供规则选择的应用（包名 + 显示名）。 */
data class AppInfo(
    val packageName: String,
    val label: String
)

/**
 * 查询所有带桌面图标（MAIN/LAUNCHER）的应用。
 *
 * 模块 Manifest 已声明 `<queries>` 的 MAIN/LAUNCHER intent，不需要
 * QUERY_ALL_PACKAGES 权限。去重（同一包名多个 launcher activity 只留一个）、
 * 排除自身包名；label 解析失败用包名兜底；按 label 排序，系统应用排后。
 */
object AppList {

    fun loadInstalledApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        } catch (t: Throwable) {
            AppLog.w("query launchable activities failed", t)
            return emptyList()
        }
        val seen = HashSet<String>(resolved.size)
        val result = ArrayList<Pair<AppInfo, Boolean>>(resolved.size)
        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == AppConfig.PACKAGE) continue
            if (!seen.add(pkg)) continue
            val appInfo = activityInfo.applicationInfo
            val label = if (appInfo == null) pkg else try {
                pm.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() } ?: pkg
            } catch (_: Throwable) {
                pkg
            }
            val system = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            result.add(AppInfo(pkg, label) to system)
        }
        result.sortWith(
            compareBy<Pair<AppInfo, Boolean>>(
                { if (it.second) 1 else 0 },
                { it.first.label.lowercase() },
                { it.first.packageName }
            )
        )
        return result.map { it.first }
    }
}

/** 契约要求的顶层入口：等价于 [AppList.loadInstalledApps]。 */
fun loadInstalledApps(context: Context): List<AppInfo> = AppList.loadInstalledApps(context)
