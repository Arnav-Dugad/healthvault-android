package io.github.arnavdugad.healthvault.scan

import android.content.Context
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors

/** Looks for a QR code in the live picture. No picture is kept. */
class CodeCamera {
    val surface = MutableStateFlow<SurfaceRequest?>(null)

    suspend fun run(context: Context, owner: LifecycleOwner, rotation: Int, found: (String) -> Unit) {
        val provider = ProcessCameraProvider.awaitInstance(context); val worker = Executors.newSingleThreadExecutor()
        val preview = Preview.Builder().setTargetRotation(rotation).build().apply { setSurfaceProvider { surface.value = it } }
        val look = ImageAnalysis.Builder().setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).setTargetRotation(rotation).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        look.setAnalyzer(worker) { f -> f.use { read(source(it)) }?.let(found) }
        try {
            provider.unbindAll()
            provider.bindToLifecycle(owner, if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA, preview, look)
            awaitCancellation()
        } finally { provider.unbindAll(); worker.shutdown(); surface.value = null }
    }
    private fun source(f: ImageProxy): LuminanceSource { val p = f.planes[0]; val b = ByteArray(p.buffer.remaining()).also(p.buffer::get); return PlanarYUVLuminanceSource(b, p.rowStride, f.height, 0, 0, f.width, f.height, false) }

    companion object {
        private val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
        fun read(s: LuminanceSource): String? = try { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(s)), hints).text } catch (_: ReaderException) { null }
    }
}
