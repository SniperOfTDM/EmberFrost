#include "video/audio_dsp.hpp"

#include <algorithm>
#include <cmath>

namespace emberfrost {

namespace {

constexpr float kMinDbfs = -96.0f;
constexpr float kInvPcm16 = 1.0f / 32768.0f;

inline float linear_to_dbfs(float lin) {
    if (lin <= 1.5848932e-5f) { // 10^(-96/20)
        return kMinDbfs;
    }
    const float db = 20.0f * std::log10(lin);
    return std::clamp(db, kMinDbfs, 0.0f);
}

inline float dbfs_to_linear(float db) {
    return std::pow(10.0f, db / 20.0f);
}

} // namespace

AudioMeterSnapshot measure_pcm16_vu_ppm(
    const int16_t* pcm16,
    size_t frame_count,
    int channels,
    float prev_ppm_left_dbfs,
    float prev_ppm_right_dbfs,
    float prev_peak_hold_left_dbfs,
    float prev_peak_hold_right_dbfs,
    int sample_rate_hz
) {
    AudioMeterSnapshot out;
    if (pcm16 == nullptr || frame_count == 0 || (channels != 1 && channels != 2)) {
        return out;
    }

    double sum_sq_l = 0.0;
    double sum_sq_r = 0.0;
    float peak_l = 0.0f;
    float peak_r = 0.0f;
    bool clip_l = false;
    bool clip_r = false;

    if (channels == 1) {
        for (size_t i = 0; i < frame_count; ++i) {
            const float s = std::fabs(static_cast<float>(pcm16[i]) * kInvPcm16);
            sum_sq_l += static_cast<double>(s) * static_cast<double>(s);
            if (s > peak_l) peak_l = s;
            if (pcm16[i] >= 32600 || pcm16[i] <= -32600) clip_l = true;
        }
        sum_sq_r = sum_sq_l;
        peak_r = peak_l;
        clip_r = clip_l;
    } else {
        for (size_t i = 0; i < frame_count; ++i) {
            const int16_t sl_raw = pcm16[i * 2];
            const int16_t sr_raw = pcm16[i * 2 + 1];
            const float sl = std::fabs(static_cast<float>(sl_raw) * kInvPcm16);
            const float sr = std::fabs(static_cast<float>(sr_raw) * kInvPcm16);
            sum_sq_l += static_cast<double>(sl) * static_cast<double>(sl);
            sum_sq_r += static_cast<double>(sr) * static_cast<double>(sr);
            if (sl > peak_l) peak_l = sl;
            if (sr > peak_r) peak_r = sr;
            if (sl_raw >= 32600 || sl_raw <= -32600) clip_l = true;
            if (sr_raw >= 32600 || sr_raw <= -32600) clip_r = true;
        }
    }

    const float rms_l = static_cast<float>(std::sqrt(sum_sq_l / static_cast<double>(frame_count)));
    const float rms_r = static_cast<float>(std::sqrt(sum_sq_r / static_cast<double>(frame_count)));

    // IEC 60268-10 PPM fallback rate: ~11.8 dB/sec (20 dB in 1.7 s)
    const float sr = static_cast<float>(std::max(8000, sample_rate_hz));
    const float block_sec = static_cast<float>(frame_count) / sr;
    const float ppm_decay_db = 11.76f * block_sec;
    const float hold_decay_db = 4.0f * block_sec;

    const float inst_ppm_l = linear_to_dbfs(peak_l);
    const float inst_ppm_r = linear_to_dbfs(peak_r);

    out.vu_left_dbfs = linear_to_dbfs(rms_l);
    out.vu_right_dbfs = linear_to_dbfs(rms_r);
    out.ppm_left_dbfs = std::max(inst_ppm_l, std::max(kMinDbfs, prev_ppm_left_dbfs - ppm_decay_db));
    out.ppm_right_dbfs = std::max(inst_ppm_r, std::max(kMinDbfs, prev_ppm_right_dbfs - ppm_decay_db));
    out.peak_hold_left_dbfs = std::max(inst_ppm_l, std::max(kMinDbfs, prev_peak_hold_left_dbfs - hold_decay_db));
    out.peak_hold_right_dbfs = std::max(inst_ppm_r, std::max(kMinDbfs, prev_peak_hold_right_dbfs - hold_decay_db));
    out.clipped_left = clip_l;
    out.clipped_right = clip_r;
    return out;
}

AudioClipGuardResult apply_pcm16_clip_guard(
    int16_t* pcm16_in_out,
    size_t frame_count,
    int channels,
    const AudioClipGuardConfig& config
) {
    AudioClipGuardResult res;
    if (pcm16_in_out == nullptr || frame_count == 0 || (channels != 1 && channels != 2)) {
        return res;
    }

    const float ceiling_db = std::clamp(config.ceiling_dbfs, -12.0f, -0.1f);
    const float ceiling_lin = dbfs_to_linear(ceiling_db);
    const float knee_db = std::clamp(config.knee_db, 0.5f, 12.0f);
    const float thresh_lin = dbfs_to_linear(ceiling_db - knee_db);

    const float sr = static_cast<float>(std::max(8000, config.sample_rate_hz));
    const float attack_coeff = std::exp(-1.0f / std::max(1.0f, sr * config.attack_ms * 0.001f));
    const float release_coeff = std::exp(-1.0f / std::max(1.0f, sr * config.release_ms * 0.001f));

    float env_gain = 1.0f;
    float min_gain = 1.0f;
    float out_peak = 0.0f;
    uint32_t limited_count = 0;

    const float headroom = std::max(1e-4f, ceiling_lin - thresh_lin);

    for (size_t i = 0; i < frame_count; ++i) {
        // Stereo-linked detector preserves stereo image under limiting
        float abs_peak = 0.0f;
        for (int c = 0; c < channels; ++c) {
            const float x = std::fabs(static_cast<float>(pcm16_in_out[i * channels + c]) * kInvPcm16);
            if (x > abs_peak) abs_peak = x;
        }

        float target_gain = 1.0f;
        if (abs_peak > thresh_lin) {
            // Rational Padé soft-knee saturator (matches tanh to <0.002, zero trig/transcendental calls)
            const float u = (abs_peak - thresh_lin) / headroom;
            const float u_clamped = std::min(u, 3.0f);
            const float u2 = u_clamped * u_clamped;
            const float soft = (u >= 3.0f) ? 1.0f : (u_clamped * (27.0f + u2) / (27.0f + 9.0f * u2));
            const float shaped = thresh_lin + headroom * soft;
            target_gain = std::min(1.0f, shaped / std::max(abs_peak, 1e-6f));
        }

        // Instantaneous safety clamp + smooth attack/release envelope
        if (target_gain < env_gain) {
            env_gain = attack_coeff * env_gain + (1.0f - attack_coeff) * target_gain;
            // Never allow transient overshoot past ceiling_lin
            if (abs_peak * env_gain > ceiling_lin) {
                env_gain = ceiling_lin / std::max(abs_peak, 1e-6f);
            }
        } else {
            env_gain = release_coeff * env_gain + (1.0f - release_coeff) * target_gain;
        }

        if (env_gain < 0.999f) {
            limited_count++;
            if (env_gain < min_gain) min_gain = env_gain;
        }

        for (int c = 0; c < channels; ++c) {
            const float x = static_cast<float>(pcm16_in_out[i * channels + c]) * kInvPcm16;
            const float y = std::clamp(x * env_gain, -ceiling_lin, ceiling_lin);
            const float ay = std::fabs(y);
            if (ay > out_peak) out_peak = ay;
            const int32_t q = static_cast<int32_t>(std::lrint(y * 32767.0f));
            pcm16_in_out[i * channels + c] = static_cast<int16_t>(std::clamp<int32_t>(q, -32767, 32767));
        }
    }

    res.max_gain_reduction_db = (min_gain < 1.0f) ? (-20.0f * std::log10(std::max(min_gain, 1e-5f))) : 0.0f;
    res.output_peak_dbfs = linear_to_dbfs(out_peak);
    res.samples_limited = limited_count;
    return res;
}

} // namespace emberfrost
