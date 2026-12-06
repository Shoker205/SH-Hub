package com.example.ui.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubSectionHeader
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

@Composable
fun ProjectsSectionScreen(modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    SectionScaffoldBody(
        testTag = "screen_projects",
        title = stringResource(R.string.nav_projects),
        subtitle = stringResource(R.string.projects_subtitle),
        sectionTitle = stringResource(R.string.projects_section_title),
        sectionIcon = Icons.Outlined.Folder,
        noticeMessage = stringResource(R.string.projects_foundation_notice),
        contracts = listOf("ProjectCoreContract", "FileSystemContract", "CodeEditorContract"),
        modifier = modifier,
    ) {
        StHubTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.projects_quick_filter_hint),
            leadingIcon = Icons.Outlined.Search,
            enabled = false,
            modifier = Modifier.testTag("projects_filter_field"),
        )
    }
}

@Composable
fun TerminalSectionScreen(modifier: Modifier = Modifier) {
    SectionScaffoldBody(
        testTag = "screen_terminal",
        title = stringResource(R.string.nav_terminal),
        subtitle = stringResource(R.string.terminal_subtitle),
        sectionTitle = stringResource(R.string.terminal_section_title),
        sectionIcon = Icons.Outlined.Terminal,
        noticeMessage = stringResource(R.string.terminal_foundation_notice),
        contracts = listOf("TerminalEngineContract", "ProcessEngineContract", "RuntimeManagerContract"),
        modifier = modifier,
    )
}

@Composable
fun ServersSectionScreen(modifier: Modifier = Modifier) {
    SectionScaffoldBody(
        testTag = "screen_servers",
        title = stringResource(R.string.nav_servers),
        subtitle = stringResource(R.string.servers_subtitle),
        sectionTitle = stringResource(R.string.servers_section_title),
        sectionIcon = Icons.Outlined.Dns,
        noticeMessage = stringResource(R.string.servers_foundation_notice),
        contracts = listOf("HostingEngineContract", "TunnelEngineContract", "NetworkMonitorContract"),
        modifier = modifier,
    )
}

@Composable
private fun SectionScaffoldBody(
    testTag: String,
    title: String,
    subtitle: String,
    sectionTitle: String,
    sectionIcon: ImageVector,
    noticeMessage: String,
    contracts: List<String>,
    modifier: Modifier = Modifier,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag(testTag),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            if (extraContent != null) {
                item(key = "extra") {
                    extraContent()
                }
            }

            item(key = "notice") {
                StHubInAppBanner(
                    title = sectionTitle,
                    message = noticeMessage,
                    icon = sectionIcon,
                )
            }

            item(key = "contracts") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    StHubSectionHeader(
                        title = stringResource(R.string.label_provides),
                        icon = sectionIcon,
                    )
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            StHubStatusIndicator(
                                label = stringResource(R.string.status_contract_ready),
                                tone = StHubStatusTone.NEUTRAL,
                            )
                        }
                        contracts.forEach { contract ->
                            StHubBadge(label = contract, tone = StHubStatusTone.ACCENT)
                        }
                    }
                }
            }
        }
    }
}
