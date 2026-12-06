package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StHubTheme

enum class StHubSurfaceTier {
    LEVEL_1,
    LEVEL_2,
    LEVEL_3,
}

/**
 * Standard ST Hub card with distinct surface elevation over OLED background and rounded corners.
 */
@Composable
fun StHubCard(
    modifier: Modifier = Modifier,
    tier: StHubSurfaceTier = StHubSurfaceTier.LEVEL_1,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing

    val containerColor = when (tier) {
        StHubSurfaceTier.LEVEL_1 -> colors.surfaceLevel1
        StHubSurfaceTier.LEVEL_2 -> colors.surfaceLevel2
        StHubSurfaceTier.LEVEL_3 -> colors.surfaceLevel3
    }

    val surfaceModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    Surface(
        modifier = surfaceModifier,
        color = containerColor,
        shape = radii.card,
        border = BorderStroke(1.dp, borderColor ?: colors.border),
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            content = content,
        )
    }
}

/**
 * Compact metric tile used in device & hub status grids.
 */
@Composable
fun StHubMetricCard(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accentValue: Boolean = false,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing

    Surface(
        modifier = modifier,
        color = colors.surfaceLevel2,
        shape = radii.control,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (accentValue) colors.accent else colors.inactive,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = if (accentValue) colors.accent else colors.textPrimary,
            )
        }
    }
}
