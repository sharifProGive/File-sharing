package com.zentora.drop.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.media.MediaThumbnailLoader
import com.zentora.drop.model.HotspotInfo
import com.zentora.drop.model.InstalledAppItem
import com.zentora.drop.model.LocalMediaItem
import com.zentora.drop.model.PairingPayload
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.qr.QrPairingCodec
import com.zentora.drop.storage.LocalLibrarySnapshot
import com.zentora.drop.ui.components.AppIconImage
import com.zentora.drop.ui.components.CircularSelectBadge
import com.zentora.drop.ui.components.PairingDialog
import com.zentora.drop.ui.components.PhotoThumbnailImage
import com.zentora.drop.ui.theme.LocalZentoraColors

private enum class SendPickerTab(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    APPS("Apps"),
    MUSIC("Music"),
    FILES("Files")
}

// SCREEN 3A: SEND FILE SELECTION INTERFACE
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendSelectionScreen(
    library: LocalLibrarySnapshot,
    selectedMap: Map<String, SelectedFileItem>,
    thumbnailLoader: MediaThumbnailLoader,
    onToggleSelectApp: (InstalledAppItem) -> Unit,
    onToggleSelectMedia: (LocalMediaItem) -> Unit,
    onPickSafFiles: () -> Unit,
    onPickVisualMedia: () -> Unit,
    onClearSelection: () -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val zColors = LocalZentoraColors.current
    var activeTab by rememberSaveable { mutableStateOf(SendPickerTab.APPS) }
    val selectedIds = selectedMap.keys
    val totalSelectedBytes = selectedMap.values.sumOf { it.sizeBytes }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = zColors.headerStart,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("send_select_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Select Files to Send") },
                actions = {
                    IconButton(
                        onClick = onPickSafFiles,
                        modifier = Modifier.testTag("send_select_saf_add")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Pick files via SAF")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${selectedMap.size} file(s) selected",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = TransferFormatters.formatBytes(totalSelectedBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = zColors.transferGreen
                        )
                    }
                    if (selectedMap.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearSelection,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("Clear")
                        }
                    }
                    Button(
                        onClick = onContinue,
                        enabled = selectedMap.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = zColors.transferGreen,
                            contentColor = zColors.onTransferGreen
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("send_selection_continue_button")
                    ) {
                        Text("Continue", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SendPickerTab.entries) { tab ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("send_picker_tab_${tab.name.lowercase()}")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickSafFiles,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("Browse Device Files (SAF)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onPickVisualMedia,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("Photo / Video Picker", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            when (activeTab) {
                SendPickerTab.APPS -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(library.apps, key = { it.packageName }) { app ->
                            val selected = app.selectionId in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleSelectApp(app) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AppIconImage(app.packageName, thumbnailLoader, Modifier.size(44.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.appName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(TransferFormatters.formatBytes(app.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                CircularSelectBadge(selected = selected)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }

                SendPickerTab.PHOTOS -> PickerMediaList(
                    items = library.photos,
                    selectedIds = selectedIds,
                    thumbnailLoader = thumbnailLoader,
                    isPhoto = true,
                    emptyHint = "Use Photo / Video Picker above to pick real photos from your device.",
                    onToggle = onToggleSelectMedia
                )

                SendPickerTab.VIDEOS -> PickerMediaList(
                    items = library.videos,
                    selectedIds = selectedIds,
                    thumbnailLoader = thumbnailLoader,
                    isPhoto = false,
                    emptyHint = "Use Photo / Video Picker above to pick real videos from your device.",
                    onToggle = onToggleSelectMedia
                )

                SendPickerTab.MUSIC -> PickerMediaList(
                    items = library.music,
                    selectedIds = selectedIds,
                    thumbnailLoader = thumbnailLoader,
                    isPhoto = false,
                    emptyHint = "Use Browse Device Files (SAF) above to pick audio tracks.",
                    onToggle = onToggleSelectMedia
                )

                SendPickerTab.FILES -> PickerMediaList(
                    items = library.allFiles,
                    selectedIds = selectedIds,
                    thumbnailLoader = thumbnailLoader,
                    isPhoto = false,
                    emptyHint = "Use Browse Device Files (SAF) above to pick any local files.",
                    onToggle = onToggleSelectMedia
                )
            }
        }
    }
}

@Composable
private fun PickerMediaList(
    items: List<LocalMediaItem>,
    selectedIds: Set<String>,
    thumbnailLoader: MediaThumbnailLoader,
    isPhoto: Boolean,
    emptyHint: String,
    onToggle: (LocalMediaItem) -> Unit
) {
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emptyHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { media ->
            val selected = media.id in selectedIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(media) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isPhoto) {
                    PhotoThumbnailImage(
                        uriString = media.uriString,
                        loader = thumbnailLoader,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(media.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TransferFormatters.formatBytes(media.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CircularSelectBadge(selected = selected)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}

// SCREEN 3B: SEND CONNECTION QR SCREEN (Mirroring Screenshot 4 architecture with original Zentora Drop identity)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendConnectionScreen(
    deviceName: String,
    selectedCount: Int,
    selectedTotalBytes: Long,
    pairingPayload: PairingPayload?,
    connectionStatus: String,
    is5GhzSupported: Boolean,
    highSpeedEnabled: Boolean,
    hotspotInfo: HotspotInfo,
    isHotspotSupported: Boolean,
    defaultPort: Int,
    onToggleHighSpeed: (Boolean) -> Unit,
    onToggleHotspot: () -> Unit,
    onScanReceiverQr: (String) -> Boolean,
    onManualReceiverSubmit: (String, Int, String, String) -> Unit,
    onStartDirectPush: () -> Unit,
    onCopyPairingUri: (String) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val zColors = LocalZentoraColors.current
    var showScanReceiverDialog by remember { mutableStateOf(false) }
    var scanInitialTab by remember { mutableIntStateOf(0) }

    val qrUri = pairingPayload?.toUriString()
    val qrBitmap = remember(qrUri) {
        if (!qrUri.isNullOrBlank()) QrPairingCodec.generateQrBitmap(qrUri, 680) else null
    }

    if (showScanReceiverDialog) {
        PairingDialog(
            defaultPort = defaultPort,
            initialTab = scanInitialTab,
            onQrScanned = { raw ->
                val ok = onScanReceiverQr(raw)
                if (ok) onStartDirectPush()
                ok
            },
            onManualSubmit = { ip, port, token, name ->
                onManualReceiverSubmit(ip, port, token, name)
                onStartDirectPush()
            },
            onDismiss = { showScanReceiverDialog = false }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = zColors.headerStart,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onCancel, modifier = Modifier.testTag("send_connection_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel and go back")
                    }
                },
                title = { Text("Send") },
                actions = {
                    IconButton(
                        onClick = {
                            scanInitialTab = 0
                            showScanReceiverDialog = true
                        },
                        modifier = Modifier.testTag("send_connection_scan_receiver_action")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan receiver QR instead")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Ready to send $selectedCount file(s) • ${TransferFormatters.formatBytes(selectedTotalBytes)}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Centered Elevated QR Card with Overlapping Transfer-Green Emblem (Screenshot 4 pattern)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 38.dp, start = 20.dp, end = 20.dp, bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Crisp scannable QR code on pure white quiet zone
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .size(236.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Temporary Zentora Drop sender pairing QR code",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("send_connection_qr_image")
                                )
                            }
                        }

                        // Unique Temporary Connection ID + Device Name
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = pairingPayload?.connectionId ?: "ZENTORA-SESSION",
                                style = MaterialTheme.typography.labelLarge,
                                color = zColors.transferGreen
                            )
                            if (qrUri != null) {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Zentora Drop Pairing", qrUri))
                                        onCopyPairingUri("Pairing code copied to clipboard")
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copy pairing code",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "$deviceName • ${pairingPayload?.hostIp ?: "--"}:${pairingPayload?.port ?: defaultPort}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = connectionStatus,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("send_connection_status_text")
                        )

                        // Dashed separator matching reference layout
                        val dashColor = zColors.transferGreen.copy(alpha = 0.5f)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .padding(vertical = 2.dp)
                        ) {
                            drawLine(
                                color = dashColor,
                                start = Offset(0f, 0f),
                                end = Offset(size.width, 0f),
                                strokeWidth = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                            )
                        }

                        // 5G High-Speed Mode Row (genuinely tied to hardware 5 GHz support)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RocketLaunch,
                                    contentDescription = null,
                                    tint = if (is5GhzSupported) zColors.transferGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = "5 GHz Mode (High-Speed)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (is5GhzSupported) zColors.transferGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = if (is5GhzSupported) "Hardware 5 GHz Wi-Fi supported" else "2.4 GHz radio only on this device",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = highSpeedEnabled && is5GhzSupported,
                                enabled = is5GhzSupported,
                                onCheckedChange = onToggleHighSpeed,
                                modifier = Modifier.testTag("send_5g_mode_switch")
                            )
                        }
                    }
                }

                // Overlapping Top Pill Emblem
                Box(
                    modifier = Modifier
                        .offset(y = 0.dp)
                        .height(48.dp)
                        .width(96.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(zColors.transferGreen, MaterialTheme.colorScheme.primary)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Connection Instructions & Fallback Options
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("How to connect", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "1. Open Zentora Drop on the receiving phone and tap RECEIVE.\n2. Scan this QR code (or connect over the same Wi-Fi / Local Hotspot).\n3. The receiver reviews your files and taps Accept to begin verified TCP streaming.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hotspotInfo.isActive) {
                        Text(
                            text = "Hotspot SSID: ${hotspotInfo.ssid} • Passphrase: ${hotspotInfo.passphrase}",
                            style = MaterialTheme.typography.labelSmall,
                            color = zColors.transferGreen
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onToggleHotspot,
                            enabled = isHotspotSupported,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("send_connection_hotspot_button")
                        ) {
                            Icon(Icons.Filled.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (hotspotInfo.isActive) "Stop Hotspot" else "Hotspot", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                scanInitialTab = 0
                                showScanReceiverDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("send_scan_receiver_qr_button")
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Receiver", maxLines = 1)
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onCancel,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("send_connection_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    }
}
