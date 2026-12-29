#include "video/smpte_timecode.hpp"

#include <algorithm>
#include <cstdio>

namespace emberfrost {

namespace {

int32_t drop_frames_per_minute(int32_t nominal_fps, bool drop_frame) {
    if (!drop_frame) return 0;
    if (nominal_fps == 30) return 2;
    if (nominal_fps == 60) return 4;
    return 0;
}

} // namespace

std::string SmpteTimecode::format() const {
    char buf[32];
    const char sep = drop_frame ? ';' : ':';
    std::snprintf(
        buf, sizeof(buf),
        "%02d:%02d:%02d%c%02d",
        hours % 24,
        minutes % 60,
        seconds % 60,
        sep,
        frames % std::max(1, nominal_fps)
    );
    return std::string(buf);
}

int64_t smpte_to_frame_number(const SmpteTimecode& tc) {
    const int32_t fps = std::max(1, tc.nominal_fps);
    const int32_t h = std::max(0, tc.hours);
    const int32_t m = std::max(0, std::min(59, tc.minutes));
    const int32_t s = std::max(0, std::min(59, tc.seconds));
    const int32_t f = std::max(0, std::min(fps - 1, tc.frames));

    const int64_t total_minutes = static_cast<int64_t>(h) * 60 + m;
    const int32_t d = drop_frames_per_minute(fps, tc.drop_frame);
    const int64_t dropped = static_cast<int64_t>(d) * (total_minutes - (total_minutes / 10));
    return (total_minutes * 60 + s) * fps + f - dropped;
}

SmpteTimecode frame_number_to_smpte(int64_t frame_number, int32_t nominal_fps, bool drop_frame) {
    const int32_t fps = std::max(1, nominal_fps);
    const int64_t safe_fn = std::max<int64_t>(0, frame_number);
    const int32_t d = drop_frames_per_minute(fps, drop_frame);

    SmpteTimecode tc;
    tc.nominal_fps = fps;
    tc.drop_frame = (d > 0);

    if (d == 0) {
        tc.frames = static_cast<int32_t>(safe_fn % fps);
        const int64_t total_sec = safe_fn / fps;
        tc.seconds = static_cast<int32_t>(total_sec % 60);
        const int64_t total_min = total_sec / 60;
        tc.minutes = static_cast<int32_t>(total_min % 60);
        tc.hours = static_cast<int32_t>((total_min / 60) % 24);
        return tc;
    }

    // Exact SMPTE ST 12-1 drop-frame inverse
    const int64_t frames_per_10min = static_cast<int64_t>(fps) * 600 - static_cast<int64_t>(d) * 9;
    const int64_t frames_per_min = static_cast<int64_t>(fps) * 60 - d;
    const int64_t ten_min_blocks = safe_fn / frames_per_10min;
    int64_t rem = safe_fn % frames_per_10min;

    int64_t added_drops = static_cast<int64_t>(d) * 9 * ten_min_blocks;
    if (rem >= static_cast<int64_t>(fps) * 60) {
        // Beyond the first non-drop minute of this 10-minute block
        const int64_t extra_mins = (rem - d) / frames_per_min;
        added_drops += static_cast<int64_t>(d) * extra_mins;
    }

    const int64_t adj = safe_fn + added_drops;
    tc.frames = static_cast<int32_t>(adj % fps);
    const int64_t total_sec = adj / fps;
    tc.seconds = static_cast<int32_t>(total_sec % 60);
    const int64_t total_min = total_sec / 60;
    tc.minutes = static_cast<int32_t>(total_min % 60);
    tc.hours = static_cast<int32_t>((total_min / 60) % 24);
    return tc;
}

} // namespace emberfrost
