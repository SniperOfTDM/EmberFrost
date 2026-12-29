package com.sniperoftdm.emberfrost.storage.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageQuotaGuardTest {

    private val mb = 1024L * 1024L
    private val gb = 1024L * mb

    @Test
    fun estimateBurstBytes_matches12_5MpRaw16SpecificationMath() {
        val guard = StorageQuotaGuard()
        val oneFrame = guard.estimateRaw16BurstBytes(4000, 3125, 1)
        assertEquals(25_000_000L, oneFrame)
        val burst16 = guard.estimateRaw16BurstBytes(4000, 3125, 16)
        assertEquals(400_000_000L, burst16)
    }

    @Test
    fun evaluate_blocksWhenFreeSpaceDropsBelowReserveOrQueueExceedsCap() {
        val guard = StorageQuotaGuard(
            StorageQuotaConfig(
                minFreeReserveBytes = 2 * gb,
                warnFreeThresholdBytes = 4 * gb,
                maxQueuedStagingBytes = 1 * gb
            )
        )

        val ok = guard.evaluate(400 * mb, 200 * mb, 10 * gb)
        assertEquals(StorageQuotaStatus.ALLOWED, ok.status)
        assertTrue(ok.isAllowed)

        val warn = guard.evaluate(400 * mb, 200 * mb, 3 * gb)
        assertEquals(StorageQuotaStatus.WARN_LOW_SPACE, warn.status)
        assertTrue(warn.isAllowed)

        val blockedReserve = guard.evaluate(400 * mb, 0L, 2 * gb + 100 * mb)
        assertEquals(StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED, blockedReserve.status)
        assertFalse(blockedReserve.isAllowed)

        val blockedQueue = guard.evaluate(400 * mb, 800 * mb, 20 * gb)
        assertEquals(StorageQuotaStatus.BLOCKED_QUOTA_EXCEEDED, blockedQueue.status)
        assertFalse(blockedQueue.isAllowed)
    }
}
