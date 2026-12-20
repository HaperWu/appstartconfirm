package io.github.haperwu.appstartconfirm.hook

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import io.github.haperwu.appstartconfirm.core.AppContext
import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.HistoryEntry
import io.github.haperwu.appstartconfirm.core.HistoryStore
import io.github.haperwu.appstartconfirm.core.JumpAction
import io.github.haperwu.appstartconfirm.core.RuleMatcher
import io.github.haperwu.appstartconfirm.core.SettingsClient
import java.util.Collections
import java.util.WeakHashMap

/**
 * Tier2 回退：当 Tier1 不可用时，在 securitypermission 的确认弹窗 Activity
 * 内按规则自动点击允许/拒绝按钮。
 *
 * 该 Hook 运行在 com.oplus.securitypermission 进程；Tier1 已安装时不冲突。
 */
object ConfirmDialogFallbackHook {

    private const val SELF_PACKAGE = "com.oplus.securitypermission"
    private const val DELAY_MS = 200L
    private const val MAX_VIEWS = 2000

    private val TARGET_CLASSES = arrayOf(
        "com.oplusos.securitypermission.permission.ui.AppStartConfirmDialogActivity",
        "com.oplusos.securitypermission.permission.ui.activity.AppStartConfirmDialogActivity",
        "com.oplusos.securitypermission.permission.ui.AppStartConfirmActivity"
    )

    private val CALLER_KEYS = arrayOf(
        "caller_package",
        "caller_pkg",
        "callerPkg",
        "source_package",
        "calling_package"
    )

    private val TARGET_KEYS = arrayOf(
        "callee_package",
        "target_package",
        "targetPkg",
        "package_name"
    )

    private val NESTED_INTENT_KEYS = arrayOf(
        Intent.EXTRA_INTENT,
        "sourceIntent"
    )

    @Volatile
    private var installed = false

    /** 同一 Activity 实例只安排一次点击尝试，避免 onCreate/onResume 重复触发。 */
    private val scheduled: MutableMap<Activity, Boolean> =
        Collections.synchronizedMap(WeakHashMap())

    fun hook(classLoader: ClassLoader) {
        if (installed) {
            AppLog.v("fallback hook already installed")
            return
        }
        try {
            val clazz = findTargetClass(classLoader)
            if (clazz == null) {
                AppLog.w("fallback target classes not found in classLoader")
                return
            }

            var any = false
            val onCreate = HookUtil.findMethodExact(clazz, "onCreate", Bundle::class.java)
            if (onCreate != null) {
                val ok = HookUtil.hook(onCreate, "appstartconfirm-fallback-create") { call ->
                    val result = call.proceed()
                    try {
                        scheduleIfNeeded(call.thisObject)
                    } catch (t: Throwable) {
                        AppLog.e("fallback onCreate post-handle failed", t)
                    }
                    result
                }
                if (ok) any = true
                else AppLog.w("fallback onCreate hook failed: ${clazz.name}")
            } else {
                AppLog.w("fallback onCreate(Bundle) not found: ${clazz.name}")
            }

            val onResume = HookUtil.findMethodExact(clazz, "onResume")
            if (onResume != null) {
                val ok = HookUtil.hook(onResume, "appstartconfirm-fallback-resume") { call ->
                    val result = call.proceed()
                    try {
                        scheduleIfNeeded(call.thisObject)
                    } catch (t: Throwable) {
                        AppLog.e("fallback onResume post-handle failed", t)
                    }
                    result
                }
                if (ok) any = true
                else AppLog.w("fallback onResume hook failed: ${clazz.name}")
            } else {
                AppLog.w("fallback onResume() not found: ${clazz.name}")
            }

            if (any) {
                installed = true
                AppLog.i("fallback hook installed: ${clazz.name}")
            }
        } catch (t: Throwable) {
            AppLog.e("fallback hook setup failed", t)
        }
    }

    private fun findTargetClass(classLoader: ClassLoader): Class<*>? {
        for (name in TARGET_CLASSES) {
            try {
                val clazz = Class.forName(name, false, classLoader)
                AppLog.i("fallback target resolved: $name")
                return clazz
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun scheduleIfNeeded(thisObject: Any?) {
        val activity = thisObject as? Activity ?: return
        if (!SettingsClient.isEnabled()) return
        synchronized(scheduled) {
            if (scheduled.containsKey(activity)) return
            scheduled[activity] = true
        }
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({
            try {
                handleActivity(activity)
            } catch (t: Throwable) {
                AppLog.e("fallback handle failed", t)
            }
        }, DELAY_MS)
    }

    private fun handleActivity(activity: Activity) {
        if (activity.isFinishing) return
        if (activity.isDestroyed) return
        try {
            AppContext.remember(activity.applicationContext)
        } catch (_: Throwable) {
        }
        if (!SettingsClient.isEnabled()) return

        val intent = activity.intent
        val resolve = resolvePackages(intent)
        val caller = resolve.first
        val target = resolve.second
        if (caller.isNullOrBlank() || target.isNullOrBlank()) {
            AppLog.w(
                "fallback packages unresolved: caller=$caller target=$target " +
                    "extraKeys=${intent?.extras?.keySet()?.joinToString()}"
            )
            return
        }

        val action = RuleMatcher.find(SettingsClient.rules(), caller, target)
        if (action == null) {
            AppLog.v("fallback no rule: $caller -> $target")
            return
        }

        val decor = activity.window?.decorView
        if (decor == null) {
            AppLog.w("fallback decorView unavailable: $caller -> $target")
            return
        }

        var button = findActionButton(decor, activity, action)
        if (button == null) {
            // 部分弹窗实际挂在 Dialog 的独立 Window 中，decorView 遍历不到时检查当前对话框窗口。
            val dialogButton = findDialogActionButton(activity, action)
            if (dialogButton == null) {
                AppLog.w("fallback button not found: action=$action $caller -> $target")
                return
            }
            button = dialogButton
        }

        val clicked = clickView(button)
        if (!clicked) {
            AppLog.w("fallback click not handled: action=$action view=${describe(button, activity)}")
            return
        }

        AppLog.i(
            "fallback ${action.name} clicked: $caller -> $target " +
                "view=${describe(button, activity)}"
        )
        recordHistory(caller, target, action.name)
    }

    private fun resolvePackages(intent: Intent?): Pair<String?, String?> {
        if (intent == null) return Pair(null, null)
        val caller = firstNonBlank(
            *CALLER_KEYS.map { key -> stringExtra(intent, key) }.toTypedArray()
        )
        val targetCandidates = ArrayList<String?>()
        targetCandidates.add(nestedIntentTarget(intent))
        TARGET_KEYS.forEach { key -> targetCandidates.add(stringExtra(intent, key)) }
        targetCandidates.add(stringExtra(intent, "extra_package_name"))
        // extra_package_name 在 ColorOS 上是 securitypermission 自身，需要过滤后再用。
        val target = targetCandidates.firstOrNull { candidate ->
            !candidate.isNullOrBlank() && candidate != SELF_PACKAGE
        }
        return Pair(caller, target)
    }

    private fun nestedIntentTarget(intent: Intent): String? {
        for (key in NESTED_INTENT_KEYS) {
            val nested = try {
                intent.getParcelableExtra(key, Intent::class.java)
            } catch (_: Throwable) {
                try {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(key) as? Intent
                } catch (_: Throwable) {
                    null
                }
            } ?: continue
            val pkg = nested.component?.packageName
            if (!pkg.isNullOrBlank()) return pkg
        }
        return null
    }

    private fun stringExtra(intent: Intent, key: String): String? = try {
        intent.getStringExtra(key)?.trim()?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }

    private fun findActionButton(root: View, activity: Activity, action: JumpAction): View? {
        val views = ArrayList<View>(64)
        collectViews(root, views)
        var best: View? = null
        var bestScore = Int.MAX_VALUE
        for (view in views) {
            if (view.visibility != View.VISIBLE) continue
            if (!view.isEnabled) continue
            if (view !is TextView && view !is Button) continue
            val idName = idName(view, activity)
            val text = view.text?.toString()?.trim().orEmpty()
            val score = scoreCandidate(view, idName, text, action)
            if (score < bestScore) {
                bestScore = score
                best = view
            }
        }
        return best
    }

    private fun findDialogActionButton(activity: Activity, action: JumpAction): View? {
        return try {
            // Activity 自身 decorView 以外的对话框（例如 mA/M dialog 字段）兜底：
            // 只读取该 Activity 实例上的 Dialog 字段，失败即安全返回。
            val dialog = HookUtil.readField(activity, "mDialog")
                ?: HookUtil.readField(activity, "dialog")
                ?: return null
            val dialogWindow = HookUtil.invokeNoArg(dialog, "getWindow") ?: return null
            val decor = HookUtil.readField(dialogWindow, "mDecor")
                ?: HookUtil.invokeNoArg(dialogWindow, "getDecorView")
                ?: return null
            val view = decor as? View ?: return null
            findActionButton(view, activity, action)
        } catch (_: Throwable) {
            null
        }
    }

    private fun collectViews(root: View, out: MutableList<View>) {
        if (out.size >= MAX_VIEWS) return
        out.add(root)
        if (root is ViewGroup) {
            val count = root.childCount
            for (i in 0 until count) {
                if (out.size >= MAX_VIEWS) return
                val child = root.getChildAt(i) ?: continue
                collectViews(child, out)
            }
        }
    }

    /**
     * 分数越小越优先：id 命中优先于文本命中，Button 略优先于普通 TextView。
     * 不匹配返回 Int.MAX_VALUE。
     */
    private fun scoreCandidate(
        view: View,
        idName: String,
        text: String,
        action: JumpAction
    ): Int {
        val id = idName.lowercase()
        val textLower = text.lowercase()
        val buttonBias = if (view is Button) 0 else 1
        return when (action) {
            JumpAction.ALLOW -> {
                val idMatch = id.contains("allow") &&
                    !id.contains("disallow") &&
                    !id.contains("not_allow")
                if (idMatch) return 0 + buttonBias
                if (isAllowText(text, textLower)) return 2 + buttonBias
                Int.MAX_VALUE
            }
            JumpAction.DENY -> {
                val idMatch = id.contains("deny") ||
                    id.contains("cancel") ||
                    id.contains("disallow")
                if (idMatch) return 0 + buttonBias
                if (isDenyText(text, textLower)) return 2 + buttonBias
                Int.MAX_VALUE
            }
        }
    }

    private fun isAllowText(text: String, lower: String): Boolean {
        if (text.isEmpty()) return false
        if (text == "允许" ||
            text == "打开" ||
            text == "始终允许" ||
            text == "仅本次允许" ||
            text == "仅本次跳转" ||
            text == "始终允许打开" ||
            text == "30天内允许"
        ) return true
        if (text.startsWith("始终允许")) return true
        return lower == "allow" ||
            lower == "always allow" ||
            lower == "open" ||
            lower == "allow only once" ||
            lower == "allow this time" ||
            lower == "always allow open" ||
            lower == "allow for 30 days"
    }

    private fun isDenyText(text: String, lower: String): Boolean {
        if (text.isEmpty()) return false
        if (text == "拒绝" ||
            text == "取消" ||
            text == "不允许" ||
            text == "禁止" ||
            text == "本次禁止" ||
            text == "永久禁止"
        ) return true
        return lower == "deny" ||
            lower == "cancel" ||
            lower == "disallow" ||
            lower == "don't allow" ||
            lower == "never allow"
    }

    private fun idName(view: View, activity: Activity): String {
        if (view.id == View.NO_ID) return ""
        return try {
            activity.resources.getResourceEntryName(view.id)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun clickView(view: View): Boolean {
        if (view.performClick()) return true
        var parent = view.parent
        var depth = 0
        while (parent is View && depth < 4) {
            if (parent.isClickable && parent.performClick()) return true
            parent = parent.parent
            depth++
        }
        return false
    }

    private fun describe(view: View, activity: Activity): String {
        val text = (view as? TextView)?.text?.toString()?.trim().orEmpty()
        return "id=${idName(view, activity)} text=$text class=${view.javaClass.name}"
    }

    private fun recordHistory(source: String, target: String, action: String) {
        try {
            HistoryStore.recordFromHook(
                HistoryEntry(System.currentTimeMillis(), source, target, action, "fallback")
            )
        } catch (t: Throwable) {
            AppLog.w("fallback history record failed: $t")
        }
    }
}
