package io.github.haperwu.appstartconfirm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppInfo
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用选择器：搜索 + 应用列表，含「*（任意应用）」通配项。
 *
 * 常驻组合（由父级持有 `show` 状态），弹窗本身挂在 Scaffold 的 popup host 下。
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

    // 每次打开时清空搜索词，避免上次的过滤条件残留。
    LaunchedEffect(show) {
        if (show) {
            state.setTextAndPlaceCursorAtEnd("")
            query = ""
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { query = it }
    }

    val wildcardVisible = remember(query) {
        val q = query.trim()
        q.isEmpty() || "任意应用".contains(q, ignoreCase = true) || "*".contains(q)
    }
    val filtered = remember(query, apps) {
        val q = query.trim()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    OverlayDialog(
        show = show,
        title = "选择应用",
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

            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                if (wildcardVisible) {
                    item(key = "__wildcard__") {
                        PickerRow(
                            label = "*（任意应用）",
                            packageName = "*",
                            onPick = onPick
                        )
                    }
                }
                if (filtered.isEmpty() && !wildcardVisible) {
                    item(key = "__empty__") {
                        Text(
                            text = "未找到匹配的应用",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
                items(filtered, key = { it.packageName }) { app ->
                    PickerRow(
                        label = app.label,
                        packageName = app.packageName,
                        onPick = onPick
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    label: String,
    packageName: String,
    onPick: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onPick(packageName) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(text = label, style = MiuixTheme.textStyles.main)
        Text(
            text = packageName,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}
