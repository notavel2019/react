package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.model.ReactLayoutMode
import com.example.model.StudioUiState
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.StudioOutlineSubtle
import com.example.ui.theme.StudioVoid
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-canvas draggable & pinch-resizable floating camera overlay rendered over the 9:16 video
 * in [ReactLayoutMode.PIP_SQUARE], [ReactLayoutMode.PIP_CIRCLE], and [ReactLayoutMode.PIP_CUTOUT].
 *
 * Allows placement anywhere on the entire 9:16 canvas (top, middle, or bottom corners).
 * While moving or resizing, notifies [onDraggingChanged](true) so all surrounding studio controls
 * smoothly fade out, showing an unobstructed canvas with alignment crosshairs; when released,
 * [onDraggingChanged](false) restores all controls immediately.
 */
@Composable
fun FloatingPipCameraOverlay(
    uiState: StudioUiState,
    cameraController: CameraStudioController,
    hasCameraPermission: Boolean,
    isDraggingPip: Boolean,
    onDraggingChanged: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onTransformPip: (
        deltaXFraction: Float,
        deltaYFraction: Float,
        zoomFactor: Float,
        minCenterX: Float,
        maxCenterX: Float,
        minCenterY: Float,
        maxCenterY: Float,
        maxWidthFraction: Float
    ) -> Unit,
    onClampPipToSafeBounds: (
        minCenterX: Float,
        maxCenterX: Float,
        minCenterY: Float,
        maxCenterY: Float,
        maxWidthFraction: Float
    ) -> Unit,
    onToggleCameraLens: () -> Unit,
    onToggleMirror: () -> Unit,
    onResetPip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layoutMode = uiState.layoutMode
    val pipState = uiState.pipOverlay
    val isCutout = layoutMode == ReactLayoutMode.PIP_CUTOUT
    var showQuickActions by remember { mutableStateOf(false) }

    LaunchedEffect(showQuickActions, uiState.isRecording, isDraggingPip) {
        if (uiState.isRecording || isDraggingPip) {
            showQuickActions = false
        } else if (showQuickActions) {
            delay(4_000L)
            showQuickActions = false
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "pip_reaction_halo")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(620),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pip_pulse_alpha"
    )

    val borderWidth by animateDpAsState(
        targetValue = when {
            isDraggingPip -> 3.dp
            uiState.isReactingNow -> 3.5.dp
            else -> 2.dp
        },
        animationSpec = spring(),
        label = "pip_border_width"
    )

    val borderBrush = if (uiState.isReactingNow) {
        Brush.linearGradient(
            colors = listOf(
                CoralCrimson.copy(alpha = pulseAlpha),
                ElectricCyan.copy(alpha = pulseAlpha)
            )
        )
    } else if (isDraggingPip) {
        Brush.linearGradient(
            colors = listOf(ElectricCyan, Color.White, ElectricCyan)
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                ElectricCyan.copy(alpha = 0.85f),
                Color.White.copy(alpha = 0.65f)
            )
        )
    }

    val pipShape = when (layoutMode) {
        ReactLayoutMode.PIP_CIRCLE -> CircleShape
        else -> RoundedCornerShape(22.dp)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val density = LocalDensity.current
        val edgeMarginPx = with(density) { 8.dp.toPx() }
        val quickBarHeightPx = with(density) { 46.dp.toPx() }

        val aspectRatio = pipState.heightToWidthRatio(layoutMode)
        val maxAllowedWidthPx = minOf(containerW * 0.72f, (containerH * 0.72f) / aspectRatio)
            .coerceAtLeast(containerW * 0.20f)
        val maxWidthFraction = (maxAllowedWidthPx / containerW).coerceIn(0.20f, 0.72f)

        val pipWidthPx = (containerW * pipState.widthFraction)
            .coerceIn(containerW * 0.20f, maxAllowedWidthPx)
        val pipHeightPx = (pipWidthPx * aspectRatio).coerceAtMost(containerH * 0.75f)

        val minLeftPx = edgeMarginPx
        val maxLeftPx = (containerW - pipWidthPx - edgeMarginPx).coerceAtLeast(minLeftPx)
        val minTopPx = edgeMarginPx
        val maxTopPx = (containerH - pipHeightPx - edgeMarginPx).coerceAtLeast(minTopPx)

        val clampedLeftPx = (pipState.centerXFraction * containerW - pipWidthPx / 2f)
            .coerceIn(minLeftPx, maxLeftPx)
        val clampedTopPx = (pipState.centerYFraction * containerH - pipHeightPx / 2f)
            .coerceIn(minTopPx, maxTopPx)

        val minCenterX = ((minLeftPx + pipWidthPx / 2f) / containerW).coerceIn(0.04f, 0.96f)
        val maxCenterX = ((maxLeftPx + pipWidthPx / 2f) / containerW).coerceIn(minCenterX, 0.96f)
        val minCenterY = ((minTopPx + pipHeightPx / 2f) / containerH).coerceIn(0.04f, 0.96f)
        val maxCenterY = ((maxTopPx + pipHeightPx / 2f) / containerH).coerceIn(minCenterY, 0.96f)

        val latestOnTransform by rememberUpdatedState(onTransformPip)
        val latestOnDragChanged by rememberUpdatedState(onDraggingChanged)
        val latestHasCamera by rememberUpdatedState(hasCameraPermission)
        val latestRequestPerms by rememberUpdatedState(onRequestPermissions)
        val latestMinX by rememberUpdatedState(minCenterX)
        val latestMaxX by rememberUpdatedState(maxCenterX)
        val latestMinY by rememberUpdatedState(minCenterY)
        val latestMaxY by rememberUpdatedState(maxCenterY)
        val latestMaxW by rememberUpdatedState(maxWidthFraction)

        LaunchedEffect(minCenterX, maxCenterX, minCenterY, maxCenterY, maxWidthFraction) {
            onClampPipToSafeBounds(minCenterX, maxCenterX, minCenterY, maxCenterY, maxWidthFraction)
        }

        // Clean full-canvas alignment guides while dragging/resizing the camera
        AnimatedVisibility(
            visible = isDraggingPip,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.fillMaxSize()
        ) {
            val nearCenterX = abs(pipState.centerXFraction - 0.5f) < 0.035f
            val nearCenterY = abs(pipState.centerYFraction - 0.5f) < 0.035f
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawLine(
                    color = if (nearCenterX) ElectricCyan.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = if (nearCenterX) 1.8.dp.toPx() else 1.dp.toPx(),
                    pathEffect = if (nearCenterX) null else dash
                )
                drawLine(
                    color = if (nearCenterY) ElectricCyan.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
                    start = Offset(0f, cy),
                    end = Offset(size.width, cy),
                    strokeWidth = if (nearCenterY) 1.8.dp.toPx() else 1.dp.toPx(),
                    pathEffect = if (nearCenterY) null else dash
                )
            }
        }

        val pipWidthDp = with(density) { pipWidthPx.toDp() }
        val pipHeightDp = with(density) { pipHeightPx.toDp() }

        val spaceBelowPx = (containerH - edgeMarginPx) - (clampedTopPx + pipHeightPx)
        val spaceAbovePx = clampedTopPx - edgeMarginPx
        val quickBarPlacement = when {
            spaceBelowPx >= quickBarHeightPx -> QuickBarPlacement.BELOW
            spaceAbovePx >= quickBarHeightPx -> QuickBarPlacement.ABOVE
            else -> QuickBarPlacement.INSIDE_BOTTOM
        }

        val pipLeftInt = clampedLeftPx.roundToInt()
        val pipTopInt = clampedTopPx.roundToInt()

        // Floating Draggable & Pinch-Resizable PiP Camera Box
        Box(
            modifier = Modifier
                .offset { IntOffset(pipLeftInt, pipTopInt) }
                .size(pipWidthDp, pipHeightDp)
                .then(
                    if (!isCutout) {
                        Modifier
                            .shadow(14.dp, pipShape, ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(pipShape)
                            .background(StudioVoid)
                            .border(borderWidth, borderBrush, pipShape)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .then(
                                if (showQuickActions || uiState.isReactingNow || isDraggingPip) {
                                    Modifier.border(
                                        width = if (uiState.isReactingNow || isDraggingPip) 2.dp else 1.dp,
                                        brush = if (uiState.isReactingNow || isDraggingPip) {
                                            borderBrush
                                        } else {
                                            Brush.linearGradient(
                                                listOf(
                                                    ElectricCyan.copy(alpha = 0.55f),
                                                    ElectricCyan.copy(alpha = 0.25f)
                                                )
                                            )
                                        },
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                    }
                )
                .pointerInput(containerW, containerH) {
                    awaitEachGesture {
                        var zoom = 1f
                        var pan = Offset.Zero
                        var pastTouchSlop = false
                        val touchSlop = viewConfiguration.touchSlop

                        awaitFirstDown(requireUnconsumed = false)
                        try {
                            do {
                                val event = awaitPointerEvent()
                                val canceled = event.changes.any { it.isConsumed }
                                if (!canceled) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()

                                    if (!pastTouchSlop) {
                                        zoom *= zoomChange
                                        pan += panChange
                                        val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                        val zoomMotion = abs(1f - zoom) * centroidSize
                                        val panMotion = pan.getDistance()
                                        if (zoomMotion > touchSlop || panMotion > touchSlop || event.changes.size > 1) {
                                            pastTouchSlop = true
                                            latestOnDragChanged(true)
                                        }
                                    }

                                    if (pastTouchSlop) {
                                        if (zoomChange != 1f || panChange != Offset.Zero) {
                                            latestOnTransform(
                                                panChange.x / containerW,
                                                panChange.y / containerH,
                                                zoomChange,
                                                latestMinX,
                                                latestMaxX,
                                                latestMinY,
                                                latestMaxY,
                                                latestMaxW
                                            )
                                        }
                                        event.changes.forEach {
                                            if (it.positionChanged()) {
                                                it.consume()
                                            }
                                        }
                                    }
                                }
                            } while (!canceled && event.changes.any { it.pressed })

                            if (!pastTouchSlop) {
                                if (!latestHasCamera) {
                                    latestRequestPerms()
                                } else {
                                    showQuickActions = !showQuickActions
                                }
                            }
                        } finally {
                            if (pastTouchSlop) {
                                latestOnDragChanged(false)
                            }
                        }
                    }
                }
                .testTag("floating_pip_camera_overlay"),
            contentAlignment = Alignment.Center
        ) {
            if (!hasCameraPermission) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xD910141E))
                        .padding(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = stringResource(R.string.studio_grant_permissions),
                        tint = CoralCrimson,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Permitir câmera",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                val hasLiveCutout = isCutout && cameraController.cutoutBitmap != null

                // Keep shared PreviewView attached so CameraX stays live; hide behind cutout bitmap
                AndroidView(
                    factory = { cameraController.obtainDetachedPreviewView() },
                    update = { },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (hasLiveCutout) 0f else 1f)
                        .graphicsLayer {
                            scaleX = if (uiState.isFrontCamera && !uiState.isCameraMirrored) -1f else 1f
                        }
                )

                if (isCutout) {
                    val bmp = cameraController.cutoutBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = stringResource(R.string.layout_pip_cutout),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Surface(
                            color = Color(0xCC0A0D14),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = ElectricCyan,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = stringResource(R.string.pip_cutout_warming),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                        }
                    }
                }
            }

            if (quickBarPlacement == QuickBarPlacement.INSIDE_BOTTOM) {
                AnimatedVisibility(
                    visible = showQuickActions && hasCameraPermission && !uiState.isRecording && !isDraggingPip,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp)
                ) {
                    PipQuickActionsRow(
                        isCameraMirrored = uiState.isCameraMirrored,
                        onToggleCameraLens = onToggleCameraLens,
                        onToggleMirror = onToggleMirror,
                        onResetPip = onResetPip
                    )
                }
            }
        }

        if (quickBarPlacement != QuickBarPlacement.INSIDE_BOTTOM) {
            val pillWidthApproxPx = with(density) { 126.dp.toPx() }
            val pillX = (clampedLeftPx + (pipWidthPx - pillWidthApproxPx) / 2f)
                .coerceIn(edgeMarginPx, (containerW - pillWidthApproxPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                .roundToInt()
            val gapPx = with(density) { 6.dp.toPx() }
            val pillY = if (quickBarPlacement == QuickBarPlacement.BELOW) {
                (clampedTopPx + pipHeightPx + gapPx).roundToInt()
            } else {
                (clampedTopPx - quickBarHeightPx - gapPx).coerceAtLeast(edgeMarginPx).roundToInt()
            }

            AnimatedVisibility(
                visible = showQuickActions && hasCameraPermission && !uiState.isRecording && !isDraggingPip,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.offset { IntOffset(pillX, pillY) }
            ) {
                PipQuickActionsRow(
                    isCameraMirrored = uiState.isCameraMirrored,
                    onToggleCameraLens = onToggleCameraLens,
                    onToggleMirror = onToggleMirror,
                    onResetPip = onResetPip
                )
            }
        }
    }
}

private enum class QuickBarPlacement {
    BELOW,
    ABOVE,
    INSIDE_BOTTOM
}

@Composable
private fun PipQuickActionsRow(
    isCameraMirrored: Boolean,
    onToggleCameraLens: () -> Unit,
    onToggleMirror: () -> Unit,
    onResetPip: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xE610141E))
            .border(1.dp, StudioOutlineSubtle, RoundedCornerShape(50))
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(
            onClick = onToggleCameraLens,
            modifier = Modifier
                .size(36.dp)
                .minimumInteractiveComponentSize()
                .testTag("pip_flip_camera_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Cameraswitch,
                contentDescription = stringResource(R.string.cd_flip_camera),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(17.dp)
            )
        }
        IconButton(
            onClick = onToggleMirror,
            modifier = Modifier
                .size(36.dp)
                .minimumInteractiveComponentSize()
                .testTag("pip_mirror_camera_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Flip,
                contentDescription = stringResource(R.string.cd_mirror_camera),
                tint = if (isCameraMirrored) ElectricCyan else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(17.dp)
            )
        }
        IconButton(
            onClick = onResetPip,
            modifier = Modifier
                .size(36.dp)
                .minimumInteractiveComponentSize()
                .testTag("pip_reset_position_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.CenterFocusStrong,
                contentDescription = stringResource(R.string.cd_reset_pip),
                tint = ElectricCyan,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/**
 * Sleek 4-option Layout Mode Switcher Pill Bar:
 *  - Dividida (top/bottom split screen)
 *  - Quadrado (full-screen 9:16 + draggable rounded square PiP)
 *  - Redondo (full-screen 9:16 + draggable circular PiP)
 *  - Recorte (full-screen 9:16 + draggable on-device AI person cutout)
 */
@Composable
fun LayoutModeSelectorBar(
    selectedMode: ReactLayoutMode,
    onSelectMode: (ReactLayoutMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(50))
            .background(Color(0xD910141E))
            .border(1.dp, StudioOutlineSubtle, RoundedCornerShape(50))
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        ReactLayoutMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val icon = when (mode) {
                ReactLayoutMode.SPLIT_SCREEN -> Icons.Rounded.Splitscreen
                ReactLayoutMode.PIP_SQUARE -> Icons.Rounded.PictureInPictureAlt
                ReactLayoutMode.PIP_CIRCLE -> Icons.Rounded.AccountCircle
                ReactLayoutMode.PIP_CUTOUT -> Icons.Rounded.AutoFixHigh
            }
            val labelRes = when (mode) {
                ReactLayoutMode.SPLIT_SCREEN -> R.string.layout_split
                ReactLayoutMode.PIP_SQUARE -> R.string.layout_pip_square
                ReactLayoutMode.PIP_CIRCLE -> R.string.layout_pip_circle
                ReactLayoutMode.PIP_CUTOUT -> R.string.layout_pip_cutout
            }
            val accent = if (mode == ReactLayoutMode.PIP_CUTOUT) CoralCrimson else ElectricCyan

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) accent else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("layout_mode_${mode.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(labelRes),
                    tint = if (selected) StudioVoid else accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) StudioVoid else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
