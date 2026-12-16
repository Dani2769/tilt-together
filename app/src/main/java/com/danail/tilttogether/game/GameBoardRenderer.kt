package com.danail.tilttogether.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.danail.tilttogether.ui.theme.NeonBackground as Ink
import com.danail.tilttogether.ui.theme.NeonCyan as Cyan
import com.danail.tilttogether.ui.theme.NeonDanger as Danger
import com.danail.tilttogether.ui.theme.NeonGreen as Mint
import com.danail.tilttogether.ui.theme.NeonPurple as Violet
import com.danail.tilttogether.ui.theme.NeonYellow as Gold
import kotlin.math.roundToInt
import kotlin.math.sin

private val Shell = RoundedCornerShape(18.dp)
private val Floor = Brush.linearGradient(listOf(Color(0xFF191836), Color(0xFF0E1027), Color(0xFF131431)))
private val WallFace = Brush.linearGradient(listOf(Color(0xFFAC94FF), Color(0xFF7662E6), Color(0xFF6555CC)))

@Composable
fun GameBoard(
    level: GameLevel,
    ballPosition: BallPosition,
    obstacles: List<Obstacle> = level.obstacles,
    collectedIds: Set<String> = emptySet(),
    goalUnlocked: Boolean = isGoalUnlocked(level, collectedIds),
    activeCheckpointId: String? = null,
    animationSeconds: Float = 0f,
    damageImmune: Boolean = false,
    wallPenaltyActive: Boolean = false,
    switchHold: Float = 0f,
    gateOpen: Boolean = false,
    practiceTarget: BallPosition? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .shadow(6.dp, Shell)
            .background(Color(0xFF211E44), Shell)
            .border(1.dp, Color(0xFF554E8C), Shell)
            .padding(12.dp)
    ) {
        BoardFloor(level)
        Canvas(Modifier.fillMaxSize()) {
            if (size.minDimension <= 0f) return@Canvas
            val pulse = 0.5f + 0.5f * sin(animationSeconds * 3.6f)
            practiceTarget?.let { target ->
                at(target, 0.06f) {
                    drawCircle(Cyan, 1.2f + 0.2f * pulse, Offset.Zero, alpha = 0.16f)
                    drawCircle(Cyan, 1f, Offset.Zero, style = Stroke(0.16f))
                    drawCircle(Color.White, 0.2f, Offset.Zero)
                }
            }
            level.pressureSwitch?.let { plate ->
                drawGate(plate.gate.bounds(size), gateOpen)
                at(plate.position, plate.radius) {
                    drawPlate((switchHold / plate.holdSeconds).coerceIn(0f, 1f), gateOpen)
                }
            }
            for (checkpoint in level.checkpoints) {
                at(checkpoint.position, CHECKPOINT_RADIUS) { drawFlag(checkpoint.id == activeCheckpointId) }
            }
            at(level.goal, GOAL_RADIUS) {
                drawGoal(goalUnlocked && (level.pressureSwitch == null || gateOpen), animationSeconds)
            }
            for (key in level.collectibles) {
                if (key.id !in collectedIds) at(key.position, COLLECTIBLE_RADIUS) { drawKey(pulse) }
            }
            // obstaclesAt() appends current patrol positions to the fixed walls.
            for (i in level.obstacles.size until obstacles.size) drawPatrol(obstacles[i].bounds(size))
            at(ballPosition, BALL_RADIUS) { drawBall(wallPenaltyActive, damageImmune, pulse) }
        }
    }
}

private fun Obstacle.bounds(size: Size) =
    Rect(size.width * left, size.height * top, size.width * right, size.height * bottom)

// Keep the fixed geometry in a separate display list. Only the foreground changes as the ball rolls.
@Composable
private fun BoardFloor(level: GameLevel) {
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
        val unit = size.minDimension
        val edge = (unit * 0.005f).coerceIn(1f, 2.dp.toPx())
        val depth = minOf(unit * 0.014f, 5.dp.toPx())
        val radius = CornerRadius(unit * 0.008f)
        // One silhouette keeps a shared wall junction free of interior outlines or shadows.
        var walls = Path()
        for (obstacle in level.obstacles) {
            val block = Path().apply { addRoundRect(RoundRect(obstacle.bounds(size), radius)) }
            walls = Path.combine(PathOperation.Union, walls, block)
        }
        val dots = PathEffect.dashPathEffect(floatArrayOf(edge, edge * 3.5f))
        onDrawBehind {
            drawRect(Floor)
            val columns = (size.width * 10f / unit).roundToInt()
            val rows = (size.height * 10f / unit).roundToInt()
            for (i in 1 until columns) {
                val x = size.width * i / columns
                drawLine(Color(0x126F74CF), Offset(x, 0f), Offset(x, size.height), edge * 0.7f)
            }
            for (i in 1 until rows) {
                val y = size.height * i / rows
                drawLine(Color(0x126F74CF), Offset(0f, y), Offset(size.width, y), edge * 0.7f)
            }
            drawRect(Color(0xFF7874B4), style = Stroke(2f * edge))
            val corner = minOf(unit * 0.05f, 22.dp.toPx())
            for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
                val start = Offset(x, y)
                drawLine(Cyan, start, start + Offset(if (x == 0f) corner else -corner, 0f), edge * 2f)
                drawLine(Cyan, start, start + Offset(0f, if (y == 0f) corner else -corner), edge * 2f)
            }
            for (hazard in level.hazards) drawHazard(hazard.bounds.bounds(size), edge)
            // A dotted track shows the full sweep, even while a patrol is near its turnaround.
            for (patrol in level.movingObstacles) {
                val middle = patrol.obstacle.bounds(size).center
                val reach = when (patrol.axis) {
                    MovementAxis.HORIZONTAL -> Offset(size.width * patrol.distance, 0f)
                    MovementAxis.VERTICAL -> Offset(0f, size.height * patrol.distance)
                }
                drawLine(Cyan, middle - reach, middle + reach, edge, StrokeCap.Round, dots, alpha = 0.45f)
                drawCircle(Cyan, edge * 1.4f, middle - reach, alpha = 0.6f)
                drawCircle(Cyan, edge * 1.4f, middle + reach, alpha = 0.6f)
            }
            translate(0f, depth * 1.6f) { drawPath(walls, Color(0x66000010)) }
            translate(0f, depth) { drawPath(walls, Color(0xFF483A9C)) }
            drawPath(walls, WallFace)
            drawPath(walls, Color(0xFFD2C8FF), style = Stroke(edge))
        }
    })
}

private fun DrawScope.drawHazard(bounds: Rect, edge: Float) {
    drawRect(Color(0xFF792039), bounds.topLeft, bounds.size)
    clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
        val spacing = size.minDimension * 0.045f
        var x = bounds.left - bounds.height
        while (x < bounds.right) {
            drawLine(Danger, Offset(x, bounds.bottom), Offset(x + bounds.height, bounds.top), spacing * 0.3f)
            x += spacing
        }
    }
    drawRect(Danger, bounds.topLeft, bounds.size, style = Stroke(edge * 1.35f))
}

private fun DrawScope.drawPatrol(bounds: Rect) {
    val r = bounds.size.minDimension * 0.5f
    val curve = CornerRadius(r * 0.5f)
    drawRoundRect(Color(0xFF176985), bounds.topLeft + Offset(0f, r * 0.22f), bounds.size, curve)
    drawRoundRect(Cyan, bounds.topLeft, bounds.size, curve)
    drawRoundRect(Color(0xFFBDFBFF), bounds.topLeft, bounds.size, curve, style = Stroke(r * 0.09f))
    val center = bounds.center
    drawLine(Ink, center - Offset(0f, r * 0.54f), center + Offset(0f, r * 0.05f),
        r * 0.3f, StrokeCap.Round)
    drawCircle(Ink, r * 0.16f, center + Offset(0f, r * 0.52f))
}

private fun DrawScope.drawGate(bounds: Rect, open: Boolean) {
    val vertical = bounds.height > bounds.width
    val half = if (vertical) Offset(0f, bounds.height / 2f) else Offset(bounds.width / 2f, 0f)
    val thickness = bounds.size.minDimension
    if (open) {
        // Leave an unmistakable gap instead of a translucent wall across a safe passage.
        drawLine(Mint, bounds.center - half, bounds.center - half * 0.91f, thickness)
        drawLine(Mint, bounds.center + half, bounds.center + half * 0.91f, thickness)
    } else {
        drawRect(Color(0xFF875320), bounds.topLeft, bounds.size)
        drawRect(Gold, bounds.topLeft, bounds.size, style = Stroke(thickness * 0.12f))
        drawLine(Gold, bounds.center - half, bounds.center + half, thickness * 0.36f)
    }
}

// Glyphs use local coordinates, with the physical interaction radius always equal to one.
private inline fun DrawScope.at(position: BallPosition, radius: Float, block: DrawScope.() -> Unit) {
    val r = size.minDimension * radius
    withTransform({
        translate(size.width * position.x, size.height * position.y)
        scale(r, r, Offset.Zero)
    }, block)
}

private fun DrawScope.drawPlate(charge: Float, open: Boolean) {
    val rim = if (open) Mint else Gold
    drawCircle(rim, 1.18f, Offset.Zero, alpha = 0.13f)
    drawCircle(Ink, 1f, Offset.Zero)
    drawCircle(rim, 1f, Offset.Zero, alpha = if (open) 0.12f else 0.28f)
    drawCircle(rim, 1f, Offset.Zero, style = Stroke(0.08f))
    if (open) {
        drawLine(Mint, Offset(-0.42f, 0f), Offset(-0.1f, 0.32f), 0.14f, StrokeCap.Round)
        drawLine(Mint, Offset(-0.1f, 0.32f), Offset(0.45f, -0.27f), 0.14f, StrokeCap.Round)
    } else {
        drawCircle(Ink, 0.78f, Offset.Zero, style = Stroke(0.29f))
        drawCircle(Gold, 0.22f, Offset.Zero)
        drawArc(Gold, -90f, 360f * charge, false, Offset(-0.78f, -0.78f), Size(1.56f, 1.56f),
            style = Stroke(0.25f))
    }
}

private val Pennant = Path().apply {
    moveTo(-0.32f, -0.5f)
    lineTo(0.6f, -0.2f)
    lineTo(-0.32f, 0.13f)
    close()
}

private fun DrawScope.drawFlag(active: Boolean) {
    val flag = if (active) Ink else Cyan
    if (active) drawCircle(Cyan, 1.3f, Offset.Zero, alpha = 0.2f)
    drawCircle(if (active) Cyan else Color(0xFF143450), 1f, Offset.Zero)
    drawCircle(if (active) Color.White else Cyan, 1f, Offset.Zero, style = Stroke(0.11f))
    drawLine(flag, Offset(-0.32f, -0.48f), Offset(-0.32f, 0.52f), 0.15f, StrokeCap.Round)
    drawPath(Pennant, flag)
}

private fun DrawScope.drawGoal(open: Boolean, seconds: Float) {
    drawCircle(Ink, 1.02f, Offset.Zero)
    if (open) {
        drawCircle(Mint, 1.2f, Offset.Zero, alpha = 0.14f)
        drawCircle(Mint, 0.96f, Offset.Zero, style = Stroke(0.12f))
        drawCircle(Mint, (GOAL_RADIUS - BALL_RADIUS) / GOAL_RADIUS, Offset.Zero, alpha = 0.6f,
            style = Stroke(0.06f))
        repeat(3) { i ->
            drawArc(Mint, i * 120f + seconds * 42f, 58f, false, Offset(-1.16f, -1.16f),
                Size(2.32f, 2.32f), style = Stroke(0.08f, cap = StrokeCap.Round))
        }
    } else {
        drawCircle(Mint, 0.96f, Offset.Zero, alpha = 0.5f, style = Stroke(0.11f))
        drawArc(Gold, 180f, 180f, false, Offset(-0.26f, -0.55f), Size(0.52f, 0.92f),
            style = Stroke(0.14f))
        drawRoundRect(Gold, Offset(-0.43f, -0.12f), Size(0.86f, 0.61f), CornerRadius(0.1f))
        drawCircle(Ink, 0.1f, Offset(0f, 0.18f))
    }
}

private fun DrawScope.drawKey(pulse: Float) {
    drawCircle(Gold, 1.32f + 0.18f * pulse, Offset.Zero, alpha = 0.12f + pulse * 0.06f)
    drawCircle(Ink, 1.1f, Offset.Zero)
    drawCircle(Gold, 1.1f, Offset.Zero, alpha = 0.32f, style = Stroke(0.09f))
    drawCircle(Gold, 0.37f, Offset(-0.33f, -0.33f), style = Stroke(0.27f))
    drawLine(Gold, Offset.Zero, Offset(0.59f, 0.59f), 0.27f, StrokeCap.Round)
    drawLine(Gold, Offset(0.24f, 0.24f), Offset(0.44f, 0.04f), 0.21f, StrokeCap.Round)
    drawLine(Gold, Offset(0.59f, 0.59f), Offset(0.8f, 0.38f), 0.24f, StrokeCap.Round)
}

private val Pearl = Brush.radialGradient(
    listOf(Color.White, Color(0xFFE9F8FF), Color(0xFF7892F9)),
    center = Offset(-0.32f, -0.39f), radius = 1.43f
)
private val SlowedPearl = Brush.radialGradient(
    listOf(Color(0xFFF3DCFF), Color(0xFFBE7CFF), Color(0xFF6D31D7)),
    center = Offset(-0.32f, -0.39f), radius = 1.43f
)

private fun DrawScope.drawBall(slowed: Boolean, immune: Boolean, pulse: Float) {
    drawOval(Color(0x99000014), Offset(-1f, 0.17f), Size(2f, 1.15f))
    drawCircle(if (slowed) Violet else Color.White, 1.37f, Offset.Zero, alpha = 0.13f)
    drawCircle(Ink, 1.14f, Offset.Zero)
    drawCircle(if (slowed) SlowedPearl else Pearl, 1f, Offset.Zero)
    drawCircle(Color.White, 0.97f, Offset.Zero, alpha = 0.75f, style = Stroke(0.09f))
    drawCircle(Color.White, 0.23f, Offset(-0.3f, -0.42f))
    if (slowed) drawCircle(Violet, 1.32f, Offset.Zero, style = Stroke(0.14f))
    if (immune) drawCircle(Danger, 1.52f + 0.17f * pulse, Offset.Zero, style = Stroke(0.18f))
}
