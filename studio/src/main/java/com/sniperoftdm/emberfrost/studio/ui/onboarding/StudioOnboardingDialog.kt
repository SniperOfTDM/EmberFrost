package com.sniperoftdm.emberfrost.studio.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sniperoftdm.emberfrost.ml.HardwareTierReport
import com.sniperoftdm.emberfrost.studio.BuildConfig
import com.sniperoftdm.emberfrost.studio.ui.theme.StudioColors

@Composable
fun StudioOnboardingDialog(
    tierReport: HardwareTierReport,
    onComplete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onComplete,
        containerColor = StudioColors.SurfaceElevated,
        title = { Text("Welcome to EmberFrost Studio", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OnboardingCard(
                    title = if (BuildConfig.HAS_MODEL_HUB_NETWORK) "1. Scoped On-Device Privacy" else "1. Zero-Internet Pure Offline",
                    body = if (BuildConfig.HAS_MODEL_HUB_NETWORK) {
                        "All photo & AI processing executes 100% locally. Network access is strictly limited to Ed25519-verified downloads from SniperOfTDM/emberfrost-models."
                    } else {
                        "This APK holds ZERO network permissions. Edit RAW/JPEG/Video completely offline or import local model files manually via SAF."
                    }
                )
                OnboardingCard(
                    title = "2. Hardware Profile (${tierReport.marketedRamGb} GB RAM)",
                    body = if (tierReport.marketedRamGb >= 8) {
                        "Flagship tier detected — ONNX Runtime + 512px tiling enabled by default. All runtimes remain toggleable in Engine Settings."
                    } else {
                        "Balanced/Light tier detected — lightweight LiteRT models and 256px tiling enabled by default to prevent memory pressure."
                    }
                )
                OnboardingCard(
                    title = "3. Seamless Camera Pairing",
                    body = "Photos & Cinema videos captured in EmberFrost Camera open directly here via signature-protected handoff."
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onComplete,
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.EmberPrimary)
            ) {
                Text("Start Studio")
            }
        }
    )
}

@Composable
private fun OnboardingCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = StudioColors.FrostCyan)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
