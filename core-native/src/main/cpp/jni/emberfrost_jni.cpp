#include <jni.h>

#include "alignment/gyro_integrator.hpp"
#include "alignment/intrinsics.hpp"
#include "alignment/rolling_shutter.hpp"
#include "alignment/tile_aligner.hpp"
#include "color/oklab_lut.hpp"
#include "hdr/radiance_merge.hpp"
#include "hdr/raw_linearize.hpp"

#include <cstring>
#include <string>
#include <vector>

namespace {

std::vector<emberfrost::GyroSample> unpack_gyro(JNIEnv* env, jdoubleArray arr) {
    std::vector<emberfrost::GyroSample> samples;
    if (arr == nullptr) return samples;
    const jsize len = env->GetArrayLength(arr);
    const jsize count = len / 4;
    if (count <= 0) return samples;

    std::vector<jdouble> buf(static_cast<size_t>(len));
    env->GetDoubleArrayRegion(arr, 0, len, buf.data());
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

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_engineVersion(
    JNIEnv* env,
    jobject /* thiz */
) {
#if defined(__ARM_NEON) || defined(__aarch64__)
    const char* banner = "Emberfrost Native Core 0.1.0 (C++20 + ARM NEON)";
#else
    const char* banner = "Emberfrost Native Core 0.1.0 (C++20 Scalar)";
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
    if (srcRgb8 == nullptr || refRgb8 == nullptr) {
        return nullptr;
    }
    const jsize src_len = env->GetArrayLength(srcRgb8);
    const jsize ref_len = env->GetArrayLength(refRgb8);
    std::vector<uint8_t> src_buf(static_cast<size_t>(src_len));
    std::vector<uint8_t> ref_buf(static_cast<size_t>(ref_len));
    env->GetByteArrayRegion(srcRgb8, 0, src_len, reinterpret_cast<jbyte*>(src_buf.data()));
    env->GetByteArrayRegion(refRgb8, 0, ref_len, reinterpret_cast<jbyte*>(ref_buf.data()));

    const auto src_m = emberfrost::compute_oklab_moments_srgb8(src_buf.data(), srcW, srcH);
    const auto ref_m = emberfrost::compute_oklab_moments_srgb8(ref_buf.data(), refW, refH);
    const auto lut = emberfrost::Lut3D::bake_reinhard_look_dna(src_m, ref_m, lutSize, strength);
    const auto half_rgba = lut.to_rgba16f();

    jshortArray res = env->NewShortArray(static_cast<jsize>(half_rgba.size()));
    if (res != nullptr) {
        env->SetShortArrayRegion(
            res, 0, static_cast<jsize>(half_rgba.size()),
            reinterpret_cast<const jshort*>(half_rgba.data())
        );
    }
    return res;
}

JNIEXPORT jshortArray JNICALL
Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_createIdentityLutRgba16f(
    JNIEnv* env,
    jobject /* thiz */,
    jint lutSize
) {
    const auto lut = emberfrost::Lut3D::identity(lutSize);
    const auto half_rgba = lut.to_rgba16f();
    jshortArray res = env->NewShortArray(static_cast<jsize>(half_rgba.size()));
    if (res != nullptr) {
        env->SetShortArrayRegion(
            res, 0, static_cast<jsize>(half_rgba.size()),
            reinterpret_cast<const jshort*>(half_rgba.data())
        );
    }
    return res;
}

} // extern "C"
