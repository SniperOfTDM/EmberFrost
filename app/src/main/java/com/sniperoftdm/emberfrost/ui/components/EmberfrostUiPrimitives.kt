package com.sniperoftdm.emberfrost.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors

/**
 * Shared Obsidian Studio Precision UI primitives providing unified filled tonal surfaces,
 * top-lit metallic hairlines, true capsule pills, and borderless screen headers across all screens.
 */

@Composable
fun EmberfrostSheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0x38FFFFFF))
        )
    }
}

/**
 * Elevated filled tonal card with subtle top-lit gradient rim instead of flat wireframe outlines.
 */
@Composable
fun EmberfrostFilledCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    accentBorder: Color? = null,
    contentPaddingHorizontal: Dp = 14.dp,
    contentPaddingVertical: Dp = 12.dp,
    contentSpacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderMod = if (accentBorder != null) {
        Modifier.border(1.dp, accentBorder.copy(alpha = 0.55f), shape)
    } else {
        Modifier.border(0.75.dp, EmberfrostColors.CardRimBrush, shape)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(EmberfrostColors.CardFillBrush)
            .then(borderMod)
            .padding(horizontal = contentPaddingHorizontal, vertical = contentPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(contentSpacing),
        content = content
    )
}

/**
 * True filled capsule pill chip:
 * - Selected: solid vibrant accent fill with crisp dark ink text
 * - Unselected: rich carbon-graphite SurfacePill fill with whisper-subtle edge
 */
@Composable
fun EmberfrostCapsuleChip(
    label: String,
    selected: Boolean,
    accent: Color = EmberfrostColors.EmberPrimary,
    minHeight: Dp = 38.dp,
    contentDesc: String = "$label${if (selected) ", selected" else ""}",
    onClick: () -> Unit
) {
    val bg = if (selected) accent else EmberfrostColors.SurfacePill
    val fg = if (selected) EmberfrostColors.TextOnAccent else EmberfrostColors.TextSecondary
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(CircleShape)
            .background(bg)
            .then(
                if (!selected) {
                    Modifier.border(0.75.dp, EmberfrostColors.BorderSubtle, CircleShape)
                } else Modifier
            )
            .semantics { contentDescription = contentDesc }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean borderless top app bar with a filled circular back button and a whisper-subtle bottom divider.
 * Never wraps the entire screen width in an ugly 4-sided box border.
 */
@Composable
fun EmberfrostScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EmberfrostColors.ObsidianBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(EmberfrostColors.SurfaceElevated)
                        .border(0.75.dp, EmberfrostColors.CardRimBrush, CircleShape)
                        .semantics { contentDescription = "Back" }
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        tint = EmberfrostColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            color = EmberfrostColors.TextMuted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = trailing
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(EmberfrostColors.BorderSubtle)
        )
    }
}
