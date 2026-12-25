package io.github.haperwu.appstartconfirm.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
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
import io.github.haperwu.appstartconfirm.core.AppConfig
import io.github.haperwu.appstartconfirm.core.AppInfo
import io.github.haperwu.appstartconfirm.core.AppList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TabRow

/**
 * 应用根：SmallTopAppBar + 「规则 / 历史 / 外观」三个页签。
 *
 * @param refreshKey 由 Activity 在 `onResume` 递增，用来驱动规则页/历史页从 prefs 重读，
 *                   避免依赖未在编译 classpath 中的 lifecycle-runtime-compose。
 */
@Composable
fun AppStartConfirmApp(
    refreshKey: Int = 0,
    onAppearanceChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    // 已安装应用列表在 IO 线程加载；刷新期间保留旧列表，避免选择器闪空。
    var apps by remember { mutableStateOf(emptyList<AppInfo>()) }
    // 权限被拒时 getInstalledApplications 被系统裁剪，fullAccess=false，界面需提示授权。
    var fullAccess by remember { mutableStateOf(true) }
    // 每次权限授予/刷新 key 变化时递增，触发重新枚举。
    var reloadTick by remember { mutableIntStateOf(0) }
    // 本进程内是否已自动发起过一次权限请求（跨重启持久化由 AppConfig 的 permAsked 控制）。
    var autoRequested by remember { mutableStateOf(AppConfig.readBool(AppConfig.prefs(context), AppConfig.KEY_APPLIST_PERM_ASKED, false)) }

    // ColorOS 私有运行时权限 com.android.permission.GET_INSTALLED_APPS：
    // 未授予时系统会把 getInstalledApplications 裁剪为仅返回自身，选择器为空。
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) reloadTick += 1
    }

    LaunchedEffect(refreshKey, reloadTick) {
        val loaded = runCatching {
            withContext(Dispatchers.IO) { AppList.loadInstalledAppsResult(context) }
        }.getOrNull()
        if (loaded != null) {
            if (loaded.apps.isNotEmpty()) apps = loaded.apps
            fullAccess = loaded.fullAccess
        }
        if (loaded != null && !loaded.fullAccess && AppList.needsAppListPermission(context)) {
            // 仅当系统确实裁剪了列表（权限缺失，只回退到桌面入口）时，
            // 自动弹出 ColorOS 的“读取应用列表”授权窗口；每个进程只自动弹一次，
            // 避免 onResume 递增 refreshKey 后反复弹窗形成循环。之后由规则页卡片手动触发。
            if (!autoRequested) {
                autoRequested = true
                AppConfig.writeBool(context, AppConfig.KEY_APPLIST_PERM_ASKED, true)
                runCatching { permissionLauncher.launch(AppList.PERM_GET_INSTALLED_APPS) }
            }
        }
    }

    // ColorOS 上连续拒绝两次后权限会进入 USER_FIXED，系统不再显示授权弹窗；
    // 此时改为跳转本应用详情页，让用户手动开启“读取应用列表”。
    val requestAppListPermission: () -> Unit = {
        val activity = context as? Activity
        val permanentlyDenied = activity != null &&
            context.checkSelfPermission(AppList.PERM_GET_INSTALLED_APPS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            autoRequested &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, AppList.PERM_GET_INSTALLED_APPS)
        if (permanentlyDenied) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
            }
        } else {
            runCatching { permissionLauncher.launch(AppList.PERM_GET_INSTALLED_APPS) }
        }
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
                tabs = listOf("规则", "历史", "外观"),
                selectedTabIndex = selectedTab,
                onTabSelected = { selectedTab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
            when (selectedTab) {
                0 -> AppStartConfirmScreen(
                    apps = apps,
                    needsAppListPermission = !fullAccess && AppList.needsAppListPermission(context),
                    refreshKey = refreshKey + reloadTick,
                    onRequestAppListPermission = requestAppListPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
                1 -> HistoryScreen(
                    apps = apps,
                    refreshKey = refreshKey,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
                else -> AppearanceScreen(
                    refreshKey = refreshKey,
                    onAppearanceChanged = onAppearanceChanged,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}
