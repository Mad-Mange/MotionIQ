package se.motioniq.app.hardware

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import se.motioniq.core.TorchPort
import se.motioniq.core.TorchSignal
import java.util.concurrent.Executors

/** Ficklampan via CameraManager. Ingen bildström öppnas någonsin. */
class AndroidTorch(context: Context) : TorchPort {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val hasFlashFeature =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    private val main = Handler(Looper.getMainLooper())

    // Kommandon körs i ordning på en egen tråd, eftersom anropet kan ta tiotals millisekunder.
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "motioniq-torch") }
    private var listener: ((TorchSignal) -> Unit)? = null
    private var cachedId: String? = null

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == cachedId) listener?.invoke(TorchSignal.Mode(enabled))
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == cachedId) listener?.invoke(TorchSignal.Unavailable)
        }
    }

    override val present: Boolean get() = cameraId() != null

    override fun start(listener: (TorchSignal) -> Unit) {
        if (cameraId() == null) return
        this.listener = listener
        manager.registerTorchCallback(callback, main)
    }

    override fun set(on: Boolean, requestId: Long) {
        val id = cameraId() ?: return
        worker.execute {
            try {
                manager.setTorchMode(id, on)
            } catch (e: CameraAccessException) {
                val busy = e.reason == CameraAccessException.CAMERA_IN_USE ||
                    e.reason == CameraAccessException.MAX_CAMERAS_IN_USE
                report(e, requestId, busy)
            } catch (e: RuntimeException) {
                // Vissa tillverkare kastar odokumenterade fel. De får aldrig ta ned appen.
                report(e, requestId, busy = false)
            }
        }
    }

    /** En ny registrering får alltid aktuell status direkt från systemet. */
    override fun recheck() {
        if (listener == null) return
        manager.unregisterTorchCallback(callback)
        manager.registerTorchCallback(callback, main)
    }

    override fun stop() {
        listener = null
        manager.unregisterTorchCallback(callback)
    }

    private fun report(e: Exception, requestId: Long, busy: Boolean) {
        Log.w(TAG, "Ficklampan svarade med fel", e)
        main.post { listener?.invoke(TorchSignal.Failed(requestId, busy)) }
    }

    private fun cameraId(): String? {
        if (!hasFlashFeature) return null
        cachedId?.let { return it }
        return try {
            manager.cameraIdList.firstOrNull { id ->
                val info = manager.getCameraCharacteristics(id)
                info[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK &&
                    info[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true
            }.also { cachedId = it }
        } catch (e: CameraAccessException) {
            Log.w(TAG, "Kameralistan kunde inte läsas", e)
            null
        }
    }

    private companion object {
        const val TAG = "MotionIQ"
    }
}
