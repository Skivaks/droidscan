package com.skivaks.droidscan.ui

import android.opengl.GLSurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.skivaks.droidscan.ScanViewModel
import com.skivaks.droidscan.Screen

@Composable
fun HomeScreen(vm: ScanViewModel, cameraGranted: Boolean, requestCamera: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("DroidScan", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "3D scanner with on-device reconstruction.\nNo cloud, no upload.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
            Button(onClick = {
                if (cameraGranted) vm.startScanScreen() else requestCamera()
            }) {
                Text("New Scan")
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { vm.goTo(Screen.Library); vm.refreshLibrary() }) {
                Text("Scan Library (${vm.scans.size})")
            }
        }
    }
}

@Composable
fun ScanScreen(vm: ScanViewModel, cameraGranted: Boolean, requestCamera: () -> Unit) {
    val context = LocalContext.current
    val scanner = vm.scanner
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    val glView = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(scanner)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    scanner.resumeSession()
                    glView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glView.onPause()
                    scanner.pauseSession()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (cameraGranted) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { glView }
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Camera permission required", color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = requestCamera) { Text("Grant camera access") }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xAA000000.toInt()))) {
                    Text(
                        text = listOfNotNull(
                            vm.arStatus,
                            if (vm.tracking) "Tracking ✓" else "Move the phone to start tracking",
                            if (vm.scanningActive) "Recording depth…" else null,
                        ).joinToString("  •  "),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xAA000000.toInt()))) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("Keyframes: ${vm.keyframeCount}", color = Color.White)
                        Text(
                            "Volume: ${vm.resolution}³ voxels",
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Slider(
                            value = vm.resolution.toFloat(),
                            onValueChange = { vm.resolution = it.toInt() },
                            valueRange = 64f..128f,
                            steps = 2,
                            modifier = Modifier.fillMaxWidth().height(28.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExtendedFloatingActionButton(
                    onClick = { vm.finishScan() },
                    containerColor = MaterialTheme.colorScheme.primary,
                ) {
                    if (vm.keyframeCount == 0) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.Black)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text("Reconstruct ${if (vm.keyframeCount > 0) "(${vm.keyframeCount} frames)" else ""}")
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { vm.toggleScanning() },
                    shape = CircleShape,
                    modifier = Modifier.size(72.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = if (vm.scanningActive) Color(0xFFE53935) else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(if (vm.scanningActive) "Stop" else "Scan", color = Color.Black)
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
