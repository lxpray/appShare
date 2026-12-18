# appShare

局域网应用与文件互传工具。功能：**提取应用（APK / APKS）→ 局域网共享 / 一键共享 → 接收并安装**，同时内置独立的通用文件共享模块、文本互传、电脑网页收件箱与分享箱取件码。

- 语言：Kotlin + Jetpack Compose（Material 3）
- 最低系统：Android 8.0（API 26）
- 目标系统：Android 15（API 35），compileSdk 36
- 包名：`com.appshare`
- 当前版本：1.1.0（versionCode 4）

## 功能

| 模块 | 说明 |
|---|---|
| 应用提取 | 读取已安装应用列表（可显示系统应用、搜索、下拉刷新），单个应用可导出 **APK**（仅 base）或 **APKS**（base + 全部分包，zip 容器）到 `Android/data/com.appshare/files/extracted/` |
| 通用文件共享 | 「共享」页维护共享文件列表：添加任意文件（SAF 选择）→ 局域网内其他 appShare 设备可接收；不限于安装包 |
| 文本快速发送 | 「发送文本」输入文字（最多 20000 字）→ 选设备发送；对方同意后直接出现在「文件」页，可长按选择或一键复制 |
| 系统分享入口 | 任意应用通过系统分享菜单选择 appShare，可接收单个/多个文件或文本，弹出选设备面板发送 |
| 局域网服务 | 每台设备自动启动 HTTP 服务（默认端口 47891），UDP 47890 广播发现附近设备（每 2 秒），支持手动 IP 连接兜底；「附近设备」可刷新（立即重新广播并单播已知设备） |
| 二维码连接 | 「我的二维码」展示本机连接二维码；「扫码连接」用相机扫描对方二维码直接添加设备（兼容 `appshare://connect?...`、`http://ip:port`、纯 `ip:port`） |
| 一键共享 | 选择单个或多个应用 → 一键共享 → 勾选多台设备 → 并发发送请求；对方弹窗确认后自动接收、自动调起安装；支持多选批量共享 |
| 传输中卡片 | 「共享」页顶部展示进行中的传输会话：目标/来源设备、文件列表、进度条 / 百分比 / 已传字节 / 速度 / 剩余时间，全部完成后短暂保留结果再自动收起 |
| 断点续传 | 下载中断后自动从已完成偏移续传（加密传输按块对齐续传）；连接异常时自动重试并显示「正在续传…」 |
| 通知栏进度 | 前台通知实时显示传输进度，支持在通知栏「全部取消」；单文件/整个会话也可在应用内双方取消 |
| 电脑 Web 收件箱 | 电脑浏览器打开 `http://手机IP:47891` 即可上传文件到手机、下载手机共享文件、输入取件码取件；页面按浏览器语言自动显示中文或英文；数据仅在局域网内传输 |
| 分享箱与取件码 | 选文件创建分享箱，生成 6 位数字取件码（有效期 10 分钟 / 1 小时 / 24 小时 / 永久，可选一次性取件）；在浏览器打开 `/box` 输入取件码即可下载，支持二维码、复制取件码/链接、停止分享；分享箱持久化，重启应用后自动恢复，过期自动清理 |
| 接收安全 | 未知设备首次共享需 4 位动态 PIN 验证（发送方屏幕显示、接收方输入）；可选择「信任并接收」加入白名单，信任设备下次免 PIN，可随时在「信任设备」中移除；取件码取件接口同样校验取件码与一次性状态 |
| 传输加密 | 双方都支持时自动启用应用层加密：ECDH(P-256) 协商 + HKDF-SHA256 派生会话密钥，文件按 64KB 分块 AES-256-GCM 加密，支持按块断点续传；旧版 appShare 或网页上传/下载自动降级明文 |
| WLAN 直连 | 免路由器点对点互传：搜索附近 WLAN 直连设备 → 发起连接（系统弹窗确认）→ 自动发现彼此并加入「附近设备」，可直接发送文件、应用或文本；支持断开直连 |
| 安装 | 支持 APK / APKS / XAPK / APKM / ZIP（zip 类容器会解出全部 split APK 作为一次会话提交），本地选择或局域网接收均可；可分卷多选 |
| 自动删包 | 接收端安装应用成功后可自动删除安装包缓存与 `下载/appShare` 副本（「文件」页可开关，默认开启） |
| XAPK 的 OBB | 检测到 `Android/obb/<包名>/` 下的 OBB 时先弹窗说明并提供三个选择：**安装 APK + OBB**（推荐）/ **仅安装 APK**（提示可能无法运行）/ **取消安装**；选带 OBB 后安装成功自动写入 `/sdcard/Android/obb/<包名>/`，无需先解压到缓存 |
| 文件记录（文件页） | 汇总接收 / 安装记录：顶部安装状态与权限提示，按文件类型筛选（全部 / 安装包 / 文档 / 图片 / 视频 / 音频 / 压缩包 / 其他），仅可安装且已下载完成的记录显示「安装」 |
| 发送前兼容性预检 | 一键共享选设备时自动探测对方 CPU 架构、Android 版本、剩余空间、是否授权安装未知应用，以及对方是否已安装同名应用（版本号 + 签名指纹）。必然装不上的设备直接置灰并用红字写明原因 |
| 外观与多端 | 外观支持「跟随系统 / 浅色 / 深色」手动切换并持久化；平板/大屏（宽度 ≥600dp）自动切换为左侧导航栏 + 内容限宽居中，共享页左右双栏；全应用中英双语（跟随系统语言，Android 13+ 可在系统「应用信息 → 语言」中为 appShare 单独设置语言）；桌面长按图标提供「发送文本 / 电脑收件箱 / WLAN 直连」快捷方式；快捷设置磁贴一键开启/关闭局域网共享服务 |

### 兼容性预检规则（发送方在选择设备时判定）

| 规则 | 依据 | 结果 |
|---|---|---|
| CPU 架构不兼容 | 扫描待提取的 base + 全部分包中 `lib/` 目录得到应用支持的 ABI；对方在 hello/ping 中上报 `SUPPORTED_ABIS`；两者无交集 | 拦截（置灰 + 红字原因） |
| 系统版本过低 | 应用 `minSdkVersion` > 对方 `Build.VERSION.SDK_INT` | 拦截 |
| Android 14+ 旧应用限制 | 对方 SDK ≥ 34 且应用 `targetSdkVersion` < 23 | 拦截 |
| 存储空间不足 | 对方 `/data` 可用空间 < 应用体积 × 2 + 32 MB | 拦截 |
| 签名冲突 | 对方已装同名应用且签名证书 SHA-256 不同，覆盖安装必失败 | 拦截，提示先在对方卸载 |
| 禁止降级 | 对方已装同名应用 versionCode 更高 | 拦截 |
| 对方未授权安装 | 对方 appShare 未开启「安装未知应用」 | 不拦截，标注「需授权」提示 |
| 对方已装相同/较低版本 | — | 不拦截，标注「覆盖」/「升级」 |

预检信息来自 UDP hello 与 `/api/ping` 字段（`abis` / `sdk` / `free` / `install`，协议版本 3）以及 `GET /api/appinfo?pkg=<包名>` 接口。旧版 appShare 未上报这些字段时跳过对应检查，并标注「旧版 appShare（未上报架构）」。

### OBB 处理（XAPK）

- 解析容器时用 `ZipFile` 列出条目，识别 `Android/obb/<包名>/<相对路径>` 的 `.obb` 文件（`config.*.apk` 等分包照常安装），弹窗显示应用名、文件列表、总大小与目标目录。
- 选择「安装 APK + OBB」时：先完成系统安装确认，成功后再从原压缩包流式写入（不落缓存；先写 `.part` 再改名；目标同名同大小文件跳过；写入前检查剩余空间需 ≥ OBB 总大小 + 64 MB）。
- **权限**：Android 11+ 需要「所有文件访问权限」（`MANAGE_EXTERNAL_STORAGE`），未授权时弹窗引导跳转；Android 8–10 走 `WRITE_EXTERNAL_STORAGE` 运行时授权。
- 应用在后台（未前台）时自动按「仅安装 APK」处理并在结果消息中注明，不会卡住接收流程。

## 协议（appShare 之间）

- UDP 47890：`{"t":"hello","v":3,"id","name","model","port","abis":[...],"sdk","free","install","pub"}`
- HTTP `:47891`
  - `GET  /` → 电脑 Web 收件箱页面（按 `Accept-Language` 返回中/英文）
  - `GET  /api/ping` → 设备信息（含 `id` / `name` / `model` / `port` / `abis` / `sdk` / `free` / `install` / `pub`）
  - `GET  /api/appinfo?pkg=<包名>` → `{"installed":true,"versionCode":N,"sig":"<签名证书 SHA-256>"}`
  - `GET  /api/shared` → 已注册共享文件列表（不含分享箱条目）
  - `GET  /api/file/{token}?sid=<会话 id>` → 下载文件；加密传输时按密文分块流式返回并支持 `Range` 断点续传与取消（已取消返回 `410`）
  - `POST /api/share` → `{"requestId","from":{...},"items":[{token,name,size,kind,label,packageName,versionName,text}],"fromPub","enc"}`，阻塞等待对方确认/PIN 验证，返回 `{"accepted":true|false,...}`
  - `POST /api/cancel` → `{"sid":"<会话 id>","token":"<可选，取消单个文件>","all":true|false}`，双向取消通知
  - `POST /api/upload?name=<文件名>` → 电脑网页上传文件（流式落盘到 `下载/appShare`）
  - `POST /api/announce` → WLAN 直连组网后连接端向组主（`192.168.49.1:47891`）登记，双方互加入附近设备
  - `GET  /box?code=<6 位取件码>` → 分享箱取件页面（按 `Accept-Language` 返回中/英文）
  - `POST /api/box/open` → `{"code":"XXXXXX"}` → 返回分享箱标题、剩余有效期、是否一次性、文件列表（含已取状态）
  - `GET  /api/box/file/{token}?code=<取件码>` → 下载箱内文件；一次性模式下已取文件返回 `410`，全部取完或停止分享后取件码失效

## 目录结构

```
app/src/main/java/com/appshare/
├── App.kt / Prefs.kt / MainActivity.kt / I18n.kt
├── model/Models.kt              协议数据模型与 JSON 序列化
├── net/DiscoveryService.kt      UDP 发现
├── net/HttpFileServer.kt        纯 Socket 实现的最小 HTTP 服务
├── net/ShareClient.kt           请求 / 下载 / 取消 / 直连 announce 客户端
├── net/WifiDirectManager.kt     WLAN 直连（Wi-Fi Direct）封装
├── data/InstalledApps.kt        已安装应用列表
├── data/ApkExtractor.kt         提取 APK / 生成 APKS
├── data/AppInspector.kt         应用安装特征（minSdk/targetSdk/ABI/签名/versionCode）
├── install/ApkInstaller.kt      PackageInstaller 会话安装（容器解析 / OBB 询问）
├── install/ObbInstaller.kt      OBB 写入公共存储与权限检查
├── install/InstallCenter.kt     安装状态、结果中转与 OBB 选择弹窗状态
├── share/LanShareEngine.kt      共享引擎（注册表 / 发送 / 接收 / 分享箱 / PIN / 加密 / 直连）
├── share/Compatibility.kt       发送前兼容性预检规则
├── service/ShareService.kt      前台服务保活
├── service/ShareTileService.kt  快捷设置磁贴（启停共享）
├── web/WebInbox.kt              电脑 Web 收件箱页面
├── web/BoxWeb.kt                分享箱取件页面
├── util/                        格式化 / 网络 / Uri / 通知 / 设备能力(DeviceCaps) / 二维码 / 加密(TransferCrypto)
└── ui/                          主题、组件、应用 / 共享 / 文件三页、外观设置、对话框与弹层
app/src/test/java/com/appshare/  单元测试（格式化 / i18n / 二维码 / 加密 / 兼容性预检）
.github/workflows/android.yml    CI：单元测试 + debug 构建
```

## 构建与测试

前置：JDK 17+、Android SDK（platform 36、build-tools 35+）。在仓库根目录创建 `local.properties` 指向 SDK：

```
sdk.dir=/Users/<you>/Library/Android/sdk
```

```bash
# 单元测试
./gradlew :app:testDebugUnitTest

# Debug 构建
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Release 构建（开启 R8 代码压缩/混淆与资源裁剪，需配置 keystore.properties）
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

## 已知边界（平台限制）

1. 非系统应用通过 `PackageInstaller` 安装时，Android 仍会弹一次**系统安装确认**，需要接收方点一下「安装」，无法完全绕过；部分厂商系统（如华为）还会要求备案风险确认与锁屏密码。
2. 首次安装需开启「安装未知应用」权限（appShare 会引导跳转设置并自动续接安装）。
3. 部分路由/企业 Wi-Fi 开启 AP 隔离会阻断 UDP 广播与局域网互访；可用「手动连接」输入对方 IP:端口，或使用「WLAN 直连」。
4. 华为/荣耀设备需关闭「纯净模式」以免拦截侧载；WLAN 直连搜索/连接需要 WLAN 与「附近设备 / 精确位置」权限，且连接时系统可能弹出确认框。
5. XAPK 的 OBB 支持范围：仅识别 `Android/obb/<包名>/` 下的 `.obb` 条目；不处理 `Android/data/` 附带数据，也不处理 APKM 的加密/合并包。Android 11+ 需要「所有文件访问权限」。
6. 仅支持同网段 IPv4 局域网 / WLAN 直连网段，暂未实现公网穿透与 TLS；appShare 之间在双方都支持时使用应用层加密（ECDH + AES-256-GCM），旧版对端与网页收件箱/取件页走明文 HTTP（仍仅在局域网内传输）。
7. 分享箱取件码为 6 位数字，仅在手机在线且位于局域网（或 WLAN 直连）内有效；手机离线、停止分享或过期后取件码立即失效。
8. 英文界面跟随系统语言（Android 13+ 可通过系统「应用信息 → 语言」单独设置）；华为 Android 12 等旧机型不支持 per-app 语言，只能切换整个系统语言。
