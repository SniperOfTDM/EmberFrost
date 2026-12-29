#pragma once

#include <cstddef>
#include <cstdint>

namespace emberfrost {

struct AudioMeterSnapshot {
    float vu_left_dbfs = -96.0f;
    float vu_right_dbfs = -96.0f;
    float ppm_left_dbfs = -96.0f;
    float ppm_right_dbfs = -96.0f;
    float peak_hold_left_dbfs = -96.0f;
    float peak_hold_right_dbfs = -96.0f;
    bool clipped_left = false;
    bool clipped_right = false;
};

struct AudioClipGuardConfig {
    float ceiling_dbfs = -1.0f;   // Target ceiling (default -1.0 dBFS ~ 0.891 linear)
    float knee_db = 4.0f;         // Soft-knee region below ceiling
    float attack_ms = 0.5f;       // Fast transient attack
    float release_ms = 45.0f;     // Smooth musical release
    int sample_rate_hz = 48000;
};

struct AudioClipGuardResult {
    float max_gain_reduction_db = 0.0f;
    float output_peak_dbfs = -96.0f;
    uint32_t samples_limited = 0;
};

/**
 * Stateless + stateful-friendly IEC 60268-10 Stereo VU (RMS) & PPM (Peak) metering
 * for interleaved PCM16 buffers. Returns exact dBFS values clamped to [-96, 0].
 */
AudioMeterSnapshot measure_pcm16_vu_ppm(
    const int16_t* pcm16,
    size_t frame_count,
    int channels,
    float prev_ppm_left_dbfs = -96.0f,
    float prev_ppm_right_dbfs = -96.0f,
    float prev_peak_hold_left_dbfs = -96.0f,
    float prev_peak_hold_right_dbfs = -96.0f,
    int sample_rate_hz = 48000
);

/**
 * Soft-knee Audio Clip Guard limiter operating in-place on interleaved PCM16 audio.
 * Smoothly attenuates hot peaks toward `ceiling_dbfs` (default -1.0 dBFS) without harsh digital
 * clipping, reporting peak gain reduction in dB and output peak level.
 */
AudioClipGuardResult apply_pcm16_clip_guard(
    int16_t* pcm16_in_out,
    size_t frame_count,
    int channels,
    const AudioClipGuardConfig& config = AudioClipGuardConfig{}
);

} // namespace emberfrost
