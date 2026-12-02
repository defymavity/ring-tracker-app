package com.ringtracker.app

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Plays the looping alarm sound and vibration and shows the full-screen alarm.
 * If nobody answers for 5 minutes it goes quiet and comes back 10 minutes later,
 * and keeps doing that until the action is marked done.
 */
class AlarmService : Service() {

    companion object {
        const val NOTIF_ID = 42
        const val TIMEOUT_MS = 5 * 60 * 1000L
        const val NAG_MS = 10 * 60 * 1000L
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var isTest = false
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { onTimeout() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isTest = intent?.getBooleanExtra(Alarms.EXTRA_TEST, false) ?: false
        Alarms.ensureChannels(this)

        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )

        startSound()
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, TIMEOUT_MS)

        if (!isTest) {
            // Safety net: even if this service gets killed, the alarm comes back in 10 minutes.
            // Marking the action done (or pushing the alarm back) replaces this.
            Alarms.snoozeTo(this, System.currentTimeMillis() + NAG_MS)

            // Also try to open the alarm screen directly. When the phone is unlocked and in
            // another app, Android may only show a banner; this asks for the full takeover.
            try {
                startActivity(
                    Intent(this, AlarmActivity::class.java)
                        .putExtra(Alarms.EXTRA_TEST, false)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } catch (e: Exception) {
                // Blocked by Android; the full-screen notification still covers this.
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): android.app.Notification {
        val phase = Cycle.phase(Store.load(this).ring)
        val title = if (isTest) "Test alarm" else Cycle.actionTitle(phase)
        val text = if (isTest) "If you can see and hear this, the alarm works." else Cycle.actionDetail(phase)

        val open = Intent(this, AlarmActivity::class.java)
            .putExtra(Alarms.EXTRA_TEST, isTest)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            this, 7, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, Alarms.CHANNEL_ALARM)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .build()
    }

    private fun startSound() {
        stopSound()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
            player = null
        }

        try {
            val v = getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0))
            vibrator = v
        } catch (e: Exception) {
            vibrator = null
        }
    }

    private fun stopSound() {
        try {
            player?.stop()
        } catch (e: Exception) {
            // already stopped
        }
        player?.release()
        player = null
        vibrator?.cancel()
        vibrator = null
    }

    private fun onTimeout() {
        if (!isTest) {
            Alarms.snoozeTo(this, System.currentTimeMillis() + NAG_MS)
        }
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        stopSound()
        super.onDestroy()
    }
}
