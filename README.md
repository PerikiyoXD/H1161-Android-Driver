
# H1161 Android Driver

An open-source, Android-native USB HID driver for the **Huion Inspiroy H1161** graphics tablet (`VID 0x256C`, `PID 0x0064`, firmware `HUION_T191`), built in pure Kotlin with **no root required** and **no PC required**.

By switching the H1161 out of its restricted Android phone mode into full-surface PC/raw HID mode and injecting native kernel input via **Shizuku + `/dev/uhid`**, this driver unlocks the entire drawing surface, full pressure sensitivity, tilt, hover cursor, programmable K1–K10 express keys, programmable pen side buttons (B1/B2), and the touch strip directly inside Android drawing apps such as **Clip Studio Paint**, **Krita**, **ibisPaint**, and **Samsung Notes**.


https://github.com/user-attachments/assets/c2b82e2e-a630-4a08-9a5f-3699a5a7ec63

---

## Features

- **Full-Surface PC Mode (`55880 × 34925`, 5080 LPI):** Disables the H1161's narrow Android phone-mode crop via Huion's `0xC8` descriptor initialization.
- **Native Kernel Stylus via `/dev/uhid` (Zero NDK/JNI, Zero Root):**
  - 8,192 pressure levels (`0..8191`)
  - ±60° X/Y tilt
  - Native Android stylus hover cursor
  - Clean pen out-of-range detection (`08 00`)
- **Three Pointer Mapping Modes & Rotation:**
  - **Absolute:** Maps the full tablet surface directly to the screen.
  - **Proportional:** Preserves aspect ratio so circles never stretch.
  - **Relative:** Trackpad-style movement with configurable sensitivity (`25%–300%`).
  - **Orientation / Handedness (`0° / 90° / 180° / 270°`):** Supports standard right-handed (`0°`), left-handed (`180°`, K1–K10 on the right), and portrait (`90°` / `270°`) drawing with rotated tilt axes.
- **Programmable Controls & Live Persistence:**
  - **K1–K10 Express Keys:** Map each physical key to drawing/productivity keyboard shortcuts (`Ctrl+Z`, `Ctrl+Shift+Z`, `B`, `E`, `[`, `]`, `Space`, `Ctrl+=`, `Ctrl+-`, `Alt`, etc.).
  - **Pen Side Buttons (B1 & B2):** Map to keyboard shortcuts (defaults: `Alt` Eyedropper & `Space` Pan for immediate Clip Studio Paint compatibility) or native `BTN_STYLUS` / `BTN_STYLUS2`.
  - **Touch Strip:** Vertical scroll, inverted scroll, brush size (`[` / `]`), zoom (`Ctrl+=` / `Ctrl+-`), or disabled.
  - **JSON Export & Auto-Save:** Profiles save automatically and apply live without restarting the driver.
- **Built-in Diagnostics & Guided Capture Wizard:**
  - USB & HID descriptor inspector, live hexadecimal packet monitor, 2D coordinate bounds visualizer, and a 5-step Guided Capture Wizard that exports pullable `.log` files for protocol debugging.
- **Resilient Long-Session Handling:**
  - Dedicated `/dev/uhid` kernel event-drain thread (`RandomAccessFile("rw")`) and bounded Shizuku auto-rebind without dropping the USB handle.

---

## Requirements

- **Tablet Hardware:** Huion Inspiroy H1161 (`0x256C:0x0064`) + USB OTG adapter/cable.
- **Android Device:** Android 7.0+ (API 24+) with USB Host support. Verified on **Samsung Galaxy Tab A8 (SM-X200), Android 14 (API 34)** (non-rooted, stock One UI).
- **[Shizuku](https://github.com/RikkaApps/Shizuku):** Used to access `/dev/uhid` under Android's `shell` (`uid=2000`, group `3011 uhid`) without rooting or unlocking the bootloader.

---

## Quick Start

1. **Install & Start Shizuku:**
   - Install [Shizuku](https://github.com/RikkaApps/Shizuku/releases) on your Android device.
   - Start Shizuku using **Wireless Debugging** (on Android 11+, directly on the device—no PC needed) or via ADB.
2. **Install H1161 Driver:**
   - Download the latest APK from [GitHub Releases](../../releases) and install it.
3. **Disable Battery Sleep (Recommended on Samsung / One UI):**
   - Set **Battery → Unrestricted** for both **Shizuku** and **H1161 Driver** so the OS does not suspend the foreground USB service during long drawing sessions.
4. **Connect & Run:**
   - Open **H1161 Driver** and tap **Grant Shizuku**.
   - Plug in your **Huion H1161** via OTG and tap **Grant USB Permission**.
   - Tap **Configure Keys, Pen & Mapping** to customize K1–K10, B1/B2, Touch Strip, and Pointer Mode.
   - Tap **Start H1161 Driver (/dev/uhid)** and open your drawing app!

---

## Architecture

```
Huion H1161 (USB OTG, EP 0x81)
   │
   ▼
usb/         DeviceDiscovery · UsbTransport · HuionInitializer (0xC8/0xC9/0xCA/0x64)
   │
   ▼
protocol/    ReportDecoder (12-byte Report ID 0x08 → PenReport / AuxiliaryReport)
   │
   ▼
input/       CoordinateMapper (Abs/Prop/Rel) · KeyMapper (K1–K10, B1/B2) · ScrollEngine
   │
   ▼
service/     TabletService (Android Foreground Service, connectedDevice)
   │
   ▼  (Binder IPC via Shizuku UserService, uid=2000 / group uhid)
backend/     ShizukuUhidBackend → UhidUserService → UhidProtocol (/dev/uhid)
   │
   ▼
Linux Kernel HID (Virtual Stylus + Mouse Wheel + Keyboard) → Android Apps
```

### Verified H1161 Wire Protocol (`HUION_T191_211207`)

All live reports arrive on **Interface 0 (`EP 0x81`)**, 12 bytes, Report ID `0x08`:

| Event | Bytes | Notes |
|-------|-------|-------|
| **Pen In-Range** | `08 [80..87] Xlo Xhi Ylo Yhi Plo Phi _ _ Tx Ty` | `0x80` hover, `0x81` tip, `0x82` B1, `0x84` B2; 16-bit LE X (`0..55880`), Y (`0..34925`), Pressure (`0..8191`), signed Tilt (`-60..+60`) |
| **Pen Out-of-Range** | `08 00 ...` | Emitted cleanly on pen lift |
| **Keys K1–K10** | `08 E0 01 01 Mlo Mhi ...` | 10-bit LE mask (`K1=0x0001` .. `K10=0x0200`), `0x0000` on release |
| **Touch Strip** | `08 F0 01 01 00 Pos ...` | `Pos` sweeps `1..7` (top-to-bottom), `0x00` on finger lift |

---

## Building From Source

### Prerequisites
- JDK 21 (or JDK 17+)
- Android SDK (`compileSdk 35`, `minSdk 24`)

### Commands
```bash
# Run all unit tests (protocol replay, descriptor parser, uhid struct encoder, profile serialization)
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build release APK
./gradlew assembleRelease
```

---

## CI/CD & Automated Releases

GitHub Actions is configured in [.github/workflows/android-ci-release.yml](.github/workflows/android-ci-release.yml):

- **Every push / PR to `main`:** Runs unit tests (`testDebugUnitTest`), builds Debug & Release APKs, and uploads build artifacts + `SHA256SUMS.txt`.
- **Every version tag (`v*`, e.g. `git tag v0.1.0 && git push origin v0.1.0`):** Automatically publishes a **GitHub Release** with generated release notes, APKs, and SHA-256 checksums.

### Optional Release Signing Secrets
To publish signed release APKs automatically from CI, add these four repository secrets under **Settings → Secrets and variables → Actions**:
- `SIGNING_KEYSTORE_BASE64` — Base64-encoded `.jks` keystore (`base64 -w0 release.jks`)
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

If those secrets are not configured, CI still succeeds and attaches both the installable debug APK and the unsigned release APK.

---

## Problems Solved & FAQ

### Why is my Huion H1161 drawing area cropped to a narrow strip on Android?
By default, when connected to Android over USB OTG, Huion tablets boot into a restricted **phone mode** that maps only a narrow vertical slice of the tablet surface and disables K1–K10 and the touch strip. This driver sends Huion's `0xC8` descriptor initialization to switch the tablet into **full-surface PC/raw mode** (`55880 × 34925`), then translates raw HID packets into native Android stylus/wheel/keyboard input via `/dev/uhid`.

### Does this require root or unlocking the bootloader?
**No.** It runs on stock, non-rooted Android (Knox untouched) using [Shizuku](https://github.com/RikkaApps/Shizuku) started via Android's built-in **Wireless Debugging** (`uid=2000 shell`, which has `uhid` group access to `/dev/uhid`).

### Pen side buttons (B1/B2) don't do anything in Clip Studio Paint?
Open **Configure Keys, Pen & Mapping** and map **Pen B1** and **Pen B2** to keyboard shortcuts (defaults: `Alt` Eyedropper and `Space` Pan) rather than raw `BTN_STYLUS`, which works immediately in Clip Studio Paint, Krita, and other Android drawing apps.

### Driver stops working after a few minutes on Samsung One UI?
Disable background sleep for both apps: **Settings → Apps → Shizuku / H1161 Driver → Battery → Unrestricted**. The driver also includes a `/dev/uhid` kernel event-drain thread and automatic bounded Shizuku rebind to recover from transient disconnects.

### Will this work with other Huion Inspiroy tablets (H640P, H950P, H1060P, H610 Pro V2)?
Because hardware dimensions (`maxX`, `maxY`, `maxPressure`) are read dynamically from the `0xC8` descriptor, sibling `VID 0x256C` Huion tablets may work out of the box. If yours needs a tweak, run **Launch Capture Wizard (.log)** and open a [New Tablet Support issue](../../issues/new?template=new-tablet-support.yml) with `h1161_capture_latest.log`.

---

## Tested Hardware

| Drawing Tablet | Firmware / USB ID | Android Device | OS | Status |
|---|---|---|---|---|
| **Huion Inspiroy H1161** | `HUION_T191_211207` (`256C:0064`) | Samsung Galaxy Tab A8 (`SM-X200`) | Android 14 (non-rooted) | Verified (full surface, 8192 pressure, tilt, K1–K10, B1/B2, touch strip in Clip Studio Paint) |

---

## License

MIT License — see [LICENSE](LICENSE) for details.
