package se.motioniq.app.hardware

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import se.motioniq.core.AwakeGuard
import se.motioniq.core.CameraAccess
import se.motioniq.core.Clock
import se.motioniq.core.Haptics
import java.time.ZoneId

object AndroidClock : Clock {
    override fun elapsed(): Long = SystemClock.elapsedRealtime()
    override fun wallMillis(): Long = System.currentTimeMillis()
    override fun zoneId(): String = ZoneId.systemDefault().id
}

class AndroidHaptics(context: Context) : Haptics {
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }

    override fun tick() {
        if (vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

/** PARTIAL_WAKE_LOCK only while our own flashlight is on. The system releases the lock at the cap. */
class AndroidAwakeGuard(context: Context) : AwakeGuard {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MotionIQ:flashlight")
        .apply { setReferenceCounted(false) }

    val isHeld: Boolean get() = lock.isHeld

    override fun hold(maxMs: Long) = lock.acquire(maxMs)

    override fun release() {
        if (lock.isHeld) lock.release()
    }
}

class AndroidCameraAccess(private val context: Context) : CameraAccess {
    override fun granted(): Boolean =
        context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
}
