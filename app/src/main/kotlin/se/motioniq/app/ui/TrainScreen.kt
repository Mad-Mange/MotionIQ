package se.motioniq.app.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import se.motioniq.app.R
import se.motioniq.core.AppSettings
import se.motioniq.core.EverydayMove
import se.motioniq.core.ProfileBook
import se.motioniq.core.Sensitivity
import se.motioniq.core.ShakeProfile
import se.motioniq.core.Trainer
import se.motioniq.core.TrainerHint
import se.motioniq.core.TrainerPhase
import se.motioniq.core.TrainerState

/** The sensors are only used while the screen is visible, and the screen stays on during a session. */
@Composable
private fun CaptureWhileVisible(train: TrainViewModel, active: Boolean) {
    LifecycleStartEffect(train) {
        train.resume()
        onStopOrDispose { train.pause() }
    }
    val view = LocalView.current
    DisposableEffect(active) {
        view.keepScreenOn = active
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
fun IntroScreen(
    train: TrainViewModel,
    hasAccelerometer: Boolean,
    onEnable: () -> Unit,
    onCalibrate: () -> Unit,
    onSkip: () -> Unit,
) {
    val state by train.state.collectAsStateWithLifecycle()
    var succeeded by rememberSaveable { mutableStateOf(false) }
    val listening = state.phase == TrainerPhase.SHAKES
    CaptureWhileVisible(train, listening)
    LaunchedEffect(state.done) {
        if (listening && state.done > 0) {
            succeeded = true
            train.cancel()
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .safeDrawingPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        ShakeIllustration(moving = listening)
        ScreenTitle(stringResource(R.string.intro_title))
        Text(stringResource(R.string.intro_body))
        Text(stringResource(R.string.intro_privacy), color = Palette.Muted)
        when {
            !hasAccelerometer -> Text(stringResource(R.string.intro_no_sensor), color = Palette.Amber)
            succeeded -> Polite(stringResource(R.string.intro_success))
            listening -> {
                Polite(stringResource(R.string.intro_listening))
                state.hint?.let { Polite(stringResource(it.text)) }
            }
        }
        when {
            succeeded -> {
                BigButton(R.string.intro_enable, onEnable)
                OutlinedButton(onCalibrate, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.intro_calibrate))
                }
            }
            hasAccelerometer && !listening -> BigButton(R.string.intro_try, train::startCalibration)
        }
        TextButton(
            onClick = {
                train.cancel()
                onSkip()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.intro_skip)) }
    }
}

@Composable
fun TrainScreen(train: TrainViewModel, settings: AppSettings) {
    val state by train.state.collectAsStateWithLifecycle()
    val book by train.profiles.collectAsStateWithLifecycle()
    CaptureWhileVisible(train, state.usesSensors)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (state.phase) {
            TrainerPhase.IDLE -> Overview(train, book, settings)
            TrainerPhase.SHAKES -> Step(
                title = stringResource(R.string.train_shake_title, state.done + 1, Trainer.EXAMPLES),
                body = stringResource(R.string.train_shake_body),
                state = state,
                onCancel = train::cancel,
            ) {
                ShakeIllustration(moving = true)
                Polite(stringResource(R.string.train_listening))
            }
            TrainerPhase.EVERYDAY -> Step(
                title = stringResource(R.string.train_everyday_title, state.done + 1, Trainer.EXAMPLES),
                body = stringResource(R.string.train_everyday_body),
                state = state,
                onCancel = train::cancel,
            ) {
                MoveText(state.move)
                RecordButton(state, R.string.train_record, train)
            }
            TrainerPhase.CALIBRATED -> Calibrated(train, state)
            TrainerPhase.TEST_SHAKES -> Step(
                title = stringResource(R.string.train_test_shake_title, state.done + 1, Trainer.EXAMPLES),
                body = stringResource(R.string.train_test_shake_body),
                state = state,
                onCancel = train::cancel,
            ) {
                ShakeIllustration(moving = state.recording)
                RecordButton(state, R.string.train_begin, train, canFinish = false)
            }
            TrainerPhase.TEST_EVERYDAY -> Step(
                title = stringResource(R.string.train_test_everyday_title, state.done + 1, Trainer.EXAMPLES),
                body = stringResource(R.string.train_test_everyday_body),
                state = state,
                onCancel = train::cancel,
            ) {
                MoveText(state.move)
                RecordButton(state, R.string.train_begin, train)
            }
            TrainerPhase.RESULT -> Result(train, state)
        }
    }
}

@Composable
private fun Overview(train: TrainViewModel, book: ProfileBook, settings: AppSettings) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    ScreenTitle(stringResource(R.string.train_title))
    Text(stringResource(R.string.train_intro), color = Palette.Muted)
    BigButton(if (book.isEmpty) R.string.train_start else R.string.train_restart, train::startCalibration)

    book.active?.let { active ->
        SectionCard(title = stringResource(R.string.profile_title)) {
            val details = active.describe()
            if (active.fits(settings)) {
                SwitchRow(
                    stringResource(R.string.profile_personal),
                    details,
                    book.personal,
                    train::usePersonal,
                )
            } else {
                Text(details, color = Palette.Muted)
                Text(stringResource(R.string.profile_mismatch), color = Palette.Amber)
                if (book.personal) {
                    OutlinedButton({ train.usePersonal(false) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.profile_conflict_standard))
                    }
                }
            }
            Shadow(book.takeIf { it.candidate == null && !it.personal })
            if (book.canUndo) {
                OutlinedButton(train::undo, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.profile_undo))
                }
            }
        }
    }
    book.candidate?.let { candidate ->
        SectionCard(title = stringResource(R.string.profile_candidate)) {
            Text(candidate.describe(), color = Palette.Muted)
            Shadow(book)
            if (candidate.fits(settings)) {
                BigButton(R.string.train_test, train::startTest)
                OutlinedButton(train::activateCandidate, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.profile_activate_candidate))
                }
            } else {
                Text(stringResource(R.string.profile_mismatch), color = Palette.Amber)
            }
            TextButton(train::discardCandidate, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.profile_discard_candidate))
            }
        }
    }
    if (!book.isEmpty) {
        TextButton({ confirmDelete = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.profile_delete), color = Palette.Danger)
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.profile_delete),
            body = stringResource(R.string.profile_delete_body),
            confirm = stringResource(R.string.delete),
            onConfirm = train::deleteProfile,
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun Shadow(book: ProfileBook?) {
    val shadow = book?.shadow ?: return
    if (shadow.baseline > 0) {
        Text(stringResource(R.string.profile_shadow, shadow.baseline, shadow.model))
    }
}

@Composable
private fun ShakeProfile.describe() = stringResource(
    R.string.profile_details,
    stringResource(sensitivity.label).lowercase(),
    sampleRateHz,
    positive.size,
    negative.size,
)

@get:StringRes
val Sensitivity.label: Int
    get() = when (this) {
        Sensitivity.LOW -> R.string.sensitivity_low
        Sensitivity.NORMAL -> R.string.sensitivity_normal
        Sensitivity.HIGH -> R.string.sensitivity_high
    }

@Composable
private fun Step(
    title: String,
    body: String,
    state: TrainerState,
    onCancel: () -> Unit,
    content: @Composable () -> Unit,
) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
    )
    LinearProgressIndicator(
        progress = { state.done / Trainer.EXAMPLES.toFloat() },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(body, color = Palette.Muted)
    SectionCard { content() }
    state.hint?.let { Polite(stringResource(it.text)) }
    TextButton(onCancel, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun RecordButton(
    state: TrainerState,
    @StringRes start: Int,
    train: TrainViewModel,
    canFinish: Boolean = true,
) {
    if (!state.recording) {
        BigButton(start, train::beginRecording)
        return
    }
    Polite(stringResource(R.string.train_recording))
    if (canFinish) BigButton(R.string.train_done, train::endRecording)
}

@Composable
private fun MoveText(move: EverydayMove) = Text(
    stringResource(
        when (move) {
            EverydayMove.WALK -> R.string.move_walk
            EverydayMove.PICK_UP -> R.string.move_pick_up
            EverydayMove.SIT_DOWN -> R.string.move_sit_down
            EverydayMove.PUT_DOWN -> R.string.move_put_down
            EverydayMove.POCKET -> R.string.move_pocket
        },
    ),
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun Calibrated(train: TrainViewModel, state: TrainerState) {
    ScreenTitle(stringResource(R.string.train_calibrated_title))
    if (state.hardExamples > 0) {
        Text(pluralStringResource(R.plurals.train_hard, state.hardExamples, state.hardExamples))
    }
    Text(stringResource(R.string.train_calibrated_body), color = Palette.Muted)
    BigButton(R.string.train_test, train::startTest)
    TextButton(train::cancel, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.train_later))
    }
}

@Composable
private fun Result(train: TrainViewModel, state: TrainerState) {
    val e = state.evaluation
    ScreenTitle(stringResource(R.string.result_title))
    SectionCard(title = stringResource(R.string.result_baseline)) {
        Text(stringResource(R.string.result_hits, e.baselineHits, e.total))
        Text(stringResource(R.string.result_false, e.baselineFalse, e.total))
    }
    SectionCard(title = stringResource(R.string.result_model)) {
        Text(stringResource(R.string.result_hits, e.modelHits, e.total))
        Text(stringResource(R.string.result_false, e.modelFalse, e.total))
    }
    Text(
        stringResource(
            if (e.recommendStandard) R.string.result_recommend_standard else R.string.result_recommend_personal,
        ),
    )
    // The recommendation only decides which button is emphasised. The user always makes the choice.
    val (primary, secondary) = if (e.recommendStandard) {
        (R.string.result_keep_standard to train::keepStandard) to
            (R.string.result_activate to train::activateCandidate)
    } else {
        (R.string.result_activate to train::activateCandidate) to
            (R.string.result_keep_standard to train::keepStandard)
    }
    BigButton(primary.first) { primary.second() }
    OutlinedButton({ secondary.second() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(secondary.first))
    }
}

@get:StringRes
private val TrainerHint.text: Int
    get() = when (this) {
        TrainerHint.TOO_WEAK -> R.string.hint_too_weak
        TrainerHint.NOT_TWO_PEAKS -> R.string.hint_not_two_peaks
        TrainerHint.INCOMPLETE -> R.string.hint_incomplete
        TrainerHint.MISSED -> R.string.hint_missed
    }

@Composable
private fun Polite(text: String) =
    Text(text, color = Palette.Mint, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun BigButton(@StringRes label: Int, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(label), textAlign = TextAlign.Center)
    }
}

/** Shows two quick shakes and a pause. Stands still if animations are turned off on the phone. */
@Composable
private fun ShakeIllustration(moving: Boolean) {
    val transition = rememberInfiniteTransition(label = "shake")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 2200
                0f at 0 using LinearEasing
                -22f at 110
                22f at 220
                0f at 330
                -22f at 440
                22f at 550
                0f at 660
                0f at 2200
            },
            RepeatMode.Restart,
        ),
        label = "angle",
    )
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_train),
            contentDescription = null,
            tint = Palette.Mint,
            modifier = Modifier.size(96.dp).graphicsLayer { rotationZ = if (moving) angle else 0f },
        )
    }
}
