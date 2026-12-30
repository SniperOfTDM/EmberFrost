# EmberFrost

**EmberFrost** (`com.sniperoftdm.emberfrost`) is a 100% offline Android computational photography camera, smart local photo vault, and non-destructive linear-light darkroom engine built from scratch with Kotlin, Jetpack Compose, C++20 + ARM NEON, and OpenGL ES 3.2.

## Core Principles
- **100% Offline:** Zero `INTERNET` permission, zero cloud processing, zero telemetry, zero generative pixel fill.
- **Physically Grounded Imaging:** Noise-weighted linear RAW16 radiance merge (Poisson-Gaussian inverse-variance weighting, never Mertens fusion), Stage 3 AgX highlight roll-off, pre-demosaic multi-frame Bayer anisotropic kernel regression, CIE D-series / Planckian color calibration, lateral CA alignment, and exact Bjorn Ottosson OKLab transforms.
- **No Root Required for Core:** Every photography, vault, darkroom, astro, and offline ML feature runs on standard unrooted Android 10–15 devices. Optional root diagnostics are strictly OFF by default, allowlisted, reversible, and publicly audited in [ROOT_TRANSPARENCY.md](ROOT_TRANSPARENCY.md).

## Feature Highlights

### 1. Progressive-Disclosure Viewfinder (Simple · Studio · Cinema)
- **Simple Mode (Default First Launch):** Clean consumer viewfinder with 3 top controls (`AUTO` / `MANUAL`, `Lens`, `Settings`), 3 thumb-zone pills (`EV`, `Focus: Auto`, `WB Auto` — or a single `HEVC · 4K · 30fps · SDR` summary chip in Video), hardware-only lens strip, subtle roll-gated horizon tick (`|roll| > 2°`), 3 mode families (`Photo · Video · Studio`) with sub-mode sheets, and `Gallery | Shutter | Flip`. Every interactive target meets ≥48dp accessibility sizing and ≥4.5:1 WCAG contrast.
- **Studio Mode (Tap-to-Adjust + Dynamic Chips):** Tappable live telemetry strip (`ISO · Shutter · EV · WB · Focus` + `LOCK`) opening focused adjustment sheets, dynamic active-override chips (`ISO 800 ✕`, `WB 5600K ✕`) with one-tap `Reset all`, swipe-down HUD collapse (1st swipe hides HUD, 2nd swipe returns to Simple Mode; swipe up expands), collapsible 3-tab HUD bottom drawer (`Monitor`, `Format`, `Diagnostics`), and 4 grouped video summary chips (`Format`, `Color`, `Stab`, `Anamorphic`) with zero horizontal overflow clipping.
- **Cinema Video Mode (Active Recording + Honest Capability Clamp):** Intersects `CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP` (`MediaRecorder` sizes & min frame durations) with `MediaCodecList` so unsupported modes (e.g. `8K120` on 4K60 sensors like POCO X7 Pro) are never shown. During active recording, shows top-left REC tally + SMPTE `HH:MM:SS:FF` timecode, compact stereo VU/PPM meters, Pause/Resume & `+Marker`, and low-storage countdown (`< 20%`).
- **Max-Quality RAW16 Multi-Lens Pipeline:** Per-frame Lens Shading Correction map (`STATISTICS_LENS_SHADING_MAP_MODE_ON`), dynamic black levels, rolling-shutter skew extraction, mechanical OIS ON, digital EIS OFF, high-quality hot-pixel suppression, and NR/Edge OFF on RAW capture.
- **All Six Computational Photo Modes + Cinema Video Preserved:** `Auto / HDR (M1)`, `Night (N6 Gyro-Gated + Zero-Hunt Infinity Lock)`, `Focus Stack (N2 < 400 ms)`, `Virtual ND (N3)`, `Virtual GND (N1)`, `Pro Bayer (P4)`, and offline Cinema Video — all reachable via the 3 mode family sheets and Studio Mode. Hardware telemetry (`RAW/CPU/mA/free RAM`) lives cleanly in **Settings → Diagnostics** and the Studio drawer Diagnostics tab.

### 2. Offline Gallery Companion & Smart OKLab Photo Vault
- **First-Launch & Background Offline Indexing:** Scans both EmberFrost A4 `ScenePacket` bundles and Android `MediaStore` photos locally without network access.
- **Perceptual OKLab Color Search & Auto-Bookmarks:** Computes exact OKLab hue dominance so typing `"Blue"` ranks your bluest photos first, alongside automatic bookmarks (`Golden Hour`, `Blue Hour`, `Night`, `Selfie`, `Portrait`, `Landscape`, `Screenshot`, `Meme / Doc`, `RAW / HDR`, `Verified P1`).
- **Before/After Curtain & P1 Cryptographic Verifier:** Fullscreen pinch-to-zoom viewer with draggable Before/After split curtain, OKLab dominant color swatches, and hardware-backed ECDSA P-256 + C2PA JUMBF APP11 verification.

### 3. Hybrid Darkroom Studio & Linear-to-AgX Node Graph
- **Dual Editing Views:** Switch seamlessly between the thumb-friendly **6-Tab Tool Dock + Before/After Split Curtain** and the **Visual Linear-to-AgX GLES 3.2 Node-Graph View** inspecting active/bypassed passes, `GL_RGBA16F` vs `sRGB8` precision, and `256×256` sub-tile counts.
- **Complete Non-Destructive Toolset:** N5 AgX Exposure/Contrast, N1 Semantic Virtual GND, N7 Straighten & Crop, M2 33³ OKLab LUTs + Single-Photo Look DNA Reference Extractor, M3 all 5 Optical Lens DNA profiles + Dual-Kawase Halation + interactive 3D Key/Rim Relighting drag pad, M4 Material Anti-Slop (skin pore preservation, clamped micro-contrast, luminance-zoned film grain), N4 Depth-Scaled Dehaze & honestly labeled Software Specular Glare Suppression (never CPL), and A1 Local Gemma 4 E2B Mentor (`ThinkingConfig(enableThinking = false)`).
- **Hybrid Export & System Gallery Publishing:** Export **JPEG + embedded C2PA APP11**, **16-bit RAW DNG**, or **both simultaneously**, automatically published to `DCIM/EmberFrost` via Android `MediaStore`.

### 4. Offline NOAA 360° Polar Sun Compass Radar & Benchmark Lab
- **N7 Astro Radar:** Pure analytical NOAA solar ephemeris plotting 24-hour azimuth/elevation trajectories, sunrise/noon/sunset vectors, live magnetometer compass alignment, and a 24-hour shoot-planning time scrubber.
- **On-Device Benchmark Lab:** Measure real tiled 64×64 `.efhdr` **Zstd-L1 vs LZ4** throughput & compression ratio, inspect live Camera2 RAW16 multi-lens capabilities, and audit SPDX/SHA-256 offline ML models.

## Module Map
- `app` — Jetpack Compose Viewfinder, Smart Vault Gallery, Hybrid Darkroom Studio, Polar Sun Compass Radar, and Settings/Benchmark Lab
- `core-camera` — Clean-room 3-surface Camera2 controller, multi-lens registry, max-quality RAW16 request factory, IMU timestamp sync, RAM-capped ZSL, and 6-mode burst orchestrator
- `core-native` — Dual-ABI (`arm64-v8a` + `x86_64`) C++20 + ARM NEON alignment, rolling-shutter strip homographies, linear HDR merge, hot-pixel filter, CIE D-series/Planckian color calibration, lateral CA correction, OKLab LUT baking, Guided Filter, Focus Stack, Virtual ND, and anisotropic Bayer merge
- `core-gl` — OpenGL ES 3.2 live 3D LUT preview + Cinema exposure monitors (Zebra, 11-zone False Color IRE, 3-color Focus Peaking, 4× Loupe), N5 AgX, M3/M4/N4 shaders, and tiled `256×256` offscreen `DarkroomGlGraph`
- `core-field` — Offline NOAA solar ephemeris, 24-hour daily light-window planner, horizon tilt, and 3-layer depth composition analyzer
- `core-ml` — A3 Hardware-tier guard, SPDX license-verified `OfflineModelRegistry` (blocking MobileCLIP2/research-only weights), LiteRT Depth/Segmentation/Embedding runners, and lazy single-instance Gemma 4 E2B LiteRT-LM mentor
- `core-storage` — Atomic `ScenePacket` store, tiled 64×64 `.efhdr` Zstd-L1/LZ4 codec, `EditRecipe` undo/redo history, Hybrid DNG+JPEG C2PA exporter & MediaStore publisher, Offline Smart Vault Indexer, isolated `:darkroom` ForegroundService FSM, and P1 ECDSA P-256 + C2PA JUMBF APP11 integrity proof service
- `core-root` — Strictly opt-in, allowlisted, reversible root helpers & non-root read-only thermal/telemetry monitoring (see [ROOT_TRANSPARENCY.md](ROOT_TRANSPARENCY.md))
- `tools-pc` — Python 3.12 regularized least-squares 33×33×33 OKLab 3D LUT solver for pair-fitted looks

## Building & Testing
- **Native C++20 Host Tests:**
  ```powershell
  cmake -S core-native -B core-native/build-host -G Ninja -DCMAKE_CXX_COMPILER=clang++ -DEMBERFROST_BUILD_TESTS=ON -DEMBERFROST_BUILD_ANDROID=OFF
  cmake --build core-native/build-host
  ctest --test-dir core-native/build-host --output-on-failure
  ```
- **PC Python LUT Solver Tests:**
  ```powershell
  tools-pc\.venv\Scripts\pytest.exe tools-pc/tests -v
  ```
- **Android Unit Tests & Dual-ABI R8 Release APK (`arm64-v8a` + `x86_64`):**
  ```powershell
  .\gradlew.bat testDebugUnitTest :app:assembleRelease
  ```

## Hackathon & AI-Assisted Development Disclosure
This project was developed for hackathon submission with AI-assisted engineering workflows permitted under the hackathon rules.
- **Hackathon Submission ID:** _TBD (to be filled upon final submission registration)_
- **Architecture, Verification & Ownership:** Designed, directed, reviewed, and verified against automated C++20 CTest, Python `pytest`, JVM JUnit4/5 test suites, and dual-ABI R8 release builds.
