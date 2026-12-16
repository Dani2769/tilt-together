package com.danail.tilttogether.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.danail.tilttogether.ui.theme.*

/** An orthographic illustration, drawn in board coordinates so it scales up to tablets. */
@Composable
internal fun TitleArt(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().aspectRatio(2.08f)) {
        scale(size.width / 360f, Offset.Zero) {
            fun p(x: Float, y: Float, h: Float = 0f) =
                Offset(132f + 21f * x - 21f * y, 11f + 8.5f * x + 8.5f * y - h)
            fun face(color: Color, p1: Offset, p2: Offset, p3: Offset, p4: Offset) {
                drawPath(Path().apply {
                    listOf(p1, p2, p3, p4).forEachIndexed { i, v -> if (i == 0) moveTo(v.x, v.y) else lineTo(v.x, v.y) }
                    close()
                }, color)
            }
            fun block(x: Float, y: Float, w: Float, d: Float, h: Float, base: Float,
                      top: Color, left: Color, right: Color) {
                val a = p(x, y, h)
                val b = p(x + w, y, h)
                val c = p(x + w, y + d, h)
                val e = p(x, y + d, h)
                val f = p(x + w, y + d, base)
                face(left, e, c, f, p(x, y + d, base))
                face(right, b, c, f, p(x + w, y, base))
                face(top, a, b, c, e)
            }
            fun glow(at: Offset, r: Float, c: Color) {
                drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), at, r), r, at)
            }
            glow(Offset(181f, 85f), 140f, Color(0x883E469E))
            for (i in 1..33) {
                val x = ((i * 197) % 352).toFloat()
                val y = ((i * 89) % 148).toFloat() + 8f
                drawCircle(if (i % 3 == 0) NeonCyan else NeonPurple.copy(alpha = .55f),
                    if (i % 5 == 0) 1.45f else .75f, Offset(x, y))
            }
            block(0f, 0f, 9.5f, 5f, -9f, -13f, NeonPurple, Color(0xFF5D48AE), Color(0xFF332B7C))
            block(0f, 0f, 9.5f, 5f, -6f, -9f, NeonPurple, NeonCyan, NeonGreen)
            block(0f, 0f, 9.5f, 5f, 0f, -6f, Color(0xFF171840), Color(0xFF403776), Color(0xFF28235E))
            for (i in 1..9) drawLine(Color(0xFF333365), p(i.toFloat(), 0f), p(i.toFloat(), 5f), .65f)
            for (i in 1..4) drawLine(Color(0xFF333365), p(0f, i.toFloat()), p(9.5f, i.toFloat()), .65f)
            fun wall(x: Float, y: Float, w: Float, d: Float, h: Float = 9f) {
                block(x, y, w, d, h, 0f, Color(0xFFC0ABFF), Color(0xFF6252CD), Color(0xFF4338A2))
                drawLine(Color(0xFFE1DAFF), p(x, y + d, h), p(x + w, y + d, h), .85f)
            }
            wall(0f, 0f, 9.5f, .22f)
            wall(0f, .22f, .22f, 4.78f)
            wall(2.5f, .2f, .24f, 1.6f)
            wall(1.2f, 1.6f, 1.4f, .2f)
            wall(5.8f, .2f, .26f, 1.7f)
            val target = p(8.2f, 1.22f)
            glow(target, 28f, NeonGreen.copy(alpha = .54f))
            drawOval(NeonGreen, target - Offset(16f, 6.6f), Size(32f, 13.2f), style = Stroke(2.6f))
            drawOval(NeonGreen, target - Offset(8f, 3.2f), Size(16f, 6.4f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, NeonGreen.copy(alpha = .26f)),
                target.y - 30f, target.y), target - Offset(14f, 30f), Size(28f, 30f))
            for (i in 1..4) drawCircle(NeonGreen, 1f, target + Offset(i * 7f - 17f, -(i * 7 % 17) - 9f))
            wall(9.28f, .22f, .22f, 4.78f)
            val route = listOf(p(2.25f, 3.7f), p(4.25f, 3.7f), p(4.25f, 1.3f), p(5.12f, 1.3f),
                p(5.12f, 2.72f), p(8.2f, 2.72f), target)
            route.zipWithNext().forEach { (a, b) ->
                drawLine(NeonGreen, a, b, 1.6f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(3f, 5f)))
            }
            wall(.2f, 2.66f, 3.1f, .26f)
            wall(6.6f, 3.26f, .25f, 1.52f)
            wall(5.24f, 3.26f, 1.4f, .25f)
            val ball = route.first() - Offset(0f, 12f)
            glow(ball, 36f, NeonCyan.copy(alpha = .75f))
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFCFFBFF), NeonCyan,
                Color(0xFF2E7FB8)), ball - Offset(6f, 7f), 24f), 15f, ball)
            drawCircle(Color.White, 3.4f, ball - Offset(5f, 6f))
            wall(0f, 4.78f, 9.5f, .22f, 4f)
        }
    }
}
