package com.zentora.drop.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.zentora.drop.network.PermissionStatusItem
import com.zentora.drop.network.PrepItemActionType
import com.zentora.drop.ui.theme.LocalZentoraColors
import com.zentora.drop.ui.theme.ZentoraSapphire
import com.zentora.drop.ui.theme.ZentoraTransferGreen
import com.zentora.drop.ui.theme.ZentoraViolet

// SCREEN 5: DEVICE PREPARATION & PERMISSIONS (Inspired by Screenshot 6 with original Zentora illustration)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreparationsScreen(
    permissionItems: List<PermissionStatusItem>,
    onRefreshPermissions: () -> Unit,
    onLinkSafFolder: (android.net.Uri) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val zColors = LocalZentoraColors.current
    var expandedId by remember { mutableStateOf<String?>(null) }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onLinkSafFolder(uri)
        onRefreshPermissions()
    }

    // Re-inspect real OS state whenever user returns from Android Wi-Fi / Location settings
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshPermissions()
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
                    IconButton(onClick = onBack, modifier = Modifier.testTag("preparations_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Preparations") }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Dashed Android Version Advisory Box (matching Screenshot 6 clarity)
                val borderColor = MaterialTheme.colorScheme.outline
                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawRoundRect(
                            color = borderColor,
                            cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(
                                width = 1.4.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                            )
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = zColors.warningAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                "Android 13+ uses Nearby Wi-Fi Devices (neverForLocation) for Wi-Fi Direct & Local Hotspot without requesting GPS location."
                            } else {
                                "Based on Android 8–12 system rules, Wi-Fi Direct & Local Hotspot discovery require Wi-Fi + Location permission."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Button(
                    onClick = onContinue,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = zColors.transferGreen,
                        contentColor = zColors.onTransferGreen
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("preparations_next_button")
                ) {
                    Text("NEXT", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "prep_illustration") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ZentoraPrepIllustration(modifier = Modifier.size(width = 220.dp, height = 132.dp))
                }
            }

            items(permissionItems, key = { it.id }) { item ->
                val isExpanded = expandedId == item.id
                val icon = when (item.id) {
                    "camera_qr" -> Icons.Filled.CameraAlt
                    "media_saf" -> Icons.Filled.FolderOpen
                    "notifications" -> Icons.Filled.Notifications
                    "system_location", "fine_location_perm" -> Icons.Filled.LocationOn
                    else -> Icons.Filled.Wifi
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedId = if (isExpanded) null else item.id }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (item.isGranted) zColors.transferGreenContainer
                                    else MaterialTheme.colorScheme.primaryContainer
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (item.isGranted) Icons.Filled.CheckCircle else icon,
                                contentDescription = null,
                                tint = if (item.isGranted) zColors.transferGreen else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (item.isGranted) "Configured" else if (item.isRequiredForTransfer) "Required for local transfer" else "Optional",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.isGranted) zColors.transferGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Icon(
                            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = "Toggle details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (item.isGranted) {
                            Surface(
                                color = zColors.transferGreenContainer,
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(
                                    text = "READY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = zColors.transferGreen,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    when (item.actionType) {
                                        PrepItemActionType.REQUEST_RUNTIME_PERMISSION -> {
                                            item.permission?.let { singlePermissionLauncher.launch(it) }
                                        }
                                        PrepItemActionType.OPEN_WIFI_SETTINGS -> {
                                            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                Intent(Settings.Panel.ACTION_WIFI)
                                            } else {
                                                Intent(Settings.ACTION_WIFI_SETTINGS)
                                            }
                                            runCatching { context.startActivity(intent) }
                                                .onFailure {
                                                    runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                                                }
                                        }
                                        PrepItemActionType.OPEN_LOCATION_SETTINGS -> {
                                            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                        }
                                        PrepItemActionType.LINK_SAF_FOLDER -> {
                                            folderLauncher.launch(null)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, zColors.transferGreen),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(36.dp)
                                    .testTag("prep_action_${item.id}")
                            ) {
                                Text(
                                    text = item.actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = zColors.transferGreen
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Text(
                            text = item.rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 50.dp, end = 8.dp, bottom = 10.dp)
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
            }
        }
    }
}

/**
 * Original Zentora Drop geometric device-preparation Canvas illustration.
 */
@Composable
private fun ZentoraPrepIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f

        // Soft sapphire/violet concentric radar rings
        drawCircle(
            color = ZentoraSapphire.copy(alpha = 0.14f),
            radius = size.minDimension * 0.48f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = ZentoraViolet.copy(alpha = 0.22f),
            radius = size.minDimension * 0.34f,
            center = Offset(cx, cy),
            style = Stroke(width = 2.dp.toPx())
        )

        // Minimalist central Android device silhouette with active permission toggles
        val phoneW = size.width * 0.36f
        val phoneH = size.height * 0.86f
        val left = cx - phoneW / 2f
        val top = cy - phoneH / 2f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF283044), Color(0xFF1A202E))),
            topLeft = Offset(left, top),
            size = Size(phoneW, phoneH),
            cornerRadius = CornerRadius(14.dp.toPx())
        )
        drawRoundRect(
            color = ZentoraSapphire.copy(alpha = 0.65f),
            topLeft = Offset(left, top),
            size = Size(phoneW, phoneH),
            cornerRadius = CornerRadius(14.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )

        // Elevated active transfer-green switch card overlay
        val cardW = size.width * 0.54f
        val cardH = size.height * 0.28f
        val cardLeft = cx - cardW / 2f
        val cardTop = cy - cardH / 2f - 4.dp.toPx()
        drawRoundRect(
            color = Color(0xFF2E3750),
            topLeft = Offset(cardLeft, cardTop),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(10.dp.toPx())
        )
        // Line placeholder bars inside toggle card
        drawRoundRect(
            color = Color.White.copy(alpha = 0.72f),
            topLeft = Offset(cardLeft + 12.dp.toPx(), cardTop + cardH * 0.36f),
            size = Size(cardW * 0.42f, 5.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx())
        )
        // Green toggle pill ON
        val pillW = 30.dp.toPx()
        val pillH = 16.dp.toPx()
        val pillLeft = cardLeft + cardW - pillW - 10.dp.toPx()
        val pillTop = cardTop + (cardH - pillH) / 2f
        drawRoundRect(
            color = ZentoraTransferGreen,
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(8.dp.toPx())
        )
        drawCircle(
            color = Color.White,
            radius = 6.dp.toPx(),
            center = Offset(pillLeft + pillW - 8.dp.toPx(), pillTop + pillH / 2f)
        )
    }
}
