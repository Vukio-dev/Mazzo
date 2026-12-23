package com.vukio.mazzo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

@Composable
actual fun rememberScanner(): Scanner? {
    val context = LocalContext.current
    var isAllowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    // Saved, so that rotating the phone does not ask again.
    var hasAsked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAllowed = it }
    LaunchedEffect(Unit) {
        if (hasCamera && !isAllowed && !hasAsked) {
            hasAsked = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    return remember(isAllowed) { if (hasCamera && isAllowed) AndroidScanner(context) else null }
}

private class AndroidScanner(private val context: Context) : Scanner {
    @Composable
    override fun Camera(onText: (String, Long) -> Unit, modifier: Modifier) {
        val lifecycle = LocalLifecycleOwner.current
        val camera = remember { LifecycleCameraController(context) }
        DisposableEffect(lifecycle) {
            val recogniser = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            // Without photo capture, which would lower the resolution of what is analysed.
            camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            // The small text of a card needs it. A Nothing Phone (2) gives 2592x1944.
            camera.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(2560, 1920), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()
            camera.setImageAnalysisAnalyzer(context.mainExecutor) { recogniser.read(it, onText) }
            camera.bindToLifecycle(lifecycle)
            onDispose {
                camera.unbind()
                recogniser.close()
            }
        }
        AndroidView(
            factory = {
                PreviewView(it).apply {
                    // So that it is clipped and covered like the rest of the screen.
                    // All that is read is in view, so that a card is not held too far away to fit.
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    controller = camera
                    keepScreenOn = true
                }
            },
            modifier,
        )
    }

    /** Not a touch vibration, which Android drops without a word when the player has those off. */
    @Suppress("DEPRECATION") // What replaces it needs Android 13.
    override fun vibrate() {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        context.getSystemService(Vibrator::class.java)
            .vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE), media)
    }
}

@OptIn(ExperimentalGetImage::class)
private fun TextRecognizer.read(frame: ImageProxy, onText: (String, Long) -> Unit) {
    val image = frame.image ?: return frame.close()
    val time = SystemClock.elapsedRealtime()
    process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
        .addOnSuccessListener { onText(it.text, time) }
        // The next frame only comes once this one is closed.
        .addOnCompleteListener { frame.close() }
}
