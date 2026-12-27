package com.mdfpva.asl.presentation.filebrowser

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mdfpva.asl.core.rootfs.RootfsEntryType
import com.mdfpva.asl.core.rootfs.RootfsFileEntry
import com.mdfpva.asl.data.repository.ExplorerClipboard
import com.mdfpva.asl.data.repository.DistroFolderMount
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.presentation.theme.AslTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    distro: Distro,
    uiState: FileBrowserUiState,
    onNavigateUp: () -> Unit,
    onOpenEntry: (RootfsFileEntry) -> Unit,
    onClosePreview: () -> Unit,
    onCreateDirectory: (String) -> Unit,
    onRename: (RootfsFileEntry, String) -> Unit,
    onDelete: (RootfsFileEntry) -> Unit,
    onClearOperationError: () -> Unit,
    clipboard: ExplorerClipboard?,
    onCopy: (RootfsFileEntry) -> Unit,
    onCut: (RootfsFileEntry) -> Unit,
    onPaste: () -> Unit,
    onOpenWith: (RootfsFileEntry) -> Unit,
    onRefreshPreview: () -> Unit,
    mounts: List<DistroFolderMount>,
    onRemoveMount: (DistroFolderMount) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnRefreshPreview by rememberUpdatedState(onRefreshPreview)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) currentOnRefreshPreview()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<RootfsFileEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<RootfsFileEntry?>(null) }
    var showMounts by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = uiState.previewPath != null) { onClosePreview() }
    BackHandler(enabled = uiState.previewPath == null && uiState.path.isNotEmpty()) { onNavigateUp() }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (uiState.previewPath != null) {
                TopAppBar(
                    title = {
                        Text(
                            uiState.previewPath.substringAfterLast('/'),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = onClosePreview) { Text("Back") }
                    },
                    actions = {
                        uiState.entries.firstOrNull { it.relativePath == uiState.previewPath }?.let { entry ->
                            TextButton(onClick = { onOpenWith(entry) }) { Text("Open with") }
                        }
                    },
                )
            } else {
                CenterAlignedTopAppBar(
                    title = { Text("${distro.displayName} files") },
                    navigationIcon = {
                        TextButton(onClick = onNavigateUp) {
                            Text(if (uiState.path.isEmpty()) "Store" else "Up")
                        }
                    },
                    actions = {
                        if (mounts.isNotEmpty()) {
                            TextButton(onClick = { showMounts = true }) { Text("Links (${mounts.size})") }
                        }
                        TextButton(onClick = {
                            onClearOperationError()
                            showCreateDialog = true
                        }) { Text("New folder") }
                    },
                )
            }
        },
    ) { innerPadding ->
        when {
            uiState.previewPath != null -> PreviewContent(
                uiState = uiState,
                modifier = Modifier.padding(innerPadding),
            )
            uiState.isLoading -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Loading directory…")
            }
            uiState.error != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(uiState.error, color = MaterialTheme.colorScheme.error)
            }
            else -> DirectoryContent(
                path = uiState.path,
                entries = uiState.entries,
                onNavigateUp = onNavigateUp,
                onOpenEntry = onOpenEntry,
                operationError = uiState.operationError,
                onRename = { renameTarget = it },
                onDelete = { deleteTarget = it },
                onCopy = onCopy,
                onCut = onCut,
                onOpenWith = onOpenWith,
                clipboard = clipboard,
                onPaste = onPaste,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (showCreateDialog) {
        NameDialog(
            title = "Create folder",
            initialName = "",
            confirmLabel = "Create",
            onDismiss = { showCreateDialog = false },
            onConfirm = {
                showCreateDialog = false
                onCreateDirectory(it)
            },
        )
    }
    if (showMounts) {
        AlertDialog(
            onDismissRequest = { showMounts = false },
            title = { Text("Linked phone folders") },
            text = {
                Column {
                    mounts.forEach { mount ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mount.guestDirectory, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    mount.hostDirectory,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { onRemoveMount(mount) }) { Text("Remove") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMounts = false }) { Text("Done") } },
        )
    }
    renameTarget?.let { entry ->
        NameDialog(
            title = "Rename item",
            initialName = entry.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = {
                renameTarget = null
                onRename(entry, it)
            },
        )
    }
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${entry.name}?") },
            text = { Text("This permanently removes the item from the Linux distribution.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        onDelete(entry)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun DirectoryContent(
    path: String,
    entries: List<RootfsFileEntry>,
    onNavigateUp: () -> Unit,
    onOpenEntry: (RootfsFileEntry) -> Unit,
    operationError: String?,
    onRename: (RootfsFileEntry) -> Unit,
    onDelete: (RootfsFileEntry) -> Unit,
    onCopy: (RootfsFileEntry) -> Unit,
    onCut: (RootfsFileEntry) -> Unit,
    onOpenWith: (RootfsFileEntry) -> Unit,
    clipboard: ExplorerClipboard?,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (clipboard != null) {
            OutlinedButton(
                onClick = onPaste,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    if (clipboard.cut) "Move “${clipboard.name}” here" else "Paste “${clipboard.name}” here",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = if (path.isEmpty()) "/" else "/$path",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        HorizontalDivider()
        if (operationError != null) {
            Text(
                operationError,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(vertical = 4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (path.isNotEmpty()) {
                item(key = "parent") {
                    EntryRow(
                        name = "..",
                        details = "Parent directory",
                        enabled = true,
                        onClick = onNavigateUp,
                    )
                }
            }
            items(entries, key = { it.relativePath }) { entry ->
                EntryRow(
                    name = entry.name,
                    details = entryDetails(entry),
                    enabled = entry.type == RootfsEntryType.DIRECTORY ||
                        entry.type == RootfsEntryType.FILE,
                    onClick = { onOpenEntry(entry) },
                    onRename = if (entry.type == RootfsEntryType.SYMBOLIC_LINK ||
                        entry.type == RootfsEntryType.OTHER
                    ) {
                        null
                    } else {
                        { onRename(entry) }
                    },
                    onDelete = if (entry.type == RootfsEntryType.SYMBOLIC_LINK ||
                        entry.type == RootfsEntryType.OTHER
                    ) {
                        null
                    } else {
                        { onDelete(entry) }
                    },
                    onCopy = if (entry.type == RootfsEntryType.SYMBOLIC_LINK ||
                        entry.type == RootfsEntryType.OTHER
                    ) null else ({ onCopy(entry) }),
                    onCut = if (entry.type == RootfsEntryType.SYMBOLIC_LINK ||
                        entry.type == RootfsEntryType.OTHER
                    ) null else ({ onCut(entry) }),
                    onOpenWith = if (entry.type == RootfsEntryType.FILE) {
                        { onOpenWith(entry) }
                    } else null,
                )
            }
            if (entries.isEmpty() && path.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "This directory is empty.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EntryRow(
    name: String,
    details: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onCut: (() -> Unit)? = null,
    onOpenWith: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when {
                name == ".." -> "↑"
                details == "Directory" -> "▰"
                else -> "▱"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onRename != null && onDelete != null) {
            EntryActionsMenu(
                onRename = onRename,
                onDelete = onDelete,
                onCopy = onCopy,
                onCut = onCut,
                onOpenWith = onOpenWith,
            )
        }
    }
    HorizontalDivider(modifier = Modifier.padding(start = 52.dp))
}

@Composable
private fun EntryActionsMenu(
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopy: (() -> Unit)?,
    onCut: (() -> Unit)?,
    onOpenWith: (() -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = true }) { Text("More") }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        if (onCopy != null) {
            DropdownMenuItem(text = { Text("Copy") }, onClick = { expanded = false; onCopy() })
        }
        if (onCut != null) {
            DropdownMenuItem(text = { Text("Cut") }, onClick = { expanded = false; onCut() })
        }
        if (onOpenWith != null) {
            DropdownMenuItem(text = { Text("Open with…") }, onClick = { expanded = false; onOpenWith() })
        }
        DropdownMenuItem(
            text = { Text("Rename") },
            onClick = {
                expanded = false
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text("Delete") },
            onClick = {
                expanded = false
                onDelete()
            },
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable(title, initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name) },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PreviewContent(
    uiState: FileBrowserUiState,
    modifier: Modifier = Modifier,
) {
    when {
        uiState.previewError != null -> Text(
            uiState.previewError,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier.padding(16.dp),
        )
        uiState.previewText == null -> Column(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
        }
        else -> Text(
            text = uiState.previewText,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        )
    }
}

private fun entryDetails(entry: RootfsFileEntry): String = when (entry.type) {
    RootfsEntryType.DIRECTORY -> "Directory"
    RootfsEntryType.FILE -> "File · ${formatSize(entry.sizeBytes)}"
    RootfsEntryType.SYMBOLIC_LINK -> "Symbolic link · not followed"
    RootfsEntryType.OTHER -> "Special file · unavailable"
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

@Preview
@Composable
private fun FileBrowserPreview() {
    AslTheme {
        FileBrowserScreen(
            distro = DistroCatalog.alpine,
            uiState = FileBrowserUiState(
                isLoading = false,
                entries = listOf(
                    RootfsFileEntry("bin", "bin", RootfsEntryType.DIRECTORY, 0),
                    RootfsFileEntry("etc", "etc", RootfsEntryType.DIRECTORY, 0),
                    RootfsFileEntry("os-release", "etc/os-release", RootfsEntryType.FILE, 420),
                ),
            ),
            onNavigateUp = {},
            onOpenEntry = {},
            onClosePreview = {},
            onCreateDirectory = {},
            onRename = { _, _ -> },
            onDelete = {},
            onClearOperationError = {},
            clipboard = null,
            onCopy = {},
            onCut = {},
            onPaste = {},
            onOpenWith = {},
            onRefreshPreview = {},
            mounts = emptyList(),
            onRemoveMount = {},
        )
    }
}
