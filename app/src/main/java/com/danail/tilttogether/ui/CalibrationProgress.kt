package com.danail.tilttogether.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.danail.tilttogether.input.TiltCalibration
import com.danail.tilttogether.ui.theme.NeonGreen
import com.danail.tilttogether.ui.theme.NeonMutedText
import com.danail.tilttogether.ui.theme.NeonStroke
import kotlinx.coroutines.delay

@Composable
internal fun CalibrationProgress(calibration: TiltCalibration, modifier: Modifier = Modifier) {
    val attempt = calibration.attempt ?: return
    val progress = remember(attempt) { mutableFloatStateOf(0f) }
    // The bar measures the current sampling window, independent of sensor frequency.
    LaunchedEffect(attempt) {
        while (true) {
            val fraction = attempt.fractionAt(System.nanoTime())
            progress.floatValue = fraction
            if (fraction >= 1f) break
            delay(33)
        }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LinearProgressIndicator(progress = { progress.floatValue },
            modifier = Modifier.weight(1f).height(4.dp), color = NeonGreen, trackColor = NeonStroke)
        Text("Try ${attempt.number} / ${TiltCalibration.MAX_ATTEMPTS}",
            color = NeonMutedText, style = MaterialTheme.typography.labelMedium)
    }
}
