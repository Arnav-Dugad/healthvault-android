package io.github.arnavdugad.healthvault.scan

import android.content.Context
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import io.github.arnavdugad.healthvault.core.scan.Quad
import io.github.arnavdugad.healthvault.core.scan.QuadDetector
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The live picture, the outline of the page in it, and the shutter. Frames are looked at and dropped, never stored. */
class PageCamera {
    val surface = MutableStateFlow<SurfaceRequest?>(null)
    /** Null while no page is seen. */
    val page = MutableStateFlow<Quad?>(null)
    val hasTorch = MutableStateFlow(false)
    private var camera: Camera? = null; private var capture: ImageCapture? = null

    /** Runs until it is cancelled, which also lets go of the camera. */
    suspend fun run(context: Context, owner: LifecycleOwner, rotation: Int) {
        val provider = ProcessCameraProvider.awaitInstance(context); val worker = Executors.newSingleThreadExecutor()
        fun shape(size: Size?) = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).apply { if (size != null) setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)) }.build()
        val preview = Preview.Builder().setResolutionSelector(shape(null)).setTargetRotation(rotation).build().apply { setSurfaceProvider { surface.value = it } }
        val shot = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setResolutionSelector(shape(Size(4000, 3000))).setTargetRotation(rotation).setJpegQuality(94).build()
        val look = ImageAnalysis.Builder().setResolutionSelector(shape(Size(640, 480))).setTargetRotation(rotation).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        look.setAnalyzer(worker) { f -> page.value = f.use { gray(it) }?.let { (g, w, h) -> QuadDetector.detect(g, w, h) } }
        try {
            provider.unbindAll(); capture = shot
            camera = provider.bindToLifecycle(owner, if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA, preview, shot, look)
            hasTorch.value = camera?.cameraInfo?.hasFlashUnit() == true
            awaitCancellation()
        } finally { provider.unbindAll(); worker.shutdown(); camera = null; capture = null; surface.value = null; page.value = null }
    }
    fun torch(on: Boolean) { camera?.cameraControl?.enableTorch(on) }

    suspend fun shoot(context: Context): ByteArray = suspendCancellableCoroutine { c ->
        val out = ByteArrayOutputStream(4_000_000); val i = capture ?: run { c.resumeWithException(IllegalStateException("Camera is not ready")); return@suspendCancellableCoroutine }
        i.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { if (c.isActive) c.resume(out.toByteArray()) }
            override fun onError(e: ImageCaptureException) { if (c.isActive) c.resumeWithException(e) }
        })
    }

    /** The brightness plane in small, turned upright. */
    private fun gray(f: ImageProxy): Triple<ByteArray, Int, Int>? {
        val p = f.planes[0]; val step = maxOf(1, maxOf(f.width, f.height) / 320); val w = f.width / step; val h = f.height / step; val b = p.buffer; val turn = f.imageInfo.rotationDegrees
        val up = turn == 90 || turn == 270; val ow = if (up) h else w; val oh = if (up) w else h; val o = ByteArray(ow * oh)
        for (y in 0 until h) for (x in 0 until w) { val v = b.get(y * step * p.rowStride + x * step * p.pixelStride); val i = when (turn) { 90 -> x * ow + (ow - 1 - y); 180 -> (oh - 1 - y) * ow + (ow - 1 - x); 270 -> (oh - 1 - x) * ow + y; else -> y * ow + x }; o[i] = v }
        return Triple(o, ow, oh)
    }
}
