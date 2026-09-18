package com.danail.tilttogether.ui

import com.danail.tilttogether.game.GAME_LEVELS
import com.danail.tilttogether.game.PlayerSettings
import com.danail.tilttogether.game.Sensitivity

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    onSettingsChange: (PlayerSettings) -> Unit,
    onResetProgress: () -> Unit,
    onResetTutorials: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmReset by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF09051B), Color(0xFF160A35), Color(0xFF05030E))))
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Lobby") }
            Text("SETTINGS", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color(0xFF28F0FF))
        }
        Spacer(Modifier.height(18.dp))
        Surface(
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF8B5CFF), RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xF015112B)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("DEFAULT SENSITIVITY", color = Color(0xFFFF3CAC), fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sensitivity.entries.forEach { option ->
                        Button(
                            onClick = { onSettingsChange(settings.copy(sensitivity = option)) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (settings.sensitivity == option) Color(0xFF28F0FF) else Color(0xFF211A42),
                                contentColor = if (settings.sensitivity == option) Color(0xFF070516) else Color(0xFFF7F4FF)
                            )
                        ) { Text(option.label) }
                    }
                }
                SettingSwitch("Collision vibration", settings.vibrationEnabled) {
                    onSettingsChange(settings.copy(vibrationEnabled = it))
                }
                SettingSwitch("Sound effects", settings.soundEnabled) {
                    onSettingsChange(settings.copy(soundEnabled = it))
                }
                Column {
                    Text(
                        "Sound volume ${(settings.soundVolume * 100).toInt()}%",
                        color = if (settings.soundEnabled) Color(0xFFF7F4FF) else Color(0xFF6F688A)
                    )
                    Slider(
                        value = settings.soundVolume,
                        onValueChange = { onSettingsChange(settings.copy(soundVolume = it)) },
                        enabled = settings.soundEnabled,
                        valueRange = 0f..1f
                    )
                }
                SettingSwitch("Background music", settings.musicEnabled) {
                    onSettingsChange(settings.copy(musicEnabled = it))
                }
                Column {
                    Text(
                        "Music volume ${(settings.musicVolume * 100).toInt()}%",
                        color = if (settings.musicEnabled) Color(0xFFF7F4FF) else Color(0xFF6F688A)
                    )
                    Slider(
                        value = settings.musicVolume,
                        onValueChange = { onSettingsChange(settings.copy(musicVolume = it)) },
                        enabled = settings.musicEnabled,
                        valueRange = 0f..1f
                    )
                }
                SettingSwitch("Keep screen awake while playing", settings.keepScreenAwake) {
                    onSettingsChange(settings.copy(keepScreenAwake = it))
                }
                TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showHelp) "HIDE HOW TO PLAY" else "HOW TO PLAY")
                }
                if (showHelp) {
                    GAME_LEVELS.flatMap { it.tutorialTips }.distinctBy { it.id }.forEach { tip ->
                        Column {
                            Text(tip.title, color = Color(0xFF28F0FF), fontWeight = FontWeight.Bold)
                            Text(tip.message, color = Color(0xFFB8B2D8), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(onClick = onResetTutorials, modifier = Modifier.fillMaxWidth()) {
                        Text("SHOW TUTORIAL HINTS AGAIN", color = Color(0xFFFFE45E))
                    }
                }
                Button(
                    onClick = { confirmReset = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A1736), contentColor = Color(0xFFFF9DBF))
                ) { Text("RESET SAVED PROGRESS") }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset progress?") },
            text = { Text("All completed levels and personal records will be removed. Settings will be kept.") },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; onResetProgress() }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFF7F4FF))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
