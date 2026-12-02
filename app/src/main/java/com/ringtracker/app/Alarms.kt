package com.ringtracker.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object Alarms {
    const val CHANNEL_ALARM = "ring_alarm"
    const val CHANNEL_PROMPT = "bleed_prompt"
    const val EXTRA_TEST = "test"

    private const val REQ_ALARM = 1001
    private const val REQ_PROMPT = 1002
    private const val REQ_SHOW = 1003
    private const val REQ_TEST = 1004

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarm = NotificationChannel(
            CHANNEL_ALARM,
            "Ring alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen alarm on ring swap and removal days"
            setSound(null, null) // the alarm service plays its own looping sound
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(alarm)

        val prompt = NotificationChannel(
            CHANNEL_PROMPT,
            "Bleeding check-in",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Once a day during break week until bleeding is logged"
        }
        nm.createNotificationChannel(prompt)
    }

    fun rescheduleAll(ctx: Context) {
        scheduleRing(ctx)
        schedulePrompt(ctx)
    }

    private fun immutableFlags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun alarmPendingIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, REQ_ALARM, Intent(ctx, AlarmReceiver::class.java), immutableFlags()
        )

    private fun showAppPendingIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, REQ_SHOW, Intent(ctx, MainActivity::class.java), immutableFlags()
        )

    /** Schedules the one alarm for the next swap / removal / insert. */
    fun scheduleRing(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = alarmPendingIntent(ctx)
        am.cancel(pi)

        val data = Store.load(ctx)
        val phase = Cycle.phase(data.ring)
        val due = Cycle.dueAt(phase, data.settings.alarmMinutes) ?: return

        var t = maxOf(due, data.settings.snoozeUntil)
        val now = System.currentTimeMillis()
        if (t <= now) t = now + 60_000L // overdue: ring again in a minute

        // setAlarmClock is exempt from battery saving and fires on time even when asleep.
        am.setAlarmClock(AlarmManager.AlarmClockInfo(t, showAppPendingIntent(ctx)), pi)
    }

    /** Fires a test alarm in 10 seconds. It does not change any data. */
    fun scheduleTest(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val intent = Intent(ctx, AlarmReceiver::class.java).putExtra(EXTRA_TEST, true)
        val pi = PendingIntent.getBroadcast(ctx, REQ_TEST, intent, immutableFlags())
        am.setAlarmClock(
            AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 10_000L, showAppPendingIntent(ctx)),
            pi
        )
    }

    private fun promptPendingIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, REQ_PROMPT, Intent(ctx, PromptReceiver::class.java), immutableFlags()
        )

    /** The daily bleeding check-in. The receiver decides whether it is needed that day. */
    fun schedulePrompt(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = promptPendingIntent(ctx)
        am.cancel(pi)

        val data = Store.load(ctx)
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val m = data.settings.promptMinutes
        var next = LocalDate.now(zone).atTime(m / 60, m % 60).atZone(zone)
        if (!next.isAfter(now)) next = next.plusDays(1)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pi)
    }

    /** Pushes the alarm back to [at] (epoch millis) and reschedules. */
    fun snoozeTo(ctx: Context, at: Long) {
        val d = Store.load(ctx)
        Store.save(ctx, d.copy(settings = d.settings.copy(snoozeUntil = at)))
        scheduleRing(ctx)
    }
}
