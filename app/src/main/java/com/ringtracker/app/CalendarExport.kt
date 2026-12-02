package com.ringtracker.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract.Calendars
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

    data class Target(val id: Long, val name: String, val account: String)

    /** Calendars on this phone that you are allowed to add events to. */
    fun writableCalendars(ctx: Context): List<Target> {
        val out = mutableListOf<Target>()
        val projection = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME)
        ctx.contentResolver.query(
            Calendars.CONTENT_URI,
            projection,
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            Calendars.CALENDAR_DISPLAY_NAME
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(Target(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: ""))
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

    /** Replaces any earlier export with [events] in calendar [calendarId]. Returns how many were added. */
    fun export(ctx: Context, calendarId: Long, events: List<CalendarModel.ExportEvent>): Int {
        removeAll(ctx)
        var added = 0
        val note = "$TAG Added on ${LocalDate.now()}. Adding again from the app replaces these."
        for (e in events) {
            val values = ContentValues().apply {
                put(Events.CALENDAR_ID, calendarId)
                put(Events.TITLE, e.title)
                put(Events.DESCRIPTION, note)
                put(Events.ALL_DAY, 1)
                // All-day events are stored as UTC midnights, with the end day excluded.
                put(Events.DTSTART, e.start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                put(Events.DTEND, e.endExclusive.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                put(Events.EVENT_TIMEZONE, "UTC")
                put(Events.HAS_ALARM, 0)
                put(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
            }
            if (ctx.contentResolver.insert(Events.CONTENT_URI, values) != null) added++
        }
        return added
    }
}
