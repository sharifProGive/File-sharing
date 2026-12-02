package com.zentora.drop.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.media.AudioPlaybackState
import com.zentora.drop.media.MediaThumbnailLoader
import com.zentora.drop.model.FileCategoryFilter
import com.zentora.drop.model.InstalledAppItem
import com.zentora.drop.model.LocalMediaItem
import com.zentora.drop.model.LocalMediaKind
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferHistoryEntry
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.storage.LocalLibrarySnapshot
import com.zentora.drop.storage.LocalMediaRepository
import com.zentora.drop.ui.components.AppIconImage
import com.zentora.drop.ui.components.CircularSelectBadge
import com.zentora.drop.ui.components.DateGroupHeader
import com.zentora.drop.ui.components.MediaSearchBar
import com.zentora.drop.ui.components.PhotoThumbnailImage
import com.zentora.drop.ui.components.VideoThumbnailBox
import com.zentora.drop.ui.theme.LocalZentoraColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BOTTOM_CONTENT_PADDING = PaddingValues(bottom = 104.dp)

// 1. HISTORY CATEGORY (Screen 10: Received / Sent tabs grouped by Date)
@Composable
fun HistoryCategoryView(
    entries: List<TransferHistoryEntry>,
    onRemoveEntry: (String) -> Unit,
    onResolveOpenUri: (String) -> android.net.Uri?,
    onPostMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var directionTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Received, 1 = Sent
    val dayFmt = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val filtered = remember(entries, directionTab) {
        val target = if (directionTab == 0) TransferDirection.RECEIVE else TransferDirection.SEND
        entries.filter { it.direction == target }
    }
    val grouped = remember(filtered) {
        filtered.groupBy { dayFmt.format(Date(it.timestampEpochMs)) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            SegmentedButton(
                selected = directionTab == 0,
                onClick = { directionTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("history_tab_received")
            ) {
                Text("RECEIVED")
            }
            SegmentedButton(
                selected = directionTab == 1,
                onClick = { directionTab = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("history_tab_sent")
            ) {
                Text("SENT")
            }
        }

        if (filtered.isEmpty()) {
            CategoryEmptyState(
                icon = if (directionTab == 0) Icons.AutoMirrored.Filled.CallReceived else Icons.AutoMirrored.Filled.CallMade,
                title = if (directionTab == 0) "No received transfers yet" else "No sent transfers yet",
                subtitle = "Completed, cancelled, and failed transfers are recorded locally in JSON without any database."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = BOTTOM_CONTENT_PADDING
            ) {
                grouped.forEach { (dateHeader, dayItems) ->
                    item(key = "hdr_$dateHeader") {
                        DateGroupHeader(title = dateHeader, allSelected = false, onToggleSelectAll = null)
                    }
                    items(dayItems, key = { it.id }) { entry ->
                        HistoryRowItem(
                            entry = entry,
                            timeText = timeFmt.format(Date(entry.timestampEpochMs)),
                            onOpen = {
                                val firstPath = entry.savedPaths.firstOrNull()
                                val uri = firstPath?.let(onResolveOpenUri)
                                if (uri != null) {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    if (runCatching { context.startActivity(intent) }.isFailure) {
                                        onPostMessage("Saved at $firstPath")
                                    }
                                } else {
                                    onPostMessage("File unavailable on device.")
                                }
                            },
                            onDelete = { onRemoveEntry(entry.id) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRowItem(
    entry: TransferHistoryEntry,
    timeText: String,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val zColors = LocalZentoraColors.current
    val firstPath = entry.savedPaths.firstOrNull()
    val fileExists = firstPath != null && (firstPath.startsWith("content://") || File(firstPath).exists())
    val primaryName = entry.fileNames.firstOrNull() ?: "${entry.fileCount} item(s)"
    val statusColor = when (entry.status) {
        TransferStatus.COMPLETED -> zColors.transferGreen
        TransferStatus.FAILED, TransferStatus.REJECTED -> MaterialTheme.colorScheme.error
        TransferStatus.CANCELLED -> zColors.warningAmber
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(zColors.transferGreenContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.direction == TransferDirection.RECEIVE) Icons.Filled.Download else Icons.AutoMirrored.Filled.CallMade,
                contentDescription = null,
                tint = zColors.transferGreen,
                modifier = Modifier.size(24.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = if (entry.fileCount > 1) "$primaryName (+${entry.fileCount - 1})" else primaryName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${TransferFormatters.formatBytes(entry.totalBytes)} • $timeText • ${entry.peerName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = entry.status.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor
                )
                if (entry.sha256Verified) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "SHA-256 Verified",
                        tint = zColors.transferGreen,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "SHA-256",
                        style = MaterialTheme.typography.labelSmall,
                        color = zColors.transferGreen
                    )
                }
            }
        }

        if (entry.direction == TransferDirection.RECEIVE && fileExists) {
            OutlinedButton(
                onClick = onOpen,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, zColors.transferGreen.copy(alpha = 0.6f))
            ) {
                Text("Open", color = zColors.transferGreen, style = MaterialTheme.typography.labelMedium)
            }
        } else {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Remove record",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// 2. DOWNLOADS CATEGORY
@Composable
fun DownloadsCategoryView(
    downloads: List<LocalMediaItem>,
    selectedIds: Set<String>,
    favoriteUris: Set<String>,
    onToggleSelect: (LocalMediaItem) -> Unit,
    onToggleSelectAll: (List<SelectedFileItem>) -> Unit,
    onToggleFavorite: (LocalMediaItem) -> Unit,
    onLinkFolder: () -> Unit,
    onPickFiles: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(downloads, query) {
        if (query.isBlank()) downloads else downloads.filter { it.displayName.contains(query, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        MediaSearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search downloads...")
        if (filtered.isEmpty()) {
            CategoryEmptyState(
                icon = Icons.Filled.Download,
                title = "No local downloads visible",
                subtitle = "Received files saved to ZentoraDrop appear here automatically, or link your Downloads folder via SAF.",
                primaryActionLabel = "Link Downloads Folder",
                onPrimaryAction = onLinkFolder,
                secondaryActionLabel = "Pick Files (SAF)",
                onSecondaryAction = onPickFiles
            )
        } else {
            val allSelected = filtered.all { it.id in selectedIds }
            DateGroupHeader(
                title = "Downloads (${filtered.size})",
                allSelected = allSelected,
                onToggleSelectAll = { onToggleSelectAll(filtered.map { it.toSelectedFileItem() }) }
            )
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                items(filtered, key = { it.id }) { item ->
                    GenericMediaRow(
                        item = item,
                        selected = item.id in selectedIds,
                        isFavorite = item.uriString in favoriteUris,
                        onToggleSelect = { onToggleSelect(item) },
                        onToggleFavorite = { onToggleFavorite(item) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

// 3. APPS CATEGORY (4-column responsive real installed apps grid)
@Composable
fun AppsCategoryView(
    apps: List<InstalledAppItem>,
    selectedIds: Set<String>,
    thumbnailLoader: MediaThumbnailLoader,
    onToggleSelectApp: (InstalledAppItem) -> Unit,
    onToggleSelectAll: (List<SelectedFileItem>) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.appName.contains(query, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        MediaSearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search installed apps...")
        if (filtered.isEmpty()) {
            CategoryEmptyState(
                icon = Icons.Filled.Android,
                title = "No launchable apps matched",
                subtitle = "Try clearing the search query to view installed device applications."
            )
        } else {
            val allSelected = filtered.all { it.selectionId in selectedIds }
            DateGroupHeader(
                title = "Local Apps (${filtered.size})",
                allSelected = allSelected,
                onToggleSelectAll = { onToggleSelectAll(filtered.map { it.toSelectedFileItem() }) }
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 86.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val selected = app.selectionId in selectedIds
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onToggleSelectApp(app) }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                            .testTag("app_item_${app.packageName}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(modifier = Modifier.size(56.dp)) {
                            AppIconImage(
                                packageName = app.packageName,
                                loader = thumbnailLoader,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (selected) {
                                CircularSelectBadge(
                                    selected = true,
                                    modifier = Modifier.align(Alignment.TopEnd)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = app.appName,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = TransferFormatters.formatBytes(app.sizeBytes),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// 4. PHOTOS CATEGORY (Screen 6: Photos/Folders segmented bar, date-wise grouping, 3-col real thumbnails, per-group select all)
@Composable
fun PhotosCategoryView(
    photos: List<LocalMediaItem>,
    selectedIds: Set<String>,
    thumbnailLoader: MediaThumbnailLoader,
    onToggleSelect: (LocalMediaItem) -> Unit,
    onToggleSelectGroup: (List<SelectedFileItem>) -> Unit,
    onPickPhotos: () -> Unit,
    onLinkFolder: () -> Unit
) {
    var modeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = All Photos by Date, 1 = Folders
    var selectedFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val dayFmt = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }

    val folders = remember(photos) { photos.groupBy { it.folderName } }
    val activePhotos = remember(photos, modeTab, selectedFolder) {
        if (modeTab == 1 && selectedFolder != null) folders[selectedFolder].orEmpty() else photos
    }
    val dateGroups = remember(activePhotos) {
        activePhotos.groupBy { dayFmt.format(Date(it.dateModifiedMs)) }
    }

    BackHandler(enabled = modeTab == 1 && selectedFolder != null) {
        selectedFolder = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    selected = modeTab == 0,
                    onClick = {
                        modeTab = 0
                        selectedFolder = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("photos_mode_all")
                ) {
                    Text("Photos (${photos.size})", maxLines = 1)
                }
                SegmentedButton(
                    selected = modeTab == 1,
                    onClick = { modeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("photos_mode_folders")
                ) {
                    Text("Albums (${folders.size})", maxLines = 1)
                }
            }
            FilledTonalButton(
                onClick = onPickPhotos,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("photo_picker_import_button")
            ) {
                Text("Pick", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (photos.isEmpty()) {
            CategoryEmptyState(
                icon = Icons.Filled.PhotoLibrary,
                title = "Browse Device Photos",
                subtitle = "Zentora Drop uses Android's privacy-safe Photo Picker & SAF (no broad storage permissions). Pick photos or link your DCIM/Pictures folder.",
                primaryActionLabel = "Open Photo Picker",
                onPrimaryAction = onPickPhotos,
                secondaryActionLabel = "Link Photos Folder (SAF)",
                onSecondaryAction = onLinkFolder
            )
        } else if (modeTab == 1 && selectedFolder == null) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                items(folders.entries.toList(), key = { it.key }) { (folderName, itemsInFolder) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFolder = folderName }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PhotoThumbnailImage(
                            uriString = itemsInFolder.first().uriString,
                            loader = thumbnailLoader,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(folderName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${itemsInFolder.size} photo(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        } else {
            if (modeTab == 1 && selectedFolder != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedFolder = null }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to albums", modifier = Modifier.size(18.dp))
                    Text(selectedFolder!!, style = MaterialTheme.typography.titleMedium)
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                dateGroups.forEach { (dateLabel, groupItems) ->
                    item(key = "ph_hdr_$dateLabel", span = { GridItemSpan(maxLineSpan) }) {
                        val allInGroup = groupItems.all { it.id in selectedIds }
                        DateGroupHeader(
                            title = "$dateLabel (${groupItems.size})",
                            allSelected = allInGroup,
                            onToggleSelectAll = { onToggleSelectGroup(groupItems.map { it.toSelectedFileItem() }) }
                        )
                    }
                    items(groupItems, key = { it.id }) { photo ->
                        val selected = photo.id in selectedIds
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clickable { onToggleSelect(photo) }
                                .testTag("photo_item_${photo.id}")
                        ) {
                            PhotoThumbnailImage(
                                uriString = photo.uriString,
                                loader = thumbnailLoader,
                                modifier = Modifier.fillMaxSize()
                            )
                            CircularSelectBadge(
                                selected = selected,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// 5. MUSIC CATEGORY (Screen 7: Search, real tracks, duration, local MediaPlayer preview, multi-select)
@Composable
fun MusicCategoryView(
    tracks: List<LocalMediaItem>,
    selectedIds: Set<String>,
    favoriteUris: Set<String>,
    playbackState: AudioPlaybackState,
    onTogglePlay: (LocalMediaItem) -> Unit,
    onStopPlay: () -> Unit,
    onToggleSelect: (LocalMediaItem) -> Unit,
    onToggleSelectAll: (List<SelectedFileItem>) -> Unit,
    onToggleFavorite: (LocalMediaItem) -> Unit,
    onLinkFolder: () -> Unit,
    onPickFiles: () -> Unit
) {
    val zColors = LocalZentoraColors.current
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(tracks, query) {
        if (query.isBlank()) tracks else tracks.filter {
            it.displayName.contains(query, ignoreCase = true) || (it.artist?.contains(query, ignoreCase = true) == true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        MediaSearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search local music...")

        // Now-Playing Mini Preview Bar
        if (playbackState.activeUri != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = if (playbackState.isPlaying) "Playing: ${playbackState.title}" else "Paused: ${playbackState.title}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onStopPlay, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop audio preview")
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            CategoryEmptyState(
                icon = Icons.Filled.MusicNote,
                title = "No local audio files visible",
                subtitle = "Link your Music folder via Storage Access Framework or pick audio files directly to preview and transfer.",
                primaryActionLabel = "Link Music Folder (SAF)",
                onPrimaryAction = onLinkFolder,
                secondaryActionLabel = "Pick Audio Files",
                onSecondaryAction = onPickFiles
            )
        } else {
            val allSelected = filtered.all { it.id in selectedIds }
            DateGroupHeader(
                title = "Music (${filtered.size})",
                allSelected = allSelected,
                onToggleSelectAll = { onToggleSelectAll(filtered.map { it.toSelectedFileItem() }) }
            )
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                items(filtered, key = { it.id }) { track ->
                    val selected = track.id in selectedIds
                    val isPlayingThis = playbackState.activeUri == track.uriString && playbackState.isPlaying
                    val durLabel = LocalMediaRepository.formatDuration(track.durationMs)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleSelect(track) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("music_item_${track.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isPlayingThis) MaterialTheme.colorScheme.primary else zColors.transferGreenContainer
                                )
                                .clickable { onTogglePlay(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlayingThis) Icons.Filled.Pause else Icons.Filled.MusicNote,
                                contentDescription = if (isPlayingThis) "Pause track" else "Preview track",
                                tint = if (isPlayingThis) Color.White else zColors.transferGreen,
                                modifier = Modifier.size(26.dp)
                            )
                            if (durLabel.isNotBlank()) {
                                Text(
                                    text = durLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 3.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = track.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = listOfNotNull(
                                    TransferFormatters.formatBytes(track.sizeBytes),
                                    track.artist,
                                    durLabel.takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { onToggleFavorite(track) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = if (track.uriString in favoriteUris) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Toggle favorite",
                                tint = if (track.uriString in favoriteUris) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        CircularSelectBadge(selected = selected)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

// 6. VIDEOS CATEGORY (Screen 8: Real video thumbnails, duration, size, search, date-grouped, multi-select)
@Composable
fun VideosCategoryView(
    videos: List<LocalMediaItem>,
    selectedIds: Set<String>,
    favoriteUris: Set<String>,
    thumbnailLoader: MediaThumbnailLoader,
    onToggleSelect: (LocalMediaItem) -> Unit,
    onToggleSelectGroup: (List<SelectedFileItem>) -> Unit,
    onToggleFavorite: (LocalMediaItem) -> Unit,
    onPickVideos: () -> Unit,
    onLinkFolder: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val dayFmt = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
    val filtered = remember(videos, query) {
        if (query.isBlank()) videos else videos.filter { it.displayName.contains(query, ignoreCase = true) }
    }
    val grouped = remember(filtered) {
        filtered.groupBy { dayFmt.format(Date(it.dateModifiedMs)) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                MediaSearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search local videos...")
            }
            FilledTonalButton(
                onClick = onPickVideos,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .padding(end = 14.dp)
                    .height(42.dp)
                    .testTag("video_picker_import_button")
            ) {
                Text("Pick", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (filtered.isEmpty()) {
            CategoryEmptyState(
                icon = Icons.Filled.VideoLibrary,
                title = "Browse Device Videos",
                subtitle = "Select videos via Android Photo Picker or link your Movies/DCIM folder via SAF to stream large videos over TCP.",
                primaryActionLabel = "Pick Videos",
                onPrimaryAction = onPickVideos,
                secondaryActionLabel = "Link Video Folder (SAF)",
                onSecondaryAction = onLinkFolder
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                grouped.forEach { (dateLabel, groupItems) ->
                    item(key = "vid_hdr_$dateLabel") {
                        val allInGroup = groupItems.all { it.id in selectedIds }
                        DateGroupHeader(
                            title = "$dateLabel (${groupItems.size})",
                            allSelected = allInGroup,
                            onToggleSelectAll = { onToggleSelectGroup(groupItems.map { it.toSelectedFileItem() }) }
                        )
                    }
                    items(groupItems, key = { it.id }) { video ->
                        val selected = video.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleSelect(video) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("video_item_${video.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VideoThumbnailBox(
                                uriString = video.uriString,
                                durationLabel = LocalMediaRepository.formatDuration(video.durationMs),
                                loader = thumbnailLoader,
                                modifier = Modifier
                                    .width(104.dp)
                                    .height(62.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = video.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = TransferFormatters.formatBytes(video.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onToggleFavorite(video) }, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    imageVector = if (video.uriString in favoriteUris) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = "Toggle favorite",
                                    tint = if (video.uriString in favoriteUris) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            CircularSelectBadge(selected = selected)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

// 7. FILES CATEGORY (Screen 9: Phone Storage bar + Documents, Ebooks, APKs, Archives, Large Files)
@Composable
fun FilesCategoryView(
    snapshot: LocalLibrarySnapshot,
    selectedIds: Set<String>,
    favoriteUris: Set<String>,
    onToggleSelect: (LocalMediaItem) -> Unit,
    onToggleSelectAll: (List<SelectedFileItem>) -> Unit,
    onToggleFavorite: (LocalMediaItem) -> Unit,
    onLinkFolder: () -> Unit,
    onPickFiles: () -> Unit
) {
    val zColors = LocalZentoraColors.current
    var query by rememberSaveable { mutableStateOf("") }
    var activeCategory by rememberSaveable { mutableStateOf<FileCategoryFilter?>(null) }

    BackHandler(enabled = activeCategory != null) {
        activeCategory = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        MediaSearchBar(query = query, onQueryChange = { query = it }, placeholder = "Search local files...")

        if (query.isNotBlank()) {
            val matches = remember(snapshot.allFiles, query) {
                snapshot.allFiles.filter { it.displayName.contains(query, ignoreCase = true) }
            }
            if (matches.isEmpty()) {
                CategoryEmptyState(
                    icon = Icons.Filled.FolderOpen,
                    title = "No matching files",
                    subtitle = "No indexed local files match \"$query\"."
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                    items(matches, key = { it.id }) { item ->
                        GenericMediaRow(
                            item = item,
                            selected = item.id in selectedIds,
                            isFavorite = item.uriString in favoriteUris,
                            onToggleSelect = { onToggleSelect(item) },
                            onToggleFavorite = { onToggleFavorite(item) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        } else if (activeCategory != null) {
            val cat = activeCategory!!
            val catFiles = snapshot.filesForCategory(cat)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { activeCategory = null }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to file categories", modifier = Modifier.size(20.dp))
                    Text("${cat.title} (${catFiles.size})", style = MaterialTheme.typography.titleMedium)
                }
                if (catFiles.isNotEmpty()) {
                    CircularSelectBadge(
                        selected = catFiles.all { it.id in selectedIds },
                        onClick = { onToggleSelectAll(catFiles.map { it.toSelectedFileItem() }) }
                    )
                }
            }
            if (catFiles.isEmpty()) {
                CategoryEmptyState(
                    icon = Icons.Filled.FolderOpen,
                    title = "No ${cat.title.lowercase()} indexed yet",
                    subtitle = "Link a device folder via Storage Access Framework or pick files directly.",
                    primaryActionLabel = "Pick Files (SAF)",
                    onPrimaryAction = onPickFiles,
                    secondaryActionLabel = "Link Folder (SAF)",
                    onSecondaryAction = onLinkFolder
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                    items(catFiles, key = { it.id }) { item ->
                        GenericMediaRow(
                            item = item,
                            selected = item.id in selectedIds,
                            isFavorite = item.uriString in favoriteUris,
                            onToggleSelect = { onToggleSelect(item) },
                            onToggleFavorite = { onToggleFavorite(item) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = BOTTOM_CONTENT_PADDING) {
                // Phone Storage Hero Row (real StatFs!)
                item(key = "phone_storage") {
                    val storage = snapshot.storageOverview
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onLinkFolder)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("file_manager_phone_storage"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        FileCategoryIconTile(icon = Icons.Filled.PhoneAndroid, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Phone Storage", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Total: ${TransferFormatters.formatBytes(storage.totalBytes)}   Available: ${TransferFormatters.formatBytes(storage.availableBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = { storage.usedFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = zColors.transferGreen,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }

                // 5 File Categories: Documents, Ebooks, APKs, Archives, Large Files
                items(FileCategoryFilter.entries, key = { it.name }) { category ->
                    val count = snapshot.filesForCategory(category).size
                    val (icon, tint) = when (category) {
                        FileCategoryFilter.DOCUMENTS -> Icons.Filled.Description to MaterialTheme.colorScheme.primary
                        FileCategoryFilter.EBOOKS -> Icons.Filled.MenuBook to MaterialTheme.colorScheme.tertiary
                        FileCategoryFilter.APKS -> Icons.Filled.Android to zColors.transferGreen
                        FileCategoryFilter.ARCHIVES -> Icons.Filled.Archive to MaterialTheme.colorScheme.primary
                        FileCategoryFilter.LARGE_FILES -> Icons.Filled.SdStorage to MaterialTheme.colorScheme.tertiary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { activeCategory = category }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("file_category_${category.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        FileCategoryIconTile(icon = icon, tint = tint)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${category.title} ($count)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = category.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }

                item(key = "saf_actions_footer") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onPickFiles,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("file_manager_pick_files_button")
                        ) {
                            Text("Pick Files (SAF)")
                        }
                        OutlinedButton(
                            onClick = onLinkFolder,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("file_manager_link_folder_button")
                        ) {
                            Text("Link Folder")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileCategoryIconTile(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(23.dp))
    }
}

@Composable
private fun GenericMediaRow(
    item: LocalMediaItem,
    selected: Boolean,
    isFavorite: Boolean,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val icon = when (item.kind) {
        LocalMediaKind.APK -> Icons.Filled.Android
        LocalMediaKind.ARCHIVE -> Icons.Filled.Archive
        LocalMediaKind.MUSIC -> Icons.Filled.MusicNote
        LocalMediaKind.VIDEO -> Icons.Filled.VideoLibrary
        LocalMediaKind.PHOTO -> Icons.Filled.PhotoLibrary
        LocalMediaKind.DOCUMENT -> Icons.Filled.Description
        LocalMediaKind.EBOOK -> Icons.Filled.MenuBook
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleSelect)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FileCategoryIconTile(icon = icon, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${TransferFormatters.formatBytes(item.sizeBytes)} • ${item.folderName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = "Toggle favorite",
                tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        CircularSelectBadge(selected = selected)
    }
}

@Composable
fun CategoryEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(text = title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (primaryActionLabel != null && onPrimaryAction != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onPrimaryAction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Text(primaryActionLabel)
                    }
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    OutlinedButton(
                        onClick = onSecondaryAction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
    }
}
