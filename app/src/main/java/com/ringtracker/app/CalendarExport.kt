package com.ringtracker.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Colors
import android.provider.CalendarContract.Events
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Writes ring / break-week events into a calendar on the phone (Google Calendar syncs them).
 * Every event it creates carries a marker in its description so a later export, or the
 * "remove" button, can find and replace exactly those events and nothing else.
 */
object CalendarExport {

    private const val TAG = "[Ring Tracker app]"

    data class Target(val id: Long, val name: String, val account: String, val accountType: String)

    private data class EventColor(val key: String?, val color: Int)

    /**
     * The red to use for break weeks. Google Calendar only accepts colors from its own event
     * palette, so this looks up the palette for the calendar's account and takes the entry
     * closest to pure red (Google's "Tomato"). If the palette can't be read it falls back to a
     * plain red value.
     */
    private fun redColor(ctx: Context, target: Target): EventColor {
        val wanted = Color.rgb(213, 0, 0)
        var best: EventColor? = null
        var bestDistance = Int.MAX_VALUE
        try {
            ctx.contentResolver.query(
                Colors.CONTENT_URI,
                arrayOf(Colors.COLOR_KEY, Colors.COLOR),
                "${Colors.ACCOUNT_NAME}=? AND ${Colors.ACCOUNT_TYPE}=? AND ${Colors.COLOR_TYPE}=?",
                arrayOf(target.account, target.accountType, Colors.TYPE_EVENT.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val key = c.getString(0)
                    val color = c.getInt(1)
                    val dr = Color.red(color) - Color.red(wanted)
                    val dg = Color.green(color) - Color.green(wanted)
                    val db = Color.blue(color) - Color.blue(wanted)
                    val distance = dr * dr + dg * dg + db * db
                    if (key != null && distance < bestDistance) {
                        bestDistance = distance
                        best = EventColor(key, color)
                    }
                }
            }
        } catch (e: Exception) {
            best = null
        }
        return best ?: EventColor(null, wanted)
    }

    /** Calendars on this phone that you are allowed to add events to. */
    fun writableCalendars(ctx: Context): List<Target> {
        val out = mutableListOf<Target>()
        val projection = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE
        )
        ctx.contentResolver.query(
            Calendars.CONTENT_URI,
            projection,
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            Calendars.CALENDAR_DISPLAY_NAME
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    Target(
                        c.getLong(0),
                        c.getString(1) ?: "Calendar",
                        c.getString(2) ?: "",
                        c.getString(3) ?: ""
                    )
                )
            }
        }
        return out
    }

    /** Deletes every event this app added, in any calendar. Returns how many were removed. */
    fun removeAll(ctx: Context): Int {
        val cr = ctx.contentResolver
        val ids = mutableListOf<Long>()
        cr.query(
            Events.CONTENT_URI,
            arrayOf(Events._ID),
            "${Events.DESCRIPTION} LIKE ?",
            arrayOf("%$TAG%"),
            null
        )?.use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        var removed = 0
        for (id in ids) {
            removed += cr.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null)
        }
        return removed
    }

    /** Replaces any earlier export with [events] in [target]. Break weeks are red. Returns how many were added. */
    fun export(ctx: Context, target: Target, events: List<CalendarModel.ExportEvent>): Int {
        removeAll(ctx)
        var added = 0
        val note = "$TAG Added on ${LocalDate.now()}. Adding again from the app replaces these."
        val red = redColor(ctx, target)
        for (e in events) {
            val values = ContentValues().apply {
                put(Events.CALENDAR_ID, target.id)
                put(Events.TITLE, e.title)
                put(
                    Events.DESCRIPTION,
                    if (e.planned) "$note Planned from your latest entries." else note
                )
                put(Events.ALL_DAY, 1)
                // All-day events are stored as UTC midnights, with the end day excluded.
                put(Events.DTSTART, e.start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                put(Events.DTEND, e.endExclusive.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                put(Events.EVENT_TIMEZONE, "UTC")
                put(Events.HAS_ALARM, 0)
                put(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
            }
            if (e.isBreak) {
                val withColor = ContentValues(values)
                if (red.key != null) withColor.put(Events.EVENT_COLOR_KEY, red.key)
                withColor.put(Events.EVENT_COLOR, red.color)
                val uri = try {
                    ctx.contentResolver.insert(Events.CONTENT_URI, withColor)
                } catch (ex: Exception) {
                    // The calendar refused the color; still add the event in its normal color.
                    ctx.contentResolver.insert(Events.CONTENT_URI, values)
                }
                if (uri != null) added++
            } else if (ctx.contentResolver.insert(Events.CONTENT_URI, values) != null) {
                added++
            }
        }
        return added
    }
}
