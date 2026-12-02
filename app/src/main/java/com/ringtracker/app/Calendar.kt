package com.ringtracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

enum class DayKind { RING, BREAK }

data class DayInfo(
    val kind: DayKind,
    val planned: Boolean,
    val label: String,
    val detail: String
)

/**
 * Turns the ring log into one entry per calendar day.
 * Past days come from what you actually tapped. From the most recent entry onward the calendar
 * projects the usual pattern (3 rings, then a 7-day break) and redraws whenever you log something.
 */
object CalendarModel {

    private data class Seg(
        val kind: DayKind,
        val start: LocalDate,
        val end: LocalDate,
        val ringNum: Int,
        val closed: Boolean
    )

    private val fmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

    /** Title of break-week events in the phone calendar: the Russian flag (U+1F1F7 U+1F1FA). */
    private const val BREAK_TITLE = "🇷🇺"

    private fun kindOf(e: RingEntry): DayKind =
        if (e.kind == RingKind.RING_IN) DayKind.RING else DayKind.BREAK

    private fun lengthOf(k: DayKind): Long =
        if (k == DayKind.RING) Cycle.RING_DAYS else Cycle.BREAK_DAYS

    private fun segments(d: Data, today: LocalDate): List<Seg> {
        val entries = d.ring.sortedWith(compareBy<RingEntry>({ it.date }, { it.createdAt }))
        if (entries.isEmpty()) return emptyList()

        val segs = mutableListOf<Seg>()

        // Steps you actually recorded: each lasts until the next recorded step.
        for (i in 0 until entries.size - 1) {
            val e = entries[i]
            segs.add(Seg(kindOf(e), e.date, entries[i + 1].date, e.ringNum, true))
        }

        // The current step. If it's overdue you are still wearing it, so it runs through today
        // and the next step is projected to start today.
        val last = entries.last()
        var kind = kindOf(last)
        var ringNum = last.ringNum
        var end = last.date.plusDays(lengthOf(kind))
        if (end.isBefore(today)) end = today
        segs.add(Seg(kind, last.date, end, ringNum, false))
        var cursor = end

        // Projection: usual pattern from here on.
        val horizon = today.plusDays(900)
        while (cursor.isBefore(horizon)) {
            if (kind == DayKind.RING) {
                if (Cycle.endsSet(ringNum)) {
                    kind = DayKind.BREAK
                    ringNum = 0
                } else {
                    ringNum += 1
                }
            } else {
                kind = DayKind.RING
                ringNum = 1
            }
            val next = cursor.plusDays(lengthOf(kind))
            segs.add(Seg(kind, cursor, next, ringNum, false))
            cursor = next
        }
        return segs
    }

    /** One all-day event per ring or break stretch, for adding to a phone calendar. */
    data class ExportEvent(
        val title: String,
        val start: LocalDate,
        val endExclusive: LocalDate,
        val isBreak: Boolean,
        val planned: Boolean
    )

    fun exportEvents(d: Data, today: LocalDate, daysAhead: Long): List<ExportEvent> {
        val from = today.minusDays(90)
        val to = today.plusDays(daysAhead)
        return segments(d, today)
            .filter { it.start.isBefore(to) && it.end.isAfter(from) && it.end.isAfter(it.start) }
            .map { s ->
                val planned = s.start.isAfter(today)
                val title = if (s.kind == DayKind.RING) {
                    "Ring ${Cycle.ringInSet(s.ringNum)} of ${Cycle.RINGS}" + if (planned) " (planned)" else ""
                } else {
                    BREAK_TITLE
                }
                ExportEvent(title, s.start, s.end, s.kind == DayKind.BREAK, planned)
            }
    }

    fun build(d: Data, today: LocalDate): Map<LocalDate, DayInfo> {
        val segs = segments(d, today)
        if (segs.isEmpty()) return emptyMap()

        val map = HashMap<LocalDate, DayInfo>()
        for (s in segs) {
            val len = lengthOf(s.kind)
            var day = s.start
            var n = 1
            while (day.isBefore(s.end)) {
                val label = when {
                    n != 1 -> ""
                    s.kind == DayKind.RING -> "Ring ${Cycle.ringInSet(s.ringNum)}"
                    else -> "Break"
                }
                val over = if (n > len) " (overdue, still in)" else ""
                val core = if (s.kind == DayKind.RING) {
                    "Ring ${Cycle.ringInSet(s.ringNum)} of ${Cycle.RINGS}, day $n of $len$over"
                } else {
                    "Break week, day $n of $len$over"
                }
                val tail = when {
                    s.closed -> "changed ${fmt.format(s.end)}"
                    s.kind == DayKind.RING -> "next step ${fmt.format(s.end)}"
                    else -> "ring 1 goes in ${fmt.format(s.end)}"
                }
                map[day] = DayInfo(s.kind, day.isAfter(today), label, "$core. $tail.")
                day = day.plusDays(1)
                n += 1
            }
        }
        return map
    }

    /** Every day you were bleeding, from "started" through "stopped" (or through today). */
    fun bleedDays(d: Data, today: LocalDate): Set<LocalDate> {
        val out = HashSet<LocalDate>()
        val sorted = d.bleed.sortedWith(compareBy<BleedEntry>({ it.date }, { it.createdAt }))
        var start: LocalDate? = null
        for (b in sorted) {
            if (b.kind == BleedKind.START) {
                if (start == null) start = b.date
            } else if (start != null) {
                addRange(out, start, b.date)
                start = null
            }
        }
        if (start != null) {
            addRange(out, start, if (today.isBefore(start)) start else today)
        }
        return out
    }

    private fun addRange(out: MutableSet<LocalDate>, from: LocalDate, to: LocalDate) {
        var day = from
        while (!day.isAfter(to)) {
            out.add(day)
            day = day.plusDays(1)
        }
    }
}

private val RingColor = Color(0xFF3F6B5E)
private val BreakColor = Color(0xFFC0623A)
private val BleedColor = Color(0xFFB3261E)
private val InkColor = Color(0xFF1C1B1F)

@Composable
fun CalendarScreen(data: Data, onBack: () -> Unit, onExport: () -> Unit) {
    val today = LocalDate.now()
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    val days = remember(data) { CalendarModel.build(data, today) }
    val bleed = remember(data) { CalendarModel.bleedDays(data, today) }

    val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")
    val dayFmt = DateTimeFormatter.ofPattern("EEEE, MMM d")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("< Back") }
            Text("Calendar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        if (data.ring.isEmpty()) {
            Text("Set up where you are in the cycle first, then your calendar will fill in.")
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { month = month.minusMonths(1) }) { Text("<") }
                Text(
                    monthFmt.format(month),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { month = month.plusMonths(1) }) { Text(">") }
            }
            TextButton(
                onClick = {
                    month = YearMonth.from(today)
                    selected = today
                }
            ) { Text("Jump to today") }

            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEach { letter ->
                    Text(
                        letter,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val offset = month.atDay(1).dayOfWeek.value % 7 // Sunday = 0
            val len = month.lengthOfMonth()
            val rows = (offset + len + 6) / 7
            for (w in 0 until rows) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val dayNum = w * 7 + c - offset + 1
                        if (dayNum < 1 || dayNum > len) {
                            Box(modifier = Modifier.weight(1f).aspectRatio(0.85f))
                        } else {
                            val date = month.atDay(dayNum)
                            DayCell(
                                modifier = Modifier.weight(1f),
                                dayNum = dayNum,
                                info = days[date],
                                isToday = date == today,
                                isSelected = date == selected,
                                bleeding = date in bleed,
                                onClick = { selected = date }
                            )
                        }
                    }
                }
            }

            val sel = days[selected]
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(dayFmt.format(selected), fontWeight = FontWeight.Bold)
                    if (sel != null) {
                        Text((if (sel.planned) "Planned: " else "") + sel.detail)
                    } else {
                        Text("Nothing tracked this day.")
                    }
                    if (selected in bleed) {
                        Text("Bleeding logged this day.")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LegendItem(RingColor, "Ring in")
                LegendItem(BreakColor, "Break week")
                LegendItem(RingColor.copy(alpha = 0.22f), "Planned")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(9.dp).background(BleedColor, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text("Bleeding", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Light squares are planned. They assume the usual pattern (3 rings, then a break week) " +
                    "and update every time you log a swap, a break, or a skipped period.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = onExport,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Add to Google Calendar") }
            Text(
                "Adds all-day ring and break-week events (about 6 months ahead) to a calendar on this phone, " +
                    "which Google Calendar syncs. Tap again any time to refresh them. No reminders are added.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun DayCell(
    modifier: Modifier,
    dayNum: Int,
    info: DayInfo?,
    isToday: Boolean,
    isSelected: Boolean,
    bleeding: Boolean,
    onClick: () -> Unit
) {
    val base: Color? = when (info?.kind) {
        DayKind.RING -> RingColor
        DayKind.BREAK -> BreakColor
        null -> null
    }
    val solid = info != null && !info.planned
    val bg = when {
        base == null -> Color.Transparent
        solid -> base
        else -> base.copy(alpha = 0.22f)
    }
    val fg = if (base != null && solid) Color.White else InkColor
    val shape = RoundedCornerShape(8.dp)

    var m = modifier
        .padding(2.dp)
        .aspectRatio(0.85f)
        .background(bg, shape)
    if (isToday) {
        m = m.border(2.dp, Color(0xFF14231F), shape)
    } else if (isSelected) {
        m = m.border(2.dp, Color(0xFFB8860B), shape)
    }

    Box(modifier = m.clickable(onClick = onClick).padding(4.dp)) {
        Column {
            Text(dayNum.toString(), color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (info != null && info.label.isNotEmpty()) {
                Text(info.label, color = fg, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1)
            }
        }
        if (bleeding) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(9.dp)
                    .background(BleedColor, CircleShape)
                    .border(1.dp, Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
