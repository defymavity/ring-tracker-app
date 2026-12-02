package com.ringtracker.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate

/** Fires when a ring swap / removal / insert is due. Starts the full-screen alarm. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val svc = Intent(context, AlarmService::class.java)
            .putExtra(Alarms.EXTRA_TEST, intent.getBooleanExtra(Alarms.EXTRA_TEST, false))
        ContextCompat.startForegroundService(context, svc)
    }
}

/** Daily check during break week: has bleeding started yet? */
class PromptReceiver : BroadcastReceiver() {
    companion object {
        const val NOTIF_ID = 43
    }

    override fun onReceive(context: Context, intent: Intent) {
        val data = Store.load(context)
        val today = LocalDate.now()
        if (Cycle.needsBleedPrompt(data, today)) {
            post(context, data, today)
        }
        // Always line up tomorrow's check.
        Alarms.schedulePrompt(context)
    }

    private fun post(context: Context, data: Data, today: LocalDate) {
        Alarms.ensureChannels(context)
        val phase = Cycle.phase(data.ring)
        val day = Cycle.breakDay(phase, today) ?: return

        val open = PendingIntent.getActivity(
            context, 20, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val started = PendingIntent.getBroadcast(
            context, 21,
            Intent(context, BleedActionReceiver::class.java).setAction(BleedActionReceiver.ACTION_STARTED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val n = NotificationCompat.Builder(context, Alarms.CHANNEL_PROMPT)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Break week, day $day")
            .setContentText("Has your bleeding started?")
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Yes, it started today", started)
            .build()

        try {
            context.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (e: SecurityException) {
            // Notifications not allowed; nothing else to do.
        }
    }
}

/** Handles the "Yes, it started today" button on the daily check-in. */
class BleedActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_STARTED = "com.ringtracker.app.BLEED_STARTED"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_STARTED) {
            Actions.logBleed(context, BleedKind.START, LocalDate.now())
        }
        context.getSystemService(NotificationManager::class.java).cancel(PromptReceiver.NOTIF_ID)
    }
}

/** Puts the alarms back after a reboot, an app update, or a clock / time zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.ensureChannels(context)
        Alarms.rescheduleAll(context)
    }
}
