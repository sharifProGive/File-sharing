package com.zentora.drop.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

enum class PrepItemActionType {
    REQUEST_RUNTIME_PERMISSION,
    OPEN_WIFI_SETTINGS,
    OPEN_LOCATION_SETTINGS,
    LINK_SAF_FOLDER
}

data class PermissionStatusItem(
    val id: String,
    val permission: String?,
    val title: String,
    val rationale: String,
    val isGranted: Boolean,
    val isRequiredForTransfer: Boolean,
    val actionType: PrepItemActionType,
    val actionLabel: String
)

object PermissionsHelper {

    fun requiredTransferPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    fun inspectPermissions(context: Context, linkedFoldersCount: Int = 0): List<PermissionStatusItem> = buildList {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiOn = runCatching { wifiMgr?.isWifiEnabled == true }.getOrDefault(false)
        val locationMgr = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locationOn = locationMgr != null && runCatching { LocationManagerCompat.isLocationEnabled(locationMgr) }.getOrDefault(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                PermissionStatusItem(
                    id = "nearby_wifi",
                    permission = Manifest.permission.NEARBY_WIFI_DEVICES,
                    title = "Nearby Wi-Fi Access",
                    rationale = "Required on Android 13+ (API 33+) for Wi-Fi Direct peer discovery and Local-Only Hotspot. Uses neverForLocation so GPS location is not required.",
                    isGranted = isGranted(context, Manifest.permission.NEARBY_WIFI_DEVICES),
                    isRequiredForTransfer = true,
                    actionType = PrepItemActionType.REQUEST_RUNTIME_PERMISSION,
                    actionLabel = "ALLOW"
                )
            )
        } else {
            add(
                PermissionStatusItem(
                    id = "fine_location_perm",
                    permission = Manifest.permission.ACCESS_FINE_LOCATION,
                    title = "Nearby Wi-Fi (Location Permission)",
                    rationale = "Android 8–12 (API 26–32) requires Fine Location permission for Wi-Fi Direct peer scanning and Local-Only Hotspot.",
                    isGranted = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION),
                    isRequiredForTransfer = true,
                    actionType = PrepItemActionType.REQUEST_RUNTIME_PERMISSION,
                    actionLabel = "ALLOW"
                )
            )
            add(
                PermissionStatusItem(
                    id = "system_location",
                    permission = null,
                    title = "System Location Service",
                    rationale = "Android 8–12 requires system Location toggle to be turned ON for Wi-Fi Direct discovery.",
                    isGranted = locationOn,
                    isRequiredForTransfer = true,
                    actionType = PrepItemActionType.OPEN_LOCATION_SETTINGS,
                    actionLabel = "OPEN"
                )
            )
        }

        add(
            PermissionStatusItem(
                id = "wifi_radio",
                permission = null,
                title = "Wi-Fi & Wi-Fi Direct Radio",
                rationale = "Keep Wi-Fi turned ON to discover nearby Wi-Fi Direct devices or exchange files over local LAN/Hotspot.",
                isGranted = wifiOn,
                isRequiredForTransfer = true,
                actionType = PrepItemActionType.OPEN_WIFI_SETTINGS,
                actionLabel = "OPEN"
            )
        )

        add(
            PermissionStatusItem(
                id = "camera_qr",
                permission = Manifest.permission.CAMERA,
                title = "Camera for QR Pairing",
                rationale = "Optional. Used strictly while scanning a peer's Zentora Drop QR code.",
                isGranted = isGranted(context, Manifest.permission.CAMERA),
                isRequiredForTransfer = false,
                actionType = PrepItemActionType.REQUEST_RUNTIME_PERMISSION,
                actionLabel = "ALLOW"
            )
        )

        add(
            PermissionStatusItem(
                id = "media_saf",
                permission = null,
                title = "Media & Folder Access (SAF)",
                rationale = "Zentora Drop respects Android Scoped Storage—no broad storage permission needed. Link a device folder or use Photo Picker to browse local media ($linkedFoldersCount folder(s) linked).",
                isGranted = linkedFoldersCount > 0,
                isRequiredForTransfer = false,
                actionType = PrepItemActionType.LINK_SAF_FOLDER,
                actionLabel = "LINK"
            )
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                PermissionStatusItem(
                    id = "notifications",
                    permission = Manifest.permission.POST_NOTIFICATIONS,
                    title = "Background Transfer Notifications",
                    rationale = "Shows live foreground transfer speed, progress, and quick Cancel controls when the app is in the background.",
                    isGranted = isGranted(context, Manifest.permission.POST_NOTIFICATIONS),
                    isRequiredForTransfer = false,
                    actionType = PrepItemActionType.REQUEST_RUNTIME_PERMISSION,
                    actionLabel = "ALLOW"
                )
            )
        }
    }

    fun hasWifiTransferPermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun isGranted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
