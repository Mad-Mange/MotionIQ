package se.motioniq.app

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import se.motioniq.app.data.ProfileStore
import se.motioniq.app.data.SessionDb
import se.motioniq.app.data.SessionRepository
import se.motioniq.app.data.SettingsStore
import se.motioniq.core.AppSettings
import se.motioniq.core.CandleSettings
import se.motioniq.core.EndReason
import se.motioniq.core.LightMode
import se.motioniq.core.ProfileBook
import se.motioniq.core.Sensitivity
import se.motioniq.core.SessionRecord
import se.motioniq.core.SessionStart
import se.motioniq.core.ShakeProfile
import se.motioniq.core.StartSource
import se.motioniq.core.StatsCalculator
import se.motioniq.core.StatsPeriod
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class StorageTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Opens the same file again, as after a restart of the app. */
    private fun <T> withStore(
        file: File,
        block: suspend (androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>) -> T,
    ): T = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = CoroutineScope(Dispatchers.IO + job),
            produceFile = { file },
        )
        try {
            withTimeout(10_000) { block(store) }
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun file(name: String) = File(folder.root, "$name.preferences_pb")

    @Test
    fun `defaults before the first start`() {
        val settings = withStore(file("s")) { SettingsStore(it).settings.first() }
        assertEquals(AppSettings(), settings)
        assertEquals(30, settings.timeoutSeconds)
        assertFalse(settings.shakeEnabled)
        assertTrue(settings.flipToOff)
        assertFalse(settings.smartTimeout)
        assertTrue("runs in the background once shake control is on", settings.background)
    }

    @Test
    fun `all settings survive a restart`() {
        val changed = AppSettings(
            introSeen = true,
            mode = LightMode.CANDLE,
            timeoutSeconds = 3600,
            shakeEnabled = true,
            sensitivity = Sensitivity.HIGH,
            vibrate = true,
            flipToOff = false,
            smartTimeout = true,
            background = false,
            sampleRateHz = 25,
            candle = CandleSettings(0.1f, 0.9f, 0.3f, still = true),
        )
        withStore(file("s")) { store -> SettingsStore(store).update { changed } }
        assertEquals(changed, withStore(file("s")) { SettingsStore(it).settings.first() })
    }

    @Test
    fun `acceptance 04 invalid time is never saved`() {
        withStore(file("s")) { store -> SettingsStore(store).update { it.copy(timeoutSeconds = 37) } }
        for (bad in listOf(0, 4, 3601)) {
            withStore(file("s")) { store ->
                try {
                    SettingsStore(store).update { it.copy(timeoutSeconds = bad) }
                    fail("$bad should be rejected")
                } catch (_: IllegalArgumentException) {
                }
            }
        }
        assertEquals(37, withStore(file("s")) { SettingsStore(it).settings.first().timeoutSeconds })
    }

    @Test
    fun `a broken file gives defaults`() {
        file("s").writeBytes(byteArrayOf(9, 9, 9, 9, 9, 9, 9))
        assertEquals(AppSettings(), withStore(file("s")) { SettingsStore(it).settings.first() })
    }

    @Test
    fun `the profile survives a restart and can be fully deleted`() {
        val profile = ShakeProfile(
            List(5) { doubleArrayOf(.8, .5, .5, .3) },
            List(5) { doubleArrayOf(.2, .2, .1, .1) },
            Sensitivity.NORMAL,
            50,
        )
        withStore(file("p")) { store ->
            ProfileStore(store).update { it.calibrated(profile) }
            ProfileStore(store).update { it.activateCandidate() }
            ProfileStore(store).update { it.rejected(doubleArrayOf(.7, .4, .4, .2)).counted(true) }
        }
        val back = withStore(file("p")) { ProfileStore(it).book.first() }
        assertTrue(back.personal)
        assertArrayEquals(profile.positive[0], back.active!!.positive[0], 0.0)
        assertEquals(6, back.candidate!!.negative.size)
        assertEquals(1, back.shadow.model)

        withStore(file("p")) { ProfileStore(it).deleteAll() }
        assertEquals(ProfileBook(), withStore(file("p")) { ProfileStore(it).book.first() })
    }

    // --- Database ---

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun withDb(block: suspend (SessionRepository) -> Unit) = runBlocking {
        val job = Job()
        val db = Room.databaseBuilder(context, SessionDb::class.java, "test.db").build()
        try {
            withTimeout(10_000) { block(SessionRepository(db.sessions(), CoroutineScope(Dispatchers.IO + job))) }
        } finally {
            job.cancelAndJoin()
            db.close()
        }
    }

    private suspend fun SessionRepository.await(check: (List<SessionRecord>) -> Boolean) = records.first(check)

    private fun start(id: String, utc: Long = 1_000) =
        SessionStart(id, utc, "Europe/Stockholm", LightMode.FLASHLIGHT, StartSource.SHAKE, 30)

    @Test
    fun `a session is saved and ended exactly once`() = withDb { repo ->
        repo.started(start("a"))
        repo.extended("a", 1, 0)
        repo.ended("a", 12_345, EndReason.TIMEOUT, 1, 2)
        repo.ended("a", 99_999, EndReason.BUTTON, 0, 0)
        repo.started(start("a"))
        repo.started(start("ended"))
        val row = repo.await { it.size == 2 }.first { it.id == "a" }
        assertEquals(12_345L, row.durationMs)
        assertEquals(EndReason.TIMEOUT, row.endReason)
        assertEquals(1, row.autoExtensions)
        assertEquals(2, row.manualExtensions)
    }

    @Test
    fun `acceptance 11 open row is interrupted with unknown length after process death`() {
        withDb { repo ->
            repo.started(start("done"))
            repo.ended("done", 5_000, EndReason.BUTTON, 0, 0)
            repo.started(start("died"))
            repo.await { it.size == 2 }
        }
        withDb { repo ->
            repo.started(start("new"))
            val rows = repo.await { it.size == 3 }.associateBy { it.id }
            assertEquals(EndReason.INTERRUPTED, rows["died"]!!.endReason)
            assertNull(rows["died"]!!.durationMs)
            assertEquals(EndReason.BUTTON, rows["done"]!!.endReason)
            assertNull("the new process's session is still open", rows["new"]!!.endReason)
            val stats = StatsCalculator.compute(rows.values.toList(), LocalDate.of(1970, 1, 1), StatsPeriod.TODAY)
            assertEquals(3, stats.totals.count)
            assertEquals(5_000L, stats.totals.meanMs)
        }
    }

    @Test
    fun `acceptance 09 deletion survives a restart`() {
        withDb { repo ->
            repo.started(start("a"))
            repo.ended("a", 10_000, EndReason.BUTTON, 0, 0)
            repo.started(start("b"))
            repo.await { it.size == 2 }
            repo.deleteAll()
            repo.ended("b", 30_000, EndReason.BUTTON, 0, 0)
            repo.await { it.isEmpty() }
        }
        withDb { repo -> assertTrue(repo.records.first().isEmpty()) }
    }
}
