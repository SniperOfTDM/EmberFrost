# AI Instructions & Project Preferences (EmberFrost)

This file captures the owner's standing orders, workflow rules, engineering invariants, and progress history so any future session can pick up immediately without drift.

## 1. Repository & Git Workflow Rules
- **Repository:** `SniperOfTDM/EmberFrost` (branch: `main`)
- **Commit Message Style:** Always write natural, human-sounding plain-text commit messages. Never use conventional-commit prefixes such as `feat:`, `fix:`, `chore:`, or `fix:ui`.
  - Good: `Add clean-room Camera2 preview and IMU timestamp sync`
  - Bad: `feat(camera): add camera2 pipeline`
- **Public Content Tone:** All public-facing text (commit messages, tags, release notes, README) should read cleanly and naturally like a human engineer wrote them.
- **Granular Commit Rule:** Make a dedicated, focused commit for **every individual feature, every individual fix, every hardening improvement, and every test suite addition**. Never lump multiple unrelated features or an entire phase into a single large commit. Keep commit history rich, transparent, and easy to trace.
- **4-Stage Push Cadence:**
  1. **Push 1 (Build Start):** Push when kicking off a new phase / build milestone.
  2. **Push 2 (Feature Complete):** Push after each major feature is completed and verified.
  3. **Push 3 & 4 (Commit Cap = 4):** Whenever local unpushed commits reach 4, push immediately so the remote stays closely synced (and push stage 3 once stage 4 completes).
- **Tags & Releases:** Use clean semantic tags (`v0.1.0-phase1`, `v0.2.0-phase2`, etc.). After each conversation/phase, build the **R8-minified release APK** (`./gradlew :app:assembleRelease`) and attach it to a GitHub Release with human-written release notes.

## 2. Non-Negotiable Engineering Rules
- **Package:** `com.sniperoftdm.emberfrost`
- **100% Offline:** No internet permissions, no telemetry, no cloud calls.
- **Zero Generative Pixel Fill:** Strictly computational photography, optical simulation, and analytical DSP.
- **No Root Required for Core:** `core-root` is strictly OFF by default, allowlisted, and reversible.
- **No Thermal Override (R4 removed):** Read-only thermal monitoring via `PowerManager` / sysfs only to throttle or pause Darkroom jobs safely.
- **No Overclocking:** R1 writes only factory-advertised frequencies after read-only discovery with an independent watchdog restore.
- **No RAM Disk (`tmpfs`) (R6 removed):** Do not implement.
- **No Mertens Fusion for Radiance Map:** M1 must remain a pure noise-weighted linear radiance merge in 32-bit float; tone-mapping is strictly deferred to N5 AgX.
- **Honesty & Licensing:** Never label N4 software glare suppression as physical CPL. Never adopt research-only weights (e.g., MobileCLIP2) for commercial/public distribution; verify Apache-2.0/MIT licenses first. Never invent L1/L2 LUT values—fit them strictly from real Original + Lightroom pairs using `tools-pc`.
- **Android Stack:** Kotlin + Jetpack Compose, Gradle Kotlin DSL, `minSdk 29`, `targetSdk 35`, `compileSdk 36`, NDK `28.2.13676358`, C++20 + ARM NEON, OpenGL ES 3.2 (tiled 256x256/512x512 passes, `GL_RGBA16F` textures, `GL_RGBA32F` accumulation).

## 3. Progress Log
- **Phase 1 (Completed):**
  - 8-module Gradle Kotlin DSL workspace (`app`, `core-camera`, `core-native`, `core-gl`, `core-ml`, `core-storage`, `core-field`, `core-root`) + `tools-pc`.
  - `core-native` C++20 + ARM NEON core: Section 1 alignment (K matrix, quaternion gyro integration, rolling-shutter strip homography, 3/4-level Gaussian luma pyramid + NEON L1 tile-pyramid block matching + 2D parabolic sub-pixel), M1 linear radiance merge, M2 exact Bjorn Ottosson OKLab & 33³ LUT baker, P4 multi-frame pre-demosaic Bayer anisotropic kernel regression with Malvar-He-Cutler coverage fallback. Verified with 7/7 host C++20 CTest assertions.
  - `core-field` N7 offline NOAA solar position, Golden/Blue Hour countdown, horizon tilt, and 3-layer depth composition analyzer. Verified with JUnit5.
  - `tools-pc` Python 3.12 OKLab 33³ regularized least-squares 3D LUT solver (`.cube` + `.eflut` RGBA16F binary export). Verified with 4/4 `pytest` tests.
- **Phase 2 (Completed):**
  - `core-camera`: P2 clean-room 3-surface Camera2 pipeline, IMU ring buffer & `SENSOR_INFO_TIMESTAMP_SOURCE` guard, P3 RAM-capped ZSL ring buffer, M1 Pre-Shutter Bracket Planner, N6 Gyro-Gated Night Stacker & Zero-Hunt Infinity Lock.
  - `core-gl`: EGL 3.2 context, 60 FPS OES → 33³ 3D LUT preview + N6 Focus Peaking shader, N5 AgX Highlight Roll-Off GLSL, and tiled 256×256/512×512 offscreen compute/fragment runner.
  - `app`: Jetpack Compose Viewfinder UI, N7 Astro Sun Compass & Horizon Tilt HUD, live Look DNA toggle, Focus Peaking & Infinity Lock controls, and A3 Hardware Tier indicator.
  - Verified with all JVM unit tests, C++20 CTest, Python `pytest`, and R8-minified `:app:assembleRelease`.
- **Phase 3 (Completed):**
  - `core-native`: M4 O(N) Guided Filter mask refinement, N1 Semantic Horizon-Locked Virtual GND, N2 Handheld Focus Stacking (4-DOF focus-breathing similarity + 5×5 SML + 5–6 level Laplacian pyramid), and N3 Motion-Selective Virtual ND (static-mask alignment, Lucas-Kanade optical-flow sub-frame interpolation, and Peak Splash Freeze). Verified with 10/10 host C++20 CTest assertions.
  - `core-gl`: M3 Virtual Glass & 3D Relighting (3×3 Scharr normals, CoC Vogel-spiral gather PSF, all 5 Optical Lens DNA profiles, Dual Kawase Film Halation, 3D Key/Rim relighting), M4 Material-Aware DSP (sky bilateral, skin frequency separation, clamped structure micro-contrast, foliage guard, luminance-zoned film grain), and N4 Depth-Scaled Koschmieder Dehaze & Software Specular Glare Suppression (strictly labeled as software glare suppression, never CPL).
- **Phase 4 (Next):**
  - `core-storage`: A4 atomic `ScenePacket` writer, tiled 64×64 RGB16F + byte-shuffle + Zstd/LZ4 `.efhdr` codec & benchmark harness, A2 `:darkroom` isolated process `ForegroundService` & checkpoint state machine, P1 Capture Integrity Proof (Keystore ECDSA P-256 + `LOWER_TRUST` root/bootloader guard + C2PA JUMBF compatibility).
  - `core-ml`: Depth Anything V2 Small `.tflite`, 5-class semantic segmentation, Apache-2.0/MIT vision embedding matcher (license-verified), and A1 lazy Gemma 4 E2B LiteRT-LM mentor (`ThinkingConfig(enableThinking = false)`).
