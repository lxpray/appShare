# appShare

局域网应用与文件互传工具。功能：**提取应用（APK / APKS）→ 局域网共享 / 一键共享 → 接收并安装**，同时内置独立的通用文件共享模块。

- 语言：Kotlin + Jetpack Compose（Material 3）
- 最低系统：Android 8.0（API 26）
- 目标系统：Android 15（API 35），compileSdk 36
- 包名：`com.appshare`

## 功能

| 模块 | 说明 |
|---|---|
| 应用提取 | 读取已安装应用列表（可显示系统应用、搜索），单个应用可导出 **APK**（仅 base）或 **APKS**（base + 全部分包，zip 容器）到 `Android/data/com.appshare/files/extracted/` |
| 通用文件共享 | 「共享」页维护共享文件列表：添加任意文件（SAF 选择）→ 局域网内其他 appShare 设备可接收；不限于安装包 |
| 局域网服务 | 每台设备自动启动 HTTP 服务（默认端口 47891），UDP 47890 广播发现附近设备（每 2 秒），支持手动 IP 连接兜底；「附近设备」区与一键共享选设备弹窗均提供**刷新**按钮（立即重新广播并单播已知设备） |
| 一键共享 | 选择应用 → 一键共享 → 勾选多台设备 → 并发发送请求；对方弹窗「xxx 想向您共享」，同意后自动接收、自动调起安装 |
| 传输中卡片 | 「共享」页顶部展示进行中的传输会话（等待确认 / 传输中）：显示目标设备（接收端显示来源设备）、文件列表、每个文件的进度条 / 百分比 / 已传字节，并在全部完成后短暂保留结果后自动收起 |
| 中途取消 | 发送端与接收端**双方**都可以取消单个文件或点「全部取消」中断整个会话；取消通过 `POST /api/cancel` 通知对端，对端立即停止读取/发送并释放连接，本机记录标记为「已取消」 |
| 安装 | 支持 APK / APKS / XAPK / APKM / ZIP（zip 类容器会解出全部 split APK 作为一次会话提交），本地选择或局域网接收均可；可分卷多选 |
| XAPK 的 OBB | 检测到 `Android/obb/<包名>/` 下的 OBB 时先弹窗说明并提供三个选择：**安装 APK + OBB**（推荐）/ **仅安装 APK**（提示可能无法运行）/ **取消安装**；选带 OBB 后安装成功自动写入 `/sdcard/Android/obb/<包名>/`，无需先解压到缓存 |
| 文件记录（文件页） | 底部第三个页面，汇总接收 / 安装记录：顶部安装状态与权限提示，下面按文件类型筛选（全部 / 安装包 / 文档 / 图片 / 视频 / 音频 / 压缩包 / 其他，带数量），点「安装」按钮仅出现在可安装文件（apk / apks / xapk / apkm）且已下载完成的记录上；非安装包文件只显示记录与位置，不显示安装按钮 |
| 接收 | 下载进度实时展示；应用类自动安装，普通文件保存到 `下载/appShare/` |
| 发送前兼容性预检 | 一键共享选设备时，自动探测每台设备的 CPU 架构、Android 版本、剩余空间、是否授权安装未知应用，以及对方是否已安装同名应用（版本号 + 签名指纹）。必然装不上的设备直接置灰不可选，并用红字写明原因，避免白传 |

### 兼容性预检规则（发送方在选择设备时判定）

| 规则 | 依据 | 结果 |
|---|---|---|
| CPU 架构不兼容 | 扫描待提取的 base + 全部分包中 `lib/` 目录得到应用支持的 ABI；对方在 hello/ping 中上报 `SUPPORTED_ABIS`；两者无交集（如应用仅 arm64-v8a、对方仅 armeabi-v7a） | 拦截（置灰 + 红字原因） |
| 系统版本过低 | 应用 `minSdkVersion` > 对方 `Build.VERSION.SDK_INT` | 拦截 |
| Android 14+ 旧应用限制 | 对方 SDK ≥ 34 且应用 `targetSdkVersion` < 23 | 拦截 |
| 存储空间不足 | 对方 `/data` 可用空间 < 应用体积 × 2 + 32 MB | 拦截 |
| 签名冲突 | 对方已装同名应用且签名证书 SHA-256 不同，覆盖安装必失败 | 拦截，提示先在对方卸载 |
| 禁止降级 | 对方已装同名应用 versionCode 更高 | 拦截 |
| 对方未授权安装 | 对方 appShare 未开启「安装未知应用」 | 不拦截，标注「需授权」提示 |
| 对方已装相同/较低版本 | — | 不拦截，标注「覆盖」/「升级」 |

预检信息来自 UDP hello 与 `/api/ping` 新增字段（`abis` / `sdk` / `free` / `install`，协议版本 2）以及新增的 `GET /api/appinfo?pkg=<包名>` 接口（返回对方已装同名应用的 `versionCode` 与签名指纹）。旧版 appShare 未上报这些字段时自动跳过对应检查，并在列表标注「旧版 appShare（未上报架构）」。发送动作本身（`shareApp`）在执行前会再校验一次，防止选完设备后状态变化。

### OBB 处理（XAPK）

- 解析容器时用 `ZipFile` 列出条目，识别 `Android/obb/<包名>/<相对路径>` 的 `.obb` 文件（`config.*.apk` 等分包照常安装），弹窗显示应用名、文件列表、总大小与目标目录；「仅安装 APK」会在结果里明确提示 `未写入 OBB 数据，应用可能无法正常运行`。
- 选择「安装 APK + OBB」时：先完成系统安装确认，成功后再从原压缩包流式写入 `/sdcard/Android/obb/<包名>/`（不落缓存；先写 `.part` 再改名；目标同名同大小文件跳过；写入前检查剩余空间需 ≥ OBB 总大小 + 64 MB）。
- **权限**：Android 11+（API 30+）需要「所有文件访问权限」（`MANAGE_EXTERNAL_STORAGE`）。未授权时弹窗显示提示与「去授权：所有文件访问权限」按钮，跳到系统对应页面；开启后返回应用，弹窗自动切换为「安装 APK + OBB（推荐）」。Android 8–10 走 `WRITE_EXTERNAL_STORAGE` 运行时授权。
- 应用在后台（未前台）时无法弹窗，自动按「仅安装 APK」处理并在结果消息中注明，不会卡住接收流程。
- 结果反馈：成功显示 `安装成功，已写入 N 个 OBB`；安装成功但 OBB 写入失败显示 `APK 已安装，但 OBB 写入失败：<原因>`（可在接收记录点「重新安装」重试）。

## 协议（appShare 之间）

- UDP 47890：`{"t":"hello","v":3,"id","name","model","port","abis":[...],"sdk","free","install"}` 广播发现
- HTTP `:47891`
  - `GET  /api/ping` → 设备信息（含 `abis` / `sdk` / `free` / `install`）
  - `GET  /api/appinfo?pkg=<包名>` → `{"installed":true,"versionCode":N,"sig":"<签名证书 SHA-256>"}`，未安装返回 `{"installed":false}`
  - `GET  /api/shared` → 已注册共享文件列表
  - `GET  /api/file/{token}?sid=<会话id>` → 下载文件；带 `sid` 时以流式响应上报传输进度并支持中途取消（已取消返回 `410`）
  - `POST /api/share` → `{"requestId","from":{...},"items":[{token,name,size,kind,label,packageName,versionName}]}`，阻塞等待对方确认，返回 `{"accepted":true|false}`
  - `POST /api/cancel` → `{"sid":"<会话id>","token":"<可选，取消单个文件>","all":true|false}`，双向取消通知：对端停止对应文件 / 整个会话的传输

## 目录结构

```
app/src/main/java/com/appshare/
├── App.kt / Prefs.kt / MainActivity.kt
├── model/Models.kt              协议数据模型与 JSON 序列化
├── net/DiscoveryService.kt      UDP 发现
├── net/HttpFileServer.kt        纯 Socket 实现的最小 HTTP 服务
├── net/ShareClient.kt           请求 / 下载客户端
├── data/InstalledApps.kt        已安装应用列表
├── data/ApkExtractor.kt         提取 APK / 生成 APKS
├── data/AppInspector.kt         应用安装特征（minSdk/targetSdk/ABI/签名/versionCode）
├── install/ApkInstaller.kt      PackageInstaller 会话安装（容器解析 / OBB 询问）
├── install/ObbInstaller.kt      OBB 写入公共存储与权限检查
├── install/InstallCenter.kt     安装状态、结果中转与 OBB 选择弹窗状态
├── install/InstallResultReceiver.kt
├── share/LanShareEngine.kt      共享引擎（注册表 / 发送 / 接收）
├── share/Compatibility.kt       发送前兼容性预检规则
├── service/ShareService.kt      前台服务保活
├── util/                        格式化 / 网络 / Uri / 通知 / 设备能力(DeviceCaps)
└── ui/                          主题、组件、应用 / 共享 / 文件三个页面、弹层与对话框
```

## 构建

前置：JDK 17+、Android SDK（platform 36、build-tools 35+）。在仓库根目录创建 `local.properties` 指向 SDK：

```
sdk.dir=/Users/<you>/Library/Android/sdk
```

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 已知边界（平台限制）

1. 非系统应用通过 `PackageInstaller` 安装时，Android 仍会弹一次**系统安装确认**，需要接收方点一下「安装」，无法完全绕过。
2. 首次安装需开启「安装未知应用」权限（`appShare` 会引导跳转设置并自动续接安装）。
3. 部分路由/企业 Wi-Fi 开启 AP 隔离会阻断 UDP 广播与局域网互访；可用「手动连接」输入对方 IP:端口（端口见「共享」页顶部卡片）。
4. 华为/荣耀设备需关闭「纯净模式」以免拦截侧载。
5. XAPK 的 OBB 支持范围：仅识别 `Android/obb/<包名>/` 下的 `.obb` 条目；不处理 `Android/data/` 附带数据，也不处理 APKM 的加密/合并包。Android 11+ 需要「所有文件访问权限」，未授权时只能仅装 APK；Android 10（API 29）系统同样限制直接写 `Android/obb`，可能失败并给出原因。
6. 仅支持同网段 IPv4 局域网，暂未实现 TLS 加密（明文 HTTP，仅建议在可信局域网内使用）。
