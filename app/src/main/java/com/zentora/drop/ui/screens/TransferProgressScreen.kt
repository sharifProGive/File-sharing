package com.zentora.drop.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.model.ActiveTransferProgress
import com.zentora.drop.model.TransferDirection
import com.zentora.drop.model.TransferStatus
import com.zentora.drop.ui.theme.LocalZentoraColors

// SCREEN 11: DEDICATED REAL-TIME TRANSFER PROGRESS SCREEN
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferProgressScreen(
    progress: ActiveTransferProgress,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onOpenHistory: () -> Unit
) {
    BackHandler(onBack = onDone)
    val zColors = LocalZentoraColors.current
    val accentColor = when (progress.status) {
        TransferStatus.COMPLETED -> zColors.transferGreen
        TransferStatus.FAILED, TransferStatus.REJECTED -> MaterialTheme.colorScheme.error
        TransferStatus.CANCELLED -> zColors.warningAmber
        else -> MaterialTheme.colorScheme.primary
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = zColors.headerStart,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onDone, modifier = Modifier.testTag("progress_screen_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        if (progress.direction == TransferDirection.SEND) "Sending Files" else "Receiving Files"
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (progress.status == TransferStatus.IDLE) {
                Spacer(modifier = Modifier.height(40.dp))
                Text(
                    text = "No Active Transfer",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Select files and tap SEND or RECEIVE to start a direct offline TCP transfer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(onClick = onDone, modifier = Modifier.height(48.dp)) {
                    Text("Back to Library")
                }
                return@Column
            }

            // Connection Status Pill
            Surface(
                color = accentColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = "${connectionStatusLabel(progress.status)} • ${progress.peerName.ifBlank { "Peer" }}",
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            // Circular Actual Percentage Dial
            Box(
                modifier = Modifier.size(164.dp),
                contentAlignment = Alignment.Center
            ) {
                if (progress.status == TransferStatus.PREPARING ||
                    progress.status == TransferStatus.CONNECTING ||
                    progress.status == TransferStatus.AWAITING_APPROVAL ||
                    progress.status == TransferStatus.VERIFYING
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 10.dp,
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                } else {
                    CircularProgressIndicator(
                        progress = { progress.overallFraction },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 10.dp,
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (progress.status == TransferStatus.COMPLETED) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = "Completed", tint = accentColor, modifier = Modifier.size(34.dp))
                    } else if (progress.status == TransferStatus.FAILED || progress.status == TransferStatus.REJECTED) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = "Failed", tint = accentColor, modifier = Modifier.size(34.dp))
                    }
                    Text(
                        text = "${(progress.overallFraction * 100f).toInt()}%",
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${progress.currentFileIndex.coerceAtLeast(1)} / ${progress.totalFiles.coerceAtLeast(1)} files",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Detailed File Telemetry Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = progress.currentFileName.ifBlank { "Preparing stream..." },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    LinearProgressIndicator(
                        progress = { progress.currentFileFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Transferred: ${TransferFormatters.formatBytes(progress.overallBytesTransferred)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Total: ${TransferFormatters.formatBytes(progress.overallTotalBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Real-time Speed & ETA Metrics Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    icon = Icons.Filled.Speed,
                    label = "LIVE SPEED",
                    value = TransferFormatters.formatSpeed(progress.speedBytesPerSecond),
                    tint = zColors.transferGreen,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    icon = Icons.Filled.Timer,
                    label = "EST. REMAINING",
                    value = TransferFormatters.formatEta(progress.etaSeconds),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }

            if (progress.resumedBytes > 0L || progress.verifiedSha256Count > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (progress.resumedBytes > 0L) {
                        Surface(color = zColors.warningAmberContainer, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                text = "Resumed ${TransferFormatters.formatBytes(progress.resumedBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = zColors.warningAmber,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    if (progress.verifiedSha256Count > 0) {
                        Surface(color = zColors.transferGreenContainer, shape = RoundedCornerShape(10.dp)) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = zColors.transferGreen, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "SHA-256 Verified: ${progress.verifiedSha256Count}/${progress.totalFiles}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = zColors.transferGreen
                                )
                            }
                        }
                    }
                }
            }

            if (!progress.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = progress.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (progress.isActive) {
                OutlinedButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("progress_screen_cancel_button")
                ) {
                    Icon(Icons.Filled.Cancel, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cancel Transfer")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("progress_view_history_button")
                    ) {
                        Text("History")
                    }
                    Button(
                        onClick = onDone,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = zColors.transferGreen,
                            contentColor = zColors.onTransferGreen
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("progress_done_button")
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun connectionStatusLabel(status: TransferStatus): String = when (status) {
    TransferStatus.IDLE -> "Idle"
    TransferStatus.PREPARING -> "Computing SHA-256"
    TransferStatus.CONNECTING -> "Opening Local TCP Socket"
    TransferStatus.AWAITING_APPROVAL -> "Awaiting Approval"
    TransferStatus.TRANSFERRING -> "Streaming Over Local TCP"
    TransferStatus.VERIFYING -> "Verifying SHA-256 Integrity"
    TransferStatus.COMPLETED -> "Verified & Completed"
    TransferStatus.CANCELLED -> "Transfer Cancelled"
    TransferStatus.REJECTED -> "Declined"
    TransferStatus.FAILED -> "Transfer Failed"
}
