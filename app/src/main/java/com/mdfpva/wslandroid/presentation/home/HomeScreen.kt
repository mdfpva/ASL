package com.mdfpva.wslandroid.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mdfpva.wslandroid.R
import com.mdfpva.wslandroid.domain.model.DistroCatalog
import com.mdfpva.wslandroid.domain.model.InstallState
import com.mdfpva.wslandroid.domain.model.isInProgress
import com.mdfpva.wslandroid.presentation.theme.WslAndroidTheme
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onStartClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = uiState.installState
    val busy = state.isInProgress

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = stringResource(id = R.string.app_name)) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = DistroCatalog.alpine.displayName,
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Versão ${DistroCatalog.alpine.version} · arm64-v8a",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(32.dp))

            when (state) {
                is InstallState.Downloading -> ProgressSection(
                    progress = state.progress,
                    label = buildString {
                        append("A transferir rootfs… ")
                        append(formatBytes(state.bytesDownloaded))
                        if (state.totalBytes > 0) {
                            append(" / ")
                            append(formatBytes(state.totalBytes))
                        }
                    },
                )

                InstallState.Verifying -> ProgressSection(
                    progress = null,
                    label = "A verificar integridade (SHA256)…",
                )

                is InstallState.Extracting -> ProgressSection(
                    progress = state.progress,
                    label = "A extrair rootfs…" +
                        (state.progress?.let { " ${(it * 100).toInt()}%" } ?: ""),
                )

                is InstallState.Error -> Text(
                    text = state.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )

                InstallState.Ready -> Text(
                    text = "Alpine instalado e pronto a usar.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                InstallState.NotInstalled -> Text(
                    text = "O rootfs ainda não foi instalado. O download (~4 MB) é feito uma única vez.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onStartClick,
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Text(
                    text = when (state) {
                        is InstallState.Ready -> "Abrir terminal"
                        is InstallState.Error -> "Tentar novamente"
                        else -> "Iniciar Alpine"
                    },
                )
            }
        }
    }
}

@Composable
private fun ProgressSection(progress: Float?, label: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenNotInstalledPreview() {
    WslAndroidTheme {
        HomeScreen(uiState = HomeUiState(InstallState.NotInstalled), onStartClick = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenDownloadingPreview() {
    WslAndroidTheme {
        HomeScreen(
            uiState = HomeUiState(InstallState.Downloading(1_500_000L, 4_048_131L)),
            onStartClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenExtractingPreview() {
    WslAndroidTheme {
        HomeScreen(
            uiState = HomeUiState(InstallState.Extracting(0.42f)),
            onStartClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenErrorPreview() {
    WslAndroidTheme {
        HomeScreen(
            uiState = HomeUiState(InstallState.Error("Sem ligação à Internet. Verifica a rede.")),
            onStartClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenReadyPreview() {
    WslAndroidTheme {
        HomeScreen(uiState = HomeUiState(InstallState.Ready), onStartClick = {})
    }
}
