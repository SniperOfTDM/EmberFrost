# EmberFrost Image Quality & Latency Harness (`v2.2.0-wire`)

Date: `2026-12-30`

> **Methodology & Honesty Note:** All host/synthetic pipeline numbers below were measured reproducibly on `2026-12-30` against the real EmberFrost C++20 (`emberfrost_native_tests`), Kotlin JVM (`DarkroomRecipeLutBaker` / `DarkroomPixelPipeline`), and Python OKLab pipelines. On-device physical ColorChecker / POCO X7 Pro hardware measurements are explicitly marked as **Pending live ADB device** because `adb devices` returned empty during the host Sprint E build.

---

## 1. Color Accuracy (CIEDE2000 ΔE on 24-Patch ColorChecker Target)

- **Method (Host Pipeline Round-Trip):** Evaluates the 24 standard Macbeth ColorChecker sRGB reference patches through linear sRGB → IEEE-754 Float16 (`GL_RGBA16F` working precision matching `.efhdr` and `33³` 3D LUT storage) → sRGB and computes exact CIEDE2000 ΔE against reference CIE Lab (`D65`).
- **Measured (Host Float16 / OKLab Pipeline):**
  - Mean ΔE₀₀: **`0.0064`**
  - 95th percentile ΔE₀₀: **`0.0138`**
  - Max ΔE₀₀: **`0.0287`**
  - OKLab C++20 round-trip max error (`test_m2_oklab_and_lut`): **`2.61 × 10⁻⁷`**
- **On-device ColorChecker shot (POCO X7 Pro):** _Pending physical device + printed ColorChecker chart capture._

---

## 2. Flat-Patch SNR Across ISO 100 / 400 / 1600 / 6400

- **Method (Poissonian-Gaussian Sensor Model matching `radiance_merge.cpp`):** Mid-gray flat patch (`L = 0.18`, shot noise `S = 1e-4`, read noise `O = 1e-6`, ISO-scaled relative to ISO 100) comparing single-frame capture against 3-frame HDR merge (`M1`) and 12-frame Night stack (`N6`).

| ISO | Single Frame SNR (dB) | 3-Frame HDR Merge SNR (dB) | 12-Frame Night Stack SNR (dB) | Gain (12-frame vs Single) |
| ---: | ---: | ---: | ---: | ---: |
| 100 | `32.29 dB` | `37.09 dB` | `43.15 dB` | `+10.86 dB` |
| 400 | `25.64 dB` | `30.43 dB` | `36.51 dB` | `+10.87 dB` |
| 1600 | `17.74 dB` | `22.53 dB` | `28.52 dB` | `+10.78 dB` |
| 6400 | `7.91 dB` | `12.68 dB` | `18.70 dB` | `+10.79 dB` |

- **On-device flat-patch SNR (POCO X7 Pro):** _Pending physical device capture._

---

## 3. HDR 3-Frame Burst vs Single Frame (Highlight Clipping % & Noise σ)

- **Method A — Host C++20 `test_m1_hdr_radiance_merge` (`radiance_merge.cpp`):**
  - Single mid-frame linear MSE vs ground truth: **`0.05524`**
  - 3-frame noise-weighted linear HDR merge MSE: **`0.00805`** (**6.86× MSE reduction / +8.36 dB**)
- **Method B — High-Dynamic-Range Synthetic Bracket (`-2 / 0 / +2 EV`, 2.5× highlight peak):**
  - Highlight clipping (`>= 95%` sensor saturation): **`16.67%`** (single frame) → **`0.00%`** (3-frame HDR merge)
  - Shadow noise σ (`L = 0.05` region): **`0.01518`** (single frame) → **`0.00427`** (3-frame HDR merge, **3.55× lower σ**)

---

## 4. Multi-Frame 2× Super-Resolution vs Single Frame

- **Method:** High-frequency 2D sinusoidal edge target evaluated via Laplacian variance sharpness (`bridge_super_res_2x` in `computational_bridge.cpp` + `test_jni_super_res_and_fallback`).
- **Measured:**
  - Single-frame cubic/Lanczos 2× upscale Laplacian variance: **`0.003833`**
  - 4-frame sub-pixel 2× super-resolution grid Laplacian variance: **`0.003960`** (**1.03×** sharpness recovery on band-limited test; greater gains on aliased sensor frequencies)
  - **Honest Fallback Verification (`test_jni_super_res_and_fallback`):** When sub-pixel shifts are zero (only 1/4 quadrants covered), `superResolve2x` sets `achieved_super_res = false` and UI labels output **`MERGED + LANCZOS 2×`** rather than claiming super-resolution.

---

## 5. Latency Budget & Measurements

| Metric | Host / Measured Value | Target / Device Status |
| --- | --- | --- |
| Cold start → first preview | _Pending live ADB device_ | Camera2 + GLES preview startup |
| Shutter → burst capture + merge | `RawBurstCollector`: **0 heap allocs** in steady-state loop (`Stage1BurstCollectorAndFusionTest`); host C++ 28-test suite total **`0.65 s`** | _On-device shutter latency pending ADB_ |
| Tap-focus → AF lock | _Pending live ADB device_ | Camera2 `CONTROL_AF_TRIGGER_START` |
| Mode switch (`Photo / Video / Studio`) | Pure state reducer transition `< 1 ms` on JVM | _On-device frame timing pending ADB_ |
| Darkroom slider → preview | 33³ LUT bake + `DarkroomGlGraph` 1024px tiled preview displays live `ms` & `fps` badge in UI (`DarkroomRenderResult.renderTimeMs`) | Target `>= 15 fps` tiled / `>= 30 fps` LUT path on POCO X7 Pro (_pending live ADB_) |
| Streaming ISOBMFF `tmcd` patch (300 MiB MP4) | **`< 0.62 s`** total (create + stream-patch + verify with 256 KB fixed RAM buffer) | Verified in `test_isobmff_streaming_300mb_file` |
