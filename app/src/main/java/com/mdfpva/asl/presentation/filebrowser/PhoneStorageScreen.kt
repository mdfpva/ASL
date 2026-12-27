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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdfpva.asl.data.repository.PhoneStorageEntry
import com.mdfpva.asl.data.repository.ExplorerClipboard
import com.mdfpva.asl.domain.model.Distro

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneStorageScreen(
    uiState: PhoneStorageUiState,
    onNavigateUp: () -> Unit,
    onOpenEntry: (PhoneStorageEntry) -> Unit,
    onClosePreview: () -> Unit,
    onCreateDirectory: (String) -> Unit,
    onRename: (PhoneStorageEntry, String) -> Unit,
    onDelete: (PhoneStorageEntry) -> Unit,
    onClearOperationError: () -> Unit,
    clipboard: ExplorerClipboard?,
    onCopy: (PhoneStorageEntry) -> Unit,
    onCut: (PhoneStorageEntry) -> Unit,
    onPaste: () -> Unit,
    onOpenWith: (PhoneStorageEntry) -> Unit,
    onEditWith: (PhoneStorageEntry) -> Unit,
    installedDistros: List<Distro>,
    onLinkFolder: (PhoneStorageEntry, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PhoneStorageEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<PhoneStorageEntry?>(null) }
    var linkTarget by remember { mutableStateOf<PhoneStorageEntry?>(null) }

    BackHandler(enabled = uiState.previewUri != null) { onClosePreview() }
    BackHandler(enabled = uiState.previewUri == null && uiState.path.size > 1) { onNavigateUp() }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (uiState.previewUri != null && uiState.previewName != null) {
                TopAppBar(
                    title = { Text(uiState.previewName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        TextButton(onClick = onClosePreview) { Text("Back") }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                onOpenWith(
                                    PhoneStorageEntry(
                                        uiState.previewUri,
                                        uiState.previewName,
                                        false,
                                        true,
                                        0L,
                                    ),
                                )
                            },
                        ) { Text("Open with") }
                        TextButton(
                            onClick = {
                                onEditWith(
                                    PhoneStorageEntry(
                                        uiState.previewUri,
                                        uiState.previewName,
                                        false,
                                        true,
                                        0L,
                                    ),
                                )
                            },
                        ) { Text("Edit with") }
                    },
                )
            } else {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            uiState.path.lastOrNull()?.name ?: uiState.rootName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = onNavigateUp) {
                            Text(if (uiState.path.size > 1) "Up" else "Files")
                        }
                    },
                    actions = {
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
            uiState.previewUri != null -> Preview(
                text = uiState.previewText,
                error = uiState.previewError,
                modifier = Modifier.padding(innerPadding),
            )
            uiState.isLoading -> Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Loading folder…")
            }
            uiState.error != null -> Text(
                uiState.error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            )
            else -> PhoneDirectory(
                uiState = uiState,
                onNavigateUp = onNavigateUp,
                onOpenEntry = onOpenEntry,
                operationError = uiState.operationError,
                onRename = { renameTarget = it },
                onDelete = { deleteTarget = it },
                onCopy = onCopy,
                onCut = onCut,
                onOpenWith = onOpenWith,
                onEditWith = onEditWith,
                onLinkFolder = { linkTarget = it },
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
            text = { Text("This permanently removes the item from the selected phone folder.") },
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
    linkTarget?.let { entry ->
        LinkFolderDialog(
            entry = entry,
            distros = installedDistros,
            onDismiss = { linkTarget = null },
            onConfirm = { distroId, guestPath ->
                linkTarget = null
                onLinkFolder(entry, distroId, guestPath)
            },
        )
    }
}

@Composable
private fun PhoneDirectory(
    uiState: PhoneStorageUiState,
    onNavigateUp: () -> Unit,
    onOpenEntry: (PhoneStorageEntry) -> Unit,
    operationError: String?,
    onRename: (PhoneStorageEntry) -> Unit,
    onDelete: (PhoneStorageEntry) -> Unit,
    onCopy: (PhoneStorageEntry) -> Unit,
    onCut: (PhoneStorageEntry) -> Unit,
    onOpenWith: (PhoneStorageEntry) -> Unit,
    onEditWith: (PhoneStorageEntry) -> Unit,
    onLinkFolder: (PhoneStorageEntry) -> Unit,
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
            text = uiState.path.joinToString("/") { it.name },
            style = MaterialTheme.typography.bodySmall,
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
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            if (uiState.path.size > 1) {
                item(key = "parent") {
                    PhoneEntryRow(
                        name = "..",
                        details = "Parent folder",
                        directory = true,
                        onClick = onNavigateUp,
                    )
                }
            }
            items(uiState.entries, key = { it.uri }) { entry ->
                PhoneEntryRow(
                    name = entry.name,
                    details = when {
                        entry.isDirectory -> "Folder"
                        entry.isFile -> "File · ${formatSize(entry.sizeBytes)}"
                        else -> "Item"
                    },
                    directory = entry.isDirectory,
                    onClick = { onOpenEntry(entry) },
                    onRename = { onRename(entry) },
                    onDelete = { onDelete(entry) },
                    onCopy = { onCopy(entry) },
                    onCut = { onCut(entry) },
                    onOpenWith = if (entry.isFile) ({ onOpenWith(entry) }) else null,
                    onEditWith = if (entry.isFile) ({ onEditWith(entry) }) else null,
                    onLinkFolder = if (entry.isDirectory && entry.uri.startsWith("file://")) {
                        { onLinkFolder(entry) }
                    } else null,
                )
            }
            if (uiState.entries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "This folder is empty.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneEntryRow(
    name: String,
    details: String,
    directory: Boolean,
    onClick: () -> Unit,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onCut: (() -> Unit)? = null,
    onOpenWith: (() -> Unit)? = null,
    onEditWith: (() -> Unit)? = null,
    onLinkFolder: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (directory) "▰" else "▱",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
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
            PhoneEntryActionsMenu(onRename, onDelete, onCopy, onCut, onOpenWith, onEditWith, onLinkFolder)
        }
    }
    HorizontalDivider(modifier = Modifier.padding(start = 52.dp))
}

@Composable
private fun PhoneEntryActionsMenu(
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopy: (() -> Unit)?,
    onCut: (() -> Unit)?,
    onOpenWith: (() -> Unit)?,
    onEditWith: (() -> Unit)?,
    onLinkFolder: (() -> Unit)?,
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
        if (onEditWith != null) {
            DropdownMenuItem(text = { Text("Edit with…") }, onClick = { expanded = false; onEditWith() })
        }
        if (onLinkFolder != null) {
            DropdownMenuItem(text = { Text("Link into Linux…") }, onClick = { expanded = false; onLinkFolder() })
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
private fun LinkFolderDialog(
    entry: PhoneStorageEntry,
    distros: List<Distro>,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var selectedDistro by remember(entry.uri) { mutableStateOf(distros.firstOrNull()) }
    var guestPath by rememberSaveable(entry.uri) {
        mutableStateOf("/mnt/shared/${entry.name}")
    }
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link folder into Linux") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This is a live PRoot bind mount: files stay in the phone folder and are visible at the Linux path. " +
                        "The link is saved for future terminal sessions.",
                )
                if (distros.isEmpty()) {
                    Text("Install a Linux distribution first.")
                } else {
                    TextButton(onClick = { expanded = true }) {
                        Text(selectedDistro?.displayName ?: "Choose distribution")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        distros.forEach { distro ->
                            DropdownMenuItem(
                                text = { Text(distro.displayName) },
                                onClick = {
                                    selectedDistro = distro
                                    expanded = false
                                },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = guestPath,
                        onValueChange = { guestPath = it },
                        label = { Text("Path inside Linux") },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedDistro != null && guestPath.isNotBlank(),
                onClick = {
                    selectedDistro?.let { onConfirm(it.id, guestPath) }
                },
            ) { Text("Link folder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Preview(
    text: String?,
    error: String?,
    modifier: Modifier = Modifier,
) {
    when {
        error != null -> Text(error, color = MaterialTheme.colorScheme.error, modifier = modifier.padding(16.dp))
        text == null -> Column(
            modifier = modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { CircularProgressIndicator() }
        else -> Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}
