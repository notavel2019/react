package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Matrix
import android.view.TextureView
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.exoplayer.ExoPlayer
import com.example.R
import com.example.media.InstagramLinkResolver
import com.example.model.StudioUiState
import com.example.model.SubscriptionUiState
import com.example.model.VideoAspectPreset
import com.example.model.VideoFramingState
import com.example.model.VideoSourceType
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioMonoStyle
import com.example.ui.theme.StudioVoid
import kotlin.math.min

@Composable
fun TopVideoStage(
    uiState: StudioUiState,
    exoPlayer: ExoPlayer,
    onPickVideo: () -> Unit,
    onOpenUrlDialog: () -> Unit,
    onOpenSubscription: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onDjScrubStart: () -> Unit,
    onDjScrubMove: (Long) -> Unit,
    onDjScrubEnd: () -> Unit,
    onDjCueTap: () -> Unit,
    onDjCueLongPress: () -> Unit,
    onToggleDjExpanded: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFramingMode: (Boolean) -> Unit,
    onPauseVideoForEditing: () -> Unit,
    onFramingGesture: (Float, Float, Float) -> Unit,
    onFramingScaleChange: (Float) -> Unit,
    onSelectAspectPreset: (VideoAspectPreset) -> Unit,
    onToggleGrid: () -> Unit,
    onResetFraming: () -> Unit,
    bottomOverlayPadding: Dp = 0.dp,
    hideChromeForPipDrag: Boolean = false,
    pipOverlayContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isInstagramEmbed = uiState.sourceVideoType == VideoSourceType.INSTAGRAM_EMBED
    val chromeAlpha by animateFloatAsState(
        targetValue = if (hideChromeForPipDrag) 0f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "video_stage_chrome_alpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioVoid)
            .clipToBounds()
    ) {
        if (uiState.sourceVideoUri == null) {
            EmptyVideoStage(
                subscription = uiState.subscription,
                isFullScreenOverlay = uiState.isFullScreenOverlayMode,
                bottomOverlayPadding = bottomOverlayPadding,
                chromeAlpha = chromeAlpha,
                raisePipAboveChrome = hideChromeForPipDrag,
                onPickVideo = onPickVideo,
                onOpenUrlDialog = onOpenUrlDialog,
                onOpenSubscription = onOpenSubscription,
                pipOverlayContent = pipOverlayContent
            )
        } else {
            ActiveVideoViewport(
                sourceVideoUri = uiState.sourceVideoUri,
                sourceVideoType = uiState.sourceVideoType,
                videoNaturalWidth = uiState.videoNaturalWidth,
                videoNaturalHeight = uiState.videoNaturalHeight,
                framing = uiState.framing,
                isFramingMode = uiState.isFramingMode,
                exoPlayer = exoPlayer,
                onPauseVideoForEditing = onPauseVideoForEditing,
                onFramingGesture = onFramingGesture
            )

            // PiP Camera sits below controls normally, and rises to top Z while dragging so full canvas is open
            if (pipOverlayContent != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (hideChromeForPipDrag) 10f else 1f)
                ) {
                    pipOverlayContent()
                }
            }

            // Top Scrim + Video Header Bar (fades away cleanly while moving PiP camera)
            if (!hideChromeForPipDrag || chromeAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .zIndex(2f)
                        .graphicsLayer { alpha = chromeAlpha }
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xD9080A10), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = Color(0xB310141E),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clickable(onClick = onPickVideo)
                                .testTag("change_video_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VideoLibrary,
                                    contentDescription = stringResource(R.string.studio_change_video),
                                    tint = if (isInstagramEmbed) CoralCrimson else ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = uiState.sourceVideoTitle.ifBlank { "Vídeo" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (uiState.isAutoDuckingActive) {
                            StudioStatusPill(text = "DUCK", dotColor = SignalAmber)
                        } else if (uiState.isAutoPausedByVoice) {
                            StudioStatusPill(text = "PAUSA", dotColor = CoralCrimson)
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Quick Link / Instagram Reels button
                        IconButton(
                            onClick = onOpenUrlDialog,
                            modifier = Modifier
                                .size(38.dp)
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(Color(0xB310141E))
                                .testTag("header_link_reels_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = stringResource(R.string.studio_paste_url),
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Mute Toggle (ExoPlayer mode)
                        if (!isInstagramEmbed) {
                            IconButton(
                                onClick = onToggleMute,
                                modifier = Modifier
                                    .size(38.dp)
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(Color(0xB310141E))
                                    .testTag("video_mute_button")
                            ) {
                                Icon(
                                    imageVector = if (uiState.isVideoMuted) {
                                        Icons.AutoMirrored.Rounded.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Rounded.VolumeUp
                                    },
                                    contentDescription = stringResource(R.string.cd_toggle_mute),
                                    tint = if (uiState.isVideoMuted) CoralCrimson else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Subscription / 4-Day Trial Status Pill
                        SubscriptionStatusChip(
                            subscription = uiState.subscription,
                            onClick = onOpenSubscription
                        )

                        // Framing Mode Button
                        Surface(
                            onClick = { onToggleFramingMode(!uiState.isFramingMode) },
                            shape = RoundedCornerShape(50),
                            color = if (uiState.isFramingMode) ElectricCyan else Color(0xCC10141E),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("framing_mode_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Crop,
                                    contentDescription = stringResource(R.string.cd_framing_settings),
                                    tint = if (uiState.isFramingMode) StudioVoid else ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (uiState.isFramingMode) {
                                        stringResource(R.string.studio_framing_done)
                                    } else {
                                        stringResource(R.string.studio_framing_mode)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (uiState.isFramingMode) StudioVoid else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
            }

            if (uiState.isBuffering && !isInstagramEmbed) {
                CircularProgressIndicator(
                    color = ElectricCyan,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .size(36.dp)
                        .align(Alignment.Center)
                )
            }

            // Bottom Overlay: Either Framing Panel OR Playback Controls (auto-hides while moving PiP)
            AnimatedVisibility(
                visible = uiState.isFramingMode && !hideChromeForPipDrag,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .padding(bottom = bottomOverlayPadding)
            ) {
                FramingControlsOverlay(
                    uiState = uiState,
                    onScaleChange = onFramingScaleChange,
                    onSelectAspect = onSelectAspectPreset,
                    onToggleGrid = onToggleGrid,
                    onReset = onResetFraming
                )
            }

            AnimatedVisibility(
                visible = !uiState.isFramingMode && !isInstagramEmbed && !hideChromeForPipDrag,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .padding(bottom = bottomOverlayPadding)
            ) {
                DjTurntableDeck(
                    uiState = uiState,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekBy = onSeekBy,
                    onSeekTo = onSeekTo,
                    onDjScrubStart = onDjScrubStart,
                    onDjScrubMove = onDjScrubMove,
                    onDjScrubEnd = onDjScrubEnd,
                    onDjCueTap = onDjCueTap,
                    onDjCueLongPress = onDjCueLongPress,
                    onToggleDjExpanded = onToggleDjExpanded,
                    onCycleSpeed = onCycleSpeed
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ActiveVideoViewport(
    sourceVideoUri: String?,
    sourceVideoType: VideoSourceType,
    videoNaturalWidth: Int,
    videoNaturalHeight: Int,
    framing: VideoFramingState,
    isFramingMode: Boolean,
    exoPlayer: ExoPlayer,
    onPauseVideoForEditing: () -> Unit,
    onFramingGesture: (Float, Float, Float) -> Unit
) {
    val isInstagramEmbed = sourceVideoType == VideoSourceType.INSTAGRAM_EMBED
    val latestPauseForEditing by rememberUpdatedState(onPauseVideoForEditing)
    val latestFramingGesture by rememberUpdatedState(onFramingGesture)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val naturalAspect = if (isInstagramEmbed) {
            9f / 16f
        } else {
            (videoNaturalWidth.toFloat() / videoNaturalHeight.toFloat())
                .coerceIn(0.35f, 3.5f)
        }
        val containerAspect = containerW / containerH

        // ALWAYS preserve the video's true natural aspect ratio (ZERO horizontal or vertical stretching!)
        val (videoBaseW, videoBaseH) = if (framing.aspectPreset == VideoAspectPreset.FIT) {
            if (naturalAspect > containerAspect) {
                containerW to (containerW / naturalAspect)
            } else {
                (containerH * naturalAspect) to containerH
            }
        } else {
            // FILL entire top quadrant edge-to-edge proportionally; user pinches & drags freely
            if (naturalAspect > containerAspect) {
                (containerH * naturalAspect) to containerH
            } else {
                containerW to (containerW / naturalAspect)
            }
        }

        val density = LocalDensity.current
        val videoWidthDp = with(density) { videoBaseW.toDp() }
        val videoHeightDp = with(density) { videoBaseH.toDp() }
        val txPx = framing.offsetXFraction * containerW
        val tyPx = framing.offsetYFraction * containerH
        val fitInside = framing.aspectPreset == VideoAspectPreset.FIT

        if (isInstagramEmbed) {
            val embedUrl = sourceVideoUri.orEmpty()
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val url = request?.url?.toString() ?: return true
                                return !InstagramLinkResolver.isAllowedInstagramEmbedUrl(url)
                            }
                        }
                        if (InstagramLinkResolver.isAllowedInstagramEmbedUrl(embedUrl)) {
                            loadUrl(embedUrl)
                        }
                    }
                },
                update = { webView ->
                    if (webView.url != embedUrl && InstagramLinkResolver.isAllowedInstagramEmbedUrl(embedUrl)) {
                        webView.loadUrl(embedUrl)
                    }
                },
                modifier = Modifier
                    .requiredSize(videoWidthDp, videoHeightDp)
                    .graphicsLayer {
                        scaleX = framing.scale
                        scaleY = framing.scale
                        translationX = txPx
                        translationY = tyPx
                    }
            )
        } else {
            val currentTransformParams = remember(
                naturalAspect,
                fitInside,
                framing.scale,
                framing.offsetXFraction,
                framing.offsetYFraction
            ) {
                TextureTransformParams(
                    naturalAspect = naturalAspect,
                    fitInside = fitInside,
                    userScale = framing.scale,
                    offsetXFraction = framing.offsetXFraction,
                    offsetYFraction = framing.offsetYFraction
                )
            }

            // Attach TextureView to ExoPlayer ONCE in factory (NEVER in update!) to eliminate playback stutter
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        tv.tag = currentTransformParams
                        tv.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                            val params = view.tag as? TextureTransformParams ?: return@addOnLayoutChangeListener
                            applyUndistortedTextureTransform(view as TextureView, params)
                        }
                        exoPlayer.setVideoTextureView(tv)
                    }
                },
                update = { tv ->
                    if (tv.tag != currentTransformParams) {
                        tv.tag = currentTransformParams
                        applyUndistortedTextureTransform(tv, currentTransformParams)
                    }
                },
                onRelease = { tv ->
                    exoPlayer.clearVideoTextureView(tv)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Direct pinch-zoom & pan layer:
        // Touching, dragging, or pinching the video pauses playback cleanly and NEVER auto-starts Play!
        if (!isInstagramEmbed || isFramingMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(containerW, containerH) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            latestPauseForEditing()
                            do {
                                val event = awaitPointerEvent()
                                val canceled = event.changes.any { it.isConsumed }
                                if (!canceled) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (zoomChange != 1f || panChange != Offset.Zero) {
                                        latestPauseForEditing()
                                        latestFramingGesture(
                                            zoomChange,
                                            panChange.x / containerW,
                                            panChange.y / containerH
                                        )
                                        event.changes.forEach {
                                            if (it.positionChanged()) {
                                                it.consume()
                                            }
                                        }
                                    }
                                }
                            } while (!canceled && event.changes.any { it.pressed })
                        }
                    }
            )
        }

        // Optional Aspect Framing Guide & Rule of Thirds Grid in Framing Mode
        if (isFramingMode) {
            val guideAspect = when (framing.aspectPreset) {
                VideoAspectPreset.RATIO_1_1 -> 1f
                VideoAspectPreset.RATIO_9_16 -> 9f / 16f
                VideoAspectPreset.RATIO_16_9 -> 16f / 9f
                VideoAspectPreset.RATIO_4_3 -> 4f / 3f
                else -> null
            }

            if (guideAspect != null) {
                val (gW, gH) = fitBox(containerW, containerH, guideAspect)
                Box(
                    modifier = Modifier
                        .size(with(density) { gW.toDp() }, with(density) { gH.toDp() })
                        .border(1.5.dp, ElectricCyan.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                )
            }

            if (framing.showRuleOfThirds) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 1.dp.toPx()
                    val lineColor = ElectricCyan.copy(alpha = 0.45f)
                    val thirdW = size.width / 3f
                    val thirdH = size.height / 3f
                    drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
                    drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
                    drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
                    drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val arm = 12.dp.toPx()
                    drawLine(CoralCrimson.copy(alpha = 0.8f), Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5.dp.toPx())
                    drawLine(CoralCrimson.copy(alpha = 0.8f), Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5.dp.toPx())
                }
            }
        }
    }
}

private data class TextureTransformParams(
    val naturalAspect: Float,
    val fitInside: Boolean,
    val userScale: Float,
    val offsetXFraction: Float,
    val offsetYFraction: Float
)

/**
 * Applies a GPU-level Matrix to TextureView so the video ALWAYS displays in its exact natural
 * pixel aspect ratio (zero horizontal/vertical stretching) while filling the top quadrant
 * edge-to-edge and matching SplitScreenVideoExporter's UndistortedQuadrantTransformation 1:1.
 */
private fun applyUndistortedTextureTransform(
    textureView: TextureView,
    params: TextureTransformParams
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || params.naturalAspect <= 0f) return

    val viewAspect = viewW / viewH
    val (baseSx, baseSy) = if (params.fitInside) {
        if (params.naturalAspect > viewAspect) {
            1f to (viewAspect / params.naturalAspect)
        } else {
            (params.naturalAspect / viewAspect) to 1f
        }
    } else {
        if (params.naturalAspect > viewAspect) {
            (params.naturalAspect / viewAspect) to 1f
        } else {
            1f to (viewAspect / params.naturalAspect)
        }
    }

    val scale = params.userScale.coerceIn(0.5f, 4.0f)
    val matrix = Matrix().apply {
        setScale(baseSx * scale, baseSy * scale, viewW / 2f, viewH / 2f)
        postTranslate(params.offsetXFraction * viewW, params.offsetYFraction * viewH)
    }
    textureView.setTransform(matrix)
    textureView.invalidate()
}

private fun fitBox(maxW: Float, maxH: Float, aspect: Float): Pair<Float, Float> {
    return if (aspect > maxW / maxH) {
        val w = maxW
        val h = w / aspect
        w to min(h, maxH)
    } else {
        val h = maxH
        val w = h * aspect
        min(w, maxW) to h
    }
}

@Composable
private fun FramingControlsOverlay(
    uiState: StudioUiState,
    onScaleChange: (Float) -> Unit,
    onSelectAspect: (VideoAspectPreset) -> Unit,
    onToggleGrid: () -> Unit,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0xEB0A0D14), Color(0xF70A0D14))
                )
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.studio_framing_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ElectricCyan
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = onToggleGrid,
                    shape = RoundedCornerShape(50),
                    color = if (uiState.framing.showRuleOfThirds) {
                        ElectricCyan.copy(alpha = 0.2f)
                    } else {
                        Color(0x99171D2B)
                    },
                    modifier = Modifier.testTag("framing_grid_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GridOn,
                        contentDescription = "Grade de enquadramento",
                        tint = if (uiState.framing.showRuleOfThirds) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .size(16.dp)
                    )
                }
                Surface(
                    onClick = onReset,
                    shape = RoundedCornerShape(50),
                    color = Color(0xCC171D2B),
                    modifier = Modifier.testTag("framing_reset_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.studio_framing_reset),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.studio_framing_reset),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Aspect Ratio Presets Row (includes 9:16 for Reels!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            VideoAspectPreset.entries.forEach { preset ->
                val selected = uiState.framing.aspectPreset == preset
                Surface(
                    onClick = { onSelectAspect(preset) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ElectricCyan else Color(0xCC171D2B),
                    modifier = Modifier.testTag("aspect_preset_${preset.name.lowercase()}")
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) StudioVoid else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Precision Zoom Slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "ZOOM",
                style = StudioMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = uiState.framing.scale,
                onValueChange = onScaleChange,
                valueRange = 0.5f..4.0f,
                colors = SliderDefaults.colors(
                    thumbColor = ElectricCyan,
                    activeTrackColor = ElectricCyan,
                    inactiveTrackColor = Color(0x552E3A54)
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .testTag("framing_zoom_slider")
            )
            Text(
                text = String.format(java.util.Locale.US, "%.1fx", uiState.framing.scale),
                style = StudioMonoStyle,
                color = ElectricCyan
            )
        }
    }
}

@Composable
private fun EmptyVideoStage(
    subscription: SubscriptionUiState,
    isFullScreenOverlay: Boolean,
    bottomOverlayPadding: Dp,
    chromeAlpha: Float,
    raisePipAboveChrome: Boolean,
    onPickVideo: () -> Unit,
    onOpenUrlDialog: () -> Unit,
    onOpenSubscription: () -> Unit,
    pipOverlayContent: (@Composable () -> Unit)? = null
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(id = R.drawable.img_stage_empty),
            contentDescription = stringResource(R.string.studio_empty_title),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x88080A10),
                            Color(0xB8080A10),
                            Color(0xE6080A10)
                        )
                    )
                )
        )

        if (pipOverlayContent != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (raisePipAboveChrome) 10f else 1f)
            ) {
                pipOverlayContent()
            }
        }

        // Top-right Trial / Pro Plan shortcut chip
        if (!raisePipAboveChrome || chromeAlpha > 0.01f) {
            SubscriptionStatusChip(
                subscription = subscription,
                onClick = onOpenSubscription,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(2f)
                    .graphicsLayer { alpha = chromeAlpha }
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 12.dp)
            )
        }

        if (!raisePipAboveChrome || chromeAlpha > 0.01f) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .graphicsLayer { alpha = chromeAlpha }
                    .statusBarsPadding()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = 16.dp,
                        bottom = 16.dp + bottomOverlayPadding
                    ),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            StudioStatusPill(
                text = if (isFullScreenOverlay) {
                    "FUNDO 9:16 · VÍDEO / REELS"
                } else {
                    "PALCO SUPERIOR · VÍDEO / REELS"
                },
                dotColor = ElectricCyan
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.studio_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.studio_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPickVideo,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = StudioVoid
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier.testTag("pick_video_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.studio_pick_video),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onOpenUrlDialog,
                    shape = RoundedCornerShape(14.dp),
                    border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                        brush = SolidColor(CoralCrimson.copy(alpha = 0.7f))
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier.testTag("paste_url_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = CoralCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.studio_paste_url),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        }
    }
}
