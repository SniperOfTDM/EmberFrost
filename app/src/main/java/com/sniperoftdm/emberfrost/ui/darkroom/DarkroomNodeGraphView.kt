package com.sniperoftdm.emberfrost.ui.darkroom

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.gl.DarkroomNodeDescriptor
import com.sniperoftdm.emberfrost.gl.DarkroomNodeStage
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors

/**
 * Q6-C Hybrid Visual Linear-to-AgX Pipeline Node-Graph View.
 *
 * Displays every analytical DSP stage of DarkroomGlGraph from A4 linear RGB16F input through
 * N4 Dehaze/Glare, M4 Material Anti-Slop, M3 Virtual Glass & 3D Relighting, M3 Dual-Kawase Halation,
 * Stage 3 N5 AgX Highlight Roll-Off, and final M2 33^3 OKLab 3D LUT.
 * Tapping any node jumps directly to its Darkroom editing tab.
 */
@Composable
fun DarkroomNodeGraphView(
    nodes: List<DarkroomNodeDescriptor>,
    onSelectStage: (DarkroomNodeStage) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "LINEAR-TO-AGX GLES 3.2 RENDER GRAPH",
            color = EmberfrostColors.FrostCyan,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "256×256 scissored sub-tiles · glFenceSync watchdog safe · Tap any node to tune",
            color = EmberfrostColors.TextMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(14.dp))

        nodes.forEachIndexed { index, node ->
            val accent = when (node.stage) {
                DarkroomNodeStage.LINEAR_INPUT -> EmberfrostColors.FrostCyan
                DarkroomNodeStage.N5_AGX_TONEMAP -> EmberfrostColors.EmberPrimary
                DarkroomNodeStage.M2_OKLAB_LUT -> EmberfrostColors.AmberWarn
                else -> if (node.isActive) EmberfrostColors.EmeraldOk else EmberfrostColors.TextMuted
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (node.isActive) EmberfrostColors.SurfaceElevated else EmberfrostColors.SurfaceDark)
                    .border(
                        width = if (node.isActive) 1.5.dp else 1.dp,
                        color = if (node.isActive) accent.copy(alpha = 0.65f) else EmberfrostColors.HairlineBorder,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectStage(node.stage) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (node.isActive) accent else EmberfrostColors.TextMuted.copy(alpha = 0.4f))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = node.stage.displayName,
                                color = if (node.isActive) EmberfrostColors.TextPrimary else EmberfrostColors.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = node.stage.specId,
                                color = accent,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = node.summary,
                            color = EmberfrostColors.TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = node.stage.precisionTag,
                        color = EmberfrostColors.FrostCyan,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = if (node.isActive) "${node.tileCount256} tiles" else "BYPASS",
                        color = if (node.isActive) EmberfrostColors.TextMuted else EmberfrostColors.TextMuted.copy(alpha = 0.5f),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            if (index < nodes.lastIndex) {
                val nextActive = nodes[index + 1].isActive
                Canvas(
                    modifier = Modifier
                        .width(24.dp)
                        .height(18.dp)
                ) {
                    val cx = size.width * 0.5f
                    val wireColor = if (node.isActive && nextActive) EmberfrostColors.FrostCyan else EmberfrostColors.HairlineBorder
                    drawLine(wireColor, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.dp.toPx())
                    drawCircle(wireColor, radius = 3.dp.toPx(), center = Offset(cx, size.height - 3.dp.toPx()))
                }
            }
        }
    }
}
