package com.example.ui.components

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.media.SelfieCutoutProcessor
import com.example.model.StudioUiState
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioVoid
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG_CAMERA_CTRL = "CameraStudioCtrl"

@Stable
class CameraStudioController(
    val previewView: PreviewView,
    val cutoutBitmap: ImageBitmap?,
    val onToggleRecording: () -> Unit
) {
    /**
     * Detaches the shared [PreviewView] from any prior parent before attaching it to a new
     * AndroidView host (e.g. when switching between Split-Screen and Full-Screen 9:16 PiP).
     */
    fun obtainDetachedPreviewView(): PreviewView {
        (previewView.parent as? ViewGroup)?.removeView(previewView)
        return previewView
    }
}

@Composable
fun rememberCameraStudioController(
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    isFrontCamera: Boolean,
    isCameraMirrored: Boolean,
    enableCutout: Boolean,
    onRequestPermissions: () -> Unit,
    onBeforeRecordingStart: () -> Unit,
    onRecordingStarted: () -> Unit,
    onRecordingStatus: (Long, Double) -> Unit,
    onRecordingFinalized: (Uri?, String?) -> Unit
): CameraStudioController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val sharedPreviewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isCameraBinding by remember { mutableStateOf(false) }
    var isStartingRecording by remember { mutableStateOf(false) }
    var isSessionMarkerRecording by remember { mutableStateOf(false) }
    var cutoutBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    val latestHasCamera by rememberUpdatedState(hasCameraPermission)
    val latestHasAudio by rememberUpdatedState(hasAudioPermission)
    val latestFrontCamera by rememberUpdatedState(isFrontCamera)
    val latestMirrored by rememberUpdatedState(isCameraMirrored)
    val latestEnableCutout by rememberUpdatedState(enableCutout)
    val latestRequestPermissions by rememberUpdatedState(onRequestPermissions)
    val latestBeforeStart by rememberUpdatedState(onBeforeRecordingStart)
    val latestStarted by rememberUpdatedState(onRecordingStarted)
    val latestStatus by rememberUpdatedState(onRecordingStatus)
    val latestFinalized by rememberUpdatedState(onRecordingFinalized)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val isDisposed = remember { AtomicBoolean(false) }
    var cutoutProcessor by remember { mutableStateOf<SelfieCutoutProcessor?>(null) }

    // Create/release ML Kit SelfieCutoutProcessor only when Cutout mode is active
    LaunchedEffect(enableCutout) {
        if (!enableCutout) {
            cutoutBitmap = null
            cutoutProcessor?.close()
            cutoutProcessor = null
        } else if (cutoutProcessor == null) {
            cutoutProcessor = SelfieCutoutProcessor(streamMode = true)
        }
    }

    // Bind CameraX Preview + VideoCapture + (when in Cutout mode) ML Kit ImageAnalysis atomically
    LaunchedEffect(hasCameraPermission, isFrontCamera, enableCutout) {
        if (!hasCameraPermission) return@LaunchedEffect

        isCameraBinding = true
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                if (isDisposed.get()) return@addListener
                try {
                    val cameraProvider = providerFuture.get()
                    val preferredSelector = if (isFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val fallbackSelector = if (isFrontCamera) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    val selector = when {
                        cameraProvider.hasCamera(preferredSelector) -> preferredSelector
                        cameraProvider.hasCamera(fallbackSelector) -> fallbackSelector
                        else -> {
                            videoCapture = null
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = sharedPreviewView.surfaceProvider
                    }

                    val imageAnalysis = if (enableCutout) {
                        val resSelector = ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(480, 640),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                        ImageAnalysis.Builder()
                            .setResolutionSelector(resSelector)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .apply {
                                setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        if (!latestEnableCutout || isDisposed.get()) return@setAnalyzer
                                        val proc = cutoutProcessor ?: return@setAnalyzer
                                        val bmp = proc.processLiveFrame(
                                            imageProxy = imageProxy,
                                            isFrontCamera = latestFrontCamera,
                                            isMirrored = latestMirrored
                                        )
                                        if (bmp != null && !isDisposed.get()) {
                                            val imgBmp = bmp.asImageBitmap()
                                            mainHandler.post {
                                                if (latestEnableCutout && !isDisposed.get()) {
                                                    cutoutBitmap = imgBmp
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                    } else {
                        null
                    }

                    fun buildCapture(lowQuality: Boolean): VideoCapture<Recorder> {
                        val selectorQuality = if (lowQuality) {
                            QualitySelector.fromOrderedList(
                                listOf(Quality.SD, Quality.LOWEST, Quality.HD),
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.LOWEST)
                            )
                        } else {
                            QualitySelector.fromOrderedList(
                                listOf(Quality.HD, Quality.FHD, Quality.SD, Quality.LOWEST),
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                            )
                        }
                        val recorder = Recorder.Builder()
                            .setQualitySelector(selectorQuality)
                            .build()
                        return VideoCapture.withOutput(recorder)
                    }

                    var boundCapture: VideoCapture<Recorder>? = null

                    if (imageAnalysis != null) {
                        // Tier 1: Preview + HD VideoCapture + ML Kit ImageAnalysis (atomic bind)
                        val hdCapture = buildCapture(lowQuality = false)
                        val tier1 = runCatching {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                hdCapture,
                                imageAnalysis
                            )
                            boundCapture = hdCapture
                        }
                        if (tier1.isFailure) {
                            Log.w(TAG_CAMERA_CTRL, "Tier 1 cutout+HD bind failed; trying SD", tier1.exceptionOrNull())
                            // Tier 2: Preview + SD VideoCapture + ImageAnalysis
                            val sdCapture = buildCapture(lowQuality = true)
                            val tier2 = runCatching {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    preview,
                                    sdCapture,
                                    imageAnalysis
                                )
                                boundCapture = sdCapture
                            }
                            if (tier2.isFailure) {
                                Log.w(TAG_CAMERA_CTRL, "Tier 2 cutout+SD bind failed; prioritizing VideoCapture", tier2.exceptionOrNull())
                                // Tier 3: Preview + HD VideoCapture (prioritizes working video recording)
                                val tier3 = runCatching {
                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        preview,
                                        hdCapture
                                    )
                                    boundCapture = hdCapture
                                }
                                if (tier3.isFailure) {
                                    // Tier 4: Preview + SD VideoCapture
                                    runCatching {
                                        cameraProvider.unbindAll()
                                        cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            selector,
                                            preview,
                                            sdCapture
                                        )
                                        boundCapture = sdCapture
                                    }.onFailure {
                                        // Last resort: Preview only
                                        runCatching {
                                            cameraProvider.unbindAll()
                                            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
                                        }
                                        boundCapture = null
                                    }
                                }
                            }
                        }
                    } else {
                        // Atomic bind for Split-Screen, Square PiP, and Circle PiP
                        val hdCapture = buildCapture(lowQuality = false)
                        val tier1 = runCatching {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                hdCapture
                            )
                            boundCapture = hdCapture
                        }
                        if (tier1.isFailure) {
                            Log.w(TAG_CAMERA_CTRL, "HD VideoCapture bind failed; trying SD", tier1.exceptionOrNull())
                            val sdCapture = buildCapture(lowQuality = true)
                            val tier2 = runCatching {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    preview,
                                    sdCapture
                                )
                                boundCapture = sdCapture
                            }
                            if (tier2.isFailure) {
                                Log.e(TAG_CAMERA_CTRL, "SD VideoCapture bind failed; preview only", tier2.exceptionOrNull())
                                runCatching {
                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
                                }
                                boundCapture = null
                            }
                        }
                    }

                    videoCapture = boundCapture
                } catch (e: Throwable) {
                    Log.e(TAG_CAMERA_CTRL, "CameraX bind error", e)
                    videoCapture = null
                } finally {
                    isCameraBinding = false
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed.set(true)
            mainHandler.removeCallbacksAndMessages(null)
            runCatching { activeRecording?.stop() }
            activeRecording = null
            isStartingRecording = false
            isSessionMarkerRecording = false
            cutoutProcessor?.close()
            cutoutProcessor = null
            analysisExecutor.shutdownNow()
        }
    }

    fun startCameraXRecording(capture: VideoCapture<Recorder>, allowAudio: Boolean) {
        val micGranted = allowAudio &&
            (latestHasAudio || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)

        val pendingResult = runCatching {
            val useMediaStore = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

            val basePending = if (useMediaStore) {
                capture.output.prepareRecording(context, buildMediaStoreOutputOptions(context))
            } else {
                capture.output.prepareRecording(context, buildPrivateFileOutputOptions(context))
            }
            if (micGranted) basePending.withAudioEnabled() else basePending
        }

        val pending = pendingResult.getOrElse { err ->
            Log.e(TAG_CAMERA_CTRL, "prepareRecording failed (audio=$micGranted)", err)
            if (micGranted) {
                startCameraXRecording(capture, allowAudio = false)
                return
            }
            isStartingRecording = false
            latestFinalized(null, "Não foi possível preparar a gravação: ${err.localizedMessage ?: "erro de câmera"}")
            return
        }

        val startResult = runCatching {
            pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        isStartingRecording = false
                        latestStarted()
                    }
                    is VideoRecordEvent.Status -> {
                        val recMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                        val amp = event.recordingStats.audioStats.audioAmplitude
                        latestStatus(recMs, amp)
                    }
                    is VideoRecordEvent.Finalize -> {
                        isStartingRecording = false
                        activeRecording = null
                        val outputUri = event.outputResults.outputUri
                        if (event.hasError()) {
                            val errMsg = formatFinalizeError(event.error)
                            Log.e(TAG_CAMERA_CTRL, "Finalize error=${event.error}", event.cause)
                            if (outputUri != Uri.EMPTY && event.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE) {
                                latestFinalized(outputUri, null)
                            } else {
                                latestFinalized(null, errMsg)
                            }
                        } else if (outputUri != Uri.EMPTY) {
                            latestFinalized(outputUri, null)
                        } else {
                            latestFinalized(null, "Gravação finalizada sem arquivo salvo.")
                        }
                    }
                }
            }
        }

        startResult.fold(
            onSuccess = { rec ->
                activeRecording = rec
            },
            onFailure = { err ->
                Log.e(TAG_CAMERA_CTRL, "Recording start failed (audio=$micGranted)", err)
                if (micGranted) {
                    startCameraXRecording(capture, allowAudio = false)
                } else {
                    isStartingRecording = false
                    activeRecording = null
                    latestFinalized(null, "Erro ao iniciar gravação: ${err.localizedMessage ?: "tente novamente"}")
                }
            }
        )
    }

    val toggleRecording: () -> Unit = remember(context) {
        {
            val cameraGranted = latestHasCamera ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

            if (!cameraGranted) {
                latestRequestPermissions()
            } else {
                val currentRec = activeRecording
                if (currentRec != null) {
                    isStartingRecording = false
                    runCatching { currentRec.stop() }
                    activeRecording = null
                } else if (isSessionMarkerRecording) {
                    isSessionMarkerRecording = false
                    latestFinalized(null, "Sessão de reação finalizada")
                } else if (isStartingRecording) {
                    // Ignore duplicate tap while CameraX is spinning up the active session
                } else if (isCameraBinding) {
                    latestFinalized(null, "Preparando câmera, toque em gravar novamente em 1 segundo.")
                } else {
                    val capture = videoCapture
                    if (capture == null) {
                        isSessionMarkerRecording = true
                        latestStarted()
                    } else {
                        isStartingRecording = true
                        // Release StudioAudioEngine mic first, then wait 120ms for AudioFlinger HAL handoff
                        latestBeforeStart()
                        mainHandler.postDelayed(
                            {
                                if (isDisposed.get() || !isStartingRecording) return@postDelayed
                                startCameraXRecording(capture, allowAudio = true)
                            },
                            120L
                        )
                    }
                }
            }
        }
    }

    return remember(sharedPreviewView, cutoutBitmap, toggleRecording) {
        CameraStudioController(
            previewView = sharedPreviewView,
            cutoutBitmap = cutoutBitmap,
            onToggleRecording = toggleRecording
        )
    }
}

@Composable
fun StudioControlDock(
    uiState: StudioUiState,
    hasCameraPermission: Boolean,
    onOpenAudioPanel: () -> Unit,
    onToggleManualReact: () -> Unit,
    onRecordClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenTakesPanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val hasVideo = uiState.sourceVideoUri != null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0xD9080A10), Color(0xF5080A10))
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        StudioDockButton(
            icon = Icons.Rounded.Tune,
            label = stringResource(R.string.studio_audio_panel),
            accentColor = if (uiState.hasHeadphonesConnected) ElectricCyan else SignalAmber,
            isActive = uiState.audioSettings.headphoneMonitoringEnabled,
            onClick = onOpenAudioPanel,
            testTag = "dock_audio_button"
        )

        StudioDockButton(
            icon = Icons.Rounded.RecordVoiceOver,
            label = stringResource(R.string.studio_react_now),
            accentColor = CoralCrimson,
            isActive = uiState.isManualReacting,
            onClick = onToggleManualReact,
            testTag = "dock_react_button"
        )

        RecordShutterButton(
            isRecording = uiState.isRecording,
            enabled = hasCameraPermission,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onRecordClick()
            }
        )

        StudioDockButton(
            icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            label = if (uiState.isPlaying) {
                stringResource(R.string.studio_dock_pause)
            } else {
                stringResource(R.string.studio_dock_play)
            },
            accentColor = if (uiState.isPlaying) SignalAmber else ElectricCyan,
            isActive = hasVideo,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onTogglePlayPause()
            },
            testTag = "dock_play_pause_button"
        )

        StudioDockButton(
            icon = Icons.Rounded.Movie,
            label = if (uiState.recordedTakes.isNotEmpty()) {
                "Takes (${uiState.recordedTakes.size})"
            } else {
                stringResource(R.string.studio_takes_panel)
            },
            accentColor = MaterialTheme.colorScheme.onSurface,
            isActive = uiState.reactionMarkers.isNotEmpty(),
            onClick = onOpenTakesPanel,
            testTag = "dock_takes_button"
        )
    }
}

@Composable
private fun StudioDockButton(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bgColor by animateColorAsState(
        targetValue = if (isActive) accentColor.copy(alpha = 0.24f) else Color(0xB3171D2B),
        label = "dock_bg"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(
                    width = 1.dp,
                    color = if (isActive) accentColor else Color(0x44FFFFFF),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) accentColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun RecordShutterButton(
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val cdText = stringResource(if (isRecording) R.string.cd_record_stop else R.string.cd_record_start)
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 26.dp else 46.dp,
        animationSpec = spring(),
        label = "shutter_size"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 24.dp,
        animationSpec = spring(),
        label = "shutter_corner"
    )

    Box(
        modifier = Modifier
            .size(64.dp)
            .semantics { contentDescription = cdText }
            .clip(CircleShape)
            .border(
                width = 3.dp,
                color = if (isRecording) CoralCrimson else Color.White.copy(alpha = if (enabled) 0.9f else 0.4f),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag("record_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(if (enabled) CoralCrimson else CoralCrimson.copy(alpha = 0.45f))
        )
    }
}

@Composable
fun CameraPermissionPrompt(
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A2236), StudioVoid)
                )
            )
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(StudioSurfaceElevated)
                .border(1.dp, CoralCrimson.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = null,
                tint = CoralCrimson,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.studio_camera_permission_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.studio_camera_permission_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(
                containerColor = CoralCrimson,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            modifier = Modifier.testTag("grant_camera_audio_button")
        ) {
            Text(
                text = stringResource(R.string.studio_grant_permissions),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

private fun buildMediaStoreOutputOptions(context: Context): MediaStoreOutputOptions {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "ReactStudio_$stamp.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ReactStudio")
        }
    }
    return MediaStoreOutputOptions.Builder(
        context.contentResolver,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()
}

private fun buildPrivateFileOutputOptions(context: Context): FileOutputOptions {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
    val outFile = File(dir, "ReactStudio_$stamp.mp4")
    return FileOutputOptions.Builder(outFile).build()
}

private fun formatFinalizeError(errorCode: Int): String = when (errorCode) {
    VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE ->
        "Espaço insuficiente no celular para salvar a gravação."
    VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA ->
        "Gravação muito curta ou sem quadros válidos."
    VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ->
        "A câmera foi interrompida durante a gravação."
    VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR ->
        "Falha no gravador de vídeo do aparelho. Tente novamente."
    else ->
        "Erro ao finalizar gravação (código $errorCode)."
}
