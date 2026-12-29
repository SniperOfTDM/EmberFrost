# EmberFrost

**EmberFrost** (`com.sniperoftdm.emberfrost`) is a 100% offline Android computational photography camera and non-destructive darkroom engine built with Kotlin, Jetpack Compose, C++20 + ARM NEON, and OpenGL ES 3.2.

## Core Principles
- **100% Offline:** Zero network permissions, zero cloud processing, zero generative pixel fill.
- **Physically Grounded Pipeline:** Linear RAW radiance merging (Poisson-Gaussian inverse-variance weighting, never Mertens fusion), AgX highlight roll-off, pre-demosaic multi-frame Bayer kernel regression, and exact OKLab color transforms.
- **Modular Architecture:**
  - `app` — Jetpack Compose viewfinder, field HUD, and darkroom editor
  - `core-camera` — Clean-room 3-surface Camera2 pipeline, IMU timestamp sync, RAM-capped ZSL, bracket planner, and gyro-gated night stacker
  - `core-native` — C++20 + ARM NEON alignment, rolling-shutter strip homographies, linear HDR merge, OKLab LUT baking, and anisotropic Bayer merge
  - `core-gl` — OpenGL ES 3.2 live 3D LUT preview, focus peaking, AgX tone mapping, optical lens simulation, and tiled offscreen compute/fragment engine
  - `core-field` — Offline NOAA solar ephemeris, golden/blue hour countdown, horizon tilt, and depth-layer composition analysis
  - `core-ml` — Hardware-tier gated offline depth (Depth Anything V2 Small), 5-class semantic segmentation, SPDX license-verified Apache-2.0 vision embeddings (blocking MobileCLIP2/research-only weights), and lazy single-instance Gemma 4 E2B LiteRT-LM mentor (`ThinkingConfig(enableThinking = false)`)
  - `core-storage` — Crash-safe atomic `ScenePacket` bundles, tiled 64×64 byte-shuffled RGB16F `.efhdr` codec (Zstd level 1 + LZ4 A/B benchmark), RAW16 storage quota guard, isolated `:darkroom` ForegroundService checkpoint state machine, and hardware-backed Keystore ECDSA P-256 capture integrity proofs with C2PA JUMBF APP11 compatibility
  - `core-root` — Strictly opt-in, reversible, read-only-first diagnostics and factory-clock helpers (off by default; zero thermal override, zero overclocking)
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
- **Android Unit Tests & R8 Release APK:**
  ```powershell
  .\gradlew.bat testDebugUnitTest :app:assembleRelease
  ```
