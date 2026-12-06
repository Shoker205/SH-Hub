package com.example.ui.dependency

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

@Composable
fun InstallPackageDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var packageName by remember { mutableStateOf("") }
    val colors = StHubTheme.colors

    StHubDialog(
        title = "Установить пакет",
        onDismissRequest = onDismiss,
        confirmText = "Установить",
        onConfirm = if (packageName.isNotBlank()) { { onConfirm(packageName) } } else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Введите название пакета (например, requests для Python или express для Node.js):",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            StHubTextField(
                value = packageName,
                onValueChange = { packageName = it },
                placeholder = "Название пакета",
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dependency_package_input"),
            )
        }
    }
}
