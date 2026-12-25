package io.github.haperwu.appstartconfirm.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppConfig
import io.github.haperwu.appstartconfirm.core.AppInfo
import io.github.haperwu.appstartconfirm.core.AppLauncher
import io.github.haperwu.appstartconfirm.core.JumpAction
import io.github.haperwu.appstartconfirm.core.JumpRule
import io.github.haperwu.appstartconfirm.core.RemoteSettings
import io.github.haperwu.appstartconfirm.core.RuleMatcher
import org.json.JSONArray
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 规则页：通用开关 + 导入导出 + 跳转规则列表 + 添加/编辑。
 *
 * 所有弹层（规则编辑、应用选择器）都常驻组合，用 `show` 参数控制显隐，
 * 符合 Miuix 对 `OverlayDialog` 的要求（必须挂在 Scaffold 的 popup host 下）。
 */
@Composable
fun AppStartConfirmScreen(
    apps: List<AppInfo>,
    needsAppListPermission: Boolean = false,
    refreshKey: Int = 0,
    onRequestAppListPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var enabled by remember { mutableStateOf(AppConfig.DEFAULT_ENABLED) }
    var verbose by remember { mutableStateOf(AppConfig.DEFAULT_VERBOSE_LOG) }
    var hideLauncher by remember { mutableStateOf(AppConfig.DEFAULT_HIDE_LAUNCHER) }
    val rules = remember { mutableStateListOf<JumpRule>() }

    // 从 prefs 重新读取全部配置（首次组合、onResume、规则被外部改动后）。
    LaunchedEffect(refreshKey) {
        val prefs = AppConfig.prefs(context)
        enabled = AppConfig.readBool(prefs, AppConfig.KEY_ENABLED, AppConfig.DEFAULT_ENABLED)
        verbose = AppConfig.readBool(prefs, AppConfig.KEY_VERBOSE_LOG, AppConfig.DEFAULT_VERBOSE_LOG)
        hideLauncher = AppLauncher.isHidden(context)
        val stored = RuleMatcher.parse(
            AppConfig.readString(prefs, AppConfig.KEY_RULES, AppConfig.DEFAULT_RULES)
        )
        if (stored != rules.toList()) {
            rules.clear()
            rules.addAll(stored)
        }
    }

    // 规则编辑弹窗草稿
    var editorVisible by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<JumpRule?>(null) }
    var draftSource by remember { mutableStateOf(JumpRule.WILDCARD) }
    var draftTarget by remember { mutableStateOf(JumpRule.WILDCARD) }
    var draftAction by remember { mutableStateOf(JumpAction.ALLOW) }

    // 应用选择器：当前编辑的是 source(0) 还是 target(1)
    var pickerVisible by remember { mutableStateOf(false) }
    var pickerField by remember { mutableStateOf(0) }

    fun persistRules() {
        AppConfig.writeString(context, AppConfig.KEY_RULES, RuleMatcher.serialize(rules))
        AppConfig.notifyChanged(context)
        RemoteSettings.publishCurrent(context)
    }

    fun persistFlags() {
        AppConfig.notifyChanged(context)
        RemoteSettings.publishCurrent(context)
    }

    fun openEditor(rule: JumpRule?) {
        editingRule = rule
        draftSource = rule?.source ?: JumpRule.WILDCARD
        draftTarget = rule?.target ?: JumpRule.WILDCARD
        draftAction = rule?.action ?: JumpAction.ALLOW
        editorVisible = true
    }

    fun applyEditor() {
        val newRule = JumpRule(
            source = RuleMatcher.normalizePattern(draftSource),
            target = RuleMatcher.normalizePattern(draftTarget),
            action = draftAction
        )
        val existing = editingRule
        if (existing != null) {
            val idx = rules.indexOfFirst { it.id == existing.id }
            if (idx >= 0) {
                if (rules[idx] == newRule) {
                    rules.removeAt(idx)
                } else {
                    rules[idx] = newRule
                }
            }
            // 改到与另一条已有规则相同 id 时，合并（去掉旧位置）。
            if (newRule.id != existing.id) {
                val dupIdx = rules.indexOfFirst { it.id == newRule.id }
                if (dupIdx >= 0) {
                    rules.removeAt(dupIdx)
                    rules.add(newRule)
                } else {
                    rules.add(newRule)
                }
            }
        } else {
            val idx = rules.indexOfFirst { it.id == newRule.id }
            if (idx >= 0) rules[idx] = newRule else rules.add(newRule)
        }
        persistRules()
        editorVisible = false
    }

    // 导入 / 导出（JSON = RuleMatcher.serialize 格式）
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(RuleMatcher.serialize(rules).toByteArray(Charsets.UTF_8))
                } ?: error("无法打开输出流")
            }.onSuccess {
                Toast.makeText(context, "已导出 ${rules.size} 条规则", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.use { ins ->
                    ins.readBytes().toString(Charsets.UTF_8)
                } ?: error("无法打开输入流")
                validateRuleJson(text)
                RuleMatcher.parse(text)
            }.onSuccess { incoming ->
                val byId = LinkedHashMap<String, JumpRule>()
                for (r in rules) byId[r.id] = r
                for (r in incoming) byId[r.id] = r
                rules.clear()
                rules.addAll(byId.values)
                persistRules()
                Toast.makeText(
                    context,
                    "已合并 ${incoming.size} 条规则，当前共 ${rules.size} 条",
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure {
                Toast.makeText(context, "导入失败：文件不是有效的规则 JSON", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
    ) {
        SmallTitle("通用")
        Card(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column {
                SwitchPreference(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        AppConfig.writeBool(context, AppConfig.KEY_ENABLED, it)
                        persistFlags()
                    },
                    title = "启用跳转确认接管",
                    summary = "命中规则时自动允许/拒绝应用跳转，未命中保留系统弹窗"
                )
                SwitchPreference(
                    checked = verbose,
                    onCheckedChange = {
                        verbose = it
                        AppConfig.writeBool(context, AppConfig.KEY_VERBOSE_LOG, it)
                        persistFlags()
                    },
                    title = "详细日志",
                    summary = "输出框架 Hook 与规则匹配的详细日志"
                )
                SwitchPreference(
                    checked = hideLauncher,
                    onCheckedChange = { checked ->
                        hideLauncher = checked
                        val ok = AppLauncher.setHidden(context, checked)
                        if (!ok) {
                            hideLauncher = AppLauncher.isHidden(context)
                            Toast.makeText(context, "桌面图标设置失败", Toast.LENGTH_SHORT).show()
                        } else {
                            persistFlags()
                            Toast.makeText(
                                context,
                                if (checked) "已隐藏桌面图标，可从 LSPosed 管理器打开模块" else "已显示桌面图标",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    title = "隐藏桌面图标",
                    summary = "隐藏后桌面与抽屉不再显示图标；仍可从 LSPosed 模块入口打开"
                )
                HorizontalDivider()
                ArrowPreference(
                    title = "导入规则",
                    summary = "从 JSON 文件合并（相同规则覆盖）",
                    onClick = { importLauncher.launch(arrayOf("application/json")) }
                )
                HorizontalDivider()
                ArrowPreference(
                    title = "导出规则",
                    summary = "将当前规则导出为 JSON 文件",
                    onClick = { exportLauncher.launch("appstartconfirm-rules.json") }
                )
            }
        }

        SmallTitle("跳转规则")
        if (needsAppListPermission) {
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                ArrowPreference(
                    title = "开启“读取应用列表”权限",
                    summary = "ColorOS 需要该权限才能列出全部已安装应用；点击前往系统设置开启后返回刷新",
                    onClick = onRequestAppListPermission
                )
            }
        }
        Card(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column {
                if (rules.isEmpty()) {
                    Text(
                        text = "暂无规则，点击下方按钮添加",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body1
                    )
                } else {
                    rules.forEachIndexed { index, rule ->
                        RuleRow(
                            source = AppLabel.resolve(context, rule.source, apps),
                            target = AppLabel.resolve(context, rule.target, apps),
                            action = rule.action,
                            onClick = { openEditor(rule) },
                            onDelete = {
                                rules.removeAt(index)
                                persistRules()
                            }
                        )
                        if (index != rules.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { openEditor(null) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            colors = ButtonDefaults.buttonColorsPrimary()
        ) {
            Text("添加规则")
        }
    }

    // 规则编辑弹窗（常驻组合）
    RuleEditorDialog(
        show = editorVisible,
        source = draftSource,
        target = draftTarget,
        action = draftAction,
        apps = apps,
        onActionChange = { draftAction = it },
        onPickSource = {
            pickerField = 0
            pickerVisible = true
        },
        onPickTarget = {
            pickerField = 1
            pickerVisible = true
        },
        onDismiss = { editorVisible = false },
        onConfirm = { applyEditor() }
    )

    // 应用选择器（常驻组合）
    AppPickerDialog(
        show = pickerVisible,
        apps = apps,
        onPick = { pkg ->
            if (pickerField == 0) draftSource = pkg else draftTarget = pkg
            pickerVisible = false
        },
        onDismiss = { pickerVisible = false }
    )
}

/** 校验导入文本是规则 JSON 数组（允许空数组）；坏数据直接抛出并 Toast。 */
private fun validateRuleJson(text: String) {
    val trimmed = text.trim()
    require(trimmed.isNotEmpty()) { "empty" }
    JSONArray(trimmed)
}

@Composable
private fun RuleRow(
    source: String,
    target: String,
    action: JumpAction,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val allow = action == JumpAction.ALLOW
    val actionText = if (allow) "允许" else "拒绝"
    val actionColor = if (allow) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "$source → $target",
                style = MiuixTheme.textStyles.main,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = actionText,
                color = actionColor,
                style = MiuixTheme.textStyles.body2
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = MiuixIcons.Delete,
                contentDescription = "删除",
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}
