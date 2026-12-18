# VpnBridge — Hotspot VPN & Built-in V2Ray (Kotlin Multiplatform)

A Kotlin Multiplatform (Jetpack Compose + Compose Multiplatform Desktop) application for **Android** and **Windows PC** that lets hotspot clients share your VPN connection, with both:
1. **Built-in V2Ray / Xray Mode** (uses official Xray-core v26.11.9 on PC and AndroidLibXrayLite v26.12.11 `libv2ray.aar` on Android)
2. **Existing Local VPN Bridge Mode** (no-root SOCKS5 / HTTP / PAC proxy server that bridges any already-running third-party VPN on your phone over hotspot)
3. **PC Client Receiver Mode** (connects Windows PC to your phone's hotspot proxy, configures Windows per-user proxy automatically, and monitors live speed/totals)

## Project Structure
- `shared/` — Kotlin Multiplatform core (`V2RayUriParser`, `XrayConfigBuilder`, `TrafficTracker`, `LocalProxyBridge`, `NetworkDiscovery`, `VpnBridgeController`, and Compose UI screens)
- `androidApp/` — Android `VpnService` (`V2RayVpnService`), foreground hotspot proxy service (`HotspotBridgeService`), `MainActivity`, and `libs/libv2ray.aar`
- `desktopApp/` — Windows/Desktop Compose app, `XrayProcessRunner`, `WindowsProxyHelper`, and bundled `resources/xray/win-x64/xray.exe`

## How to Build & Run
1. Install **JDK 17** and **Android Studio** (with Android SDK API 35).
2. Open `C:\Users\kavid\.gemini\antigravity\scratch\vpn-bridge` in **Android Studio**.
3. Wait for Gradle sync to complete.
4. **Run on PC:** Run `:desktopApp` (`com.vpnbridge.desktop.MainKt`) or `./gradlew :desktopApp:run`.
5. **Run on Android:** Select the `androidApp` configuration and run on your Android device (Android 8.0+ / API 26+).
6. **Run Unit Tests:** `./gradlew :shared:desktopTest`
