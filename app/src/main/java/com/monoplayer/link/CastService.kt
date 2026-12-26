package com.monoplayer.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder

/**
 * Держит приложение живым, пока ТВ играет музыку с телефона.
 * Без этого телефон свёрнут, и раздача песен обрывается.
 */
class CastService : Service() {

    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Подключение к ТВ", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Mono Player подключён к ТВ")
            .setContentText("Песни играют на телевизоре")
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Отключить",
                    PendingIntent.getService(
                        this, 0,
                        Intent(this, CastService::class.java).setAction(ACTION_STOP),
                        PendingIntent.FLAG_IMMUTABLE
                    )
                ).build()
            )
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        // Wi-Fi не должен засыпать, пока идёт раздача.
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MonoPlayer:cast")
            .apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) Cast.stop()
        return START_NOT_STICKY
    }

    /** Android 15 ограничивает время такого сервиса; без этого приложение упадёт. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Cast.stop()
    }

    override fun onDestroy() {
        runCatching { wifiLock?.release() }
        wifiLock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "cast"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_STOP = "com.monoplayer.STOP_CAST"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CastService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CastService::class.java))
        }
    }
}
