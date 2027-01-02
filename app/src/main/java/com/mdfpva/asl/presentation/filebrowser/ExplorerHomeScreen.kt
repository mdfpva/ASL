package com.mdfpva.asl.presentation.filebrowser

import android.net.Uri
import android.content.Intent
import android.os.Environment
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mdfpva.asl.R
import com.mdfpva.asl.data.repository.PhoneStorageRoot
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.presentation.theme.AslTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerHomeScreen(
    uiState: ExplorerHomeUiState,
    onAddPhoneFolder: (Uri) -> Unit,
    onRemovePhoneFolder: (String) -> Unit,
    onOpenPhoneFolder: (PhoneStorageRoot) -> Unit,
    onOpenDistro: (Distro) -> Unit,
    onOpenTerminal: (Distro) -> Unit,
    onOpenStore: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val allFilesAccessSupported = context.resources.getBoolean(
        R.bool.feature_all_files_access,
    )
    DisposableEffect(lifecycleOwner, onRefresh) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri -> uri?.let(onAddPhoneFolder) },
    )
    val allFilesSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        onResult = { onRefresh() },
    )

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("ASL Files") },
                actions = {
                    TextButton(onClick = onOpenStore) { Text("Distro Store") }
                },
            )
        },
    ) { innerPadding ->
        if (uiState.isLoading && uiState.installedDistros.isEmpty() && uiState.phoneFolders.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "privacy-note") {
                    Text(
                        "ASL Shared is available in every Linux installation at /shared and ~/shared. " +
                            "Linux storage entries are installation-specific; selected SAF folders can be browsed here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                item(key = "linux-heading") {
                    SectionHeader("Linux distributions")
                }
                if (uiState.installedDistros.isEmpty()) {
                    item(key = "no-distros") {
                        EmptyMessage(
                            text = "No distributions installed yet.",
                            action = "Open Distro Store",
                            onClick = onOpenStore,
                        )
                    }
                } else {
                    items(uiState.installedDistros, key = { "distro-${it.id}" }) { distro ->
                        RootRow(
                            title = distro.displayName,
                            subtitle = "Linux root filesystem",
                            leading = "▰",
                            onClick = { onOpenDistro(distro) },
                            actionLabel = "Terminal",
                            onAction = { onOpenTerminal(distro) },
                        )
                    }
                }

                item(key = "phone-heading") {
                    SectionHeader("Storage locations")
                }
                items(uiState.phoneFolders, key = { "phone-${it.uri}-${it.name}" }) { folder ->
                    RootRow(
                        title = folder.name,
                        subtitle = when {
                            folder.isSharedByAllDistros ->
                                "Always shared by all Linux installations · /shared and ~/shared"
                            folder.isDistroStorage ->
                                "Storage for this installation · /storage and ~/storage"
                            folder.isAppStorage ->
                                "App-private storage retained for legacy installations"
                            folder.uri.startsWith("file://") -> "Android shared storage on this device"
                            else -> "Android folder · user-selected"
                        },
                        leading = "▱",
                        onClick = { onOpenPhoneFolder(folder) },
                        actionLabel = if (folder.uri.startsWith("file://")) "" else "Remove",
                        onAction = { onRemovePhoneFolder(folder.uri) },
                    )
                }
                item(key = "add-phone-folder") {
                    Column {
                        if (allFilesAccessSupported) {
                            OutlinedButton(
                                onClick = {
                                    if (allFilesAccessSupported && hasAllFilesAccess()) {
                                        onRefresh()
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        allFilesSettings.launch(
                                            Intent(
                                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                Uri.parse("package:${context.packageName}"),
                                            ),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (allFilesAccessSupported && hasAllFilesAccess()) {
                                        "Shared storage access enabled"
                                    } else {
                                        "Allow access to shared storage"
                                    },
                                )
                            }
                            Text(
                                "Optional Android special access. It covers shared internal and removable storage when Android exposes them—not other apps’ private data or Android system files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                        OutlinedButton(
                            onClick = { folderPicker.launch(null) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Add phone folder")
                        }
                        Text(
                            "Choose a folder such as Download, Documents, or Pictures. " +
                                "You can add more than one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }
                }
                uiState.error?.let { error ->
                    item(key = "error") {
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun EmptyMessage(
    text: String,
    action: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun RootRow(
    title: String,
    subtitle: String,
    leading: String,
    onClick: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            leading,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel.isNotEmpty()) TextButton(onClick = onAction) { Text(actionLabel) }
    }
    HorizontalDivider()
}

@Preview
@Composable
private fun ExplorerHomePreview() {
    AslTheme {
        ExplorerHomeScreen(
            uiState = ExplorerHomeUiState(
                installedDistros = listOf(DistroCatalog.alpine, DistroCatalog.debian),
                phoneFolders = listOf(PhoneStorageRoot("content://example/tree/1", "Download")),
                isLoading = false,
            ),
            onAddPhoneFolder = {},
            onRemovePhoneFolder = {},
            onOpenPhoneFolder = {},
            onOpenDistro = {},
            onOpenTerminal = {},
            onOpenStore = {},
            onRefresh = {},
        )
    }
}
