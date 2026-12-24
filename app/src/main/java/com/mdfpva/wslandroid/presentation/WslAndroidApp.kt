package com.mdfpva.wslandroid.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mdfpva.wslandroid.AppContainer
import com.mdfpva.wslandroid.presentation.home.HomeScreen
import com.mdfpva.wslandroid.presentation.home.HomeViewModel
import com.mdfpva.wslandroid.presentation.terminal.TerminalScreen
import com.mdfpva.wslandroid.presentation.terminal.TerminalViewModel

private object Routes {
    const val HOME = "home"
    const val TERMINAL = "terminal"
}

@Composable
fun WslAndroidApp(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier,
    ) {
        composable(Routes.HOME) {
            val homeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.factory(container.distroRepository),
            )
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(homeViewModel) {
                homeViewModel.events.collect { event ->
                    if (event is HomeViewModel.HomeEvent.OpenTerminal) {
                        navController.navigate(Routes.TERMINAL) { launchSingleTop = true }
                    }
                }
            }

            HomeScreen(
                uiState = uiState,
                onStartClick = homeViewModel::onStartClicked,
            )
        }

        composable(Routes.TERMINAL) {
            val terminalViewModel: TerminalViewModel = viewModel(
                factory = TerminalViewModel.factory(container),
            )
            val uiState by terminalViewModel.uiState.collectAsStateWithLifecycle()

            TerminalScreen(
                uiState = uiState,
                onSend = terminalViewModel::sendInput,
                onCtrlC = terminalViewModel::sendCtrlC,
                onTab = terminalViewModel::sendTab,
                onEscape = terminalViewModel::sendEscape,
                onResize = terminalViewModel::resize,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
