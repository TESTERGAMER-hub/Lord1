package com.lorddelta.bot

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
import android.os.PowerManager
import android.util.Log
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class BotService : Service() {
    companion object {
        const val ACTION_STOP = "com.lorddelta.bot.STOP"
        private const val CHANNEL_ID = "bot"
        private const val NOTIF_ID = 1
        private const val TAG = "LordDelta"
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBotAsync()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        showForeground() // precisa vir logo após startForegroundService
        val cfg = Config.load(this)
        if (cfg == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        Thread {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
                Python.getInstance().getModule("service_entry").callAttr("start", cfg.first, cfg.second)
            } catch (e: Exception) {
                Log.e(TAG, "falha ao iniciar o bot", e)
            }
        }.start()
        return START_STICKY // se o sistema matar o serviço, ele volta sozinho
    }

    override fun onDestroy() {
        stopBotAsync()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopBotAsync() {
        Thread {
            try {
                if (Python.isStarted()) Python.getInstance().getModule("service_entry").callAttr("stop")
            } catch (e: Exception) {
                Log.e(TAG, "falha ao parar o bot", e)
            }
        }.start()
    }

    private fun showForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Bot ligado", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Lord Delta Executor")
            .setContentText("Bot ligado")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LordDelta:bot").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
