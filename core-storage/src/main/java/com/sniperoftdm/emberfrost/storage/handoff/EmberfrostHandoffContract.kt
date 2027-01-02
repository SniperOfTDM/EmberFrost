package com.sniperoftdm.emberfrost.storage.handoff

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class HandoffMediaType {
    PHOTO_SCENE_PACKET,
    RAW_DNG,
    VIDEO_CLIP,
    LIBRARY_HOME
}

/**
 * Versioned payload transferred over the signature-protected Camera-to-Studio handoff Intent.
 * Uses ignoreUnknownKeys = true so a newer Camera build safely opens an older Studio build.
 */
@Serializable
data class StudioHandoffPayload(
    val contractVersion: Int = EmberfrostHandoffContract.CONTRACT_VERSION,
    val packetSchemaVersion: Int = 2,
    val mediaType: HandoffMediaType = HandoffMediaType.PHOTO_SCENE_PACKET,
    val sceneId: String = "",
    val captureMode: String = "AUTO_HDR",
    val displayTitle: String = "",
    val hasLinearHdr: Boolean = false,
    val hasDngSource: Boolean = false,
    val evBracketSteps: List<Float> = emptyList()
)

/**
 * Shared contract between EmberFrost Camera (:app) and EmberFrost Studio (:studio).
 *
 * All direct handoff Intents require the custom signature-level permission
 * [PERMISSION_HANDOFF] so third-party apps cannot spoof or inject untrusted paths.
 */
object EmberfrostHandoffContract {

    const val CONTRACT_VERSION: Int = 1
    const val ACTION_OPEN_IN_STUDIO: String = "com.sniperoftdm.emberfrost.action.OPEN_IN_STUDIO"
    const val PERMISSION_HANDOFF: String = "com.sniperoftdm.emberfrost.permission.HANDOFF"
    const val EXTRA_PAYLOAD_JSON: String = "com.sniperoftdm.emberfrost.extra.HANDOFF_PAYLOAD_JSON"

    const val STUDIO_ONLINE_PACKAGE: String = "com.sniperoftdm.emberfrost.studio"
    const val STUDIO_OFFLINE_PACKAGE: String = "com.sniperoftdm.emberfrost.studio.offline"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodePayload(payload: StudioHandoffPayload): String =
        json.encodeToString(payload)

    fun decodePayload(rawJson: String?): StudioHandoffPayload? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<StudioHandoffPayload>(rawJson) }.getOrNull()
    }

    /**
     * Resolves an installed EmberFrost Studio package (preferring onlineHub, falling back to offlinePure).
     */
    fun findInstalledStudioPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in listOf(STUDIO_ONLINE_PACKAGE, STUDIO_OFFLINE_PACKAGE)) {
            val probe = Intent(ACTION_OPEN_IN_STUDIO).setPackage(pkg)
            val resolved = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
            if (resolved != null) return pkg
        }
        return null
    }

    /**
     * Builds a read-only URI-granted Intent targeting the installed EmberFrost Studio companion app.
     */
    fun buildHandoffIntent(
        targetPackage: String,
        payload: StudioHandoffPayload,
        contentUri: Uri? = null,
        mimeType: String? = null
    ): Intent {
        return Intent(ACTION_OPEN_IN_STUDIO).apply {
            setPackage(targetPackage)
            putExtra(EXTRA_PAYLOAD_JSON, encodePayload(payload))
            if (contentUri != null) {
                if (!mimeType.isNullOrBlank()) {
                    setDataAndType(contentUri, mimeType)
                } else {
                    data = contentUri
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
