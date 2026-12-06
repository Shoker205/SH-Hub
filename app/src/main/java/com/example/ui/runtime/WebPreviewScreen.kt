package com.example.ui.runtime

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.theme.StHubTheme

/**
 * Built-in HTML/Web static project preview screen backed by WebStaticPreviewServer (127.0.0.1)
 * and Android WebView strictly isolated as a preview widget.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewScreen(
    viewModel: RuntimeManagerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val project by viewModel.webPreviewProject.collectAsStateWithLifecycle()
    val serverState by viewModel.webServerState.collectAsStateWithLifecycle()
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    var reloadNonce by remember { mutableIntStateOf(0) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }

    BackHandler {
        viewModel.stopWebPreviewServer()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopWebPreviewServer()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(spacing.md)
            .testTag("screen_web_preview"),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            StHubIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.editor_back),
                onClick = {
                    viewModel.stopWebPreviewServer()
                    onBack()
                },
                modifier = Modifier.testTag("web_preview_back_button"),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.web_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = project?.name ?: "Static Web Project",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StHubStatusIndicator(
                label = if (serverState.isRunning) "HTTP :${serverState.port}" else "Остановлен",
                tone = if (serverState.isRunning) StHubStatusTone.ACTIVE else StHubStatusTone.NEUTRAL,
            )
        }

        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StHubBadge(
                    label = serverState.baseUrl ?: "http://127.0.0.1:--",
                    tone = if (serverState.isRunning) StHubStatusTone.INFO else StHubStatusTone.NEUTRAL,
                    modifier = Modifier.weight(1f),
                )
                if (serverState.isRunning) {
                    StHubButton(
                        text = stringResource(R.string.web_preview_stop_server),
                        onClick = viewModel::stopWebPreviewServer,
                        variant = StHubButtonVariant.GHOST,
                        leadingIcon = Icons.Outlined.Stop,
                        modifier = Modifier.testTag("web_preview_stop_button"),
                    )
                    StHubIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.web_preview_reload),
                        onClick = { reloadNonce++ },
                        modifier = Modifier.testTag("web_preview_reload_button"),
                    )
                } else {
                    StHubButton(
                        text = stringResource(R.string.web_preview_start_server),
                        onClick = { viewModel.startWebPreviewServer(project) },
                        variant = StHubButtonVariant.PRIMARY,
                        leadingIcon = Icons.Outlined.PlayArrow,
                        modifier = Modifier.testTag("web_preview_start_button"),
                    )
                }
            }
        }

        val activeUrl = serverState.baseUrl
        if (serverState.isRunning && activeUrl != null) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("web_preview_webview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val host = request?.url?.host
                                // Keep navigation strictly bound to the local loopback server
                                return host != "127.0.0.1" && host != "localhost"
                            }
                        }
                        loadUrl(activeUrl)
                        lastLoadedUrl = activeUrl
                    }
                },
                update = { webView ->
                    if (lastLoadedUrl != activeUrl || reloadNonce > 0) {
                        webView.loadUrl(activeUrl)
                        lastLoadedUrl = activeUrl
                    }
                },
            )
        } else {
            StHubCard(
                tier = StHubSurfaceTier.LEVEL_1,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = serverState.error ?: "Локальный HTTP-сервер остановлен. Нажмите «Запустить HTTP» для предпросмотра HTML/CSS/JS проекта.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            }
        }
    }
}
