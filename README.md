# 跳转管理（AppStartConfirm）

> ColorOS 应用跳转确认接管模块 —— 按「来源应用 → 目标应用」规则自动允许 / 拒绝，未命中规则时保留系统原生确认弹窗。
> 基于 **Xposed API 102（libxposed）**，**仅面向 ColorOS**。
>
> 📦 **LSPosed 模块仓库**：<https://modules.lsposed.org/module/io.github.haperwu.appstartconfirm/>

在 ColorOS 上，应用之间互相跳转（打开链接、打开其他 App、起点/应用跳转等）时，系统会弹出「是否允许跳转」的原生确认弹窗。
本模块在系统服务层按你配置的规则直接放行或拒绝，未配置的应用保持原生弹窗不变，同时提供跳转历史记录与规则导入/导出。

---

## 1. 功能

| 功能 | 说明 |
|------|------|
| 规则接管 | 新增 `来源应用 → 目标应用 → 允许 / 拒绝` 规则，命中后跳过弹窗直接执行 |
| 通配符 | 来源或目标可选 `*`（任意应用），如 `* → com.example.app`、`com.example.a → *` |
| 保留原生行为 | 未命中规则、模块关闭、系统本不需要确认或系统明确拦截时，不干预原逻辑 |
| 规则管理 | 添加 / 编辑 / 删除规则；应用选择器支持搜索；来源 / 目标 / 动作可随时修改 |
| 导入 / 导出 | 规则以 JSON 文件导出、导入（导入时按规则 ID 合并，同 ID 覆盖旧规则） |
| 跳转历史 | 记录每次被接管的跳转（时间、来源、目标、动作、命中通道），最多保存 300 条，支持一键清空 |
| 总开关 / 日志 | 可随时关闭接管；可选输出详细日志便于排查 |
| 外观设置 | 「外观」页可切换主题模式（跟随系统 / 浅色 / 深色）与强调色（预设色或自定义 `#RRGGBB`），即时生效并持久化 |
| 隐藏桌面图标 | 「通用」页可隐藏桌面与抽屉图标；隐藏后仍可从 LSPosed 管理器模块入口或带 `de.robv.android.xposed.category.MODULE_SETTINGS` 的入口打开，应用启动时自动校正组件状态 |
| Miuix 界面 | Compose 配置页基于 Miuix，默认跟随系统深色 / 浅色 |

### 规则匹配优先级

得分越高越优先，同分按规则列表顺序先到先得：

1. **3 分**：来源精确 + 目标精确
2. **2 分**：来源精确（目标为 `*`）或目标精确（来源为 `*`）
3. **1 分**：来源与目标均为 `*`

没有规则命中时，保持系统原生确认弹窗。

---

## 2. 支持环境

| 项目 | 要求 |
|------|------|
| ROM | **ColorOS**（含基于 AOSP 的 Oplus 机型）；已在 **一加 LE2120 / ColorOS V16.1.0（Android 16 / SDK 36）** 实测。非 ColorOS 设备找不到目标类时自动跳过，不崩溃 |
| 框架 | **LSPosed 2.2.x**，必须支持 **Xposed API 102（libxposed）**；Zygisk 版实测通过（LSPosed 2.2.2） |
| 权限 | Root / LSPosed 环境 |
| 作用域 | 系统框架（`system` / `android`）与 `com.oplus.securitypermission`（默认作用域已写入 `META-INF/xposed/scope.list`） |
| Android 版本 | minSdk 26（Android 8.0）；编译与目标 SDK 37（compileSdk 37.2，受 libxposed 102 / Miuix 0.9.5-rc01 要求） |

---

## 3. 安装与启用

1. 从 [Releases](https://github.com/HaperWu/appstartconfirm/releases) 下载 `appstartconfirm-<版本>-release.apk` 并安装：
   ```bash
   adb install -r appstartconfirm-<版本>-release.apk
   ```
2. 打开 LSPosed 管理器 → 模块 → 启用 **跳转管理**，确认作用域包含 **系统框架** 与 **com.oplus.securitypermission**。
3. 重启作用域进程或直接重启手机：
   ```bash
   adb reboot
   ```
4. 打开「跳转管理」应用（或从 LSPosed 模块列表点击打开）添加规则：
   - 例：`任意应用 (*) → com.example.demo → 允许`，之后任何应用跳转到 `com.example.demo` 都会被直接放行；
   - 例：`com.example.a → 任意应用 (*) → 拒绝`，禁止 `com.example.a` 发起任何跳转。
5. 查看日志确认生效：
   ```bash
   adb logcat -s AppStartConfirm
   ```
   正常应看到类似：
   ```text
   AppStartConfirm: AppStartConfirm loaded: framework=LSPosed version=2.2.2 api=102 process=system systemServer=true
   AppStartConfirm: system_server starting: installing tier1 hook
   AppStartConfirm: tier1 hook installed: com.android.server.wm.OplusAppStartConfirmManager#checkStartActivityForConfirm
   ```

---

## 4. 工作原理

### Tier1：系统服务 Hook（主路径）

在 `system_server` 中 Hook：

```text
com.android.server.wm.OplusAppStartConfirmManager#checkStartActivityForConfirm(
  ActivityRecord, ActivityInfo, Intent, int, int, String,
  ActivityOptions, ProfilerInfo, boolean
) -> android.util.Pair
```

ColorOS 返回值语义：

- `null`：无需确认（放行）
- `Pair(confirmIntent, confirmActivityInfo), ...`：需要弹出确认弹窗
- `Pair(null, Boolean.TRUE)`：系统直接拦截

模块处理逻辑：先执行原方法；仅在原结果为「系统确认弹窗」时查询规则：

- 启用且命中 `ALLOW` → 返回 `null`（放行）
- 启用且命中 `DENY` → 返回 `Pair(null, TRUE)`（拦截）
- 未启用 / 无规则 / 来源或目标无法解析 / 异常 → 返回原值（保留原生弹窗或系统拦截）

### Tier2：确认弹窗回退

在 `com.oplus.securitypermission` 进程中 Hook `AppStartConfirmDialogActivity` 的 `onCreate` / `onResume`（含多个候选类名）。
当 Tier1 不可用或规则命中时，按规则在弹窗中自动点击「允许」或「拒绝」按钮；找不到按钮时不强行关闭弹窗，保留原生界面。

### 配置下发与历史记录

- **配置下发**：主通道为 libxposed 框架托管的 `RemotePreferences`（不依赖模块 App 进程存活），另有显式广播和 ContentProvider / ContentObserver / 5 秒轮询兜底。
- **历史记录**：Hook 进程通过 `ContentResolver.call("record_jump")` 写入模块 App 的 Provider（校验调用方 UID 为系统、`com.oplus.securitypermission` 或本应用）；失败时以显式广播兜底。历史与配置保存在模块 App 的设备保护存储（device-protected storage）中，开机解锁前也能读写。

---

## 5. 规则文件格式

界面中「导出规则」生成的 JSON 文件格式如下：

```json
[
  { "source": "com.example.a", "target": "com.example.b", "action": "allow" },
  { "source": "*", "target": "com.example.demo", "action": "deny" }
]
```

- `source` / `target`：应用包名，或 `*` 表示任意应用
- `action`：`allow`（允许）或 `deny`（拒绝）
- 导入时按 `source|target` 合并：已存在的规则被新值覆盖，新规则追加
- 非法条目会被跳过；文件不是 JSON 数组时导入失败并提示

---

## 6. 构建

环境要求：

- JDK 17 及以上（本仓库使用 JDK 21 验证）
- Android SDK 平台 `android-37.2`（compileSdk 37.2）
- 网络可访问 Google Maven / Maven Central / `https://api.xposed.info`

```bash
# 调试包
./gradlew :app:assembleDebug

# 正式包（未配置签名时回退为 debug 签名）
./gradlew :app:assembleRelease
```

自定义签名：将 `signing.properties.example` 复制为 `signing.properties` 并填入 keystore 路径与密码（`signing.properties`、`*.jks`、`*.keystore`、`local.properties` 均已在 `.gitignore` 中忽略）。也可以通过环境变量 `ANDROID_SIGNING_PROPERTIES` 指向外部签名配置。

依赖版本：

- AGP 9.1.0 / Kotlin 2.4.21 / Gradle 9.3.1
- libxposed api / service 102.0.0
- Miuix 0.9.5-rc01（Compose Multiplatform）
- androidx activity-compose 1.13.0、core-ktx 1.13.1

---

## 7. 目录结构

```text
app/src/main/java/io/github/haperwu/appstartconfirm/
├── AppStartConfirmApplication.kt   模块 App 入口（注册配置监听并发布）
├── config/                         Provider / 历史广播接收器
├── core/                           配置、规则匹配、历史存储、远端配置与客户端
├── entry/                          libxposed 模块入口（生命周期与 Hook 安装）
├── hook/                           Tier1 系统 Hook、Tier2 弹窗回退、Hook 封装
└── ui/                             Miuix Compose 配置界面（规则 / 历史 / 外观）
app/src/main/resources/META-INF/xposed/
├── java_init.list                  模块入口类
├── module.prop                     模块元信息（API 102）
└── scope.list                      默认作用域
```

---

## 8. ColorOS 读取应用列表权限

- ColorOS 通过私有运行时权限 `com.android.permission.GET_INSTALLED_APPS` 控制 `getInstalledApplications()` 的返回范围；未授予时系统只会返回应用自身，表现为选择器“应用读取不全”。
- 模块在 `AndroidManifest.xml` 中声明该权限，规则页未授权时会显示“开启‘读取应用列表’权限”卡片：
  - 首次自动申请系统授权弹窗；
  - 已被永久拒绝时点击卡片直接跳转到应用详情页，再进入「权限管理 → 读取应用列表」手动允许；
  - 授权后返回应用，选择器会列出全部已安装应用（本机实测 450 个）。
- 仅影响规则选择器的应用枚举；Hook 与拦截逻辑不依赖该权限。

## 9. 已知限制

- Tier1 目标类和签名绑定 ColorOS 16.x（`OplusAppStartConfirmManager#checkStartActivityForConfirm`）；系统版本差异导致找不到方法时，日志会记录并跳过该 Hook，不崩溃也不改变系统行为。
- 来源包名优先取系统传入的 caller 包名，其次从 `ActivityRecord`、来源 `Intent` 和调用 UID 反射兜底；极少数系统内部跳转可能解析不到来源，此时保留原生弹窗。
- Tier2 按钮识别基于资源 ID 名称与中文 / 英文文本（允许 / 打开 / 始终允许 / 拒绝 / 取消 等），系统语言或布局大幅变化时可能识别不到，此时保留原生弹窗。
- 历史记录在 system_server 拿不到 Context 且 Provider / 广播都不可用时会缺失，但不影响跳转控制本身。
- 同一确认弹窗 Activity 实例在 Tier2 只用第一次触发去重，复用到不同请求时可能只处理首次。

---

## 10. 隐私

- 模块不申请网络权限，不上传任何数据。
- 规则、开关与跳转历史全部仅保存在本机模块数据目录中。
- 设置 Provider 只提供只读查询与受调用方 UID 校验的历史写入，不接受配置写入。

---

## 11. 参考与致谢

- [LuckyTool-Reborn](https://github.com/Zechariah0825/LuckyTool-Reborn)：ColorOS 系统 Hook 与模块工程结构参考
- [OShin](https://github.com/suqi8/OShin)：libxposed API 102 模块写法参考
- [Miuix](https://github.com/Yukonga/Miuix)：Compose Multiplatform UI 组件库
- [libxposed](https://github.com/libxposed)/LSPosed：Xposed API 102 框架

## 许可

本项目采用 [MIT License](LICENSE)。
