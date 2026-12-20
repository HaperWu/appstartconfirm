package io.github.haperwu.appstartconfirm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.haperwu.appstartconfirm.core.AppInfo
import io.github.haperwu.appstartconfirm.core.AppList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TabRow

/**
 * 应用根：SmallTopAppBar + 「规则 / 历史」两个页签。
 *
 * @param refreshKey 由 Activity 在 `onResume` 递增，用来驱动规则页/历史页从 prefs 重读，
 *                   避免依赖未在编译 classpath 中的 lifecycle-runtime-compose。
 */
@Composable
fun AppStartConfirmApp(refreshKey: Int = 0) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    // 已安装应用列表在 IO 线程加载；刷新期间保留旧列表，避免选择器闪空。
    var apps by remember { mutableStateOf(emptyList<AppInfo>()) }
    LaunchedEffect(refreshKey) {
        val loaded = runCatching {
            withContext(Dispatchers.IO) { AppList.loadInstalledApps(context) }
        }.getOrDefault(emptyList())
        if (loaded.isNotEmpty()) apps = loaded
    }

    Scaffold(
        topBar = {
            SmallTopAppBar(title = "跳转管理")
        }
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(
                tabs = listOf("规则", "历史"),
                selectedTabIndex = selectedTab,
                onTabSelected = { selectedTab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
            when (selectedTab) {
                0 -> AppStartConfirmScreen(
                    apps = apps,
                    refreshKey = refreshKey,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
                else -> HistoryScreen(
                    apps = apps,
                    refreshKey = refreshKey,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}
