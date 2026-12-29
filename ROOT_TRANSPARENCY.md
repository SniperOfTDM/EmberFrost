# EmberFrost Optional Root Turbo — Public Transparency & Audit Guide

EmberFrost is **100% functional without root access**. Every computational photography feature (M1 HDR, M2 Look DNA, M3 Virtual Glass & 3D Relighting, M4 Material Anti-Slop, N1–N7 Nature Mastery, A1–A4 Offline Darkroom & Local Mentor, and P1–P4 Capture Integrity & Pre-Demosaic Bayer) runs cleanly on standard unrooted Android 10–15 devices.

Because users rightfully scrutinize any application that includes optional root helpers, **every single line of root-related code in EmberFrost is isolated inside the `core-root` module**, disabled by default (`masterOptInEnabled = false`), strictly allowlisted, and documented below.

---

## 1. Hard Safety Guarantees (Never Violated)

| Safety Rule | Enforcement Mechanism |
| :--- | :--- |
| **OFF by Default** | `RootTurboSettings.masterOptInEnabled = false` and every individual sub-toggle defaults to `false`. Zero `su` commands execute unless the user explicitly enables them inside Settings → Optional Root Turbo. |
| **No Overclocking (R1)** | `DdrFrequencyGovernor` performs read-only discovery of kernel-advertised `available_frequencies` first and throws `IllegalArgumentException` if any frequency not explicitly listed by the vendor kernel is requested. |
| **Crash-Safe Automatic Restore (R1)** | Every factory DDR frequency pin spawns an independent background watchdog shell script (`ef_ddr_restore_<node>.sh`) monitoring the app PID (`kill -0 $appPid`) so original `min_freq` is restored automatically on exit **or** unexpected crash. |
| **Zero Thermal Override (R4 Removed)** | Thermal override is permanently removed from EmberFrost. `RootPathAllowlist.isThermalWriteForbidden()` explicitly blocks any path containing `thermal` or `trip_point`. Instead, `ReadOnlyTelemetryCollector` reads Android's non-root `PowerManager.currentThermalStatus` and pauses `:darkroom` safely at `THERMAL_STATUS_SEVERE`+. |
| **Zero RAM Disk / `tmpfs` (R6 Removed)** | No `mount -t tmpfs` or RAM-disk allocation exists anywhere in this repository. |
| **No Compute/ML Real-Time Starvation (R3)** | `CaptureThreadPriorityBridge` only elevates `CAMERA2_CAPTURE` and `IMU_SENSOR` threads during an active shutter burst and immediately reverts to `SCHED_OTHER` (`chrt -o -p 0`). Alignment, GLES, and ML workers are blocked in code. |
| **Capture Integrity Honesty (P1)** | On rooted or unlocked-bootloader devices, `TrustEnvironmentChecker` automatically flags P1 capture integrity records as `LOWER_TRUST` — EmberFrost never hides or spoofs root status. |

---

## 2. Complete File-by-File Audit Map

Every file that touches `su`, `resetprop`, `chrt`, or `/sys/class/devfreq` lives exclusively in `core-root/`:

1. **`core-root/src/main/java/com/sniperoftdm/emberfrost/root/RootSafetyPolicy.kt`**
   - Defines `RootTurboSettings` (all opt-in flags `false` by default).
   - Defines `RootPathAllowlist`:
     - Allowed DDR write regex: `^/sys/class/devfreq/[A-Za-z0-9._:,-]+/(min_freq|governor)$` and `^/sys/devices/platform/[A-Za-z0-9._:,/-]+/dvfsrc_req_ddr_opp$` (with `..` path traversal rejected).
     - Allowed `resetprop` keys: `vendor.camera.aux.packagelist`, `persist.vendor.camera.aux.packagelist`, `persist.vendor.camera.expose.aux`.
     - Explicit thermal write blocker (`isThermalWriteForbidden`).
   - Defines `AndroidRootShellExecutor` (`su -c` only when `isSuAvailable()` and explicitly invoked by allowlisted controllers).

2. **`core-root/src/main/java/com/sniperoftdm/emberfrost/root/RootTurboControllers.kt`**
   - **R1 `DdrFrequencyGovernor`:** Read-only scan of `/sys/class/devfreq/*` (`ddr`, `bimc`, `llcc`, `memlat`), factory-advertised frequency pin (`echo <freq> > <min_freq>`), independent crash-recovery watchdog script, and explicit restore.
   - **R2 `AuxLensWhitelistHelper`:** Reads `getprop <key>`, optionally appends `com.sniperoftdm.emberfrost` via `resetprop`, and supports one-tap restoration of the previous string.
   - **R3 `CaptureThreadPriorityBridge`:** Applies `chrt -f -p <1..20> <tid>` strictly to active Camera2 capture / IMU threads and reverts via `chrt -o -p 0 <tid>`.

3. **`core-root/src/main/java/com/sniperoftdm/emberfrost/root/ReadOnlyTelemetryCollector.kt`**
   - **100% Non-Root & Read-Only (R4 + R7):** Reads `PowerManager.currentThermalStatus`, `ActivityManager.MemoryInfo`, `BatteryManager.BATTERY_PROPERTY_CURRENT_NOW`, and read-only `/sys/class/thermal`, `/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq`, and `devfreq/cur_freq`.
   - Any node restricted by Android SELinux returns `null` and is cleanly hidden in the UI without requesting root.

4. **`core-root/src/test/java/com/sniperoftdm/emberfrost/root/RootModuleUnitTest.kt`**
   - Automated JVM verification proving: opt-in OFF executes zero root commands, non-factory DDR frequencies throw immediately, thermal paths are blocked, compute/ML thread elevation is refused, and unavailable telemetry sensors stay hidden.

---

## 3. Verifying Zero Root Activity on Unrooted Devices

You can verify yourself at any time by grepping the repository:
```bash
git grep -n "execAllowlistedRoot\|\"su\""
```
Every single reference resides strictly inside `core-root/src/main/java/com/sniperoftdm/emberfrost/root/`.
