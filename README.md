# EmberFrost

**EmberFrost** (`com.sniperoftdm.emberfrost`) is a 100% offline Android computational photography camera, smart local photo vault, and non-destructive linear-light darkroom engine built from scratch with Kotlin, Jetpack Compose, C++20 + ARM NEON, and OpenGL ES 3.2.

## Core Principles
- **100% Offline:** Zero `INTERNET` permission, zero cloud processing, zero telemetry, zero generative pixel fill.
- **Physically Grounded Imaging:** Noise-weighted linear RAW16 radiance merge (Poisson-Gaussian inverse-variance weighting with ghost rejection, never Mertens fusion), Stage 3 AgX highlight roll-off, pre-demosaic multi-frame Bayer anisotropic kernel regression, optional 2× sub-pixel super-resolution (with honest Lanczos-3 fallback labeling), CIE D-series / Planckian color calibration, lateral CA alignment, and exact Bjorn Ottosson OKLab transforms.
- **No Root Required for Core:** Every photography, vault, darkroom, astro, and offline ML feature runs on standard unrooted Android 10–15 devices. Optional root diagnostics are strictly OFF by default, allowlisted, reversible, and publicly audited in [ROOT_TRANSPARENCY.md](ROOT_TRANSPARENCY.md).

## Feature Highlights

### 1. Progressive-Disclosure Viewfinder (Simple · Studio · Cinema)
- **Simple Mode (Default First Launch):** Clean consumer viewfinder with 3 top controls (`AUTO` / `MANUAL`, `Lens`, `Settings`), 3 thumb-zone pills (`EV`, `Focus: Auto`, `WB Auto` — or a single `HEVC · 4K · 30fps · SDR` summary chip in Video), hardware-only lens strip, subtle roll-gated horizon tick (`|roll| > 2°`), 3 mode families (`Photo · Video · Studio`) with sub-mode sheets, and `Gallery | Shutter | Flip`.
- **Studio Mode (Tap-to-Adjust + Dynamic Chips):** Tappable live telemetry strip (`ISO · Shutter · EV · WB · Focus` + `LOCK`) opening focused adjustment sheets, dynamic active-override chips with one-tap `Reset all`, swipe-down HUD collapse, collapsible 3-tab HUD bottom drawer (`Monitor`, `Format`, `Diagnostics`) including per-channel Sensor Clipping Map + 256-bin RAW/Luma histogram, and 4 grouped video summary chips.
- **Cinema Video Mode (A/V Muxing + Real Pause/Resume + Honest Capability Clamp):** Probes standard `MediaRecorder` stream configs, `getHighSpeedVideoSizes()`, `CamcorderProfile` / `EncoderProfiles`, and opt-in vendor high-FPS keys intersected with `MediaCodecList` so every device reports its honest ceiling (`4K30` or `4K60` depending on live hardware probe; never `8K` unless both sensor and codec agree). Records AAC 48 kHz audio + video synced to a shared monotonic clock, real `MediaCodec` pause/resume with monotonic PTS clamping, streaming ISOBMFF `tmcd` + marker injection for >256 MB clips, and post-record 1080p HEVC proxy generation.
- **Wired 6-Mode Computational RAW16 Pipeline:** `RawBurstCollector` reuses pre-allocated RAW16 buffers across bursts (zero steady-state per-frame allocs) and routes frames through JNI-bound C++20 engines (`radianceMerge`, `tileAlign`, `rollingShutterStrips`, `focusStack`, `virtualNd`, `bayerKernelMerge`, `superResolve2x`, `guidedFilter`, `subtractMatchedDarkFrame`, `suppressBayerHotPixels`, `demosaicMalvarHeCutler`), writing `linear_hdr.efhdr` into atomic `ScenePacket` bundles plus real 9×9 YUV WB Eyedropper sampling.

### 2. Offline Gallery Companion & Smart OKLab Photo Vault
- **First-Launch & Background Offline Indexing:** Scans both EmberFrost `ScenePacket` bundles and Android `MediaStore` photos locally without network access.
- **Perceptual OKLab Color Search, Real Pixel dHash Duplicates & Disk-Deleting Trash:** Computes real 64-bit pixel dHash + real file byte sizes for duplicate clustering, physically deletes trashed files on `emptyTrash()`, and includes an inline video clip player (`VideoView`) with 1080p proxy support.
- **Real Before/After Curtain & P1 Cryptographic Verifier:** Fullscreen pinch-to-zoom viewer comparing untouched `source_original.jpg` against baked Darkroom renders (`RENDERED` badge), OKLab dominant color swatches, and hardware-backed ECDSA P-256 APP11 JUMBF integrity verification.

### 3. Hybrid Darkroom Studio & Tiled GLES 3.2 Node Graph
- **7-Tab Tool Dock (`Tone`, `Color+`, `Look`, `Optics`, `Anti-Slop`, `Dehaze`, `Mentor`) + Visual Node Graph:** Live preview renders through tiled `256×256` GLES 3.2 `DarkroomGlGraph` (downscaled 1024px preview with fast 33³ baked LUT path for color sliders and conditional dispatch for heavy spatial passes), wiring `bakeReinhardLutRgba16f` into persistent `.eflut` storage.
- **Baked Full-Resolution Export & Gallery Publishing:** Exports full-resolution rendered JPEGs with P1 ECDSA P-256 APP11 proof over the *edited* pixels (plus optional "Copy original", 16-bit RAW DNG, and API 34+ Ultra HDR Gainmap check), automatically published to `DCIM/EmberFrost` via Android `MediaStore`.

### 4. Offline NOAA 360° Polar Sun Compass Radar & Benchmark Lab
- **Sun & Astro Compass Radar:** Pure analytical NOAA solar ephemeris, Meeus lunar + Galactic Core calculator, AR sky projection, and optical DOF/NPF/ND calculators.
- **On-Device Benchmark Lab:** Measure tiled 64×64 `.efhdr` **Zstd-L1 vs LZ4** throughput & compression ratio, inspect live Camera2 RAW16 multi-lens capabilities, and audit SPDX/SHA-256 offline ML models.

## Module Map (9 Gradle Modules + 1 Python Package)
- `app` — Jetpack Compose Viewfinder, Smart Vault Gallery, Hybrid Darkroom Studio, Polar Sun Compass Radar, and Settings/Benchmark Lab
- `core-camera` — Clean-room Camera2 controller (standard + constrained high-speed sessions), multi-lens registry, max-quality RAW16 request factory, IMU timestamp sync, reusable `RawBurstCollector`, and 6-mode `ComputationalBurstFusionEngine`
- `core-video` — Multi-source video capability intersection, hardware A/V `VideoEncoderSession` (video + AAC-LC audio + real pause/resume), zero-alloc `ProAudioCaptureEngine`, and `PostRecordProxyTranscoder`
- `core-native` — C++20 + ARM NEON computational photo, OKLab 3D LUT, streaming ISOBMFF `tmcd`/marker patcher, audio DSP, and JNI bridge (`arm64-v8a` default; `-Pemberfrost.dualAbi=true` adds `x86_64`)
- `core-gl` — OpenGL ES 3.2 live 3D LUT preview + exposure monitors (Clipping Map, Zebra, 11-zone False Color IRE, Focus Peaking, Loupe), N5 AgX, M3/M4/N4 shaders, and tiled `256×256` offscreen `DarkroomGlGraph`
- `core-field` — Offline NOAA solar ephemeris, 24-hour light planner, Meeus lunar/Milky Way calculator, AR sky projector, optical calculators, horizon tilt, and depth composition math
- `core-ml` — Hardware-tier guard, SPDX license-verified `OfflineModelRegistry`, LiteRT vision runners, and lazy single-instance Gemma 4 E2B LiteRT-LM mentor
- `core-storage` — Atomic `ScenePacket` store, tiled 64×64 `.efhdr` Zstd-L1/LZ4 codec, `EditRecipe` history, `DarkroomRecipeLutBaker`, `DarkroomRenderEngine`, `CustomLutStore`, Hybrid DNG+JPEG exporter & MediaStore publisher, Offline Vault Indexer, isolated `:darkroom` ForegroundService with thermal pause guard, and P1 ECDSA P-256 APP11 integrity proof service
- `core-root` — Strictly opt-in, allowlisted, reversible root helpers & non-root read-only thermal/telemetry monitoring (see [ROOT_TRANSPARENCY.md](ROOT_TRANSPARENCY.md))
- `tools-pc` — Standalone Python 3.12 regularized least-squares 33×33×33 OKLab 3D LUT solver for pair-fitted looks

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
- **Android Unit Tests & R8 Release APK (`arm64-v8a` default; pass `-Pemberfrost.dualAbi=true` for `arm64-v8a` + `x86_64`):**
  ```powershell
  .\gradlew.bat testDebugUnitTest :core-field:test :app:assembleRelease
  ```
  - Release signing reads `EMBERFROST_KEYSTORE_PATH`, `EMBERFROST_KEYSTORE_PASSWORD`, `EMBERFROST_KEY_ALIAS`, and `EMBERFROST_KEY_PASSWORD` from the environment (fails loudly in CI if absent).

## Hackathon & AI-Assisted Development Disclosure
- **AI Assistance:** Google Antigravity (Gemini) was used on this project to assist with coding and research.
- **Ownership & Testing:** Project direction, architecture decisions, verification, and testing are owned and conducted by the project owner.
- **Hackathon Submission ID:** _TBD (to be filled upon final submission registration)_
