package io.github.haperwu.appstartconfirm.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppAppearance
import io.github.haperwu.appstartconfirm.core.AppConfig
import io.github.haperwu.appstartconfirm.core.RemoteSettings
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private val ACCENT_PRESETS = listOf(
    "" to "跟随系统",
    "#007AFF" to "默认蓝",
    "#FF375F" to "玫红",
    "#FF9500" to "橙",
    "#34C759" to "绿",
    "#5E5CE6" to "靛紫",
    "#AF52DE" to "紫",
    "#00C7BE" to "青"
)

/**
 * 「外观」页签：主题模式 + 强调色。
 *
 * 配置变化时通过 [onAppearanceChanged] 通知根界面重新读取主题参数；
 * 同时写入 [AppConfig] 并同步到框架（[RemoteSettings.publishCurrent]），
 * 以保持「设置页」与 Hook 进程配置一致（新键在 Hook 侧无消费方，仅作无害同步）。
 */
@Composable
fun AppearanceScreen(
    refreshKey: Int,
    onAppearanceChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var themeMode by remember { mutableStateOf(AppAppearance.DEFAULT_THEME_MODE) }
    var accent by remember { mutableStateOf(AppAppearance.DEFAULT_ACCENT_COLOR) }
    var customAccent by remember { mutableStateOf("") }

    LaunchedEffect(refreshKey) {
        themeMode = AppAppearance.readThemeMode(context)
        accent = AppAppearance.readAccentColor(context)
        customAccent = accent
    }

    fun persist(theme: String? = null, accentHex: String? = null) {
        val nextTheme = theme ?: themeMode
        val nextAccent = accentHex ?: accent
        AppConfig.writeString(context, AppAppearance.KEY_THEME_MODE, AppAppearance.normalizeThemeMode(nextTheme))
        AppConfig.writeString(context, AppAppearance.KEY_ACCENT_COLOR, AppAppearance.normalizeAccent(nextAccent))
        AppConfig.notifyChanged(context)
        RemoteSettings.publishCurrent(context)
        themeMode = AppAppearance.normalizeThemeMode(nextTheme)
        accent = AppAppearance.normalizeAccent(nextAccent)
        onAppearanceChanged()
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
    ) {
        SmallTitle("主题模式")
        Card(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            listOf(
                AppAppearance.THEME_SYSTEM to "跟随系统",
                AppAppearance.THEME_LIGHT to "浅色",
                AppAppearance.THEME_DARK to "深色"
            ).forEachIndexed { index, (id, label) ->
                if (index > 0) HorizontalDivider()
                RadioButtonPreference(
                    title = label,
                    selected = themeMode == id,
                    onClick = { persist(theme = id) }
                )
            }
        }

        SmallTitle("强调色")
        Card(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = if (accent.isEmpty()) "当前：跟随系统默认配色" else "当前：$accent",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))
                // 色块网格：预设强调色
                val chunked = ACCENT_PRESETS.chunked(4)
                chunked.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.forEach { (hex, label) ->
                            val argb = AppAppearance.parseColor(hex)
                            val selected = accent == AppAppearance.normalizeAccent(hex)
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clickable {
                                        customAccent = AppAppearance.normalizeAccent(hex)
                                        persist(accentHex = hex)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (argb != null) Color(argb)
                                            else MiuixTheme.colorScheme.surfaceVariant
                                        )
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MiuixTheme.colorScheme.primary
                                            else MiuixTheme.colorScheme.outline,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (argb == null) {
                                        Text(
                                            "自动",
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = label,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (selected) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                // 自定义十六进制输入
                val state = rememberTextFieldState(initialText = customAccent)
                TextField(
                    state = state,
                    label = "自定义颜色（#RRGGBB）",
                    useLabelAsPlaceholder = true,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth()
                )
                LaunchedEffect(state) {
                    snapshotFlow { state.text.toString() }.drop(1).collect { value ->
                        customAccent = value
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val normalized = AppAppearance.normalizeAccent(customAccent)
                            if (normalized.isEmpty()) {
                                Toast.makeText(context, "请输入 #RRGGBB 格式的颜色", Toast.LENGTH_SHORT).show()
                            } else {
                                persist(accentHex = normalized)
                            }
                        },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("应用")
                    }
                    Button(
                        onClick = {
                            customAccent = ""
                            persist(accentHex = "")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("重置为默认")
                    }
                }
            }
        }

    }
}
