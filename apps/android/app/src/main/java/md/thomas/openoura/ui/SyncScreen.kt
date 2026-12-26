package md.thomas.openoura.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.ble.BlePermissions
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.data.Device
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.store.isValidRingKey

/**
 * Pairing instructions, the 32-hex ring-key field, the sync control and a copyable
 * diagnostics transcript. Port of `SyncView` in apps/ios/OuraApp/OuraApp.swift.
 */
@Composable
fun SyncScreen(
    ring: RingSync,
    device: Device? = null,
    onBack: () -> Unit,
    onSynced: () -> Unit,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    var key by remember { mutableStateOf(RingKeyStore.load(context) ?: "") }
    var permissionNote by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<PendingBleAction?>(null) }
    var keyCopiedNote by remember { mutableStateOf(false) }

    fun dispatch(action: PendingBleAction) {
        when (action) {
            PendingBleAction.SYNC -> if (isValidRingKey(key)) ring.sync()
            PendingBleAction.SCAN -> ring.scanNearbyRings()
            PendingBleAction.PAIR -> ring.pairNewRing()
            PendingBleAction.LOAD_SENSORS -> ring.loadSensors()
            PendingBleAction.ENABLE_SENSORS -> ring.enableRecommendedSensors()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val action = pendingAction
        pendingAction = null
        // Only the Bluetooth grants gate BLE; a denied POST_NOTIFICATIONS just hides the
        // ongoing notification, so check the live grant state rather than the returned map.
        if (BlePermissions.granted(context)) {
            permissionNote = null
            if (action != null) dispatch(action)
        } else {
            permissionNote = BlePermissions.rationale()
        }
    }

    fun requestAndRun(action: PendingBleAction) {
        if (ring.busy) return
        val toRequest = syncPermissionsToRequest(context)
        if (toRequest.isNotEmpty()) {
            pendingAction = action
            permissionLauncher.launch(toRequest)
        } else {
            dispatch(action)
        }
    }

    LaunchedEffect(ring.lastPairedKey) {
        ring.lastPairedKey?.let {
            key = it
            keyCopiedNote = false
        }
    }

    // A completed sync should refresh what is on screen behind this sheet.
    LaunchedEffect(ring.lastSummary) {
        if (ring.lastSummary != null) onSynced()
    }

    Sheet("Sync", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                "Put the ring on its charger. A worn ring advertises only intermittently, and " +
                    "it holds a single Bluetooth link — if the official app is connected on " +
                    "another phone, nothing here will find it.",
                fontFamily = Obs.prose,
                fontSize = 14.sp,
                color = colors.ink2,
            )

            Rule("scan & generation check")
            ActionRow(if (ring.busy) "Working…" else "Scan for Nearby Rings") {
                requestAndRun(PendingBleAction.SCAN)
            }
            if (ring.scannedRings.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ring.scannedRings.forEach { dev ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(colors.rule.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(dev.name, fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink)
                                Text("${dev.rssi} dBm", fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
                            }
                            Text(
                                dev.generationHint,
                                fontFamily = Obs.prose,
                                fontSize = 12.sp,
                                color = if (dev.unsupportedGen2) colors.bad else colors.ink2,
                            )
                        }
                    }
                }
            }
            Text(
                "Quick check inside the band: Gen 2 has 3 raised translucent domes (free in the " +
                    "official Oura app); Gen 3 has recessed sensors with red/green LEDs; Gen 4/5 has " +
                    "a smooth flush inner surface.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            Rule("pair a factory-reset ring")
            ActionRow(if (ring.busy) "Working…" else "Pair Factory-Reset Ring") {
                requestAndRun(PendingBleAction.PAIR)
            }
            Text(
                "Place a factory-reset ring on its charger (blue blinking LED). Pairing mints a " +
                    "new auth key on this phone and automatically turns on HR/SpO2 sensors.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            Rule("ring auth key")
            BasicTextField(
                value = key,
                onValueChange = {
                    key = it.trim()
                    keyCopiedNote = false
                    // Persist as soon as it is a valid key, not only after a successful
                    // sync — so a typed key survives an app restart even if the first
                    // sync attempt fails or is interrupted. Stored Keystore-encrypted.
                    if (isValidRingKey(key)) RingKeyStore.save(context, key)
                },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Obs.mono, fontSize = 14.sp, color = colors.ink),
                cursorBrush = SolidColor(colors.ink),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.rule.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (key.isEmpty()) "32 hex chars — pair above or paste an existing key."
                    else if (isValidRingKey(key)) "Looks like a valid key."
                    else "A ring key is exactly 32 hex characters — this one is ${key.length}.",
                    fontFamily = Obs.mono,
                    fontSize = 11.sp,
                    color = if (key.isEmpty() || isValidRingKey(key)) colors.muted else colors.bad,
                    modifier = Modifier.weight(1f),
                )
                if (isValidRingKey(key)) {
                    Spacer(Modifier.width(8.dp))
                    ActionRowInline(if (keyCopiedNote) "copied" else "copy key backup") {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("oura ring auth key", key))
                        keyCopiedNote = true
                    }
                }
            }
            ring.lastPairedSerial?.let { serial ->
                Text(
                    "Paired with $serial — keep a private backup of this key; losing it requires a factory reset.",
                    fontFamily = Obs.prose,
                    fontSize = 12.sp,
                    color = colors.ink2,
                )
            }

            ActionRow(if (ring.busy) "Syncing…" else "Connect & Sync") {
                requestAndRun(PendingBleAction.SYNC)
            }
            permissionNote?.let {
                Text(it, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.bad)
            }
            if (ring.status.isNotEmpty()) {
                Text(ring.status, fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
            }
            ring.lastSummary?.let { report ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ObsStat("serial", report.serial)
                    ObsStat("events synced", "${report.eventsSynced}")
                    ObsStat("newly inserted", "${report.inserted}")
                    ObsStat("next cursor", "${report.nextCursor}")
                }
            }

            if (isValidRingKey(key)) {
                Rule("ring sensors")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionRowInline("Read Sensors") {
                        requestAndRun(PendingBleAction.LOAD_SENSORS)
                    }
                    ActionRowInline("Enable Recommended") {
                        requestAndRun(PendingBleAction.ENABLE_SENSORS)
                    }
                }
                if (ring.sensors.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ring.sensors.forEach { f ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(colors.rule.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink)
                                    Text(
                                        when {
                                            f.mode == null -> "not reported by ring"
                                            f.enabled -> "on"
                                            else -> "off"
                                        },
                                        fontFamily = Obs.mono,
                                        fontSize = 11.sp,
                                        color = if (f.enabled) colors.ink2 else colors.muted,
                                    )
                                }
                                if (f.mode != null) {
                                    ActionRowInline(if (f.enabled) "disable" else "enable") {
                                        ring.toggleSensor(f.id, !f.enabled)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            device?.let { d ->
                val bat = ring.liveBatteryPct ?: d.batteryPct
                Rule("device & data health")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ObsStat("serial", d.serial ?: "—")
                    ObsStat("firmware", d.firmware ?: "—")
                    ObsStat(
                        "battery",
                        when {
                            bat == null -> "—"
                            ring.liveCharging -> "$bat% · charging"
                            else -> "$bat%"
                        },
                        accent = if ((bat ?: 100) < 20) colors.bad else colors.ink,
                    )
                    ObsStat("synced", listOfNotNull(d.synced, d.syncedHm).joinToString(" "))
                    ObsStat("days of data", fmt(d.daysOfData))
                    ObsStat("nights", d.nights?.toString() ?: "—")
                }
            }
        }
    }
}

private enum class PendingBleAction {
    SYNC,
    SCAN,
    PAIR,
    LOAD_SENSORS,
    ENABLE_SENSORS,
}

@Composable
internal fun ActionRowInline(label: String, onClick: () -> Unit) {
    val colors = Obs.colors
    Text(
        label,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(colors.rule.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        fontFamily = Obs.mono,
        fontSize = 12.sp,
        color = colors.ink,
    )
}

/**
 * The permissions to ask for before a manual sync: any missing Bluetooth grants, plus
 * POST_NOTIFICATIONS on API 33+ so the ongoing sync notification can show. The notification
 * grant is best-effort — a denial doesn't stop the sync, only hides its notification.
 */
private fun syncPermissionsToRequest(context: Context): Array<String> {
    val ble = BlePermissions.missing(context)
    val notif = if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
    return (ble + notif).toTypedArray()
}
