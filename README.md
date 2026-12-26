# ATV Diagnostics

[简体中文](README.zh-CN.md)

ATV Diagnostics is a native Android TV app that displays observed playback diagnostics for the official Apple TV app. It is intended for people who want to check what their device is actually decoding while watching a video.

**[Download the latest APK](https://github.com/aud-sin/ATV-Diagnostics/releases/latest)**

## Features

- A playback HUD with effective picture resolution, dynamic range, video codec, frame rate and audio output, when the corresponding data is available.
- Device-wide download rate with a 30-second history graph.
- Independent background diagnostics, HUD visibility and session recording controls.
- Optional Display key shortcut for compatible remote controls during Apple TV playback.
- Local session recording and JSON Lines log export.
- Remote-friendly native interface with English, Simplified Chinese and system-default language options.

## Requirements

- Android TV running Android 12 (API 31) or later and the official Apple TV app.
- Initial log-reading permission via local or external ADB. Overlay permission is needed to display the HUD.
- Optional accessibility service for the remote shortcut. The supported Display key event varies across remotes and devices.

The available playback metrics depend on the events exposed by the device and the Apple TV app. Resolution is derived from observed decoder output and crop information. The network graph measures total device receive throughput rather than source video bitrate. Unavailable information is shown as unknown.

## Install and set up

1. Download the APK from [Releases](https://github.com/aud-sin/ATV-Diagnostics/releases). Transfer it to your Android TV using a USB drive, a file-transfer app, or another supported method, and open it with a compatible file manager or APK installer. Allow installation from that source if prompted. You can also install it through ADB from the folder containing the APK.

   ```sh
   adb install --no-incremental atv-diagnostics-1.1.1.apk
   ```

2. Choose **Authorize log access** in Overview. On TVs with TCP ADB debugging enabled, the app connects to itself and requests log access. Approve the Android debugging prompt if shown. If local authorization is unavailable, grant the permission with external ADB.

   ```sh
   adb shell pm grant com.atvdiagnostics android.permission.READ_LOGS
   ```

3. Open ATV Diagnostics and grant overlay permission using the button in the app or the following ADB command.

   ```sh
   adb shell appops set com.atvdiagnostics SYSTEM_ALERT_WINDOW allow
   ```

4. Turn on **Diagnostics service**, then enable **Show HUD** and open Apple TV. You can start or stop recording from Overview and export completed sessions. To use the remote shortcut, enable the ATV Diagnostics Display key service from **Settings → Remote shortcut settings**.

In **Export logs**, choose **Save to Downloads** to save the JSON Lines file in `Download/ATV-Diagnostics`, **Choose save location** to use a compatible file picker, or **Export via another app** to send the log file to an installed app. Options that require a compatible app are unavailable when none is installed. When exporting via another app, finish saving in the receiving app.

Versions 1.1.0 and later use the new application ID. If upgrading from 1.0.0, export any sessions you want to keep, uninstall the earlier app, then install and authorize the new one.

## Data and permissions

The app reads selected local logcat events to derive playback diagnostics. It stores structured, user-initiated recordings in its private app storage. Sessions may contain device, Android and app version metadata, diagnostic values, timestamps and network interface statistics. The app does not record raw logcat messages or media URLs in these sessions.

The accessibility service is optional. It observes window changes and relevant key events to handle a supported short press during Apple TV playback. The HUD is a non-focusable, non-touchable overlay. The diagnostics service continues until you turn it off, including when the HUD is hidden.

The app requests network socket access for optional local ADB authorization. This feature connects only to `127.0.0.1:5555`, uses a temporary debugging key when required, sends a single log-permission grant command, and disconnects. On TVs that require wireless debugging pairing, use external ADB.

There is no analytics or telemetry. Logs leave the app only when you choose to export them. External project links open in the device's browser.

## Build from source

The app uses Java and the Android SDK with no third-party runtime UI framework. The build script has been verified with JDK 22, Android SDK Platform 36 and Build Tools 36.1.0 on Windows. Set `JAVA_HOME` and `ANDROID_HOME` (or pass the corresponding paths to the script).

For your own build, create and use your own signing key. Keep its keystore and password private.

```powershell
& "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore development.p12 -storetype PKCS12 -alias development -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ATV Diagnostics Development"
& ./app/build.ps1 -KeyStore ./development.p12 -KeyAlias development
```

The build script prompts for the signing password and produces `app/build/atv-diagnostics-1.1.1.apk`. To install your own differently signed build over an official installation, export any logs you want to keep and uninstall the official app first.

## Contributors

- [Aud-Sin](https://github.com/aud-sin) — project maintainer.
- [OpenAI Codex](https://github.com/openai/codex) — development, testing and documentation contributor.

## License

This project is licensed under the [MIT License](LICENSE). Bundled third-party notices are available in [the app assets](app/assets/licenses/) and in Settings → About.

ATV Diagnostics is an independent project and is not affiliated with Apple.
