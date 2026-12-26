# ATV Diagnostics

[简体中文](README.zh-CN.md)

ATV Diagnostics is a lightweight real-time playback diagnostics tool for the official Apple TV app on Android TV. The native overlay lets you check playback and device network information while watching.

**[Download the latest APK](https://github.com/aud-sin/ATV-Diagnostics/releases/latest)**

Current source version — 1.3.0.

## Live playback diagnostics

- A background diagnostics service that monitors Apple TV playback even when the HUD is hidden.
- A playback information HUD showing effective picture resolution, dynamic range (including Dolby Vision), video codec, frame rate and audio output when available.
- Device-wide download rate with a 30-second history graph, plus CDN provider and location information when both are available.
- An optional Display key shortcut for compatible remotes to toggle the HUD during Apple TV playback.
- A native TV remote interface with English, Simplified Chinese and system language options.

## Optional diagnostic logs

Diagnostic logging is optional. Live playback diagnostics and the HUD work independently of session recording.

Open **Settings → Diagnostic logs** to manually start or stop a recording, view elapsed time, and manage saved JSON Lines (JSONL) files. You can inspect a log's metadata, rename its display name, delete it, or export it. Selection mode supports multiple files, select all, batch deletion and ZIP export.

## Requirements

- Android TV running Android 12 (API 31) or later and the official Apple TV app.
- Android log-reading permission (`READ_LOGS`) via local or external ADB is required for live diagnostics. This permission allows the app to read playback events. Manual diagnostic log recording is a separate optional feature. Overlay permission is needed to display the HUD.
- Optional accessibility service for the remote shortcut. The supported Display key event varies across remotes and devices.

The available playback metrics depend on the events exposed by the device and the Apple TV app. Resolution is derived from observed decoder output and crop information. The network graph measures total device receive throughput rather than source video bitrate. Unavailable information is shown as unknown.

## Install and set up

1. Download the APK from [Releases](https://github.com/aud-sin/ATV-Diagnostics/releases). Transfer it to your Android TV using a USB drive, a file-transfer app, or another supported method, and open it with a compatible file manager or APK installer. Allow installation from that source if prompted. You can also install it through ADB from the folder containing the APK.

   ```sh
   adb install --no-incremental atv-diagnostics-1.3.0.apk
   ```

2. Choose **Authorize log access** in Overview. On TVs with TCP ADB debugging enabled, the app connects to itself and requests log access. Approve the Android debugging prompt if shown. If local authorization is unavailable, grant the permission with external ADB.

   ```sh
   adb shell pm grant com.atvdiagnostics android.permission.READ_LOGS
   ```

3. Open ATV Diagnostics and grant overlay permission using the button in the app or the following ADB command.

   ```sh
   adb shell appops set com.atvdiagnostics SYSTEM_ALERT_WINDOW allow
   ```

4. In **Overview**, turn on **Enable diagnostics service**, choose **Show HUD**, and open Apple TV. The HUD preference is saved and restored when you enable the service again. To use the remote shortcut, enable the ATV Diagnostics Display key accessibility service from **Settings → Display key settings**.

In **Settings → Diagnostic logs**, start a recording only when you want to save diagnostic data. Select a saved log or use **Select** for a batch ZIP archive. Stopping the diagnostics service finishes an active recording. Saved files remain available when the service is off.

In the export dialog, choose **Save to Downloads** to save the JSONL file or ZIP archive in `Download/ATV-Diagnostics`, **Choose save location** to use a compatible file picker, or **Export via another app** to send the log file to an installed app. Options that require a compatible app are unavailable when none is installed. When exporting via another app, finish saving in the receiving app.

Versions 1.1.0 and later use the new application ID. If upgrading from 1.0.0, export any sessions you want to keep, uninstall the earlier app, then install and authorize the new one.

### CDN intelligence

Local recognition uses Apple TV playback and connection observations with qualified CDN evidence. The HUD shows a compact CDN row when both the provider and a location are available. A recent media connection may have closed before the observation was emitted. CDN attribution can be tentative, and online IP geolocation estimates a location which may differ from the physical delivery site.

For online location estimates, the HUD uses the bundled bilingual place names when it can match the city or its administrative region, with the localized country name as a fallback. Saved diagnostic logs retain the original reported city, region and country.

In Settings, **Online CDN location lookup** is off by default. Enabling it requires explicit consent. Only eligible public media peer IP addresses are sent to [FreeIPAPI](https://freeipapi.com/) over HTTPS. Lookups are rate-limited, cached privately for up to 24 hours and cancelled when disabled. Private, synthetic and proxy-associated addresses and unresolved routes are excluded. Disabling the setting clears cached locations, while local recognition remains available. The service may observe the client's external IP. Session exports retain structured CDN evidence, location source, confidence and observation times.

## Data and permissions

The app reads selected local logcat events to derive playback diagnostics. It stores structured, user-initiated recordings in its private app storage. Sessions may contain device, Android and app version metadata, diagnostic values, timestamps and network interface statistics. The app does not record raw logcat messages or media URLs in these sessions.

The accessibility service is optional. It observes window changes and relevant key events to handle a supported short press during Apple TV playback. The HUD is a non-focusable, non-touchable overlay. The diagnostics service continues until you turn it off, including when the HUD is hidden.

The app requests network socket access for optional local ADB authorization. This feature connects only to `127.0.0.1:5555`, uses a temporary debugging key when required, sends a single log-permission grant command, and disconnects. On TVs that require wireless debugging pairing, use external ADB.

There is no analytics or telemetry. Logs leave the app only when you choose to export them. Optional online CDN geolocation sends the qualified peer IP as described above. External project links open in the device's browser.

## Build from source

The app uses Java and the Android SDK with no third-party runtime UI framework. The build script uses JDK 22, Android SDK Platform 36 and Build Tools 36.1.0 on Windows. Set `JAVA_HOME` and `ANDROID_HOME` (or pass the corresponding paths to the script).

For your own build, create and use your own signing key. Keep its keystore and password private.

```powershell
& "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore development.p12 -storetype PKCS12 -alias development -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ATV Diagnostics Development"
& ./app/build.ps1 -KeyStore ./development.p12 -KeyAlias development
```

The build script prompts for the signing password and produces `app/build/atv-diagnostics-1.3.0.apk`. To install your own differently signed build over an official installation, export any logs you want to keep and uninstall the official app first.

## Contributors

- [Aud-Sin](https://github.com/aud-sin) — project maintainer.
- [OpenAI Codex](https://github.com/openai/codex) — development, testing and documentation contributor.

## License

This project is licensed under the [MIT License](LICENSE). The adapted Presto CDN and GeoIP modules retain their Apache-2.0 notices. Bundled third-party notices are available in [the app assets](app/assets/licenses/) and in Settings → About.

ATV Diagnostics is an independent project and is not affiliated with Apple.
