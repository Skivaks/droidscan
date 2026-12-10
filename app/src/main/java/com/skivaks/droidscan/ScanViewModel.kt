package com.skivaks.droidscan

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.skivaks.droidscan.capture.ArScanner
import com.skivaks.droidscan.cleanup.MeshCleanup
import com.skivaks.droidscan.export.GlbExporter
import com.skivaks.droidscan.export.ObjExporter
import com.skivaks.droidscan.export.PlyExporter
import com.skivaks.droidscan.model.Mesh
import com.skivaks.droidscan.recon.Reconstructor
import com.skivaks.droidscan.storage.ScanMeta
import com.skivaks.droidscan.storage.ScanRepository
import com.skivaks.droidscan.texture.BakedTexture
import com.skivaks.droidscan.texture.TextureBaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { Home, Scan, Processing, Cleanup, Library }

enum class ExportFormat(val ext: String) { OBJ("obj"), PLY("ply"), GLB("glb") }

data class CleanupParams(
    val smoothingIterations: Int = 2,
    val smoothingFactor: Float = 0.5f,
    val decimateTargetPercent: Int = 100,
    val removeSmallComponents: Boolean = true,
    val minComponentFaces: Int = 200,
    val fillHoles: Boolean = true,
    val maxHoleLoop: Int = 24,
)

class ScanViewModel(app: Application) : AndroidViewModel(app) {

    val repository = ScanRepository(app)
    val scanner = ArScanner(app)

    var screen by mutableStateOf(Screen.Home)
        private set

    var scanningActive by mutableStateOf(false)
        private set
    var keyframeCount by mutableStateOf(0)
        private set
    var tracking by mutableStateOf(false)
        private set
    var arStatus by mutableStateOf("")
        private set

    var resolution by mutableStateOf(96)

    var processing by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0f)
        private set
    var progressStage by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var originalMesh by mutableStateOf<Mesh?>(null)
        private set
    var workingMesh by mutableStateOf<Mesh?>(null)

    var cleanupParams by mutableStateOf(CleanupParams())
    var scans by mutableStateOf<List<ScanMeta>>(emptyList())
        private set
    var exportResult by mutableStateOf<File?>(null)
        private set
    var savedMessage by mutableStateOf<String?>(null)
        private set

    val hasKeyframes: Boolean get() = keyframeCount > 0

    init {
        scanner.listener = object : ArScanner.Listener {
            override fun onStatus(text: String) { arStatus = text }
            override fun onKeyframeCount(count: Int) { keyframeCount = count }
            override fun onTrackingChanged(tracking: Boolean) { this@ScanViewModel.tracking = tracking }
        }
        refreshLibrary()
    }

    fun goTo(s: Screen) { screen = s }

    fun startScanScreen() {
        scanner.clearKeyframes()
        scanningActive = false
        screen = Screen.Scan
    }

    fun toggleScanning() {
        if (!scanningActive) {
            scanner.startScan()
            scanningActive = true
        } else {
            scanner.pauseScan()
            scanningActive = false
        }
    }

    fun finishScan() {
        if (scanner.keyframes.isEmpty()) {
            error = "No depth frames captured yet"
            return
        }
        processing = true
        progress = 0f
        progressStage = "Preparing"
        error = null
        screen = Screen.Processing
        viewModelScope.launch {
            try {
                val kfs = scanner.keyframes.toList()
                val mesh = withContext(Dispatchers.Default) {
                    Reconstructor(kfs, resolution) { f, stage ->
                        progress = f
                        progressStage = stage
                    }.build()
                }
                if (mesh.faceCount == 0) {
                    error = "Reconstruction produced no surface. Try scanning closer and slower."
                    screen = Screen.Scan
                } else {
                    originalMesh = mesh
                    workingMesh = mesh.copy()
                    screen = Screen.Cleanup
                }
            } catch (t: Throwable) {
                error = t.message ?: "Reconstruction failed"
                screen = Screen.Scan
            } finally {
                processing = false
            }
        }
    }

    fun applyCleanup() {
        val original = originalMesh ?: return
        val params = cleanupParams
        viewModelScope.launch {
            processing = true
            progressStage = "Cleaning up mesh"
            progress = 0f
            try {
                val mesh = withContext(Dispatchers.Default) {
                    var m = original.copy()
                    if (params.removeSmallComponents) {
                        m = MeshCleanup.removeSmallComponents(m, params.minComponentFaces)
                    }
                    if (params.fillHoles) {
                        m = MeshCleanup.fillHoles(m, params.maxHoleLoop)
                    }
                    if (params.smoothingIterations > 0) {
                        MeshCleanup.smooth(m, params.smoothingIterations, params.smoothingFactor)
                    }
                    val target = (m.faceCount * params.decimateTargetPercent / 100)
                        .coerceAtLeast(64)
                    m = MeshCleanup.decimate(m, target)
                    m
                }
                workingMesh = mesh
            } catch (t: Throwable) {
                error = t.message ?: "Cleanup failed"
            } finally {
                processing = false
            }
        }
    }

    fun resetCleanupParams() {
        cleanupParams = CleanupParams()
        workingMesh = originalMesh?.copy()
    }

    fun exportMesh(
        format: ExportFormat,
        textured: Boolean,
        name: String,
        meshOverride: Mesh? = null,
        textureOverride: BakedTexture? = null,
    ): File? {
        val baseMesh = meshOverride ?: workingMesh ?: return null
        val keyframes = scanner.keyframes.toList()
        return try {
            val baseName = name.ifBlank { "droidscan" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dir = repository.exportsDir
            var mesh = baseMesh
            var texture: BakedTexture? = textureOverride
            if (textured && texture == null && keyframes.isNotEmpty()) {
                val baked = TextureBaker.buildAtlas(baseMesh, keyframes)
                mesh = baked.first
                texture = baked.second
            }
            if (!textured) texture = null
            when (format) {
                ExportFormat.OBJ -> ObjExporter.export(mesh, dir, baseName, texture)
                ExportFormat.PLY -> PlyExporter.export(mesh, File(dir, "$baseName.ply"))
                ExportFormat.GLB -> GlbExporter.export(mesh, File(dir, "$baseName.glb"), texture)
            }.also { exportResult = it }
        } catch (t: Throwable) {
            error = t.message ?: "Export failed"
            null
        }
    }

    fun saveScan(name: String) {
        val mesh = workingMesh ?: return
        viewModelScope.launch {
            processing = true
            progressStage = "Saving scan"
            try {
                withContext(Dispatchers.Default) {
                    val keyframes = scanner.keyframes.toList()
                    var savedMesh = mesh
                    var texture: BakedTexture? = null
                    if (keyframes.isNotEmpty()) {
                        val baked = TextureBaker.buildAtlas(mesh, keyframes)
                        savedMesh = baked.first
                        texture = baked.second
                    }
                    val thumb = scanner.lastRgb
                    repository.save(
                        mesh = savedMesh,
                        texture = texture,
                        name = name,
                        thumbnailRgb = thumb,
                        thumbW = scanner.lastRgbWidth,
                        thumbH = scanner.lastRgbHeight,
                    )
                }
                savedMessage = "Scan saved"
                refreshLibrary()
            } catch (t: Throwable) {
                error = t.message ?: "Save failed"
            } finally {
                processing = false
            }
        }
    }

    fun refreshLibrary() {
        scans = repository.list()
    }

    fun deleteScan(id: String) {
        repository.delete(id)
        refreshLibrary()
    }

    fun dismissMessages() {
        error = null
        savedMessage = null
        exportResult = null
    }
}
