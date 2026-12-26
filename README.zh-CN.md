# ATV 播放诊断

[English](README.md)

ATV 播放诊断是一款原生 Android TV 应用，为 Apple TV 官方客户端显示实际观测到的播放诊断信息，帮助用户在观看影片时了解设备的解码和网络接收状态。

**[下载最新 APK](https://github.com/aud-sin/ATV-Diagnostics/releases/latest)**

## 功能

- 播放信息 HUD，在具备相应数据时显示有效画面分辨率、动态范围、视频编码、帧率及音频输出信息。
- 整机下载速率及最近 30 秒的实时曲线。
- 独立控制后台诊断服务、HUD 显示及会话记录。
- 支持兼容遥控器在 Apple TV 播放时使用屏显键快捷操作。
- 本地会话记录及 JSON Lines 日志导出。
- 适合电视遥控器操作的原生界面，支持简体中文、English 及跟随系统语言。

## 使用要求

- Android 12（API 31）或以上版本的 Android TV，以及 Apple TV 官方客户端。
- 初次使用时通过本机或外部 ADB 授予日志读取权限；显示 HUD 需要悬浮窗权限。
- 屏显键快捷操作为可选功能，需要启用无障碍服务，实际支持情况取决于设备和遥控器发送的按键事件。

可用的播放指标取决于设备及 Apple TV 客户端提供的日志事件。分辨率来源于观测到的解码输出及有效画面范围（Crop），网络速率为整机接收速率。缺少观测数据时，界面会显示未知。

## 安装和设置

1. 从 [Releases](https://github.com/aud-sin/ATV-Diagnostics/releases) 下载 APK。可通过 U 盘、文件传输应用或其他受支持的方式将安装包传到 Android TV，再使用兼容的文件管理器或 APK 安装器打开。若系统提示，请允许该来源安装应用。也可以从 APK 所在目录通过 ADB 安装。

   ```sh
   adb install --no-incremental atv-diagnostics-1.1.1.apk
   ```

2. 在概览页选择 **授予日志权限**。电视启用 TCP ADB 调试后，应用可连接本机并请求日志读取权限。如出现 Android 调试授权弹窗，请确认允许。本机授权不可用时，也可通过外部 ADB 授权。

   ```sh
   adb shell pm grant com.atvdiagnostics android.permission.READ_LOGS
   ```

3. 打开 ATV 播放诊断，在应用中授予悬浮窗权限，也可以使用以下 ADB 命令完成授权。

   ```sh
   adb shell appops set com.atvdiagnostics SYSTEM_ALERT_WINDOW allow
   ```

4. 开启 **诊断服务**，根据需要开启 **显示 HUD**，然后打开 Apple TV。在概览页开始、停止记录并导出已完成的会话。如需屏显键快捷操作，在 **设置 → 屏显键设置** 中启用 ATV 播放诊断屏显键无障碍服务。

在 **导出日志** 中，选择 **保存到下载目录** 将 JSON Lines 文件保存到 `Download/ATV-Diagnostics`，选择 **选择保存位置** 使用兼容的文件选择器，或选择 **通过其他应用导出** 将日志文件发送给已安装的应用。如果没有兼容的应用，相应选项将不可用。通过其他应用导出时，请在接收应用内完成保存。

1.1.0 及后续版本使用新的应用包名。如果从 1.0.0 升级，请先导出需要保留的会话，卸载旧应用，再安装并授权新版。

## 数据及权限

应用读取筛选后的本机 logcat 事件以提取播放诊断信息，用户手动开始的会话以结构化日志形式保存在应用私有目录。会话可能包含设备、Android 与应用版本信息、诊断指标、时间戳及网络接口统计。会话文件中不保存原始 logcat 消息或媒体 URL。

无障碍服务为可选功能，通过窗口变化和相关按键事件检测 Apple TV 播放时的受支持屏显键短按操作。HUD 为无法获取焦点、触摸穿透的原生悬浮窗。诊断服务开启期间，即使隐藏 HUD，后台采集仍持续运行。

应用的网络套接字权限用于可选的本机 ADB 授权功能。该功能仅连接 `127.0.0.1:5555`，需要时生成临时调试密钥，只发送日志权限授权指令，并在尝试完成后断开连接。仅支持无线调试配对的电视可使用外部 ADB。

应用不含分析统计或遥测功能。只有在用户主动导出时，日志才会保存到应用之外。外部项目链接由设备浏览器打开。

## 从源码构建

应用采用原生 Java 和 Android SDK 开发，无第三方运行时 UI 框架。构建脚本已在 Windows、JDK 22、Android SDK Platform 36 和 Build Tools 36.1.0 环境验证。请设置 `JAVA_HOME` 和 `ANDROID_HOME`，或向脚本指定相应路径。

自行构建时请生成自己的签名密钥，妥善保管密钥库及密码。

```powershell
& "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore development.p12 -storetype PKCS12 -alias development -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ATV Diagnostics Development"
& ./app/build.ps1 -KeyStore ./development.p12 -KeyAlias development
```

脚本会提示输入签名密码，最终生成 `app/build/atv-diagnostics-1.1.1.apk`。如需安装使用不同签名的自行构建版本，请先导出所需日志并卸载官方发行版。

## 贡献者

- [Aud-Sin](https://github.com/aud-sin)，项目维护者。
- [OpenAI Codex](https://github.com/openai/codex)，开发、测试和文档贡献者。

## 开源许可证

本项目采用 [MIT 许可证](LICENSE)。第三方开源声明包含在[应用资源](app/assets/licenses/)中，也可以通过设置页的关于区域查看。

ATV 播放诊断是独立项目，与 Apple 无隶属关系。
