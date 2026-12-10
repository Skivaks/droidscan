package com.skivaks.droidscan.capture

import android.content.Context
import android.media.Image
import android.opengl.GLSurfaceView
import android.os.SystemClock


import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.skivaks.droidscan.core.Mat4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.CopyOnWriteArrayList
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class ArScanner(private val context: Context) : GLSurfaceView.Renderer {

    interface Listener {
        fun onStatus(text: String)
        fun onKeyframeCount(count: Int)
        fun onTrackingChanged(tracking: Boolean)
    }

    var listener: Listener? = null
    var scanning = false
        private set
    val keyframes = CopyOnWriteArrayList<Keyframe>()
    var lastRgb: IntArray? = null
        private set
    var lastRgbWidth = 0
        private set
    var lastRgbHeight = 0
        private set

    var session: Session? = null
        private set
    private var cameraTextureId = -1
    private val background = BackgroundRenderer()
    private var displayRotation = 1

    private var quadUVBase = BackgroundRenderer.allocFloat(BackgroundRenderer.BASE_QUAD_UV)
    private var quadUVTransformed = BackgroundRenderer.allocFloat(BackgroundRenderer.BASE_QUAD_UV)
    private var lastCapturePose: Pose? = null
    private var lastCaptureUptime = 0L
    private var useRawDepth = false
    var depthSupported = false
        private set
    var maxKeyframes = 180

    @Throws(Exception::class)
    fun createSession() {
        val s = session ?: Session(context).also { session = it }
        val config = Config(s)
        useRawDepth = s.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
        depthSupported = useRawDepth || s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        config.depthMode = when {
            useRawDepth -> Config.DepthMode.RAW_DEPTH_ONLY
            depthSupported -> Config.DepthMode.AUTOMATIC
            else -> Config.DepthMode.DISABLED
        }
        config.focusMode = Config.FocusMode.AUTO
        s.configure(config)
    }

    fun resumeSession() {
        try {
            createSession()
            session?.resume()
            listener?.onStatus(if (depthSupported) "ARCore tracking — depth OK" else "No depth support on this device")
        } catch (e: Exception) {
            listener?.onStatus("ARCore unavailable: ${e.message}")
        }
    }

    fun pauseSession() {
        session?.pause()
    }

    fun startScan() {
        scanning = true
        lastCapturePose = null
    }

    fun pauseScan() {
        scanning = false
    }

    fun stopScan() {
        scanning = false
    }

    fun setDisplayGeometry(rotation: Int, width: Int, height: Int) {
        displayRotation = rotation
        session?.setDisplayGeometry(rotation, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val s = session ?: return
        val frame = try {
            s.update()
        } catch (e: Exception) {
            return
        }
        try {
            frame.transformDisplayUvCoords(quadUVBase, quadUVTransformed)
        } catch (e: Exception) {
            // fall through: keep last transformed coords
        }
        background.draw(quadUVTransformed)
        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        listener?.onTrackingChanged(tracking)
        if (scanning && tracking) {
            maybeCapture(frame)
        } else if (tracking) {
            maybeUpdatePreview(frame)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        background.setSize(width, height)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        cameraTextureId = background.init()
        session?.setCameraTextureName(cameraTextureId)
    }

    private fun maybeUpdatePreview(frame: Frame) {
        if (SystemClock.uptimeMillis() - lastCaptureUptime < 500) return
        val img = try {
            frame.acquireCameraImage()
        } catch (e: Exception) {
            return
        }
        try {
            val w = (Keyframe.RGB_MAX_W).coerceAtMost(img.width)
            val h = (w * img.height / img.width).coerceAtLeast(1)
            lastRgb = Keyframe.convertYuvToRgb(img, w, h)
            lastRgbWidth = w
            lastRgbHeight = h
        } finally {
            img.close()
        }
        lastCaptureUptime = SystemClock.uptimeMillis()
    }

    private fun maybeCapture(frame: Frame) {
        val now = SystemClock.uptimeMillis()
        if (now - lastCaptureUptime < 220) return
        val pose = frame.camera.pose
        val last = lastCapturePose
        if (last != null) {
            val dx = last.tx - pose.tx
            val dy = last.ty - pose.ty
            val dz = last.tz - pose.tz
            if (Math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()) < 0.03) return
        }
        if (keyframes.size >= maxKeyframes) return

        val depthImage: Image = try {
            if (useRawDepth) frame.acquireRawDepthImage16() else frame.acquireDepthImage16()
        } catch (e: Exception) {
            return
        }
        val cameraImage: Image = try {
            frame.acquireCameraImage()
        } catch (e: Exception) {
            depthImage.close()
            return
        }
        try {
            val intr = frame.camera.imageIntrinsics
            val imgW = cameraImage.width.toFloat()
            val imgH = cameraImage.height.toFloat()
            val fx = intr.focalLength[0] / imgW
            val fy = intr.focalLength[1] / imgH
            val cx = intr.principalPoint[0] / imgW
            val cy = intr.principalPoint[1] / imgH

            val dw = depthImage.width
            val dh = depthImage.height
            val depthBuf: ShortBuffer = depthImage.planes[0].buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
            val depth = ShortArray(depthBuf.remaining())
            depthBuf.get(depth)

            val rw = Keyframe.RGB_MAX_W.coerceAtMost(cameraImage.width)
            val rh = (rw * cameraImage.height / cameraImage.width).coerceAtLeast(1)
            val rgb = Keyframe.convertYuvToRgb(cameraImage, rw, rh)

            val worldFromCam = Mat4.fromTrs(
                floatArrayOf(pose.tx, pose.ty, pose.tz),
                pose.rotationQuaternion
            )
            keyframes.add(
                Keyframe(
                    depth = depth,
                    depthWidth = dw, depthHeight = dh,
                    depthFx = fx * dw, depthFy = fy * dh, depthCx = cx * dw, depthCy = cy * dh,
                    rgb = rgb, rgbWidth = rw, rgbHeight = rh,
                    rgbFx = fx * rw, rgbFy = fy * rh, rgbCx = cx * rw, rgbCy = cy * rh,
                    worldFromCam = worldFromCam,
                    camFromWorld = Mat4.invertRigid(worldFromCam),
                    camPos = floatArrayOf(pose.tx, pose.ty, pose.tz),
                )
            )
            lastCapturePose = pose
            lastCaptureUptime = now
            listener?.onKeyframeCount(keyframes.size)
        } finally {
            depthImage.close()
            cameraImage.close()
        }
    }

    fun clearKeyframes() {
        keyframes.clear()
        lastCapturePose = null
        listener?.onKeyframeCount(0)
    }
}
