# EmberFrost QA & Build Verification Evidence (`v2.2.0-wire`)

Date: `2026-12-30`
Version: `2.2.0-wire` (`versionCode = 27`)

---

## 1. Automated Host & JVM Verification Transcript

### 1.1 C++20 Host Tests (`core-native`)
- **Command:**
  ```powershell
  cmake --build core-native/build-host
  ctest --test-dir core-native/build-host --output-on-failure -V
  ```
- **Result:** **28 / 28 PASSED** (`0.65 s`, 0 failures)
  - 19 original computational/video/audio tests + 8 new Sprint E Stage 1 JNI bridge tests (`test_jni_radiance_merge`, `test_jni_tile_align`, `test_jni_rolling_shutter_strips`, `test_jni_focus_stack`, `test_jni_virtual_nd`, `test_jni_bayer_kernel_merge`, `test_jni_guided_filter`, `test_jni_super_res_and_fallback`) + 1 Stage 3 streaming 300 MiB ISOBMFF `tmcd` patcher test (`test_isobmff_streaming_300mb_file`).

### 1.2 PC Python LUT Solver Tests (`tools-pc`)
- **Command:**
  ```powershell
  tools-pc\.venv\Scripts\pytest.exe tools-pc/tests -v
  ```
- **Result:** **4 / 4 PASSED** (`1.06 s`, 0 failures).

### 1.3 Gradle JVM Unit Tests (All 9 Modules)
- **Command:**
  ```powershell
  .\gradlew.bat testDebugUnitTest :core-field:test :app:assembleRelease --console=plain
  ```
- **Result:** **68 test suites / 165 tests PASSED**, `0 failures`, `0 errors`, `0 skipped` (zero existing tests edited or deleted).

---

## 2. Binary, ELF, and Static Audio Callback Audits

### 2.1 R8 Release APK Artifact
- **Path:** `app/build/outputs/apk/release/app-release.apk`
- **Size:** `38,698,394` bytes (`36.91 MiB`)
- **SHA-256:** `E2A273D59EA1187794686E1605D6656DCA4604F62413D8A8E1438AEF6321F2A0`
- **Packaged ABI:** `arm64-v8a` (8 `.so` libraries)
- **Signing status:** Local debug-fallback (logged loudly by Gradle because `EMBERFROST_KEYSTORE_PATH` is not configured in this local environment; CI fails loudly when unset).

### 2.2 ELF Security & Android 15 16 KB Page-Size Audit (`lib/arm64-v8a/libemberfrost_native.so`)
- **`PT_LOAD` segment alignments:** `['0x4000', '0x4000']` → **16 KB aligned: PASS**
- **`BIND_NOW` (`-Wl,-z,relro -Wl,-z,now`):** **`True` → PASS**

### 2.3 Static Audio Callback Trig & Allocation Audit
- **Command:**
  ```powershell
  Select-String -Path core-native\src\main\cpp\video\audio_dsp.cpp,core-video\src\main\java\com\sniperoftdm\emberfrost\video\ProAudioCaptureEngine.kt -Pattern '\b(sin|cos|tan|sinh|cosh|tanh|asin|acos|atan|atan2)\s*\('
  ```
- **Result:** **`0` matches → PASS** (`audio_dsp.cpp` uses a rational Padé soft-knee saturator with zero trig calls; `ProAudioCaptureEngine` passes its reused `pcmBuf` directly into `onPcmBlockCaptured` with zero per-block heap allocation).

---

## 3. On-Device ADB Verification Status (POCO X7 Pro `2412DPC0AG`)

- **Command executed (`2026-12-30`):**
  ```powershell
  adb devices
  ```
- **Observed raw output:**
  ```text
  List of devices attached
  ```
- **Status:** **Pending physical device connection.** No POCO X7 Pro (`GYQOOJR48DZHU8JF`) or other Android device was attached via ADB during this host build session.
- **Pending manual on-device checklist (to be executed by project owner upon connecting POCO X7 Pro):**
  1. `adb install -r app/build/outputs/apk/release/app-release.apk`
  2. Verify live `CapabilityAuditReport` in Settings → Diagnostics (standard, high-speed, `EncoderProfiles`, opt-in MTK vendor probe) and confirm honest `4K30` or `4K60` ceiling.
  3. Capture 3-frame M1 HDR burst and verify `"MERGED 3/3 HDR"` chip, `linear_hdr.efhdr` creation, and visual noise/highlight improvement vs single frame.
  4. Edit in Darkroom Studio: confirm GLES 3.2 preview fps badge (`>= 15 fps`), bake export with `"RENDERED"` badge, verify Vault Before/After curtain diff and P1 APP11 signature.
  5. Record 30 s 4K30 Cinema Video with audio + 3 s Pause/Resume + 1080p Proxy, confirm audio track playback, continuous timecode, and Vault `VideoView` playback.
