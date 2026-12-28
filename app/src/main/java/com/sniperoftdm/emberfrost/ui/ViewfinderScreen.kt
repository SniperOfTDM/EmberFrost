package com.sniperoftdm.emberfrost.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniperoftdm.emberfrost.camera.EmberfrostCameraController
import com.sniperoftdm.emberfrost.field.NoaaSolarCalculator
import com.sniperoftdm.emberfrost.gl.PreviewLutRenderer
import com.sniperoftdm.emberfrost.ml.HardwareTier
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import java.time.Instant
import java.util.Locale

@Composable
fun ViewfinderScreen(
    hasCameraPermission: Boolean,
    tierReport: HardwareTierReport,
    onRequestCameraPermission: () -> Unit
) {
    val context = LocalContext.current

    // A3 Hard Guard: < 4 GB RAM stops cleanly and informs the user
    if (tierReport.tier == HardwareTier.UNSUPPORTED) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0D14))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Unsupported Device Memory Tier",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "EmberFrost requires at least 4 GB RAM for RAW16 computational bursts. " +
                        "Detected ~${tierReport.marketedRamGb} GB.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFCBD5E1)
                )
            }
        }
        return
    }

    if (!hasCameraPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0D14))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Camera Access Required",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "EmberFrost runs 100% offline with zero network permissions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFCBD5E1)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onRequestCameraPermission) {
                    Text("Grant Camera Permission")
                }
            }
        }
        return
    }

    val cameraController = remember { EmberfrostCameraController(context) }
    val previewRenderer = remember { PreviewLutRenderer(context) }
    val telemetry by cameraController.telemetry.collectAsState()

    var focusPeakingOn by remember { mutableStateOf(false) }
    var infinityLockOn by remember { mutableStateOf(false) }
    var lutEnabled by remember { mutableStateOf(true) }

    // Offline N7 NOAA solar snapshot (uses UTC clock; location wiring can override defaults)
    val solarSnapshot = remember {
        NoaaSolarCalculator.calculate(
            utcInstant = Instant.now(),
            latitudeDeg = 41.0082,
            longitudeDeg = 28.9784
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraController.stop()
            previewRenderer.stop()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Live GLES 3.2 OES -> 33^3 3D LUT + Focus Peaking SurfaceView
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            previewRenderer.start(
                                outputSurface = holder.surface,
                                width = width.coerceAtLeast(1080),
                                height = height.coerceAtLeast(1920)
                            ) { surfaceTexture ->
                                cameraController.start(surfaceTexture)
                            }
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            previewRenderer.updateViewport(width, height)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            cameraController.stop()
                            previewRenderer.stop()
                        }
                    })
                }
            }
        )

        // N7 Horizon Tilt Reticle Overlay
        HorizonLevelOverlay(
            rollDeg = telemetry.horizonTilt.rollDeg,
            isTilted = telemetry.horizonTilt.isTiltedAlert,
            modifier = Modifier.align(Alignment.Center)
        )

        // Top Telemetry & N7 Astro Sun Compass HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0x880A0D14))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tierReport.tier.displayName,
                    color = Color(0xFF5FA8D3),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "SUN %.1f° EL · %.0f° AZ · %s",
                        solarSnapshot.elevationDeg,
                        solarSnapshot.azimuthDeg,
                        solarSnapshot.lightBand.name
                    ),
                    color = Color(0xFFF59E0B),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val shutterDenom = if (telemetry.lastExposureNs > 0) {
                    (1_000_000_000L / telemetry.lastExposureNs).coerceAtLeast(1L)
                } else 100L
                val rawLabel = if (telemetry.capability?.supportsThreeSurfaceRawSession == true) "RAW16" else "YUV"
                Text(
                    text = "$rawLabel · ISO ${telemetry.lastIso} · 1/${shutterDenom}s · ${telemetry.syncMode.name}",
                    color = Color(0xFFE2E8F0),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            telemetry.bracketRecipe?.let { recipe ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "M1 Bracket [%.1f / 0.0 / +%.1f EV] · Clip %.1f%% · Crush %.1f%% · Tilt %+.1f°",
                        recipe.evShort,
                        recipe.evLong,
                        recipe.histogram.fClip * 100.0,
                        recipe.histogram.fCrush * 100.0,
                        telemetry.horizonTilt.rollDeg
                    ),
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Bottom Controls & Shutter Deck
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xAA0A0D14))
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                FilterChip(
                    selected = lutEnabled,
                    onClick = {
                        lutEnabled = !lutEnabled
                        previewRenderer.lutStrength = if (lutEnabled) 1.0f else 0.0f
                    },
                    label = { Text("3D LUT", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = focusPeakingOn,
                    onClick = {
                        focusPeakingOn = !focusPeakingOn
                        previewRenderer.focusPeakingEnabled = focusPeakingOn
                    },
                    label = { Text("Peaking", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = infinityLockOn,
                    onClick = {
                        infinityLockOn = !infinityLockOn
                        cameraController.setInfinityLock(infinityLockOn)
                    },
                    label = { Text("∞ Lock", fontSize = 12.sp) }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Tactile Shutter Button
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(3.dp, Color(0xFFE86A33), CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF8FAFC))
                    .clickable { cameraController.triggerBracketedRawBurst() }
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = telemetry.statusMessage,
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun HorizonLevelOverlay(
    rollDeg: Double,
    isTilted: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = if (isTilted) Color(0xFFE86A33) else Color(0xFF38BDF8)
    Canvas(modifier = modifier.size(140.dp)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        // Reference horizontal ticks
        drawLine(
            color = Color(0x66FFFFFF),
            start = Offset(0f, center.y),
            end = Offset(size.width * 0.22f, center.y),
            strokeWidth = 2f
        )
        drawLine(
            color = Color(0x66FFFFFF),
            start = Offset(size.width * 0.78f, center.y),
            end = Offset(size.width, center.y),
            strokeWidth = 2f
        )
        // Live tilted bar
        rotate(degrees = (-rollDeg).toFloat().coerceIn(-45f, 45f), pivot = center) {
            drawLine(
                color = lineColor,
                start = Offset(size.width * 0.26f, center.y),
                end = Offset(size.width * 0.74f, center.y),
                strokeWidth = 3.5f
            )
        }
    }
}
