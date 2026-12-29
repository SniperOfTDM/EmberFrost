#pragma once

#include "video/smpte_timecode.hpp"

#include <cstdint>
#include <string>
#include <vector>

namespace emberfrost {

struct TimelineMarker {
    int64_t timestamp_ms = 0;
    std::string label;
};

struct IsobmffPatchConfig {
    SmpteTimecode start_timecode;
    uint32_t duration_frames = 0;
    std::string reel_name = "EF001";
    std::string camera_metadata_json;
    std::vector<TimelineMarker> markers;
};

struct IsobmffPatchResult {
    bool success = false;
    bool moov_preceded_mdat = false;
    uint32_t patched_chunk_offset_boxes = 0;
    std::vector<uint8_t> patched_mp4;
};

/**
 * Clean-room ISOBMFF / QuickTime post-process patcher for MediaMuxer-produced MP4/MOV files.
 *
 * Injects:
 *   1. Standard QuickTime / DaVinci Resolve `moov/trak` with `hdlr.handler_type = "tmcd"` and
 *      `mdhd` timescale = nominal frame rate, carrying the 4-byte SMPTE ST 12-1 start frame number.
 *   2. `moov/udta/EFMD` cinema metadata JSON + timeline clip markers.
 *   3. Automatically appends the 4-byte tmcd sample payload to the end of the file (or updates
 *      existing `stco`/`co64` offsets cleanly whenever `moov` appears before `mdat`).
 */
IsobmffPatchResult patch_isobmff_with_tmcd_and_markers(
    const uint8_t* mp4_bytes,
    size_t mp4_size,
    const IsobmffPatchConfig& config
);

} // namespace emberfrost
