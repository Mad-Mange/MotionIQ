package se.motioniq.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import se.motioniq.core.AppSettings
import se.motioniq.core.CandleSettings
import se.motioniq.core.LightMode
import se.motioniq.core.ProfileBook
import se.motioniq.core.ProfileCodec
import se.motioniq.core.Sensitivity
import se.motioniq.core.ShadowCount
import se.motioniq.core.ShakeProfile
import se.motioniq.core.TimeoutInput
import java.io.IOException

private fun DataStore<Preferences>.safeData(): Flow<Preferences> =
    data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

class SettingsStore(private val store: DataStore<Preferences>) {
    val settings: Flow<AppSettings> = store.safeData().map(::read).distinctUntilChanged()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val next = change(read(prefs))
            require(TimeoutInput.isValid(next.timeoutSeconds)) { "An invalid time is never saved" }
            write(prefs, next)
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            introSeen = p[INTRO] ?: d.introSeen,
            mode = enumOr(p[MODE], d.mode),
            timeoutSeconds = p[TIMEOUT]?.takeIf(TimeoutInput::isValid) ?: d.timeoutSeconds,
            shakeEnabled = p[SHAKE] ?: d.shakeEnabled,
            sensitivity = enumOr(p[SENSITIVITY], d.sensitivity),
            vibrate = p[VIBRATE] ?: d.vibrate,
            flipToOff = p[FLIP] ?: d.flipToOff,
            smartTimeout = p[SMART] ?: d.smartTimeout,
            background = p[BACKGROUND] ?: d.background,
            sampleRateHz = p[RATE]?.takeIf { it == 25 || it == 50 } ?: d.sampleRateHz,
            candle = CandleSettings(
                warmth = (p[WARMTH] ?: d.candle.warmth).coerceIn(0f, 1f),
                brightness = (p[BRIGHTNESS] ?: d.candle.brightness).coerceIn(0f, 1f),
                flicker = (p[FLICKER] ?: d.candle.flicker).coerceIn(0f, 1f),
                still = p[STILL] ?: d.candle.still,
            ),
        )
    }

    private fun write(p: MutablePreferences, s: AppSettings) {
        p[INTRO] = s.introSeen
        p[MODE] = s.mode.name
        p[TIMEOUT] = s.timeoutSeconds
        p[SHAKE] = s.shakeEnabled
        p[SENSITIVITY] = s.sensitivity.name
        p[VIBRATE] = s.vibrate
        p[FLIP] = s.flipToOff
        p[SMART] = s.smartTimeout
        p[BACKGROUND] = s.background
        p[RATE] = s.sampleRateHz
        p[WARMTH] = s.candle.warmth
        p[BRIGHTNESS] = s.candle.brightness
        p[FLICKER] = s.candle.flicker
        p[STILL] = s.candle.still
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        val INTRO = booleanPreferencesKey("intro_seen")
        val MODE = stringPreferencesKey("mode")
        val TIMEOUT = intPreferencesKey("timeout_seconds")
        val SHAKE = booleanPreferencesKey("shake")
        val SENSITIVITY = stringPreferencesKey("sensitivity")
        val VIBRATE = booleanPreferencesKey("vibrate")
        val FLIP = booleanPreferencesKey("flip_to_off")
        val SMART = booleanPreferencesKey("smart_timeout")
        val BACKGROUND = booleanPreferencesKey("background")
        val RATE = intPreferencesKey("sample_rate")
        val WARMTH = floatPreferencesKey("candle_warmth")
        val BRIGHTNESS = floatPreferencesKey("candle_brightness")
        val FLICKER = floatPreferencesKey("candle_flicker")
        val STILL = booleanPreferencesKey("candle_still")
    }
}

/** Stores only vectors, version, sensor type and settings. Never raw sensor values. */
class ProfileStore(private val store: DataStore<Preferences>) {
    val book: Flow<ProfileBook> = store.safeData().map(::read)

    suspend fun update(change: (ProfileBook) -> ProfileBook) {
        store.edit { prefs ->
            val next = change(read(prefs))
            put(prefs, ACTIVE, next.active)
            put(prefs, CANDIDATE, next.candidate)
            put(prefs, PREVIOUS, next.previous)
            prefs[PERSONAL] = next.personal
            prefs[SHADOW_BASE] = next.shadow.baseline
            prefs[SHADOW_MODEL] = next.shadow.model
        }
    }

    suspend fun deleteAll() {
        store.edit { it.clear() }
    }

    private fun read(p: Preferences): ProfileBook {
        val active = p[ACTIVE]?.let(ProfileCodec::decode)
        return ProfileBook(
            active = active,
            candidate = p[CANDIDATE]?.let(ProfileCodec::decode),
            previous = p[PREVIOUS]?.let(ProfileCodec::decode),
            personal = active != null && p[PERSONAL] == true,
            shadow = ShadowCount(p[SHADOW_BASE] ?: 0, p[SHADOW_MODEL] ?: 0),
        )
    }

    private fun put(p: MutablePreferences, key: Preferences.Key<String>, profile: ShakeProfile?) {
        if (profile == null) p.remove(key) else p[key] = ProfileCodec.encode(profile)
    }

    private companion object {
        val ACTIVE = stringPreferencesKey("active")
        val CANDIDATE = stringPreferencesKey("candidate")
        val PREVIOUS = stringPreferencesKey("previous")
        val PERSONAL = booleanPreferencesKey("personal")
        val SHADOW_BASE = intPreferencesKey("shadow_baseline")
        val SHADOW_MODEL = intPreferencesKey("shadow_model")
    }
}
