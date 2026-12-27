package com.mdfpva.asl.presentation

import android.net.Uri
import android.content.Context
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.core.file.looksLikeUtf8Text
import com.mdfpva.asl.core.file.mimeLookupExtension
import com.mdfpva.asl.presentation.filebrowser.FileBrowserScreen
import com.mdfpva.asl.presentation.filebrowser.FileBrowserViewModel
import com.mdfpva.asl.presentation.filebrowser.ExplorerHomeScreen
import com.mdfpva.asl.presentation.filebrowser.ExplorerHomeViewModel
import com.mdfpva.asl.presentation.filebrowser.PhoneStorageScreen
import com.mdfpva.asl.presentation.filebrowser.PhoneStorageViewModel
import com.mdfpva.asl.presentation.distrostore.DistroStoreScreen
import com.mdfpva.asl.presentation.distrostore.DistroStoreViewModel
import com.mdfpva.asl.presentation.terminal.TerminalScreen
import com.mdfpva.asl.presentation.terminal.TerminalViewModel

private object Routes {
    const val STORE = "store"
    const val EXPLORER = "explorer"
    const val TERMINAL = "terminal/{distroId}"
    const val FILES = "files/{distroId}"
    const val TERMINAL_ARG = "distroId"
    const val PHONE_FILES = "phone-files/{treeUri}"
    const val TREE_URI_ARG = "treeUri"

    fun terminal(distroId: String): String = "terminal/$distroId"
    fun files(distroId: String): String = "files/$distroId"
    fun phoneFiles(treeUri: String): String = "phone-files/${Uri.encode(treeUri)}"
}

@Composable
fun AslApp(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.EXPLORER,
        modifier = modifier,
    ) {
        composable(Routes.EXPLORER) {
            val explorerViewModel: ExplorerHomeViewModel = viewModel(
                factory = ExplorerHomeViewModel.factory(container),
            )
            val uiState by explorerViewModel.uiState.collectAsStateWithLifecycle()

            ExplorerHomeScreen(
                uiState = uiState,
                onAddPhoneFolder = explorerViewModel::addPhoneFolder,
                onRemovePhoneFolder = explorerViewModel::removePhoneFolder,
                onOpenPhoneFolder = { folder ->
                    navController.navigate(Routes.phoneFiles(folder.uri)) { launchSingleTop = true }
                },
                onOpenDistro = { distro ->
                    navController.navigate(Routes.files(distro.id)) { launchSingleTop = true }
                },
                onOpenTerminal = { distro ->
                    navController.navigate(Routes.terminal(distro.id)) { launchSingleTop = true }
                },
                onOpenStore = {
                    navController.navigate(Routes.STORE) { launchSingleTop = true }
                },
                onRefresh = explorerViewModel::refresh,
            )
        }

        composable(Routes.STORE) {
            val storeViewModel: DistroStoreViewModel = viewModel(
                factory = DistroStoreViewModel.factory(container.distroRepository),
            )
            val uiState by storeViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(storeViewModel) {
                storeViewModel.events.collect { event ->
                    when (event) {
                        is DistroStoreViewModel.StoreEvent.OpenTerminal -> {
                            navController.navigate(Routes.terminal(event.distroId)) {
                                launchSingleTop = true
                            }
                        }
                    }
                }
            }

            DistroStoreScreen(
                uiState = uiState,
                onInstallClick = storeViewModel::onInstallClick,
                onOpenTerminalClick = { distroId ->
                    navController.navigate(Routes.terminal(distroId)) { launchSingleTop = true }
                },
                onUninstallClick = storeViewModel::onUninstallClick,
                onBrowseFilesClick = { distroId ->
                    navController.navigate(Routes.files(distroId)) { launchSingleTop = true }
                },
            )
        }

        composable(
            route = Routes.TERMINAL,
            arguments = listOf(
                navArgument(Routes.TERMINAL_ARG) { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val distroId = backStackEntry.arguments?.getString(Routes.TERMINAL_ARG)
            val distro = distroId?.let { DistroCatalog.byId(it) } ?: DistroCatalog.alpine
            val terminalViewModel: TerminalViewModel = viewModel(
                factory = TerminalViewModel.factory(container, distro),
            )
            val uiState by terminalViewModel.uiState.collectAsStateWithLifecycle()

            TerminalScreen(
                uiState = uiState,
                onSend = terminalViewModel::sendInput,
                onCtrlC = terminalViewModel::sendCtrlC,
                onTab = terminalViewModel::sendTab,
                onEscape = terminalViewModel::sendEscape,
                onResize = terminalViewModel::resize,
                onStartPortForward = terminalViewModel::startPortForward,
                onStopPortForward = terminalViewModel::stopPortForward,
                onClearPortForwardError = terminalViewModel::clearPortForwardError,
            )
        }

        composable(
            route = Routes.FILES,
            arguments = listOf(
                navArgument(Routes.TERMINAL_ARG) { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val distroId = backStackEntry.arguments?.getString(Routes.TERMINAL_ARG)
            val distro = distroId?.let { DistroCatalog.byId(it) } ?: DistroCatalog.alpine
            val context = LocalContext.current
            val fileBrowserViewModel: FileBrowserViewModel = viewModel(
                factory = FileBrowserViewModel.factory(
                    container.distroRepository.rootfsDir(distro),
                    distro.id,
                    container.explorerFileOperations,
                ),
            )
            val uiState by fileBrowserViewModel.uiState.collectAsStateWithLifecycle()
            val clipboard by container.explorerFileOperations.clipboard.collectAsStateWithLifecycle()
            var mountRevision by remember { mutableIntStateOf(0) }
            val mounts = remember(container, distro.id, mountRevision) {
                container.distroFolderMountRepository.forDistro(distro.id)
            }

            FileBrowserScreen(
                distro = distro,
                uiState = uiState,
                onNavigateUp = {
                    when {
                        uiState.previewPath != null -> fileBrowserViewModel.closePreview()
                        uiState.path.isNotEmpty() -> fileBrowserViewModel.navigateUp()
                        else -> navController.popBackStack()
                    }
                },
                onOpenEntry = fileBrowserViewModel::openEntry,
                onOpenWith = { entry ->
                    val root = container.distroRepository.rootfsDir(distro).canonicalFile
                    val target = java.io.File(root, entry.relativePath).canonicalFile
                    if (target != root && target.toPath().startsWith(root.toPath()) && target.isFile) {
                        openWith(
                            context,
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                target,
                            ),
                            target.name,
                        )
                    }
                },
                onEditWith = { entry ->
                    val root = container.distroRepository.rootfsDir(distro).canonicalFile
                    val target = java.io.File(root, entry.relativePath).canonicalFile
                    if (target != root && target.toPath().startsWith(root.toPath()) && target.isFile) {
                        openWith(
                            context,
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                target,
                            ),
                            target.name,
                            edit = true,
                        )
                    }
                },
                mounts = mounts,
                onRemoveMount = { mount ->
                    container.distroFolderMountRepository.remove(mount)
                    mountRevision++
                },
                onClosePreview = fileBrowserViewModel::closePreview,
                onCreateDirectory = fileBrowserViewModel::createDirectory,
                onRename = fileBrowserViewModel::rename,
                onDelete = fileBrowserViewModel::delete,
                onClearOperationError = fileBrowserViewModel::clearOperationError,
                clipboard = clipboard,
                onCopy = fileBrowserViewModel::copy,
                onCut = fileBrowserViewModel::cut,
                onPaste = fileBrowserViewModel::paste,
            )
        }

        composable(
            route = Routes.PHONE_FILES,
            arguments = listOf(
                navArgument(Routes.TREE_URI_ARG) { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val treeUri = backStackEntry.arguments?.getString(Routes.TREE_URI_ARG).orEmpty()
            val root = container.phoneStorageRepository.rootInfo(treeUri)
            if (root == null) {
                SharedStorageUnavailableScreen {
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.EXPLORER) {
                            popUpTo(Routes.EXPLORER) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            } else {
                val phoneViewModel: PhoneStorageViewModel = viewModel(
                    factory = PhoneStorageViewModel.factory(
                        container.phoneStorageRepository,
                        root,
                        container.explorerFileOperations,
                        container.distroFolderMountRepository,
                    ),
                )
                val context = LocalContext.current
                val uiState by phoneViewModel.uiState.collectAsStateWithLifecycle()
                val clipboard by container.explorerFileOperations.clipboard.collectAsStateWithLifecycle()
                val installedDistros = remember(container) {
                    DistroCatalog.all.filter(container.distroRepository::isInstalled)
                }
                PhoneStorageScreen(
                    uiState = uiState,
                    onNavigateUp = {
                        if (uiState.path.size > 1) {
                            phoneViewModel.navigateUp()
                        } else {
                            navController.popBackStack()
                        }
                    },
                    onOpenEntry = phoneViewModel::openEntry,
                    onOpenWith = { entry ->
                        val fileUri = Uri.parse(entry.uri)
                        val safeUri = if (fileUri.scheme == "file") {
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                java.io.File(fileUri.path.orEmpty()),
                            )
                        } else fileUri
                        openWith(context, safeUri, entry.name)
                    },
                    onEditWith = { entry ->
                        val fileUri = Uri.parse(entry.uri)
                        val safeUri = if (fileUri.scheme == "file") {
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                java.io.File(fileUri.path.orEmpty()),
                            )
                        } else fileUri
                        openWith(context, safeUri, entry.name, edit = true)
                    },
                    installedDistros = installedDistros,
                    onLinkFolder = phoneViewModel::linkFolder,
                    onClosePreview = phoneViewModel::closePreview,
                    onCreateDirectory = phoneViewModel::createDirectory,
                    onRename = phoneViewModel::rename,
                    onDelete = phoneViewModel::delete,
                    onClearOperationError = phoneViewModel::clearOperationError,
                    clipboard = clipboard,
                    onCopy = phoneViewModel::copy,
                    onCut = phoneViewModel::cut,
                    onPaste = phoneViewModel::paste,
                )
            }
        }
    }
}

private fun openWith(context: Context, uri: Uri, displayName: String, edit: Boolean = false) {
    val providerType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        ?.takeUnless { it == "application/octet-stream" }
    val extensionType = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(mimeLookupExtension(displayName))
        ?.takeUnless { it == "application/octet-stream" }
    val resolvedMimeType = providerType ?: extensionType ?: if (isUtf8Text(context, uri)) {
        "text/plain"
    } else {
        "*/*"
    }
    val intent = Intent(if (edit) Intent.ACTION_EDIT else Intent.ACTION_VIEW)
        .setDataAndType(uri, resolvedMimeType)
        .addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                if (edit) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0,
        )
    intent.clipData = ClipData.newUri(context.contentResolver, displayName, uri)
    val uniqueTargets = context.packageManager
        .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .distinctBy { it.activityInfo?.packageName }
        .mapNotNull { resolveInfo ->
            resolveInfo.activityInfo?.let { activity ->
                Intent(intent).setComponent(ComponentName(activity.packageName, activity.name))
            }
        }
    val chooser = if (uniqueTargets.isEmpty()) {
        Intent.createChooser(intent, "Open with")
    } else {
        Intent.createChooser(uniqueTargets.first(), "Open with").apply {
            if (uniqueTargets.size > 1) {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, uniqueTargets.drop(1).toTypedArray())
            }
        }
    }
    chooser.addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (edit) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0,
    )
    chooser.clipData = intent.clipData
    runCatching { context.startActivity(chooser) }
        .onFailure {
            Toast.makeText(context, "No app can open this file.", Toast.LENGTH_SHORT).show()
        }
}

private fun isUtf8Text(context: Context, uri: Uri): Boolean {
    val sample = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(8 * 1024)
            val count = input.read(buffer)
            if (count <= 0) ByteArray(0) else buffer.copyOf(count)
        }
    }.getOrNull() ?: return false
    return looksLikeUtf8Text(sample)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedStorageUnavailableScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage unavailable") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("ASL can’t open this storage location. Its permission may have been revoked or the volume may be unavailable.")
            TextButton(onClick = onBack) { Text("Return to files") }
        }
    }
}
