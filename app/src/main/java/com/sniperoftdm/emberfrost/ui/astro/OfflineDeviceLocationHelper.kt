package com.sniperoftdm.emberfrost.ui.astro

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.sniperoftdm.emberfrost.field.OfflineLocationPreset
import com.sniperoftdm.emberfrost.field.SolarDayPlanner
import java.time.Instant
import java.time.ZoneId

/**
 * 100% Offline Device GPS & Local Timezone helper for N7 NOAA Sun Compass & Viewfinder Solar Badge.
 * Reads Android LocationManager last-known fix + system timezone offset without any internet calls.
 */
object OfflineDeviceLocationHelper {

    fun currentLocalUtcOffsetHours(): Int =
        ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 3600

    @SuppressLint("MissingPermission")
    fun resolveCurrentDeviceLocation(context: Context): OfflineLocationPreset? {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        val fix = best ?: return null
        return OfflineLocationPreset(
            name = "My GPS",
            region = ZoneId.systemDefault().id,
            latitudeDeg = fix.latitude,
            longitudeDeg = fix.longitude,
            utcOffsetHours = currentLocalUtcOffsetHours()
        )
    }

    fun resolveOrFallback(context: Context): OfflineLocationPreset {
        return resolveCurrentDeviceLocation(context)
            ?: SolarDayPlanner.OFFLINE_LOCATIONS.first().copy(utcOffsetHours = currentLocalUtcOffsetHours())
    }
}
