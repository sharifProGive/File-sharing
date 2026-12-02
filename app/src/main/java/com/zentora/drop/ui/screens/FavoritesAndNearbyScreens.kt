package com.zentora.drop.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zentora.drop.crypto.TransferFormatters
import com.zentora.drop.model.FavoriteFileItem
import com.zentora.drop.model.HotspotInfo
import com.zentora.drop.model.SelectedFileItem
import com.zentora.drop.model.WifiDirectConnectionState
import com.zentora.drop.model.WifiDirectPeer
import com.zentora.drop.ui.components.CircularSelectBadge
import com.zentora.drop.ui.theme.LocalZentoraColors

@Composable
fun FavoritesScreen(
    favorites: List<FavoriteFileItem>,
    selectedIds: Set<String>,
    onToggleSelect: (SelectedFileItem) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onOpenSendFlow: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (favorites.isEmpty()) {
        CategoryEmptyState(
            icon = Icons.Filled.Bookmark,
            title = "No pinned favorites yet",
            subtitle = "Bookmark frequently shared files from Music, Videos, Downloads, or Files for instant offline sending."
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "fav_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pinned Favorites (${favorites.size})",
                    style = MaterialTheme.typography.titleLarge
                )
                FilledTonalButton(
                    onClick = onOpenSendFlow,
                    modifier = Modifier.testTag("favorites_send_selected_button")
                ) {
                    Text("Send Selected")
                }
            }
        }

        items(favorites, key = { it.uriString }) { fav ->
            val selected = fav.id in selectedIds
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleSelect(fav.toSelectedFileItem()) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fav.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${TransferFormatters.formatBytes(fav.sizeBytes)} • ${fav.kind.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onRemoveFavorite(fav.uriString) }) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Remove favorite"
                        )
                    }
                    CircularSelectBadge(selected = selected)
                }
            }
        }
    }
}

@Composable
fun NearbyScreen(
    wifiDirectSupported: Boolean,
    wifiDirectEnabled: Boolean,
    wifiDirectDiscovering: Boolean,
    wifiDirectPeers: List<WifiDirectPeer>,
    wifiDirectConnection: WifiDirectConnectionState,
    wifiDirectStatus: String,
    hotspotInfo: HotspotInfo,
    isHotspotSupported: Boolean,
    hasWifiPermissions: Boolean,
    onOpenPreparations: () -> Unit,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onConnectPeer: (WifiDirectPeer) -> Unit,
    onToggleHotspot: () -> Unit,
    onOpenReceiveScreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zColors = LocalZentoraColors.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!hasWifiPermissions) {
            item(key = "nearby_perm_banner") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = zColors.warningAmberContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Device Preparation Needed",
                                style = MaterialTheme.typography.titleSmall,
                                color = zColors.warningAmber
                            )
                            Text(
                                text = "Enable Wi-Fi Direct permissions before scanning nearby Android devices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onOpenPreparations,
                            modifier = Modifier.testTag("nearby_open_prep_button")
                        ) {
                            Text("Prepare")
                        }
                    }
                }
            }
        }

        // Wi-Fi Direct Discovery Card
        item(key = "nearby_p2p_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi Direct Radar", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = wifiDirectStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = { if (wifiDirectDiscovering) onStopDiscovery() else onStartDiscovery() },
                            enabled = wifiDirectSupported,
                            modifier = Modifier
                                .height(46.dp)
                                .testTag("nearby_scan_p2p_button")
                        ) {
                            Icon(
                                imageVector = if (wifiDirectDiscovering) Icons.Filled.StopCircle else Icons.Filled.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (wifiDirectDiscovering) "Stop" else "Scan")
                        }
                    }

                    if (wifiDirectConnection.groupFormed) {
                        Surface(
                            color = zColors.transferGreenContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Wifi, contentDescription = null, tint = zColors.transferGreen)
                                Text(
                                    text = "Connected • Group IP: ${wifiDirectConnection.groupOwnerAddress ?: "Pending"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = zColors.transferGreen
                                )
                            }
                        }
                    }

                    if (!wifiDirectEnabled) {
                        Text(
                            text = "Wi-Fi Direct radio is currently off or unsupported on this hardware. Use Local Hotspot Fallback or QR Pairing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (wifiDirectPeers.isNotEmpty()) {
            items(wifiDirectPeers, key = { it.deviceAddress }) { peer ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(peer.deviceName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${peer.statusLabel} • ${peer.deviceAddress}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(onClick = { onConnectPeer(peer) }, modifier = Modifier.height(44.dp)) {
                            Text("Connect")
                        }
                    }
                }
            }
        }

        // Local-Only Hotspot Fallback Card
        item(key = "nearby_hotspot") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.WifiTethering, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Text("Local-Only Hotspot Fallback", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Creates a private local Wi-Fi link (Android 8.0+) without sharing mobile data when Wi-Fi Direct cannot negotiate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hotspotInfo.isActive) {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("SSID: ${hotspotInfo.ssid}", style = MaterialTheme.typography.labelLarge)
                                Text("Password: ${hotspotInfo.passphrase}", style = MaterialTheme.typography.labelMedium)
                                Text("Host IP: ${hotspotInfo.hostIp}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onToggleHotspot,
                            enabled = isHotspotSupported,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("nearby_toggle_hotspot_button")
                        ) {
                            Text(if (hotspotInfo.isActive) "Stop Hotspot" else "Start Hotspot")
                        }
                        OutlinedButton(
                            onClick = onOpenReceiveScreen,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("nearby_open_receive_button")
                        ) {
                            Text("Receive Mode")
                        }
                    }
                }
            }
        }

        item(key = "nearby_prep_link") {
            HorizontalDivider()
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = onOpenPreparations,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Device Preparation & Permissions")
            }
        }
    }
}
