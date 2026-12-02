package com.zentora.drop.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.model.DeviceSettings
import com.zentora.drop.model.HotspotInfo
import com.zentora.drop.model.IncomingTransferOffer
import com.zentora.drop.model.PairingPayload
import com.zentora.drop.model.WifiDirectConnectionState
import com.zentora.drop.qr.QrPairingCodec
import com.zentora.drop.ui.components.PairingDialog
import com.zentora.drop.ui.theme.LocalZentoraColors

// SCREEN 4: RECEIVE EXPERIENCE
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveFlowScreen(
    settings: DeviceSettings,
    isServerRunning: Boolean,
    pairingPayload: PairingPayload?,
    hotspotInfo: HotspotInfo,
    isHotspotSupported: Boolean,
    wifiDirectConnection: WifiDirectConnectionState,
    pendingOffer: IncomingTransferOffer?,
    onStartReceiving: (Boolean) -> Unit,
    onStopReceiving: () -> Unit,
    onToggleHotspot: () -> Unit,
    onScanSenderQr: (String) -> Boolean,
    onManualConnectToSender: (String, Int, String, String) -> Unit,
    onAcceptOffer: () -> Unit,
    onRejectOffer: () -> Unit,
    onOpenPreparations: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val zColors = LocalZentoraColors.current
    var showScannerDialog by remember { mutableStateOf(false) }
    var scannerTab by remember { mutableIntStateOf(0) }

    // Automatically start local TCP receiver listener upon opening Receive Experience
    DisposableEffect(Unit) {
        if (!isServerRunning) {
            onStartReceiving(false)
        }
        onDispose { }
    }

    if (showScannerDialog) {
        PairingDialog(
            defaultPort = settings.transferPort,
            initialTab = scannerTab,
            onQrScanned = onScanSenderQr,
            onManualSubmit = onManualConnectToSender,
            onDismiss = { showScannerDialog = false }
        )
    }

    val qrUri = pairingPayload?.toUriString()
    val qrBitmap = remember(qrUri) {
        if (!qrUri.isNullOrBlank()) QrPairingCodec.generateQrBitmap(qrUri, 620) else null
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
                    IconButton(onClick = onBack, modifier = Modifier.testTag("receive_flow_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Receive") },
                actions = {
                    IconButton(onClick = onOpenPreparations) {
                        Icon(Icons.Filled.Security, contentDescription = "Device preparations")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Explicit Receiver Approval Card (also shown inline on Screen 4!)
            if (pendingOffer != null) {
                item(key = "inline_offer_approval") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receive_inline_approval_card"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        border = BorderStroke(1.5.dp, zColors.transferGreen)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Incoming Transfer Request", style = MaterialTheme.typography.titleLarge, color = zColors.transferGreen)
                            Text(
                                text = "From ${pendingOffer.senderName} (${pendingOffer.senderAddress})",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${pendingOffer.files.size} file(s) • ${TransferFormatters.formatBytes(pendingOffer.totalBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            pendingOffer.files.take(4).forEach { file ->
                                Text(
                                    text = "• ${file.name} (${TransferFormatters.formatBytes(file.sizeBytes)})",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = onRejectOffer,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .testTag("receive_inline_reject_button")
                                ) {
                                    Text("Reject")
                                }
                                Button(
                                    onClick = onAcceptOffer,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = zColors.transferGreen,
                                        contentColor = zColors.onTransferGreen
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .testTag("receive_inline_accept_button")
                                ) {
                                    Text("Accept", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Primary Action: Scan Sender's QR Code (Screen 3 <-> Screen 4 real pairing!)
            item(key = "scan_sender_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Connect to Sender", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Scan the QR code displayed on the Sender's phone to inspect incoming files and accept the transfer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                scannerTab = 0
                                showScannerDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = zColors.transferGreen,
                                contentColor = zColors.onTransferGreen
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("receive_scan_sender_qr_button")
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan Sender QR Code", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                scannerTab = 1
                                showScannerDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("receive_manual_connect_button")
                        ) {
                            Text("Enter Sender IP & Session PIN")
                        }
                    }
                }
            }

            // Receiver Listening Status & Receiver QR Code
            item(key = "receiver_status_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(
                        1.dp,
                        if (isServerRunning) zColors.transferGreen.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    tint = if (isServerRunning) zColors.transferGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column {
                                    Text(
                                        text = if (isServerRunning) "Receiver Ready & Listening" else "Receiver Stopped",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isServerRunning) zColors.transferGreen else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Saves safely to ${settings.receiveFolderLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = { if (isServerRunning) onStopReceiving() else onStartReceiving(false) },
                                modifier = Modifier.testTag("receive_toggle_listener_button")
                            ) {
                                Text(if (isServerRunning) "Stop" else "Start")
                            }
                        }

                        if (isServerRunning && pairingPayload != null && qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(8.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Receiver QR code",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "${pairingPayload.hostIp}:${pairingPayload.port}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "PIN: ${pairingPayload.sessionToken} • ${pairingPayload.deviceName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Zentora Drop Receiver", pairingPayload.toUriString()))
                                            onCopyMessage("Receiver pairing URI copied")
                                        }
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy receiver URI")
                                    }
                                }
                            }
                        }

                        if (wifiDirectConnection.groupFormed) {
                            Text(
                                text = "Wi-Fi Direct Group IP: ${wifiDirectConnection.groupOwnerAddress ?: "192.168.49.1"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = zColors.transferGreen
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { onStartReceiving(true) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Icon(Icons.Filled.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("P2P Group", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onToggleHotspot,
                                enabled = isHotspotSupported,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("receive_hotspot_button")
                            ) {
                                Icon(Icons.Filled.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (hotspotInfo.isActive) "Stop Hotspot" else "Hotspot", maxLines = 1)
                            }
                        }

                        if (hotspotInfo.isActive) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("Local Hotspot SSID: ${hotspotInfo.ssid}", style = MaterialTheme.typography.labelLarge)
                                    Text("Passphrase: ${hotspotInfo.passphrase}", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
