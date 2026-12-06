package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.StHubTheme

@Composable
fun StHubDialog(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    dismissText: String = stringResource(R.string.action_close),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = modifier
                .padding(horizontal = spacing.xl)
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            color = colors.surfaceLevel1,
            shape = radii.dialog,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Column(
                modifier = Modifier.padding(spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    content = content,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.End),
                ) {
                    StHubButton(
                        text = dismissText,
                        onClick = onDismissRequest,
                        variant = StHubButtonVariant.GHOST,
                        modifier = Modifier.testTag("sthub_dialog_dismiss"),
                    )
                    if (confirmText != null && onConfirm != null) {
                        StHubButton(
                            text = confirmText,
                            onClick = onConfirm,
                            variant = StHubButtonVariant.PRIMARY,
                            modifier = androidx.compose.ui.Modifier.testTag("sthub_dialog_confirm"),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StHubBottomSheet(
    onDismissRequest: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = colors.surfaceLevel1,
        contentColor = colors.textPrimary,
        shape = radii.dialog,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.xl)
                .padding(bottom = spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
            }
            content()
        }
    }
}

@Composable
fun StHubLoadingIndicator(
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    CircularProgressIndicator(
        modifier = modifier.size(22.dp),
        color = colors.accent,
        trackColor = colors.surfaceLevel3,
        strokeWidth = 2.5.dp,
        strokeCap = StrokeCap.Round,
    )
}

@Composable
fun StHubProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    if (progress != null) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = colors.accent,
            trackColor = colors.surfaceLevel3,
            strokeCap = StrokeCap.Round,
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(radii.pill),
        )
    } else {
        LinearProgressIndicator(
            progress = { 0f },
            color = colors.inactive,
            trackColor = colors.surfaceLevel3,
            strokeCap = StrokeCap.Round,
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(radii.pill),
        )
    }
}

@Composable
fun StHubInAppBanner(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector = Icons.Outlined.Info,
    visible: Boolean = true,
    onDismiss: (() -> Unit)? = null,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = colors.surfaceLevel2,
            shape = radii.control,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Row(
                modifier = Modifier.padding(spacing.md),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_dismiss_banner),
                            tint = colors.inactive,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StHubSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii

    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            shape = radii.control,
            containerColor = colors.surfaceLevel2,
            contentColor = colors.textPrimary,
            actionColor = colors.accent,
        )
    }
}
