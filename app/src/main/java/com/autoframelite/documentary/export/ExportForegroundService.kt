package com.autoframelite.documentary.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.autoframelite.documentary.AutoFrameLiteApplication
import com.example.MainActivity
import com.example.R

class ExportForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                (application as? AutoFrameLiteApplication)?.exportManager?.cancelExport()
                stopSelf()
            }
            ACTION_UPDATE -> {
                val stage = intent.getStringExtra(EXTRA_STAGE) ?: "Rendering documentary..."
                val percent = intent.getIntExtra(EXTRA_PERCENT, 0)
                val notification = buildNotification(stage, percent)
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, notification)
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                val stage = intent?.getStringExtra(EXTRA_STAGE) ?: "Preparing export..."
                val percent = intent?.getIntExtra(EXTRA_PERCENT, 0) ?: 0
                val notification = buildNotification(stage, percent)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Video Export",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress while rendering documentary MP4 videos"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(stageText: String, percent: Int): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ExportForegroundService::class.java).apply {
                action = ACTION_CANCEL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("AutoFrameLite Export ($percent%)")
            .setContentText(stageText)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "autoframelite_export_channel"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_START = "com.autoframelite.documentary.EXPORT_START"
        private const val ACTION_UPDATE = "com.autoframelite.documentary.EXPORT_UPDATE"
        private const val ACTION_STOP = "com.autoframelite.documentary.EXPORT_STOP"
        private const val ACTION_CANCEL = "com.autoframelite.documentary.EXPORT_CANCEL"
        private const val EXTRA_STAGE = "extra_stage"
        private const val EXTRA_PERCENT = "extra_percent"

        fun start(context: Context, stage: String, percent: Int) {
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STAGE, stage)
                putExtra(EXTRA_PERCENT, percent)
            }
            runCatching { context.startForegroundService(intent) }
        }

        fun update(context: Context, stage: String, percent: Int) {
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_STAGE, stage)
                putExtra(EXTRA_PERCENT, percent)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ExportForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
