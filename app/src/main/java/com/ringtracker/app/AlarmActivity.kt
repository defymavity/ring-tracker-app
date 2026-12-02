package com.ringtracker.app

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Shows over the lock screen and turns the screen on, like an alarm clock. */
class AlarmActivity : ComponentActivity() {

    private var isTest = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTest = intent.getBooleanExtra(Alarms.EXTRA_TEST, false)

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val phase = Cycle.phase(Store.load(this).ring)

        setContent {
            RingTheme {
                AlarmScreen(
                    title = if (isTest) "If you can read this, the alarm works" else Cycle.actionTitle(phase),
                    detail = if (isTest) "Tap Stop test to end it." else Cycle.actionDetail(phase),
                    choices = Cycle.choices(phase),
                    isTest = isTest,
                    onChoice = { choice -> choose(choice) },
                    onSnooze15 = { snoozeMinutes(15) },
                    onSnooze60 = { snoozeMinutes(60) },
                    onSnooze180 = { snoozeMinutes(180) },
                    onTomorrow = { snoozeTomorrow() },
                    onPickTime = { pickTime() }
                )
            }
        }
    }

    private fun stopAlarm() {
        stopService(Intent(this, AlarmService::class.java))
    }

    private fun choose(choice: Cycle.Choice?) {
        if (isTest || choice == null) {
            stopAlarm()
            finish()
            return
        }
        val warning = choice.warning
        if (warning == null) {
            commit(choice)
        } else {
            // e.g. a new ring after ring 3: make sure it is on purpose.
            android.app.AlertDialog.Builder(this)
                .setTitle("Skip your period?")
                .setMessage(warning)
                .setPositiveButton("Yes, put in a new ring") { _, _ -> commit(choice) }
                .setNegativeButton("Go back", null)
                .show()
        }
    }

    private fun commit(choice: Cycle.Choice) {
        Actions.advance(this, LocalDate.now(), choice.isBreak)
        stopAlarm()
        finish()
    }

    private fun snoozeAt(epochMillis: Long) {
        if (!isTest) {
            Alarms.snoozeTo(this, epochMillis)
        }
        stopAlarm()
        finish()
    }

    private fun snoozeMinutes(minutes: Long) {
        snoozeAt(System.currentTimeMillis() + minutes * 60_000L)
    }

    private fun snoozeTomorrow() {
        val m = Store.load(this).settings.alarmMinutes
        val t = LocalDate.now().plusDays(1)
            .atTime(m / 60, m % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        snoozeAt(t)
    }

    private fun pickTime() {
        val now = LocalTime.now()
        TimePickerDialog(
            this,
            { _, hour, minute ->
                val zone = ZoneId.systemDefault()
                var target = LocalDate.now().atTime(hour, minute).atZone(zone)
                if (!target.isAfter(ZonedDateTime.now(zone))) {
                    target = target.plusDays(1)
                }
                snoozeAt(target.toInstant().toEpochMilli())
            },
            now.hour,
            now.minute,
            false
        ).show()
    }
}
