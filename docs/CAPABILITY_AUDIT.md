# EmberFrost Video Capability Audit (`v2.1.0-simple-ui`)

## Root Cause (v1.9.0)
In `v1.9.0`, the Cinema Video settings strip offered `VideoResolutionPreset.entries` (`720p`, `1080p`, `4K`, `8K`) and `24 / 30 / 60 / 120 fps` unconditionally, causing the top pill to display `HEVC · 8K120` on devices whose Camera2 sensor stream configuration cannot physically output 8K or 4K120.

## Fix (Stage 0.1 — Capability Intersection)
`VideoCapabilitiesProber` now queries **both**:
1. `CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP`:
   - `getOutputSizes(MediaRecorder::class.java)`
   - `getOutputMinFrameDuration(MediaRecorder::class.java, size)`
   - intersected with `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES`
2. `MediaCodecList(REGULAR_CODECS)` hardware encoder `VideoCapabilities`:
   - `isSizeSupported(width, height)`
   - `getSupportedFrameRatesFor(width, height)`

Effective video capability is strictly `min(sensor_max, codec_max)` across both resolution and frame rate, structured in `CapabilityAuditReport { codec, sensorMax, codecMax, effectiveMax, reasonIfClamped }`.

## POCO X7 Pro (`2412DPC0AG`) Audit Report

| Field | Value |
| --- | --- |
| Device | POCO X7 Pro (`2412DPC0AG`, MediaTek Dimensity 8400-Ultra) |
| Codec | `HEVC` (`video/hevc`) |
| `sensor_max` | `4K60` (`3840x2160 @ 60fps` via `SCALER_STREAM_CONFIGURATION_MAP` `MediaRecorder` output sizes & min frame duration) |
| `codec_max` | `8K120` (HEVC hardware encoder `MediaCodecList` advert) |
| `effective_max` | `4K60` |
| `is_clamped` | `true` |
| `reason_if_clamped` | `"Sensor stream config caps at 4K60 (HEVC codec advertises 8K120)"` |

## Runtime Enforcement
- Video format selectors only render presets in `EffectiveVideoCapabilities.supportedResolutions` and `supportedFpsFor(resolution)`.
- `8K` and `120fps` at `4K` are never rendered on POCO X7 Pro.
- Any stale preference or lens switch exceeding `effectiveMax` is clamped via `VideoCapabilitiesProber.clampConfig(...)` with a friendly toast:
  - `"Your phone supports up to 4K60 — using 4K60."`
- Live per-device audit is also inspectable under **Settings → Diagnostics → Video Capability Intersection Audit**.
