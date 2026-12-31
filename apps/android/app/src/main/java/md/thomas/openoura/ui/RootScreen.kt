package md.thomas.openoura.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.ble.BlePermissions
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.VitalKind
import kotlin.math.roundToInt

/**
 * The home screen: one scrolling column, no bottom nav — the same shape as `RootView` in
 * apps/ios/OuraApp/OuraApp.swift. The hero is the most recent day; "show all N days"
 * opens the rest.
 */
@Composable
fun RootScreen(
    vm: SummaryViewModel,
    ring: RingSync,
    syncBusy: Boolean,
    recentlySynced: Boolean,
    onOpenMenu: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenDay: (String, Boolean) -> Unit,
    onOpenAllDays: () -> Unit,
    onOpenSleepDebt: () -> Unit,
    onOpenVital: (VitalKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    val s = vm.summary
    val batteryPct = ring.liveBatteryPct ?: s?.device?.batteryPct

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Header(
                loading = vm.loading,
                progress = vm.modelProgress,
                syncBusy = syncBusy,
                recentlySynced = recentlySynced,
                batteryPct = batteryPct,
                batteryCharging = ring.liveCharging,
                onOpenSync = onOpenSync,
                onOpenMenu = onOpenMenu,
            )
        }

        if (s == null) {
            item { EmptyNote("Loading…") }
            return@LazyColumn
        }

        s.error?.let { error ->
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ObsTag("no data yet")
                    Text(error, fontFamily = Obs.prose, fontSize = 14.sp, color = colors.ink2)
                    Text(
                        "Pair the ring and run a sync to populate the local database.",
                        fontFamily = Obs.prose,
                        fontSize = 13.sp,
                        color = colors.muted,
                    )
                }
            }
        }

        s.digest?.takeIf { it.isNotBlank() }?.let { digest ->
            item { Text(digest, fontFamily = Obs.prose, fontSize = 16.sp, color = colors.ink) }
        }

        item { LiveDataCard(ring = ring, onOpenSync = onOpenSync) }

        val days = s.days
        val today = days.firstOrNull() ?: java.time.LocalDate.now().toString()
        item {
            TodayCard(
                s = s,
                day = today,
                onSleep = { onOpenDay(today, true) },
                onActivity = { onOpenDay(today, false) },
            )
        }

        item { VitalsGrid(s, onOpenVital) }

        s.sleepDebt?.let { debt ->
            item { SleepDebtCard(debt, onOpenSleepDebt) }
        }

        s.illness?.let { illness ->
            item { IllnessCard(illness) }
        }

        item { CardioCard(s.cardio, s.fitness) }

        if (days.size > 1) {
            item {
                Text(
                    "show all ${days.size} days ›",
                    modifier = Modifier.clickable(onClick = onOpenAllDays),
                    fontFamily = Obs.mono,
                    fontSize = 13.sp,
                    color = colors.link,
                )
            }
        }

        if (s.modelErrors.isNotEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().obsCard(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Rule("on-device models")
                    for (e in s.modelErrors) {
                        Text(e, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.bad)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveDataCard(ring: RingSync, onOpenSync: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (BlePermissions.granted(context)) {
            ring.startLive()
        }
    }

    Column(
        Modifier.fillMaxWidth().obsCard(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).background(
                        if (ring.liveActive) colors.good else colors.rule,
                        CircleShape,
                    )
                )
                Spacer(Modifier.width(6.dp))
                ObsTag("live data")
            }
            Text(
                when {
                    ring.liveStopping -> "stopping…"
                    ring.liveActive -> "stop live"
                    !ring.hasStoredKey() -> "pair ring"
                    else -> "start live"
                },
                modifier = Modifier
                    .clickable {
                        when {
                            ring.liveStopping -> Unit
                            ring.liveActive -> ring.stopLive()
                            !ring.hasStoredKey() -> onOpenSync()
                            else -> {
                                val missing = BlePermissions.missing(context)
                                if (missing.isNotEmpty()) {
                                    permissionLauncher.launch(missing.toTypedArray())
                                } else {
                                    ring.startLive()
                                }
                            }
                        }
                    }
                    .background(colors.rule.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                fontFamily = Obs.mono,
                fontSize = 11.sp,
                color = colors.ink,
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LiveMetricColumn(
                label = "heart rate",
                value = ring.liveBpm?.toString() ?: "—",
                unit = "bpm",
                modifier = Modifier.weight(1f),
            )
            LiveMetricColumn(
                label = "hrv",
                value = ring.liveRmssd?.roundToInt()?.toString() ?: "—",
                unit = "ms",
                modifier = Modifier.weight(1f),
            )
            LiveMetricColumn(
                label = "spo₂",
                value = ring.liveSpo2?.toString() ?: "—",
                unit = "%",
                modifier = Modifier.weight(1f),
            )
        }

        if (ring.liveBpmHistory.size >= 2) {
            val history = ring.liveBpmHistory
            val minVal = (history.minOrNull() ?: 50f) - 2f
            val maxVal = (history.maxOrNull() ?: 100f) + 2f
            val range = (maxVal - minVal).coerceAtLeast(1f)
            val strokeColor = colors.ink
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                val path = Path()
                history.forEachIndexed { idx, bpm ->
                    val x = if (history.size <= 1) 0f else size.width * idx / (history.size - 1)
                    val y = size.height * (1f - (bpm - minVal) / range)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                val lastX = size.width
                val lastY = size.height * (1f - (history.last() - minVal) / range)
                drawCircle(color = strokeColor, radius = 3.dp.toPx(), center = Offset(lastX, lastY))
            }
        }

        Text(
            ring.liveStatus.ifEmpty {
                "Tap start live while wearing the ring for real-time HR, HRV, SpO₂, and battery."
            },
            fontFamily = Obs.mono,
            fontSize = 11.sp,
            color = colors.muted,
        )
    }
}

@Composable
private fun LiveMetricColumn(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    val colors = Obs.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontFamily = Obs.mono, fontSize = 10.sp, color = colors.muted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontFamily = Obs.serif, fontSize = 22.sp, color = colors.ink)
            Spacer(Modifier.width(3.dp))
            Text(
                unit,
                fontFamily = Obs.mono,
                fontSize = 10.sp,
                color = colors.muted,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun Header(
    loading: Boolean,
    progress: String?,
    syncBusy: Boolean,
    recentlySynced: Boolean,
    batteryPct: Int?,
    batteryCharging: Boolean,
    onOpenSync: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Open Oura",
                fontFamily = Obs.serif,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            Spacer(Modifier.width(8.dp))
            ObsTag("beta")
            Spacer(Modifier.weight(1f))
            BatteryBadge(
                percent = batteryPct,
                charging = batteryCharging,
                onClick = onOpenSync,
            )
            Spacer(Modifier.width(10.dp))
            ProfileCircle(
                size = 36.dp,
                syncBusy = syncBusy,
                recentlySynced = recentlySynced,
                onClick = onOpenMenu,
            )
        }
        val note = progress ?: if (loading) "reading ring data…" else null
        if (note != null) {
            Text(note, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.muted)
        }
    }
}

@Composable
private fun BatteryBadge(
    percent: Int?,
    charging: Boolean,
    onClick: () -> Unit,
) {
    val colors = Obs.colors
    val isLow = percent != null && percent <= 20 && !charging
    val accent = when {
        charging -> colors.good
        isLow -> colors.bad
        else -> colors.ink
    }
    val bg = if (isLow) colors.bad.copy(alpha = 0.14f) else colors.rule.copy(alpha = 0.35f)
    val label = when {
        percent == null -> "—"
        charging -> "⚡ $percent%"
        else -> "$percent%"
    }

    Row(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(bg, RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val fillFrac = ((percent ?: 0) / 100f).coerceIn(0f, 1f)
        Canvas(Modifier.width(18.dp).height(10.dp)) {
            val stroke = 1.2.dp.toPx()
            val bodyW = size.width - 2.5.dp.toPx()
            drawRoundRect(
                color = accent,
                topLeft = Offset(0f, 0f),
                size = Size(bodyW, size.height),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                style = Stroke(width = stroke),
            )
            // Positive cap nub on the right.
            drawRoundRect(
                color = accent,
                topLeft = Offset(bodyW + 0.8.dp.toPx(), size.height * 0.28f),
                size = Size(1.7.dp.toPx(), size.height * 0.44f),
                cornerRadius = CornerRadius(0.8.dp.toPx(), 0.8.dp.toPx()),
            )
            if (percent != null && fillFrac > 0f) {
                val pad = 1.8.dp.toPx()
                val innerW = (bodyW - pad * 2) * fillFrac
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(pad, pad),
                    size = Size(innerW.coerceAtLeast(1.5.dp.toPx()), size.height - pad * 2),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
        }
        Text(
            label,
            fontFamily = Obs.mono,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = accent,
        )
    }
}

/** The 2×2 vitals grid: nightly HRV, heart rate, skin temp, blood O₂. */
@Composable
private fun VitalsGrid(s: Summary, onOpenVital: (VitalKind) -> Unit) {
    val kinds = listOf(VitalKind.HRV, VitalKind.HEART_RATE, VitalKind.TEMP, VitalKind.OXYGEN)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (row in kinds.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (kind in row) {
                    val points = kind.series(s)
                    VitalCell(
                        tag = kind.title,
                        value = fmt(points.lastOrNull()?.value, kind.decimals),
                        unit = kind.unit,
                        modifier = Modifier.weight(1f),
                        delta = when (kind) {
                            VitalKind.HRV -> s.vitals.hrv.deltaPct
                            VitalKind.HEART_RATE -> s.vitals.rhr.deltaPct
                            else -> null
                        },
                        series = points.map { it.value },
                        baseline = kind.baseline(s),
                        deltaGoodWhenPositive = kind.goodWhenPositive,
                        onClick = { onOpenVital(kind) },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
