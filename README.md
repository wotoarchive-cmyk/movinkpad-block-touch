# Touch Lock — Wacom MovinkPad 11 (Pen Only Mode)

Minimalist Android app + lightweight native ARM64 daemon (**no root required**) to temporarily block **only the capacitive finger touchscreen** on the **Wacom MovinkPad 11** (Android 16) while keeping the **Wacom EMR Stylus** 100% active — built for using the tablet as a **lightbox** to trace drawings without accidental hand, palm, or paper touches.

| Finger Touch Active | Pen Only Mode (Fingers Locked) |
| :---: | :---: |
| ![Finger Touch Active](docs/preview_unlocked.png) | ![Pen Only Mode](docs/preview_locked.png) |

---

## Features

- **True Hardware Isolation (Zero Root):** On the MovinkPad 11, the capacitive touch panel (`NVTCapacitiveTouchScreen`) and the Wacom EMR digitizer (`hid-over-i2c 0531:0405 Stylus`) are separate `/dev/input/event*` devices. The `touchlockd` daemon acquires an exclusive `EVIOCGRAB` only on the capacitive finger panel, leaving the Wacom pen completely unaffected across the entire OS.
- **Minimal Floating Corner Button:** Always-on-top draggable toggle button inspired by understated Eastern minimalism (warm sumi charcoal, washi ivory, vermilion active state):
  - **Compact Button mode** — pure `42dp` circular button in the corner
  - **Discreet Opacity** — gently dims while tracing on paper and brightens on interaction
  - **Lightbox Mode** — automatically keeps the display awake (`FLAG_KEEP_SCREEN_ON`) while locked
- **Works Unplugged:** Once started via ADB, the native daemon persists in memory after unplugging USB (until the tablet is rebooted).
- **Multi-Layer Emergency Failsafes:**
  1. **Wacom Pen:** always remains active — simply tap the floating button with the pen to unlock.
  2. **Hardware Combo #1 (app-independent):** press **Volume Up + Volume Down simultaneously** — handled directly inside `touchlockd` in C, works even if the Android app crashes or freezes.
  3. **Hardware Combo #2 (app-independent):** press the **Power button 3 times rapidly** (within 1.5s) to force-unlock.
  4. **Kernel Guarantee:** `EVIOCGRAB` is bound to the daemon's file descriptor. If `touchlockd` crashes, is killed, or the tablet reboots, the Linux kernel immediately releases the touchscreen — it is physically impossible to permanently break touch input.
  5. **PC Emergency Script:** run `emergency_unlock.bat` over USB.

---

## Architecture

```text
┌────────────────────────────────────┐         TCP 127.0.0.1:27411         ┌──────────────────────────────────┐
│  Touch Lock (Android APK)          │ ──────────────────────────────────► │  touchlockd (C / ARM64, shell)   │
│  • MainActivity                    │ ◄────────────────────────────────── │  • Auto-detects NVTCapacitive... │
│  • OverlayService (floating pill)  │     STATUS / LOCK / UNLOCK / TOGGLE │  • EVIOCGRAB on fingers only     │
│  • DaemonClient                    │                                     │  • Vol+ & Vol- / 3x Power unlock │
└────────────────────────────────────┘                                     └──────────────────────────────────┘
```

---

## Build & Install (Windows)

### Requirements
- **USB Debugging** enabled on the Wacom MovinkPad 11 (*Settings → Developer options → USB debugging*)
- **Android SDK** (`platform-tools`, `build-tools`, `platforms/android-35` or `36`, `ndk`)
- **JDK 11+** (defaults to Android Studio's bundled JBR)

### One-Command Build & Install

Connect the tablet over USB and run:

```powershell
powershell -ExecutionPolicy Bypass -File .\build_and_install.ps1
```

This compiles `daemon/touchlockd.c` for ARM64, builds and signs the APK, installs both on the tablet, grants overlay permission, starts `touchlockd`, and launches the floating button.

---

## Daily Usage

- **Unplug USB:** the daemon and floating button continue working untethered.
- **Drag** the floating button to any corner of the screen (position is remembered).
- **Long-press** the floating button to reopen settings.
- **After a tablet reboot:** reconnect USB briefly and double-click **`start_service.bat`**.

---

## License

MIT License — see [LICENSE](LICENSE).
