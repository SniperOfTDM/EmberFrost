package com.sniperoftdm.emberfrost.video

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/**
 * Probes real hardware Android MediaCodec encoders returning explicit `(profile, level)` pairs
 * (preferring H.264 High/Main over Baseline, HEVC Main10 for HLG10/HDR10, AV1 Main8/Main10)
 * and `maxSupportedInstances` to verify simultaneous dual-encoder vs post-record proxy fallback.
 */
object VideoCapabilitiesProber {

    fun probeHardwareCodecs(): List<ProbedVideoCodecInfo> {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val out = ArrayList<ProbedVideoCodecInfo>()

        for (codec in VideoCodecOption.entries) {
            val matching = list.codecInfos.firstOrNull { info ->
                info.isEncoder &&
                    !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                    !info.name.startsWith("c2.android.", ignoreCase = true) &&
                    info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
            } ?: list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
            } ?: continue

            val caps = runCatching { matching.getCapabilitiesForType(codec.mimeType) }.getOrNull() ?: continue
            val pairs = caps.profileLevels.map { pl ->
                CodecProfileLevelPair(
                    profile = pl.profile,
                    level = pl.level,
                    profileLabel = describeProfile(codec, pl.profile),
                    supports10BitHdr = is10BitProfile(codec, pl.profile)
                )
            }
            val preferredSdr = selectPreferredSdrProfileLevel(codec, pairs)
            val preferredHdr = selectPreferredHdr10ProfileLevel(codec, pairs)
            val maxInstances = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                caps.maxSupportedInstances.coerceAtLeast(1)
            } else 1

            out.add(
                ProbedVideoCodecInfo(
                    codec = codec,
                    encoderName = matching.name,
                    profileLevels = pairs,
                    preferredSdrProfileLevel = preferredSdr,
                    preferredHdr10ProfileLevel = preferredHdr,
                    maxSupportedInstances = maxInstances,
                    supports10BitHdr = preferredHdr != null
                )
            )
        }
        return out
    }

    /** Pure JVM-testable selection preferring H.264 High > Main (never Baseline when High/Main exist). */
    fun selectPreferredSdrProfileLevel(
        codec: VideoCodecOption,
        pairs: List<CodecProfileLevelPair>
    ): CodecProfileLevelPair? {
        if (pairs.isEmpty()) return null
        return when (codec) {
            VideoCodecOption.H264 -> {
                pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }.maxByOrNull { it.level }
                    ?: pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileMain }.maxByOrNull { it.level }
                    ?: pairs.maxByOrNull { it.level }
            }
            VideoCodecOption.HEVC -> {
                pairs.filter { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain }.maxByOrNull { it.level }
                    ?: pairs.maxByOrNull { it.level }
            }
            VideoCodecOption.AV1 -> {
                pairs.filter { !it.supports10BitHdr }.maxByOrNull { it.level } ?: pairs.maxByOrNull { it.level }
            }
        }
    }

    /** Pure JVM-testable selection preferring HEVC Main10 / Main10HDR10 or AV1 Main10 for 10-bit HLG10/HDR10. */
    fun selectPreferredHdr10ProfileLevel(
        codec: VideoCodecOption,
        pairs: List<CodecProfileLevelPair>
    ): CodecProfileLevelPair? = pairs.filter { it.supports10BitHdr }.maxByOrNull { it.level }

    private fun is10BitProfile(codec: VideoCodecOption, profile: Int): Boolean = when (codec) {
        VideoCodecOption.HEVC -> profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)))
        VideoCodecOption.AV1 -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10)
        VideoCodecOption.H264 -> false
    }

    private fun describeProfile(codec: VideoCodecOption, profile: Int): String = when (codec) {
        VideoCodecOption.H264 -> when (profile) {
            MediaCodecInfo.CodecProfileLevel.AVCProfileHigh -> "High"
            MediaCodecInfo.CodecProfileLevel.AVCProfileMain -> "Main"
            MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline -> "Baseline"
            else -> "Profile $profile"
        }
        VideoCodecOption.HEVC -> when (profile) {
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "Main 8-bit"
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "Main10 (HLG10)"
            else -> "HEVC Profile $profile"
        }
        VideoCodecOption.AV1 -> "AV1 Profile $profile"
    }
}
