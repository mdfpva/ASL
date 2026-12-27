package com.mdfpva.asl.presentation.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mdfpva.asl.core.network.PortForwardExposure
import com.mdfpva.asl.core.network.PortForwardRule

@Composable
fun PortForwardDialog(
    rules: List<PortForwardRule>,
    error: String?,
    onDismiss: () -> Unit,
    onStart: (guestPort: Int, hostPort: Int, exposure: PortForwardExposure) -> Unit,
    onStop: (id: String) -> Unit,
    onClearError: () -> Unit,
) {
    var guestPortText by rememberSaveable { mutableStateOf("8080") }
    var hostPortText by rememberSaveable { mutableStateOf("8081") }
    var exposure by rememberSaveable { mutableStateOf(PortForwardExposure.LOCAL_ONLY) }
    val guestPort = guestPortText.toIntOrNull()
    val hostPort = hostPortText.toIntOrNull()
    val canStart = guestPort != null &&
        guestPort in 1..65535 &&
        hostPort != null &&
        hostPort in 1..65535 &&
        guestPort != hostPort

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("TCP port forwarding") },
        text = {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Forward a service running in Linux to a port on Android. " +
                        "For example, Linux 8080 → Android 8081.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PortField(
                    label = "Linux service port",
                    value = guestPortText,
                    onValueChange = {
                        guestPortText = it.filter(Char::isDigit).take(5)
                        onClearError()
                    },
                )
                PortField(
                    label = "Android listening port",
                    value = hostPortText,
                    onValueChange = {
                        hostPortText = it.filter(Char::isDigit).take(5)
                        onClearError()
                    },
                )
                Text("Access", style = MaterialTheme.typography.titleSmall)
                ExposureOption(
                    selected = exposure == PortForwardExposure.LOCAL_ONLY,
                    title = "This device only",
                    subtitle = "Listen on 127.0.0.1; other devices cannot connect.",
                    onClick = {
                        exposure = PortForwardExposure.LOCAL_ONLY
                        onClearError()
                    },
                )
                ExposureOption(
                    selected = exposure == PortForwardExposure.LOCAL_NETWORK,
                    title = "Local network (LAN)",
                    subtitle = "Listen on all interfaces. Other devices on your network may connect.",
                    onClick = {
                        exposure = PortForwardExposure.LOCAL_NETWORK
                        onClearError()
                    },
                )
                if (exposure == PortForwardExposure.LOCAL_NETWORK) {
                    Text(
                        "Only expose services on a trusted network. Use the phone's Wi-Fi IP " +
                            "and the Android listening port from another device.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (error != null) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (rules.isNotEmpty()) {
                    Text(
                        "Active forwards",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    rules.forEach { rule ->
                        ActiveForwardRow(rule = rule, onStop = { onStop(rule.id) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canStart,
                onClick = {
                    onStart(
                        requireNotNull(guestPort),
                        requireNotNull(hostPort),
                        exposure,
                    )
                },
            ) { Text("Start forward") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun PortField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ExposureOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ActiveForwardRow(
    rule: PortForwardRule,
    onStop: () -> Unit,
) {
    val address = if (rule.exposure == PortForwardExposure.LOCAL_ONLY) {
        "localhost:${rule.hostPort}"
    } else {
        "LAN:${rule.hostPort}"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "$address → Linux:${rule.guestPort}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (rule.exposure == PortForwardExposure.LOCAL_ONLY) {
                    "Device only"
                } else {
                    "Accessible from the local network"
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = onStop) { Text("Stop") }
    }
}
