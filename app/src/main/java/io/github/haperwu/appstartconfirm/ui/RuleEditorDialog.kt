package io.github.haperwu.appstartconfirm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppInfo
import io.github.haperwu.appstartconfirm.core.JumpAction
import io.github.haperwu.appstartconfirm.core.JumpRule
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 规则新增/编辑弹窗。
 *
 * 保持常驻组合（`show` 控制显隐），编辑草稿由父级持有；
 * 取消不写回（父级只需关闭弹窗，草稿下次打开重新初始化）。
 */
@Composable
fun RuleEditorDialog(
    show: Boolean,
    source: String,
    target: String,
    action: JumpAction,
    apps: List<AppInfo>,
    onActionChange: (JumpAction) -> Unit,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current

    OverlayDialog(
        show = show,
        title = "跳转规则",
        onDismissRequest = onDismiss
    ) {
        // OverlayDialog 的 content 不是 ColumnScope，需要自建列布局。
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            ArrowPreference(
                title = "来源应用",
                summary = if (source.isBlank()) "未选择" else AppLabel.resolve(context, source, apps),
                onClick = onPickSource
            )
            ArrowPreference(
                title = "目标应用",
                summary = if (target.isBlank()) "未选择" else AppLabel.resolve(context, target, apps),
                onClick = onPickTarget
            )

            // 动作选择：允许 / 拒绝（选中项高亮）
            Text(
                text = "动作",
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(
                    text = "允许",
                    onClick = { onActionChange(JumpAction.ALLOW) },
                    modifier = Modifier.weight(1f),
                    colors = if (action == JumpAction.ALLOW) {
                        ButtonDefaults.textButtonColorsPrimary()
                    } else {
                        ButtonDefaults.textButtonColors()
                    }
                )
                TextButton(
                    text = "拒绝",
                    onClick = { onActionChange(JumpAction.DENY) },
                    modifier = Modifier.weight(1f),
                    colors = if (action == JumpAction.DENY) {
                        ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.textButtonColors()
                    }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                text = "确认",
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
    }
}
