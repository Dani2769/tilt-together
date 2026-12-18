package com.danail.tilttogether.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.coop.*
import com.danail.tilttogether.data.CoopRecordsRepository
import com.danail.tilttogether.game.*
import com.danail.tilttogether.ui.theme.*

enum class MenuPage { HOME, SOLO, COOP }

@Composable
fun LobbyScreen(
    page: MenuPage,
    onPageChange: (MenuPage) -> Unit,
    progress: GameProgress,
    onPlayLevel: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onHostGame: (Int) -> Unit,
    onJoinGame: () -> Unit,
    modifier: Modifier = Modifier
) {
    val home = { onPageChange(MenuPage.HOME) }
    BackHandler(enabled = page != MenuPage.HOME, onBack = home)
    when (page) {
        MenuPage.HOME -> Home(progress, onPageChange, onOpenSettings, modifier)
        MenuPage.SOLO -> ArcadePage("Solo", home, modifier, { SettingsLink(onOpenSettings) }) {
            SoloMenu(progress, onPlayLevel)
        }
        MenuPage.COOP -> ArcadePage("Co-op", home, modifier, { SettingsLink(onOpenSettings) }) {
            TeamMenu(onHostGame, onJoinGame)
        }
    }
}

@Composable
private fun SettingsLink(onOpen: () -> Unit) {
    TextButton(onClick = onOpen) { Text("Settings", color = NeonMutedText) }
}

@Composable
private fun Home(progress: GameProgress, open: (MenuPage) -> Unit, settings: () -> Unit,
                 modifier: Modifier) {
    var help by rememberSaveable { mutableStateOf(false) }
    if (help) HowToPlay { help = false }
    BoxWithConstraints(modifier.fillMaxSize().arcadeBackground().safeDrawingPadding(),
        contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 640.dp && maxWidth > maxHeight
        val compact = maxHeight < 590.dp
        val hero = @Composable {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(buildAnnotatedString {
                    append("TILT ")
                    withStyle(SpanStyle(color = NeonGreen)) { append("TOGETHER") }
                }, color = NeonText,
                    lineHeight = 48.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                    letterSpacing = (-1.25).sp, modifier = Modifier.padding(horizontal = 5.dp),
                    autoSize = TextAutoSize.StepBased(22.sp, if (wide) 40.sp else 46.sp), maxLines = 1)
                Spacer(Modifier.height(if (compact) 6.dp else 18.dp))
                TitleArt(Modifier.widthIn(max = if (compact) 285.dp else 425.dp))
            }
        }
        val modes = @Composable {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ModeCard("Solo", "One device   /   Both axes", NeonGreen, false) { open(MenuPage.SOLO) }
                ModeCard("Co-op", "Two devices   /   One ball", NeonPurple, true) { open(MenuPage.COOP) }
            }
        }
        Column(Modifier.widthIn(max = if (wide) 980.dp else 470.dp)
            .fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { help = true }) { Text("How to play", color = NeonMutedText) }
                Spacer(Modifier.weight(1f))
                SettingsLink(settings)
            }
            Spacer(Modifier.weight(1f))
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f)) { hero() }
                    Box(Modifier.weight(1f)) { modes() }
                }
            } else {
                hero()
                Spacer(Modifier.height(if (compact) 8.dp else 28.dp))
                modes()
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val cleared = progress.levels.count { it.completed }
                Kicker("SOLO   $cleared / ${GAME_LEVELS.size}")
                Kicker("★  ${progress.levels.sumOf { it.bestStars }} / ${GAME_LEVELS.size * 3}", NeonYellow)
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ModeCard(title: String, subtitle: String, accent: Color, team: Boolean, onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(23.dp), color = NeonSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = .45f)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.background(Brush.horizontalGradient(listOf(accent.copy(alpha = .15f), Color.Transparent)))
            .padding(horizontal = 18.dp, vertical = 19.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            Canvas(Modifier.size(44.dp)) {
                val u = size.width / 44f
                fun arrow(color: Color) {
                    drawLine(color, Offset(0f, center.y), Offset(12f * u, center.y), 2.6f*u, StrokeCap.Round)
                    for (i in listOf(-1, 1)) drawLine(color, Offset(0f, center.y),
                        Offset(5f*u, center.y + 5f*u*i), 2.6f*u, StrokeCap.Round)
                }
                repeat(4) { i -> rotate(i * 90f) { arrow(if (team && i % 2 == 0) NeonGreen else accent) } }
                drawCircle(NeonText, 5.6f * u)
                drawCircle(accent.copy(alpha = .3f), 8f * u, style = Stroke(u))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Black, color = accent)
                Text(subtitle, fontSize = 14.sp, lineHeight = 20.sp, color = NeonText)
            }
            Text("›", fontSize = 32.sp, color = accent, fontWeight = FontWeight.Light)
        }
    }
}

@Composable
private fun SoloMenu(progress: GameProgress, play: (Int) -> Unit) {
    val last = progress.lastPlayedLevelIndex.coerceAtMost(progress.unlockedLevelIndex)
    val suggested = if (progress.levels[last].completed && !progress.levels[progress.unlockedLevelIndex].completed)
        progress.unlockedLevelIndex else last
    val best = progress.levels[suggested]
    Panel(stroke = NeonGreen.copy(alpha = .55f)) {
        CourseBrief(GAME_LEVELS[suggested], "LEVEL ${suggested+1}   /   ${GAME_LEVELS.size}", NeonGreen,
            best.bestScore?.let { "Best   $it pts   ·   ${best.fewestHits} hits" })
        Action(if (best.completed) "Play again" else if (suggested == 0) "Start solo" else "Continue solo",
            { play(suggested) })
    }
    Kicker("LEVELS    /    ${progress.levels.count { it.completed }} CLEARED")
    BoxWithConstraints {
        val columns = if (maxWidth >= 565.dp) 3 else if (maxWidth >= 298.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GAME_LEVELS.indices.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    for (index in row) {
                        val unlocked = index <= progress.unlockedLevelIndex
                        val record = progress.levels[index]
                        val level = GAME_LEVELS[index]
                        Surface(onClick = { play(index) }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp), enabled = unlocked,
                            border = BorderStroke(1.dp, if (unlocked) NeonGreen.copy(alpha = .45f) else NeonStroke),
                            color = if (unlocked) NeonSurfaceBright else NeonSurface.copy(alpha = .68f)) {
                            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Kicker("${(index+1).toString().padStart(2,'0')}   /   ${formatTime(level.timeLimitSeconds)}",
                                    if (unlocked) NeonGreen else NeonMutedText)
                                Text(level.name, fontWeight = FontWeight.Bold,
                                    color = if (unlocked) NeonText else NeonMutedText)
                                Text(when {
                                    !unlocked -> "Clear level $index"
                                    record.completed -> "${"★".repeat(record.bestStars)}${"☆".repeat(3-record.bestStars)}  ·  ${record.bestScore ?: 0} pts"
                                    else -> "Play   ›"
                                }, style = MaterialTheme.typography.labelMedium,
                                    color = if (record.completed) NeonYellow else if (unlocked) NeonGreen else NeonMutedText)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TeamMenu(host: (Int) -> Unit, join: () -> Unit) {
    val context = LocalContext.current
    val records = remember(context) {
        val repository = CoopRecordsRepository(context)
        COOP_LEVELS.indices.associateWith { repository.load(it) }
    }
    val cleared = records.values.filterNotNull()
    val next = records.entries.firstOrNull { it.value == null }?.key ?: 0
    Panel(stroke = NeonPurple.copy(alpha = .55f)) {
        Kicker("LOCAL WI-FI", NeonPurple)
        Text("One ball, one axis each", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Connect both devices to the same Wi-Fi and use the same game version. The host picks the course.",
            color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Action("Host game", { host(next) })
                Text("↔   Left / right", Modifier.padding(top = 6.dp), color = NeonGreen)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Action("Join game", join, accent = NeonPurple)
                Text("↕   Up / down", Modifier.padding(top = 6.dp), color = NeonPurple)
            }
        }
    }
    Kicker("COURSE GUIDE   /   TEAM RECORDS")
    if (cleared.isNotEmpty()) Text(
        "${cleared.size} of ${COOP_LEVELS.size} cleared   ·   ★ ${cleared.sumOf { it.bestStars }} / ${COOP_LEVELS.size * 3}",
        color = NeonYellow, style = MaterialTheme.typography.labelLarge)
    var expanded by rememberSaveable {
        mutableIntStateOf(if (cleared.isEmpty()) COOP_PRACTICE_INDEX else next)
    }
    courseOrder.forEach { i ->
        val course = COOP_COURSES[i]
        val record = records[i]
        Surface(onClick = { expanded = if (expanded == i) -1 else i }, color = NeonSurface,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (expanded == i) NeonPurple else NeonStroke)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (expanded == i) {
                    CourseBrief(course, courseLabel(i), NeonPurple, record?.summary())
                    OutlinedButton(onClick = { host(i) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (i == COOP_PRACTICE_INDEX) "Host practice" else "Host this course")
                    }
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (i in COOP_LEVELS.indices) "${i+1}   " else "✦   ", color = NeonPurple)
                    Text(course.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    if (record != null) Text("${record.bestStars} ★   ", color = NeonYellow)
                    Text("+", color = NeonMutedText, fontSize = 20.sp)
                }
            }
        }
    }
}

internal val courseOrder = listOf(COOP_PRACTICE_INDEX) + COOP_LEVELS.indices + COOP_SPLIT_CLUE_INDEX

internal fun courseLabel(index: Int) = when (index) {
    COOP_PRACTICE_INDEX -> "TRAINING"
    COOP_SPLIT_CLUE_INDEX -> "BONUS"
    else -> "COURSE ${index + 1}   /   ${COOP_LEVELS.size}"
}

internal fun CoopRecord.summary() = "Device bests   $bestStars ★   ·   $bestScore pts   ·   ${formatTime(fastestSeconds)}   ·   $fewestHits hits"

@Composable
private fun HowToPlay(close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("How to play") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Kicker("01   /   FIND NEUTRAL", NeonGreen)
                Text("Hold your device sideways at a comfortable angle. Tap Calibrate and stay still. Return to that angle to stop.")
                Kicker("02   /   STEER", NeonGreen)
                Text("Tilt gently to guide the white ball. In co-op, you each steer one axis. Call out turns and say “stop” before the next move.")
                Kicker("03   /   REACH THE RING", NeonGreen)
                Text("Collect the gold keys and charge any gold pad. Reach the green ring before time runs out. Cyan flags save a respawn point.")
                Text("Avoid moving barriers and red zones. Each hit costs a heart. Three quick wall bumps slow you down.")
                Text("New team? Choose Practice together in the host’s room for an untimed lesson.")
            }
        }, confirmButton = { TextButton(onClick = close) { Text("Got it") } })
}
