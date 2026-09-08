package com.danail.tilttogether

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.ui.theme.TiltTogetherTheme
import kotlin.math.sqrt

private const val MOVE_STEP = 0.05f
private const val BALL_RADIUS = 0.035f
private const val GOAL_X = 0.82f
private const val GOAL_Y = 0.82f
private const val GOAL_RADIUS = 0.08f

data class BallPosition(val x: Float, val y: Float)

fun moveBall(position: BallPosition, dx: Float, dy: Float): BallPosition = BallPosition(
    x = (position.x + dx).coerceIn(BALL_RADIUS, 1f - BALL_RADIUS),
    y = (position.y + dy).coerceIn(BALL_RADIUS, 1f - BALL_RADIUS)
)

fun isInsideGoal(position: BallPosition): Boolean {
    val dx = position.x - GOAL_X
    val dy = position.y - GOAL_Y
    return sqrt(dx * dx + dy * dy) <= GOAL_RADIUS - BALL_RADIUS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TiltTogetherTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    GameScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun GameScreen(modifier: Modifier = Modifier) {
    var ballPosition by remember { mutableStateOf(BallPosition(0.18f, 0.18f)) }
    val won = isInsideGoal(ballPosition)

    fun move(dx: Float, dy: Float) {
        if (!won) ballPosition = moveBall(ballPosition, dx, dy)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF4F6FA))
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "TiltTogether",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF172033)
        )
        Text(
            text = if (won) "Goal reached!" else "Guide the ball into the green goal",
            style = MaterialTheme.typography.bodyLarge,
            color = if (won) Color(0xFF087A4B) else Color(0xFF596377)
        )

        Spacer(Modifier.height(24.dp))

        GameBoard(
            ballPosition = ballPosition,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )

        Spacer(Modifier.height(24.dp))

        if (won) {
            Button(onClick = { ballPosition = BallPosition(0.18f, 0.18f) }) {
                Text("Play again")
            }
        } else {
            DirectionControls(onMove = ::move)
        }
    }
}

@Composable
private fun GameBoard(ballPosition: BallPosition, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(Color(0xFF182235), RoundedCornerShape(20.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            val ballRadiusPx = size.minDimension * BALL_RADIUS
            val goalRadiusPx = size.minDimension * GOAL_RADIUS
            val goalCenter = Offset(size.width * GOAL_X, size.height * GOAL_Y)

            drawRect(
                color = Color(0xFF43506A),
                style = Stroke(width = 4.dp.toPx())
            )
            drawCircle(
                color = Color(0xFF46D78C),
                radius = goalRadiusPx,
                center = goalCenter
            )
            drawCircle(
                color = Color(0xFFB7F5D5),
                radius = goalRadiusPx * 0.62f,
                center = goalCenter,
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = Color(0xFFFFC857),
                radius = ballRadiusPx,
                center = Offset(
                    x = size.width * ballPosition.x,
                    y = size.height * ballPosition.y
                )
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = ballRadiusPx * 0.25f,
                center = Offset(
                    x = size.width * ballPosition.x - ballRadiusPx * 0.3f,
                    y = size.height * ballPosition.y - ballRadiusPx * 0.3f
                )
            )
        }
    }
}

@Composable
private fun DirectionControls(onMove: (Float, Float) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DirectionButton(label = "Up", onClick = { onMove(0f, -MOVE_STEP) })
        Row(
            horizontalArrangement = Arrangement.spacedBy(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DirectionButton(label = "Left", onClick = { onMove(-MOVE_STEP, 0f) })
            DirectionButton(label = "Right", onClick = { onMove(MOVE_STEP, 0f) })
        }
        DirectionButton(label = "Down", onClick = { onMove(0f, MOVE_STEP) })
    }
}

@Composable
private fun DirectionButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 92.dp, height = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF536DFE)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun GameScreenPreview() {
    TiltTogetherTheme {
        GameScreen()
    }
}
