package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.example.R
import com.example.model.ActiveSheet
import com.example.model.AudioPanelTab
import com.example.model.ReactLayoutMode
import com.example.model.StudioUiState
import com.example.model.VideoSourceType
import com.example.ui.components.AdminAccessModalSheet
import com.example.ui.components.AudioConsoleContent
import com.example.ui.components.AudioConsoleModalSheet
import com.example.ui.components.BottomCameraStage
import com.example.ui.components.ExportShareModalSheet
import com.example.ui.components.FloatingPipCameraOverlay
import com.example.ui.components.LayoutModeSelectorBar
import com.example.ui.components.MiniMicBars
import com.example.ui.components.StudioControlDock
import com.example.ui.components.StudioStatusPill
import com.example.ui.components.SubscriptionModalSheet
import com.example.ui.components.SubscriptionPaywallOverlay
import com.example.ui.components.TakesHistoryModalSheet
import com.example.ui.components.TopVideoStage
import com.example.ui.components.VideoUrlDialog
import com.example.ui.components.formatTimecode
import com.example.ui.components.rememberCameraStudioController
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioMonoStyle
import com.example.ui.theme.StudioOutlineSubtle
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioVoid
import com.example.viewmodel.PlayerCommand
import com.example.viewmodel.ReactStudioViewModel
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun ReactStudioScreen(
    viewModel: ReactStudioViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasAudioPermission) {
            viewModel.startAudioMonitoring()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadSourceVideo(uri)
        }
    }

    fun launchVideoPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    fun requestStudioPermissions() {
        permissionsLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
            )
        )
    }

    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 1_500,
                /* maxBufferMs = */ 15_000,
                /* bufferForPlaybackMs = */ 400,
                /* bufferForPlaybackAfterRebufferMs = */ 800
            )
            .setBackBuffer(/* backBufferDurationMs = */ 10_000, /* retainBackBufferFromKeyframe = */ true)
            .build()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ false)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val rot = videoSize.unappliedRotationDegrees
                    val effW = if (rot == 90 || rot == 270) videoSize.height else videoSize.width
                    val effH = if (rot == 90 || rot == 270) videoSize.width else videoSize.height
                    val displayW = (effW * videoSize.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                    viewModel.onVideoSizeChanged(displayW, effH)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                viewModel.onPlaybackStateUpdated(
                    isPlaying = isPlaying,
                    isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                    positionMs = exoPlayer.currentPosition,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                viewModel.onPlaybackStateUpdated(
                    isPlaying = exoPlayer.isPlaying,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    positionMs = exoPlayer.currentPosition,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                viewModel.attachExoPlayerAudioSession(audioSessionId)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(lifecycleOwner, hasAudioPermission, uiState.subscription.isLocked) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasCameraPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    hasAudioPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    viewModel.refreshSubscriptionState()
                    if (hasAudioPermission && !uiState.subscription.isLocked) {
                        viewModel.startAudioMonitoring()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.stopAudioMonitoring()
                    if (exoPlayer.isPlaying) exoPlayer.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (hasAudioPermission && !uiState.subscription.isLocked) {
            viewModel.startAudioMonitoring()
        } else if (uiState.subscription.isLocked) {
            viewModel.stopAudioMonitoring()
            if (exoPlayer.isPlaying) exoPlayer.pause()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopAudioMonitoring()
        }
    }

    // Load MediaItem into ExoPlayer paused cleanly on frame 0 so user can zoom/position before pressing Play or Record
    LaunchedEffect(uiState.sourceVideoUri, uiState.sourceVideoType) {
        val uriString = uiState.sourceVideoUri
        if (uriString != null && uiState.sourceVideoType != VideoSourceType.INSTAGRAM_EMBED) {
            exoPlayer.playWhenReady = false
            exoPlayer.setMediaItem(MediaItem.fromUri(uriString))
            exoPlayer.prepare()
            exoPlayer.seekTo(0L)
            if (exoPlayer.audioSessionId != 0) {
                viewModel.attachExoPlayerAudioSession(exoPlayer.audioSessionId)
            }
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
    }

    // Smooth volume ramp inside a coroutine (avoids 60fps top-level Compose recompositions!)
    LaunchedEffect(uiState.effectiveVideoVolume) {
        val startVol = exoPlayer.volume.coerceIn(0f, 1f)
        val targetVol = uiState.effectiveVideoVolume.coerceIn(0f, 1f)
        val steps = 6
        for (i in 1..steps) {
            val fraction = i / steps.toFloat()
            exoPlayer.volume = (startVol + (targetVol - startVol) * fraction).coerceIn(0f, 1f)
            delay(20L)
        }
    }

    LaunchedEffect(exoPlayer) {
        viewModel.playerCommands.collect { cmd ->
            when (cmd) {
                PlayerCommand.Play -> {
                    if (exoPlayer.playbackState == Player.STATE_IDLE) {
                        exoPlayer.prepare()
                    } else if (exoPlayer.playbackState == Player.STATE_ENDED) {
                        exoPlayer.seekTo(0L)
                    }
                    exoPlayer.play()
                }
                PlayerCommand.Pause -> exoPlayer.pause()
                is PlayerCommand.SeekBy -> {
                    val duration = exoPlayer.duration.coerceAtLeast(0L)
                    val target = (exoPlayer.currentPosition + cmd.deltaMs).coerceIn(0L, duration)
                    exoPlayer.setSeekParameters(SeekParameters.EXACT)
                    exoPlayer.seekTo(target)
                    viewModel.onPlaybackStateUpdated(
                        isPlaying = exoPlayer.isPlaying,
                        isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                        positionMs = target,
                        durationMs = duration,
                        forcePositionUpdate = true
                    )
                }
                is PlayerCommand.SeekTo -> {
                    val duration = exoPlayer.duration.coerceAtLeast(0L)
                    val target = if (duration > 0L) cmd.positionMs.coerceIn(0L, duration) else cmd.positionMs.coerceAtLeast(0L)
                    exoPlayer.setSeekParameters(SeekParameters.EXACT)
                    exoPlayer.seekTo(target)
                    viewModel.onPlaybackStateUpdated(
                        isPlaying = exoPlayer.isPlaying,
                        isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                        positionMs = target,
                        durationMs = duration,
                        forcePositionUpdate = true
                    )
                }
                PlayerCommand.DjScrubStart -> {
                    exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                    if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    }
                }
                is PlayerCommand.DjScrubPreview -> {
                    val duration = exoPlayer.duration.coerceAtLeast(0L)
                    val target = if (duration > 0L) cmd.positionMs.coerceIn(0L, duration) else cmd.positionMs.coerceAtLeast(0L)
                    exoPlayer.seekTo(target)
                }
                is PlayerCommand.DjScrubEnd -> {
                    val duration = exoPlayer.duration.coerceAtLeast(0L)
                    val target = if (duration > 0L) cmd.positionMs.coerceIn(0L, duration) else cmd.positionMs.coerceAtLeast(0L)
                    exoPlayer.setSeekParameters(SeekParameters.EXACT)
                    exoPlayer.seekTo(target)
                    if (cmd.resumePlayback) {
                        exoPlayer.play()
                    }
                    viewModel.onPlaybackStateUpdated(
                        isPlaying = cmd.resumePlayback,
                        isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                        positionMs = target,
                        durationMs = duration,
                        forcePositionUpdate = true
                    )
                }
                is PlayerCommand.SetSpeed -> {
                    exoPlayer.setPlaybackSpeed(cmd.speed)
                }
            }
        }
    }

    // Only poll playback timeline while actively playing (zero wasted recompositions when paused!)
    LaunchedEffect(uiState.sourceVideoUri, uiState.sourceVideoType, uiState.isPlaying) {
        if (uiState.sourceVideoUri != null && uiState.sourceVideoType != VideoSourceType.INSTAGRAM_EMBED && uiState.isPlaying) {
            while (true) {
                viewModel.onPlaybackStateUpdated(
                    isPlaying = exoPlayer.isPlaying,
                    isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                    positionMs = exoPlayer.currentPosition,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
                delay(200L)
            }
        }
    }

    LaunchedEffect(uiState.statusToast) {
        val msg = uiState.statusToast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusToast()
    }

    // Shared CameraX Preview + VideoCapture + ML Kit Cutout controller across ALL 4 layout modes
    val cameraController = rememberCameraStudioController(
        hasCameraPermission = hasCameraPermission,
        hasAudioPermission = hasAudioPermission,
        isFrontCamera = uiState.isFrontCamera,
        isCameraMirrored = uiState.isCameraMirrored,
        enableCutout = uiState.layoutMode == ReactLayoutMode.PIP_CUTOUT,
        onRequestPermissions = ::requestStudioPermissions,
        onBeforeRecordingStart = viewModel::prepareForCameraRecording,
        onRecordingStarted = {
            val hasExoVideo = uiState.sourceVideoUri != null &&
                uiState.sourceVideoType != VideoSourceType.INSTAGRAM_EMBED
            if (hasExoVideo) {
                if (exoPlayer.playbackState == Player.STATE_IDLE) {
                    exoPlayer.prepare()
                } else if (exoPlayer.playbackState == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                }
                if (!exoPlayer.isPlaying) {
                    exoPlayer.play()
                }
            }
            viewModel.onRecordingStarted(
                exactSourcePositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                isSourcePlaying = if (hasExoVideo) true else exoPlayer.isPlaying
            )
        },
        onRecordingStatus = { recordedMs, amplitude ->
            val activePlayback = exoPlayer.isPlaying ||
                (exoPlayer.playWhenReady && exoPlayer.playbackState == Player.STATE_BUFFERING)
            viewModel.onRecordingStatusTick(
                recordedDurationMs = recordedMs,
                audioAmplitude = amplitude,
                liveSourcePositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                isSourcePlaying = activePlayback
            )
        },
        onRecordingFinalized = { uri, err ->
            if (uri != null && exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
            viewModel.onRecordingFinalized(
                savedUri = uri,
                errorMessage = err,
                resumeAudioMonitor = hasAudioPermission
            )
        }
    )

    fun handleDockPlayPause() {
        when {
            uiState.sourceVideoUri == null -> launchVideoPicker()
            uiState.sourceVideoType == VideoSourceType.INSTAGRAM_EMBED ->
                viewModel.showStatusToast("Use os controles do Reel acima para reproduzir ou pausar.")
            else -> viewModel.togglePlayPause()
        }
    }

    BackHandler(enabled = uiState.isFramingMode || uiState.activeSheet != ActiveSheet.NONE) {
        if (uiState.activeSheet != ActiveSheet.NONE) {
            viewModel.closeSheet()
        } else if (uiState.isFramingMode) {
            viewModel.setFramingMode(false)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioVoid)
    ) {
        val isWideScreen = maxWidth >= 760.dp

        val topWeight by animateFloatAsState(
            targetValue = uiState.splitRatio.topWeight,
            animationSpec = spring(stiffness = 380f),
            label = "split_weight"
        )

        Row(modifier = Modifier.fillMaxSize()) {
            if (!uiState.isFullScreenOverlayMode) {
                // Classic Split-Screen Studio (Top Video + Divider/Layout Switcher + Bottom Camera)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    TopVideoStage(
                        uiState = uiState,
                        exoPlayer = exoPlayer,
                        onPickVideo = ::launchVideoPicker,
                        onOpenUrlDialog = { viewModel.openSheet(ActiveSheet.VIDEO_URL_DIALOG) },
                        onOpenSubscription = { viewModel.openSheet(ActiveSheet.SUBSCRIPTION) },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekBy = viewModel::seekBy,
                        onSeekTo = viewModel::seekTo,
                        onDjScrubStart = viewModel::onDjScrubStart,
                        onDjScrubMove = viewModel::onDjScrubMove,
                        onDjScrubEnd = viewModel::onDjScrubEnd,
                        onDjCueTap = viewModel::onDjCueTap,
                        onDjCueLongPress = viewModel::onDjCueLongPress,
                        onToggleDjExpanded = viewModel::toggleDjDeckExpanded,
                        onCycleSpeed = viewModel::cyclePlaybackSpeed,
                        onToggleMute = viewModel::toggleVideoMute,
                        onToggleFramingMode = viewModel::setFramingMode,
                        onPauseVideoForEditing = viewModel::pauseVideoForEditing,
                        onFramingGesture = viewModel::updateFramingTransform,
                        onFramingScaleChange = viewModel::setFramingScale,
                        onSelectAspectPreset = viewModel::setAspectPreset,
                        onToggleGrid = viewModel::toggleRuleOfThirds,
                        onResetFraming = viewModel::resetFraming,
                        modifier = Modifier.weight(topWeight)
                    )

                    StudioSplitDividerBar(
                        uiState = uiState,
                        showAudioShortcut = !isWideScreen,
                        onCycleSplit = viewModel::cycleSplitRatio,
                        onSelectLayoutMode = viewModel::setLayoutMode,
                        onMarkReaction = { viewModel.addReactionMarker(isAuto = false) },
                        onOpenAudioHeadphones = {
                            viewModel.openSheet(ActiveSheet.AUDIO_CONSOLE, AudioPanelTab.HEADPHONES)
                        }
                    )

                    BottomCameraStage(
                        uiState = uiState,
                        cameraController = cameraController,
                        hasCameraPermission = hasCameraPermission,
                        onRequestPermissions = ::requestStudioPermissions,
                        onToggleCameraLens = viewModel::toggleCameraLens,
                        onToggleMirror = viewModel::toggleCameraMirror,
                        onToggleManualReact = viewModel::toggleManualReaction,
                        onTogglePlayPause = ::handleDockPlayPause,
                        onOpenAudioPanel = {
                            if (!isWideScreen) {
                                viewModel.openSheet(ActiveSheet.AUDIO_CONSOLE)
                            }
                        },
                        onOpenTakesPanel = { viewModel.openSheet(ActiveSheet.TAKES_HISTORY) },
                        modifier = Modifier.weight(1f - topWeight)
                    )
                }
            } else {
                // Full-Screen 9:16 Background Video + Full-Canvas Draggable PiP (Square / Circle / AI Cutout)
                val density = LocalDensity.current
                var bottomChromeHeightPx by remember { mutableIntStateOf(0) }
                var isDraggingPip by remember { mutableStateOf(false) }
                var isPipPlacementMode by remember { mutableStateOf(false) }

                LaunchedEffect(uiState.isRecording, uiState.layoutMode) {
                    if (uiState.isRecording) {
                        isDraggingPip = false
                        isPipPlacementMode = false
                    }
                }

                val hideChromeForPip = isDraggingPip || isPipPlacementMode
                val measuredBottomPadding = if (bottomChromeHeightPx > 0) {
                    with(density) { bottomChromeHeightPx.toDp() }
                } else {
                    192.dp
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    // Layer 1 + 2: Full-screen 9:16 video + Full-canvas PiP Camera
                    // While moving the camera, ALL studio chrome fades out so you can place it anywhere!
                    TopVideoStage(
                        uiState = uiState,
                        exoPlayer = exoPlayer,
                        onPickVideo = ::launchVideoPicker,
                        onOpenUrlDialog = { viewModel.openSheet(ActiveSheet.VIDEO_URL_DIALOG) },
                        onOpenSubscription = { viewModel.openSheet(ActiveSheet.SUBSCRIPTION) },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekBy = viewModel::seekBy,
                        onSeekTo = viewModel::seekTo,
                        onDjScrubStart = viewModel::onDjScrubStart,
                        onDjScrubMove = viewModel::onDjScrubMove,
                        onDjScrubEnd = viewModel::onDjScrubEnd,
                        onDjCueTap = viewModel::onDjCueTap,
                        onDjCueLongPress = viewModel::onDjCueLongPress,
                        onToggleDjExpanded = viewModel::toggleDjDeckExpanded,
                        onCycleSpeed = viewModel::cyclePlaybackSpeed,
                        onToggleMute = viewModel::toggleVideoMute,
                        onToggleFramingMode = viewModel::setFramingMode,
                        onPauseVideoForEditing = viewModel::pauseVideoForEditing,
                        onFramingGesture = viewModel::updateFramingTransform,
                        onFramingScaleChange = viewModel::setFramingScale,
                        onSelectAspectPreset = viewModel::setAspectPreset,
                        onToggleGrid = viewModel::toggleRuleOfThirds,
                        onResetFraming = viewModel::resetFraming,
                        bottomOverlayPadding = measuredBottomPadding,
                        hideChromeForPipDrag = hideChromeForPip,
                        pipOverlayContent = {
                            FloatingPipCameraOverlay(
                                uiState = uiState,
                                cameraController = cameraController,
                                hasCameraPermission = hasCameraPermission,
                                isDraggingPip = hideChromeForPip,
                                onDraggingChanged = { dragging ->
                                    isDraggingPip = dragging
                                    if (!dragging) {
                                        isPipPlacementMode = false
                                    }
                                },
                                onRequestPermissions = ::requestStudioPermissions,
                                onTransformPip = viewModel::updatePipOverlayTransform,
                                onClampPipToSafeBounds = viewModel::clampPipOverlayToBounds,
                                onToggleCameraLens = viewModel::toggleCameraLens,
                                onToggleMirror = viewModel::toggleCameraMirror,
                                onResetPip = viewModel::resetPipOverlay,
                                modifier = Modifier.fillMaxSize()
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Optional compact "Concluir" button only when user explicitly tapped "Posicionar"
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isPipPlacementMode && !isDraggingPip,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 12.dp)
                    ) {
                        Surface(
                            onClick = { isPipPlacementMode = false },
                            shape = RoundedCornerShape(50),
                            color = ElectricCyan,
                            modifier = Modifier.testTag("pip_place_done_button")
                        ) {
                            Text(
                                text = "Arraste a câmera · Concluir",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioVoid,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Layer 3: Floating Studio HUD + Layout Mode Switcher + Bottom Control Dock
                    // Smoothly fades out completely while dragging the PiP camera, then fades right back in!
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !hideChromeForPip,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { bottomChromeHeightPx = it.height }
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xB8080A10), Color(0xF5080A10))
                                    )
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Compact status + Audio VU + Mark + Posicionar row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (uiState.isRecording) {
                                        StudioStatusPill(
                                            text = "REC ${formatTimecode(uiState.recordingElapsedMs)}",
                                            dotColor = CoralCrimson,
                                            containerColor = Color(0xD910141E),
                                            borderColor = CoralCrimson
                                        )
                                    } else if (uiState.isReactingNow) {
                                        StudioStatusPill(
                                            text = stringResource(R.string.studio_reacting_badge),
                                            dotColor = CoralCrimson,
                                            containerColor = Color(0xD942101C),
                                            borderColor = CoralCrimson
                                        )
                                    }

                                    if (!uiState.isRecording) {
                                        Surface(
                                            onClick = { isPipPlacementMode = true },
                                            shape = RoundedCornerShape(50),
                                            color = Color(0xCC171D2B),
                                            modifier = Modifier
                                                .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(50))
                                                .testTag("pip_move_camera_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.OpenWith,
                                                    contentDescription = "Posicionar câmera em tela cheia",
                                                    tint = ElectricCyan,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = "Mover câmera",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ElectricCyan
                                                )
                                            }
                                        }
                                    }

                                    if (uiState.sourceVideoUri != null) {
                                        Surface(
                                            onClick = { viewModel.addReactionMarker(isAuto = false) },
                                            shape = RoundedCornerShape(50),
                                            color = Color(0xCC171D2B),
                                            modifier = Modifier.testTag("pip_mark_reaction_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.BookmarkAdd,
                                                    contentDescription = stringResource(R.string.cd_mark_reaction),
                                                    tint = CoralCrimson,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = if (uiState.reactionMarkers.isEmpty()) {
                                                        "Marcar"
                                                    } else {
                                                        "Marcar (${uiState.reactionMarkers.size})"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }

                                // Mini VU + Audio shortcut pill
                                Surface(
                                    onClick = {
                                        if (!isWideScreen) {
                                            viewModel.openSheet(ActiveSheet.AUDIO_CONSOLE)
                                        }
                                    },
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xCC10141E),
                                    modifier = Modifier
                                        .border(
                                            1.dp,
                                            if (uiState.hasHeadphonesConnected) {
                                                ElectricCyan.copy(alpha = 0.5f)
                                            } else {
                                                SignalAmber.copy(alpha = 0.5f)
                                            },
                                            RoundedCornerShape(50)
                                        )
                                        .testTag("pip_audio_hud_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        MiniMicBars(
                                            levels = uiState.waveformBars,
                                            isSpeaking = uiState.isSpeaking,
                                            modifier = Modifier.width(30.dp)
                                        )
                                        Icon(
                                            imageVector = if (uiState.hasHeadphonesConnected) {
                                                Icons.Rounded.Headphones
                                            } else {
                                                Icons.Rounded.VolumeUp
                                            },
                                            contentDescription = stringResource(R.string.cd_audio_settings),
                                            tint = if (uiState.hasHeadphonesConnected) ElectricCyan else SignalAmber,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }

                            // 4-Mode Layout Switcher Pill (Dividida · Quadrado · Redondo · Recorte)
                            LayoutModeSelectorBar(
                                selectedMode = uiState.layoutMode,
                                onSelectMode = viewModel::setLayoutMode,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            )

                            // Shared Studio Control Dock
                            StudioControlDock(
                                uiState = uiState,
                                hasCameraPermission = hasCameraPermission,
                                onOpenAudioPanel = {
                                    if (!isWideScreen) {
                                        viewModel.openSheet(ActiveSheet.AUDIO_CONSOLE)
                                    }
                                },
                                onToggleManualReact = viewModel::toggleManualReaction,
                                onRecordClick = cameraController.onToggleRecording,
                                onTogglePlayPause = ::handleDockPlayPause,
                                onOpenTakesPanel = { viewModel.openSheet(ActiveSheet.TAKES_HISTORY) }
                            )
                        }
                    }
                }
            }

            if (isWideScreen) {
                Box(
                    modifier = Modifier
                        .width(370.dp)
                        .fillMaxHeight()
                        .background(StudioSurface)
                        .border(1.dp, StudioOutlineSubtle)
                        .statusBarsPadding()
                ) {
                    AudioConsoleContent(
                        uiState = uiState,
                        hasAudioPermission = hasAudioPermission,
                        onRequestAudioPermission = ::requestStudioPermissions,
                        onClose = {},
                        showCloseButton = false,
                        onSelectTab = viewModel::selectAudioTab,
                        onUpdateSettings = viewModel::updateAudioSettings,
                        onSelectInputDevice = viewModel::selectInputDevice,
                        onSelectOutputDevice = viewModel::selectOutputDevice,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 54.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = StudioSurfaceElevated,
                contentColor = ElectricCyan,
                shape = RoundedCornerShape(14.dp)
            )
        }

        if (!isWideScreen && uiState.activeSheet == ActiveSheet.AUDIO_CONSOLE) {
            AudioConsoleModalSheet(
                uiState = uiState,
                hasAudioPermission = hasAudioPermission,
                onRequestAudioPermission = ::requestStudioPermissions,
                onDismiss = viewModel::closeSheet,
                onSelectTab = viewModel::selectAudioTab,
                onUpdateSettings = viewModel::updateAudioSettings,
                onSelectInputDevice = viewModel::selectInputDevice,
                onSelectOutputDevice = viewModel::selectOutputDevice
            )
        }

        if (uiState.activeSheet == ActiveSheet.TAKES_HISTORY) {
            TakesHistoryModalSheet(
                uiState = uiState,
                onJumpToMarker = { pos -> viewModel.seekTo(pos) },
                onOpenExportShare = viewModel::openExportShareForTake,
                onDismiss = viewModel::closeSheet
            )
        }

        if (uiState.activeSheet == ActiveSheet.EXPORT_SHARE) {
            ExportShareModalSheet(
                uiState = uiState,
                directShareLink = viewModel.buildDirectShareLink(),
                onCombineWithSource = viewModel::combineWithMainVideo,
                onShowMessage = viewModel::showStatusToast,
                onDismiss = viewModel::closeSheet
            )
        }

        if (uiState.activeSheet == ActiveSheet.SUBSCRIPTION && !uiState.subscription.isLocked) {
            SubscriptionModalSheet(
                subscription = uiState.subscription,
                onSubscribeClick = {
                    val activity = context.findActivity()
                    if (activity != null) {
                        viewModel.launchAnnualSubscription(activity)
                    } else {
                        viewModel.showStatusToast("Não foi possível abrir o checkout da Google Play.")
                    }
                },
                onRestoreClick = viewModel::restoreSubscriptionPurchases,
                onManageSubscriptionClick = { viewModel.openSubscriptionManagement(context) },
                onOpenAdminPanelClick = {
                    if (uiState.subscription.isAdminOwner) {
                        viewModel.openSheet(ActiveSheet.ADMIN_ACCESS_PANEL)
                    }
                },
                onSignOutClick = {
                    viewModel.closeSheet()
                    onSignOut()
                },
                onDismiss = viewModel::closeSheet
            )
        }

        if (uiState.activeSheet == ActiveSheet.ADMIN_ACCESS_PANEL && uiState.subscription.isAdminOwner) {
            AdminAccessModalSheet(
                subscription = uiState.subscription,
                onGrantOrBlock = viewModel::grantOrBlockEmail,
                onRemoveRule = viewModel::removeAccessRule,
                onClearError = viewModel::clearAdminError,
                onDismiss = viewModel::closeSheet
            )
        }

        if (uiState.activeSheet == ActiveSheet.VIDEO_URL_DIALOG) {
            VideoUrlDialog(
                isResolving = uiState.isResolvingLink,
                onDismiss = viewModel::closeSheet,
                onLoadUrl = viewModel::loadSourceVideoUrl
            )
        }

        // Full-screen overlay for expired trial, pending Play payment, or admin account suspension
        if (uiState.subscription.isLocked) {
            SubscriptionPaywallOverlay(
                subscription = uiState.subscription,
                onSubscribeClick = {
                    val activity = context.findActivity()
                    if (activity != null) {
                        viewModel.launchAnnualSubscription(activity)
                    } else {
                        viewModel.showStatusToast("Não foi possível abrir o checkout da Google Play.")
                    }
                },
                onRestoreClick = viewModel::restoreSubscriptionPurchases,
                onManageSubscriptionClick = { viewModel.openSubscriptionManagement(context) },
                onSignOutClick = onSignOut
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun StudioSplitDividerBar(
    uiState: StudioUiState,
    showAudioShortcut: Boolean,
    onCycleSplit: () -> Unit,
    onSelectLayoutMode: (ReactLayoutMode) -> Unit,
    onMarkReaction: () -> Unit,
    onOpenAudioHeadphones: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioSurface)
            .border(1.dp, StudioOutlineSubtle)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 4-Mode Layout Switcher Strip right at the center of the studio
        LayoutModeSelectorBar(
            selectedMode = uiState.layoutMode,
            onSelectMode = onSelectLayoutMode
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCycleSplit)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
                    .testTag("split_ratio_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Splitscreen,
                    contentDescription = stringResource(R.string.cd_split_ratio),
                    tint = ElectricCyan,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = uiState.splitRatio.label,
                    style = StudioMonoStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (uiState.sourceVideoUri != null) {
                Surface(
                    onClick = onMarkReaction,
                    shape = RoundedCornerShape(50),
                    color = StudioSurfaceElevated,
                    modifier = Modifier.testTag("mark_reaction_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = stringResource(R.string.cd_mark_reaction),
                            tint = CoralCrimson,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (uiState.reactionMarkers.isEmpty()) {
                                "Marcar"
                            } else {
                                "Marcar (${uiState.reactionMarkers.size})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (showAudioShortcut) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenAudioHeadphones)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("divider_audio_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (uiState.hasHeadphonesConnected) Icons.Rounded.Headphones else Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.cd_audio_settings),
                        tint = if (uiState.hasHeadphonesConnected) ElectricCyan else SignalAmber,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (uiState.hasHeadphonesConnected) "Fone ON" else "Áudio",
                        style = StudioMonoStyle,
                        color = if (uiState.hasHeadphonesConnected) ElectricCyan else SignalAmber
                    )
                }
            } else {
                Text(
                    text = if (uiState.audioSettings.autoReactEnabled) "AUTO-REACT ON" else "MANUAL",
                    style = StudioMonoStyle,
                    color = if (uiState.audioSettings.autoReactEnabled) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
