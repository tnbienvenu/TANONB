package com.tanonb.wifitel

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Filme tant que ce composant est affiché. Chaque image est envoyée en JPEG aux participants,
 * et rendue à [preview] pour le retour à l'écran.
 */
@Composable
fun CameraStream(phone: Phone, front: Boolean, preview: (Bitmap?) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(front, owner) {
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build(),
            )
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        var last = 0L
        var disposed = false
        analysis.setAnalyzer(executor) { image ->
            image.use {
                val now = System.nanoTime() / 1_000_000
                if (now - last < FRAME_INTERVAL_MS) return@use
                last = now
                val bitmap = it.upright()
                val jpeg = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpeg)
                phone.calls.sendVideo(jpeg.toByteArray())
                main.execute { if (!disposed) preview(bitmap) }
            }
        }
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            // Un appareil sans la caméra demandée ne doit pas interrompre l'appel.
            runCatching {
                provider = future.get().also {
                    val selector =
                        if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    it.bindToLifecycle(owner, selector, analysis)
                }
            }
        }, main)
        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(analysis)
            executor.shutdown()
            preview(null)
            phone.calls.videoStopped()
        }
    }
    // Application masquée : les autres retirent l'image au lieu de la voir figée.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { phone.calls.videoStopped() }
}

/** Image remise à l'endroit et réduite pour le réseau. */
private fun ImageProxy.upright(): Bitmap {
    val source = toBitmap()
    val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(source.width, source.height))
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(imageInfo.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

private const val FRAME_INTERVAL_MS = 80
private const val JPEG_QUALITY = 50
private const val MAX_SIDE = 480
