package se.motioniq.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowSensor
import se.motioniq.app.hardware.AndroidAwakeGuard
import se.motioniq.app.hardware.AndroidMotion
import se.motioniq.app.hardware.AndroidTorch
import se.motioniq.core.MotionRequest
import se.motioniq.core.MotionSample
import se.motioniq.core.TorchSignal
import java.time.Duration

@Suppress("DEPRECATION") // Robolectric's sensor builder has no replacement here yet.
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PlatformTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `the manifest has no network or microphone`() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS,
        )
        val permissions = info.requestedPermissions.orEmpty().toSet()
        listOf(
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.RECORD_AUDIO,
        ).forEach { assertFalse(it, it in permissions) }

        val service = info.services!!.single { it.name == MonitorService::class.java.name }
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
        assertFalse(service.exported)
        val receiver = info.receivers!!.single { it.name == RestartReceiver::class.java.name }
        assertFalse("only the system may restart monitoring", receiver.exported)
        assertEquals(0, info.applicationInfo!!.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `all hardware is optional`() {
        val features = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_CONFIGURATIONS).reqFeatures.orEmpty()
        assertTrue(features.isNotEmpty())
        features.forEach { assertEquals(it.name, 0, it.flags) }
    }

    @Test
    fun `the wake lock is released and has a time limit`() {
        val guard = AndroidAwakeGuard(context)
        guard.release()
        guard.hold(10_000)
        guard.hold(10_000)
        assertTrue(guard.isHeld)
        guard.release()
        assertFalse(guard.isHeld)
        guard.hold(1_000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_500))
        assertFalse("the system releases at the cap", guard.isHeld)
    }

    // --- Flashlight ---

    private fun camera(id: String, facing: Int, flash: Boolean) {
        val info = ShadowCameraCharacteristics.newCameraCharacteristics()
        val shadow = Shadow.extract<ShadowCameraCharacteristics>(info)
        shadow.set(CameraCharacteristics.LENS_FACING, facing)
        shadow.set(CameraCharacteristics.FLASH_INFO_AVAILABLE, flash)
        shadowOf(context.getSystemService(CameraManager::class.java)).addCamera(id, info)
    }

    private fun flashFeature(present: Boolean) =
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_FLASH, present)

    @Test
    fun `chooses the rear camera with a flash`() {
        flashFeature(true)
        camera("0", CameraCharacteristics.LENS_FACING_FRONT, true)
        camera("1", CameraCharacteristics.LENS_FACING_BACK, false)
        camera("2", CameraCharacteristics.LENS_FACING_BACK, true)
        val torch = AndroidTorch(context)
        assertTrue(torch.present)
        val signals = mutableListOf<TorchSignal>()
        torch.start { signals += it }
        torch.set(true, 1)
        // The command runs on its own thread and the answer comes back on the main thread.
        val deadline = System.currentTimeMillis() + 5_000
        while (TorchSignal.Mode(true) !in signals && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(TorchSignal.Mode(true), signals.last())
        assertTrue(shadowOf(context.getSystemService(CameraManager::class.java)).getTorchMode("2"))
    }

    @Test
    fun `without a flash no flashlight is reported`() {
        flashFeature(false)
        camera("0", CameraCharacteristics.LENS_FACING_BACK, false)
        assertFalse(AndroidTorch(context).present)
    }

    // --- Sensors ---

    private fun sensors() = shadowOf(context.getSystemService(SensorManager::class.java))

    @Test
    fun `without sensors the app works manually`() {
        val motion = AndroidMotion(context)
        assertFalse(motion.hasAccelerometer)
        assertFalse(motion.hasWakeUpAccelerometer)
        assertFalse(motion.hasProximity)
        motion.stop()
    }

    @Test
    fun `samples use the sensor time and listeners are released on stop`() {
        val accelerometer = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        val proximity = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        shadowOf(proximity).setMaximumRange(5f)
        sensors().addSensor(accelerometer)
        sensors().addSensor(proximity)
        val motion = AndroidMotion(context)
        val samples = mutableListOf<MotionSample>()
        val covered = mutableListOf<Boolean>()
        motion.apply(MotionRequest(50, wakeUp = false, proximity = true, batchMs = 0), samples::add, covered::add)

        fun send(sensor: Sensor, vararg values: Float) = sensors().sendSensorEventToListeners(
            SensorEventBuilder.newBuilder().setSensor(sensor).setTimestamp(1_234_000_000).setValues(values).build(),
        )
        send(accelerometer, 1f, 2f, 3f)
        assertEquals(MotionSample(1_234, 1.0, 2.0, 3.0), samples.first())

        motion.stop()
        val before = samples.size
        send(accelerometer, 4f, 5f, 6f)
        assertEquals(before, samples.size)
    }
}
