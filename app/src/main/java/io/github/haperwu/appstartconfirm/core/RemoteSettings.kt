package io.github.haperwu.appstartconfirm.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * 配置下发（模块 App 侧：ConfigActivity 进程 / Application）。
 *
 * ColorOS 的 OplusAppStartupManager 会阻止被 Hook 进程从后台通过 ContentProvider
 * 拉起模块 App，因此主通道是 libxposed 框架托管的 [publishToRemote]；
 * [broadcast] 是尽力而为的即时通知（显式 setPackage 到 "android" 与
 * "com.oplus.securitypermission"），ContentProvider / ContentObserver 为兜底。
 */
object RemoteSettings {

    /** 广播目标包：system_server 属于 "android"，弹窗确认 Activity 在 securitypermission。 */
    val TARGET_PACKAGES: List<String> = listOf("android", "com.oplus.securitypermission")

    @Volatile
    private var service: XposedService? = null

    private val lock = Any()

    @Volatile
    private var registered = false

    /** 保存 context，onServiceBind 回调时用它读取本地配置。 */
    @Volatile
    private var appContext: Context? = null

    /**
     * 注册框架服务监听（幂等）。框架在模块 App 的 XposedProvider 创建时下发 binder，
     * 收到后立即把本地配置写入框架远端存储。
     */
    fun register(context: Context) {
        appContext = context.applicationContext ?: context
        synchronized(lock) {
            if (registered) return
            registered = true
        }
        try {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(bound: XposedService) {
                    service = bound
                    AppLog.i("xposed service bound, publishing settings")
                    val ctx = appContext
                    if (ctx != null) {
                        publishToRemote(ctx)
                    }
                }

                override fun onServiceDied(dead: XposedService) {
                    if (service === dead) service = null
                    AppLog.w("xposed service died")
                }
            })
        } catch (t: Throwable) {
            AppLog.w("xposed service listener unavailable: $t")
        }
    }

    /** 把本地配置发布到框架远端存储。 */
    fun publishToRemote(context: Context) {
        val bound = service ?: return
        try {
            val local = AppConfig.prefs(context)
            val remote = bound.getRemotePreferences(AppConfig.REMOTE_GROUP)
            val editor = remote.edit()
            // 清理远端已不存在的旧键，避免远端与本地键集合不一致导致反复判定「配置变了」。
            val localKeys = local.all.keys
            for (key in remote.all.keys) {
                if (key !in localKeys) {
                    editor.remove(key)
                }
            }
            for ((key, value) in local.all) {
                when (value) {
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Long -> editor.putLong(key, value)
                    is String -> editor.putString(key, value)
                    else -> Unit
                }
            }
            editor.apply()
            AppLog.i("remote settings published: ${local.all.size} keys")
        } catch (t: Throwable) {
            AppLog.w("remote publish failed: $t")
        }
    }

    /**
     * 向被 Hook 进程广播当前配置（尽力而为）。
     *
     * 显式 setPackage：一份给 "android"（system_server），一份给
     * "com.oplus.securitypermission"（回退弹窗进程）。ColorOS 可能丢弃发往 "android"
     * 的广播，主通道仍是 RemotePreferences；所有异常吞掉。
     */
    fun broadcast(context: Context) {
        val local = try {
            AppConfig.prefs(context).all
        } catch (t: Throwable) {
            AppLog.w("broadcast read prefs failed: $t")
            return
        }
        val numeric = Bundle()
        val text = Bundle()
        for ((key, value) in local) {
            if (value is String) {
                text.putString(key, value)
            } else if (value is Boolean || value is Number) {
                numeric.putInt(key, AppConfig.toInt(value))
            }
        }
        for (pkg in TARGET_PACKAGES) {
            try {
                val intent = Intent(AppConfig.ACTION_CONFIG_CHANGED).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    putExtra(AppConfig.EXTRA_KEYS, Bundle(numeric))
                    putExtra(AppConfig.EXTRA_TEXT, Bundle(text))
                }
                context.sendBroadcast(intent)
                AppLog.v("settings broadcast sent to $pkg (${local.size} keys)")
            } catch (t: Throwable) {
                AppLog.v("settings broadcast to $pkg failed: $t")
            }
        }
    }

    /** 发布当前配置：先框架远端存储，再广播。 */
    fun publishCurrent(context: Context) {
        publishToRemote(context)
        broadcast(context)
    }
}
