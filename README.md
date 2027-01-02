# EmberFrost — Dual-App Offline Computational Camera & Hybrid Darkroom Suite

**EmberFrost** is a GPL-3.0 Android photography suite built from scratch with Kotlin, Jetpack Compose, C++20 + ARM NEON, and OpenGL ES 3.2, split into two independently updatable companion applications inside one shared monorepo:

1. **`EmberFrost Camera` (`:app`, `com.sniperoftdm.emberfrost`)** — **Always 0-`INTERNET`** (CI-verified). Computational RAW16 camera, Cinema 10-bit HLG/HDR10 A/V video, Astro Sun Compass, and signature-protected handoff (`EmberfrostHandoffContract v1`) to Studio.
2. **`EmberFrost Studio` (`:studio`)** — Standalone Lightroom-style Gallery, Hybrid Darkroom, Video Quick-Grade, and Optional Local AI Studio, distributed in two privacy flavors:
   - **`onlineHub` (`com.sniperoftdm.emberfrost.studio`):** Scoped `INTERNET` strictly for user-triggered, **Ed25519-signed** local model downloads from [`SniperOfTDM/emberfrost-models`](https://github.com/SniperOfTDM/emberfrost-models). Zero telemetry, zero cloud inference.
   - **`offlinePure` (`com.sniperoftdm.emberfrost.studio.offline`):** **Zero `INTERNET` permissions** (CI-verified, F-Droid friendly), with optional Android SAF manual import of local model files.

---

## Core Principles
- **100% On-Device Processing:** Zero telemetry, zero cloud inference, zero accounts.
- **Hardware-Optional Local AI:** Every ML runtime (`LiteRT`, optional `ONNX Runtime`, opt-in `LiteRT-LM`) is independently toggleable in Studio Settings with per-tier RAM caps (`256–1536 MB`), tile size (`256 / 512`), Android 15/16 accelerator awareness (bypassing deprecated NNAPI on API 35+), automatic OOM tile downgrade, and analytical C++20/GLES fallbacks.
- **Audited Model Licensing:** No model binaries are bundled in APKs. All 24 catalog checkpoints are audited per-checkpoint (code SPDX, weight SPDX, dataset provenance) in [`SniperOfTDM/emberfrost-models/WEIGHT_LICENSES.md`](https://github.com/SniperOfTDM/emberfrost-models/blob/main/WEIGHT_LICENSES.md) and signed offline with Ed25519 (`manifest.json.sig`).
- **Physically Grounded Imaging & Honest Provenance:** Camera capture remains pure computational RAW16 photography. Darkroom exports transparently write `EmberFrost:ProcessingType` (`COMPUTATIONAL`, `AI_ENHANCED`, or `AI_INPAINTED`) into XMP sidecars and P1 APP11 proofs (user-toggleable).
- **No Root Required for Core:** Optional diagnostics in `core-root` remain OFF by default and audited in [ROOT_TRANSPARENCY.md](ROOT_TRANSPARENCY.md).

---

## Feature Highlights

### Wave 1 — Signed 24-Model Local AI Hub & Customizable AI Enhance
- **In-App Model Hub & Resumable Downloader:** HTTP `Range` resume, storage quota check, Ed25519 signature + anti-rollback `manifestVersion` check, SHA-256 verification, active slot picker, and SAF offline import.
- **Unified Tiled ML Runtime (`TiledMlExecutor`):** Overlap-tile Hann/cosine feather blending for 12–50 MP images inside bounded RAM budgets, with automatic `512 → 256` tile downgrade and local crash-rate circuit breakers.
- **Customizable AI Enhance:** 5 1-tap profiles (*Auto Studio*, *Natural Clean*, *Night Rescue*, *Portrait Safe*, *Crisp Detail*) plus Lightroom-style sliders (Master Intensity, AI Denoise, Low-Light Recovery, Micro-Detail, Skin Pore Protection, Tone/Sky Balance) with Hold/Split/Side-by-Side Before-After.

### Wave 2 — Hybrid Darkroom Studio, Super-Masking, Video Quick-Grade & Pro Library
- **Zero-Jump Precision Editor:** Fixed viewport that never shifts when switching tools, bipolar sliders with tap-to-type exact numeric entry, live RGB+Luma Histogram/Parade scopes, 3-mode Before/After (Hold / Split Curtain / Side-by-Side), and latest-wins proxy render coalescing.
- **Full Non-AI Develop & Creative Parity:** Analytical Auto (Tone/WB/Color/Dehaze), Exposure, AgX Contrast, Halo-Free Highlights/Shadows, Whites/Blacks, Parametric & RGB Point Curves, Temp/Tint, Vibrance/Saturation, 8-Band OkLCh Color Mixer, Point Color, 4-Way Color Grading (Shadows/Midtones/Highlights/Global), 1-Tap B&W + 8-Band Mix, Texture, Clarity, Dehaze, Post-Crop Vignette, Film Grain, Snapseed Creative Suite (Ambiance, Tonal Contrast, HDR Scape, Drama, Glamour Glow, Vintage, Noir, Borders), Optics/CA, Social Crop Presets & Upright Geometry, **88 Original Film & Camera Looks (0–200% Amount)**, and Draggable Multi-Instance Non-Destructive Layers + Delta-Compressed History + Named Snapshots + Read-Only Pipeline Node-Graph Inspector.
- **Super-Mask Engine & On-Device AI Suite:** AI masks (*Select Subject*, *Select Sky*, *Select Background*, *People Parts*, *Tap Object SAM*) + Manual/Parametric masks (*Brush*, *Linear*, *Radial/Spotlight*, *Luminance Range*, *Color Range*) combined with Boolean **Add / Subtract / Intersect / Invert**, color-blind-safe overlays, Guided Filter refinement, per-mask local sliders & curves, **Adaptive AI Presets**, **Optical Lens Blur (M3 5-Lens DNA)**, **Portrait Light (3D Relight)**, **Multi-Shot Merge (HDR, Focus Stack, Long Exposure, C++20 Panorama Stitcher)**, and **Executable Local AI Assistant** (natural-language prompt → validated `EditRecipe` + Mask deltas).
- **Pro Local Library, Vector Search, Video Quick-Grade & Export Studio:** Rapid Culling (Pick/Reject, 0–5 Stars, Color Labels), Smart Albums, Hierarchical Keywords, Structured + SigLIP 2 NEON Local Vector Search (`< 2 ms` for 10k vectors in C++20 benchmark), Lossless MP4 Video Trim & Quick-Grade, `.efbackup` Local Catalog Backup/Restore, Standard IPTC/XMP Metadata & Darktable-Compatible Sidecars *(Adobe Lightroom proprietary `crs:` develop sliders are not round-tripped)*, and Export Studio (JPEG/PNG/WebP/AVIF/TIFF/DNG/Ultra HDR, Display P3/sRGB, Strip GPS, Watermark, Provenance toggle).

---

## Module Map (10 Gradle Modules + 1 Python Package)
- `app` — EmberFrost Camera (always 0-`INTERNET`)
- `studio` — EmberFrost Studio (`onlineHub` & `offlinePure` privacy flavors)
- `core-camera`, `core-video`, `core-native`, `core-gl`, `core-ml`, `core-storage`, `core-field`, `core-root`, `tools-pc`

## Building, Privacy Gates & Testing
```powershell
# Native C++20 Host Tests (31 assertions incl. Panorama, RAW Security Guard, 10k Vector Search)
cmake -S core-native -B core-native/build-host -G Ninja -DCMAKE_CXX_COMPILER=clang++ -DEMBERFROST_BUILD_TESTS=ON -DEMBERFROST_BUILD_ANDROID=OFF
cmake --build core-native/build-host
ctest --test-dir core-native/build-host --output-on-failure

# All 10 Android/JVM Unit Tests + Zero-Internet Privacy Gates + 3 R8 Release APKs
.\gradlew.bat testDebugUnitTest :core-field:test :app:verifyCameraZeroInternet :studio:verifyOfflinePureZeroInternet :app:assembleRelease :studio:assembleOnlineHubRelease :studio:assembleOfflinePureRelease

# Generate CycloneDX 1.5 SBOM
python scripts\generate_sbom.py
```

## License & Third-Party Notices
Licensed under **GPL-3.0** ([LICENSE](LICENSE)). See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for pinned dependencies and external model registry notices.
