package com.mdfpva.asl.presentation.distrostore

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mdfpva.asl.R
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.domain.model.isInProgress
import com.mdfpva.asl.presentation.theme.AslTheme
import java.util.Locale
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DistroStoreScreen(
    uiState: DistroStoreUiState,
    onCreateInstance: (definitionId: String, name: String) -> Unit,
    onInstallClick: (String) -> Unit,
    onOpenTerminalClick: (String) -> Unit,
    onRenameInstance: (instanceId: String, name: String) -> Unit,
    onUninstallClick: (String) -> Unit,
    onSetSharedStorageEnabled: (instanceId: String, enabled: Boolean) -> Unit = { _, _ -> },
    onRefresh: () -> Unit = {},
    onBrowseFilesClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var pendingUninstallId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCreateDefinitionId by rememberSaveable { mutableStateOf<String?>(null) }
    var instanceName by rememberSaveable { mutableStateOf("") }
    var pendingRenameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameName by rememberSaveable { mutableStateOf("") }
    var showLegalNotices by rememberSaveable { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val sharedStorageSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        onResult = { onRefresh() },
    )

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = stringResource(id = R.string.app_name)) },
                actions = {
                    TextButton(onClick = { showLegalNotices = true }) {
                        Text(text = "Licenses")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Column {
                    Text(
                        text = "Distro Store",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Choose a Linux distribution to install and run locally, " +
                            "without root, via PRoot. Installation downloads files and refreshes package indexes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { showPrivacy = true }) { Text("Privacy policy") }
                }
            }

            item(key = "catalog-heading") {
                Text(
                    text = "Create an installation",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(items = uiState.definitions, key = { "definition-${it.id}" }) { definition ->
                DistroDefinitionCard(
                    distro = definition,
                    onCreateClick = {
                        pendingCreateDefinitionId = definition.id
                        instanceName = suggestedInstanceName(definition, uiState.items)
                    },
                )
            }

            item(key = "instances-heading") {
                Text(
                    text = "Your Linux installations",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (uiState.isLoading && uiState.items.isEmpty()) {
                item(key = "loading-instances") {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 8.dp))
                }
            } else if (uiState.items.isEmpty()) {
                item(key = "no-instances") {
                    Text(
                        text = "No Linux installations yet. Create one above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(items = uiState.items, key = { "instance-${it.distro.id}" }) { item ->
                DistroCard(
                    item = item,
                    onInstallClick = { onInstallClick(item.distro.id) },
                    onOpenTerminalClick = { onOpenTerminalClick(item.distro.id) },
                    onUninstallClick = { pendingUninstallId = item.distro.id },
                    onBrowseFilesClick = { onBrowseFilesClick(item.distro.id) },
                    onRenameClick = {
                        pendingRenameId = item.distro.id
                        renameName = item.distro.displayName
                    },
                    sharedStorageSupported = uiState.sharedStorageSupported,
                    sharedStoragePermissionGranted = uiState.sharedStoragePermissionGranted,
                    sharedStorageEnabled = item.distro.id in uiState.sharedStorageEnabledIds,
                    onSetSharedStorageEnabled = { enabled ->
                        if (enabled && !uiState.sharedStoragePermissionGranted) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                sharedStorageSettings.launch(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        } else {
                            onSetSharedStorageEnabled(item.distro.id, enabled)
                        }
                    },
                )
            }
            uiState.error?.let { error ->
                item(key = "store-error") {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    val pendingDefinition = uiState.definitions.firstOrNull {
        it.id == pendingCreateDefinitionId
    }
    if (pendingDefinition != null) {
        AlertDialog(
            onDismissRequest = { pendingCreateDefinitionId = null },
            title = { Text("Name this ${pendingDefinition.displayName} installation") },
            text = {
                Column {
                    OutlinedTextField(
                        value = instanceName,
                        onValueChange = { instanceName = it },
                        label = { Text("Installation name") },
                        singleLine = true,
                        supportingText = { Text("Up to 48 characters; unique within this distro.") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = instanceName.trim().isNotEmpty(),
                    onClick = {
                        onCreateInstance(pendingDefinition.id, instanceName)
                        pendingCreateDefinitionId = null
                    },
                ) { Text("Create and install") }
            },
            dismissButton = {
                TextButton(onClick = { pendingCreateDefinitionId = null }) { Text("Cancel") }
            },
        )
    }

    val pendingRename = uiState.items.firstOrNull { it.distro.id == pendingRenameId }
    if (pendingRename != null) {
        AlertDialog(
            onDismissRequest = { pendingRenameId = null },
            title = { Text("Rename installation") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    label = { Text("Installation name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameName.trim().isNotEmpty(),
                    onClick = {
                        onRenameInstance(pendingRename.distro.id, renameName)
                        pendingRenameId = null
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRenameId = null }) { Text("Cancel") }
            },
        )
    }

    if (showPrivacy) {
        val assets = LocalContext.current.assets
        val policy by produceState("Loading privacy policy…", assets) {
            value = withContext(Dispatchers.IO) {
                try {
                    assets.open("PRIVACY.md").bufferedReader().use { it.readText() }
                        .replace("**", "").replace("`", "").replace("## ", "")
                        .substringAfter('\n').trim()
                } catch (_: IOException) {
                    "Could not load the policy. Visit https://github.com/mdfpva/ASL/blob/main/docs/PRIVACY.md"
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text("ASL Privacy Policy") },
            text = { Text(policy, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text("Close") } },
        )
    }

    if (showLegalNotices) {
        AlertDialog(
            onDismissRequest = { showLegalNotices = false },
            title = { Text(text = "Licenses and legal notices") },
            text = {
                Column(
                    modifier = Modifier
                        .height(280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("ASL")
                    Text("Copyright © 2026 ASL contributors.")
                    Text(
                        "This app is free software licensed under the GNU Affero General " +
                            "Public License, version 3 or (at your option) any later version.",
                    )
                    Text(
                        "This software is provided AS IS, without warranty of any kind. " +
                            "See the full license at https://www.gnu.org/licenses/agpl-3.0.html " +
                            "or in the LICENSE file in the source repository.",
                    )
                    Text(
                        "This app includes PRoot, which is separately licensed under GPL-2.0. " +
                            "See third_party/proot/COPYING and the source repository for notices.",
                    )
                    Text(
                        "PRoot uses talloc, licensed under LGPL-3.0-or-later, and " +
                            "libandroid-shmem, licensed under BSD-3-Clause. Their source, " +
                            "license texts, and build scripts are in the source repository " +
                            "under third_party/.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLegalNotices = false }) {
                    Text(text = "Close")
                }
            },
        )
    }

    val pendingUninstall = uiState.items.firstOrNull { it.distro.id == pendingUninstallId }
    if (pendingUninstall != null) {
        val name = pendingUninstall.distro.displayName
        AlertDialog(
            onDismissRequest = { pendingUninstallId = null },
            title = { Text(text = "Delete $name?") },
            text = {
                Text(
                    text = "The installation and all files inside $name will be removed. " +
                        "This action cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUninstallClick(pendingUninstall.distro.id)
                        pendingUninstallId = null
                    },
                ) {
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstallId = null }) {
                    Text(text = "Cancel")
                }
            },
        )
    }
}

@Composable
private fun DistroDefinitionCard(
    distro: Distro,
    onCreateClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(distro.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${distro.tagline} · ${distro.approxDownloadLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onCreateClick) { Text("Add") }
        }
    }
}

@Composable
private fun DistroCard(
    item: DistroItem,
    onInstallClick: () -> Unit,
    onOpenTerminalClick: () -> Unit,
    onUninstallClick: () -> Unit,
    onBrowseFilesClick: () -> Unit,
    onRenameClick: () -> Unit,
    sharedStorageSupported: Boolean,
    sharedStoragePermissionGranted: Boolean,
    sharedStorageEnabled: Boolean,
    onSetSharedStorageEnabled: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val distro = item.distro
    val state = item.installState
    val busy = state.isInProgress
    val recovery = state is InstallState.Error && state.existingFiles

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = distro.displayName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${DistroCatalog.byId(distro.definitionId)?.displayName ?: distro.definitionId} " +
                            "· ${distro.version} · arm64-v8a",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(
                    text = if (item.isInstalled) "Installed" else distro.approxDownloadLabel,
                    highlighted = item.isInstalled,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = distro.tagline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (sharedStorageSupported) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Expose Android storage to this Linux installation")
                        Text(
                            text = when {
                                sharedStorageEnabled && sharedStoragePermissionGranted ->
                                    "Enabled at ~/storage; restart its terminal to apply."
                                sharedStorageEnabled ->
                                    "Android permission is currently unavailable."
                                sharedStoragePermissionGranted ->
                                    "This setting affects only this installation."
                                else ->
                                    "Android first requires ASL shared-storage access."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = sharedStorageEnabled,
                        onCheckedChange = onSetSharedStorageEnabled,
                    )
                }
            }

            when (state) {
                is InstallState.Downloading -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    ProgressSection(
                        progress = state.progress,
                        label = buildString {
                            append("Downloading rootfs… ")
                            append(formatBytes(state.bytesDownloaded))
                            if (state.totalBytes > 0L) {
                                append(" / ")
                                append(formatBytes(state.totalBytes))
                            }
                        },
                    )
                }

                InstallState.Verifying -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    ProgressSection(
                        progress = null,
                        label = "Verifying integrity (SHA256)…",
                    )
                }

                is InstallState.Extracting -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    ProgressSection(
                        progress = state.progress,
                        label = buildString {
                            append("Extracting rootfs…")
                            state.progress?.let { append(" ${(it * 100).toInt()}%") }
                        },
                    )
                }

                InstallState.RefreshingPackageIndexes -> {
                    Spacer(modifier = Modifier.height(12.dp))
                    ProgressSection(
                        progress = null,
                        label = "Refreshing package indexes…",
                    )
                }

                is InstallState.ReadyWithWarning -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                is InstallState.Error -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                InstallState.Ready,
                InstallState.NotInstalled -> Unit
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                busy -> Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(text = "Installing…")
                }

                recovery -> OutlinedButton(onClick = onBrowseFilesClick, modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Browse files")
                }

                item.isInstalled -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onOpenTerminalClick,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = "Open terminal")
                    }
                    OutlinedButton(
                        onClick = onBrowseFilesClick,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = "Browse files")
                    }
                }

                else -> Button(
                    onClick = onInstallClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (state is InstallState.Error) {
                            "Retry"
                        } else {
                            "Install"
                        },
                    )
                }
            }
            if (!busy) {
                TextButton(
                    onClick = onRenameClick,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(text = "Rename")
                }
                TextButton(
                    onClick = onUninstallClick,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(text = "Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, highlighted: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = if (highlighted) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ProgressSection(progress: Float?, label: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start,
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun suggestedInstanceName(definition: Distro, items: List<DistroItem>): String {
    val existing = items
        .filter { it.distro.definitionId == definition.id }
        .map { it.distro.displayName.lowercase(Locale.ROOT) }
        .toSet()
    if (definition.displayName.lowercase(Locale.ROOT) !in existing) return definition.displayName
    var suffix = 2
    while ("${definition.displayName} $suffix".lowercase(Locale.ROOT) in existing) suffix++
    return "${definition.displayName} $suffix"
}

private fun previewState(vararg states: Pair<Distro, InstallState>) = DistroStoreUiState(
    definitions = emptyList(),
    items = states.map { (distro, state) -> DistroItem(distro, state) },
)

@Preview(showBackground = true)
@Composable
private fun DistroStoreInitialPreview() {
    AslTheme {
        DistroStoreScreen(
            uiState = previewState(
                DistroCatalog.alpine to InstallState.NotInstalled,
                DistroCatalog.ubuntu to InstallState.NotInstalled,
                DistroCatalog.debian to InstallState.NotInstalled,
            ),
            onCreateInstance = { _, _ -> },
            onInstallClick = {},
            onOpenTerminalClick = {},
            onRenameInstance = { _, _ -> },
            onUninstallClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DistroStoreInstallingPreview() {
    AslTheme {
        DistroStoreScreen(
            uiState = previewState(
                DistroCatalog.alpine to InstallState.Downloading(1_500_000L, 4_048_131L),
                DistroCatalog.ubuntu to InstallState.Extracting(0.42f),
                DistroCatalog.debian to InstallState.Error("No Internet connection. Check your network."),
            ),
            onCreateInstance = { _, _ -> },
            onInstallClick = {},
            onOpenTerminalClick = {},
            onRenameInstance = { _, _ -> },
            onUninstallClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DistroStoreMixedPreview() {
    AslTheme {
        DistroStoreScreen(
            uiState = previewState(
                DistroCatalog.alpine to InstallState.Ready,
                DistroCatalog.ubuntu to InstallState.Verifying,
                DistroCatalog.debian to InstallState.NotInstalled,
            ),
            onCreateInstance = { _, _ -> },
            onInstallClick = {},
            onOpenTerminalClick = {},
            onRenameInstance = { _, _ -> },
            onUninstallClick = {},
        )
    }
}
