# Router Manager — by DARKX TECH
Kotlin · Jetpack Compose · Material 3 · Coroutines · MVVM (ViewModel + router abstraction, manual DI).
Premium dark/blue UI with animated splash, secure admin login, dashboard, user management, network tools and activity logs.

## Live vs. demo data
* **Live**: Sign in with your router's IP, port, username and password (nothing is hardcoded). A green **LIVE** badge is shown.
* **Demo**: "Explore in Demo Mode" shows simulated data with an amber **DEMO DATA** badge. **No operation is ever faked**: all actions fail with a clear message in demo mode.

## Supported router API
Currently implemented: **OpenWrt** via the official `ubus` JSON-RPC HTTP endpoint (`http(s)://<ip>:<port>/ubus`, package `uhttpd-mod-ubus`, `rpcd`).
The admin account needs rpcd ACL access to `session`, `iwinfo`, `hostapd.<iface>`, `system`, `uci`, and `file` (read `/tmp/dhcp.leases`, exec `/sbin/wifi`).

| Feature | Status |
|---|---|
| List users / status / IP / MAC / signal | Supported (assoc list + DHCP leases) |
| Disconnect | Supported (`hostapd del_client`) |
| Block | Supported as a 24 h hostapd ban (the blocked marker is kept only for the current app session) |
| Unblock | **Not supported** (hostapd has no unban call); button explains this |
| Remove user, per-user password | **Not supported** (shared-PSK Wi-Fi has no per-user password) |
| Change Wi-Fi password | Supported (UCI set + commit + `wifi reload`) |
| Data usage | Packet counts only |

Other vendors: implement `RouterApi` (`Router.kt`) and return only the `Cap`s the router truly supports; the UI enables actions accordingly.

## Security
Credentials are stored only if "Remember login" is checked, in `EncryptedSharedPreferences` (Android Keystore AES-256). Inputs are validated. Use **HTTPS** when your router has a trusted certificate (self-signed certificates are rejected). Cleartext HTTP is allowed for typical LAN routers and flagged in the UI. Admin Logs are in-memory for the session.

## Build
Open in Android Studio (JDK 17) and run, or `gradle :app:assembleRelease` (Gradle 8.9). If you prefer the wrapper, run `gradle wrapper --gradle-version 8.9` once and commit it.
The release APK is signed with the debug key for easy installation; configure your own keystore for distribution.

## GitHub Actions
`.github/workflows/build.yml` runs on push to `main`, pull requests, and manual dispatch: Gradle validation → Kotlin compile → release APK → upload.
**Download the APK:** GitHub → **Actions** → select the run → **Artifacts** → `RouterManager-release-apk`.

## Login (automatic)
The login screen asks only for username and password. The router address is the Wi-Fi default gateway, detected automatically (private LAN addresses only); HTTP (80) and HTTPS (443) are tried, and the router's self-signed certificate is accepted for that LAN gateway only. If the router's firmware is not supported, the app says so instead of pretending to connect.
