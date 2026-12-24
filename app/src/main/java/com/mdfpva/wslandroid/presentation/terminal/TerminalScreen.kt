package com.mdfpva.wslandroid.presentation.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mdfpva.wslandroid.domain.model.DistroCatalog
import com.mdfpva.wslandroid.presentation.theme.WslAndroidTheme

private val TerminalBackground = Color(0xFF0D1117)
private val TerminalForeground = Color(0xFFE6EDF3)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    uiState: TerminalUiState,
    onSend: (String) -> Unit,
    onCtrlC: () -> Unit,
    onTab: () -> Unit,
    onEscape: () -> Unit,
    onResize: (rows: Int, cols: Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    val displayText = remember(uiState.text, uiState.isRunning, uiState.exitCode, uiState.error) {
        buildString {
            append(uiState.text)
            when {
                uiState.error != null -> append("\n[Erro] ${uiState.error}")
                !uiState.isRunning -> {
                    append("\n[Processo terminado")
                    uiState.exitCode?.let { append(" — código $it") }
                    append("]")
                }
            }
        }
    }

    LaunchedEffect(displayText) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = "${DistroCatalog.alpine.displayName} ${DistroCatalog.alpine.version}") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(text = "Voltar") }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(TerminalBackground)
                    .onSizeChanged { size ->
                        val cols = with(density) { (size.width / 7.2.dp.toPx()).toInt() }
                            .coerceAtLeast(20)
                        val rows = with(density) { (size.height / 17.sp.toPx()).toInt() }
                            .coerceAtLeast(5)
                        onResize(rows, cols)
                    }
                    .padding(8.dp),
            ) {
                Text(
                    text = displayText,
                    color = TerminalForeground,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                OutlinedButton(
                    onClick = onCtrlC,
                    enabled = uiState.isRunning,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text(text = "Ctrl+C") }
                OutlinedButton(
                    onClick = onTab,
                    enabled = uiState.isRunning,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text(text = "Tab") }
                OutlinedButton(
                    onClick = onEscape,
                    enabled = uiState.isRunning,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text(text = "Esc") }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    enabled = uiState.isRunning,
                    placeholder = { Text(text = "Comando…") },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                    ),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Send,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (uiState.isRunning) {
                                onSend(input + "\r")
                                input = ""
                            }
                        },
                    ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSend(input + "\r")
                        input = ""
                    },
                    enabled = uiState.isRunning,
                ) { Text(text = "Enviar") }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D1117)
@Composable
private fun TerminalScreenPreview() {
    WslAndroidTheme {
        TerminalScreen(
            uiState = TerminalUiState(
                text = "Welcome to Alpine Linux 3.25.1\n" +
                    "alpine:~# uname -a\n" +
                    "Linux alpine 5.4.274-qgki-g2a1719c964bd #1 SMP PREEMPT aarch64 Linux\n" +
                    "alpine:~# ",
            ),
            onSend = {},
            onCtrlC = {},
            onTab = {},
            onEscape = {},
            onResize = { _, _ -> },
            onBack = {},
        )
    }
}
