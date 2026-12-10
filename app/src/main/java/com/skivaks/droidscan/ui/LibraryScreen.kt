package com.skivaks.droidscan.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.skivaks.droidscan.ExportFormat
import com.skivaks.droidscan.ScanViewModel
import com.skivaks.droidscan.Screen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(vm: ScanViewModel) {
    val context = LocalContext.current
    var exportFor by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scan Library", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.goTo(Screen.Home) }) { Text("Home") }
        }
        Spacer(Modifier.height(8.dp))
        if (vm.scans.isEmpty()) {
            Text(
                "No saved scans yet. Capture a scan, clean it up and save it here.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.scans, key = { it.id }) { meta ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val thumbFile = vm.repository.thumbnailFile(meta.id)
                        if (thumbFile != null) {
                            val bmp = remember(meta.id) {
                                BitmapFactory.decodeFile(thumbFile.absolutePath)
                            }
                            bmp?.let {
                                Image(
                                    bitmap = it.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(64.dp),
                                )
                            }
                        } else {
                            Card(
                                modifier = Modifier.size(64.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                            ) {}
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(meta.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${meta.vertices} vertices, ${meta.faces} faces" +
                                    (if (meta.textured) ", textured" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US).format(Date(meta.date)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Button(onClick = { exportFor = meta.id }) { Text("Export") }
                            TextButton(onClick = { vm.deleteScan(meta.id) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    if (exportFor != null) {
        val id = exportFor!!
        ExportDialog(
            onDismiss = { exportFor = null },
            onExport = { format, textured ->
                exportFor = null
                val saved = vm.repository.load(id)
                if (saved != null) {
                    val file = vm.exportMesh(
                        format = format,
                        textured = textured,
                        name = saved.meta.name,
                        meshOverride = saved.mesh,
                        textureOverride = if (textured) saved.texture else null,
                    )
                    if (file != null) {
                        val uri = FileProvider.getUriForFile(
                            context, context.packageName + ".fileprovider", file
                        )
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
                    }
                }
            },
        )
    }
}
