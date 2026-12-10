package com.skivaks.droidscan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.skivaks.droidscan.ui.CleanupScreen
import com.skivaks.droidscan.ui.HomeScreen
import com.skivaks.droidscan.ui.LibraryScreen
import com.skivaks.droidscan.ui.ProcessingScreen
import com.skivaks.droidscan.ui.ScanScreen

class MainActivity : ComponentActivity() {

    private var cameraGranted by mutableStateOf(
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraGranted = granted
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DroidScanTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    DroidScanApp(
                        cameraGranted = cameraGranted,
                        requestCamera = {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun DroidScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = com.skivaks.droidscan.ui.darkScheme, content = content)
}

@Composable
fun DroidScanApp(cameraGranted: Boolean, requestCamera: () -> Unit) {
    val vm: ScanViewModel = viewModel()
    when (vm.screen) {
        Screen.Home -> HomeScreen(vm, cameraGranted, requestCamera)
        Screen.Scan -> ScanScreen(vm, cameraGranted, requestCamera)
        Screen.Processing -> ProcessingScreen(vm)
        Screen.Cleanup -> CleanupScreen(vm)
        Screen.Library -> LibraryScreen(vm)
    }
}
