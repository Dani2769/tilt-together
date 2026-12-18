package com.danail.tilttogether.coop

import com.danail.tilttogether.game.PlayerSettings

import com.danail.tilttogether.audio.GameAudioController
import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.data.CoopRecordsRepository
import com.danail.tilttogether.game.MAX_HEALTH
import com.danail.tilttogether.ui.*
import com.danail.tilttogether.ui.theme.*
import com.danail.tilttogether.game.GameBoard
import com.danail.tilttogether.game.Sensitivity
import com.danail.tilttogether.game.formatTime
import com.danail.tilttogether.game.isGoalUnlocked
import com.danail.tilttogether.game.obstaclesAt
import com.danail.tilttogether.input.NeutralTilt
import com.danail.tilttogether.input.TiltCalibration
import com.danail.tilttogether.input.TiltSensorEffect
import com.danail.tilttogether.input.angleDelta
import com.danail.tilttogether.input.processSingleAxisTilt
import com.danail.tilttogether.input.rememberTiltDisplayRotation

import androidx.activity.compose.LocalActivity
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.ceil

private enum class ExitAction { LEAVE, ROOM }

@Composable
fun CoopGameScreen(connection: CoopConnection, role: CoopRole, round: CoopRoundState,
                   sensitivity: Sensitivity, onSensitivityChange: (Sensitivity) -> Unit,
                   playerSettings: PlayerSettings, onPlayerSettingsChange: (PlayerSettings) -> Unit,
                   onLeave: () -> Unit) {
    val level = COOP_COURSES[round.levelIndex]
    val practice = round.levelIndex == COOP_PRACTICE_INDEX
    val splitClue = round.levelIndex == COOP_SPLIT_CLUE_INDEX
    val clue = if (splitClue) remember(round.roundId, role) { splitCluePuzzle(round.roundId).clueFor(role) } else null
    val horizontalControl = round.controlsHorizontal(role)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val rotation = rememberTiltDisplayRotation()
    val activity = checkNotNull(LocalActivity.current)
    val records = remember { CoopRecordsRepository(activity.applicationContext) }
    val previousBestScore = rememberSaveable(round.roundId) { records.load(round.levelIndex)?.bestScore ?: -1 }
    LaunchedEffect(round.roundId, round.result) {
        round.result?.let { records.save(round.levelIndex, it) }
    }
    val view = LocalView.current
    val owner = view.findViewTreeLifecycleOwner()
    // Load short effects while players are setting up, before gameplay events occur.
    val audio = remember { GameAudioController(activity.applicationContext) }
    var lastFeedbackId by rememberSaveable { mutableIntStateOf(round.events.lastOrNull()?.id ?: 0) }
    var foreground by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    val currentRound by rememberUpdatedState(round)
    var pendingExit by remember(round.roundId) { mutableStateOf<ExitAction?>(null) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var neutral by remember(round.token, rotation) { mutableStateOf<NeutralTilt?>(null) }
    var collecting by remember(round.token, rotation) { mutableStateOf(false) }
    val calibration = remember(round.token, rotation) { TiltCalibration() }
    var input by remember(round.token, rotation) { mutableFloatStateOf(0f) }
    var sampleVersion by remember(round.token, rotation) { mutableLongStateOf(0L) }
    var axisActive by remember(round.token, rotation) { mutableStateOf(false) }
    var calibrationMessage by remember(round.token, rotation) { mutableStateOf("Hold your device comfortably and keep it still.") }
    var awaitingCalibrationReset by remember(round.token) { mutableStateOf(false) }

    DisposableEffect(audio) {
        onDispose { audio.release() }
    }
    LaunchedEffect(round.events, round.token, foreground) {
        val fresh = unseenCoopEvents(round.events, lastFeedbackId, round.token)
        lastFeedbackId = maxOf(lastFeedbackId, round.events.lastOrNull()?.id ?: 0)
        if (foreground) {
            if (playerSettings.soundEnabled) fresh.forEach { audio.play(it.sound, playerSettings.soundVolume) }
            if (playerSettings.vibrationEnabled && fresh.isNotEmpty()) {
                val strong = fresh.any { it.sound in listOf(GameSound.DAMAGE, GameSound.GAME_OVER, GameSound.COMPLETE) }
                view.performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    fun resetLocalControls() {
        collecting = false
        neutral = null
        input = 0f
        axisActive = false
        calibrationMessage = "Hold your device comfortably and keep it still."
    }
    val currentResetLocalControls by rememberUpdatedState<() -> Unit> { resetLocalControls() }

    fun changeSensitivity(selected: Sensitivity) {
        if (selected == sensitivity || awaitingCalibrationReset) return
        // Stop local calibration/input even before the guest gets the new round token.
        resetLocalControls()
        awaitingCalibrationReset = true
        connection.suspendRound(round.token)
        onSensitivityChange(selected)
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                foreground = false
                currentResetLocalControls()
                connection.suspendRound(currentRound.token, CoopPauseReason.BACKGROUND)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        // Replacing an observer is not a background event. Actual ON_PAUSE above
        // and the control watchdog still protect a player who leaves the app.
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(rotation, landscape) {
        // A new screen or coordinate frame must never reuse an old neutral angle.
        val wasCalibrated = if (role == CoopRole.HOST) round.hostCalibrated else round.guestCalibrated
        if (!landscape || (wasCalibrated && neutral == null))
            connection.suspendRound(round.token, CoopPauseReason.ORIENTATION)
    }
    LaunchedEffect(round.token, rotation, landscape, foreground, collecting, awaitingCalibrationReset) {
        if (!collecting || !landscape || !foreground || awaitingCalibrationReset) return@LaunchedEffect
        val result = calibration.calibrate()
        // The connection also rejects a result if the host has already changed tokens.
        if (!collecting || !foreground || awaitingCalibrationReset || currentRound.token != round.token ||
            currentRound.phase != CoopPhase.CALIBRATING || (view.display?.rotation ?: 0) != rotation
        ) return@LaunchedEffect
        collecting = false
        if (result == null) {
            calibrationMessage = calibration.statusMessage
            return@LaunchedEffect
        }
        neutral = result
        input = 0f
        axisActive = false
        calibrationMessage = "Calibrated. Waiting for your partner…"
        connection.calibrated(round.token)
    }
    LaunchedEffect(round.token, rotation, landscape, foreground, neutral) {
        if (landscape && foreground && neutral != null) {
            var sentVersion = sampleVersion
            while (foreground && neutral != null && currentRound.token == round.token &&
                (view.display?.rotation ?: 0) == rotation
            ) {
                // A stalled sensor must not keep replaying its last command as fresh input.
                val version = sampleVersion
                if (version != sentVersion) {
                    connection.input(round.token, input)
                    sentVersion = version
                }
                delay(33)
            }
        }
    }
    if (landscape && foreground && round.phase != CoopPhase.WON && round.phase != CoopPhase.LOST) TiltSensorEffect(
        onAvailabilityChanged = { sensorAvailable = it },
        onCalibrationReading = { pitch, roll, filteredPitch, filteredRoll ->
            if (collecting && foreground && (view.display?.rotation ?: 0) == rotation) {
                calibration.record(pitch, roll, filteredPitch, filteredRoll)
            }
        },
        onReading = { pitch, roll ->
            neutral?.let { (p, r) ->
                val processed = processSingleAxisTilt(
                    angleDelta(pitch, p), angleDelta(roll, r), horizontalControl, axisActive)
                axisActive = processed.active
                input = processed.value * sensitivity.speedMultiplier
                sampleVersion++
            }
        }
    )

    val active = round.phase == CoopPhase.PLAYING || round.phase == CoopPhase.COUNTDOWN
    // Rotation into landscape recreates the activity before the first calibration.
    // The fresh token is needed, but this is still setup from the players' perspective.
    val pauseNotice = round.pauseReason?.takeUnless {
        round.elapsed == 0f && (it == CoopPauseReason.BACKGROUND || it == CoopPauseReason.ORIENTATION)
    }
    val axis = if (horizontalControl) "↔  Left / right" else "↕  Up / down"
    val axisColor = if (horizontalControl) NeonGreen else NeonPurple
    val objective = teamHint(round, role) ?: when {
        practice -> practiceInstruction(round.practiceStep)
        level.pressureSwitch != null && !round.gateOpen -> "Hold still on the gold pad for 2 seconds"
        isGoalUnlocked(level, round.collectedIds) -> "Reach the green ring"
        clue != null -> clue
        else -> "Collect the gold keys"
    }
    val calibrated = if (role == CoopRole.HOST) round.hostCalibrated else round.guestCalibrated
    val partnerReady = if (role == CoopRole.HOST) round.guestCalibrated else round.hostCalibrated
    var options by remember { mutableStateOf(false) }
    fun requestExit(action: ExitAction) {
        // A partner can finish calibrating while this dialog is open. Withdraw
        // our ready state first so the clock can't start behind the dialog.
        if (active || calibrated || collecting || neutral != null) {
            resetLocalControls()
            connection.suspendRound(round.token)
        }
        pendingExit = action
    }
    val askLeave = { requestExit(ExitAction.LEAVE) }
    BackHandler {
        when {
            active -> connection.suspendRound(round.token)
            options -> options = false
            else -> askLeave()
        }
    }
    pendingExit?.let { action ->
        val returning = action == ExitAction.ROOM
        AlertDialog(onDismissRequest = { pendingExit = null },
            title = { Text(if (returning) "End this round?" else "Leave co-op?") },
            text = { Text(when {
                returning -> "Both players will lose this round’s progress and return to the room together."
                role == CoopRole.HOST -> "This closes the room for both players."
                else -> "This ends the round and disconnects you from the room."
            }) },
            confirmButton = {
                TextButton(onClick = {
                    pendingExit = null
                    if (returning) connection.returnToRoom() else onLeave()
                }) { Text(if (returning) "End round" else "Leave", color = NeonDanger) }
            },
            dismissButton = { TextButton(onClick = { pendingExit = null }) { Text("Stay") } })
    }

    // Keep essential controls above the fold. Calibration and settings never cover a running board.
    Box(Modifier.fillMaxSize().arcadeBackground().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        when {
            round.phase == CoopPhase.WON || round.phase == CoopPhase.LOST -> {
                TeamResult(round, role, previousBestScore, connection, records, askLeave)
                if (round.phase == CoopPhase.WON) VictoryBurst(Modifier.matchParentSize())
            }
            !landscape -> Column(Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Kicker(courseLabel(round.levelIndex), NeonPurple)
                Text(level.name, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineMedium)
                TeamBoard(round, Modifier.fillMaxWidth().aspectRatio(1.85f))
                Text("Rotate to landscape", color = NeonGreen, style = MaterialTheme.typography.titleLarge)
                Text("Hold your device sideways to calibrate. If needed, enable auto-rotate or leave split screen. The timer will wait.",
                    color = NeonMutedText, textAlign = TextAlign.Center)
                TextButton(onClick = askLeave) { Text("Leave") }
            }
            active -> {
                val compact = compactGameHud()
                val wrongKey = touchesWrongKey(round)
                var warning by remember(round.token) { mutableStateOf<String?>(null) }
                var previousKeys by remember(round.token) { mutableIntStateOf(round.collectedIds.size) }
                LaunchedEffect(wrongKey, round.collectedIds) {
                    val expired = previousKeys == 1 && round.collectedIds.isEmpty() &&
                        (teamCourseAt(round.levelIndex)?.linkSeconds ?: 0) > 0
                    previousKeys = round.collectedIds.size
                    when {
                        wrongKey -> warning = "Wrong key • Check your clues"
                        expired -> warning = "Link expired • Try again"
                        else -> Unit
                    }
                    if (warning != null && !wrongKey) {
                        delay(1100)
                        warning = null
                    }
                }
                val plate = level.pressureSwitch
                val signal = if (plate != null && !round.gateOpen && round.ball == plate.position)
                    signalFeedback(round, horizontalControl, input) else null
                val keyCount = if (level.collectibles.isNotEmpty())
                    "Keys ${round.collectedIds.size}/${level.collectibles.size}" else null
                val hold = if (plate != null && !round.gateOpen && round.switchHold > 0f)
                    "${(100 * round.switchHold / plate.holdSeconds).toInt()}%" else null
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = if (compact) 6.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(when {
                                round.damageCooldown > 0f -> if (round.activeCheckpointId == null) "Try again" else "Back at checkpoint"
                                warning != null -> warning.orEmpty()
                                round.slowdownRemaining > 0f -> "Slowed"
                                else -> level.name
                            }, color = if (warning != null) NeonYellow else NeonText,
                                fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (compact && (hold != null || keyCount != null)) {
                                Text(hold ?: keyCount.orEmpty(), color = NeonYellow, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                        }
                        if (level.timeLimitSeconds > 0) Text(formatTime(round.seconds), fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, color = if (round.seconds <= 10) NeonDanger else NeonText)
                        if (!practice) Text("♥".repeat(round.health) + "♡".repeat(MAX_HEALTH - round.health),
                            Modifier.semantics { contentDescription = "${round.health} hearts" },
                            color = NeonDanger, fontSize = 18.sp, maxLines = 1)
                        if (!compact && keyCount != null) Text(keyCount,
                            color = NeonYellow, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        if (!compact && hold != null) Text(hold, color = NeonYellow)
                        TextButton(onClick = { connection.suspendRound(round.token) }) { Text("Pause") }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TeamBoard(round, Modifier.fillMaxSize())
                        if (round.phase == CoopPhase.COUNTDOWN) Surface(
                            shape = MaterialTheme.shapes.extraLarge, color = NeonSurface.copy(alpha = .93f)) {
                            Text(ceil(round.countdown.toDouble()).toInt().coerceAtLeast(1).toString(),
                                Modifier.padding(horizontal = 30.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.displayLarge, color = NeonGreen, fontWeight = FontWeight.Black)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 6.dp else 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // A guest may also stop receiving snapshots before the host's pause arrives.
                        var stalled by remember(round.token) { mutableStateOf<CoopRoundState?>(null) }
                        if (role == CoopRole.GUEST) LaunchedEffect(round.token) {
                            while (true) {
                                val snapshot = currentRound
                                delay(250)
                                if (snapshot === currentRound) stalled = snapshot
                            }
                        }
                        TiltMeter("You", horizontalControl, compact) { input }
                        TiltMeter("Partner", !horizontalControl, compact) {
                            if (round === stalled) null else round.partnerTilt(role)
                        }
                        Text(signal ?: objective, Modifier.weight(1f), fontSize = if (compact) 13.sp else 15.sp, lineHeight = 18.sp,
                            textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold,
                            color = when {
                                round.linkRemaining > 0f && round.linkRemaining <= 3f -> NeonDanger
                                signal != null && round.switchHold > 0f -> NeonGreen
                                signal != null || round.linkRemaining > 0f || clue != null -> NeonYellow
                                else -> NeonText
                            })
                    }
                }
            }
            else -> Row(Modifier.widthIn(max = 1024.dp).fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(level.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        TextButton(onClick = askLeave) { Text("Leave", color = NeonMutedText) }
                    }
                    Text(level.description, style = MaterialTheme.typography.bodyMedium, color = NeonMutedText)
                    TeamBoard(round, Modifier.fillMaxWidth().aspectRatio(1.85f))
                    Text(objective, color = NeonYellow, style = MaterialTheme.typography.bodyMedium)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Panel {
                        Kicker(if (pauseNotice != null) "TEAM PAUSED" else "${role.name}    /    YOUR AXIS", axisColor)
                        Text(axis, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, color = axisColor)
                        pauseNotice?.let { Text(it.message, style = MaterialTheme.typography.bodyMedium) }
                        Text(when {
                            awaitingCalibrationReset -> "Waiting for both controls to reset…"
                            calibrated -> "Calibrated. Waiting for your partner…"
                            !sensorAvailable -> "No motion sensor available. Check your device settings."
                            collecting -> calibration.statusMessage
                            else -> calibrationMessage
                        }, color = if (sensorAvailable) NeonText else NeonDanger, style = MaterialTheme.typography.bodyMedium)
                        if (collecting) {
                            CalibrationProgress(calibration, Modifier.heightIn(min = 50.dp))
                        } else if (!calibrated) Action("Calibrate", {
                            collecting = true
                            options = false
                        }, enabled = sensorAvailable && neutral == null && foreground && !awaitingCalibrationReset)
                        Text(if (partnerReady) "Partner ready   ·   3-second countdown after calibration"
                            else "Both calibrate, then a 3-second countdown begins.", color = NeonMutedText,
                            style = MaterialTheme.typography.bodySmall)
                        if (clue != null) Text(clue, color = NeonYellow, fontWeight = FontWeight.Bold)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { options = !options }) { Text(if (options) "Hide settings" else "Settings") }
                        if (role == CoopRole.HOST && round.pauseReason != null && !practice) {
                            TextButton(onClick = { connection.swapControls(round.token) }) { Text("Swap axes") }
                        }
                    }
                    if (options) {
                        CoopSensitivitySelector(sensitivity, enabled = !awaitingCalibrationReset, onChange = ::changeSensitivity)
                        Text("Changing sensitivity resets both calibrations.", color = NeonMutedText,
                            style = MaterialTheme.typography.bodySmall)
                        Panel {
                            AudioOptions(playerSettings, onPlayerSettingsChange)
                            SettingSwitch("Vibration", playerSettings.vibrationEnabled) {
                                onPlayerSettingsChange(playerSettings.copy(vibrationEnabled = it))
                            }
                            TextButton(onClick = { audio.play(GameSound.KEY, playerSettings.soundVolume) },
                                enabled = playerSettings.soundEnabled) { Text("Preview sound") }
                        }
                    }
                    if (role == CoopRole.HOST) TextButton(onClick = { requestExit(ExitAction.ROOM) }) { Text("Back to room") }
                }
            }
        }
    }
}

/** Both gauges use the same scale, even if the players chose different sensitivities. */
@Composable
private fun TiltMeter(label: String, horizontal: Boolean, compact: Boolean, readTilt: () -> Float?) {
    val color = if (horizontal) NeonGreen else NeonPurple
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = color, fontWeight = FontWeight.Bold,
            fontSize = if (compact) 12.sp else 14.sp, maxLines = 1)
        Canvas(Modifier.size(if (compact) 24.dp else 28.dp).semantics {
            contentDescription = if (horizontal) "$label, left and right" else "$label, up and down"
        }) {
            val extent = size.minDimension * .36f
            val direction = if (horizontal) Offset(extent, 0f) else Offset(0f, extent)
            val value = readTilt()
            drawLine(NeonMutedText.copy(alpha = .55f), center - direction, center + direction,
                2.dp.toPx(), StrokeCap.Round)
            if (value != null) {
                val dot = center + direction * (value / Sensitivity.HIGH.speedMultiplier).coerceIn(-1f, 1f)
                drawLine(color, center, dot, 2.5.dp.toPx(), StrokeCap.Round)
                drawCircle(color, 5.dp.toPx(), dot, alpha = .2f)
                drawCircle(color, 3.dp.toPx(), dot)
            }
        }
    }
}

@Composable
private fun TeamBoard(round: CoopRoundState, modifier: Modifier) {
    val level = COOP_COURSES[round.levelIndex]
    val practice = round.levelIndex == COOP_PRACTICE_INDEX
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, (maxHeight - 24.dp).coerceAtLeast(1.dp) * COOP_ASPECT + 24.dp)
        val height = (width - 24.dp) / COOP_ASPECT + 24.dp
        GameBoard(level, round.ball, obstacles = obstaclesAt(level, round.elapsed),
            practiceTarget = if (practice) PRACTICE_TARGETS.getOrNull(round.practiceStep) else null,
            goalUnlocked = (level.pressureSwitch == null || round.gateOpen) && isGoalUnlocked(level, round.collectedIds),
            switchHold = round.switchHold, gateOpen = round.gateOpen,
            collectedIds = round.collectedIds, activeCheckpointId = round.activeCheckpointId,
            animationSeconds = round.elapsed, damageImmune = round.damageCooldown > 0f,
            wallPenaltyActive = round.slowdownRemaining > 0f,
            modifier = Modifier.size(width, height))
    }
}

@Composable
private fun TeamResult(round: CoopRoundState, role: CoopRole, previousBestScore: Int,
                       connection: CoopConnection, records: CoopRecordsRepository, leave: () -> Unit) {
    val won = round.phase == CoopPhase.WON
    val practice = round.levelIndex == COOP_PRACTICE_INDEX
    val bonus = round.levelIndex == COOP_SPLIT_CLUE_INDEX
    val last = round.levelIndex == COOP_LEVELS.lastIndex
    // Anyone can choose Final Circuit directly from the guide.
    val campaignComplete = remember(round.roundId) {
        won && round.levelIndex in COOP_LEVELS.indices &&
            COOP_LEVELS.indices.all { it == round.levelIndex || records.load(it) != null }
    }
    Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Kicker(COOP_COURSES[round.levelIndex].name.uppercase(), NeonPurple)
        Text(when {
            won && practice -> "Practice complete!"
            campaignComplete && (last || previousBestScore < 0) -> "Team campaign complete!"
            won -> "Goal reached together!"
            round.health == 0 -> "Out of hearts"
            else -> "Time’s up"
        }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = if (won) NeonGreen else NeonDanger)
        round.result?.let { result ->
            RoundAward(result.stars, result.score, previousBestScore, team = true)
            Text("${formatTime(result.elapsedSeconds)}   ·   ${result.health} hearts   ·   ${result.hits} hits")
            if (result.stars < 3) {
                val target = teamExpertTime(COOP_LEVELS[round.levelIndex].timeLimitSeconds)
                Text("For 3 stars, finish in ${formatTime(target)} with all 3 hearts and at most 5 hits.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = NeonMutedText)
            }
        }
        if (!won) Text(COOP_COURSES[round.levelIndex].description, color = NeonMutedText, textAlign = TextAlign.Center)
        if (role == CoopRole.HOST) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (won && !bonus) Button(onClick = connection::nextGame) {
                    Text(if (practice) "Start level 1" else if (last) "Play from level 1" else "Next level")
                }
                OutlinedButton(onClick = connection::retryGame) { Text(if (won) "Play again" else "Retry") }
            }
            TextButton(onClick = connection::returnToRoom) { Text("Back to room") }
        } else Text("Waiting for the host to choose the next round.", color = NeonMutedText)
        TextButton(onClick = leave) { Text("Leave", color = NeonMutedText) }
    }
}

@Composable
internal fun CoopSensitivitySelector(sensitivity: Sensitivity, enabled: Boolean = true,
                                     onChange: (Sensitivity) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your sensitivity", color = NeonMutedText, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sensitivity.entries.forEach { option ->
                FilterChip(selected = sensitivity == option, enabled = enabled,
                    onClick = { onChange(option) }, label = { Text(option.label) })
            }
        }
    }
}
