package md.thomas.openoura.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.Sleep
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The polysomnograph: hypnogram + aligned signal lanes + a scrubber. Port of the
// `Polysomnograph` / `HypnoCanvas` / `SignalCanvas` views in apps/ios/OuraApp/Reports.swift.
//
// One deliberate divergence, already noted in docs/clients.md: the web has a hover
// crosshair, while touch clients use a drag scrubber. Same idea, adapted to the input.

private val GUTTER_W = 76.dp
private val HYP_H = 84.dp
private val LANE_H = 44.dp
private val AXIS_H = 18.dp

private class SignalLane(val v: List<Double>, val color: Color, val dp: Int, val span: List<Double>)
private class Lane(val label: String, val unit: String, val signal: SignalLane?, val stages: List<Int>?)

@Composable
fun Polysomnograph(night: NightRow, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val lanes = remember(night) { buildLanes(night, colors.chart) }
    if (lanes.isEmpty()) return

    val win = remember(night) { nightWindow(night) }
    var cursorF by remember { mutableStateOf<Float?>(null) }

    val totalH = lanes.fold(0.dp) { acc, l -> acc + if (l.stages != null) HYP_H else LANE_H } + AXIS_H
    val density = LocalDensity.current
    var plotWidthPx by remember { mutableFloatStateOf(1f) }
    val bubbleHalfWidthPx = with(density) { 28.dp.toPx() }

    Box(
        modifier
            .fillMaxWidth()
            .height(totalH)
            .onSizeChanged { plotWidthPx = max(1f, it.width - with(density) { GUTTER_W.toPx() }) }
            .pointerInput(lanes.size) {
                val gutterPx = with(density) { GUTTER_W.toPx() }
                val plotPx = max(1f, size.width - gutterPx)
                detectTapGestures { pos ->
                    val f = ((pos.x - gutterPx) / plotPx).coerceIn(0f, 1f)
                    cursorF = if (cursorF != null && kotlin.math.abs(cursorF!! - f) < 0.03f) null else f
                }
            }
            .pointerInput(lanes.size) {
                val gutterPx = with(density) { GUTTER_W.toPx() }
                val plotPx = max(1f, size.width - gutterPx)
                detectDragGestures(
                    onDragStart = { pos ->
                        cursorF = ((pos.x - gutterPx) / plotPx).coerceIn(0f, 1f)
                    },
                    onDrag = { change, _ ->
                        cursorF = ((change.position.x - gutterPx) / plotPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = { cursorF = null },
                    onDragCancel = { cursorF = null },
                )
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            lanes.forEachIndexed { i, lane ->
                LaneRow(lane, cursorF)
                if (i < lanes.size - 1) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(colors.rule.copy(alpha = 0.25f))
                    )
                }
            }
            AxisRow(win)
        }

        cursorF?.let { f ->
            // The scrubber overlay sits above the lanes, inset past the label gutter so
            // its x maps 1:1 onto the plot area the lanes draw into.
            Box(Modifier.padding(start = GUTTER_W).fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) {
                    val x = size.width * f
                    val h = size.height - with(density) { AXIS_H.toPx() }
                    drawLine(colors.ink.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
                Text(
                    text = clockAt(win, f.toDouble()),
                    modifier = Modifier
                        .offset {
                            // centre the bubble on the cursor, clamped inside the plot
                            val half = bubbleHalfWidthPx
                            IntOffset(
                                ((plotWidthPx * f) - half).toInt().coerceIn(0, (plotWidthPx - half * 2).toInt().coerceAtLeast(0)),
                                0,
                            )
                        }
                        .background(colors.ink, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    fontFamily = Obs.mono,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.paper,
                )
            }
        }
    }
}

@Composable
private fun LaneRow(lane: Lane, cursorF: Float?) {
    val colors = Obs.colors
    val h = if (lane.stages != null) HYP_H else LANE_H
    Row(Modifier.fillMaxWidth().height(h)) {
        Column(Modifier.width(GUTTER_W)) {
            Text(lane.label, fontFamily = Obs.mono, fontSize = 10.sp, color = colors.ink2)
            Text(
                gutterValue(lane, cursorF),
                fontFamily = Obs.mono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
        }
        Box(Modifier.weight(1f).height(h)) {
            when {
                lane.stages != null -> HypnoCanvas(lane.stages, colors)
                lane.signal != null -> SignalCanvas(lane.signal, colors.rule)
            }
        }
    }
}

@Composable
private fun AxisRow(win: NightWindow) {
    val colors = Obs.colors
    val ticks = remember(win) { hourTicks(win) }
    val step = if (ticks.size > 8) 2 else 1
    var widthPx by remember { mutableFloatStateOf(1f) }
    val halfLabelPx = with(LocalDensity.current) { 16.dp.toPx() }

    Row(Modifier.fillMaxWidth().height(AXIS_H)) {
        Box(Modifier.width(GUTTER_W))
        Box(
            Modifier
                .weight(1f)
                .fillMaxSize()
                .onSizeChanged { widthPx = max(1f, it.width.toFloat()) }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                for (t in ticks) {
                    val x = size.width * ((t - win.a).toFloat() / win.span)
                    drawLine(
                        colors.rule.copy(alpha = 0.5f),
                        Offset(x, 0f),
                        Offset(x, size.height * 0.35f),
                        strokeWidth = 0.5f,
                    )
                }
            }
            ticks.forEachIndexed { idx, t ->
                if (idx % step == 0 || idx == ticks.lastIndex) {
                    val frac = ((t - win.a).toFloat() / win.span).coerceIn(0f, 1f)
                    val xOffset = (widthPx * frac - halfLabelPx)
                        .toInt()
                        .coerceIn(0, (widthPx - halfLabelPx * 2).toInt().coerceAtLeast(0))
                    Text(
                        formatHourShort((t / 60) % 24),
                        modifier = Modifier
                            .offset { IntOffset(xOffset, 0) }
                            .padding(top = 5.dp)
                            .width(32.dp),
                        textAlign = TextAlign.Center,
                        fontFamily = Obs.mono,
                        fontSize = 9.sp,
                        color = colors.muted,
                    )
                }
            }
        }
    }
}

/** Stepped clinical hypnogram: y = stage level (Awake top → Deep bottom), coloured runs. */
@Composable
private fun HypnoCanvas(stages: List<Int>, colors: ObsColors) {
    Canvas(Modifier.fillMaxSize()) {
        val n = stages.size
        if (n <= 1) return@Canvas
        val padT = 8f
        val plotH = size.height - 16f
        fun lvl(c: Int) = when (c) { 1 -> 3f; 2 -> 2f; 3 -> 1f; else -> 0f }
        fun yOf(l: Float) = padT + l / 3f * plotH
        fun xOf(i: Int) = size.width * i / (n - 1).toFloat()

        for (l in 0..3) {
            val y = yOf(l.toFloat())
            drawLine(colors.rule.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.5f)
        }

        var i = 0
        var prev: Float? = null
        while (i < n) {
            val code = stages[i]
            var j = i
            while (j < n && stages[j] == code) j++
            val x1 = xOf(i)
            val x2 = xOf(min(j, n - 1))
            val y = yOf(lvl(code))
            prev?.let { p ->
                drawLine(colors.rule.copy(alpha = 0.6f), Offset(x1, p), Offset(x1, y), strokeWidth = 0.8f)
            }
            drawLine(colors.stage(code), Offset(x1, y), Offset(x2, y), strokeWidth = 2.2f)
            prev = y
            i = j
        }
    }
}

/** Auto-scaled polyline + faint fill + dashed mean for one signal lane. */
@Composable
private fun SignalCanvas(s: SignalLane, ruleColor: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val v = s.v
        if (v.size <= 1) return@Canvas
        val lo = v.min()
        val hi = v.max()
        val rng = max(hi - lo, 1e-6)
        val pad = 5f
        fun pt(i: Int) = Offset(
            (size.width * (s.span[0] + (s.span[1] - s.span[0]) * i / (v.size - 1).toDouble())).toFloat(),
            pad + (1f - ((v[i] - lo) / rng).toFloat()) * (size.height - 2 * pad),
        )

        val line = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until v.size) lineTo(pt(i).x, pt(i).y)
        }
        val x0 = (size.width * s.span[0]).toFloat()
        val x1 = (size.width * s.span[1]).toFloat()
        val area = Path().apply {
            addPath(line)
            lineTo(x1, size.height)
            lineTo(x0, size.height)
            close()
        }
        drawPath(area, s.color.copy(alpha = 0.10f))

        val mean = v.sum() / v.size
        val my = pad + (1f - ((mean - lo) / rng).toFloat()) * (size.height - 2 * pad)
        drawLine(
            s.color.copy(alpha = 0.4f),
            Offset(x0, my),
            Offset(x1, my),
            strokeWidth = 0.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
        )
        drawPath(line, s.color, style = Stroke(1.3f))
    }
}

private fun buildLanes(night: NightRow, chart: Color): List<Lane> {
    val out = ArrayList<Lane>()
    night.stages?.takeIf { it.size > 1 }?.let {
        out.add(Lane("Hypnogram", "", null, Sleep.smooth(it, 5)))
    }
    fun sig(label: String, unit: String, v: List<Double>?, dp: Int = 0, span: List<Double>? = null) {
        if (v == null || v.size <= 1) return
        // `temp_span` records the actual coverage inside an extended sleep window, so we
        // leave a visible gap after the last trustworthy sample rather than stretching the
        // series across the whole night. See docs/clients.md.
        val coverage = span?.takeIf { it.size == 2 } ?: listOf(0.0, 1.0)
        out.add(Lane(label, unit, SignalLane(v, chart, dp, coverage), null))
    }
    val s = night.series
    sig("Heart rate", "bpm", s?.hr)
    sig("HRV", "ms", s?.hrv)
    sig("Blood O₂", "%", s?.spo2)
    sig("Skin temp", "°C", s?.temp, dp = 1, span = s?.tempSpan)
    sig("Motion", "s", s?.motion)
    return out
}

private fun gutterValue(lane: Lane, cursorF: Float?): String {
    lane.stages?.let { st ->
        val f = cursorF ?: return ""
        val code = st[(f * (st.size - 1)).toInt().coerceIn(0, st.size - 1)]
        return stageName(code)
    }
    val s = lane.signal ?: return ""
    fun format(x: Double) = if (s.dp > 0) "%.${s.dp}f".format(x) else "${x.roundToInt()}"
    if (cursorF != null) {
        val f = cursorF.toDouble()
        if (f < s.span[0] || f > s.span[1]) return "—"
        val local = (f - s.span[0]) / max(1e-9, s.span[1] - s.span[0])
        val v = s.v[(local * (s.v.size - 1)).toInt().coerceIn(0, s.v.size - 1)]
        return "${format(v)} ${lane.unit}"
    }
    return "${format(s.v.sum() / s.v.size)} ${lane.unit}"
}

// ── 24-hour sleep timeline & hour-by-hour breakdown (Oura-style) ─────────────

internal data class DaySleepSpan(
    val startFrac: Float,
    val endFrac: Float,
    val bedtimeLabel: String,
    val wakeLabel: String,
)

internal fun formatClock12h(minutesOfDay: Int): String {
    val wrapped = ((minutesOfDay % 1440) + 1440) % 1440
    val h24 = wrapped / 60
    val m = wrapped % 60
    val ampm = if (h24 < 12) "AM" else "PM"
    val h12 = when {
        h24 == 0 -> 12
        h24 > 12 -> h24 - 12
        else -> h24
    }
    return "%d:%02d %s".format(h12, m, ampm)
}

internal fun formatHourShort(hour24: Int): String {
    val h = ((hour24 % 24) + 24) % 24
    return when {
        h == 0 -> "12a"
        h < 12 -> "${h}a"
        h == 12 -> "12p"
        else -> "${h - 12}p"
    }
}

internal fun formatHm12h(hm: String?): String {
    if (hm.isNullOrBlank()) return "—"
    val parts = hm.trim().split(":")
    val h = parts.getOrNull(0)?.toIntOrNull() ?: return hm
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return formatClock12h(h * 60 + m)
}

/** Maps a time of day onto a 6:00 PM → 6:00 PM (next day) 24-hour bar. */
internal fun dayTimelineFraction(minutesOfDay: Int): Float =
    (((minutesOfDay - 18 * 60) % 1440 + 1440) % 1440) / 1440f

internal fun computeDaySleepSpan(night: NightRow): DaySleepSpan? {
    if (night.start.isNullOrBlank() || night.end.isNullOrBlank()) return null
    val win = nightWindow(night)
    val startMin = ((win.a % 1440) + 1440) % 1440
    val sFrac = dayTimelineFraction(startMin)
    val eFrac = (sFrac + win.span / 1440f).coerceIn(sFrac, 1f)
    return DaySleepSpan(
        startFrac = sFrac.coerceIn(0f, 1f),
        endFrac = eFrac,
        bedtimeLabel = formatClock12h(win.a),
        wakeLabel = formatClock12h(win.b),
    )
}

@Composable
fun DaySleepTimeline(night: NightRow?, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val span = remember(night) { night?.let(::computeDaySleepSpan) }
    val smoothed = remember(night) { night?.stages?.takeIf { it.size > 1 }?.let { Sleep.smooth(it, 5) } }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "bedtime: ${span?.bedtimeLabel ?: "—"}",
                fontFamily = Obs.mono,
                fontSize = 11.sp,
                color = colors.ink2,
            )
            Text(
                "wake: ${span?.wakeLabel ?: "—"}",
                fontFamily = Obs.mono,
                fontSize = 11.sp,
                color = colors.ink2,
            )
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            val barTop = 10.dp.toPx()
            val barH = 26.dp.toPx()
            val trackBg = colors.rule.copy(alpha = 0.25f)
            drawRoundRect(
                color = trackBg,
                topLeft = Offset(0f, barTop),
                size = Size(size.width, barH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )

            // Subtle hourly ticks and stronger 3-hour gridlines (6p, 9p, 12a, 3a, 6a, 9a, 12p, 3p, 6p).
            for (h in 0..24) {
                val x = size.width * (h / 24f)
                val major = h % 3 == 0
                drawLine(
                    color = colors.rule.copy(alpha = if (major) 0.55f else 0.22f),
                    start = Offset(x, if (major) 2.dp.toPx() else barTop),
                    end = Offset(x, if (major) size.height - 2.dp.toPx() else barTop + barH),
                    strokeWidth = if (major) 1f else 0.5f,
                )
            }

            if (span != null) {
                val xStart = size.width * span.startFrac
                val xEnd = size.width * span.endFrac
                val widthPx = max(2f, xEnd - xStart)

                if (smoothed != null && smoothed.size > 1) {
                    val n = smoothed.size
                    var i = 0
                    while (i < n) {
                        val code = smoothed[i]
                        var j = i
                        while (j < n && smoothed[j] == code) j++
                        val sx1 = xStart + widthPx * (i.toFloat() / n)
                        val sx2 = xStart + widthPx * (j.toFloat() / n)
                        drawRect(
                            color = colors.stage(code).copy(alpha = 0.9f),
                            topLeft = Offset(sx1, barTop),
                            size = Size(max(1f, sx2 - sx1), barH),
                        )
                        i = j
                    }
                } else {
                    drawRoundRect(
                        color = colors.chart.copy(alpha = 0.85f),
                        topLeft = Offset(xStart, barTop),
                        size = Size(widthPx, barH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }

                // Bedtime & wake pin markers.
                for (mx in listOf(xStart, xEnd)) {
                    drawLine(
                        color = colors.ink,
                        start = Offset(mx, 2.dp.toPx()),
                        end = Offset(mx, barTop + barH + 4.dp.toPx()),
                        strokeWidth = 1.8f,
                    )
                    drawCircle(
                        color = colors.ink,
                        radius = 3.dp.toPx(),
                        center = Offset(mx, 4.dp.toPx()),
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (h in listOf(18, 21, 0, 3, 6, 9, 12, 15, 18)) {
                Text(formatHourShort(h), fontFamily = Obs.mono, fontSize = 9.sp, color = colors.muted)
            }
        }

        if (night == null) {
            EmptyNote("Wear your ring overnight and sync to see when you slept.")
        }
    }
}

internal data class HourlySleepBucket(
    val hour24: Int,
    val label: String,
    val totalMin: Double,
    val deepMin: Double,
    val lightMin: Double,
    val remMin: Double,
    val wakeMin: Double,
    val avgHr: Double?,
)

internal fun buildHourlySleepBuckets(night: NightRow): List<HourlySleepBucket> {
    if (night.start.isNullOrBlank() || night.end.isNullOrBlank()) return emptyList()
    val win = nightWindow(night)
    val startHourAbs = win.a / 60
    val endHourAbs = (win.b - 1) / 60
    val stages = night.stages?.takeIf { it.size > 1 }?.let { Sleep.smooth(it, 5) }
    val hrSeries = night.series?.hr?.takeIf { it.size > 1 }

    val out = ArrayList<HourlySleepBucket>()
    for (hAbs in startHourAbs..endHourAbs) {
        val hStart = hAbs * 60
        val hEnd = hStart + 60
        val ovStart = max(win.a, hStart)
        val ovEnd = min(win.b, hEnd)
        val totalMin = (ovEnd - ovStart).toDouble()
        if (totalMin <= 0.0) continue

        var deepMin = 0.0
        var lightMin = 0.0
        var remMin = 0.0
        var wakeMin = 0.0
        if (stages != null) {
            val f0 = ((ovStart - win.a).toDouble() / win.span).coerceIn(0.0, 1.0)
            val f1 = ((ovEnd - win.a).toDouble() / win.span).coerceIn(0.0, 1.0)
            val i0 = (f0 * stages.size).toInt().coerceIn(0, stages.size - 1)
            val i1 = (f1 * stages.size).toInt().coerceIn(i0 + 1, stages.size)
            val count = (i1 - i0).toDouble()
            for (idx in i0 until i1) {
                when (stages[idx]) {
                    1 -> deepMin += totalMin / count
                    2 -> lightMin += totalMin / count
                    3 -> remMin += totalMin / count
                    else -> wakeMin += totalMin / count
                }
            }
        }

        val avgHr = if (hrSeries != null) {
            val f0 = ((ovStart - win.a).toDouble() / win.span).coerceIn(0.0, 1.0)
            val f1 = ((ovEnd - win.a).toDouble() / win.span).coerceIn(0.0, 1.0)
            val i0 = (f0 * hrSeries.size).toInt().coerceIn(0, hrSeries.size - 1)
            val i1 = (f1 * hrSeries.size).toInt().coerceIn(i0 + 1, hrSeries.size)
            val slice = hrSeries.subList(i0, i1).filter { it.isFinite() && it > 0.0 }
            if (slice.isNotEmpty()) slice.average() else null
        } else null

        val h24 = ((hAbs % 24) + 24) % 24
        out.add(
            HourlySleepBucket(
                hour24 = h24,
                label = formatHourShort(h24),
                totalMin = totalMin,
                deepMin = deepMin,
                lightMin = lightMin,
                remMin = remMin,
                wakeMin = wakeMin,
                avgHr = avgHr,
            )
        )
    }
    return out
}

@Composable
fun HourlySleepBars(night: NightRow, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val buckets = remember(night) { buildHourlySleepBuckets(night) }
    if (buckets.isEmpty()) {
        EmptyNote("No hourly sleep breakdown available for this night yet.")
        return
    }
    val hasStages = night.hasHypnogram
    var selectedIdx by remember(night) { mutableIntStateOf(0) }
    val safeIdx = selectedIdx.coerceIn(0, buckets.lastIndex)
    val selected = buckets[safeIdx]

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val nextHour = (selected.hour24 + 1) % 24
        val detail = buildString {
            append("${formatClock12h(selected.hour24 * 60)} – ${formatClock12h(nextHour * 60)}")
            append(" · ${selected.totalMin.roundToInt()}m")
            if (hasStages) {
                append(" · deep ${selected.deepMin.roundToInt()}m")
                append(" · light ${selected.lightMin.roundToInt()}m")
                append(" · rem ${selected.remMin.roundToInt()}m")
            }
            selected.avgHr?.let { append(" · avg ${it.roundToInt()} bpm") }
        }
        Text(detail, fontFamily = Obs.mono, fontSize = 11.sp, color = colors.ink2)

        Row(
            Modifier
                .fillMaxWidth()
                .height(92.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEachIndexed { idx, b ->
                val isSelected = idx == safeIdx
                Column(
                    Modifier
                        .weight(1f)
                        .clickable { selectedIdx = idx },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Canvas(
                        Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                    ) {
                        val barW = size.width * 0.72f
                        val x = (size.width - barW) / 2f
                        val maxH = size.height - 2f
                        val totalH = (b.totalMin / 60.0).coerceIn(0.0, 1.0).toFloat() * maxH
                        val yBase = size.height
                        if (hasStages) {
                            var cursor = yBase
                            val segments = listOf(
                                1 to b.deepMin,
                                2 to b.lightMin,
                                3 to b.remMin,
                                4 to b.wakeMin,
                            )
                            for ((code, mins) in segments) {
                                if (mins <= 0.0) continue
                                val h = ((mins / 60.0).coerceIn(0.0, 1.0).toFloat() * maxH)
                                cursor -= h
                                drawRect(
                                    color = colors.stage(code).copy(alpha = if (isSelected) 1f else 0.72f),
                                    topLeft = Offset(x, cursor),
                                    size = Size(barW, max(1f, h)),
                                )
                            }
                        } else {
                            drawRoundRect(
                                color = colors.chart.copy(alpha = if (isSelected) 1f else 0.65f),
                                topLeft = Offset(x, yBase - totalH),
                                size = Size(barW, max(2f, totalH)),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                            )
                        }
                        if (isSelected) {
                            drawRect(
                                color = colors.ink,
                                topLeft = Offset(x, yBase - totalH),
                                size = Size(barW, max(2f, totalH)),
                                style = Stroke(width = 1.2.dp.toPx()),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        b.label,
                        fontFamily = Obs.mono,
                        fontSize = 9.sp,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        color = if (isSelected) colors.ink else colors.muted,
                    )
                }
            }
        }
        Text(
            "Tap any hour bar to inspect minutes asleep, stages, and average heart rate.",
            fontFamily = Obs.prose,
            fontSize = 11.sp,
            color = colors.muted,
        )
    }
}

// ── time helpers (ports of the private helpers in Reports.swift) ─────────────

internal class NightWindow(val a: Int, val b: Int, val span: Int)

internal fun hm2min(s: String?): Int {
    val p = (s ?: "0:0").split(":").map { it.toIntOrNull() ?: 0 }
    return (p.firstOrNull() ?: 0) * 60 + (if (p.size > 1) p[1] else 0)
}

internal fun nightWindow(n: NightRow): NightWindow {
    val a = hm2min(n.start)
    var b = hm2min(n.end)
    if (b <= a) b += 1440
    return NightWindow(a, b, max(1, b - a))
}

internal fun clockAt(win: NightWindow, f: Double): String {
    val t = win.a + (win.span * f).roundToInt()
    return formatClock12h(t)
}

internal fun hourTicks(win: NightWindow): List<Int> {
    var t = ((win.a + 59) / 60) * 60
    val out = ArrayList<Int>()
    while (t <= win.b) {
        out.add(t)
        t += 60
    }
    return out
}

internal fun stageName(c: Int): String = when (c) {
    1 -> "Deep"
    2 -> "Light"
    3 -> "REM"
    else -> "Awake"
}
