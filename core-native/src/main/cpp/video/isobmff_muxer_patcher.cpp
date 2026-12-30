#include "video/isobmff_muxer_patcher.hpp"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>

namespace emberfrost {

namespace {

inline uint32_t read_be32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}

inline uint64_t read_be64(const uint8_t* p) {
    return (static_cast<uint64_t>(read_be32(p)) << 32) | static_cast<uint64_t>(read_be32(p + 4));
}

inline void write_be32(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>((v >> 24) & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 16) & 0xFF);
    p[2] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[3] = static_cast<uint8_t>(v & 0xFF);
}

inline void write_be64(uint8_t* p, uint64_t v) {
    write_be32(p, static_cast<uint32_t>((v >> 32) & 0xFFFFFFFFu));
    write_be32(p + 4, static_cast<uint32_t>(v & 0xFFFFFFFFu));
}

inline void push_be16(std::vector<uint8_t>& out, uint16_t v) {
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>(v & 0xFF));
}

inline void push_be32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>(v & 0xFF));
}

inline void push_fourcc(std::vector<uint8_t>& out, const char fourcc[4]) {
    out.insert(out.end(), fourcc, fourcc + 4);
}

std::vector<uint8_t> make_box(const char fourcc[4], const std::vector<uint8_t>& payload) {
    std::vector<uint8_t> box;
    box.reserve(8 + payload.size());
    push_be32(box, static_cast<uint32_t>(8 + payload.size()));
    push_fourcc(box, fourcc);
    box.insert(box.end(), payload.begin(), payload.end());
    return box;
}

std::vector<uint8_t> make_full_box(const char fourcc[4], uint8_t version, uint32_t flags, const std::vector<uint8_t>& body) {
    std::vector<uint8_t> payload;
    payload.reserve(4 + body.size());
    push_be32(payload, (static_cast<uint32_t>(version) << 24) | (flags & 0x00FFFFFFu));
    payload.insert(payload.end(), body.begin(), body.end());
    return make_box(fourcc, payload);
}

// Recursively shifts stco / co64 chunk offsets inside a moov buffer by delta bytes
uint32_t shift_chunk_offsets_in_container(uint8_t* data, size_t size, uint64_t delta) {
    uint32_t patched = 0;
    size_t pos = 0;
    while (pos + 8 <= size) {
        uint64_t box_size = read_be32(data + pos);
        size_t hdr = 8;
        if (box_size == 1 && pos + 16 <= size) {
            box_size = read_be64(data + pos + 8);
            hdr = 16;
        } else if (box_size == 0) {
            box_size = size - pos;
        }
        if (box_size < hdr || pos + box_size > size) break;

        const char* t = reinterpret_cast<const char*>(data + pos + 4);
        if (std::memcmp(t, "stco", 4) == 0 && box_size >= hdr + 8) {
            const uint32_t count = read_be32(data + pos + hdr + 4);
            if (hdr + 8 + static_cast<uint64_t>(count) * 4 <= box_size) {
                for (uint32_t i = 0; i < count; ++i) {
                    uint8_t* ep = data + pos + hdr + 8 + i * 4;
                    write_be32(ep, static_cast<uint32_t>(read_be32(ep) + delta));
                }
                ++patched;
            }
        } else if (std::memcmp(t, "co64", 4) == 0 && box_size >= hdr + 8) {
            const uint32_t count = read_be32(data + pos + hdr + 4);
            if (hdr + 8 + static_cast<uint64_t>(count) * 8 <= box_size) {
                for (uint32_t i = 0; i < count; ++i) {
                    uint8_t* ep = data + pos + hdr + 8 + i * 8;
                    write_be64(ep, read_be64(ep) + delta);
                }
                ++patched;
            }
        } else if (
            std::memcmp(t, "moov", 4) == 0 ||
            std::memcmp(t, "trak", 4) == 0 ||
            std::memcmp(t, "mdia", 4) == 0 ||
            std::memcmp(t, "minf", 4) == 0 ||
            std::memcmp(t, "stbl", 4) == 0
        ) {
            patched += shift_chunk_offsets_in_container(data + pos + hdr, static_cast<size_t>(box_size - hdr), delta);
        }
        pos += static_cast<size_t>(box_size);
    }
    return patched;
}

/**
 * Builds an Apple QuickTime / DaVinci Resolve compliant `trak` box with `hdlr.handler_type = "tmcd"`
 * and `mdhd` timescale = nominal FPS.
 */
std::vector<uint8_t> build_tmcd_trak_box(
    uint32_t track_id,
    const IsobmffPatchConfig& cfg,
    uint64_t tmcd_sample_file_offset
) {
    const uint32_t fps = static_cast<uint32_t>(std::max(1, cfg.start_timecode.nominal_fps));
    const uint32_t duration = std::max<uint32_t>(1u, cfg.duration_frames);

    // 1. tkhd (flags=0x000003: track enabled & in movie)
    std::vector<uint8_t> tkhd_body;
    push_be32(tkhd_body, 0);        // creation_time
    push_be32(tkhd_body, 0);        // modification_time
    push_be32(tkhd_body, track_id); // track_id
    push_be32(tkhd_body, 0);        // reserved
    push_be32(tkhd_body, duration); // duration
    push_be32(tkhd_body, 0);
    push_be32(tkhd_body, 0);
    push_be16(tkhd_body, 0); // layer
    push_be16(tkhd_body, 0); // alternate_group
    push_be16(tkhd_body, 0); // volume
    push_be16(tkhd_body, 0); // reserved
    // Identity 3x3 matrix
    const uint32_t mat[9] = {0x00010000u, 0, 0, 0, 0x00010000u, 0, 0, 0, 0x40000000u};
    for (uint32_t m : mat) push_be32(tkhd_body, m);
    push_be32(tkhd_body, 0); // width
    push_be32(tkhd_body, 0); // height
    auto tkhd = make_full_box("tkhd", 0, 3, tkhd_body);

    // 2. mdhd (timescale = fps!)
    std::vector<uint8_t> mdhd_body;
    push_be32(mdhd_body, 0);        // creation_time
    push_be32(mdhd_body, 0);        // modification_time
    push_be32(mdhd_body, fps);      // timescale = nominal frame rate
    push_be32(mdhd_body, duration); // duration in frames
    push_be16(mdhd_body, 0x55C4);   // language "und"
    push_be16(mdhd_body, 0);
    auto mdhd = make_full_box("mdhd", 0, 0, mdhd_body);

    // 3. hdlr (handler_type = "tmcd")
    std::vector<uint8_t> hdlr_body;
    push_be32(hdlr_body, 0);
    push_fourcc(hdlr_body, "tmcd");
    push_be32(hdlr_body, 0);
    push_be32(hdlr_body, 0);
    push_be32(hdlr_body, 0);
    const char* name = "EmberFrost Timecode";
    hdlr_body.insert(hdlr_body.end(), name, name + std::strlen(name) + 1);
    auto hdlr = make_full_box("hdlr", 0, 0, hdlr_body);

    // 4. gmhd (gmin)
    std::vector<uint8_t> gmin_body;
    push_be16(gmin_body, 0x0040); // graphicsMode ditherCopy
    push_be16(gmin_body, 0x8000);
    push_be16(gmin_body, 0x8000);
    push_be16(gmin_body, 0x8000);
    push_be16(gmin_body, 0);
    push_be16(gmin_body, 0);
    auto gmhd = make_box("gmhd", make_full_box("gmin", 0, 0, gmin_body));

    // 5. dinf -> dref -> url (self-contained)
    std::vector<uint8_t> dref_body;
    push_be32(dref_body, 1);
    auto url_box = make_full_box("url ", 0, 1, {});
    dref_body.insert(dref_body.end(), url_box.begin(), url_box.end());
    auto dinf = make_box("dinf", make_full_box("dref", 0, 0, dref_body));

    // 6. stbl -> stsd(tmcd) + stts + stsc + stsz + stco
    std::vector<uint8_t> tmcd_entry_body;
    for (int i = 0; i < 6; ++i) tmcd_entry_body.push_back(0);
    push_be16(tmcd_entry_body, 1); // data_reference_index
    push_be32(tmcd_entry_body, 0); // reserved
    const uint32_t tc_flags = cfg.start_timecode.drop_frame ? 0x00000001u : 0x00000000u;
    push_be32(tmcd_entry_body, tc_flags);
    push_be32(tmcd_entry_body, fps); // timescale
    push_be32(tmcd_entry_body, 1);   // frame_duration
    tmcd_entry_body.push_back(static_cast<uint8_t>(std::min<uint32_t>(fps, 255u))); // number_of_frames
    tmcd_entry_body.push_back(0); // reserved24
    // Optional reel name sub-atom
    if (!cfg.reel_name.empty()) {
        std::vector<uint8_t> name_body;
        push_be16(name_body, static_cast<uint16_t>(cfg.reel_name.size()));
        push_be16(name_body, 0x0000);
        name_body.insert(name_body.end(), cfg.reel_name.begin(), cfg.reel_name.end());
        auto name_box = make_box("name", name_body);
        tmcd_entry_body.insert(tmcd_entry_body.end(), name_box.begin(), name_box.end());
    }
    auto tmcd_entry = make_box("tmcd", tmcd_entry_body);
    std::vector<uint8_t> stsd_body;
    push_be32(stsd_body, 1);
    stsd_body.insert(stsd_body.end(), tmcd_entry.begin(), tmcd_entry.end());
    auto stsd = make_full_box("stsd", 0, 0, stsd_body);

    std::vector<uint8_t> stts_body;
    push_be32(stts_body, 1);
    push_be32(stts_body, 1);
    push_be32(stts_body, duration);
    auto stts = make_full_box("stts", 0, 0, stts_body);

    std::vector<uint8_t> stsc_body;
    push_be32(stsc_body, 1);
    push_be32(stsc_body, 1);
    push_be32(stsc_body, 1);
    push_be32(stsc_body, 1);
    auto stsc = make_full_box("stsc", 0, 0, stsc_body);

    std::vector<uint8_t> stsz_body;
    push_be32(stsz_body, 4); // 4-byte 32-bit big-endian start frame number
    push_be32(stsz_body, 1);
    auto stsz = make_full_box("stsz", 0, 0, stsz_body);

    std::vector<uint8_t> stco;
    if (tmcd_sample_file_offset > static_cast<uint64_t>(std::numeric_limits<uint32_t>::max())) {
        std::vector<uint8_t> co64_body;
        push_be32(co64_body, 1);
        push_be32(co64_body, static_cast<uint32_t>((tmcd_sample_file_offset >> 32) & 0xFFFFFFFFu));
        push_be32(co64_body, static_cast<uint32_t>(tmcd_sample_file_offset & 0xFFFFFFFFu));
        stco = make_full_box("co64", 0, 0, co64_body);
    } else {
        std::vector<uint8_t> stco_body;
        push_be32(stco_body, 1);
        push_be32(stco_body, static_cast<uint32_t>(tmcd_sample_file_offset));
        stco = make_full_box("stco", 0, 0, stco_body);
    }

    std::vector<uint8_t> stbl_payload;
    for (const auto* b : {&stsd, &stts, &stsc, &stsz, &stco}) {
        stbl_payload.insert(stbl_payload.end(), b->begin(), b->end());
    }
    auto stbl = make_box("stbl", stbl_payload);

    std::vector<uint8_t> minf_payload;
    for (const auto* b : {&gmhd, &dinf, &stbl}) {
        minf_payload.insert(minf_payload.end(), b->begin(), b->end());
    }
    auto minf = make_box("minf", minf_payload);

    std::vector<uint8_t> mdia_payload;
    for (const auto* b : {&mdhd, &hdlr, &minf}) {
        mdia_payload.insert(mdia_payload.end(), b->begin(), b->end());
    }
    auto mdia = make_box("mdia", mdia_payload);

    std::vector<uint8_t> trak_payload;
    trak_payload.insert(trak_payload.end(), tkhd.begin(), tkhd.end());
    trak_payload.insert(trak_payload.end(), mdia.begin(), mdia.end());
    return make_box("trak", trak_payload);
}

std::vector<uint8_t> build_udta_metadata_box(const IsobmffPatchConfig& cfg) {
    std::string payload_str = "{\"tc\":\"" + cfg.start_timecode.format() + "\",\"reel\":\"" + cfg.reel_name + "\"";
    if (!cfg.camera_metadata_json.empty()) {
        payload_str += ",\"meta\":" + cfg.camera_metadata_json;
    }
    if (!cfg.markers.empty()) {
        payload_str += ",\"markers\":[";
        for (size_t i = 0; i < cfg.markers.size(); ++i) {
            if (i > 0) payload_str += ",";
            payload_str += "{\"ms\":" + std::to_string(cfg.markers[i].timestamp_ms) +
                           ",\"label\":\"" + cfg.markers[i].label + "\"}";
        }
        payload_str += "]";
    }
    payload_str += "}";

    std::vector<uint8_t> efmd_bytes(payload_str.begin(), payload_str.end());
    auto efmd = make_box("EFMD", efmd_bytes);
    return make_box("udta", efmd);
}

} // namespace

IsobmffPatchResult patch_isobmff_with_tmcd_and_markers(
    const uint8_t* mp4_bytes,
    size_t mp4_size,
    const IsobmffPatchConfig& config
) {
    IsobmffPatchResult result;
    if (mp4_bytes == nullptr || mp4_size < 16) {
        return result;
    }

    // Locate top-level `moov` and `mdat` boxes
    size_t moov_pos = 0, moov_size = 0;
    size_t mdat_pos = 0;
    bool found_moov = false, found_mdat = false;
    size_t pos = 0;
    while (pos + 8 <= mp4_size) {
        uint64_t bsize = read_be32(mp4_bytes + pos);
        if (bsize == 1 && pos + 16 <= mp4_size) {
            bsize = read_be64(mp4_bytes + pos + 8);
        } else if (bsize == 0) {
            bsize = mp4_size - pos;
        }
        if (bsize < 8 || pos + bsize > mp4_size) break;
        const char* t = reinterpret_cast<const char*>(mp4_bytes + pos + 4);
        if (std::memcmp(t, "moov", 4) == 0) {
            moov_pos = pos;
            moov_size = static_cast<size_t>(bsize);
            found_moov = true;
        } else if (std::memcmp(t, "mdat", 4) == 0 && !found_mdat) {
            mdat_pos = pos;
            found_mdat = true;
        }
        pos += static_cast<size_t>(bsize);
    }

    if (!found_moov || moov_size < 8) {
        return result;
    }

    const bool moov_before_mdat = found_mdat && (moov_pos < mdat_pos);
    result.moov_preceded_mdat = moov_before_mdat;

    // Build a tiny appended mdat holding the 4-byte SMPTE start frame number so original mdat is untouched
    const uint32_t start_frame = static_cast<uint32_t>(std::max<int64_t>(0, smpte_to_frame_number(config.start_timecode)));
    std::vector<uint8_t> tc_sample_payload;
    push_be32(tc_sample_payload, start_frame);
    auto tc_mdat = make_box("mdat", tc_sample_payload); // 12 bytes total; sample payload sits at +8

    auto udta_box = build_udta_metadata_box(config);
    // Compute exact injected size first with placeholder offset=0 so final offset is 100% exact
    auto probe_trak = build_tmcd_trak_box(99, config, 0);
    const size_t moov_growth = probe_trak.size() + udta_box.size();
    const uint32_t final_tc_sample_offset = static_cast<uint32_t>(mp4_size + moov_growth + 8);
    auto tmcd_trak = build_tmcd_trak_box(99, config, final_tc_sample_offset);

    // Copy original moov and update its chunk offsets if moov precedes mdat
    std::vector<uint8_t> new_moov(mp4_bytes + moov_pos, mp4_bytes + moov_pos + moov_size);
    if (moov_before_mdat) {
        result.patched_chunk_offset_boxes = shift_chunk_offsets_in_container(
            new_moov.data(), new_moov.size(), static_cast<uint64_t>(moov_growth)
        );
    }
    new_moov.insert(new_moov.end(), tmcd_trak.begin(), tmcd_trak.end());
    new_moov.insert(new_moov.end(), udta_box.begin(), udta_box.end());
    write_be32(new_moov.data(), static_cast<uint32_t>(new_moov.size()));

    // Assemble final patched MP4: [before moov] + [new_moov] + [after moov] + [tc_mdat]
    result.patched_mp4.reserve(mp4_size + moov_growth + tc_mdat.size());
    result.patched_mp4.insert(result.patched_mp4.end(), mp4_bytes, mp4_bytes + moov_pos);
    result.patched_mp4.insert(result.patched_mp4.end(), new_moov.begin(), new_moov.end());
    result.patched_mp4.insert(result.patched_mp4.end(), mp4_bytes + moov_pos + moov_size, mp4_bytes + mp4_size);
    result.patched_mp4.insert(result.patched_mp4.end(), tc_mdat.begin(), tc_mdat.end());
    result.success = true;
    return result;
}

IsobmffStreamPatchResult patch_isobmff_file_streaming(
    const std::string& input_path,
    const std::string& output_path,
    const IsobmffPatchConfig& config
) {
    IsobmffStreamPatchResult result;
    std::ifstream in(input_path, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return result;

    const std::streamoff end_pos = in.tellg();
    if (end_pos < 16) return result;
    const uint64_t file_size = static_cast<uint64_t>(end_pos);

    // Pass 1: Scan top-level ISOBMFF box headers with seekg (zero payload buffering)
    uint64_t moov_pos = 0, moov_size = 0;
    uint64_t mdat_pos = 0;
    bool found_moov = false, found_mdat = false;
    uint64_t pos = 0;
    uint8_t hdr16[16];

    while (pos + 8 <= file_size) {
        in.seekg(static_cast<std::streamoff>(pos), std::ios::beg);
        if (!in.read(reinterpret_cast<char*>(hdr16), 8)) break;
        uint64_t bsize = read_be32(hdr16);
        if (bsize == 1 && pos + 16 <= file_size) {
            if (!in.read(reinterpret_cast<char*>(hdr16 + 8), 8)) break;
            bsize = read_be64(hdr16 + 8);
        } else if (bsize == 0) {
            bsize = file_size - pos;
        }
        if (bsize < 8 || pos + bsize > file_size) break;

        if (std::memcmp(hdr16 + 4, "moov", 4) == 0) {
            moov_pos = pos;
            moov_size = bsize;
            found_moov = true;
        } else if (std::memcmp(hdr16 + 4, "mdat", 4) == 0 && !found_mdat) {
            mdat_pos = pos;
            found_mdat = true;
        }
        pos += bsize;
    }

    // Safety cap on moov metadata box itself (64 MB); mdat can be arbitrarily large (multi-GB)
    constexpr uint64_t kMaxMoovBytes = 64ull * 1024ull * 1024ull;
    if (!found_moov || moov_size < 8 || moov_size > kMaxMoovBytes) {
        return result;
    }

    const bool moov_before_mdat = found_mdat && (moov_pos < mdat_pos);
    result.moov_preceded_mdat = moov_before_mdat;

    // Load ONLY the small moov box into RAM
    std::vector<uint8_t> new_moov(static_cast<size_t>(moov_size));
    in.seekg(static_cast<std::streamoff>(moov_pos), std::ios::beg);
    if (!in.read(reinterpret_cast<char*>(new_moov.data()), static_cast<std::streamsize>(moov_size))) {
        return result;
    }

    const uint32_t start_frame = static_cast<uint32_t>(std::max<int64_t>(0, smpte_to_frame_number(config.start_timecode)));
    std::vector<uint8_t> tc_sample_payload;
    push_be32(tc_sample_payload, start_frame);
    auto tc_mdat = make_box("mdat", tc_sample_payload);

    auto udta_box = build_udta_metadata_box(config);
    // Probe with estimated offset (accounts for stco vs co64 4-byte delta if > 4GB)
    const uint64_t est_offset = file_size + 1024ull;
    auto probe_trak = build_tmcd_trak_box(99, config, est_offset);
    const uint64_t moov_growth = static_cast<uint64_t>(probe_trak.size() + udta_box.size());
    const uint64_t final_tc_sample_offset = file_size + moov_growth + 8ull;
    auto tmcd_trak = build_tmcd_trak_box(99, config, final_tc_sample_offset);
    // Re-adjust once if boundary crossed 4 GiB between estimate and final
    if (tmcd_trak.size() != probe_trak.size()) {
        const uint64_t exact_growth = static_cast<uint64_t>(tmcd_trak.size() + udta_box.size());
        tmcd_trak = build_tmcd_trak_box(99, config, file_size + exact_growth + 8ull);
    }

    const uint64_t actual_growth = static_cast<uint64_t>(tmcd_trak.size() + udta_box.size());
    if (moov_before_mdat) {
        result.patched_chunk_offset_boxes = shift_chunk_offsets_in_container(
            new_moov.data(), new_moov.size(), actual_growth
        );
    }
    new_moov.insert(new_moov.end(), tmcd_trak.begin(), tmcd_trak.end());
    new_moov.insert(new_moov.end(), udta_box.begin(), udta_box.end());
    write_be32(new_moov.data(), static_cast<uint32_t>(new_moov.size()));

    // Pass 2: Stream-copy [0, moov_pos), write new_moov, stream-copy [moov_pos+moov_size, file_size), append tc_mdat
    std::ofstream out(output_path, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) return result;

    constexpr size_t kChunkBytes = 256 * 1024; // Fixed 256 KB buffer -> bounded RAM regardless of file size
    std::vector<uint8_t> copy_buf(kChunkBytes);

    auto stream_copy_range = [&](uint64_t start_off, uint64_t length) -> bool {
        if (length == 0) return true;
        in.seekg(static_cast<std::streamoff>(start_off), std::ios::beg);
        uint64_t remaining = length;
        while (remaining > 0) {
            const size_t to_read = static_cast<size_t>(std::min<uint64_t>(remaining, copy_buf.size()));
            if (!in.read(reinterpret_cast<char*>(copy_buf.data()), static_cast<std::streamsize>(to_read))) {
                return false;
            }
            if (!out.write(reinterpret_cast<const char*>(copy_buf.data()), static_cast<std::streamsize>(to_read))) {
                return false;
            }
            remaining -= to_read;
        }
        return true;
    };

    if (!stream_copy_range(0, moov_pos)) return result;
    if (!out.write(reinterpret_cast<const char*>(new_moov.data()), static_cast<std::streamsize>(new_moov.size()))) return result;
    const uint64_t after_moov = moov_pos + moov_size;
    if (!stream_copy_range(after_moov, file_size - after_moov)) return result;
    if (!out.write(reinterpret_cast<const char*>(tc_mdat.data()), static_cast<std::streamsize>(tc_mdat.size()))) return result;
    out.flush();
    if (!out.good()) return result;

    result.output_bytes_written = file_size + actual_growth + static_cast<uint64_t>(tc_mdat.size());
    result.success = true;
    return result;
}

} // namespace emberfrost
