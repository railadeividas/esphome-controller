package com.example.esphomecontroller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.esphomecontroller.api.*
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * Live chart of a sensor's values while its controls sheet is open. History starts when the sheet opens and is kept
 * in memory only; the look comes from Settings › Chart ([ChartSettings]).
 */
@Composable
fun SensorChartPanel(entity: Entity, platform: Platform.Sensor, settings: ChartSettings) {
    val history = remember(entity.stableId) { SensorHistory(settings.historyPoints) }
    var version by remember { mutableIntStateOf(0) }
    val now = rememberNow()
    LaunchedEffect(entity.stableId, entity.state) {
        (entity.state as? EntityState.Numeric)?.let { history.add(System.currentTimeMillis(), it.value); version++ }
    }
    var window by remember(settings.windowSeconds) { mutableIntStateOf(settings.windowSeconds) }

    val unit = platform.unit
    fun fmt(v: Float) = "${formatNumber(v, platform.decimals)} $unit".trim()
    val view = remember(version, now, window) { chartWindow(history.points, window, now) }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (settings.windowChips) WindowChips(window) { window = it }
        val height = settings.heightDp.dp
        if (view == null) {
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                Text(
                    if (entity.state is EntityState.Numeric) "Collecting values…" else "Waiting for a value",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            ChartCanvas(view, settings, entity.deviceClass, platform, ::fmt, Modifier.fillMaxWidth().height(height))
        }
        // Stats cover the values received in the window, or the carried-in value when none arrived.
        val values = (view?.inside?.ifEmpty { view.points } ?: emptyList()).map { it.value }
        if (settings.stats) chartStats(values)?.let { s ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Min" to s.min, "Avg" to s.avg, "Max" to s.max).forEach { (label, v) ->
                    Column(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(fmt(v), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        val count = view?.inside?.size ?: 0
        Text(
            "$count value${if (count == 1) "" else "s"} · ${if (window == 0) "since opened" else "last ${ChartSettings.windowLabel(window)}"}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * On/off timeline of a binary sensor while its controls sheet is open: amber where it was on, how long it was on in
 * the window, and its last changes. Memory only, like the sensor chart; shares the chart's window settings.
 */
@Composable
fun BinaryTimelinePanel(entity: Entity, settings: ChartSettings) {
    val history = remember(entity.stableId) { SensorHistory(settings.historyPoints) }
    var version by remember { mutableIntStateOf(0) }
    val now = rememberNow()
    LaunchedEffect(entity.stableId, entity.state) {
        val on = (entity.state as? EntityState.OnOff)?.on ?: return@LaunchedEffect
        val value = if (on) 1f else 0f
        // Only changes matter; a repeated state (for example after a reconnect) is not a new segment.
        if (history.points.lastOrNull()?.value != value) { history.add(System.currentTimeMillis(), value); version++ }
    }
    var window by remember(settings.windowSeconds) { mutableIntStateOf(settings.windowSeconds) }
    val view = remember(version, now, window) { chartWindow(history.points, window, now) }
    val scheme = MaterialTheme.colorScheme
    val onColor = LocalAppColors.current.warm
    val muted = scheme.onSurfaceVariant
    val caption = MaterialTheme.typography.bodySmall

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (settings.windowChips) WindowChips(window) { window = it }
        if (view == null) {
            Box(Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.Center) { Text("Waiting for a value", style = caption, color = muted) }
            return@Column
        }
        val segments = onSegments(view)
        val track = scheme.surfaceVariant
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            drawRoundRect(track, cornerRadius = CornerRadius(8.dp.toPx()))
            val duration = (view.end - view.start).coerceAtLeast(1).toFloat()
            segments.forEach { (a, b) ->
                val x0 = (a - view.start) / duration * size.width
                val w = ((b - a) / duration * size.width).coerceAtLeast(2.dp.toPx()).coerceAtMost(size.width - x0)
                drawRoundRect(onColor, Offset(x0, 0f), Size(w, size.height), CornerRadius(4.dp.toPx()))
            }
        }
        val onMs = segments.sumOf { it.second - it.first }
        val span = (view.end - view.start).coerceAtLeast(1)
        Row(Modifier.fillMaxWidth()) {
            Text(
                "${binaryStateText(true, entity.deviceClass)} ${durationText(onMs)} (${onMs * 100 / span} %) · ${if (window == 0) "since opened" else "last ${ChartSettings.windowLabel(window)}"}",
                Modifier.weight(1f), style = caption, color = muted,
            )
            Text("now", style = caption, color = muted)
        }
        // Latest changes first; the first value is the state when the sheet opened, not a change.
        val changes = history.points.drop(1).takeLast(4).reversed()
        if (changes.isNotEmpty()) Column {
            changes.forEachIndexed { i, p ->
                if (i > 0) HorizontalDivider(color = scheme.surfaceVariant)
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(binaryStateText(p.value > 0.5f, entity.deviceClass), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(agoText(now - p.time), style = caption, color = muted)
                }
            }
        }
    }
}

/** Current time, updated every second so charts and "ago" texts keep moving between updates. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return now
}

@Composable
private fun WindowChips(window: Int, onPick: (Int) -> Unit) {
    // Chips are 32 dp inside 48 dp touch targets; count only the chips.
    Row(Modifier.fillMaxWidth().trimVertical((TouchTarget - 32.dp) / 2), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChartSettings.WINDOWS.forEach { (seconds, label) ->
            FilterChip(selected = window == seconds, onClick = { onPick(seconds) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ChartCanvas(view: ChartWindow, settings: ChartSettings, deviceClass: String, platform: Platform.Sensor, fmt: (Float) -> String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val sheet = LocalAppColors.current.sheet
    val lineColor = when (settings.color) {
        ChartColor.PRIMARY -> scheme.primary
        ChartColor.DEVICE_CLASS -> deviceClassColor(deviceClass)?.let { Color(it) } ?: scheme.primary
        ChartColor.NEUTRAL -> scheme.onSurfaceVariant
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 11.sp, color = scheme.onSurfaceVariant)
    val pillStyle = TextStyle(fontSize = 12.sp, color = scheme.onSurface)
    val timeShort = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val timeLong = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    var scrubX by remember { mutableStateOf<Float?>(null) }

    val values = view.points.map { it.value }
    val (lo, hi) = chartRange(values)
    val dataLo = values.min(); val dataHi = values.max()
    val span = dataHi - dataLo
    val labelDecimals = if (span < 5f) (platform.decimals ?: 1).coerceIn(1, 2) else 0
    val ticks = (0..3).map { i -> if (span < 1e-6f) dataLo + (i - 1.5f) / 1.5f * 0.88f else dataLo + span * i / 3f }

    val input = if (settings.scrub) Modifier.pointerInput(Unit) {
        // Consume the whole gesture so dragging across the chart never scrolls or drags the sheet.
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume(); scrubX = down.position.x
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume(); scrubX = change.position.x
            }
            scrubX = null
        }
    } else Modifier

    Canvas(modifier.then(input)) {
        val tickLabels = ticks.map { measurer.measure(formatNumber(it, labelDecimals), labelStyle) }
        val left = if (settings.axis) tickLabels.maxOf { it.size.width } + 6.dp.toPx() else 2.dp.toPx()
        val right = size.width - 6.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - (if (settings.axis) 18.dp else 4.dp).toPx()
        val duration = (view.end - view.start).coerceAtLeast(1).toFloat()
        fun x(t: Long) = left + (t - view.start) / duration * (right - left)
        fun y(v: Float) = top + (hi - v) / (hi - lo) * (bottom - top)

        ticks.forEachIndexed { i, v ->
            val yy = y(v)
            if (settings.grid) drawLine(scheme.surfaceVariant, Offset(left, yy), Offset(right, yy), 1.dp.toPx(), pathEffect = if (i == 0) null else PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
            if (settings.axis) tickLabels[i].let { drawText(it, topLeft = Offset(left - 6.dp.toPx() - it.size.width, yy - it.size.height / 2f)) }
        }
        if (settings.axis) {
            val start = measurer.measure(timeShort.format(Date(view.start)), labelStyle)
            drawText(start, topLeft = Offset(left, size.height - start.size.height))
            val nowLabel = measurer.measure("now", labelStyle)
            drawText(nowLabel, topLeft = Offset(right - nowLabel.size.width, size.height - nowLabel.size.height))
        }

        val pts = view.points.map { Offset(x(it.time), y(it.value)) } + Offset(x(view.end), y(view.points.last().value))
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val a = pts[i - 1]; val b = pts[i]
                when (settings.line) {
                    ChartLine.STRAIGHT -> lineTo(b.x, b.y)
                    ChartLine.STEP -> { lineTo(b.x, a.y); lineTo(b.x, b.y) }
                    ChartLine.SMOOTH -> { val m = (a.x + b.x) / 2; cubicTo(m, a.y, m, b.y, b.x, b.y) }
                }
            }
        }
        if (settings.fill) {
            val area = Path().apply { addPath(line); lineTo(pts.last().x, bottom); lineTo(pts.first().x, bottom); close() }
            drawPath(area, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0f)), startY = top, endY = bottom))
        }
        drawPath(line, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val last = pts[pts.size - 2]
        drawCircle(lineColor.copy(alpha = 0.22f), 9.dp.toPx(), last)
        drawCircle(lineColor, 5.dp.toPx(), last)
        drawCircle(sheet, 5.dp.toPx(), last, style = Stroke(2.dp.toPx()))

        scrubX?.let { raw ->
            val sx = raw.coerceIn(left, right)
            val t = view.start + ((sx - left) / (right - left) * duration).toLong()
            val near = view.points.lastOrNull { it.time <= t } ?: view.points.first()
            val sy = y(near.value)
            drawLine(scheme.onSurfaceVariant, Offset(sx, top), Offset(sx, bottom), 1.dp.toPx())
            drawCircle(scheme.surfaceContainerLow, 4.dp.toPx(), Offset(sx, sy))
            drawCircle(lineColor, 4.dp.toPx(), Offset(sx, sy), style = Stroke(2.dp.toPx()))
            val text = measurer.measure("${fmt(near.value)} · ${timeLong.format(Date(t))}", pillStyle)
            val pw = text.size.width + 16.dp.toPx(); val ph = text.size.height + 6.dp.toPx()
            val px = (sx - pw / 2).coerceIn(left, (right - pw).coerceAtLeast(left))
            drawRoundRect(scheme.surfaceVariant, Offset(px, top), Size(pw, ph), CornerRadius(ph / 2))
            drawText(text, topLeft = Offset(px + 8.dp.toPx(), top + 3.dp.toPx()))
        }
    }
}
