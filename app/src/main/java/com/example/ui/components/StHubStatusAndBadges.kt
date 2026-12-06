package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StHubTheme

enum class StHubStatusTone {
    ACTIVE,
    ACCENT,
    WARNING,
    INFO,
    NEUTRAL,
}

@Composable
fun StHubStatusIndicator(
    label: String,
    tone: StHubStatusTone,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = resolveToneColors(tone)
    val radii = StHubTheme.radii

    Surface(
        modifier = modifier,
        color = bg,
        shape = radii.tag,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
        }
    }
}

@Composable
fun StHubBadge(
    label: String,
    modifier: Modifier = Modifier,
    tone: StHubStatusTone = StHubStatusTone.NEUTRAL,
) {
    val (bg, fg) = resolveToneColors(tone)
    val radii = StHubTheme.radii

    Surface(
        modifier = modifier,
        color = bg,
        shape = radii.tag,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun resolveToneColors(tone: StHubStatusTone): Pair<Color, Color> {
    val colors = StHubTheme.colors
    return when (tone) {
        StHubStatusTone.ACTIVE -> colors.successContainer to colors.success
        StHubStatusTone.ACCENT -> colors.accentMuted to colors.accent
        StHubStatusTone.WARNING -> colors.warningContainer to colors.warning
        StHubStatusTone.INFO -> colors.infoContainer to colors.info
        StHubStatusTone.NEUTRAL -> colors.surfaceLevel3 to colors.textSecondary
    }
}
