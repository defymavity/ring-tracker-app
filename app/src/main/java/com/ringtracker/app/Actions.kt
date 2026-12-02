package com.ringtracker.app

import android.content.Context
import android.content.Intent
import java.time.LocalDate

/** State changes that can be triggered from the app, the alarm screen, or a notification button. */
object Actions {

    /**
     * Records the chosen step as done on [date]: [startBreak] true = ring out and break week,
     * false = put in the next ring (ring 1 after a break).
     */
    fun advance(ctx: Context, date: LocalDate, startBreak: Boolean): Boolean {
        val d = Store.load(ctx)
        val phase = Cycle.phase(d.ring)
        val now = System.currentTimeMillis()
        val entry = (if (startBreak) Cycle.breakEntry(phase, date, now) else Cycle.insertEntry(phase, date, now))
            ?: return false
        Store.save(
            ctx,
            d.copy(
                ring = d.ring + entry,
                settings = d.settings.copy(snoozeUntil = 0L)
            )
        )
        // If the alarm is ringing right now, silence it: the action is done.
        ctx.stopService(Intent(ctx, AlarmService::class.java))
        Alarms.rescheduleAll(ctx)
        return true
    }

    fun logBleed(ctx: Context, kind: BleedKind, date: LocalDate) {
        val d = Store.load(ctx)
        val entry = BleedEntry(Cycle.newId(), date, kind, System.currentTimeMillis())
        Store.save(ctx, d.copy(bleed = d.bleed + entry))
    }
}
