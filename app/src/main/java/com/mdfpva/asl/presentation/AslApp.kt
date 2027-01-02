package com.mdfpva.asl.presentation

import android.Manifest
import android.net.Uri
import android.content.Context
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mdfpva.asl.AppContainer
import com.mdfpva.asl.R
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
import com.mdfpva.asl.presentation.terminal.TerminalBackgroundService
import com.mdfpva.asl.presentation.terminal.TerminalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object Routes {
    const val STORE = "store"
    const val EXPLORER = "explorer"
    const val TERMINAL = "terminal/{distroId}"
    const val FILES = "files/{distroId}"
    const val TERMINAL_ARG = "distroId"
    const val PHONE_FILES = "phone-files/{treeUri}?rootName={rootName}"
    const val TREE_URI_ARG = "treeUri"
    const val PHONE_ROOT_NAME_ARG = "rootName"

    fun terminal(distroId: String): String = "terminal/$distroId"
    fun files(distroId: String): String = "files/$distroId"
    fun phoneFiles(treeUri: String, rootName: String): String =
        "phone-files/${Uri.encode(treeUri)}?rootName=${Uri.encode(rootName)}"
}

internal enum class TerminalNavigationAction {
    STAY,
    REPLACE,
    OPEN,
}

internal fun terminalNavigationAction(
    currentRoute: String?,
    currentDistroId: String?,
    requestedDistroId: String,
): TerminalNavigationAction = when {
    currentRoute != Routes.TERMINAL -> TerminalNavigationAction.OPEN
    currentDistroId == requestedDistroId -> TerminalNavigationAction.STAY
    else -> TerminalNavigationAction.REPLACE
}

private fun NavHostController.navigateToTerminal(distroId: String) {
    val currentEntry = currentBackStackEntry
    when (
        terminalNavigationAction(
            currentRoute = currentEntry?.destination?.route,
            currentDistroId = currentEntry?.arguments?.getString(Routes.TERMINAL_ARG),
            requestedDistroId = distroId,
        )
    ) {
        TerminalNavigationAction.STAY -> Unit
        TerminalNavigationAction.REPLACE -> navigate(Routes.terminal(distroId)) {
            popUpTo(requireNotNull(currentEntry).destination.id) { inclusive = true }
        }
        TerminalNavigationAction.OPEN -> navigate(Routes.terminal(distroId)) {
            launchSingleTop = true
        }
    }
}

@Composable
fun AslApp(
    container: AppContainer,
    terminalNavigationRequest: kotlinx.coroutines.flow.StateFlow<String?>,
    onTerminalNavigationHandled: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val requestedTerminalDistro by terminalNavigationRequest.collectAsStateWithLifecycle()
    LaunchedEffect(requestedTerminalDistro) {
        val distroId = requestedTerminalDistro ?: return@LaunchedEffect
        val exists = withContext(Dispatchers.IO) {
            container.distroRepository.distroForInstance(distroId) != null
        }
        if (exists) {
            navController.navigateToTerminal(distroId)
        }
        onTerminalNavigationHandled(distroId)
    }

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
                    navController.navigate(Routes.phoneFiles(folder.uri, folder.name)) { launchSingleTop = true }
                },
                onOpenDistro = { distro ->
                    navController.navigate(Routes.files(distro.id)) { launchSingleTop = true }
                },
                onOpenTerminal = { distro ->
                    navController.navigateToTerminal(distro.id)
                },
                onOpenStore = {
                    navController.navigate(Routes.STORE) { launchSingleTop = true }
                },
                onRefresh = explorerViewModel::refresh,
            )
        }

        composable(Routes.STORE) {
            val context = LocalContext.current
            val storeViewModel: DistroStoreViewModel = viewModel(
                factory = DistroStoreViewModel.factory(
                    repository = container.distroRepository,
                    storageAccess = container.distroStorageAccessRepository,
                    beforeDeleteInstance = { instanceId ->
                        TerminalBackgroundService.stopSessionForDeletion(
                            context.applicationContext,
                            instanceId,
                        )
                    },
                    onInstanceDeleted = { instanceId ->
                        container.distroFolderMountRepository.removeForDistro(instanceId)
                        container.distroStorageAccessRepository.removeForInstance(instanceId)
                    },
                ),
            )
            val uiState by storeViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(storeViewModel) {
                storeViewModel.events.collect { event ->
                    when (event) {
                        is DistroStoreViewModel.StoreEvent.OpenTerminal -> {
                            navController.navigateToTerminal(event.distroId)
                        }
                    }
                }
            }

            DistroStoreScreen(
                uiState = uiState,
                onCreateInstance = storeViewModel::onCreateInstance,
                onInstallClick = storeViewModel::onInstallClick,
                onOpenTerminalClick = { distroId ->
                    navController.navigateToTerminal(distroId)
                },
                onRenameInstance = storeViewModel::onRenameInstance,
                onUninstallClick = storeViewModel::onDeleteInstance,
                onSetSharedStorageEnabled = storeViewModel::onSetSharedStorageEnabled,
                onRefresh = storeViewModel::refresh,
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
            val distro = distroId?.let(container.distroRepository::distroForInstance)
            if (distro == null) {
                MissingDistroScreen(onBack = { navController.popBackStack() })
            } else {
                val context = LocalContext.current
                val terminalViewModel: TerminalViewModel = viewModel(
                    key = "terminal:${distro.id}",
                    factory = TerminalViewModel.factory(context.applicationContext, distro),
                )
                val uiState by terminalViewModel.uiState.collectAsStateWithLifecycle()
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) {
                        terminalViewModel.setKeepInBackground(true)
                    } else {
                        Toast.makeText(
                            context,
                            "Allow notifications to keep the terminal running in background.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }

                TerminalScreen(
                    uiState = uiState,
                    onSend = terminalViewModel::sendInput,
                    onCtrlC = terminalViewModel::sendCtrlC,
                    onTab = terminalViewModel::sendTab,
                    onEscape = terminalViewModel::sendEscape,
                    onResize = terminalViewModel::resize,
                    onClear = terminalViewModel::clearTerminal,
                    onRestart = terminalViewModel::restart,
                    onStartPortForward = terminalViewModel::startPortForward,
                    onStopPortForward = terminalViewModel::stopPortForward,
                    onClearPortForwardError = terminalViewModel::clearPortForwardError,
                    onSetKeepInBackground = { enabled ->
                        if (!enabled) {
                            terminalViewModel.setKeepInBackground(false)
                        } else if (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            terminalViewModel.setKeepInBackground(true)
                        }
                    },
                )
            }
        }

        composable(
            route = Routes.FILES,
            arguments = listOf(
                navArgument(Routes.TERMINAL_ARG) { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val distroId = backStackEntry.arguments?.getString(Routes.TERMINAL_ARG)
            val distro = distroId?.let(container.distroRepository::distroForInstance)
            if (distro == null) {
                MissingDistroScreen(onBack = { navController.popBackStack() })
            } else {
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
                    onRefreshPreview = fileBrowserViewModel::refreshPreview,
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
        }

        composable(
            route = Routes.PHONE_FILES,
            arguments = listOf(
                navArgument(Routes.TREE_URI_ARG) { type = NavType.StringType },
                navArgument(Routes.PHONE_ROOT_NAME_ARG) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val treeUri = backStackEntry.arguments?.getString(Routes.TREE_URI_ARG).orEmpty()
            val rootName = backStackEntry.arguments?.getString(Routes.PHONE_ROOT_NAME_ARG)
            val root = container.phoneStorageRepository.rootInfo(treeUri)
                ?.let { resolved -> rootName?.let { resolved.copy(name = it) } ?: resolved }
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
                    container.distroRepository.installedDistros()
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
                    onRefreshPreview = phoneViewModel::refreshPreview,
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

private fun openWith(context: Context, uri: Uri, displayName: String) {
    if (displayName.endsWith(".apk", ignoreCase = true)) {
        if (!context.resources.getBoolean(R.bool.feature_apk_handoff)) {
            Toast.makeText(
                context,
                "Installing APKs from the file manager is not available in this build.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                context,
                "Allow ASL to install APKs, then return and tap the APK again.",
                Toast.LENGTH_LONG,
            ).show()
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            }.onFailure {
                Toast.makeText(context, "Could not open Android install settings.", Toast.LENGTH_LONG).show()
            }
            return
        }
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        installIntent.clipData = ClipData.newUri(context.contentResolver, displayName, uri)
        runCatching { context.startActivity(installIntent) }
            .onFailure {
                Toast.makeText(context, "Android could not start the package installer.", Toast.LENGTH_SHORT).show()
            }
        return
    }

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
    val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val candidateIntents = listOf(Intent.ACTION_EDIT, Intent.ACTION_VIEW).flatMap { action ->
        Intent(action)
            .setDataAndType(uri, resolvedMimeType)
            .addFlags(grantFlags)
            .also {
                it.clipData = ClipData.newUri(context.contentResolver, displayName, uri)
            }
            .let { queryIntent ->
                context.packageManager
                    .queryIntentActivities(queryIntent, PackageManager.MATCH_DEFAULT_ONLY)
                    .mapNotNull { resolveInfo ->
                        resolveInfo.activityInfo?.let { activity ->
                            Intent(queryIntent).setComponent(
                                ComponentName(activity.packageName, activity.name),
                            )
                        }
                    }
            }
    }
    // Prefer a package's EDIT handler, but retain VIEW-only apps in the same chooser.
    val uniqueTargets = candidateIntents.distinctBy { it.component?.packageName }
    val fallbackIntent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, resolvedMimeType)
        .addFlags(grantFlags)
        .apply { clipData = ClipData.newUri(context.contentResolver, displayName, uri) }
    val chooser = if (uniqueTargets.isEmpty()) {
        Intent.createChooser(fallbackIntent, "Open with")
    } else {
        Intent.createChooser(uniqueTargets.first(), "Open with").apply {
            if (uniqueTargets.size > 1) {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, uniqueTargets.drop(1).toTypedArray())
            }
        }
    }
    chooser.addFlags(grantFlags)
    chooser.clipData = ClipData.newUri(context.contentResolver, displayName, uri)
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
private fun MissingDistroScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Linux installation unavailable") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("This Linux installation no longer exists. Return to ASL Files and choose another one.")
            TextButton(onClick = onBack) { Text("Return") }
        }
    }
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
