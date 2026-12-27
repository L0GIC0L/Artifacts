package io.github.l0gic0l.artifacts.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.motion.decorativeMotion

/** What stands where a list would be: that it is still coming ([busy]), or why there is nothing in it. */
@Composable
internal fun EmptyNote(icon: ImageVector, title: String, text: String?, modifier: Modifier = Modifier, busy: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        ShapeBadge(icon, Badge.PUFFY, scheme.secondaryContainer, scheme.onSecondaryContainer, Modifier.padding(bottom = 8.dp), size = 88.dp, active = busy)
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (text != null) {
            Text(text, Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (busy) WavyProgress(null, Modifier.widthIn(max = 160.dp).padding(top = 8.dp))
    }
}

/** How far something is, from 0 to 1, or only that it goes on without a [fraction]. The wave lies flat with Reduce motion on. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WavyProgress(fraction: Float?, modifier: Modifier = Modifier) {
    val moving = decorativeMotion()
    if (fraction == null) {
        LinearWavyProgressIndicator(modifier.fillMaxWidth(), amplitude = if (moving) 1f else 0f)
    } else {
        LinearWavyProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth(),
            amplitude = if (moving) WavyProgressIndicatorDefaults.indicatorAmplitude else { _ -> 0f },
        )
    }
}
