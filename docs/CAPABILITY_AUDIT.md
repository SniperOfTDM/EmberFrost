# EmberFrost Video Capability Audit (`v2.2.0-wire`)

## Root Cause (v1.9.0 → v2.1.0 → v2.2.0-wire)
- In `v1.9.0`, the Cinema Video settings strip offered `720p / 1080p / 4K / 8K` and `24 / 30 / 60 / 120 fps` unconditionally, advertising impossible modes like `HEVC · 8K120`.
- In `v2.1.0`, `VideoCapabilitiesProber` added standard `MediaRecorder` stream intersection, but never queried `getHighSpeedVideoSizes()`, `CamcorderProfile` / `EncoderProfiles`, or MTK vendor session keys, and clamped `minDurationNs == 0L` down to `30fps`.

## Fix (Sprint E Stage 0 — Multi-Source Honest Capability Probe)
`CameraCapabilitiesProbe` and `VideoCapabilitiesProber` now query all four sources in priority order:
1. `SCALER_STREAM_CONFIGURATION_MAP.getHighSpeedVideoSizes()` + `getHighSpeedVideoFpsRangesFor(size)` — adds any higher-FPS size not in standard output sizes and flags `requiresHighSpeedSession = true`.
2. `CamcorderProfile.get(cameraId, QUALITY_2160P / HIGH_SPEED_*)` and on API 31+ `CamcorderProfile.getAll(...)` (`EncoderProfiles` video profiles).
3. `SCALER_STREAM_CONFIGURATION_MAP.getOutputSizes(MediaRecorder::class.java)` + `getOutputMinFrameDuration(...)` using `resolveStreamMaxFps(...)`: when `minDurationNs == 0L`, it checks high-speed range, then `CamcorderProfile`, then keeps AE max (no longer hard-clamping to 30fps).
4. Opt-in MediaTek vendor key probe (`Diagnostics → Probe vendor capabilities`): reads `CameraCharacteristics.availableSessionKeys` and `availableCaptureRequestKeys` (not `getKeys()`) for `com.mediatek.streamingfeature.hfpsMaxResolutions` and `com.mediatek.streamingfeature.hfpsMode` (always written as `int[]{1}`, HEVC-only, with automatic fallback to `4K30` if rejected).

Effective video capability is strictly `min(sensor_sources_max, codec_max)` across both resolution and frame rate — **8K is never offered unless both sensor and hardware codec agree**.

## Per-Camera `CapabilityAuditReport` Schema & Target Device Status

| Camera | `sensorMax` | `highSpeedMax` | `camcorderMax` | `codecMax` | `effectiveMax` | `vendor4k60Available` | `reasonIfClamped` |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Back Main (`0`, POCO X7 Pro `2412DPC0AG`, MediaTek Dimensity 8400-Ultra) | `4K30` (standard `MediaRecorder` stream config from v2.1.0 probe; `4K60` pending live re-probe with high-speed / `EncoderProfiles` / MTK vendor probe) | _Pending live ADB re-probe on `GYQOOJR48DZHU8JF`_ | _Pending live ADB re-probe on `GYQOOJR48DZHU8JF`_ | `8K120` (HEVC hardware encoder) | `4K30` (or `4K60` if high-speed / `EncoderProfiles` / opt-in MTK vendor path reports it live) | _Pending live ADB re-probe_ (`com.mediatek.streamingfeature.hfpsMaxResolutions`) | `"Sensor stream config caps at 4K30 (HEVC codec advertises 8K120)"` unless elevated by high-speed/vendor probe |

> **Honesty note:** No POCO X7 Pro device was connected over ADB during the Sprint E host build (`adb devices` returned empty). Live per-camera values for `highSpeedMax`, `camcorderMax`, and `vendor4k60Available` are computed at runtime and displayed in **Settings → Diagnostics → Video Capability Intersection Audit** and **Studio Drawer → Diagnostics**.

## Runtime Enforcement
- High-speed sessions (`SESSION_HIGH_SPEED` / `createConstrainedHighSpeedCaptureSession` + `createHighSpeedRequestList` + `setRepeatingBurst`) enforce matching preview and recording sizes from `getHighSpeedVideoSizes()`, falling back cleanly to a regular session if the HAL rejects high-speed configuration.
- Sensor Clipping Map (per-channel R/G/B >= 250 YUV / >= 98% white RAW) and 256-bin RAW histogram are wired in the Studio Monitor drawer and `preview_lut.frag`.
