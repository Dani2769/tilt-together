package com.danail.tilttogether.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private val BoardTop = Color(0xFF0B0920)
private val BoardEdge = Color(0xFF03020A)
private val BoardRim = Color(0xFF28F0FF)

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
    val boardShape = RoundedCornerShape(22.dp)
    Box(modifier = modifier.shadow(10.dp, boardShape)) {
        Box(
            Modifier
                .fillMaxSize()
                .offset(y = 8.dp)
                .background(BoardEdge, boardShape)
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(BoardTop, boardShape)
                .border(2.dp, Color(0xFF8B5CFF), boardShape)
        )
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val ballRadius = size.minDimension * BALL_RADIUS
            val goalRadius = size.minDimension * GOAL_RADIUS
            val goalCenter = Offset(size.width * level.goal.x, size.height * level.goal.y)
            val wallDepth = 7.dp.toPx()

            drawRect(color = BoardRim, style = Stroke(width = 4.dp.toPx()))
            practiceTarget?.let { target ->
                val center = Offset(target.x * size.width, target.y * size.height)
                val radius = size.minDimension * 0.06f
                drawCircle(Color.Cyan.copy(alpha = 0.2f), radius, center)
                drawCircle(Color.Cyan, radius, center, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, 3.dp.toPx(), center)
            }

            level.pressureSwitch?.let { plate ->
                val center = Offset(size.width * plate.position.x, size.height * plate.position.y)
                val radius = size.minDimension * plate.radius
                val color = if (gateOpen) Color(0xFF6AFFAB) else Color(0xFFFFD65A)
                drawCircle(color.copy(alpha = 0.15f), radius + 5.dp.toPx(), center)
                drawCircle(color.copy(alpha = 0.3f), radius, center)
                drawCircle(color, radius, center, style = Stroke(2.dp.toPx()))
                drawArc(color, -90f, 360f * (switchHold / plate.holdSeconds).coerceIn(0f, 1f), false,
                    Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
                    style = Stroke(6.dp.toPx()))
                // A matching gold gate becomes a faint green outline once permanently open.
                val gate = plate.gate
                val topLeft = Offset(size.width * gate.left, size.height * gate.top)
                val gateSize = Size(size.width * (gate.right - gate.left), size.height * (gate.bottom - gate.top))
                if (!gateOpen) drawRect(color.copy(alpha = 0.85f), topLeft, gateSize)
                drawRect(color.copy(alpha = if (gateOpen) 0.25f else 1f), topLeft, gateSize, style = Stroke(2.dp.toPx()))
            }

            val hazardPulse = 0.48f + 0.22f * sin(animationSeconds * 5f)
            level.hazards.forEach { hazard ->
                val topLeft = Offset(size.width * hazard.bounds.left, size.height * hazard.bounds.top)
                val hazardSize = Size(
                    size.width * (hazard.bounds.right - hazard.bounds.left),
                    size.height * (hazard.bounds.bottom - hazard.bounds.top)
                )
                drawRoundRect(
                    color = Color(0xFFFF1744).copy(alpha = hazardPulse),
                    topLeft = topLeft,
                    size = hazardSize,
                    cornerRadius = CornerRadius(5.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFFFF6B8A),
                    topLeft = topLeft,
                    size = hazardSize,
                    cornerRadius = CornerRadius(5.dp.toPx()),
                    style = Stroke(2.dp.toPx())
                )
                val stripeSpacing = 14.dp.toPx()
                var stripeX = topLeft.x + stripeSpacing
                while (stripeX < topLeft.x + hazardSize.width) {
                    drawLine(
                        Color(0xFFFFB3C1).copy(alpha = 0.35f),
                        Offset(stripeX, topLeft.y),
                        Offset(stripeX, topLeft.y + hazardSize.height),
                        2.dp.toPx()
                    )
                    stripeX += stripeSpacing
                }
            }

            level.checkpoints.forEach { checkpoint ->
                val center = Offset(size.width * checkpoint.position.x, size.height * checkpoint.position.y)
                val radius = size.minDimension * CHECKPOINT_RADIUS
                val active = checkpoint.id == activeCheckpointId
                drawCircle(Color(0x3328F0FF), radius * if (active) 1.45f else 1.15f, center)
                drawCircle(
                    color = if (active) Color(0xFF28F0FF) else Color(0xFF315A70),
                    radius = radius,
                    center = center,
                    style = Stroke(if (active) 4.dp.toPx() else 2.dp.toPx())
                )
                drawCircle(
                    color = if (active) Color(0xFFB9FAFF) else Color(0xFF183747),
                    radius = radius * 0.38f,
                    center = center
                )
            }

            // A dark lip and inner gradient make the goal appear recessed.
            val goalOuterColor = if (goalUnlocked) Color(0xFF43FF9C) else Color(0xFFFF3CAC)
            val goalInnerColor = if (goalUnlocked) Color(0xFF0B8F55) else Color(0xFF651044)
            drawCircle(Color.Black.copy(alpha = 0.38f), goalRadius * 1.12f, goalCenter + Offset(0f, 3.dp.toPx()))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF09051B), goalInnerColor, goalOuterColor),
                    center = goalCenter - Offset(goalRadius * 0.25f, goalRadius * 0.25f),
                    radius = goalRadius * 1.25f
                ),
                radius = goalRadius,
                center = goalCenter
            )
            drawCircle(
                color = if (goalUnlocked) Color(0xFFB5FFD7) else Color(0xFFFFA6D8),
                radius = goalRadius * 0.62f,
                center = goalCenter,
                style = Stroke(width = 3.dp.toPx())
            )
            if (!goalUnlocked) {
                val lockSize = goalRadius * 0.34f
                drawLine(
                    Color(0xFFFFA6D8),
                    goalCenter - Offset(lockSize, lockSize),
                    goalCenter + Offset(lockSize, lockSize),
                    4.dp.toPx()
                )
                drawLine(
                    Color(0xFFFFA6D8),
                    goalCenter + Offset(lockSize, -lockSize),
                    goalCenter + Offset(-lockSize, lockSize),
                    4.dp.toPx()
                )
            }

            level.collectibles.filterNot { it.id in collectedIds }.forEach { collectible ->
                val center = Offset(size.width * collectible.position.x, size.height * collectible.position.y)
                val radius = size.minDimension * COLLECTIBLE_RADIUS
                drawCircle(Color(0x55FFE45E), radius * 1.55f, center)
                val diamond = Path().apply {
                    moveTo(center.x, center.y - radius)
                    lineTo(center.x + radius * 0.72f, center.y)
                    lineTo(center.x, center.y + radius)
                    lineTo(center.x - radius * 0.72f, center.y)
                    close()
                }
                drawPath(diamond, Color(0xFFFFE45E))
                drawPath(diamond, Color.White.copy(alpha = 0.7f), style = Stroke(2.dp.toPx()))
            }

            data class RenderedObstacle(
                val topLeft: Offset,
                val obstacleSize: Size,
                val moving: Boolean,
                val topColor: Color,
                val sideColor: Color,
                val cornerRadius: CornerRadius
            )

            val renderedObstacles = obstacles.mapIndexed { index, obstacle ->
                val topLeft = Offset(size.width * obstacle.left, size.height * obstacle.top)
                val obstacleSize = Size(
                    size.width * (obstacle.right - obstacle.left),
                    size.height * (obstacle.bottom - obstacle.top)
                )
                val moving = index >= level.obstacles.size
                val topColor = if (moving) Color(0xFF28F0FF) else Color(0xFFFF3CAC)
                val sideColor = if (moving) Color(0xFF087B98) else Color(0xFF8C145E)
                RenderedObstacle(
                    topLeft, obstacleSize, moving, topColor, sideColor,
                    CornerRadius(if (moving) 7.dp.toPx() else 1.5.dp.toPx())
                )
            }

            // Draw each depth layer for every wall before drawing the next layer.
            // Connected rectangles therefore share one silhouette instead of
            // casting shadows and rounded end caps on top of each other.
            renderedObstacles.forEach { obstacle ->
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.30f),
                    topLeft = obstacle.topLeft + Offset(3.dp.toPx(), wallDepth + 3.dp.toPx()),
                    size = obstacle.obstacleSize,
                    cornerRadius = obstacle.cornerRadius
                )
            }
            renderedObstacles.forEach { obstacle ->
                drawRoundRect(
                    color = obstacle.sideColor,
                    topLeft = obstacle.topLeft + Offset(0f, wallDepth),
                    size = obstacle.obstacleSize,
                    cornerRadius = obstacle.cornerRadius
                )
            }
            renderedObstacles.forEach { obstacle ->
                if (obstacle.moving) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(obstacle.topColor.copy(alpha = 0.88f), obstacle.topColor)
                        ),
                        topLeft = obstacle.topLeft,
                        size = obstacle.obstacleSize,
                        cornerRadius = obstacle.cornerRadius
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.32f),
                        start = obstacle.topLeft + Offset(7.dp.toPx(), 3.dp.toPx()),
                        end = Offset(
                            obstacle.topLeft.x + obstacle.obstacleSize.width - 7.dp.toPx(),
                            obstacle.topLeft.y + 3.dp.toPx()
                        ),
                        strokeWidth = 2.dp.toPx()
                    )
                } else {
                    drawRoundRect(
                        color = obstacle.topColor,
                        topLeft = obstacle.topLeft,
                        size = obstacle.obstacleSize,
                        cornerRadius = obstacle.cornerRadius
                    )
                }
            }

            val ballCenter = Offset(size.width * ballPosition.x, size.height * ballPosition.y)
            drawOval(
                color = Color.Black.copy(alpha = 0.38f),
                topLeft = Offset(ballCenter.x - ballRadius, ballCenter.y + ballRadius * 0.35f),
                size = Size(ballRadius * 2f, ballRadius * 0.9f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (wallPenaltyActive) {
                        listOf(Color(0xFFE8E2FF), Color(0xFF8B5CFF), Color(0xFF28F0FF))
                    } else {
                        listOf(Color(0xFFFFFFC2), Color(0xFFFFE45E), Color(0xFFFF8A00))
                    },
                    center = ballCenter - Offset(ballRadius * 0.35f, ballRadius * 0.42f),
                    radius = ballRadius * 1.45f
                ),
                radius = ballRadius,
                center = ballCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.75f),
                radius = ballRadius * 0.2f,
                center = ballCenter - Offset(ballRadius * 0.32f, ballRadius * 0.35f)
            )
            if (damageImmune) {
                drawCircle(
                    color = Color(0xFFFF5370).copy(alpha = 0.8f),
                    radius = ballRadius * 1.35f,
                    center = ballCenter,
                    style = Stroke(3.dp.toPx())
                )
            }
            if (wallPenaltyActive) {
                drawCircle(
                    color = Color(0xFF28F0FF).copy(alpha = 0.9f),
                    radius = ballRadius * 1.35f,
                    center = ballCenter,
                    style = Stroke(3.dp.toPx())
                )
            }
        }
    }
}
