package com.example.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.architecture.ModuleDescriptor
import com.example.core.architecture.ModuleLayer
import com.example.core.architecture.ModuleStatus
import com.example.platform.android.DeviceEnvironmentSnapshot
import com.example.ui.theme.StHubTheme

@Composable
fun StHubShellScreen(
    viewModel: StHubShellViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = StHubTheme.colors

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "hero_header") {
                    FoundationHeader()
                }

                item(key = "platform_snapshot") {
                    PlatformEnvironmentCard(environment = uiState.environment)
                }

                item(key = "boundaries_header") {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(
                                    R.string.section_module_boundaries,
                                    uiState.visibleModules.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                        }

                        LayerFilterRow(
                            selectedLayer = uiState.selectedLayer,
                            onSelectLayer = viewModel::selectLayerFilter,
                        )
                    }
                }

                items(
                    items = uiState.visibleModules,
                    key = { it.id.name },
                ) { descriptor ->
                    val isExpanded = descriptor.id in uiState.expandedModuleIds
                    ModuleBoundaryCard(
                        descriptor = descriptor,
                        isRegistered = descriptor.id in uiState.registeredModuleIds,
                        isExpanded = isExpanded,
                        onToggle = { viewModel.toggleModuleExpanded(descriptor.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FoundationHeader() {
    val colors = StHubTheme.colors
    val emblemDescription = stringResource(R.string.cd_hub_emblem)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceLevel1,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HubCoreEmblem(
                        modifier = Modifier
                            .size(38.dp)
                            .semantics { contentDescription = emblemDescription },
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "${stringResource(R.string.app_full_name)} · ${stringResource(R.string.app_vendor)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }

                Surface(
                    color = colors.accentMuted,
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        text = "v1.0-ARCH",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = stringResource(R.string.stage_badge),
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
            )

            Text(
                text = stringResource(R.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun HubCoreEmblem(modifier: Modifier = Modifier) {
    val colors = StHubTheme.colors
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.36f
        val hexPath = Path().apply {
            for (i in 0 until 6) {
                val angle = Math.toRadians((60 * i - 30).toDouble())
                val x = cx + (r * kotlin.math.cos(angle)).toFloat()
                val y = cy + (r * kotlin.math.sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(
            path = hexPath,
            color = colors.textPrimary,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(
            color = colors.accent,
            radius = size.minDimension * 0.10f,
            center = Offset(cx, cy),
        )
    }
}

@Composable
private fun PlatformEnvironmentCard(
    environment: DeviceEnvironmentSnapshot,
) {
    val colors = StHubTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("platform_environment_card"),
        color = colors.surfaceLevel1,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_platform_environment),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                    )
                }

                StatusPill(
                    label = stringResource(R.string.status_platform_active),
                    containerColor = colors.successContainer,
                    contentColor = colors.success,
                )
            }

            HorizontalDivider(color = colors.border)

            EnvironmentRow(
                label = stringResource(R.string.label_primary_abi),
                value = buildString {
                    append(environment.abiInfo.primaryAbi)
                    if (environment.abiInfo.isArm64Primary) append(" (ARM64)")
                },
            )
            EnvironmentRow(
                label = stringResource(R.string.label_supported_abis),
                value = environment.abiInfo.supportedAbis.joinToString(", "),
            )
            EnvironmentRow(
                label = stringResource(R.string.label_android_api),
                value = "API ${environment.sdkInt} (Android ${environment.releaseVersion}) · ${environment.manufacturer} ${environment.deviceModel}".trim(),
            )
            EnvironmentRow(
                label = stringResource(R.string.label_storage_root),
                value = environment.storagePaths.workspaceRootPath,
            )
        }
    }
}

@Composable
private fun EnvironmentRow(
    label: String,
    value: String,
) {
    val colors = StHubTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inactive,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LayerFilterRow(
    selectedLayer: ModuleLayer?,
    onSelectLayer: (ModuleLayer?) -> Unit,
) {
    val colors = StHubTheme.colors
    val options: List<Pair<ModuleLayer?, String>> = listOf(
        null to stringResource(R.string.filter_all),
        ModuleLayer.CORE to stringResource(R.string.filter_core),
        ModuleLayer.ENGINE to stringResource(R.string.filter_engine),
        ModuleLayer.PLATFORM to stringResource(R.string.filter_platform),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (layer, label) ->
            val selected = selectedLayer == layer
            val tag = "filter_${layer?.name?.lowercase() ?: "all"}"
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(tag)
                    .clickable { onSelectLayer(layer) },
                color = if (selected) colors.accent else colors.surfaceLevel1,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) colors.onAccent else colors.textPrimary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleBoundaryCard(
    descriptor: ModuleDescriptor,
    isRegistered: Boolean,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = StHubTheme.colors
    val statusText = if (descriptor.status == ModuleStatus.PLATFORM_ACTIVE) {
        stringResource(R.string.status_platform_active)
    } else {
        stringResource(R.string.status_contract_ready)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .testTag("module_card_${descriptor.id.name.lowercase()}")
            .clickable(onClick = onToggle),
        color = colors.surfaceLevel1,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (isExpanded) colors.accent.copy(alpha = 0.65f) else colors.border,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = colors.surfaceLevel2,
                        shape = MaterialTheme.shapes.extraSmall,
                        border = BorderStroke(1.dp, colors.border),
                    ) {
                        Text(
                            text = descriptor.id.code,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isRegistered) colors.success else colors.accent,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = descriptor.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = descriptor.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inactive,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Icon(
                    imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(R.string.cd_expand_module),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    label = descriptor.layer.displayName.uppercase(),
                    containerColor = colors.surfaceLevel2,
                    contentColor = colors.textSecondary,
                )
                StatusPill(
                    label = statusText,
                    containerColor = if (descriptor.status == ModuleStatus.PLATFORM_ACTIVE) {
                        colors.successContainer
                    } else {
                        colors.surfaceLevel2
                    },
                    contentColor = if (descriptor.status == ModuleStatus.PLATFORM_ACTIVE) {
                        colors.success
                    } else {
                        colors.textPrimary
                    },
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = colors.border)

                    DetailBlock(
                        title = stringResource(R.string.label_responsibilities),
                        body = descriptor.responsibility,
                    )

                    DetailBlock(
                        title = stringResource(R.string.label_interacts_with),
                        body = descriptor.interactsWith.joinToString(" · ") { it.code },
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.label_provides),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inactive,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            descriptor.providedContracts.forEach { contract ->
                                StatusPill(
                                    label = contract,
                                    containerColor = colors.surfaceLevel2,
                                    contentColor = colors.textPrimary,
                                )
                            }
                        }
                    }

                    DetailBlock(
                        title = stringResource(R.string.label_dependencies),
                        body = descriptor.requiredDependencies.joinToString(", "),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailBlock(
    title: String,
    body: String,
) {
    val colors = StHubTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = colors.inactive,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        shape = MaterialTheme.shapes.extraSmall,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
