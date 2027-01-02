#include <jni.h>

#include "alignment/gyro_integrator.hpp"
#include "alignment/intrinsics.hpp"
#include "alignment/rolling_shutter.hpp"
#include "alignment/tile_aligner.hpp"
#include "bayer/bayer_kernel_merge.hpp"
#include "bayer/dark_frame_sub.hpp"
#include "bayer/hot_pixel_filter.hpp"
#include "bayer/malvar_demosaic.hpp"
#include "color/color_calibration.hpp"
#include "color/lateral_ca.hpp"
#include "color/oklab_lut.hpp"
#include "darkroom/darkroom_color_ops.hpp"
#include "darkroom/patchmatch_heal.hpp"
#include "video/isobmff_muxer_patcher.hpp"
#include "video/audio_dsp.hpp"
#include "nature/panorama_stitcher.h"
#include "color/camera_dng_profile.h"
#include "search/neon_vector_search.h"
#include "video/smpte_timecode.hpp"
#include "hdr/radiance_merge.hpp"
#include "hdr/raw_linearize.hpp"
#include "math/guided_filter.hpp"
#include "nature/focus_stack.hpp"
#include "nature/virtual_gnd.hpp"
#include "nature/virtual_nd.hpp"
#include "jni/computational_bridge.hpp"

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <limits>
#include <string>
#include <vector>

namespace {

constexpr jint kMinLutSize = 2;
constexpr jint kMaxLutSize = 129; // Matches Lut3D::parse_cube to prevent OOM abort under -fno-exceptions
constexpr jint kMaxImageDim = 16384;

bool is_valid_lut_size(jint lut_size) {
    return lut_size >= kMinLutSize && lut_size <= kMaxLutSize;
}

bool is_valid_image_dims(jint width, jint height) {
    return width > 0 && height > 0 && width <= kMaxImageDim && height <= kMaxImageDim;
}

// Overflow-safe 64-bit exact element count check: actual_len == width * height * channels
bool validate_image_buffer(jint width, jint height, jint channels, jsize actual_len) {
    if (!is_valid_image_dims(width, height) || channels <= 0 || actual_len <= 0) {
        return false;
    }
    const uint64_t w64 = static_cast<uint64_t>(width);
    const uint64_t h64 = static_cast<uint64_t>(height);
    const uint64_t c64 = static_cast<uint64_t>(channels);
    if (w64 > (std::numeric_limits<uint64_t>::max() / c64) / h64) {
        return false;
    }
    return (w64 * h64 * c64) == static_cast<uint64_t>(actual_len);
}

emberfrost::BayerPattern decode_bayer_pattern(jint pattern_id) {
    switch (pattern_id) {
        case 1: return emberfrost::BayerPattern::GRBG;
        case 2: return emberfrost::BayerPattern::GBRG;
        case 3: return emberfrost::BayerPattern::BGGR;
        default: return emberfrost::BayerPattern::RGGB;
    }
}

std::vector<emberfrost::GyroSample> unpack_gyro(JNIEnv* env, jdoubleArray arr) {
    std::vector<emberfrost::GyroSample> samples;
    if (arr == nullptr) return samples;
    const jsize len = env->GetArrayLength(arr);
    if (len < 4 || (len % 4) != 0) return samples;
    const jsize count = len / 4;

    std::vector<jdouble> buf(static_cast<size_t>(len));
    env->GetDoubleArrayRegion(arr, 0, len, buf.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return {};
    }

    samples.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        samples.push_back(emberfrost::GyroSample{
            buf[static_cast<size_t>(i) * 4 + 0],
            buf[static_cast<size_t>(i) * 4 + 1],
            buf[static_cast<size_t>(i) * 4 + 2],
            buf[static_cast<size_t>(i) * 4 + 3]
        });
    }
    return samples;
}

jfloatArray make_float_array(JNIEnv* env, const std::vector<float>& vec) {
    if (vec.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
        return nullptr;
    }
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(vec.size()));
    if (out != nullptr && !vec.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(vec.size()), vec.data());
    }
    return out;
}

jshortArray make_short_array_from_u16(JNIEnv* env, const std::vector<uint16_t>& vec) {
    if (vec.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
        return nullptr;
    }
    jshortArray out = env->NewShortArray(static_cast<jsize>(vec.size()));
    if (out != nullptr && !vec.empty()) {
        env->SetShortArrayRegion(
            out, 0, static_cast<jsize>(vec.size()),
            reinterpret_cast<const jshort*>(vec.data())
        );
    }
    return out;
}

bool copy_jfloat_array(JNIEnv* env, jfloatArray arr, std::vector<float>& dst) {
    if (arr == nullptr) return false;
    const jsize len = env->GetArrayLength(arr);
    if (len < 0) return false;
    dst.resize(static_cast<size_t>(len));
    if (len > 0) {
        env->GetFloatArrayRegion(arr, 0, len, dst.data());
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
    }
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_engineVersion(
    JNIEnv* env,
    jobject /* thiz */
) {
#if defined(__ARM_NEON) || defined(__aarch64__)
    const char* banner = "Emberfrost Native Core 0.5.0 (C++20 + ARM NEON)";
#else
    const char* banner = "Emberfrost Native Core 0.5.0 (C++20 x86_64/Scalar)";
#endif
    return env->NewStringUTF(banner);
}

JNIEXPORT jdoubleArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_integrateGyroQuaternion(
    JNIEnv* env,
    jobject /* thiz */,
    jdoubleArray gyroSamplesFlat,
    jdouble tASec,
    jdouble tBSec
) {
    const auto samples = unpack_gyro(env, gyroSamplesFlat);
    const auto q = emberfrost::GyroIntegrator::integrate(samples, tASec, tBSec);
    const double out[4] = {q.w, q.x, q.y, q.z};
    jdoubleArray res = env->NewDoubleArray(4);
    if (res != nullptr) {
        env->SetDoubleArrayRegion(res, 0, 4, out);
    }
    return res;
}

JNIEXPORT jdouble JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_integrateShakeAngle(
    JNIEnv* env,
    jobject /* thiz */,
    jdoubleArray gyroSamplesFlat,
    jdouble tStartSec,
    jdouble tEndSec
) {
    const auto samples = unpack_gyro(env, gyroSamplesFlat);
    return emberfrost::GyroIntegrator::integrate_shake_angle(samples, tStartSec, tEndSec);
}

JNIEXPORT jshortArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_bakeReinhardLutRgba16f(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray srcRgb8,
    jint srcW,
    jint srcH,
    jbyteArray refRgb8,
    jint refW,
    jint refH,
    jint lutSize,
    jfloat strength
) {
    if (srcRgb8 == nullptr || refRgb8 == nullptr || !is_valid_lut_size(lutSize)) {
        return nullptr;
    }

    const jsize src_len = env->GetArrayLength(srcRgb8);
    const jsize ref_len = env->GetArrayLength(refRgb8);
    if (!validate_image_buffer(srcW, srcH, 3, src_len) ||
        !validate_image_buffer(refW, refH, 3, ref_len)) {
        return nullptr;
    }

    std::vector<uint8_t> src_buf(static_cast<size_t>(src_len));
    std::vector<uint8_t> ref_buf(static_cast<size_t>(ref_len));
    env->GetByteArrayRegion(srcRgb8, 0, src_len, reinterpret_cast<jbyte*>(src_buf.data()));
    env->GetByteArrayRegion(refRgb8, 0, ref_len, reinterpret_cast<jbyte*>(ref_buf.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    const auto src_m = emberfrost::compute_oklab_moments_srgb8(src_buf.data(), srcW, srcH);
    const auto ref_m = emberfrost::compute_oklab_moments_srgb8(ref_buf.data(), refW, refH);
    const auto lut = emberfrost::Lut3D::bake_reinhard_look_dna(src_m, ref_m, lutSize, strength);
    return make_short_array_from_u16(env, lut.to_rgba16f());
}

JNIEXPORT jshortArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_createIdentityLutRgba16f(
    JNIEnv* env,
    jobject /* thiz */,
    jint lutSize
) {
    if (!is_valid_lut_size(lutSize)) {
        return nullptr;
    }
    const auto lut = emberfrost::Lut3D::identity(lutSize);
    return make_short_array_from_u16(env, lut.to_rgba16f());
}

JNIEXPORT jshortArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_parseCubeLutRgba16f(
    JNIEnv* env,
    jobject /* thiz */,
    jstring cubeText,
    jintArray outSize
) {
    if (cubeText == nullptr) return nullptr;
    const char* chars = env->GetStringUTFChars(cubeText, nullptr);
    if (chars == nullptr) return nullptr;
    const std::string text(chars);
    env->ReleaseStringUTFChars(cubeText, chars);

    emberfrost::Lut3D lut;
    if (!emberfrost::Lut3D::parse_cube(text, lut) || !is_valid_lut_size(lut.size)) {
        return nullptr;
    }
    if (outSize != nullptr && env->GetArrayLength(outSize) >= 1) {
        const jint sz = lut.size;
        env->SetIntArrayRegion(outSize, 0, 1, &sz);
    }
    return make_short_array_from_u16(env, lut.to_rgba16f());
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_kelvinTintToWbGains(
    JNIEnv* env,
    jobject /* thiz */,
    jfloat kelvin,
    jfloat tint
) {
    const auto gains = emberfrost::kelvin_tint_to_wb_gains(kelvin, tint);
    return make_float_array(env, {gains[0], gains[1], gains[2], gains[3]});
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_linearizeRaw16(
    JNIEnv* env,
    jobject /* thiz */,
    jshortArray rawCfa16,
    jint width,
    jint height,
    jint bayerPattern,
    jfloatArray blackLevel4,
    jfloat whiteLevel,
    jfloatArray lscGains4,
    jint lscW,
    jint lscH
) {
    if (rawCfa16 == nullptr || blackLevel4 == nullptr) return nullptr;
    const jsize raw_len = env->GetArrayLength(rawCfa16);
    if (!validate_image_buffer(width, height, 1, raw_len) || env->GetArrayLength(blackLevel4) != 4) {
        return nullptr;
    }

    std::vector<uint16_t> raw_u16(static_cast<size_t>(raw_len));
    env->GetShortArrayRegion(rawCfa16, 0, raw_len, reinterpret_cast<jshort*>(raw_u16.data()));
    jfloat bl[4];
    env->GetFloatArrayRegion(blackLevel4, 0, 4, bl);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    emberfrost::LensShadingMap lsc_map;
    bool has_lsc = false;
    if (lscGains4 != nullptr && lscW > 0 && lscH > 0) {
        const jsize lsc_len = env->GetArrayLength(lscGains4);
        if (validate_image_buffer(lscW, lscH, 4, lsc_len)) {
            lsc_map.width = lscW;
            lsc_map.height = lscH;
            if (copy_jfloat_array(env, lscGains4, lsc_map.gains)) {
                has_lsc = true;
            }
        }
    }

    emberfrost::RawLinearizeParams params;
    params.pattern = decode_bayer_pattern(bayerPattern);
    params.black_level = {bl[0], bl[1], bl[2], bl[3]};
    params.white_level = whiteLevel;
    params.lsc = has_lsc ? &lsc_map : nullptr;

    return make_float_array(env, emberfrost::linearize_raw16(raw_u16.data(), width, height, params));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_suppressBayerHotPixels(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray linearCfa,
    jint width,
    jint height,
    jint bayerPattern,
    jfloat impulseThreshold,
    jfloat ratioThreshold
) {
    if (linearCfa == nullptr || !validate_image_buffer(width, height, 1, env->GetArrayLength(linearCfa))) {
        return nullptr;
    }
    std::vector<float> cfa;
    if (!copy_jfloat_array(env, linearCfa, cfa)) return nullptr;

    emberfrost::HotPixelFilterConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.pattern = decode_bayer_pattern(bayerPattern);
    cfg.impulse_threshold = impulseThreshold;
    cfg.ratio_threshold = ratioThreshold;

    return make_float_array(env, emberfrost::suppress_bayer_hot_pixels(cfa.data(), cfg));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_subtractMatchedDarkFrame(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray lightCfa,
    jfloatArray darkCfa,
    jint width,
    jint height,
    jint bayerPattern,
    jint lightIso,
    jint darkIso,
    jlong lightExposureNs,
    jlong darkExposureNs,
    jfloat lightTempC,
    jfloat darkTempC,
    jintArray outStatus
) {
    if (lightCfa == nullptr || darkCfa == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 1, env->GetArrayLength(lightCfa)) ||
        !validate_image_buffer(width, height, 1, env->GetArrayLength(darkCfa))) {
        return nullptr;
    }
    std::vector<float> light_vec, dark_vec;
    if (!copy_jfloat_array(env, lightCfa, light_vec) || !copy_jfloat_array(env, darkCfa, dark_vec)) {
        return nullptr;
    }

    emberfrost::DarkFrameMetadata lm{width, height, lightIso, static_cast<int64_t>(lightExposureNs), lightTempC};
    emberfrost::DarkFrameMetadata dm{width, height, darkIso, static_cast<int64_t>(darkExposureNs), darkTempC};
    emberfrost::DarkFrameCalibrationConfig cfg;
    cfg.pattern = decode_bayer_pattern(bayerPattern);

    const auto res = emberfrost::subtract_dark_frame_bayer(light_vec.data(), dark_vec.data(), lm, dm, cfg);
    if (outStatus != nullptr && env->GetArrayLength(outStatus) >= 1) {
        const jint status_code = static_cast<jint>(res.status);
        env->SetIntArrayRegion(outStatus, 0, 1, &status_code);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    if (res.status != emberfrost::DarkFrameMatchStatus::MATCHED) {
        return nullptr;
    }
    return make_float_array(env, res.calibrated_cfa);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_demosaicMalvarHeCutler(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray linearCfa,
    jint width,
    jint height,
    jint bayerPattern
) {
    if (linearCfa == nullptr || !validate_image_buffer(width, height, 1, env->GetArrayLength(linearCfa))) {
        return nullptr;
    }
    std::vector<float> cfa;
    if (!copy_jfloat_array(env, linearCfa, cfa)) return nullptr;
    return make_float_array(env, emberfrost::demosaic_malvar_he_cutler(cfa.data(), width, height, decode_bayer_pattern(bayerPattern)));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_applyCameraColorCalibration(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray linearRgb,
    jint width,
    jint height,
    jfloatArray wbGains4,
    jfloatArray ccm3x3RowMajor,
    jfloat exposureGain
) {
    if (linearRgb == nullptr || wbGains4 == nullptr || ccm3x3RowMajor == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 3, env->GetArrayLength(linearRgb)) ||
        env->GetArrayLength(wbGains4) != 4 || env->GetArrayLength(ccm3x3RowMajor) != 9) {
        return nullptr;
    }
    std::vector<float> rgb, wb, ccm_f;
    if (!copy_jfloat_array(env, linearRgb, rgb) ||
        !copy_jfloat_array(env, wbGains4, wb) ||
        !copy_jfloat_array(env, ccm3x3RowMajor, ccm_f)) {
        return nullptr;
    }

    emberfrost::CameraColorCalibration cal;
    cal.wb_gains = {wb[0], wb[1], wb[2], wb[3]};
    for (int i = 0; i < 9; ++i) {
        cal.ccm.m[static_cast<size_t>(i)] = static_cast<double>(ccm_f[static_cast<size_t>(i)]);
    }
    cal.exposure_gain = exposureGain;
    return make_float_array(env, emberfrost::apply_camera_color_calibration(rgb.data(), width, height, cal));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_correctLateralCa(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray linearRgb,
    jint width,
    jint height,
    jfloat redK1,
    jfloat redK2,
    jfloat blueK1,
    jfloat blueK2
) {
    if (linearRgb == nullptr || !validate_image_buffer(width, height, 3, env->GetArrayLength(linearRgb))) {
        return nullptr;
    }
    std::vector<float> rgb;
    if (!copy_jfloat_array(env, linearRgb, rgb)) return nullptr;

    emberfrost::LateralCaConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.red_k1 = redK1;
    cfg.red_k2 = redK2;
    cfg.blue_k1 = blueK1;
    cfg.blue_k2 = blueK2;
    return make_float_array(env, emberfrost::correct_lateral_chromatic_aberration(rgb.data(), cfg));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_blendSemanticVirtualGnd(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray shortRgb,
    jfloatArray longRgb,
    jint width,
    jint height,
    jfloatArray skyMask,
    jint maskW,
    jint maskH,
    jfloat evSkyTrim
) {
    if (shortRgb == nullptr || longRgb == nullptr || skyMask == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 3, env->GetArrayLength(shortRgb)) ||
        !validate_image_buffer(width, height, 3, env->GetArrayLength(longRgb)) ||
        !validate_image_buffer(maskW, maskH, 1, env->GetArrayLength(skyMask))) {
        return nullptr;
    }
    std::vector<float> s_rgb, l_rgb, mask;
    if (!copy_jfloat_array(env, shortRgb, s_rgb) ||
        !copy_jfloat_array(env, longRgb, l_rgb) ||
        !copy_jfloat_array(env, skyMask, mask)) {
        return nullptr;
    }

    emberfrost::VirtualGndConfig cfg;
    cfg.width = width;
    cfg.height = height;
    cfg.mask_width = maskW;
    cfg.mask_height = maskH;
    cfg.ev_sky_trim = evSkyTrim;
    return make_float_array(env, emberfrost::blend_semantic_virtual_gnd(s_rgb.data(), l_rgb.data(), mask.data(), cfg));
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_radianceMerge(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedFrames,
    jint frameCount,
    jint width,
    jint height,
    jint channels,
    jint bayerPattern,
    jdoubleArray exposureSec,
    jdoubleArray isos,
    jfloat noiseScale,
    jfloat noiseOffset,
    jint referenceIndex,
    jfloat kMot,
    jboolean enableGhostRejection
) {
    if (stackedFrames == nullptr || exposureSec == nullptr || isos == nullptr || frameCount <= 0) return nullptr;
    if (channels != 1 && channels != 3) return nullptr;
    if (!validate_image_buffer(width, height, channels * frameCount, env->GetArrayLength(stackedFrames))) return nullptr;
    if (env->GetArrayLength(exposureSec) < frameCount || env->GetArrayLength(isos) < frameCount) return nullptr;

    std::vector<float> frames;
    if (!copy_jfloat_array(env, stackedFrames, frames)) return nullptr;
    std::vector<double> exp_v(static_cast<size_t>(frameCount));
    std::vector<double> iso_v(static_cast<size_t>(frameCount));
    env->GetDoubleArrayRegion(exposureSec, 0, frameCount, exp_v.data());
    env->GetDoubleArrayRegion(isos, 0, frameCount, iso_v.data());
    if (env->ExceptionCheck()) { env->ExceptionClear(); return nullptr; }

    auto merged = emberfrost::bridge_radiance_merge(
        frames.data(), frameCount, width, height, channels, bayerPattern,
        exp_v.data(), iso_v.data(), noiseScale, noiseOffset,
        referenceIndex, kMot, enableGhostRejection == JNI_TRUE
    );
    return merged.empty() ? nullptr : make_float_array(env, merged);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_tileAlign(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray refLuma,
    jbyteArray targetLuma,
    jint width,
    jint height,
    jint numLevels,
    jint tileSize,
    jint searchRadius,
    jfloat maxMotionPx
) {
    if (refLuma == nullptr || targetLuma == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 1, env->GetArrayLength(refLuma)) ||
        !validate_image_buffer(width, height, 1, env->GetArrayLength(targetLuma))) return nullptr;
    const jsize n = env->GetArrayLength(refLuma);
    std::vector<uint8_t> ref_b(static_cast<size_t>(n));
    std::vector<uint8_t> tgt_b(static_cast<size_t>(n));
    env->GetByteArrayRegion(refLuma, 0, n, reinterpret_cast<jbyte*>(ref_b.data()));
    env->GetByteArrayRegion(targetLuma, 0, n, reinterpret_cast<jbyte*>(tgt_b.data()));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return nullptr; }

    auto flow = emberfrost::bridge_tile_align(
        ref_b.data(), tgt_b.data(), width, height, numLevels, tileSize, searchRadius, maxMotionPx
    );
    return flow.empty() ? nullptr : make_float_array(env, flow);
}

JNIEXPORT jdoubleArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_rollingShutterStrips(
    JNIEnv* env,
    jobject /* thiz */,
    jdouble fx,
    jdouble fy,
    jdouble cx,
    jdouble cy,
    jdoubleArray gyroSamplesFlat,
    jdouble tRefStartSec,
    jdouble tTargetStartSec,
    jdouble tReadoutSec,
    jint frameHeightPx,
    jint numStrips
) {
    std::vector<double> gyro;
    int sample_count = 0;
    if (gyroSamplesFlat != nullptr) {
        const jsize len = env->GetArrayLength(gyroSamplesFlat);
        if (len >= 4 && (len % 4) == 0) {
            gyro.resize(static_cast<size_t>(len));
            env->GetDoubleArrayRegion(gyroSamplesFlat, 0, len, gyro.data());
            if (env->ExceptionCheck()) { env->ExceptionClear(); return nullptr; }
            sample_count = static_cast<int>(len / 4);
        }
    }
    auto homos = emberfrost::bridge_rolling_shutter_strips(
        fx, fy, cx, cy, gyro.empty() ? nullptr : gyro.data(), sample_count,
        tRefStartSec, tTargetStartSec, tReadoutSec, frameHeightPx, numStrips
    );
    if (homos.empty()) return nullptr;
    jdoubleArray out = env->NewDoubleArray(static_cast<jsize>(homos.size()));
    if (out != nullptr) {
        env->SetDoubleArrayRegion(out, 0, static_cast<jsize>(homos.size()), homos.data());
    }
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_focusStack(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedRgbFrames,
    jint frameCount,
    jint width,
    jint height,
    jint pyramidLevels,
    jfloat betaF,
    jboolean compensateBreathing
) {
    if (stackedRgbFrames == nullptr || frameCount <= 0) return nullptr;
    if (!validate_image_buffer(width, height, 3 * frameCount, env->GetArrayLength(stackedRgbFrames))) return nullptr;
    std::vector<float> frames;
    if (!copy_jfloat_array(env, stackedRgbFrames, frames)) return nullptr;
    auto fused = emberfrost::bridge_focus_stack(
        frames.data(), frameCount, width, height, pyramidLevels, betaF, compensateBreathing == JNI_TRUE
    );
    return fused.empty() ? nullptr : make_float_array(env, fused);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_virtualNd(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedRgbFrames,
    jint frameCount,
    jint width,
    jint height,
    jfloatArray waterMask,
    jfloatArray skyMask,
    jint subSteps,
    jboolean peakSplashFreeze,
    jintArray outPeakSplashIndex
) {
    if (stackedRgbFrames == nullptr || frameCount <= 0) return nullptr;
    if (!validate_image_buffer(width, height, 3 * frameCount, env->GetArrayLength(stackedRgbFrames))) return nullptr;
    std::vector<float> frames;
    if (!copy_jfloat_array(env, stackedRgbFrames, frames)) return nullptr;

    std::vector<float> water, sky;
    const float* water_ptr = nullptr;
    const float* sky_ptr = nullptr;
    if (waterMask != nullptr && validate_image_buffer(width, height, 1, env->GetArrayLength(waterMask))) {
        if (copy_jfloat_array(env, waterMask, water)) water_ptr = water.data();
    }
    if (skyMask != nullptr && validate_image_buffer(width, height, 1, env->GetArrayLength(skyMask))) {
        if (copy_jfloat_array(env, skyMask, sky)) sky_ptr = sky.data();
    }

    int peak_idx = 0;
    auto merged = emberfrost::bridge_virtual_nd(
        frames.data(), frameCount, width, height, water_ptr, sky_ptr,
        subSteps, peakSplashFreeze == JNI_TRUE, &peak_idx
    );
    if (outPeakSplashIndex != nullptr && env->GetArrayLength(outPeakSplashIndex) >= 1) {
        const jint v = static_cast<jint>(peak_idx);
        env->SetIntArrayRegion(outPeakSplashIndex, 0, 1, &v);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    return merged.empty() ? nullptr : make_float_array(env, merged);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_bayerKernelMerge(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedCfaFrames,
    jint frameCount,
    jint width,
    jint height,
    jint bayerPattern,
    jint referenceIndex,
    jfloatArray frameShiftsXy,
    jfloat kBase,
    jfloat cA,
    jfloat robustSigma
) {
    if (stackedCfaFrames == nullptr || frameCount <= 0) return nullptr;
    if (!validate_image_buffer(width, height, frameCount, env->GetArrayLength(stackedCfaFrames))) return nullptr;
    std::vector<float> cfas;
    if (!copy_jfloat_array(env, stackedCfaFrames, cfas)) return nullptr;

    std::vector<float> shifts;
    const float* shifts_ptr = nullptr;
    if (frameShiftsXy != nullptr && env->GetArrayLength(frameShiftsXy) >= frameCount * 2) {
        if (copy_jfloat_array(env, frameShiftsXy, shifts)) shifts_ptr = shifts.data();
    }
    auto rgb = emberfrost::bridge_bayer_kernel_merge(
        cfas.data(), frameCount, width, height, bayerPattern, referenceIndex,
        shifts_ptr, kBase, cA, robustSigma
    );
    return rgb.empty() ? nullptr : make_float_array(env, rgb);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_guidedFilter(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray guideLuma,
    jint width,
    jint height,
    jfloatArray maskRaw,
    jint maskW,
    jint maskH,
    jint radius,
    jfloat eps
) {
    if (guideLuma == nullptr || maskRaw == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 1, env->GetArrayLength(guideLuma)) ||
        !validate_image_buffer(maskW, maskH, 1, env->GetArrayLength(maskRaw))) return nullptr;
    std::vector<float> guide, mask;
    if (!copy_jfloat_array(env, guideLuma, guide) || !copy_jfloat_array(env, maskRaw, mask)) return nullptr;
    auto refined = emberfrost::bridge_guided_filter(guide.data(), width, height, mask.data(), maskW, maskH, radius, eps);
    return refined.empty() ? nullptr : make_float_array(env, refined);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_superResolve2x(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedRgbFrames,
    jint frameCount,
    jint width,
    jint height,
    jfloatArray frameShiftsXy,
    jint referenceIndex,
    jintArray outAchievedFlag
) {
    if (stackedRgbFrames == nullptr || frameCount <= 0) return nullptr;
    if (!validate_image_buffer(width, height, 3 * frameCount, env->GetArrayLength(stackedRgbFrames))) return nullptr;
    std::vector<float> frames;
    if (!copy_jfloat_array(env, stackedRgbFrames, frames)) return nullptr;

    std::vector<float> shifts;
    const float* shifts_ptr = nullptr;
    if (frameShiftsXy != nullptr && env->GetArrayLength(frameShiftsXy) >= frameCount * 2) {
        if (copy_jfloat_array(env, frameShiftsXy, shifts)) shifts_ptr = shifts.data();
    }

    auto res = emberfrost::bridge_super_res_2x(
        frames.data(), frameCount, width, height, shifts_ptr, referenceIndex
    );
    if (outAchievedFlag != nullptr && env->GetArrayLength(outAchievedFlag) >= 1) {
        const jint flag = res.achieved_super_res ? 1 : 0;
        env->SetIntArrayRegion(outAchievedFlag, 0, 1, &flag);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    return res.rgb_2x.empty() ? nullptr : make_float_array(env, res.rgb_2x);
}

JNIEXPORT jshortArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_float32ToFloat16Array(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray values
) {
    if (values == nullptr) return nullptr;
    std::vector<float> src;
    if (!copy_jfloat_array(env, values, src)) return nullptr;
    std::vector<uint16_t> halfs(src.size());
    for (size_t i = 0; i < src.size(); ++i) {
        halfs[i] = emberfrost::float32_to_float16(src[i]);
    }
    return make_short_array_from_u16(env, halfs);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_float16ToFloat32Array(
    JNIEnv* env,
    jobject /* thiz */,
    jshortArray halfValues
) {
    if (halfValues == nullptr) return nullptr;
    const jsize len = env->GetArrayLength(halfValues);
    if (len < 0) return nullptr;
    std::vector<uint16_t> src(static_cast<size_t>(len));
    if (len > 0) {
        env->GetShortArrayRegion(halfValues, 0, len, reinterpret_cast<jshort*>(src.data()));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }
    }
    std::vector<float> out(src.size());
    for (size_t i = 0; i < src.size(); ++i) {
        out[i] = emberfrost::float16_to_float32(src[i]);
    }
    return make_float_array(env, out);
}

JNIEXPORT jbyteArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_patchMatchHealRgb8(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray srcRgb8,
    jbyteArray maskU8,
    jint width,
    jint height,
    jint maxSearchRadius,
    jint iterations
) {
    if (srcRgb8 == nullptr || maskU8 == nullptr) return nullptr;
    if (!validate_image_buffer(width, height, 3, env->GetArrayLength(srcRgb8)) ||
        !validate_image_buffer(width, height, 1, env->GetArrayLength(maskU8))) {
        return nullptr;
    }
    const jsize rgb_len = env->GetArrayLength(srcRgb8);
    const jsize mask_len = env->GetArrayLength(maskU8);
    std::vector<uint8_t> rgb(static_cast<size_t>(rgb_len));
    std::vector<uint8_t> mask(static_cast<size_t>(mask_len));
    env->GetByteArrayRegion(srcRgb8, 0, rgb_len, reinterpret_cast<jbyte*>(rgb.data()));
    env->GetByteArrayRegion(maskU8, 0, mask_len, reinterpret_cast<jbyte*>(mask.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    emberfrost::PatchMatchConfig cfg;
    cfg.tile_size = 256;
    cfg.max_search_radius = maxSearchRadius;
    cfg.iterations = iterations;
    auto healed = emberfrost::patchmatch_heal_rgb8(rgb.data(), mask.data(), width, height, cfg);
    if (healed.rgb8_out.empty()) return nullptr;

    jbyteArray out = env->NewByteArray(static_cast<jsize>(healed.rgb8_out.size()));
    if (out != nullptr) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(healed.rgb8_out.size()),
                                reinterpret_cast<const jbyte*>(healed.rgb8_out.data()));
    }
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_buildMonotoneCurveLut256(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray xyFlat
) {
    if (xyFlat == nullptr) return nullptr;
    std::vector<float> flat;
    if (!copy_jfloat_array(env, xyFlat, flat) || (flat.size() % 2 != 0)) return nullptr;
    std::vector<emberfrost::CurveControlPoint> pts;
    pts.reserve(flat.size() / 2);
    for (size_t i = 0; i < flat.size(); i += 2) {
        pts.push_back(emberfrost::CurveControlPoint{flat[i], flat[i + 1]});
    }
    auto lut = emberfrost::build_monotone_curve_lut_256(pts);
    std::vector<float> out(lut.begin(), lut.end());
    return make_float_array(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_formatSmpteTimecode(
    JNIEnv* env,
    jobject /* thiz */,
    jlong frameNumber,
    jint nominalFps,
    jboolean dropFrame
) {
    auto tc = emberfrost::frame_number_to_smpte(static_cast<int64_t>(frameNumber), nominalFps, dropFrame == JNI_TRUE);
    return env->NewStringUTF(tc.format().c_str());
}

JNIEXPORT jbyteArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_patchMp4WithTmcdAndMarkers(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray mp4Bytes,
    jint hours,
    jint minutes,
    jint seconds,
    jint frames,
    jint nominalFps,
    jboolean dropFrame,
    jint durationFrames,
    jstring reelName,
    jstring metadataJson
) {
    if (mp4Bytes == nullptr) return nullptr;
    const jsize len = env->GetArrayLength(mp4Bytes);
    if (len < 16) return nullptr;
    std::vector<uint8_t> src(static_cast<size_t>(len));
    env->GetByteArrayRegion(mp4Bytes, 0, len, reinterpret_cast<jbyte*>(src.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    emberfrost::IsobmffPatchConfig cfg;
    cfg.start_timecode = emberfrost::SmpteTimecode{hours, minutes, seconds, frames, nominalFps, dropFrame == JNI_TRUE};
    cfg.duration_frames = static_cast<uint32_t>(std::max<jint>(1, durationFrames));
    if (reelName != nullptr) {
        const char* r = env->GetStringUTFChars(reelName, nullptr);
        if (r != nullptr) { cfg.reel_name = r; env->ReleaseStringUTFChars(reelName, r); }
    }
    if (metadataJson != nullptr) {
        const char* m = env->GetStringUTFChars(metadataJson, nullptr);
        if (m != nullptr) { cfg.camera_metadata_json = m; env->ReleaseStringUTFChars(metadataJson, m); }
    }

    auto res = emberfrost::patch_isobmff_with_tmcd_and_markers(src.data(), src.size(), cfg);
    if (!res.success || res.patched_mp4.empty()) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(res.patched_mp4.size()));
    if (out != nullptr) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(res.patched_mp4.size()),
                                reinterpret_cast<const jbyte*>(res.patched_mp4.data()));
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_patchMp4FileStreamingWithTmcdAndMarkers(
    JNIEnv* env,
    jobject /* thiz */,
    jstring inputPath,
    jstring outputPath,
    jint hours,
    jint minutes,
    jint seconds,
    jint frames,
    jint nominalFps,
    jboolean dropFrame,
    jint durationFrames,
    jstring reelName,
    jstring metadataJson
) {
    if (inputPath == nullptr || outputPath == nullptr) return JNI_FALSE;
    const char* in_c = env->GetStringUTFChars(inputPath, nullptr);
    const char* out_c = env->GetStringUTFChars(outputPath, nullptr);
    if (in_c == nullptr || out_c == nullptr) {
        if (in_c) env->ReleaseStringUTFChars(inputPath, in_c);
        if (out_c) env->ReleaseStringUTFChars(outputPath, out_c);
        return JNI_FALSE;
    }
    std::string in_str(in_c);
    std::string out_str(out_c);
    env->ReleaseStringUTFChars(inputPath, in_c);
    env->ReleaseStringUTFChars(outputPath, out_c);

    emberfrost::IsobmffPatchConfig cfg;
    cfg.start_timecode = emberfrost::SmpteTimecode{hours, minutes, seconds, frames, nominalFps, dropFrame == JNI_TRUE};
    cfg.duration_frames = static_cast<uint32_t>(std::max<jint>(1, durationFrames));
    if (reelName != nullptr) {
        const char* r = env->GetStringUTFChars(reelName, nullptr);
        if (r != nullptr) { cfg.reel_name = r; env->ReleaseStringUTFChars(reelName, r); }
    }
    if (metadataJson != nullptr) {
        const char* m = env->GetStringUTFChars(metadataJson, nullptr);
        if (m != nullptr) { cfg.camera_metadata_json = m; env->ReleaseStringUTFChars(metadataJson, m); }
    }

    auto res = emberfrost::patch_isobmff_file_streaming(in_str, out_str, cfg);
    return res.success ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_measurePcm16VuPpm(
    JNIEnv* env,
    jobject /* thiz */,
    jshortArray pcm16,
    jint frameCount,
    jint channels,
    jfloat prevPpmL,
    jfloat prevPpmR,
    jfloat prevHoldL,
    jfloat prevHoldR,
    jint sampleRateHz
) {
    if (pcm16 == nullptr || frameCount <= 0 || (channels != 1 && channels != 2)) return nullptr;
    const int64_t required = static_cast<int64_t>(frameCount) * static_cast<int64_t>(channels);
    const jsize actual = env->GetArrayLength(pcm16);
    if (actual < required) return nullptr;

    std::vector<int16_t> buf(static_cast<size_t>(required));
    env->GetShortArrayRegion(pcm16, 0, static_cast<jsize>(required), buf.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    auto m = emberfrost::measure_pcm16_vu_ppm(
        buf.data(), static_cast<size_t>(frameCount), channels,
        prevPpmL, prevPpmR, prevHoldL, prevHoldR, sampleRateHz
    );
    std::vector<float> out = {
        m.vu_left_dbfs, m.vu_right_dbfs,
        m.ppm_left_dbfs, m.ppm_right_dbfs,
        m.peak_hold_left_dbfs, m.peak_hold_right_dbfs,
        m.clipped_left ? 1.0f : 0.0f,
        m.clipped_right ? 1.0f : 0.0f
    };
    return make_float_array(env, out);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_applyPcm16ClipGuardInPlace(
    JNIEnv* env,
    jobject /* thiz */,
    jshortArray pcm16InOut,
    jint frameCount,
    jint channels,
    jfloat ceilingDbfs,
    jint sampleRateHz
) {
    if (pcm16InOut == nullptr || frameCount <= 0 || (channels != 1 && channels != 2)) return nullptr;
    const int64_t required = static_cast<int64_t>(frameCount) * static_cast<int64_t>(channels);
    const jsize actual = env->GetArrayLength(pcm16InOut);
    if (actual < required) return nullptr;

    std::vector<int16_t> buf(static_cast<size_t>(required));
    env->GetShortArrayRegion(pcm16InOut, 0, static_cast<jsize>(required), buf.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    emberfrost::AudioClipGuardConfig cfg;
    cfg.ceiling_dbfs = ceilingDbfs;
    cfg.sample_rate_hz = sampleRateHz;
    auto res = emberfrost::apply_pcm16_clip_guard(buf.data(), static_cast<size_t>(frameCount), channels, cfg);

    env->SetShortArrayRegion(pcm16InOut, 0, static_cast<jsize>(required), buf.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    std::vector<float> out = {
        res.max_gain_reduction_db,
        res.output_peak_dbfs,
        static_cast<float>(res.samples_limited)
    };
    return make_float_array(env, out);
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_stitchPanoramaHorizontal(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray stackedRgbFrames,
    jint frameCount,
    jint frameWidth,
    jint frameHeight,
    jint maxVerticalShiftPx,
    jintArray outCanvasWH
) {
    if (stackedRgbFrames == nullptr || frameCount < 2 || frameWidth <= 0 || frameHeight <= 0) return nullptr;
    std::vector<float> flat;
    if (!copy_jfloat_array(env, stackedRgbFrames, flat)) return nullptr;
    const size_t perFrame = static_cast<size_t>(frameWidth) * frameHeight * 3u;
    if (flat.size() < perFrame * static_cast<size_t>(frameCount)) return nullptr;

    std::vector<emberfrost::nature::PanoramaFrameView> views;
    views.reserve(static_cast<size_t>(frameCount));
    for (int i = 0; i < frameCount; ++i) {
        views.push_back(emberfrost::nature::PanoramaFrameView{
            flat.data() + static_cast<size_t>(i) * perFrame,
            frameWidth,
            frameHeight
        });
    }
    auto res = emberfrost::nature::stitchPanoramaHorizontal(views, maxVerticalShiftPx);
    if (!res.ok) return nullptr;
    if (outCanvasWH != nullptr && env->GetArrayLength(outCanvasWH) >= 2) {
        jint wh[2] = {res.width, res.height};
        env->SetIntArrayRegion(outCanvasWH, 0, 2, wh);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    return make_float_array(env, res.rgb);
}

JNIEXPORT jint JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_validateRawHeaderSecurity(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray headerBytes,
    jlong totalFileBytes,
    jint declaredWidth,
    jint declaredHeight
) {
    if (headerBytes == nullptr) return 0;
    const jsize len = env->GetArrayLength(headerBytes);
    if (len < 12) return 0;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(headerBytes, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return 0;
    }
    auto audit = emberfrost::color::validateRawHeaderSecurity(
        buf.data(), buf.size(), static_cast<uint64_t>(totalFileBytes), declaredWidth, declaredHeight
    );
    return audit.allowed ? static_cast<jint>(audit.format) : 0;
}

JNIEXPORT jfloatArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_computeAdaptiveCameraMatrix(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray matrixStdA9,
    jfloatArray matrixD65_9,
    jfloat targetKelvin
) {
    if (matrixStdA9 == nullptr || matrixD65_9 == nullptr) return nullptr;
    std::vector<float> a, b;
    if (!copy_jfloat_array(env, matrixStdA9, a) || a.size() != 9u) return nullptr;
    if (!copy_jfloat_array(env, matrixD65_9, b) || b.size() != 9u) return nullptr;

    emberfrost::color::DualIlluminantDngProfile prof{};
    for (int i = 0; i < 9; ++i) {
        prof.colorMatrixStdA[i] = a[i];
        prof.colorMatrixD65[i] = b[i];
    }
    auto mat = emberfrost::color::computeIlluminantAdaptiveCameraToSrgbMatrix(prof, targetKelvin);
    std::vector<float> out(mat.begin(), mat.end());
    return make_float_array(env, out);
}

JNIEXPORT jintArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_topKCosineSearch(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray queryNormalized,
    jfloatArray databaseFlatNormalized,
    jint numItems,
    jint dim,
    jint topK,
    jfloatArray outScores
) {
    if (queryNormalized == nullptr || databaseFlatNormalized == nullptr || numItems <= 0 || dim <= 0 || topK <= 0) {
        return nullptr;
    }
    std::vector<float> q, db;
    if (!copy_jfloat_array(env, queryNormalized, q) || static_cast<int>(q.size()) != dim) return nullptr;
    if (!copy_jfloat_array(env, databaseFlatNormalized, db)) return nullptr;
    if (db.size() < static_cast<size_t>(numItems) * static_cast<size_t>(dim)) return nullptr;

    auto matches = emberfrost::search::topKCosineSearch(q.data(), db.data(), numItems, dim, topK);
    std::vector<jint> indices(matches.size());
    std::vector<jfloat> scores(matches.size());
    for (size_t i = 0; i < matches.size(); ++i) {
        indices[i] = matches[i].index;
        scores[i] = matches[i].score;
    }
    if (outScores != nullptr && env->GetArrayLength(outScores) >= static_cast<jsize>(scores.size())) {
        env->SetFloatArrayRegion(outScores, 0, static_cast<jsize>(scores.size()), scores.data());
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    jintArray idxOut = env->NewIntArray(static_cast<jsize>(indices.size()));
    if (idxOut != nullptr && !indices.empty()) {
        env->SetIntArrayRegion(idxOut, 0, static_cast<jsize>(indices.size()), indices.data());
    }
    return idxOut;
}

} // extern "C"
