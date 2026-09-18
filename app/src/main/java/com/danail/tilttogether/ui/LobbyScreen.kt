package com.danail.tilttogether.ui

import com.danail.tilttogether.game.Difficulty

import com.danail.tilttogether.game.GAME_LEVELS
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.GameProgress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun LobbyScreen(
    progress: GameProgress,
    onPlayLevel: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onHostGame: () -> Unit,
    onJoinGame: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF09051B), Color(0xFF160A35), Color(0xFF05030E))))
            .safeDrawingPadding()
            .padding(20.dp)
    ) {
        val landscape = maxWidth > maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("TILT TOGETHER", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color(0xFF28F0FF))
            Text("NEON CIRCUIT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFFFF3CAC))
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onPlayLevel(progress.lastPlayedLevelIndex.coerceAtMost(progress.unlockedLevelIndex)) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3CAC), contentColor = Color(0xFF070516))
            ) { Text("CONTINUE SOLO", fontWeight = FontWeight.Black) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onHostGame) { Text("HOST GAME") }
                Button(onClick = onJoinGame) { Text("JOIN GAME") }
            }
            TextButton(onClick = onOpenSettings) { Text("⚙ SETTINGS", color = Color(0xFFB8B2D8)) }
            Spacer(Modifier.height(16.dp))
            Text("SOLO LEVELS", color = Color(0xFF28F0FF), fontWeight = FontWeight.Bold)
            if (landscape) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GAME_LEVELS.withIndex().chunked(3).forEach { rowLevels ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowLevels.forEach { (index, level) ->
                                LevelCard(level, index, progress, { onPlayLevel(index) }, Modifier.weight(1f))
                            }
                            repeat(3 - rowLevels.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GAME_LEVELS.forEachIndexed { index, level ->
                        LevelCard(level, index, progress, { onPlayLevel(index) })
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelCard(
    level: GameLevel,
    index: Int,
    gameProgress: GameProgress,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val unlocked = index <= gameProgress.unlockedLevelIndex
    val progress = gameProgress.levels[index]
    Surface(
        modifier = modifier.border(1.dp, if (unlocked) Color(0xFF8B5CFF) else Color(0xFF3A3158), RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xE015112B)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("0${index + 1}", color = if (unlocked) Color(0xFF28F0FF) else Color(0xFF6F688A), fontWeight = FontWeight.Black)
            Text(level.name.uppercase(), style = MaterialTheme.typography.titleLarge, color = if (unlocked) Color(0xFFF7F4FF) else Color(0xFF6F688A), fontWeight = FontWeight.ExtraBold)
            Text(
                level.difficulty.name,
                color = when (level.difficulty) {
                    Difficulty.EASY -> Color(0xFF43FF9C)
                    Difficulty.MEDIUM -> Color(0xFFFFE45E)
                    Difficulty.HARD -> Color(0xFFFF5370)
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
            Text(level.description, color = if (unlocked) Color(0xFFB8B2D8) else Color(0xFF6F688A), style = MaterialTheme.typography.bodySmall)
            Text(
                when {
                    !unlocked -> "LOCKED"
                    progress.completed -> "${"★".repeat(progress.bestStars)}${"☆".repeat(3 - progress.bestStars)}  •  ${progress.bestScore ?: 0} pts  •  ${progress.fewestHits} hits"
                    else -> "READY"
                },
                color = when { !unlocked -> Color(0xFF6F688A); progress.completed -> Color(0xFF43FF9C); else -> Color(0xFFFFE45E) },
                style = MaterialTheme.typography.labelMedium
            )
            Button(onClick = onClick, enabled = unlocked, modifier = Modifier.fillMaxWidth()) {
                Text(if (progress.completed) "PLAY AGAIN" else if (unlocked) "PLAY" else "LOCKED")
            }
        }
    }
}
