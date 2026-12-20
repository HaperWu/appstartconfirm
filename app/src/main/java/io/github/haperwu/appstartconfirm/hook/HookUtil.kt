package io.github.haperwu.appstartconfirm.hook

import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * libxposed API 102 的 Hook 封装。
 *
 * 约定：
 * - 处理器正常返回时，返回值就是被 Hook 方法的返回值（null 也合法）。
 * - 处理器通过 [HookCall.result] / [HookCall.setResult] 显式设置结果时，
 *   封装返回该结果。
 * - 处理器自己调用 [HookCall.proceed] 时，返回的也是最终结果。
 * - 处理器抛异常时，若尚未 proceed，则调用原方法兜底并记录日志。
 */
class HookCall(val chain: XposedInterface.Chain) {

    private var _proceeded: Boolean = false
    private var _resultSet: Boolean = false
    private var _result: Any? = null

    /** 处理器是否已经调用过 [proceed]。 */
    val proceeded: Boolean
        get() = _proceeded

    /** 被 Hook 的实例（this）。 */
    val thisObject: Any?
        get() = chain.getThisObject()

    /** 被 Hook 方法的参数列表。 */
    val args: List<Any?>
        get() = chain.getArgs()

    fun arg(index: Int): Any? = chain.getArg(index)

    /** 调用原方法，并标记已 proceed。 */
    fun proceed(): Any? {
        _proceeded = true
        return chain.proceed()
    }

    /** 显式设置结果；封装会优先返回这里设置的值。 */
    var result: Any?
        get() = _result
        set(value) {
            _result = value
            _resultSet = true
        }

    fun setResult(value: Any?): HookCall {
        result = value
        return this
    }

    internal fun hasExplicitResult(): Boolean = _resultSet
}

object HookUtil {

    @Volatile
    private var module: XposedInterface? = null

    fun attach(fx: XposedInterface) {
        module = fx
    }

    fun hook(
        executable: Executable,
        id: String,
        handler: (HookCall) -> Any?
    ): Boolean {
        val fx = module ?: run {
            AppLog.e("hook skipped (no framework): $id")
            return false
        }
        return try {
            try {
                executable.isAccessible = true
            } catch (_: Throwable) {
            }
            try {
                fx.deoptimize(executable)
            } catch (_: Throwable) {
            }
            fx.hook(executable)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val call = HookCall(chain)
                        return try {
                            val value = handler(call)
                            if (call.hasExplicitResult()) call.result else value
                        } catch (t: Throwable) {
                            AppLog.e("hook handler failed: $id", t)
                            if (!call.proceeded) {
                                try {
                                    call.proceed()
                                } catch (original: Throwable) {
                                    AppLog.e("hook fallback proceed failed: $id", original)
                                    null
                                }
                            } else {
                                null
                            }
                        }
                    }
                })
            true
        } catch (t: Throwable) {
            AppLog.e("hook install failed: $id", t)
            false
        }
    }

    /** 兼容带框架参数的调用形式。 */
    fun hook(
        fx: XposedInterface,
        executable: Executable,
        id: String,
        handler: (HookCall) -> Any?
    ): Boolean {
        module = fx
        return hook(executable, id, handler)
    }

    fun hookMethod(
        id: String,
        clazz: Class<*>,
        name: String,
        vararg types: Class<*>,
        handler: (HookCall) -> Any?
    ): Boolean {
        val method = findMethodExact(clazz, name, *types) ?: run {
            AppLog.w("hook target missing: $id (${clazz.name}.$name)")
            return false
        }
        return hook(method, id, handler).also { ok ->
            if (ok) AppLog.i("hook ok: $id")
        }
    }

    fun findMethodExact(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, *params).also { it.isAccessible = true }
            } catch (_: Throwable) {
            }
            current = current.superclass
        }
        return null
    }

    fun findMethodByName(clazz: Class<*>, name: String, paramCount: Int? = null): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val matches = try {
                current.declaredMethods.filter { method ->
                    method.name == name && (paramCount == null || method.parameterCount == paramCount)
                }
            } catch (_: Throwable) {
                emptyList()
            }
            if (matches.size == 1) {
                matches[0].isAccessible = true
                return matches[0]
            }
            current = current.superclass
        }
        return null
    }

    fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).also { it.isAccessible = true }
            } catch (_: Throwable) {
            }
            current = current.superclass
        }
        return null
    }

    fun readField(target: Any?, name: String): Any? = try {
        if (target == null) null else findField(target.javaClass, name)?.get(target)
    } catch (_: Throwable) {
        null
    }

    fun invokeNoArg(target: Any?, name: String): Any? = try {
        if (target == null) null else findMethodExact(target.javaClass, name)?.invoke(target)
    } catch (_: Throwable) {
        null
    }
}
