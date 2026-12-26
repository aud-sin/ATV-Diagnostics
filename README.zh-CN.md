# ATV 播放诊断

[English](README.md)

ATV 播放诊断是一款面向 Android TV 官方 Apple TV 客户端的轻量级实时播放诊断工具，通过原生 HUD 悬浮窗在观看影片时显示播放和设备网络信息。

**[下载最新 APK](https://github.com/aud-sin/ATV-Diagnostics/releases/latest)**

当前源码版本为 1.3.0。

## 实时播放诊断

- 后台诊断服务持续监测 Apple TV 播放信息，隐藏 HUD 时也可运行。
- 播放信息 HUD 悬浮窗提供有效画面分辨率、动态范围（包括 Dolby Vision）、视频编码、帧率及音频输出信息，以实际可用数据为准。
- 整机下载速率及最近 30 秒的实时曲线，在服务商和位置均可识别时显示 CDN 信息。
- 兼容遥控器可在 Apple TV 播放时使用屏显键快捷切换 HUD。
- 适合电视遥控器操作的原生界面，支持简体中文、English 及跟随系统语言。

## 可选诊断日志

诊断日志记录为可选功能。实时播放诊断和 HUD 悬浮窗均可独立运行，无需启动日志记录。

在 **设置 → 诊断日志** 中可手动开始或结束记录、查看记录时长并管理已保存的 JSON Lines（JSONL）文件。支持查看详情、修改显示名称、删除及导出单个日志，也支持多选、全选、批量删除和 ZIP 批量导出。

## 使用要求

- Android 12（API 31）或以上版本的 Android TV，以及 Apple TV 官方客户端。
- 实时诊断需要通过本机或外部 ADB 授予 Android 日志读取权限（`READ_LOGS`），用于读取播放事件。应用内主动诊断日志记录属于独立的可选功能。显示 HUD 需要悬浮窗权限。
- 屏显键快捷操作为可选功能，需要启用无障碍服务，实际支持情况取决于设备和遥控器发送的按键事件。

可用的播放指标取决于设备及 Apple TV 客户端提供的日志事件。分辨率来源于观测到的解码输出及有效画面范围（Crop），网络速率为整机接收速率。缺少观测数据时，界面会显示未知。

## 安装和设置

1. 从 [Releases](https://github.com/aud-sin/ATV-Diagnostics/releases) 下载 APK。可通过 U 盘、文件传输应用或其他受支持的方式将安装包传到 Android TV，再使用兼容的文件管理器或 APK 安装器打开。若系统提示，请允许该来源安装应用。也可以从 APK 所在目录通过 ADB 安装。

   ```sh
   adb install --no-incremental atv-diagnostics-1.3.0.apk
   ```

2. 在概览页选择 **授予日志权限**。电视启用 TCP ADB 调试后，应用可连接本机并请求日志读取权限。如出现 Android 调试授权弹窗，请确认允许。本机授权不可用时，也可通过外部 ADB 授权。

   ```sh
   adb shell pm grant com.atvdiagnostics android.permission.READ_LOGS
   ```

3. 打开 ATV 播放诊断，在应用中授予悬浮窗权限，也可以使用以下 ADB 命令完成授权。

   ```sh
   adb shell appops set com.atvdiagnostics SYSTEM_ALERT_WINDOW allow
   ```

4. 在概览页开启 **启用诊断服务**，根据需要开启 **显示 HUD**，然后打开 Apple TV。HUD 显示偏好会保存，并在重新开启诊断服务时恢复。如需屏显键快捷操作，在 **设置 → 屏显键设置** 中启用 ATV 播放诊断屏显键无障碍服务。

在 **设置 → 诊断日志** 中，仅在需要保存诊断数据时开始记录。可选择单个已保存的日志，或通过 **选择** 批量导出 ZIP 文件。关闭诊断服务时，当前记录会正常结束，历史日志仍可管理。

在导出对话框中，选择 **保存到下载目录** 将 JSONL 文件或 ZIP 归档保存到 `Download/ATV-Diagnostics`，选择 **选择保存位置** 使用兼容的文件选择器，或选择 **通过其他应用导出** 将日志文件发送给已安装的应用。如果没有兼容的应用，相应选项将不可用。通过其他应用导出时，请在接收应用内完成保存。

1.1.0 及后续版本使用新的应用包名。如果从 1.0.0 升级，请先导出需要保留的会话，卸载旧应用，再安装并授权新版。

### CDN 识别

本地识别结合 Apple TV 播放状态、连接观测及符合条件的 CDN 证据。HUD 仅在服务商和位置均已取得时显示 CDN 行。媒体连接可能在日志输出前已关闭。CDN 服务商识别可能属于推测，在线 IP 地理位置属于估算，可能与实际物理交付位置存在差异。

在线地理位置采用内置的中英文地名表，依次匹配城市及上一级行政区，无法匹配时显示当前语言的国家名称。诊断日志保留在线服务返回的原始城市、行政区及国家信息。

在设置中，**在线 CDN 地理位置查询** 默认关闭。开启时需明确授权。仅符合条件的媒体连接公网 IP 地址通过 HTTPS 发送至 [FreeIPAPI](https://freeipapi.com/)。查询进行限频，结果保存在应用私有缓存中，最长 24 小时。私有地址、合成地址、代理相关地址及路由无法确认的地址均不参与查询。关闭后取消查询并清除地理位置缓存，本地识别仍可使用。服务商可能获取客户端的外部 IP。会话导出保留结构化 CDN 证据、位置来源、置信度及观测时间。

## 数据及权限

应用读取筛选后的本机 logcat 事件以提取播放诊断信息，用户手动开始的会话以结构化日志形式保存在应用私有目录。会话可能包含设备、Android 与应用版本信息、诊断指标、时间戳及网络接口统计。会话文件中不保存原始 logcat 消息或媒体 URL。

无障碍服务为可选功能，通过窗口变化和相关按键事件检测 Apple TV 播放时的受支持屏显键短按操作。HUD 为无法获取焦点、触摸穿透的原生悬浮窗。诊断服务开启期间，即使隐藏 HUD，后台采集仍持续运行。

应用的网络套接字权限用于可选的本机 ADB 授权功能。该功能仅连接 `127.0.0.1:5555`，需要时生成临时调试密钥，只发送日志权限授权指令，并在尝试完成后断开连接。仅支持无线调试配对的电视可使用外部 ADB。

应用不含分析统计或遥测功能。只有在用户主动导出时，日志才会保存到应用之外。可选在线 CDN 查询发送符合条件的公网 IP，详见上文。外部项目链接由设备浏览器打开。

## 从源码构建

应用采用原生 Java 和 Android SDK 开发，无第三方运行时 UI 框架。构建脚本使用 Windows、JDK 22、Android SDK Platform 36 和 Build Tools 36.1.0。请设置 `JAVA_HOME` 和 `ANDROID_HOME`，或向脚本指定相应路径。

自行构建时请生成自己的签名密钥，妥善保管密钥库及密码。

```powershell
& "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore development.p12 -storetype PKCS12 -alias development -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ATV Diagnostics Development"
& ./app/build.ps1 -KeyStore ./development.p12 -KeyAlias development
```

脚本会提示输入签名密码，最终生成 `app/build/atv-diagnostics-1.3.0.apk`。如需安装使用不同签名的自行构建版本，请先导出所需日志并卸载官方发行版。

## 贡献者

- [Aud-Sin](https://github.com/aud-sin)，项目维护者。
- [OpenAI Codex](https://github.com/openai/codex)，开发、测试和文档贡献者。

## 开源许可证

本项目采用 [MIT 许可证](LICENSE)。移植自 Presto 的 CDN 和 GeoIP 模块保留 Apache-2.0 许可声明。第三方开源声明包含在[应用资源](app/assets/licenses/)中，也可以通过设置页的关于区域查看。

ATV 播放诊断是独立项目，与 Apple 无隶属关系。
