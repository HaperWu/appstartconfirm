package io.github.haperwu.appstartconfirm.config

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.haperwu.appstartconfirm.core.AppLog
import io.github.haperwu.appstartconfirm.core.HistoryStore

/**
 * 静态接收 ACTION_JUMP_HISTORY 广播（Hook 进程 recordFromHook 的兜底通道）。
 *
 * 需要在 AndroidManifest.xml 的 <application> 里注册（片段见 docs/core-manifest-notes.md）。
 * 广播由 Hook 进程显式 setPackage("io.github.haperwu.appstartconfirm") 发送，
 * 字段由 HistoryStore.recordFromBundle 校验（source/target 非空、action ∈ ALLOW/DENY）。
 */
class HistoryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != HistoryStore.ACTION_JUMP_HISTORY) return
        try {
            HistoryStore.recordFromBundle(context, intent.extras)
        } catch (t: Throwable) {
            AppLog.w("history broadcast handling failed", t)
        }
    }
}
