package com.example.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StHubTheme

/**
 * Compact icon-only bottom navigation bar respecting Android gesture & navigation bar insets.
 * Uses SlantTech red accent on the active destination without oversized text labels.
 */
@Composable
fun StHubBottomNavBar(
    currentRoute: String?,
    onNavigate: (HubDestination) -> Unit,
    modifier: Modifier = Modifier,
    compactFloatingStyle: Boolean = true,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii

    val outerModifier = if (compactFloatingStyle) {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    } else {
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
    }

    Surface(
        modifier = outerModifier,
        color = colors.surfaceLevel1,
        shape = if (compactFloatingStyle) radii.panel else RectangleShape,
        border = BorderStroke(1.dp, colors.border),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compactFloatingStyle) 54.dp else 60.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HubDestination.entries.forEach { destination ->
                val isSelected = currentRoute == destination.route
                NavIconItem(
                    destination = destination,
                    isSelected = isSelected,
                    onClick = { onNavigate(destination) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * Adaptive vertical navigation rail used on Medium/Expanded width screens (tablets/foldables).
 */
@Composable
fun StHubNavigationRail(
    currentRoute: String?,
    onNavigate: (HubDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
        color = colors.surfaceLevel1,
        shape = radii.panel,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .width(64.dp)
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Top),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HubDestination.entries.forEach { destination ->
                val isSelected = currentRoute == destination.route
                NavIconItem(
                    destination = destination,
                    isSelected = isSelected,
                    onClick = { onNavigate(destination) },
                )
            }
        }
    }
}

@Composable
private fun NavIconItem(
    destination: HubDestination,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val label = stringResource(destination.titleRes)

    val iconTint by animateColorAsState(
        targetValue = if (isSelected) colors.accent else colors.inactive,
        animationSpec = tween(durationMillis = 180),
        label = "nav_icon_tint",
    )
    val indicatorWidth by animateDpAsState(
        targetValue = if (isSelected) 16.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "nav_indicator_width",
    )

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .clip(radii.control)
            .testTag("nav_item_${destination.route}")
            .semantics {
                contentDescription = label
                selected = isSelected
            }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = colors.accent),
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
            Box(
                modifier = Modifier
                    .width(indicatorWidth)
                    .height(2.5.dp)
                    .clip(radii.pill)
                    .background(colors.accent),
            )
        }
    }
}
