package io.github.sub2sabz.mobgit.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import io.github.sub2sabz.mobgit.R

/** Keeps the process alive while a clone, push or pull runs in the background. */
class OpService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("ops", "Git operations", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "ops")
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(intent?.getStringExtra("title") ?: "Working")
            .setOngoing(true)
            .build()
        startForeground(1, notification)
        return START_NOT_STICKY
    }

    companion object {
        fun start(context: Context, title: String) {
            runCatching { context.startForegroundService(Intent(context, OpService::class.java).putExtra("title", title)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OpService::class.java))
        }
    }
}
