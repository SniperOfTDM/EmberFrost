#pragma once

#include <cstdint>
#include <string>

namespace emberfrost {

struct SmpteTimecode {
    int32_t hours = 0;
    int32_t minutes = 0;
    int32_t seconds = 0;
    int32_t frames = 0;
    int32_t nominal_fps = 30;
    bool drop_frame = false;

    std::string format() const;
};

/**
 * Exact SMPTE ST 12-1 timecode conversions supporting both Non-Drop-Frame (24, 25, 30, 50, 60, 120)
 * and Drop-Frame (29.97 -> drop 2 frames every minute except every 10th; 59.94 -> drop 4 frames).
 */
int64_t smpte_to_frame_number(const SmpteTimecode& tc);
SmpteTimecode frame_number_to_smpte(int64_t frame_number, int32_t nominal_fps, bool drop_frame);

} // namespace emberfrost
