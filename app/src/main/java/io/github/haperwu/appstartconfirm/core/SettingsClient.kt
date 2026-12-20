package io.github.haperwu.appstartconfirm.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 被 Hook 进程侧（system_server / com.oplus.securitypermission）的配置读取器。
 *
 * 三条互为兜底的通道（任意一条可用即可生效）：
 * 1. **框架远端配置**（主通道）：`XposedInterface.getRemotePreferences(REMOTE_GROUP)`。
 *    数据由框架托管，不依赖模块 App 进程存活，ColorOS 无法靠拦截后台拉起 App 阻断。
 * 2. **主动广播**：模块 App 保存配置后发显式广播，这里的运行时 Receiver 收到后立即刷新。
 * 3. **ContentProvider / ContentObserver / 轮询**：仅在能拿到 Context 时启用
 *    （system_server 需 `ActivityThread.currentActivityThread().getSystemContext()`），
 *    模块 App 不可达时忽略。
 *
 * 都拿不到时使用默认值：enabled=true，rules=空。
 *
 * `isEnabled()` / `rules()` / `isVerboseLog()` 只读 volatile 缓存，无锁、可在高频路径调用。
 */
object SettingsClient {

    private val values = ConcurrentHashMap<String, Any>()
    private val started = AtomicBoolean(false)
    private val remoteListenerRegistered = AtomicBoolean(false)
    private val contextBootstrapStarted = AtomicBoolean(false)

    @Volatile
    private var enabled: Boolean = AppConfig.DEFAULT_ENABLED

    @Volatile
    private var verbose: Boolean = AppConfig.DEFAULT_VERBOSE_LOG

    @Volatile
    private var rulesCache: List<JumpRule> = emptyList()

    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var handler: Handler? = null

    /** 强引用保存远端偏好监听器：libxposed 的 RemotePreferences 用 WeakHashMap 存监听器。 */
    @Volatile
    private var remoteListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val allUri: Uri = AppConfig.notifyUri()

    private const val POLL_INTERVAL_MS = 5000L
    private const val BOOTSTRAP_ATTEMPTS = 6
    private const val BOOTSTRAP_INTERVAL_MS = 1000L

    /** 幂等启动：HandlerThread 上先读远端，再尝试注册广播/观察者/轮询。 */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        val thread = HandlerThread("AppStartConfirm-Settings").apply { start() }
        val h = Handler(thread.looper)
        handler = h
        h.post {
            try {
                refreshRemote()
            } catch (t: Throwable) {
                AppLog.v("settings remote refresh failed: $t")
            }
            bootstrap(h)
        }
    }

    // ---------------- 公共读取（无锁，读 volatile 缓存） ----------------

    fun isEnabled(): Boolean = enabled

    fun rules(): List<JumpRule> = rulesCache

    fun isVerboseLog(): Boolean = verbose

    /** 供日志/诊断用。 */
    fun isLoaded(): Boolean = loaded

    /** 测试/强制刷新：同步重读远端 + Provider 并重建缓存。 */
    fun refreshNow() {
        try {
            refreshRemote()
        } catch (t: Throwable) {
            AppLog.v("refreshNow remote failed: $t")
        }
        val ctx = AppContext.currentOrNull()
        if (ctx != null) {
            refreshFromProvider(ctx)
        } else {
            synchronized(values) { rebuildCacheLocked("refreshNow", true) }
        }
    }

    // ---------------- 通道一：框架远端配置（主通道） ----------------

    private fun refreshRemote(): Boolean {
        val fx = AppLog.framework() ?: return false
        val prefs = try {
            fx.getRemotePreferences(AppConfig.REMOTE_GROUP)
        } catch (t: Throwable) {
            AppLog.v("remote prefs unavailable: $t")
            return false
        }

        try {
            if (remoteListenerRegistered.compareAndSet(false, true)) {
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    try {
                        val h = handler
                        if (h != null) {
                            h.post { refreshRemote() }
                        } else {
                            refreshRemote()
                        }
                    } catch (_: Throwable) {
                    }
                }
                remoteListener = listener
                prefs.registerOnSharedPreferenceChangeListener(listener)
            }
        } catch (t: Throwable) {
            remoteListenerRegistered.set(false)
            AppLog.v("remote prefs listener unsupported: $t")
        }

        val all = try {
            prefs.all
        } catch (t: Throwable) {
            AppLog.v("remote prefs read failed: $t")
            return false
        }
        // 远端存在但为空：视为默认配置（模块 App 可能刚 resetAll 清空）。
        applyValues(mapFromPrefs(all), "remote", replace = true)
        return true
    }

    /** 把 SharedPreferences.all 归一化为「全部已知键」的 map。 */
    private fun mapFromPrefs(all: Map<*, *>): Map<String, Any> {
        val map = HashMap<String, Any>(AppConfig.ALL_KEYS.size)
        for (key in AppConfig.ALL_KEYS) {
            val raw = all[key]
            val default = AppConfig.DEFAULTS[key]
            map[key] = when {
                default is String -> when (raw) {
                    null -> default
                    is String -> raw
                    else -> default
                }
                default is Boolean -> when (raw) {
                    null -> default
                    is Boolean -> raw
                    is Number -> raw.toInt() != 0
                    is String -> raw.trim().lowercase().let { it == "1" || it == "true" }
                    else -> default
                }
                else -> raw ?: default!!
            }
        }
        return map
    }

    // ---------------- 通道二：运行时广播 ----------------

    private fun registerBroadcastReceiver(ctx: Context) {
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    try {
                        val payload: Bundle? = intent?.getBundleExtra(AppConfig.EXTRA_KEYS)
                        val text: Bundle? = intent?.getBundleExtra(AppConfig.EXTRA_TEXT)
                        if (payload == null && text == null) return
                        val map = HashMap<String, Any>()
                        payload?.keySet()?.forEach { key ->
                            val raw = payload.getInt(key)
                            val default = AppConfig.DEFAULTS[key]
                            if (default is Boolean) {
                                map[key] = raw != 0
                            } else if (default is String) {
                                // 字符串型配置以 text Bundle 为准，这里忽略。
                            } else {
                                map[key] = raw
                            }
                        }
                        text?.keySet()?.forEach { key ->
                            text.getString(key)?.let { map[key] = it }
                        }
                        if (map.isNotEmpty()) applyValues(map, "broadcast", replace = false)
                    } catch (t: Throwable) {
                        AppLog.v("config broadcast handling failed: $t")
                    }
                }
            }
            val filter = IntentFilter(AppConfig.ACTION_CONFIG_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                ctx.registerReceiver(receiver, filter)
            }
            AppLog.v("config broadcast receiver registered")
        } catch (t: Throwable) {
            AppLog.w("config broadcast receiver failed: $t")
        }
    }

    // ---------------- 通道三：Provider / ContentObserver / 轮询 ----------------

    private fun bootstrap(h: Handler) {
        if (!contextBootstrapStarted.compareAndSet(false, true)) return
        bootstrapAttempt(h, 1)
    }

    private fun bootstrapAttempt(h: Handler, attempt: Int) {
        val ctx = AppContext.currentOrNull()
        if (ctx == null) {
            if (attempt < BOOTSTRAP_ATTEMPTS) {
                h.postDelayed({ bootstrapAttempt(h, attempt + 1) }, BOOTSTRAP_INTERVAL_MS)
            } else {
                AppLog.v("no context available; running on remote prefs only")
                h.postDelayed({ remoteOnlyPoll(h) }, POLL_INTERVAL_MS)
            }
            return
        }
        registerBroadcastReceiver(ctx)
        try {
            ctx.contentResolver.registerContentObserver(
                allUri,
                true,
                object : ContentObserver(h) {
                    override fun onChange(selfChange: Boolean) {
                        refreshFromProvider(ctx)
                    }
                }
            )
        } catch (t: Throwable) {
            AppLog.v("settings observer not ready: $t")
        }
        refreshFromProvider(ctx)
        h.postDelayed({ poll(ctx, h) }, POLL_INTERVAL_MS)
    }

    private fun poll(ctx: Context, h: Handler) {
        try {
            refreshRemote()
        } catch (t: Throwable) {
            AppLog.v("poll remote failed: $t")
        }
        refreshFromProvider(ctx)
        h.postDelayed({ poll(ctx, h) }, POLL_INTERVAL_MS)
    }

    /** system_server 拿不到 Context 时的兜底：只轮询框架远端配置，不碰 Provider/广播。 */
    private fun remoteOnlyPoll(h: Handler) {
        try {
            refreshRemote()
        } catch (t: Throwable) {
            AppLog.v("remote poll failed: $t")
        }
        h.postDelayed({ remoteOnlyPoll(h) }, POLL_INTERVAL_MS)
    }

    private fun refreshFromProvider(ctx: Context) {
        try {
            val cursor = ctx.contentResolver.query(allUri, null, null, null, null) ?: return
            cursor.use { c ->
                if (c.count == 0) return
                val map = HashMap<String, Any>(c.count)
                val idxK = c.getColumnIndex("k").let { if (it >= 0) it else 0 }
                val idxV = c.getColumnIndex("v").let { if (it >= 0) it else 1 }
                val idxS = c.getColumnIndex("s").let { if (it >= 0) it else 2 }
                while (c.moveToNext()) {
                    val key = c.getString(idxK) ?: continue
                    val number = if (c.isNull(idxV)) 0 else c.getInt(idxV)
                    val text = if (c.columnCount > idxS && !c.isNull(idxS)) c.getString(idxS) else null
                    val default = AppConfig.DEFAULTS[key]
                    map[key] = if (default is String) (text ?: default) else (number != 0)
                }
                if (map.isNotEmpty()) applyValues(map, "provider", replace = false)
            }
        } catch (t: Throwable) {
            AppLog.v("settings provider refresh failed: $t")
        }
    }

    // ---------------- 公共：应用配置值 ----------------

    private fun applyValues(map: Map<String, Any>, source: String, replace: Boolean) {
        synchronized(values) {
            val changed = if (replace) hasChanged(map) else hasChangedPartial(map)
            if (replace) {
                values.clear()
                values.putAll(map)
            } else {
                values.putAll(map)
            }
            loaded = true
            rebuildCacheLocked(source, changed)
        }
    }

    private fun rebuildCacheLocked(source: String, changed: Boolean) {
        val newEnabled = boolValue(values[AppConfig.KEY_ENABLED], AppConfig.DEFAULT_ENABLED)
        val newVerbose = boolValue(values[AppConfig.KEY_VERBOSE_LOG], AppConfig.DEFAULT_VERBOSE_LOG)
        val rulesJson = stringValue(values[AppConfig.KEY_RULES], AppConfig.DEFAULT_RULES)
        val newRules = try {
            RuleMatcher.parse(rulesJson)
        } catch (t: Throwable) {
            AppLog.w("rules parse failed: $t")
            emptyList()
        }
        enabled = newEnabled
        verbose = newVerbose
        rulesCache = newRules
        // 模块 App 进程里 AppLog.verbose 可能由 Application 设置；Hook 进程里没有 Application。
        if (changed) {
            AppLog.i("settings applied from $source: enabled=$newEnabled verbose=$newVerbose rules=${newRules.size}")
        } else {
            AppLog.v("settings reloaded from $source: ${values.size} keys")
        }
    }

    private fun hasChanged(map: Map<String, Any>): Boolean {
        if (values.size != map.size) return true
        for ((key, value) in map) {
            if (!sameValue(values[key], value)) return true
        }
        return false
    }

    private fun hasChangedPartial(map: Map<String, Any>): Boolean {
        for ((key, value) in map) {
            if (!sameValue(values[key], value)) return true
        }
        return false
    }

    private fun sameValue(old: Any?, new: Any?): Boolean {
        if (old == null || new == null) return old == new
        if (old is Boolean && new is Number) return (if (old) 1 else 0) == new.toInt()
        if (new is Boolean && old is Number) return (if (new) 1 else 0) == old.toInt()
        return old == new
    }

    private fun boolValue(v: Any?, default: Boolean): Boolean = when (v) {
        null -> default
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> when (v.trim().lowercase()) {
            "1", "true" -> true
            "0", "false" -> false
            else -> default
        }
        else -> default
    }

    private fun stringValue(v: Any?, default: String): String = when (v) {
        null -> default
        is String -> v
        else -> default
    }
}
