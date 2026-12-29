# LIGHT Debloat (Android)

A safe native Android debloater and app manager with UAD-ng risk intelligence, built on the LIGHT Multitool shell (Command Center, field tools, privacy vault, and Shizuku/Root workbench) with Kotlin and Jetpack Compose (Material 3). The package ID stays `com.lightkrusher.vanguard` so existing Multitool installs update in place.

## Features & Functions
- **Debloater & App Manager**: Lists installed, disabled, and uninstalled apps with real launcher icons, search, and risk labels from the community Universal Android Debloater (UAD) list (fetched online and cached, with a built-in fallback). Supports safe `pm uninstall --user 0`, `pm disable-user`, re-enable, restore, and force-stop, with protected critical-package blocking (SystemUI, Settings, launcher, active keyboard, Play Services, Shizuku/AxManager bridge, and this app), dependency warnings, one-tap Safe/Aggressive presets, JSON preset export/import, batch progress, action history, restore-all, and a post-action health check. OEM-blocked uninstalls automatically offer the disable fallback.
- **Command Center**: Live device/SoC status bar, instant tool search, privilege bridge pill (`Standard` / `Shizuku` / `Root`), quick chips, preset runners with Dry-Run preview, and editable pinned favorites.
- **Daily & Field**: Optic Studio (Torch with variable intensity, 1–20 Hz Strobe, SOS/Morse, full-screen Screen Softbox), Precision Sensors (Lux meter with waveform, 2D Bubble Level, Compass with bearing lock, dB meter, stopwatch), Field Utilities (screen ruler, tone generator, unit converter), and Offline Privacy Vault (EXIF scrubber, CleanLink & QR, TOTP 2FA, AES-256-GCM).
- **System Lab**: Live battery and thermal telemetry, RAM/storage bars, display refresh and HDR info, sensor inventory, diagnostic report export, CPU cluster clocks, TCP ping lab, permission auditor, OLED uniformity tester, and the Shizuku/Root Workbench (animation tuner, cache trim, logcat/dumpsys, CPU governor, power actions).
- **Security Center**: Three theme modes (`OLED Black`, `Obsidian`, `Light`), biometric/PIN lock, Demo Privacy Mask, `FLAG_SECURE` screenshot guard, and APK + signing certificate SHA-256 verification.
- **Localization**: Full UI translations for English, Indonesian, Vietnamese, Filipino/Tagalog, Simplified Chinese, Traditional Chinese, Brazilian Portuguese, Japanese, and Malay.
- **Official Links**: Telegram community — https://t.me/lightkrushercommunity · Website — https://www.magiskmodule.com/author/lightkrusher · GitHub — https://github.com/LIGHTKRUSHER

## Supported Devices
- General compatibility targeting entry-level smartphones (2020-era hardware and newer, e.g. Android 8+ with low-to-mid RAM).
- Privileged actions (Debloater, Workbench, power actions) require an active Shizuku service or root access; standard read-only tools work without it.

## Limitations / Known Issues
- Shizuku must be re-activated after every reboot before privileged features can run (root users are unaffected).
- Non-root Shell permissions are limited: some OEM-protected packages refuse `pm uninstall`, so the app offers disabling instead, and a few packages may require manual re-enabling from system settings.
- The UAD risk list is fetched from GitHub and cached for 24 hours; offline first-run uses a small bundled fallback subset, and descriptions/ratings come from the community UAD project.
- Restoring an app uses `cmd package install-existing` for user 0; system updates or a factory reset may restore disabled system packages.
- UI translations for non-English/Indonesian locales are generated automatically and may be refined over time.
