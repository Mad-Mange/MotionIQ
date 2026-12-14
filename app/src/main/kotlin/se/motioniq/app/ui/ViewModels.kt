package se.motioniq.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import se.motioniq.app.AppContainer
import se.motioniq.core.AppSettings
import se.motioniq.core.CandleSettings
import se.motioniq.core.ControllerState
import se.motioniq.core.EndReason
import se.motioniq.core.LightMode
import se.motioniq.core.ProfileBook
import se.motioniq.core.Stats
import se.motioniq.core.StatsCalculator
import se.motioniq.core.StatsPeriod
import se.motioniq.core.TimeoutInput
import se.motioniq.core.Trainer
import se.motioniq.core.TrainerPhase
import se.motioniq.core.TrainerState
import java.time.LocalDate

class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val controller = container.controller
    val settings: StateFlow<AppSettings?> = container.settings
    val control: StateFlow<ControllerState> = controller.state
    val profiles: StateFlow<ProfileBook> = container.profiles

    val hasFlash get() = container.torch.present
    val hasAccelerometer get() = container.motion.hasAccelerometer
    val hasWakeUp get() = container.motion.hasWakeUpAccelerometer
    val hasProximity get() = container.motion.hasProximity

    private val candlePreview = MutableStateFlow<CandleSettings?>(null)
    private var candleSave: Job? = null

    /** The sliders respond at once but are only saved when the finger has stopped. */
    val candle: StateFlow<CandleSettings> = combine(settings, candlePreview) { saved, preview ->
        preview ?: saved?.candle ?: CandleSettings()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CandleSettings())

    fun cameraGranted() = container.camera.granted()

    fun toggle() = controller.toggle()
    fun turnOff() = controller.turnOff(EndReason.BUTTON)
    fun addTime() = controller.addTime()
    fun dismissProblem() = controller.dismissProblem()

    fun setMode(mode: LightMode) {
        if (settings.value?.mode == mode) return
        controller.turnOff(EndReason.MODE_CHANGED)
        container.updateSettings { it.copy(mode = mode) }
    }

    fun setTimeout(seconds: Int) {
        if (TimeoutInput.isValid(seconds)) container.updateSettings { it.copy(timeoutSeconds = seconds) }
    }

    fun update(change: (AppSettings) -> AppSettings) = container.updateSettings(change)
    fun usePersonal(on: Boolean) = container.updateProfiles { it.usePersonal(on) }

    fun setCandle(next: CandleSettings) {
        candlePreview.value = next
        candleSave?.cancel()
        candleSave = viewModelScope.launch {
            delay(300)
            container.updateSettings { it.copy(candle = next) }
        }
    }

    /** "That was not a shake": turns off and adds only the marked vector to the candidate. */
    fun reportFalseShake() {
        val vector = controller.takeFalseShake() ?: return
        container.updateProfiles { it.rejected(vector) }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer { MainViewModel(container) }
            initializer { TrainViewModel(container) }
            initializer { StatsViewModel(container) }
        }
    }
}

class TrainViewModel(private val container: AppContainer) : ViewModel() {
    private val controller = container.controller
    private var trainer: Trainer? = null
    private var capturing = false
    private val mutableState = MutableStateFlow(TrainerState())
    val state: StateFlow<TrainerState> = mutableState.asStateFlow()
    val profiles: StateFlow<ProfileBook> = container.profiles

    init {
        // A half-finished calibration is no longer valid if the conditions change.
        viewModelScope.launch {
            container.settings.map { it?.sensitivity to it?.sampleRateHz }
                .distinctUntilChanged().drop(1).collect { cancel() }
        }
    }

    fun startCalibration() = replaceTrainer { startCalibration() }

    fun startTest() {
        val candidate = trainer?.profile ?: profiles.value.candidate ?: return
        replaceTrainer { startTest(candidate) }
    }

    fun beginRecording() = change { beginRecording() }
    fun endRecording() = change { endRecording() }

    fun cancel() = change { cancel() }

    fun activateCandidate() {
        container.updateProfiles { it.activateCandidate() }
        cancel()
    }

    fun keepStandard() {
        container.updateProfiles { it.usePersonal(false) }
        cancel()
    }

    fun usePersonal(on: Boolean) = container.updateProfiles { it.usePersonal(on) }
    fun discardCandidate() = container.updateProfiles { it.discardCandidate() }
    fun undo() = container.updateProfiles { it.undo() }
    fun deleteProfile() {
        container.deleteProfiles()
        cancel()
    }

    /** The tab or the app was left. The sensors are released immediately. */
    fun pause() {
        if (capturing) {
            capturing = false
            controller.endCapture()
        }
    }

    fun resume() = syncCapture()

    override fun onCleared() = pause()

    private fun replaceTrainer(action: Trainer.() -> Unit) {
        val settings = container.settings.value ?: return
        trainer = Trainer(settings.sensitivity, settings.sampleRateHz)
        change(action)
    }

    private fun change(action: Trainer.() -> Unit) {
        val t = trainer ?: return
        val before = t.state.phase
        t.action()
        publish(t, before)
    }

    private fun publish(t: Trainer, before: TrainerPhase) {
        val after = t.state.phase
        if (before != after && after == TrainerPhase.CALIBRATED) {
            t.profile?.let { profile -> container.updateProfiles { it.calibrated(profile) } }
        }
        mutableState.value = t.state
        syncCapture()
    }

    private fun syncCapture() {
        val t = trainer ?: return
        if (t.state.usesSensors && !capturing) {
            capturing = true
            controller.beginCapture { sample ->
                val active = trainer ?: return@beginCapture
                val before = active.state.phase
                active.onSample(sample)
                if (active.state != mutableState.value) publish(active, before)
            }
        } else if (!t.state.usesSensors) {
            pause()
        }
    }
}

class StatsViewModel(private val container: AppContainer) : ViewModel() {
    private val mutablePeriod = MutableStateFlow(StatsPeriod.WEEK)
    val period: StateFlow<StatsPeriod> = mutablePeriod.asStateFlow()

    /** Moves to the next day even if the screen stays open past midnight. */
    private val today: Flow<LocalDate> = flow {
        while (true) {
            emit(LocalDate.now())
            delay(30_000)
        }
    }.distinctUntilChanged()

    /** Null while the history is being read, after that always a value. */
    val stats: StateFlow<StatsView?> =
        combine(container.sessions.records, mutablePeriod, today) { records, period, today ->
            StatsView(records.isEmpty(), StatsCalculator.compute(records, today, period))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPeriod(period: StatsPeriod) {
        mutablePeriod.value = period
    }

    fun deleteAll() = container.sessions.deleteAll()
}

data class StatsView(val empty: Boolean, val stats: Stats)
