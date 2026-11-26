package com.docnotes.soap

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.docnotes.R
import com.docnotes.ui.MainActivity

/**
 * Foreground service held while a model is working. Without it, locking the phone moves the
 * process to the restricted (little-core) cpuset and inference runs 3–5x slower — or the CPU
 * sleeps outright.
 */
class WritingService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Writing notes", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Writing note")
            .setContentText("Running on this device")
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        // startForegroundService() is only called while we may start one (see KeepAlive),
        // so this does not throw; if it ever did, crashing is better than a silent stall.
        ServiceCompat.startForeground(this, 2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "docnotes:writing")
                .apply { acquire(30 * 60 * 1000L) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Reference-counted: the service runs while at least one model job holds it. */
    class KeepAlive(private val context: Context) {
        private var holders = 0

        @Synchronized fun acquire() {
            if (holders++ > 0) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, WritingService::class.java))
            } catch (e: IllegalStateException) {
                // Android 12+ refuses to start a foreground service from the background. The work
                // still runs, just possibly slower; it was the user's choice to leave the app.
                Log.w("WritingService", "not started: ${e.message}")
            }
        }

        @Synchronized fun release() {
            if (holders == 0 || --holders > 0) return
            context.stopService(Intent(context, WritingService::class.java))
        }
    }

    private companion object { const val CHANNEL = "writing" }
}
