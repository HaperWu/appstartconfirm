package io.github.haperwu.appstartconfirm.core

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val time: Long,          // System.currentTimeMillis()
    val source: String,      // 来源包名
    val target: String,      // 目标包名
    val action: String,      // "ALLOW" | "DENY"
    val mode: String         // "system"（Tier1 框架 hook）| "fallback"（弹窗自动点选）
)

/**
 * 跳转历史持久化。
 *
 * - 模块 App 进程：SharedPreferences "history"，值为 JSON 数组，最多 [MAX_ENTRIES] 条，新的在前。
 * - Hook 进程（system_server / com.oplus.securitypermission）：通过 ContentResolver.call
 *   到 SettingsProvider 的 `record_jump`（ColorOS 可能拦截后台拉起模块 App），失败时再发显式广播兜底。
 */
object HistoryStore {

    const val ACTION_JUMP_HISTORY = "io.github.haperwu.appstartconfirm.ACTION_JUMP_HISTORY"
    const val EXTRA_SOURCE = "source"
    const val EXTRA_TARGET = "target"
    const val EXTRA_ACTION = "action"
    const val EXTRA_MODE = "mode"
    const val EXTRA_TIME = "time"
    const val METHOD_RECORD = "record_jump"

    const val PREF_NAME = "history"
    const val MAX_ENTRIES = 300
    const val MODE_SYSTEM = "system"
    const val MODE_FALLBACK = "fallback"

    private val settingsUri: Uri = Uri.parse("content://${AppConfig.AUTHORITY}")

    private fun prefs(context: Context): SharedPreferences {
        val storage = try {
            context.createDeviceProtectedStorageContext()
        } catch (_: Throwable) {
            context
        }
        return storage.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun list(context: Context): List<HistoryEntry> {
        val raw = try {
            prefs(context).getString("entries", "[]").orEmpty()
        } catch (_: Throwable) {
            return emptyList()
        }
        if (raw.isBlank()) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (_: Throwable) {
            return emptyList()
        }
        val out = ArrayList<HistoryEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val entry = fromJson(obj) ?: continue
            out.add(entry)
        }
        return out
    }

    fun add(context: Context, entry: HistoryEntry) {
        if (!isValid(entry)) return
        try {
            synchronized(this) {
                val current = list(context)
                val merged = ArrayList<HistoryEntry>(minOf(current.size + 1, MAX_ENTRIES))
                merged.add(entry)
                for (old in current) {
                    if (merged.size >= MAX_ENTRIES) break
                    merged.add(old)
                }
                val array = JSONArray()
                for (item in merged) {
                    array.put(toJson(item))
                }
                prefs(context).edit().putString("entries", array.toString()).apply()
                AppLog.i("history added: ${entry.source} -> ${entry.target} ${entry.action} (${entry.mode}) total=${merged.size}")
            }
        } catch (t: Throwable) {
            AppLog.w("history add failed", t)
        }
    }

    fun clear(context: Context) {
        try {
            synchronized(this) {
                prefs(context).edit().putString("entries", "[]").apply()
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * hook 进程侧：写入历史到模块 App。
     *
     * 通道一：ContentResolver.call 到 SettingsProvider 的 record_jump。
     * 通道二（仅通道一失败或返回 ok=false）：显式广播 ACTION_JUMP_HISTORY（FLAG_INCLUDE_STOPPED_PACKAGES）。
     * 绝不抛异常。
     */
    fun recordFromHook(entry: HistoryEntry) {
        if (!isValid(entry)) return
        var recorded = false
        val ctx = AppContext.currentOrNull()
        if (ctx != null) {
            try {
                val extras = Bundle().apply {
                    putString(EXTRA_SOURCE, entry.source)
                    putString(EXTRA_TARGET, entry.target)
                    putString(EXTRA_ACTION, entry.action)
                    putString(EXTRA_MODE, entry.mode)
                    putLong(EXTRA_TIME, entry.time)
                }
                val result = ctx.contentResolver.call(settingsUri, METHOD_RECORD, null, extras)
                recorded = result?.getBoolean("ok", false) == true
            } catch (t: Throwable) {
                AppLog.v("history provider call failed: $t")
            }
            if (!recorded) {
                try {
                    val intent = Intent(ACTION_JUMP_HISTORY).apply {
                        setPackage(AppConfig.PACKAGE)
                        addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        putExtra(EXTRA_SOURCE, entry.source)
                        putExtra(EXTRA_TARGET, entry.target)
                        putExtra(EXTRA_ACTION, entry.action)
                        putExtra(EXTRA_MODE, entry.mode)
                        putExtra(EXTRA_TIME, entry.time)
                    }
                    ctx.sendBroadcast(intent)
                } catch (t: Throwable) {
                    AppLog.v("history broadcast failed: $t")
                }
            }
        } else {
            AppLog.v("history skipped: no context")
        }
    }

    /** Provider/Receiver 里调用：解析并追加（校验字段合法性）。 */
    fun recordFromBundle(context: Context, bundle: Bundle?) {
        if (bundle == null) return
        val source = bundle.getString(EXTRA_SOURCE)?.trim().orEmpty()
        val target = bundle.getString(EXTRA_TARGET)?.trim().orEmpty()
        if (source.isEmpty() || target.isEmpty()) return
        val actionRaw = bundle.getString(EXTRA_ACTION)?.trim()?.uppercase() ?: return
        val action: String = when (actionRaw) {
            "ALLOW" -> "ALLOW"
            "DENY" -> "DENY"
            else -> return
        }
        val modeRaw = bundle.getString(EXTRA_MODE)?.trim()?.lowercase()
        val mode: String = when (modeRaw) {
            MODE_FALLBACK -> MODE_FALLBACK
            else -> MODE_SYSTEM
        }
        var time = bundle.getLong(EXTRA_TIME, 0L)
        if (time <= 0L) time = System.currentTimeMillis()
        add(context, HistoryEntry(time, source, target, action, mode))
    }

    private fun isValid(entry: HistoryEntry): Boolean =
        entry.source.isNotBlank() && entry.target.isNotBlank() &&
            (entry.action == "ALLOW" || entry.action == "DENY") &&
            (entry.mode == MODE_SYSTEM || entry.mode == MODE_FALLBACK)

    private fun toJson(entry: HistoryEntry): JSONObject = JSONObject().apply {
        put("time", entry.time)
        put("source", entry.source)
        put("target", entry.target)
        put("action", entry.action)
        put("mode", entry.mode)
    }

    private fun fromJson(obj: JSONObject): HistoryEntry? {
        val source = obj.optString("source").trim()
        val target = obj.optString("target").trim()
        if (source.isEmpty() || target.isEmpty()) return null
        val action = obj.optString("action").trim().uppercase()
        if (action != "ALLOW" && action != "DENY") return null
        val mode = obj.optString("mode").trim().lowercase().ifEmpty { MODE_SYSTEM }
        val time = obj.optLong("time", 0L)
        return HistoryEntry(time, source, target, action, mode)
    }
}
