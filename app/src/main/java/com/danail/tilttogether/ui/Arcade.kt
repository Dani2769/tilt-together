package com.danail.tilttogether.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.formatTime
import com.danail.tilttogether.ui.theme.*

@Composable
internal fun compactGameHud(): Boolean {
    val width = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    return width < 550 * density.density * density.fontScale
}

internal fun recordMessage(score: Int, previous: Int, team: Boolean): String {
    val best = if (team) "team best" else "personal best"
    return when {
        previous < 0 -> if (team) "First team record on this device!" else "First clear!"
        score > previous -> "New $best!   +${score - previous} pts"
        score == previous -> "Matched your $best!"
        team -> "Team best on this device   $previous pts"
        else -> "Personal best   $previous pts"
    }
}

/** Keep the buttons in place as the earned stars light up. */
@Composable
internal fun RoundAward(stars: Int, score: Int, previousBestScore: Int, team: Boolean) {
    Row(modifier = Modifier.clearAndSetSemantics { contentDescription = "$stars of 3 stars, $score points" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val earned = i < stars
            val reveal = remember(stars, score) { Animatable(0f) }
            if (earned) LaunchedEffect(reveal) {
                reveal.animateTo(1f, tween(durationMillis = 280, delayMillis = i * 140))
            }
            Text(if (earned) "★" else "☆", modifier = Modifier.graphicsLayer {
                if (earned) {
                    alpha = reveal.value
                    scaleX = .55f + .45f * reveal.value
                    scaleY = scaleX
                    rotationZ = -24f * (1f - reveal.value)
                }
            }, fontSize = 27.sp, lineHeight = 32.sp, color = if (earned) NeonYellow else NeonMutedText)
        }
        Text("$score pts", modifier = Modifier.padding(start = 10.dp), color = NeonYellow,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
    Text(recordMessage(score, previousBestScore, team),
        color = if (score >= previousBestScore) NeonGreen else NeonMutedText,
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
}

internal fun Modifier.arcadeBackground() = background(NeonBackground).drawBehind {
    drawRect(Brush.radialGradient(listOf(Color(0xFF25204F), Color.Transparent),
        center = Offset(size.width * .86f, 0f), radius = size.maxDimension * .75f))
    drawRect(Brush.radialGradient(listOf(Color(0x80114050), Color.Transparent),
        center = Offset(0f, size.height * .69f), radius = size.maxDimension * .63f))
}

@Composable
internal fun ArcadePage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier.fillMaxSize().arcadeBackground().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("‹  Back", color = NeonMutedText, fontSize = 16.sp)
                }
                Text(title, Modifier.weight(1f).padding(start = 10.dp), fontSize = 23.sp,
                    lineHeight = 26.sp, fontWeight = FontWeight.Black, color = NeonText)
                trailing()
            }
            content()
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
internal fun Kicker(label: String, color: Color = NeonMutedText) {
    Text(label, color = color, fontSize = 11.sp, lineHeight = 16.sp,
        letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    color: Color = NeonSurface,
    stroke: Color = NeonStroke,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = color, border = BorderStroke(1.dp, stroke)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Action(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    accent: Color = NeonGreen, enabled: Boolean = true
) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled,
        shape = RoundedCornerShape(15.dp), contentPadding = PaddingValues(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = NeonBackground)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun CourseBrief(level: GameLevel, label: String, accent: Color, record: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Kicker(label, accent)
            Text(level.name, fontWeight = FontWeight.Black, fontSize = 22.sp, lineHeight = 25.sp)
            Text(if (level.timeLimitSeconds > 0)
                "${level.difficulty.name.lowercase().replaceFirstChar { it.uppercase() }}   ·   ${formatTime(level.timeLimitSeconds)}"
                else "Untimed", color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
        }
        MazeThumbnail(level, Modifier.weight(.78f, fill = false))
    }
    Text(level.description, color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
    if (record != null) Text(record, color = NeonYellow, style = MaterialTheme.typography.labelLarge)
}

/** A compact map from the actual collision geometry. No hidden co-op clues are drawn. */
@Composable
private fun MazeThumbnail(level: GameLevel, modifier: Modifier) {
    Canvas(modifier.widthIn(max = 176.dp).aspectRatio(2f)
        .background(NeonBackground, RoundedCornerShape(10.dp)).padding(5.dp)) {
        fun point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun rect(o: com.danail.tilttogether.game.Obstacle, c: Color) {
            drawRect(c, point(o.left, o.top),
                androidx.compose.ui.geometry.Size(size.width * (o.right - o.left), size.height * (o.bottom - o.top)))
        }
        val r = size.height * .056f
        level.hazards.forEach { rect(it.bounds, NeonDanger) }
        level.obstacles.forEach { rect(it, NeonPurple) }
        level.movingObstacles.forEach { rect(it.obstacle, NeonCyan) }
        level.pressureSwitch?.let { rect(it.gate, NeonYellow)
            drawCircle(NeonYellow, r, point(it.position.x, it.position.y), style = Stroke(r / 2)) }
        level.collectibles.forEach { drawCircle(NeonYellow, r * .8f, point(it.position.x, it.position.y)) }
        drawCircle(NeonText, r, point(level.start.x, level.start.y))
        drawCircle(NeonGreen, r * 1.4f, point(level.goal.x, level.goal.y), style = Stroke(r * .68f))
    }
}
