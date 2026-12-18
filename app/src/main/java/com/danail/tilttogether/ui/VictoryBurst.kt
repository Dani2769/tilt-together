package com.danail.tilttogether.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.danail.tilttogether.ui.theme.NeonGreen
import com.danail.tilttogether.ui.theme.NeonPurple
import com.danail.tilttogether.ui.theme.NeonYellow
import kotlin.random.Random

private class Spark(random: Random, val color: Color) {
    val delay = random.nextFloat() * .18f
    val reach = .14f + random.nextFloat() * .82f
    val lift = 1.25f + random.nextFloat() * .78f
    val radius = .42f + random.nextFloat() * .58f
}

/** Two short arcs of light, confined to the margins of the results screen. */
@Composable
internal fun VictoryBurst(modifier: Modifier = Modifier) {
    val sparks = remember {
        val random = Random(42)
        val palette = listOf(NeonYellow, NeonGreen, NeonPurple)
        List(36) { Spark(random, palette[it % palette.size]) }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Compose applies the system animation scale, including zero.
        progress.animateTo(1f, tween(1250, easing = LinearEasing))
    }
    Canvas(modifier.fillMaxSize()) {
        val time = progress.value
        if (time <= 0f || time >= 1f) return@Canvas
        val margin = minOf(size.width * .2f, ((size.width - 520.dp.toPx()) / 2f).coerceAtLeast(14.dp.toPx()))
        val unit = (size.minDimension * .009f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())
        val count = if (margin < 36.dp.toPx()) 12 else sparks.size
        repeat(count) { i ->
            val spark = sparks[i]
            val t = (time - spark.delay) / .82f
            if (t <= 0f) return@repeat
            val distance = margin * spark.reach * (2f * t - t * t)
            val x = if (i % 2 == 0) distance else size.width - distance
            val y = size.height * (.84f - spark.lift * t + 1.35f * t * t)
            val center = Offset(x, y)
            val fade = minOf(t * 8f, 1f, (1f - t) * 2.6f)
            val r = unit * spark.radius
            drawCircle(spark.color, r * 2.7f, center, alpha = .16f * fade)
            drawCircle(spark.color, r, center, alpha = fade)
            if (i % 3 == 0) {
                val dx = Offset(r * 1.9f, 0f)
                val dy = Offset(0f, r * 2.6f)
                drawLine(spark.color, center - dx, center + dx, r * .55f, StrokeCap.Round, alpha = fade)
                drawLine(spark.color, center - dy, center + dy, r * .55f, StrokeCap.Round, alpha = fade)
                drawCircle(Color.White, r * .55f, center, alpha = fade)
            }
        }
    }
}
