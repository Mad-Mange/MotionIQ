package se.motioniq.app

import android.app.Application
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import se.motioniq.app.data.ProfileStore
import se.motioniq.app.data.SessionDb
import se.motioniq.app.data.SessionRepository
import se.motioniq.app.data.SettingsStore
import se.motioniq.app.hardware.AndroidAwakeGuard
import se.motioniq.app.hardware.AndroidCameraAccess
import se.motioniq.app.hardware.AndroidClock
import se.motioniq.app.hardware.AndroidHaptics
import se.motioniq.app.hardware.AndroidMotion
import se.motioniq.app.hardware.AndroidTorch
import se.motioniq.core.AppSettings
import se.motioniq.core.MotionController
import se.motioniq.core.ProfileBook
import java.util.UUID

class MotionIqApp : Application() {
    val container by lazy { AppContainer(this) }
}

val Context.container: AppContainer get() = (applicationContext as MotionIqApp).container

/** Simple manual injection. The controller lives as long as the process. */
class AppContainer(context: Context) {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val settingsStore = SettingsStore(preferences(context, "settings"))
    private val profileStore = ProfileStore(preferences(context, "profile"))
    private val db = Room.databaseBuilder(context, SessionDb::class.java, "sessions.db").build()
    val sessions = SessionRepository(db.sessions(), io)

    val motion = AndroidMotion(context)
    val torch = AndroidTorch(context)
    val camera = AndroidCameraAccess(context)
    val awake = AndroidAwakeGuard(context)

    val controller = MotionController(
        scope = main,
        clock = AndroidClock,
        torch = torch,
        motion = motion,
        log = sessions,
        haptics = AndroidHaptics(context),
        awake = awake,
        camera = camera,
        newId = { UUID.randomUUID().toString() },
        onShadow = { accepted -> updateProfiles { it.counted(accepted) } },
    )

    private val mutableSettings = MutableStateFlow<AppSettings?>(null)

    /** Null until the settings have been read from disk the first time. */
    val settings: StateFlow<AppSettings?> = mutableSettings

    val profiles: StateFlow<ProfileBook> =
        profileStore.book.stateIn(main, SharingStarted.Eagerly, ProfileBook())

    init {
        main.launch {
            settingsStore.settings.collect {
                mutableSettings.value = it
                controller.updateSettings(it)
            }
        }
        main.launch { profiles.collect(controller::updateProfiles) }
    }

    fun wantsBackground(s: AppSettings): Boolean = s.shakeEnabled && s.background && camera.granted()

    /** Waits for the settings, since the process may just have started. */
    suspend fun wantsBackground(): Boolean = wantsBackground(settings.filterNotNull().first())

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        io.launch { settingsStore.update(change) }
    }

    fun updateProfiles(change: (ProfileBook) -> ProfileBook) {
        io.launch { profileStore.update(change) }
    }

    fun deleteProfiles() {
        io.launch { profileStore.deleteAll() }
    }

    private fun preferences(context: Context, name: String) = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        scope = io,
        produceFile = { context.preferencesDataStoreFile(name) },
    )
}
