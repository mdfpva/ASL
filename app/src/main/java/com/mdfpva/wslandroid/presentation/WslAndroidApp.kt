package com.mdfpva.wslandroid.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mdfpva.wslandroid.AppContainer
import com.mdfpva.wslandroid.domain.model.DistroCatalog
import com.mdfpva.wslandroid.presentation.distrostore.DistroStoreScreen
import com.mdfpva.wslandroid.presentation.distrostore.DistroStoreViewModel
import com.mdfpva.wslandroid.presentation.terminal.TerminalScreen
import com.mdfpva.wslandroid.presentation.terminal.TerminalViewModel

private object Routes {
    const val STORE = "store"
    const val TERMINAL = "terminal/{distroId}"
    const val TERMINAL_ARG = "distroId"

    fun terminal(distroId: String): String = "terminal/$distroId"
}

@Composable
fun WslAndroidApp(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.STORE,
        modifier = modifier,
    ) {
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
            )
        }
    }
}
