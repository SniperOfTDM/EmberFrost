package com.sniperoftdm.emberfrost

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.storage.darkroom.DefaultHandlersProvider
import com.sniperoftdm.emberfrost.storage.darkroom.TiledDarkroomStageHandlers
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import com.sniperoftdm.emberfrost.ui.EmberfrostPreferencesStore
import com.sniperoftdm.emberfrost.ui.camera.EmberfrostViewfinderScreen
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private var hasCameraPermission by mutableStateOf(false)

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Wire concrete tiled GLES 3.2 render handlers into :darkroom
        DefaultHandlersProvider.handlers = TiledDarkroomStageHandlers(applicationContext)

        hasCameraPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        val tierReport = HardwareTierDetector.detect(this)
        val prefsStore = EmberfrostPreferencesStore(this)
        val packetStore = ScenePacketStore(File(filesDir, "scenes")).also { it.initialize() }

        setContent {
            EmberfrostTheme {
                val userPrefs = remember { prefsStore.load() }
                var vaultCount by remember { mutableIntStateOf(packetStore.listPackets().size) }

                Surface(modifier = Modifier.fillMaxSize()) {
                    EmberfrostViewfinderScreen(
                        hasCameraPermission = hasCameraPermission,
                        tierReport = tierReport,
                        leftHandedErgonomics = userPrefs.leftHandedErgonomics,
                        defaultCinemaHudPro = userPrefs.defaultCinemaHudPro,
                        hapticsEnabled = userPrefs.hapticsEnabled,
                        showTelemetryStripR7 = userPrefs.rootSettings.enableReadOnlyTelemetryStripR7,
                        vaultCount = vaultCount,
                        onRequestCameraPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onOpenVault = { vaultCount = packetStore.listPackets().size },
                        onOpenAstroCompass = { },
                        onOpenSettings = { },
                        onBurstTriggered = { _, _ -> vaultCount = packetStore.listPackets().size }
                    )
                }
            }
        }
    }
}
