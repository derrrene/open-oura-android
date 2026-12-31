package md.thomas.openoura.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.ble.SyncScheduler
import md.thomas.openoura.diag.Diagnostics
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.update.AppUpdater
import uniffi.oura_core.backupDatabase
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Circular profile avatar with an optional sync status dot on its bottom-right corner. */
@Composable
fun ProfileCircle(
    size: Dp = 36.dp,
    showStatusDot: Boolean = true,
    syncBusy: Boolean = false,
    recentlySynced: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val circleMod = modifier
        .size(size)
        .let { m -> if (onClick != null) m.clickable(onClick = onClick) else m }

    Box(circleMod, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(colors.rule.copy(alpha = 0.42f))
                .border(1.dp, colors.ink.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val iconColor = colors.ink
            Canvas(Modifier.size(size * 0.54f)) {
                val headR = this.size.minDimension * 0.22f
                drawCircle(
                    color = iconColor,
                    radius = headR,
                    center = Offset(this.size.width / 2f, this.size.height * 0.30f),
                )
                drawArc(
                    color = iconColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(this.size.width * 0.14f, this.size.height * 0.56f),
                    size = Size(this.size.width * 0.72f, this.size.height * 0.62f),
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
        }
        if (showStatusDot) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(colors.paper)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            syncBusy -> colors.ink
                            recentlySynced -> colors.good
                            else -> colors.rule
                        }
                    )
            )
        }
    }
}

/** Right-side pull-out menu opened from the top-right Profile Circle. */
@Composable
fun ProfileDrawer(
    visible: Boolean,
    ring: RingSync,
    onDismiss: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = Obs.colors
    val context = LocalContext.current
    val version = remember { AppUpdater.currentVersionName(context) }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Row(Modifier.width(292.dp).fillMaxHeight()) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.rule))
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(colors.paper)
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileCircle(
                            size = 42.dp,
                            syncBusy = ring.busy,
                            recentlySynced = ring.wasRecentlySynced(),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Open Oura",
                                fontFamily = Obs.serif,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.ink,
                            )
                            Text(
                                "v$version",
                                fontFamily = Obs.mono,
                                fontSize = 11.sp,
                                color = colors.muted,
                            )
                        }
                        Text(
                            "✕",
                            modifier = Modifier
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            fontFamily = Obs.mono,
                            fontSize = 16.sp,
                            color = colors.ink2,
                        )
                    }

                    val statusText = when {
                        ring.busy -> "Syncing with ring…"
                        ring.liveActive -> "Live HR active"
                        ring.wasRecentlySynced() -> "Synced recently"
                        ring.hasStoredKey() -> "Ready to sync"
                        else -> "No ring paired yet"
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(colors.rule.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        ring.busy -> colors.ink
                                        ring.liveActive || ring.wasRecentlySynced() -> colors.good
                                        else -> colors.rule
                                    }
                                )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(statusText, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
                    }

                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.rule))

                    DrawerItem(
                        title = "Sync",
                        subtitle = "Connect, pair ring, scan & sensors",
                        onClick = { onDismiss(); onOpenSync() },
                    )
                    DrawerItem(
                        title = "Edit Profile & Data",
                        subtitle = "Height, weight, age, ring size & Health Connect",
                        onClick = { onDismiss(); onOpenProfile() },
                    )
                    DrawerItem(
                        title = "Updates",
                        subtitle = "Check GitHub for new app releases",
                        onClick = { onDismiss(); onOpenUpdates() },
                    )
                    DrawerItem(
                        title = "Settings",
                        subtitle = "Auto-sync, DB backup, logs & reset",
                        onClick = { onDismiss(); onOpenSettings() },
                    )

                    Spacer(Modifier.weight(1f))

                    if (ring.hasStoredKey()) {
                        ActionRow(if (ring.busy) "Syncing…" else "Sync Now") {
                            if (!ring.busy) {
                                ring.sync()
                                onDismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerItem(title: String, subtitle: String, onClick: () -> Unit) {
    val colors = Obs.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(colors.rule.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                fontFamily = Obs.serif,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            Text("›", fontFamily = Obs.mono, fontSize = 15.sp, color = colors.muted)
        }
        Text(subtitle, fontFamily = Obs.prose, fontSize = 12.sp, color = colors.muted)
    }
}

/** GitHub over-the-air updater destination. */
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { AppUpdater.currentVersionName(context) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<AppUpdater.UpdateCheck?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var downloadPct by remember { mutableStateOf<Int?>(null) }

    Sheet("Updates", onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Rule("app updates")
            ObsStat("installed", "v$currentVersion")
            ObsStat("source", AppUpdater.GITHUB_REPO)
            ActionRow(if (checkingUpdate) "Checking GitHub…" else "Check for Updates") {
                if (checkingUpdate || downloadPct != null) return@ActionRow
                checkingUpdate = true
                updateMessage = null
                scope.launch {
                    val res = AppUpdater.checkForUpdate(context)
                    updateResult = res
                    updateMessage = when (res) {
                        is AppUpdater.UpdateCheck.UpToDate ->
                            "Up to date (${res.latestTag})."
                        is AppUpdater.UpdateCheck.Failed -> res.message
                        is AppUpdater.UpdateCheck.Available -> null
                    }
                    checkingUpdate = false
                }
            }
            (updateResult as? AppUpdater.UpdateCheck.Available)?.let { avail ->
                val sizeMb = "%.1f MB".format(avail.sizeBytes / 1_048_576.0)
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Update available: ${avail.latestTag} ($sizeMb)",
                        fontFamily = Obs.mono,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.ink,
                    )
                    if (avail.notes.isNotBlank()) {
                        Text(
                            avail.notes.take(800),
                            fontFamily = Obs.prose,
                            fontSize = 13.sp,
                            color = colors.ink2,
                        )
                    }
                    ActionRow(
                        if (downloadPct != null) "Downloading $downloadPct%…"
                        else "Download & Install ${avail.latestTag}",
                    ) {
                        if (downloadPct != null) return@ActionRow
                        downloadPct = 0
                        updateMessage = null
                        scope.launch {
                            val err = AppUpdater.downloadAndInstall(
                                context = context,
                                apkUrl = avail.apkUrl,
                                apkName = avail.apkName,
                                onProgress = { pct -> downloadPct = pct },
                            )
                            downloadPct = null
                            if (err != null) updateMessage = err
                        }
                    }
                }
            }
            updateMessage?.let {
                Text(it, fontFamily = Obs.mono, fontSize = 12.sp, color = colors.ink2)
            }
            Text(
                "Updating installs over the current app and keeps your ring key and local health database intact.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
        }
    }
}

/** Auto-sync schedule, local database backup/reset, and diagnostics/log sharing. */
@Composable
fun SettingsScreen(ring: RingSync, onBack: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDiagnostics by remember { mutableStateOf(false) }
    var backupNote by remember { mutableStateOf<String?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) ring.setLowBatteryAlerts(true)
    }

    Sheet("Settings", onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Rule("auto-sync")
            val intervalLabels = listOf("15m", "30m", "1h", "6h")
            val intervals = SyncScheduler.INTERVAL_OPTIONS_MINUTES
            val selectedIdx = intervals.indexOf(ring.syncIntervalMinutes).let { if (it >= 0) it else 0 }
            Segmented(
                options = intervalLabels,
                selectedIndex = selectedIdx,
                onSelect = { idx -> ring.updateSyncInterval(intervals[idx]) },
            )
            Text(
                "Auto-syncs every 1 min while the app is open, and every ${intervalLabels[selectedIdx]} " +
                    "in the background (Android's minimum background interval is 15 min).",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            Rule("notifications")
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "low battery alert (≤ 20%)",
                    fontFamily = Obs.mono,
                    fontSize = 13.sp,
                    color = colors.ink2,
                    modifier = Modifier.weight(1f),
                )
                Segmented(
                    options = listOf("off", "on"),
                    selectedIndex = if (ring.lowBatteryAlertsEnabled) 1 else 0,
                    onSelect = { idx ->
                        val wantOn = idx == 1
                        if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            ring.setLowBatteryAlerts(wantOn)
                        }
                    },
                )
            }
            if (ring.lowBatteryAlertsEnabled) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "bedtime quiet start",
                        fontFamily = Obs.mono,
                        fontSize = 12.sp,
                        color = colors.ink2,
                        modifier = Modifier.weight(1f),
                    )
                    ActionRowInline("−") {
                        ring.setQuietHours(ring.quietStartHour - 1, ring.quietEndHour)
                    }
                    Text(
                        formatClock12h(ring.quietStartHour * 60),
                        fontFamily = Obs.mono,
                        fontSize = 12.sp,
                        color = colors.ink,
                    )
                    ActionRowInline("+") {
                        ring.setQuietHours(ring.quietStartHour + 1, ring.quietEndHour)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "wake quiet end",
                        fontFamily = Obs.mono,
                        fontSize = 12.sp,
                        color = colors.ink2,
                        modifier = Modifier.weight(1f),
                    )
                    ActionRowInline("−") {
                        ring.setQuietHours(ring.quietStartHour, ring.quietEndHour - 1)
                    }
                    Text(
                        formatClock12h(ring.quietEndHour * 60),
                        fontFamily = Obs.mono,
                        fontSize = 12.sp,
                        color = colors.ink,
                    )
                    ActionRowInline("+") {
                        ring.setQuietHours(ring.quietStartHour, ring.quietEndHour + 1)
                    }
                }
            }
            Text(
                "Silenced while the ring detects you are asleep (+1 hour after waking), during " +
                    "bedtime quiet hours, and while Android Do Not Disturb is active. Alerts " +
                    "deliver on the next sync afterward.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            Rule("data & backup")
            Text(
                "Your health data stays privately inside this phone's local SQLite database (oura.db). " +
                    "Cloud auto-backup is disabled for privacy.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            ActionRow("Export Database Backup (oura.db)") {
                backupNote = "Preparing backup…"
                scope.launch {
                    val result = exportDatabaseBackup(context)
                    backupNote = result
                }
            }
            backupNote?.let {
                Text(it, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)
            }
            ActionRow("Reset local sync database") { ring.resetLocalDatabase() }
            Text(
                "Deletes the synced database only. Your ring keeps its history, and the next " +
                    "sync drains it again from the start.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            Rule("diagnostics & logs")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Segmented(
                    options = listOf("hide", "show"),
                    selectedIndex = if (showDiagnostics) 1 else 0,
                    onSelect = { showDiagnostics = it == 1 },
                )
                Spacer(Modifier.weight(1f))
                ActionRowInline("share logs") { shareDiagnostics(context) }
                ActionRowInline("copy all") { copyDiagnostics(context) }
            }
            if (showDiagnostics) {
                val crashes = remember { Diagnostics.previousCrashes(context) }
                if (crashes.isNotEmpty()) {
                    Text(
                        "${crashes.size} previous crash log(s) retained; share/copy includes them.",
                        fontFamily = Obs.mono,
                        fontSize = 11.sp,
                        color = colors.bad,
                    )
                }
                Text(
                    Diagnostics.transcript().takeLast(20_000),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .background(colors.rule.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                    fontFamily = Obs.mono,
                    fontSize = 10.sp,
                    color = colors.ink2,
                )
            }
        }
    }
}

private suspend fun exportDatabaseBackup(context: Context): String {
    return try {
        val srcPath = DB.readPath(context)
        val srcFile = File(srcPath)
        if (!srcFile.exists()) return "No synced database yet — run a sync first."
        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dst = File(dir, "oura-backup-$stamp.db")
        val bytes = withContext(Dispatchers.IO) {
            backupDatabase(srcPath, dst.absolutePath)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dst)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_SUBJECT, "Open Oura database backup ($stamp)")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Save Open Oura backup"))
        "Exported ${"%.2f".format(bytes.toDouble() / 1_048_576.0)} MB backup (key not included)."
    } catch (e: Exception) {
        "Backup failed: ${e.message ?: e}"
    }
}

internal fun buildDiagnosticsText(context: Context): String {
    Diagnostics.flush()
    val crashes = Diagnostics.previousCrashes(context).joinToString("\n\n") {
        "── ${it.name} ──\n${it.readText()}"
    }
    var text = buildString {
        append(Diagnostics.transcript())
        if (crashes.isNotEmpty()) {
            append("\n\n══ previous crashes ══\n")
            append(crashes)
        }
    }
    RingKeyStore.load(context)?.trim()?.takeIf { it.length >= 16 }?.let { key ->
        text = text.replace(key, "[REDACTED_KEY]", ignoreCase = true)
    }
    return text
}

internal fun copyDiagnostics(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("open oura diagnostics", buildDiagnosticsText(context)))
}

internal fun shareDiagnostics(context: Context) {
    val text = buildDiagnosticsText(context)
    val dir = File(context.cacheDir, "logs").apply { mkdirs() }
    dir.listFiles()?.forEach { if (it.isFile) it.delete() }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val logFile = File(dir, "openoura-logs-$stamp.txt").apply { writeText(text) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", logFile)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Open Oura logs ($stamp)")
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share Open Oura logs"))
}
