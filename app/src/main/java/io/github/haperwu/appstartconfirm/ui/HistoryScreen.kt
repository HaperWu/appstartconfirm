package io.github.haperwu.appstartconfirm.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppInfo
import io.github.haperwu.appstartconfirm.core.HistoryEntry
import io.github.haperwu.appstartconfirm.core.HistoryStore
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 历史页：跳转历史列表 + 清空历史（确认弹层）。
 *
 * 每次进入该页签会重新组合（[LaunchedEffect] 以 refreshKey 为键）从
 * [HistoryStore.list] 读取最新记录；Activity onResume 时 refreshKey 变化也会刷新。
 */
@Composable
fun HistoryScreen(
    apps: List<AppInfo>,
    refreshKey: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(emptyList<HistoryEntry>()) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey) {
        entries = HistoryStore.list(context)
    }

    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp)
    ) {
        SmallTitle("跳转历史")

        if (entries.isEmpty()) {
            Text(
                text = "暂无跳转记录",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body1
            )
        } else {
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                ) {
                    items(entries.size, key = { index -> "$index-${entries[index].time}" }) { index ->
                        val entry = entries[index]
                        HistoryRow(
                            entry = entry,
                            sourceLabel = AppLabel.resolve(context, entry.source, apps),
                            targetLabel = AppLabel.resolve(context, entry.target, apps)
                        )
                        if (index != entries.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(
                    text = "清空记录",
                    onClick = { confirmClear = true },
                    colors = ButtonDefaults.textButtonColors(
                        textColor = MiuixTheme.colorScheme.error
                    )
                )
            }
        }
    }

    OverlayDialog(
        show = confirmClear,
        title = "清空记录",
        summary = "确定要清空全部跳转记录吗？此操作不可恢复。",
        onDismissRequest = { confirmClear = false }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            TextButton(
                text = "取消",
                onClick = { confirmClear = false },
                modifier = Modifier.weight(1f)
            )
            TextButton(
                text = "清空",
                onClick = {
                    HistoryStore.clear(context)
                    entries = emptyList()
                    confirmClear = false
                    Toast.makeText(context, "已清空记录", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(
                    textColor = MiuixTheme.colorScheme.error
                )
            )
        }
    }
}

@Composable
private fun HistoryRow(
    entry: HistoryEntry,
    sourceLabel: String,
    targetLabel: String
) {
    val timeText = remember(entry.time) { formatTime(entry.time) }
    val allow = entry.action == "ALLOW"
    val actionText = if (allow) "允许" else "拒绝"
    val actionColor = if (allow) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "$sourceLabel → $targetLabel",
                style = MiuixTheme.textStyles.main,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${entry.source} → ${entry.target}",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$timeText · ${entry.mode}",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Text(
            text = actionText,
            color = actionColor,
            style = MiuixTheme.textStyles.body2
        )
    }
}

private fun formatTime(time: Long): String {
    return try {
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time))
    } catch (_: Throwable) {
        time.toString()
    }
}
