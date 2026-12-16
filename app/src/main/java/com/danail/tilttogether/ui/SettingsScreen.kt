package com.danail.tilttogether.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.danail.tilttogether.game.GAME_LEVELS
import com.danail.tilttogether.game.PlayerSettings
import com.danail.tilttogether.game.Sensitivity
import com.danail.tilttogether.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    onSettingsChange: (PlayerSettings) -> Unit,
    onResetProgress: () -> Unit,
    onResetTutorials: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var resetMessage by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    ArcadePage("Settings", onBack, modifier) {
        Panel {
            Kicker("TILT SENSITIVITY", NeonGreen)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sensitivity.entries.forEach { option ->
                    val selected = settings.sensitivity == option
                    Button(onClick = { onSettingsChange(settings.copy(sensitivity = option)) },
                        modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected) NeonGreen else NeonSurfaceBright,
                            contentColor = if (selected) NeonBackground else NeonText)) { Text(option.label) }
                }
            }
            Text("Lower sensitivity gives you finer control. In co-op this only affects your axis.",
                style = MaterialTheme.typography.bodyMedium, color = NeonMutedText)
            SettingSwitch("Vibration", settings.vibrationEnabled) {
                onSettingsChange(settings.copy(vibrationEnabled = it))
            }
            SettingSwitch("Keep screen awake during play", settings.keepScreenAwake) {
                onSettingsChange(settings.copy(keepScreenAwake = it))
            }
        }
        Panel {
            Kicker("AUDIO", NeonPurple)
            AudioOptions(settings, onSettingsChange)
        }
        Panel {
            Kicker("SOLO", NeonCyan)
            TextButton(onClick = { showHelp = !showHelp }) {
                Text(if (showHelp) "Hide gameplay tips" else "Gameplay tips")
            }
            if (showHelp) {
                GAME_LEVELS.flatMap { it.tutorialTips }.distinctBy { it.id }.forEach { tip ->
                    Text(tip.title, color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                    Text(tip.message, color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
                }
            }
            TextButton(onClick = { onResetTutorials(); resetMessage = "Tutorial hints restored." }) {
                Text("Show tutorial hints again")
            }
            TextButton(onClick = { confirmReset = true }) { Text("Reset solo progress", color = NeonDanger) }
            resetMessage?.let { Text(it, color = NeonMutedText) }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset solo progress?") },
        text = { Text("This removes solo unlocks, stars and records. Co-op records and settings will stay on this device.") },
        confirmButton = {
            TextButton(onClick = {
                confirmReset = false
                onResetProgress()
                resetMessage = "Solo progress reset."
            }) { Text("Reset", color = NeonDanger) }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
    )
}

@Composable
internal fun AudioOptions(settings: PlayerSettings, change: (PlayerSettings) -> Unit) {
    SettingSwitch("Effects   ${(settings.soundVolume * 100).roundToInt()}%", settings.soundEnabled) {
        change(settings.copy(soundEnabled = it))
    }
    Slider(settings.soundVolume, { change(settings.copy(soundVolume = it)) }, enabled = settings.soundEnabled)
    SettingSwitch("Music   ${(settings.musicVolume * 100).roundToInt()}%", settings.musicEnabled) {
        change(settings.copy(musicEnabled = it))
    }
    Slider(settings.musicVolume, { change(settings.copy(musicVolume = it)) }, enabled = settings.musicEnabled)
}

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), color = NeonText)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
