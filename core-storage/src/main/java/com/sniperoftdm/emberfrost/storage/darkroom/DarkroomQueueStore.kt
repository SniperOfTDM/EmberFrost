package com.sniperoftdm.emberfrost.storage.darkroom

import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.storage.packet.ScenePacketStore

/**
 * Discovers incomplete ScenePacket bundles in FIFO order so :darkroom can resume
 * interrupted jobs cleanly after process restart or lmkd kill.
 */
class DarkroomQueueStore(
    private val packetStore: ScenePacketStore
) {

    fun listPendingJobs(hardwareTier: HardwareTier, enableMentorCritique: Boolean = true): List<DarkroomJobSpec> {
        val packets = packetStore.listPackets()
        val pending = ArrayList<DarkroomJobSpec>()
        for (dir in packets) {
            val manifest = runCatching { packetStore.readManifest(dir) }.getOrNull() ?: continue
            val done = manifest.completedStages.contains(DarkroomStage.EXIT.name)
            if (!done) {
                pending.add(
                    DarkroomJobSpec(
                        sceneId = manifest.sceneId,
                        packetDir = dir,
                        hardwareTier = hardwareTier,
                        enableMentorCritique = enableMentorCritique
                    )
                )
            }
        }
        return pending
    }
}
