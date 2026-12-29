package com.sniperoftdm.emberfrost.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sniperoftdm.emberfrost.storage.editor.EditRecipeClipboard
import com.sniperoftdm.emberfrost.storage.editor.ScenePacketRecipeStore
import com.sniperoftdm.emberfrost.storage.vault.OklabColorTag
import com.sniperoftdm.emberfrost.storage.vault.SmartBookmarkCategory
import com.sniperoftdm.emberfrost.storage.vault.VaultIndexProgress
import com.sniperoftdm.emberfrost.storage.vault.VaultMediaEntry
import com.sniperoftdm.emberfrost.storage.vault.VaultSearchEngine
import com.sniperoftdm.emberfrost.storage.vault.VaultSearchHit
import com.sniperoftdm.emberfrost.ui.theme.EmberfrostColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Track 5 Gallery Companion & Smart Offline Vault Screen (Q2 + Q6).
 *
 * Searches across both EmberFrost A4 ScenePackets and Android system gallery MediaStore photos
 * using exact Bjorn Ottosson OKLab color dominance ("Blue", "Ember", "Green", "Monochrome")
 * and smart auto-bookmarks ("Golden Hour", "Blue Hour", "Night", "Selfie", "Screenshot", "Meme").
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultGalleryScreen(
    entries: List<VaultMediaEntry>,
    indexProgress: VaultIndexProgress,
    hasMediaPermission: Boolean,
    onRequestMediaPermission: () -> Unit,
    onTriggerRescan: () -> Unit,
    onSeedEmulatorDemoLibrary: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenEntryDetail: (VaultMediaEntry) -> Unit,
    onOpenEntryInDarkroom: (VaultMediaEntry) -> Unit,
    onBackToCamera: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<SmartBookmarkCategory?>(null) }
    var selectedColor by remember { mutableStateOf<OklabColorTag?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batchBanner by remember { mutableStateOf<String?>(null) }
    var activeUtilityPanel by remember { mutableStateOf(VaultUtilityPanel.NONE) }
    var showVideoVaultOnly by remember { mutableStateOf(false) }

    val hits = remember(entries, searchQuery, selectedCategory, selectedColor) {
        VaultSearchEngine.search(
            entries = entries,
            rawQuery = searchQuery,
            activeCategoryFilter = selectedCategory,
            activeColorFilter = selectedColor
        )
    }
    val suggestions = remember(entries) {
        VaultSearchEngine.buildSuggestions(entries)
    }

    LaunchedEffect(batchBanner) {
        if (batchBanner != null) {
            kotlinx.coroutines.delay(2500L)
            batchBanner = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EmberfrostColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 6.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackToCamera) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to Camera",
                        tint = EmberfrostColors.TextPrimary
                    )
                }
                Column {
                    Text(
                        text = "EmberFrost Vault",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${hits.size} of ${entries.size} offline indexed · OKLab + NOAA",
                        color = EmberfrostColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectedIds.isNotEmpty()) {
                    Text(
                        text = "${selectedIds.size} sel",
                        color = EmberfrostColors.EmberPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear Selection", tint = EmberfrostColors.TextSecondary)
                    }
                } else {
                    IconButton(onClick = onTriggerRescan) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Rescan Library", tint = EmberfrostColors.FrostCyan)
                    }
                }
            }
        }

        // Photo vs Video Mode Filter Pill + Pro Vault Utility Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Photos",
                color = if (!showVideoVaultOnly) Color.Black else EmberfrostColors.EmberPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!showVideoVaultOnly) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.EmberPrimary, RoundedCornerShape(8.dp))
                    .clickable { showVideoVaultOnly = false }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
            Text(
                text = "Videos",
                color = if (showVideoVaultOnly) Color.Black else EmberfrostColors.EmberPrimary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (showVideoVaultOnly) EmberfrostColors.EmberPrimary else EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.EmberPrimary, RoundedCornerShape(8.dp))
                    .clickable { showVideoVaultOnly = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
            listOf(
                VaultUtilityPanel.ALBUMS to "Albums",
                VaultUtilityPanel.DUPLICATES to "Duplicates",
                VaultUtilityPanel.TRASH to "Trash (10GB)",
                VaultUtilityPanel.TAG_EDITOR to "EXIF Tags",
                VaultUtilityPanel.SLIDESHOW_360 to "360° / Slide"
            ).forEach { (panel, label) ->
                val active = activeUtilityPanel == panel
                Text(
                    text = label,
                    color = if (active) Color.Black else EmberfrostColors.FrostCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) EmberfrostColors.FrostCyan else EmberfrostColors.SurfaceElevated)
                        .border(1.dp, if (active) EmberfrostColors.FrostCyan else EmberfrostColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable { activeUtilityPanel = if (active) VaultUtilityPanel.NONE else panel }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }

        VaultProUtilityDrawer(
            panel = activeUtilityPanel,
            entries = entries,
            selectedMediaId = selectedIds.firstOrNull(),
            onDismiss = { activeUtilityPanel = VaultUtilityPanel.NONE },
            onMessage = { batchBanner = it }
        )

        if (showVideoVaultOnly) {
            VideoClipVaultPanel(
                onMessage = { batchBanner = it },
                modifier = Modifier.weight(1f)
            )
            return
        }

        // First-launch / Background Smart Indexer Progress Bar
        if (indexProgress.isScanning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Indexing offline: ${indexProgress.currentLabel}",
                        color = EmberfrostColors.FrostCyan,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${indexProgress.scannedCount}/${indexProgress.totalCount}",
                        color = EmberfrostColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { indexProgress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = EmberfrostColors.FrostCyan,
                    trackColor = EmberfrostColors.SurfaceElevated
                )
            }
        }

        // Optional permission banner for system MediaStore photos
        if (!hasMediaPermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.FrostCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Grant read-only media access to auto-bookmark your system gallery offline.",
                    color = EmberfrostColors.TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmberfrostColors.FrostCyan)
                        .clickable(onClick = onRequestMediaPermission)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("Allow", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Natural Offline Search Bar (Color + Bookmark + Gemma Tag Search)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    "Search Blue, Golden Hour, Selfie, Screenshot, Meme...",
                    fontSize = 12.sp,
                    color = EmberfrostColors.TextMuted
                )
            },
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = EmberfrostColors.FrostCyan)
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = EmberfrostColors.TextMuted)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = EmberfrostColors.FrostCyan,
                unfocusedBorderColor = EmberfrostColors.HairlineBorder,
                focusedContainerColor = EmberfrostColors.SurfaceDark,
                unfocusedContainerColor = EmberfrostColors.SurfaceDark,
                focusedTextColor = EmberfrostColors.TextPrimary,
                unfocusedTextColor = EmberfrostColors.TextPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )

        // Live Color Swatch Quick-Rank Strip (e.g., 1-tap "Blue" ranks bluest shots first!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OklabColorTag.entries.forEach { tag ->
                val active = selectedColor == tag
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (active) Color(tag.swatchHex).copy(alpha = 0.24f) else EmberfrostColors.SurfaceElevated)
                        .border(
                            1.dp,
                            if (active) Color(tag.swatchHex) else EmberfrostColors.HairlineBorder,
                            RoundedCornerShape(16.dp)
                        )
                        .clickable { selectedColor = if (active) null else tag }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(tag.swatchHex))
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = tag.displayName.substringBefore(" /"),
                        color = if (active) EmberfrostColors.TextPrimary else EmberfrostColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Smart Auto-Bookmark Category Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BookmarkFilterChip("All (${entries.size})", selectedCategory == null) {
                selectedCategory = null
            }
            SmartBookmarkCategory.entries.forEach { cat ->
                val count = entries.count { cat in it.bookmarks }
                if (count > 0 || selectedCategory == cat) {
                    BookmarkFilterChip("${cat.displayName} ($count)", selectedCategory == cat) {
                        selectedCategory = if (selectedCategory == cat) null else cat
                    }
                }
            }
        }

        // Multi-Select Batch Action Bar
        if (selectedIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberfrostColors.SurfaceElevated)
                    .border(1.dp, EmberfrostColors.EmberPrimary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Batch (${selectedIds.size})",
                    color = EmberfrostColors.EmberPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BatchActionPill("Fav", Icons.Outlined.Favorite) {
                        selectedIds.forEach { onToggleFavorite(it) }
                        batchBanner = "Updated favorites for ${selectedIds.size} photos"
                        selectedIds = emptySet()
                    }
                    val copied = EditRecipeClipboard.peek()
                    if (copied != null) {
                        BatchActionPill("Paste Look", Icons.Outlined.ContentPaste) {
                            var applied = 0
                            entries.filter { it.id in selectedIds && it.packetDirPath != null }.forEach { entry ->
                                runCatching {
                                    ScenePacketRecipeStore.saveAtomic(File(entry.packetDirPath!!), copied)
                                    applied++
                                }
                            }
                            batchBanner = "Applied copied Darkroom recipe to $applied ScenePackets"
                            selectedIds = emptySet()
                        }
                    }
                }
            }
        }

        batchBanner?.let { msg ->
            Text(
                text = msg,
                color = EmberfrostColors.EmeraldOk,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Grid or Empty State
        if (hits.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (entries.isEmpty()) "Vault Is Ready" else "No Matching Photos",
                        color = EmberfrostColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (entries.isEmpty()) {
                            "Capture a RAW16 burst or seed offline synthetic test cards to verify OKLab color search & Darkroom tools on emulators."
                        } else {
                            "Try clearing filters or searching another color/bookmark such as Blue, Golden Hour, or Night."
                        },
                        color = EmberfrostColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    if (entries.isEmpty()) {
                        Button(
                            onClick = onSeedEmulatorDemoLibrary,
                            colors = ButtonDefaults.buttonColors(containerColor = EmberfrostColors.EmberPrimary)
                        ) {
                            Text("Seed Offline Test ScenePackets", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    } else if (suggestions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            suggestions.take(3).forEach { chip ->
                                BookmarkFilterChip(chip.label, active = false) {
                                    selectedCategory = null
                                    selectedColor = null
                                    searchQuery = chip.query
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(hits, key = { it.entry.id }) { hit ->
                    val isSelected = hit.entry.id in selectedIds
                    VaultGridTile(
                        hit = hit,
                        isSelected = isSelected,
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                selectedIds = if (isSelected) selectedIds - hit.entry.id else selectedIds + hit.entry.id
                            } else {
                                onOpenEntryDetail(hit.entry)
                            }
                        },
                        onLongClick = {
                            selectedIds = if (isSelected) selectedIds - hit.entry.id else selectedIds + hit.entry.id
                        },
                        onDoubleTapDarkroom = { onOpenEntryInDarkroom(hit.entry) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultGridTile(
    hit: VaultSearchHit,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDoubleTapDarkroom: () -> Unit
) {
    val context = LocalContext.current
    val entry = hit.entry

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = entry.uriOrPath) {
        value = withContext(Dispatchers.IO) {
            loadGridThumbnail(context, entry.uriOrPath)
        }
    }

    val swatches = entry.colorProfile.dominantSwatchesRgb
    val fallbackBrush = remember(swatches) {
        val c1 = swatches.getOrNull(0)?.let { Color(it) } ?: EmberfrostColors.SurfaceElevated
        val c2 = swatches.getOrNull(1)?.let { Color(it) } ?: EmberfrostColors.SurfaceDark
        Brush.linearGradient(listOf(c1, c2))
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(fallbackBrush)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder,
                shape = RoundedCornerShape(10.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onDoubleClick = onDoubleTapDarkroom
            )
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = entry.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top-left RAW / Verified Badges
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (entry.hasLinearHdr || entry.hasRawDng) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB806080D))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (entry.hasLinearHdr) "HDR16F" else "DNG",
                        color = EmberfrostColors.EmberPrimary,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (entry.hasP1IntegrityProof) {
                Icon(
                    Icons.Outlined.VerifiedUser,
                    contentDescription = "P1 Signed",
                    tint = EmberfrostColors.EmeraldOk,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        // Selection or Favorite top-right indicator
        if (isSelected) {
            Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = "Selected",
                tint = EmberfrostColors.EmberPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(18.dp)
            )
        } else if (SmartBookmarkCategory.FAVORITE in entry.bookmarks) {
            Icon(
                Icons.Outlined.Favorite,
                contentDescription = "Favorite",
                tint = EmberfrostColors.EmberPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(13.dp)
            )
        }

        // Bottom match reason / dominant color pills
        val bottomBadge = hit.matchedReasons.firstOrNull()
            ?: entry.bookmarks.firstOrNull { it != SmartBookmarkCategory.HDR_RAW }?.displayName
            ?: entry.colorProfile.dominantColors.firstOrNull()?.displayName?.substringBefore(" /")
        if (bottomBadge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color(0xAA06080D))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(
                    text = bottomBadge,
                    color = EmberfrostColors.TextPrimary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BookmarkFilterChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) EmberfrostColors.EmberPrimary.copy(alpha = 0.22f) else EmberfrostColors.SurfaceElevated)
            .border(
                1.dp,
                if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.HairlineBorder,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (active) EmberfrostColors.EmberPrimary else EmberfrostColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun BatchActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(EmberfrostColors.EmberPrimary.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = EmberfrostColors.EmberPrimary, modifier = Modifier.size(13.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, color = EmberfrostColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun loadGridThumbnail(context: android.content.Context, uriOrPath: String): Bitmap? {
    return runCatching {
        if (uriOrPath.startsWith("content://")) {
            val uri = Uri.parse(uriOrPath)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(240, 240), null)
            } else null
        } else {
            val file = File(uriOrPath)
            if (!file.exists() || !file.isFile) return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
            val dec = BitmapFactory.Options().apply { inSampleSize = (maxDim / 240).coerceAtLeast(1) }
            BitmapFactory.decodeFile(file.absolutePath, dec)
        }
    }.getOrNull()
}
