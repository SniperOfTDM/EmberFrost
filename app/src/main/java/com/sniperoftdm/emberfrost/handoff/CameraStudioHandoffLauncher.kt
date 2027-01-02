package com.sniperoftdm.emberfrost.handoff

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.sniperoftdm.emberfrost.storage.handoff.EmberfrostHandoffContract
import com.sniperoftdm.emberfrost.storage.handoff.HandoffMediaType
import com.sniperoftdm.emberfrost.storage.handoff.StudioHandoffPayload
import java.io.File

/**
 * Launches EmberFrost Studio with a signature-protected read-only URI handoff when installed.
 * Returns false if the user has only installed EmberFrost Camera so Camera falls back to its built-in viewer.
 */
object CameraStudioHandoffLauncher {

    fun isStudioInstalled(context: Context): Boolean =
        EmberfrostHandoffContract.findInstalledStudioPackage(context) != null

    fun openSceneInStudio(
        context: Context,
        sceneId: String,
        previewFile: File?,
        captureMode: String = "AUTO_HDR",
        hasLinearHdr: Boolean = false,
        hasDngSource: Boolean = false
    ): Boolean {
        val targetPackage = EmberfrostHandoffContract.findInstalledStudioPackage(context)
            ?: return false

        val contentUri: Uri? = previewFile?.takeIf { it.exists() }?.let { file ->
            runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }.getOrNull()
        }

        val payload = StudioHandoffPayload(
            mediaType = HandoffMediaType.PHOTO_SCENE_PACKET,
            sceneId = sceneId,
            captureMode = captureMode,
            displayTitle = previewFile?.name ?: sceneId,
            hasLinearHdr = hasLinearHdr,
            hasDngSource = hasDngSource
        )

        val intent = EmberfrostHandoffContract.buildHandoffIntent(
            targetPackage = targetPackage,
            payload = payload,
            contentUri = contentUri,
            mimeType = if (contentUri != null) "image/jpeg" else null
        )

        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openStudioLibrary(context: Context): Boolean {
        val targetPackage = EmberfrostHandoffContract.findInstalledStudioPackage(context)
            ?: return false
        val intent = EmberfrostHandoffContract.buildHandoffIntent(
            targetPackage = targetPackage,
            payload = StudioHandoffPayload(mediaType = HandoffMediaType.LIBRARY_HOME)
        )
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
