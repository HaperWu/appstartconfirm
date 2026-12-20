package io.github.haperwu.appstartconfirm.core

import android.app.Application
import android.content.Context

/**
 * 获取当前进程的 Application / Context。
 *
 * 通过反射访问隐藏 API `android.app.ActivityThread`：
 * - 普通 app 进程（com.oplus.securitypermission、模块 App）：
 *   `ActivityThread.currentApplication()` 返回 Application。
 * - system_server：`currentApplication()` 通常返回 null，
 *   回退到 `ActivityThread.currentActivityThread().getSystemContext()`
 *   （部分实现再尝试 `getSystemUiContext()`）。
 *
 * 失败返回 null，绝不抛异常。拿到非空 Context 后缓存（Application / 系统 Context 都是长生命周期对象）。
 */
object AppContext {

    private const val ACTIVITY_THREAD = "android.app.ActivityThread"

    @Volatile
    private var cached: Context? = null

    /** 仅返回 Application；system_server 里为 null。 */
    fun currentApplicationOrNull(): Application? {
        (cached as? Application)?.let { return it }
        return tryCurrentApplication()?.also { cached = it }
    }

    /**
     * 返回可用的 Context：优先 Application，其次 system_server 的系统 Context。
     * 用于 Hook 进程里写历史记录（ContentResolver.call / sendBroadcast）。
     */
    fun currentOrNull(): Context? {
        cached?.let { return it }
        tryCurrentApplication()?.let { cached = it; return it }
        trySystemContext()?.let { cached = it; return it }
        return null
    }

    /** 清空缓存（测试/诊断用）。 */
    fun reset() {
        cached = null
    }

    /**
     * 允许调用方主动提供一个已知有效的 Context。
     *
     * 用于 Hook 进程里反射被 hidden-API 策略拦截、但手头已经有 Activity / Application 的场景
     * （例如回退弹窗 Hook 里拿到 Activity 后调用 `AppContext.remember(activity.applicationContext)`），
     * 以启用历史记录写入与配置刷新。
     */
    fun remember(context: Context?) {
        if (context != null) cached = context.applicationContext ?: context
    }

    private fun tryCurrentApplication(): Application? = try {
        val at = Class.forName(ACTIVITY_THREAD)
        at.getMethod("currentApplication").invoke(null) as? Application
    } catch (_: Throwable) {
        null
    }

    private fun trySystemContext(): Context? {
        return try {
            val at = Class.forName(ACTIVITY_THREAD)
            val thread = at.getMethod("currentActivityThread").invoke(null) ?: return null
            try {
                (at.getMethod("getSystemContext").invoke(thread) as? Context)?.let { return it }
            } catch (_: Throwable) {
            }
            try {
                (at.getMethod("getSystemUiContext").invoke(thread) as? Context)?.let { return it }
            } catch (_: Throwable) {
            }
            null
        } catch (_: Throwable) {
            null
        }
    }
}

/** 顶层兼容入口（与契约里的 `fun currentApplicationOrNull()` 对应）。 */
fun currentApplicationOrNull(): Application? = AppContext.currentApplicationOrNull()
