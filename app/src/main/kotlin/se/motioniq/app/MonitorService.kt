package se.motioniq.app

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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import se.motioniq.app.ui.MainActivity
import se.motioniq.core.ControllerState
import se.motioniq.core.EndReason

/**
 * Optional monitoring in the background. Only started from the visible app, never after a reboot
 * and never by the system on its own (START_NOT_STICKY).
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LIGHT_OFF -> {
                container.controller.turnOff(EndReason.NOTIFICATION)
                if (!running) stopSelf()
            }
            ACTION_STOP -> stopMonitoring()
            else -> startMonitoring()
        }
        return START_NOT_STICKY
    }

    private fun startMonitoring() {
        if (running) return
        createChannel()
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(container.controller.state.value.isLit),
                type,
            )
        } catch (e: IllegalStateException) {
            refused(e)
            return
        } catch (e: SecurityException) {
            refused(e)
            return
        }
        running = true
        container.controller.setService(true)
        scope.launch {
            container.controller.state.map { it.isLit }.distinctUntilChanged().collect { lit ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(lit))
            }
        }
    }

    private fun refused(e: Exception) {
        Log.w("MotionIQ", "The system refused background mode", e)
        container.controller.reportBackgroundRefused()
        stopSelf()
    }

    /** The user said stop. Background mode is switched off so that it does not quietly start again. */
    private fun stopMonitoring() {
        container.updateSettings { it.copy(background = false) }
        container.controller.stopMonitoring()
        running = false
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (running) container.controller.setService(false)
        super.onDestroy()
    }

    private val ControllerState.isLit get() = light.lit || externalTorch

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.channel_description)
                setShowBadge(false)
            },
        )
    }

    private fun notification(lit: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_torch)
            .setContentTitle(getString(if (lit) R.string.notice_lit else R.string.notice_ready))
            .setContentText(getString(R.string.notice_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.turn_off), action(ACTION_LIGHT_OFF, 1))
            .addAction(0, getString(R.string.stop_monitoring), action(ACTION_STOP, 2))
            .build()
    }

    private fun action(name: String, code: Int): PendingIntent = PendingIntent.getService(
        this,
        code,
        Intent(this, MonitorService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val CHANNEL = "monitor"
        private const val NOTIFICATION_ID = 1
        const val ACTION_LIGHT_OFF = "se.motioniq.LIGHT_OFF"
        const val ACTION_STOP = "se.motioniq.STOP"

        /** May only be called while the app is visible. */
        fun start(context: Context) {
            context.startService(Intent(context, MonitorService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }
}
