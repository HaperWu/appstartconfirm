package io.github.haperwu.appstartconfirm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import io.github.haperwu.appstartconfirm.core.AppInfo
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用选择器：搜索 + 应用列表，含「*（任意应用）」通配项。
 *
 * 常驻组合（由父级持有 `show` 状态），弹窗本身挂在 Scaffold 的 popup host 下。
 * 列表来源为 [AppList] 的全部已安装应用，副标题会标注「无桌面入口 / 系统应用」。
 */
@Composable
fun AppPickerDialog(
    show: Boolean,
    apps: List<AppInfo>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberTextFieldState()
    var query by remember { mutableStateOf("") }
    // 是否在列表中展示系统应用；默认隐藏，点击“显示系统应用”后展开。
    var showSystem by remember { mutableStateOf(false) }

    // 每次打开时清空搜索词并恢复为仅展示用户应用，避免上次的过滤条件残留。
    LaunchedEffect(show) {
        if (show) {
            state.setTextAndPlaceCursorAtEnd("")
            query = ""
            showSystem = false
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { query = it }
    }

    val wildcardVisible = remember(query) {
        val q = query.trim()
        q.isEmpty() || "任意应用".contains(q, ignoreCase = true) || "*".contains(q)
    }
    val visibleApps = remember(apps, showSystem) {
        if (showSystem) apps else apps.filter { !it.isSystem }
    }
    val filtered = remember(query, visibleApps) {
        val q = query.trim()
        if (q.isEmpty()) visibleApps
        else visibleApps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    OverlayDialog(
        show = show,
        title = "选择应用",
        summary = if (showSystem) "共 ${visibleApps.size} 个应用"
        else "共 ${visibleApps.size} 个应用（已隐藏系统应用）",
        onDismissRequest = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            TextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                label = "搜索应用",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine
            )

            // 显示/隐藏系统应用开关
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "显示系统应用",
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.main
                )
                Switch(
                    checked = showSystem,
                    onCheckedChange = { showSystem = it }
                )
            }

            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                if (wildcardVisible) {
                    item(key = "__wildcard__") {
                        PickerRow(
                            label = "*（任意应用）",
                            subtitle = "*",
                            onPick = onPick
                        )
                    }
                }
                if (filtered.isEmpty() && !wildcardVisible) {
                    item(key = "__empty__") {
                        Text(
                            text = if (showSystem) "未找到匹配的应用"
                            else "未找到匹配的应用（系统应用已隐藏，可开启“显示系统应用”）",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
                items(filtered, key = { it.packageName }) { app ->
                    val tags = buildList {
                        if (!app.hasLauncher) add("无桌面入口")
                        if (app.isSystem) add("系统应用")
                    }
                    PickerRow(
                        label = app.label,
                        subtitle = if (tags.isEmpty()) app.packageName
                        else "${app.packageName} · ${tags.joinToString(" · ")}",
                        onPick = onPick,
                        packageName = app.packageName
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    label: String,
    subtitle: String,
    onPick: (String) -> Unit,
    packageName: String = "*"
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onPick(packageName) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(text = label, style = MiuixTheme.textStyles.main)
        Text(
            text = subtitle,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}
