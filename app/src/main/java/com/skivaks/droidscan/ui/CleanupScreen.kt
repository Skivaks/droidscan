package com.skivaks.droidscan.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.skivaks.droidscan.ExportFormat
import com.skivaks.droidscan.ScanViewModel
import kotlin.math.roundToInt

@Composable
fun CleanupScreen(vm: ScanViewModel) {
    val mesh = vm.workingMesh
    val context = LocalContext.current
    var showExport by remember { mutableStateOf(false) }
    var scanName by remember { mutableStateOf("") }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text("Cleanup & Export", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Mesh: ${mesh?.vertexCount ?: 0} vertices, ${mesh?.faceCount ?: 0} faces")
                    if (vm.processing) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(vm.progressStage, style = MaterialTheme.typography.bodySmall)
                    }
                    vm.error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text("Error: $it", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Text("Smoothing (Laplacian)", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = vm.cleanupParams.smoothingIterations.toFloat(),
                    onValueChange = {
                        vm.cleanupParams = vm.cleanupParams.copy(smoothingIterations = it.roundToInt())
                    },
                    valueRange = 0f..5f,
                    steps = 4,
                    modifier = Modifier.weight(1f),
                )
                Text("${vm.cleanupParams.smoothingIterations}×")
            }

            Text("Simplify (target faces)", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = vm.cleanupParams.decimateTargetPercent.toFloat(),
                    onValueChange = {
                        vm.cleanupParams = vm.cleanupParams.copy(decimateTargetPercent = it.roundToInt())
                    },
                    valueRange = 10f..100f,
                    steps = 17,
                    modifier = Modifier.weight(1f),
                )
                Text("${vm.cleanupParams.decimateTargetPercent}%")
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = vm.cleanupParams.removeSmallComponents,
                    onCheckedChange = {
                        vm.cleanupParams = vm.cleanupParams.copy(removeSmallComponents = it)
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text("Remove stray components")
            }
            if (vm.cleanupParams.removeSmallComponents) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = vm.cleanupParams.minComponentFaces.toFloat(),
                        onValueChange = {
                            vm.cleanupParams = vm.cleanupParams.copy(minComponentFaces = (it / 50f).roundToInt() * 50)
                        },
                        valueRange = 50f..1000f,
                        modifier = Modifier.weight(1f),
                    )
                    Text("≥ ${vm.cleanupParams.minComponentFaces} faces")
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = vm.cleanupParams.fillHoles,
                    onCheckedChange = { vm.cleanupParams = vm.cleanupParams.copy(fillHoles = it) },
                )
                Spacer(Modifier.width(8.dp))
                Text("Fill small holes")
            }
            if (vm.cleanupParams.fillHoles) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = vm.cleanupParams.maxHoleLoop.toFloat(),
                        onValueChange = {
                            vm.cleanupParams = vm.cleanupParams.copy(maxHoleLoop = it.roundToInt())
                        },
                        valueRange = 3f..64f,
                        modifier = Modifier.weight(1f),
                    )
                    Text("≤ ${vm.cleanupParams.maxHoleLoop} edges")
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { vm.applyCleanup() }, modifier = Modifier.weight(1f)) {
                    Text("Apply cleanup")
                }
                OutlinedButton(onClick = { vm.resetCleanupParams() }, modifier = Modifier.weight(1f)) {
                    Text("Reset")
                }
            }
            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = scanName,
                onValueChange = { scanName = it },
                label = { Text("Scan name") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        vm.saveScan(scanName)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save to library") }
                OutlinedButton(onClick = { showExport = true }, modifier = Modifier.weight(1f)) {
                    Text("Export…")
                }
            }
            Spacer(Modifier.height(12.dp))
            vm.savedMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
            }
            vm.exportResult?.let { file ->
                Text("Exported: ${file.name}", color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = when (file.extension.lowercase()) {
                            "glb" -> "model/gltf-binary"
                            "obj" -> "text/plain"
                            else -> "text/plain"
                        }
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
                }) { Text("Share ${file.name}") }
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = { vm.goTo(com.skivaks.droidscan.Screen.Home) }) { Text("Back to home") }
        }
    }

    if (showExport) {
        ExportDialog(
            onDismiss = { showExport = false },
            onExport = { format, textured ->
                showExport = false
                vm.exportMesh(format, textured, scanName.ifBlank { "droidscan" })
            },
        )
    }
}

@Composable
fun ExportDialog(onDismiss: () -> Unit, onExport: (ExportFormat, Boolean) -> Unit) {
    var format by remember { mutableStateOf(ExportFormat.GLB) }
    var textured by remember { mutableStateOf(true) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export mesh") },
        text = {
            Column {
                Text("Format", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = { format = f },
                            label = { Text(f.name) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = textured, onCheckedChange = { textured = it })
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("With texture atlas")
                        Text(
                            if (textured) "Camera colors baked into an embedded texture"
                            else "Geometry only (vertex colors for PLY/GLB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onExport(format, textured) }) { Text("Export") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
