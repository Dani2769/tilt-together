package com.danail.tilttogether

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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private val BoardTop = Color(0xFF182640)
private val BoardEdge = Color(0xFF091221)
private val BoardRim = Color(0xFF536482)

@Composable
fun GameBoard(
    level: GameLevel,
    ballPosition: BallPosition,
    obstacles: List<Obstacle> = level.obstacles,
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
                .border(2.dp, Color(0xFF344667), boardShape)
        )
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val ballRadius = size.minDimension * BALL_RADIUS
            val goalRadius = size.minDimension * GOAL_RADIUS
            val goalCenter = Offset(size.width * level.goal.x, size.height * level.goal.y)
            val wallDepth = 7.dp.toPx()

            drawRect(color = BoardRim, style = Stroke(width = 4.dp.toPx()))

            // A dark lip and inner gradient make the goal appear recessed.
            drawCircle(Color.Black.copy(alpha = 0.38f), goalRadius * 1.12f, goalCenter + Offset(0f, 3.dp.toPx()))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF173F39), Color(0xFF209A68), Color(0xFF46D78C)),
                    center = goalCenter - Offset(goalRadius * 0.25f, goalRadius * 0.25f),
                    radius = goalRadius * 1.25f
                ),
                radius = goalRadius,
                center = goalCenter
            )
            drawCircle(
                color = Color(0xFFB7F5D5).copy(alpha = 0.8f),
                radius = goalRadius * 0.62f,
                center = goalCenter,
                style = Stroke(width = 3.dp.toPx())
            )

            obstacles.forEachIndexed { index, obstacle ->
                val topLeft = Offset(size.width * obstacle.left, size.height * obstacle.top)
                val obstacleSize = Size(
                    size.width * (obstacle.right - obstacle.left),
                    size.height * (obstacle.bottom - obstacle.top)
                )
                val moving = index >= level.obstacles.size
                val topColor = if (moving) Color(0xFFFFA94D) else Color(0xFFE76873)
                val sideColor = if (moving) Color(0xFFB85A13) else Color(0xFF8F2E42)

                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.30f),
                    topLeft = topLeft + Offset(3.dp.toPx(), wallDepth + 3.dp.toPx()),
                    size = obstacleSize,
                    cornerRadius = CornerRadius(7.dp.toPx())
                )
                drawRoundRect(
                    color = sideColor,
                    topLeft = topLeft + Offset(0f, wallDepth),
                    size = obstacleSize,
                    cornerRadius = CornerRadius(7.dp.toPx())
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(topColor.copy(alpha = 0.95f), topColor)),
                    topLeft = topLeft,
                    size = obstacleSize,
                    cornerRadius = CornerRadius(7.dp.toPx())
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.24f),
                    start = topLeft + Offset(7.dp.toPx(), 3.dp.toPx()),
                    end = Offset(topLeft.x + obstacleSize.width - 7.dp.toPx(), topLeft.y + 3.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }

            val ballCenter = Offset(size.width * ballPosition.x, size.height * ballPosition.y)
            drawOval(
                color = Color.Black.copy(alpha = 0.38f),
                topLeft = Offset(ballCenter.x - ballRadius, ballCenter.y + ballRadius * 0.35f),
                size = Size(ballRadius * 2f, ballRadius * 0.9f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFF0B8), Color(0xFFFFC857), Color(0xFFC9780B)),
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
        }
    }
}
