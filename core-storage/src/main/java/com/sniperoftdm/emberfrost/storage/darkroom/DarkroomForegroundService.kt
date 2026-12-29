package com.sniperoftdm.emberfrost.storage.darkroom

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierDetector
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * A2 Isolated :darkroom ForegroundService.
 *
 * Declared in AndroidManifest with android:process=":darkroom" so heavy Depth/Segmentation,
 * tiled GLES 3.2 rendering, and camera-closed Gemma 4 E2B inference run in an isolated heap
 * that exits cleanly when the queue drains.
 */
class DarkroomForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var workerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DarkroomNotificationHelper.ensureChannel(this)
        val notification = DarkroomNotificationHelper.buildNotification(
            this,
            "EmberFrost Darkroom",
            "Resuming offline processing queue"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                DarkroomNotificationHelper.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(DarkroomNotificationHelper.NOTIFICATION_ID, notification)
        }

        if (workerJob?.isActive != true) {
            workerJob = serviceScope.launch {
                try {
                    processQueue()
                } finally {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private suspend fun processQueue() {
        val scenesRoot = File(filesDir, "scenes")
        val packetStore = ScenePacketStore(scenesRoot)
        packetStore.initialize()

        val tierReport = HardwareTierDetector.detect(this)
        if (tierReport.tier == HardwareTier.UNSUPPORTED) {
            return
        }

        val queueStore = DarkroomQueueStore(packetStore)
        val pending = queueStore.listPendingJobs(hardwareTier = tierReport.tier)
        if (pending.isEmpty()) return

        val stateMachine = DarkroomStateMachine(
            packetStore = packetStore,
            handlers = DefaultHandlersProvider.handlers
        )

        for (job in pending) {
            runCatching { stateMachine.executeOrResume(job) }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun enqueue(context: Context) {
            val intent = Intent(context, DarkroomForegroundService::class.java)
            context.startForegroundService(intent)
        }
    }
}

/**
 * Allows the app module to wire concrete GL/ML stage handlers into :darkroom on startup.
 */
object DefaultHandlersProvider {
    @Volatile
    var handlers: DarkroomStageHandlers = object : DarkroomStageHandlers {}
}
