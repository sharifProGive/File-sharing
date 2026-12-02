# Zentora Drop

**Developer:** Zentora CLC  
**Package ID:** `com.zentora.drop`  
**Platform:** Native Android (Kotlin, Jetpack Compose, Material 3, MVVM)  
**Architecture:** 100% Offline Peer-to-Peer — No Database, No Backend, No Cloud, No Login

Zentora Drop is an offline Android file transfer application engineered for fast, verifiable local file sharing over **Wi-Fi Direct**, **Android Local-Only Hotspot fallback**, **QR-based pairing**, and **direct streaming TCP sockets**.

---

## Core Capabilities

- **Zero-Permission File Selection:** Multi-file selection via Android Storage Access Framework (`OpenMultipleDocuments`) with zero broad storage permissions.
- **Real Wi-Fi Direct Discovery & Grouping:** Native `WifiP2pManager` peer scanning, connection negotiation, and Group Owner creation.
- **Local-Only Hotspot Fallback:** Uses Android's `WifiManager.startLocalOnlyHotspot` (Android 8.0+) when Wi-Fi Direct is unavailable on a peer device—sharing no cellular data or internet.
- **QR-Based Pairing:** Offline ZXing QR code generation on the Receiver screen and live CameraX QR scanning (plus manual IP/PIN fallback) on the Sender screen.
- **Explicit Receiver Approval:** Incoming TCP offers display sender name, IP, file list, and total size; transfers begin only after the receiver taps **Accept**.
- **Streaming Large Files over TCP:** Length-prefixed `ZDRP` control framing and 64 KB buffered streaming with real moving-window speed (`MB/s`) and ETA telemetry.
- **Validated Resume Support:** Interrupted partial `.zpart` files store metadata in local JSON; before resuming, both sides cryptographically validate the prefix **SHA-256** digest so corrupted fragments never poison a resumed file.
- **SHA-256 Integrity Verification:** Full-file streaming SHA-256 verification before promoting any received file out of `.staging/` into safe local storage (`Downloads/ZentoraDrop` or a user-chosen SAF folder).
- **Database-Free Local Storage:** Device settings use `SharedPreferences`; transfer history (`transfer_history.json`) and resume checkpoints (`resume_registry.json`) use atomic JSON files.
- **Background Foreground Service:** Android 14+ compliant `dataSync` foreground service with live progress notifications, WakeLock protection, and notification-action cancellation.
- **Dark, Light, and System Themes:** Precision Material 3 theming with locally bundled `Space Grotesk`, `Plus Jakarta Sans`, and `JetBrains Mono` typography.

---

## HOW TO BUILD AND DOWNLOAD APK FROM GITHUB

Pushing this repository to `main` or `master` automatically triggers the GitHub Actions workflow `.github/workflows/android-build.yml`, which runs unit tests and compiles an installable Debug APK (`app-debug.apk`).

1. Open the GitHub repository in your browser.
2. Select the **Actions** tab near the top of the repository.
3. Open the **Zentora Drop Android APK Build** workflow from the left sidebar.
4. Select the latest successful workflow run (marked with a green checkmark).
5. Scroll down to the **Artifacts** section at the bottom of the run summary page.
6. Click **Zentora-Drop-Android-APK** to download the build ZIP archive.
7. Extract the downloaded ZIP file on your computer or Android device.
8. Transfer and install `app-debug.apk` on a compatible Android device (Android 7.0 / API 24 or newer; enable *Install unknown apps* when prompted by Android).

> **Important Note on Artifacts vs. Releases:**  
> GitHub Actions **Artifacts** are downloadable build outputs attached directly to each workflow run (retained for 30 days). They are **not** automatically published under GitHub **Releases**.

### How to Trigger a Manual Build

1. Open the **Actions** tab in GitHub.
2. Select **Zentora Drop Android APK Build** (or **Zentora Drop Android Release Build**).
3. Click **Run workflow**, choose your branch (`main` or `master`), and confirm **Run workflow**.

### How to Read Build Logs & Fix Failed Gradle Builds

1. Click any workflow run in **Actions**, then click the **Build Debug APK & Run Unit Tests** job.
2. Expand the failing step (for example, *Run JVM and Robolectric unit tests* or *Build Debug APK*).
3. Common fixes:
   - **Unit test failure:** Download the **Zentora-Drop-Unit-Test-Reports** artifact (uploaded automatically even when tests fail) and open `index.html` to see exact assertion details.
   - **Permission error on `gradlew`:** Ensure `gradlew` is committed and executable (`git update-index --chmod=+x gradlew`). The workflow also runs `chmod +x ./gradlew`.
   - **SDK/License error:** Confirm `compileSdk` in `app/build.gradle.kts` matches the installed platform in `.github/workflows/android-build.yml`.

### How Android Release Signing Works & Configuring Signing Later

Debug builds (`app-debug.apk`) use an ephemeral CI debug keystore so anyone can build and install test APKs immediately without configuring secrets. **Debug APKs cannot be uploaded to Google Play Store**, and **unsigned release APKs cannot be installed on standard Android devices or published to Google Play**.

To enable signed Release APK builds via `.github/workflows/android-release.yml`:

1. Generate an upload keystore locally (never commit `.jks` or `.keystore` files to Git):
   ```bash
   keytool -genkeypair -v -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Base64-encode the keystore without line breaks:
   ```bash
   base64 -w 0 my-upload-key.jks
   ```
3. In GitHub, open **Settings → Secrets and variables → Actions → New repository secret** and add:
   - `KEYSTORE_BASE64`: The base64 string from step 2.
   - `STORE_PASSWORD`: Your keystore password.
   - `KEY_PASSWORD`: Your key password for alias `upload`.
4. Trigger **Zentora Drop Android Release Build** manually via **Actions**, or push a Git tag starting with `v` (e.g., `v1.0.0`).

---

## Using This Project in Android Studio

1. Clone or export the repository.
2. Open the repository root folder directly in **Android Studio** (JDK 21 / Gradle 9.3.1 / AGP 9.1.1).
3. Let Gradle sync automatically using the committed Gradle Wrapper (`./gradlew`).
4. Run unit tests locally:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
5. Build a local debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output APK path: `app/build/outputs/apk/debug/app-debug.apk`.

---

## Known Hardware & Android Version Limitations

- **Emulators:** Standard Android emulators lack physical Wi-Fi Direct (`WifiP2pManager`) and Local-Only Hotspot radios. Direct TCP transfers can still be tested across loopback/forwarded ports or physical devices on the same local Wi-Fi network.
- **Android 13+ (API 33+):** Uses `NEARBY_WIFI_DEVICES` (`neverForLocation`) and `POST_NOTIFICATIONS` at runtime; no location permission is requested.
- **Android 8–12 (API 26–32):** Android OS requires `ACCESS_FINE_LOCATION` and system Location Services enabled for Wi-Fi Direct peer discovery and Local-Only Hotspot.
- **Android 7.0–7.1 (API 24–25):** Supports Wi-Fi Direct, QR pairing, and TCP transfers, while `LocalOnlyHotspot` fallback requires Android 8.0 (API 26+).
- **OEM Hotspot Restrictions:** Some manufacturers or enterprise device policies restrict `startLocalOnlyHotspot` when tethering is active or disabled by policy.

---

## License

MIT License — Copyright (c) 2026 Zentora CLC. See [LICENSE](LICENSE).
