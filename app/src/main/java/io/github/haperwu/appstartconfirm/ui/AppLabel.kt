package io.github.haperwu.appstartconfirm.ui

import android.content.Context
import io.github.haperwu.appstartconfirm.core.AppInfo

/**
 * 把规则里存储的包名解析成可读标签。
 *
 * 优先用已加载的 launcher 应用列表（含系统应用），查不到时回退 PackageManager，
 * 再回退包名本身。仅供 UI 展示，不参与规则匹配逻辑。
 */
object AppLabel {

    fun resolve(context: Context, packageName: String, apps: List<AppInfo>): String {
        if (packageName.isBlank()) return packageName
        if (packageName == "*") return "*（任意应用）"
        apps.firstOrNull { it.packageName == packageName }?.let { return it.label }
        return try {
            val ai = context.packageManager.getApplicationInfo(packageName, 0)
            val label = context.packageManager.getApplicationLabel(ai).toString()
            label.ifBlank { packageName }
        } catch (_: Throwable) {
            packageName
        }
    }
}
