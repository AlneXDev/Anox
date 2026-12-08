package dev.anox.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Keeps a paired session alive while the phone is locked or the screen is off.
 *
 * Without this, ColorOS dozes the app within seconds of the screen turning off: the TCP
 * session drops, the Wi-Fi radio parks, and the touchpad appears broken when you pick the
 * phone back up. A partial wake lock keeps the CPU serving input; a high-performance Wi-Fi
 * lock keeps latency from collapsing into power-save intervals.
 *
 * The service holds no connection state of its own — `AnoxClient` owns the sockets and
 * lives in the activity's process. This only guarantees the process survives to use them.
 */
class SessionService : Service() {

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        if (!ensureForeground()) return

        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WIFI_LOCK_TAG)?.apply {
            setReferenceCounted(false)
            acquire()
        }

        val power = getSystemService(PowerManager::class.java)
        wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        return START_NOT_STICKY
    }

    private fun ensureForeground(): Boolean {
        val ok = runCatching {
            startForeground(NOTIFICATION_ID, buildNotification())
            true
        }.getOrDefault(false)
        if (!ok) {
            stopSelf()
        }
        return ok
    }

    override fun onDestroy() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Session",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps the connection to your PC alive"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_anox)
            .setContentTitle("Anox")
            .setContentText("Ready to send input")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "anox-session"
        private const val NOTIFICATION_ID = 1
        private const val WIFI_LOCK_TAG = "anox:wifi"
        private const val WAKE_LOCK_TAG = "anox:session"

        fun start(context: Context) {
            val intent = Intent(context, SessionService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SessionService::class.java)) }
        }
    }
}
