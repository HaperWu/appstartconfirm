package io.github.haperwu.appstartconfirm.config

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.haperwu.appstartconfirm.core.AppConfig
import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.HistoryStore

/**
 * 配置读取 + 历史写入通道（沿用 Manifest 已声明的 `.config.SettingsProvider`）。
 *
 * query:
 *   content://io.github.haperwu.appstartconfirm.settings/__all__ → 全部配置
 *   content://io.github.haperwu.appstartconfirm.settings/<key>  → 单个配置
 *   列固定为 k（键）, v（toInt 数值）, s（String 值，非字符串为空串）。
 *
 * call("record_jump"):
 *   只接受 system_server（SYSTEM_UID=1000）、com.oplus.securitypermission、本应用 uid；
 *   通过 HistoryStore.recordFromBundle 追加历史，返回 Bundle{"ok": Boolean}。
 *
 * 写入只发生在模块 App 进程内部（SharedPreferences），Provider 不接受写请求。
 */
class SettingsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val all: Map<String, *> = try {
            AppConfig.prefs(ctx).all
        } catch (t: Throwable) {
            AppLog.w("settings query failed: $uri", t)
            emptyMap<String, Any?>()
        }
        val cursor = MatrixCursor(arrayOf("k", "v", "s"))
        val key = uri.lastPathSegment
        try {
            if (key.isNullOrEmpty() || key == AppConfig.KEY_ALL) {
                for ((k, v) in all) {
                    cursor.addRow(rowOf(k, v))
                }
            } else {
                val value = all[key] ?: return cursor
                cursor.addRow(rowOf(key, value))
            }
        } catch (t: Throwable) {
            AppLog.e("settings rows failed: $uri", t)
        }
        return cursor
    }

    private fun rowOf(key: String, value: Any?): Array<Any> = arrayOf(
        key,
        AppConfig.toInt(value),
        if (value is String) value else ""
    )

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.appstartconfirm.settings"

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != HistoryStore.METHOD_RECORD) return null
        val ctx = context ?: return null
        val caller = Binder.getCallingUid()
        if (!isTrustedCaller(ctx, caller)) {
            AppLog.w("record_jump rejected: caller uid=$caller")
            return Bundle().apply { putBoolean("ok", false) }
        }
        return try {
            HistoryStore.recordFromBundle(ctx, extras)
            Bundle().apply { putBoolean("ok", true) }
        } catch (t: Throwable) {
            AppLog.w("record_jump failed", t)
            Bundle().apply { putBoolean("ok", false) }
        }
    }

    /** 允许：system_server(1000)、本应用、com.oplus.securitypermission。 */
    private fun isTrustedCaller(ctx: android.content.Context, callerUid: Int): Boolean {
        if (callerUid == Process.SYSTEM_UID) return true
        val ownUid = try {
            ctx.applicationInfo?.uid ?: -1
        } catch (_: Throwable) {
            -1
        }
        if (ownUid >= 0 && callerUid == ownUid) return true
        val secUid = try {
            ctx.packageManager.getPackageUid(SECURITY_PERMISSION_PACKAGE, 0)
        } catch (_: Throwable) {
            -1
        }
        if (secUid >= 0 && callerUid == secUid) return true
        // 包可见性受限时 getPackageUid 可能抛 NameNotFoundException，按 uid 反查包名兜底。
        val packages = try {
            ctx.packageManager.getPackagesForUid(callerUid)
        } catch (_: Throwable) {
            null
        }
        return packages?.contains(SECURITY_PERMISSION_PACKAGE) == true
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val SECURITY_PERMISSION_PACKAGE = "com.oplus.securitypermission"
    }
}
