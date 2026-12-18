# Touch Lock — Wacom MovinkPad 11 (Lightbox & Pen-Only Mode)

Minimalist Android app (**no root, no PC required**) to lock finger, palm, and paper touches on the **Wacom MovinkPad 11** while tracing drawings as a **lightbox**, with instant **Wacom Pen unlock** — plus an optional native ARM64 daemon (`touchlockd`) for full hardware-level pen-only drawing across all apps.

| Finger Touch Active | Pen Only Mode (Fingers Locked) |
| :---: | :---: |
| ![Finger Touch Active](docs/preview_unlocked.png) | ![Pen Only Mode](docs/preview_locked.png) |

---

## Two Seamless Modes

### 1. Standalone Lightbox Mode (Default — No PC, No USB, Survives Reboots)
Works **100% on-device**, completely unplugged, forever:
- Tap the floating corner button (**`TOUCH`**) over your reference image → turns vermilion (**`PEN ONLY`**).
- An invisible full-screen shield absorbs **100% of finger, palm, sleeve, and paper touches** so your reference image never zooms, pans, or closes while tracing.
- **Wacom Pen unlock:** the floating button checks `MotionEvent.TOOL_TYPE_STYLUS` — finger/paper brushes on the button are ignored, while a single tap with your **Wacom Pen** unlocks immediately.
- **No-pen emergency unlock:** hold the corner button with a finger for **3 seconds**, or tap **Unlock** in the notification shade.
- **Lightbox Mode:** automatically keeps the display awake (`FLAG_KEEP_SCREEN_ON`) while locked.

### 2. Optional Hardware Mode (Via `touchlockd` — Pen Works Inside All Apps)
If you also want to **draw with the Wacom Pen directly inside apps** (Clip Studio Paint, Notes, etc.) while completely disabling finger touch:
- On the MovinkPad 11, the capacitive panel (`NVTCapacitiveTouchScreen`) and Wacom EMR digitizer (`hid-over-i2c 0531:0405 Stylus`) are separate `/dev/input/event*` devices.
- Running `start_service.bat` once from a PC launches `touchlockd`, which acquires an exclusive `EVIOCGRAB` **only** on the capacitive finger panel while leaving the Wacom pen untouched system-wide.
- The app detects `touchlockd` automatically and switches to **Hardware Mode**. If Android ever restarts `adbd` (e.g. on USB unplug or reboot), the app seamlessly falls back to **Standalone Lightbox Mode** with zero downtime.

---

## Emergency Failsafes

- **Standalone Mode:**
  - Tap the corner button with your **Wacom Pen** (instant unlock).
  - Hold the corner button with a finger for **3 seconds** (no-pen failsafe).
  - Swipe down the notification shade and tap **Unlock**.
- **Hardware Mode (`touchlockd`):**
  - **Volume Up + Volume Down simultaneously** — instant C-level hardware unlock (works even if the app crashes).
  - **3× rapid Power button presses** (within 1.5s) — secondary C-level hardware unlock.
  - **Kernel guarantee:** `EVIOCGRAB` is released automatically by Linux if `touchlockd` exits or the tablet reboots.
  - **PC emergency script:** `emergency_unlock.bat`.

---

## Build & Install (Windows)

### Requirements
- **USB Debugging** enabled on the Wacom MovinkPad 11 (*Settings → Developer options → USB debugging*)
- **Android SDK** (`platform-tools`, `build-tools`, `platforms/android-35` or `36`, `ndk`)
- **JDK 11+** (defaults to Android Studio's bundled JBR)

Connect the tablet once via USB and run:

```powershell
powershell -ExecutionPolicy Bypass -File .\build_and_install.ps1
```

After installation, **you can unplug USB and use Touch Lock completely standalone** — even after rebooting the tablet.

---

## License

MIT License — see [LICENSE](LICENSE).
