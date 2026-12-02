package com.ringtracker.app

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class RingKind { RING_IN, BREAK }

enum class BleedKind { START, STOP }

/**
 * One step in the ring cycle.
 * RING_IN = a ring went in on [date] (the previous ring, if any, came out that day).
 * BREAK   = the last ring came out on [date] and no new ring goes in for 7 days.
 */
data class RingEntry(
    val id: String,
    val date: LocalDate,
    val kind: RingKind,
    val ringNum: Int,
    val createdAt: Long
)

data class BleedEntry(
    val id: String,
    val date: LocalDate,
    val kind: BleedKind,
    val createdAt: Long
)

data class Note(
    val id: String,
    val createdAt: Long,
    val text: String
)

data class Settings(
    val alarmMinutes: Int = 8 * 60,
    val promptMinutes: Int = 9 * 60,
    val snoozeUntil: Long = 0L
)

data class Data(
    val ring: List<RingEntry> = emptyList(),
    val bleed: List<BleedEntry> = emptyList(),
    val notes: List<Note> = emptyList(),
    val settings: Settings = Settings()
)

sealed class Phase {
    object Unset : Phase()
    data class RingIn(val ringNum: Int, val insertedOn: LocalDate) : Phase()
    data class Break(val removedOn: LocalDate) : Phase()
}

object Cycle {
    const val RING_DAYS = 21L
    const val BREAK_DAYS = 7L
    const val RINGS = 3

    fun newId(): String = UUID.randomUUID().toString()

    fun phase(entries: List<RingEntry>): Phase {
        val last = entries
            .sortedWith(compareBy<RingEntry>({ it.date }, { it.createdAt }))
            .lastOrNull() ?: return Phase.Unset
        return when (last.kind) {
            RingKind.RING_IN -> Phase.RingIn(last.ringNum, last.date)
            RingKind.BREAK -> Phase.Break(last.date)
        }
    }

    /** The day the next action is due. */
    fun dueDate(p: Phase): LocalDate? = when (p) {
        is Phase.Unset -> null
        is Phase.RingIn -> p.insertedOn.plusDays(RING_DAYS)
        is Phase.Break -> p.removedOn.plusDays(BREAK_DAYS)
    }

    fun dueAt(p: Phase, alarmMinutes: Int): Long? {
        val d = dueDate(p) ?: return null
        return d.atTime(alarmMinutes / 60, alarmMinutes % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    /**
     * Rings are numbered in a row. If you keep going after ring 3 (to skip your period),
     * ring 4 is ring 1 of set 2, and so on.
     */
    fun ringInSet(n: Int): Int = (n - 1) % RINGS + 1
    fun setNum(n: Int): Int = (n - 1) / RINGS + 1
    fun endsSet(n: Int): Boolean = n % RINGS == 0

    /** Short, unmistakable headline for the alarm and the home screen. */
    fun actionTitle(p: Phase): String = when (p) {
        is Phase.Unset -> "Nothing set up yet"
        is Phase.RingIn ->
            if (endsSet(p.ringNum)) "Ring ${ringInSet(p.ringNum)} comes out TODAY"
            else "Time to take ring ${ringInSet(p.ringNum)} out"
        is Phase.Break -> "Break week is over: put in ring 1"
    }

    fun actionDetail(p: Phase): String = when (p) {
        is Phase.Unset -> ""
        is Phase.RingIn ->
            if (endsSet(p.ringNum)) "Usually break week starts now. Putting in a new ring instead means you skip your period."
            else "Put in the next ring, or start break week early."
        is Phase.Break -> "Put in ring 1 today."
    }

    /** One tappable choice. [isBreak] true = start break week, false = put in a ring. */
    data class Choice(val label: String, val isBreak: Boolean, val warning: String?)

    /** The buttons to show for the current step, most likely choice first. */
    fun choices(p: Phase): List<Choice> = when (p) {
        is Phase.Unset -> emptyList()
        is Phase.Break -> listOf(Choice("I put in ring 1", false, null))
        is Phase.RingIn ->
            if (endsSet(p.ringNum)) listOf(
                Choice("Start break week", true, null),
                Choice(
                    "Put in a new ring (skip period)",
                    false,
                    "Ring ${ringInSet(p.ringNum)} is the usual end of a set. A new ring now means you skip your period this cycle. Continue?"
                )
            ) else listOf(
                Choice("Put in ring ${ringInSet(p.ringNum) + 1}", false, null),
                Choice("Start break week early", true, null)
            )
    }

    /** True if the person is currently bleeding (last bleed entry is a START). */
    fun isBleeding(bleed: List<BleedEntry>): Boolean {
        val last = bleed
            .sortedWith(compareBy<BleedEntry>({ it.date }, { it.createdAt }))
            .lastOrNull() ?: return false
        return last.kind == BleedKind.START
    }

    /** The date the current/last bleed started, if bleeding is active. */
    fun bleedingSince(bleed: List<BleedEntry>): LocalDate? {
        if (!isBleeding(bleed)) return null
        return bleed
            .filter { it.kind == BleedKind.START }
            .maxWithOrNull(compareBy<BleedEntry>({ it.date }, { it.createdAt }))
            ?.date
    }

    /** Day number of the break (1..7+) for [today], or null if not in a break. */
    fun breakDay(p: Phase, today: LocalDate): Int? {
        if (p !is Phase.Break) return null
        return (ChronoUnit.DAYS.between(p.removedOn, today) + 1).toInt()
    }

    /**
     * The daily "has bleeding started?" prompt: only during break week,
     * from the day after removal, and only until a bleed start is logged.
     */
    fun needsBleedPrompt(d: Data, today: LocalDate): Boolean {
        val p = phase(d.ring)
        if (p !is Phase.Break) return false
        val daysSince = ChronoUnit.DAYS.between(p.removedOn, today)
        if (daysSince < 1 || daysSince > BREAK_DAYS) return false
        return d.bleed.none { it.kind == BleedKind.START && !it.date.isBefore(p.removedOn) }
    }

    /** Entry for putting in the next ring (ring 1 after a break). Null if not set up. */
    fun insertEntry(p: Phase, date: LocalDate, now: Long): RingEntry? = when (p) {
        is Phase.Unset -> null
        is Phase.RingIn -> RingEntry(newId(), date, RingKind.RING_IN, p.ringNum + 1, now)
        is Phase.Break -> RingEntry(newId(), date, RingKind.RING_IN, 1, now)
    }

    /** Entry for taking the ring out and starting break week. Only valid while a ring is in. */
    fun breakEntry(p: Phase, date: LocalDate, now: Long): RingEntry? = when (p) {
        is Phase.RingIn -> RingEntry(newId(), date, RingKind.BREAK, 0, now)
        else -> null
    }
}
