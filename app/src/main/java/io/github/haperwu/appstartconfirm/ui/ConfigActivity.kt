package io.github.haperwu.appstartconfirm.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import io.github.haperwu.appstartconfirm.core.RemoteSettings

/**
 * 模块 App 唯一 Activity（Manifest 已声明 `.ui.ConfigActivity` 与 launcher alias）。
 *
 * - 注册框架服务监听（[RemoteSettings.register]），由框架托管把本地配置下发到 Hook 进程。
 * - [enableEdgeToEdge] 开启 edge-to-edge；系统栏 insets 由 Miuix 的 `Scaffold` /
 *   `SmallTopAppBar` 自行消费（与 OBack 的 Miuix 页面一致，主题里系统栏透明）。
 * - 主题根统一在 [AppTheme] 里：`MiuixTheme(controller = remember { ThemeController(System) })`。
 * - [resumeTick] 在每次 `onResume` 递增，传给根 Composable 用于从 prefs 重新读取配置/历史
 *   （避免依赖 lifecycle-runtime-compose，该库不在编译 classpath 中）。
 */
class ConfigActivity : ComponentActivity() {

    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RemoteSettings.register(this)
        setContent {
            AppTheme {
                AppStartConfirmApp(refreshKey = resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue += 1
    }
}
