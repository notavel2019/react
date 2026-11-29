package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.StudioUiState
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioMonoStyle
import com.example.ui.theme.StudioOutlineSubtle
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioVoid
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Tactile DJ-style video controller for effortless one-thumb reacting while speaking:
 * - Circular Vinyl Jog Wheel (spin or slide left/right to scrub smoothly; tap center for Play/Pause)
 * - Sliding Tape / Needle-Search Bar (drag left/right for instant timeline scrubbing)
 * - Quick Jump Pads (-5s, -1s, +1s, +5s) + Pioneer-style CUE button (tap to set/return, long-press to move)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DjTurntableDeck(
    uiState: StudioUiState,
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
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val duration = uiState.durationMs.coerceAtLeast(1L)
    val currentPos = uiState.currentPositionMs.coerceIn(0L, duration)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0xD9080A10), Color(0xF5080A10))
                )
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Floating Live Scratch Delta HUD while dragging the DJ platter or tape bar
        AnimatedVisibility(
            visible = uiState.isDjScrubbing,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val delta = uiState.djScrubDeltaMs
            val isForward = delta >= 0L
            val accent = if (isForward) ElectricCyan else CoralCrimson
            val deltaSeconds = abs(delta) / 1000f
            val sign = if (isForward) "+" else "-"
            val arrow = if (isForward) "⏩" else "⏪"
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xEB0E1420),
                modifier = Modifier
                    .border(1.5.dp, accent.copy(alpha = 0.85f), RoundedCornerShape(50))
                    .testTag("dj_scrub_hud")
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%s %s%.1fs  ·  %s",
                        arrow,
                        sign,
                        deltaSeconds,
                        formatTimecode(currentPos)
                    ),
                    style = StudioMonoStyle.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Row 1: Sliding DJ Magnetic Tape / Timeline Bar + Timecode + Speed + DJ Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = formatTimecode(currentPos),
                style = StudioMonoStyle,
                color = if (uiState.isDjScrubbing) ElectricCyan else MaterialTheme.colorScheme.onSurface
            )

            DjTapeScrubBar(
                currentPositionMs = currentPos,
                durationMs = duration,
                cuePositionMs = uiState.djCuePositionMs,
                markerPositionsMs = uiState.reactionMarkers.map { it.videoPositionMs },
                isScrubbing = uiState.isDjScrubbing,
                onScrubStart = onDjScrubStart,
                onScrubDelta = { deltaMs ->
                    onDjScrubMove(deltaMs)
                },
                onScrubEnd = onDjScrubEnd,
                onSeekToAbsolute = onSeekTo,
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
            )

            Text(
                text = formatTimecode(uiState.durationMs),
                style = StudioMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                onClick = onCycleSpeed,
                shape = RoundedCornerShape(8.dp),
                color = Color(0xCC171D2B),
                modifier = Modifier.testTag("video_speed_button")
            ) {
                Text(
                    text = "${uiState.playbackSpeed}x",
                    style = StudioMonoStyle,
                    color = ElectricCyan,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                )
            }

            Surface(
                onClick = onToggleDjExpanded,
                shape = RoundedCornerShape(8.dp),
                color = if (uiState.isDjDeckExpanded) {
                    ElectricCyan.copy(alpha = 0.22f)
                } else {
                    Color(0xCC171D2B)
                },
                modifier = Modifier
                    .border(
                        1.dp,
                        if (uiState.isDjDeckExpanded) ElectricCyan else StudioOutlineSubtle,
                        RoundedCornerShape(8.dp)
                    )
                    .testTag("dj_mode_toggle_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = stringResource(R.string.cd_dj_toggle),
                        tint = if (uiState.isDjDeckExpanded) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = stringResource(R.string.dj_mode_label),
                        style = StudioMonoStyle.copy(fontWeight = FontWeight.Bold),
                        color = if (uiState.isDjDeckExpanded) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Row 2: Full DJ Turntable Console OR Compact Playback Buttons
        AnimatedVisibility(
            visible = uiState.isDjDeckExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left DJ Jump Pads: -5s and -1s
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DjJumpPad(
                        label = "-5s",
                        accent = CoralCrimson,
                        contentDesc = stringResource(R.string.cd_rewind),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSeekBy(-5_000L)
                        },
                        modifier = Modifier.testTag("video_rewind_button")
                    )
                    DjJumpPad(
                        label = "-1s",
                        accent = CoralCrimson.copy(alpha = 0.85f),
                        contentDesc = stringResource(R.string.cd_dj_rewind_short),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSeekBy(-1_000L)
                        },
                        modifier = Modifier.testTag("dj_rewind_1s_button")
                    )
                }

                // Center HERO: Rotating Tactile DJ Vinyl Jog Wheel with Center Play/Pause
                DjJogWheelPlatter(
                    isPlaying = uiState.isPlaying,
                    isScrubbing = uiState.isDjScrubbing,
                    scrubDeltaMs = uiState.djScrubDeltaMs,
                    currentPositionMs = currentPos,
                    durationMs = duration,
                    onTogglePlayPause = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTogglePlayPause()
                    },
                    onScrubStart = onDjScrubStart,
                    onScrubDelta = onDjScrubMove,
                    onScrubEnd = onDjScrubEnd,
                    modifier = Modifier.size(76.dp)
                )

                // Right DJ Jump Pads: +1s, +5s, and CUE
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DjJumpPad(
                        label = "+1s",
                        accent = ElectricCyan.copy(alpha = 0.85f),
                        contentDesc = stringResource(R.string.cd_dj_forward_short),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSeekBy(1_000L)
                        },
                        modifier = Modifier.testTag("dj_forward_1s_button")
                    )
                    DjJumpPad(
                        label = "+5s",
                        accent = ElectricCyan,
                        contentDesc = stringResource(R.string.cd_forward),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSeekBy(5_000L)
                        },
                        modifier = Modifier.testTag("video_forward_button")
                    )
                    DjCuePad(
                        cuePositionMs = uiState.djCuePositionMs,
                        onTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDjCueTap()
                        },
                        onLongPress = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDjCueLongPress()
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !uiState.isDjDeckExpanded,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(
                        onClick = { onSeekBy(-5_000L) },
                        modifier = Modifier
                            .size(44.dp)
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(Color(0x99171D2B))
                            .testTag("compact_rewind_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastRewind,
                            contentDescription = stringResource(R.string.cd_rewind),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(48.dp)
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(ElectricCyan)
                            .testTag("video_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (uiState.isPlaying) R.string.cd_pause else R.string.cd_play
                            ),
                            tint = StudioVoid,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    IconButton(
                        onClick = { onSeekBy(5_000L) },
                        modifier = Modifier
                            .size(44.dp)
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(Color(0x99171D2B))
                            .testTag("compact_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = stringResource(R.string.cd_forward),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Circular DJ Vinyl Jog Wheel:
 * - Quick tap anywhere on the platter -> instant Play/Pause!
 * - Spin clockwise/counter-clockwise around the outer vinyl rim OR swipe left/right ->
 *   smooth real-time scrubbing with haptic ticks and visible vinyl rotation!
 */
@Composable
private fun DjJogWheelPlatter(
    isPlaying: Boolean,
    isScrubbing: Boolean,
    scrubDeltaMs: Long,
    currentPositionMs: Long,
    durationMs: Long,
    onTogglePlayPause: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubDelta: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestOnToggle by rememberUpdatedState(onTogglePlayPause)
    val latestOnStart by rememberUpdatedState(onScrubStart)
    val latestOnDelta by rememberUpdatedState(onScrubDelta)
    val latestOnEnd by rememberUpdatedState(onScrubEnd)
    val latestDuration by rememberUpdatedState(durationMs)

    val wheelCd = stringResource(R.string.cd_dj_jog_wheel)
    var lastHapticBucket by remember { mutableLongStateOf(0L) }

    // 1 full vinyl rotation every 3 seconds of video playback/scratch
    val vinylAngleDeg = ((currentPositionMs % 3000L) / 3000f) * 360f
    val activeAccent = when {
        !isScrubbing -> ElectricCyan
        scrubDeltaMs >= 0L -> ElectricCyan
        else -> CoralCrimson
    }

    Box(
        modifier = modifier
            .semantics { contentDescription = wheelCd }
            .clip(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = (minOf(size.width, size.height) / 2f).coerceAtLeast(1f)
                    val touchSlopPx = 8f

                    var prevPos = down.position
                    var totalMovedPx = 0f
                    var startedScrub = false
                    var accumulatedMs = 0f

                    // Scale scrub speed gently: ~3.5s per full rotation or full platter sweep,
                    // slightly faster on longer videos so scrubbing always feels effortless.
                    val msPerFullTurn = (latestDuration.toFloat() * 0.14f).coerceIn(3200f, 12000f)
                    val msPerPlatterWidth = (latestDuration.toFloat() * 0.12f).coerceIn(2800f, 10000f)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (startedScrub) {
                                latestOnEnd()
                            } else if (totalMovedPx <= touchSlopPx * 1.6f) {
                                latestOnToggle()
                            }
                            break
                        }

                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            totalMovedPx += hypot(delta.x, delta.y)
                            if (!startedScrub && totalMovedPx > touchSlopPx) {
                                startedScrub = true
                                lastHapticBucket = 0L
                                latestOnStart()
                            }

                            if (startedScrub) {
                                change.consume()
                                val curPos = change.position
                                val distFromCenter = hypot(curPos.x - cx, curPos.y - cy)

                                val deltaMs = if (distFromCenter >= radius * 0.48f) {
                                    // Outer vinyl rim: true circular DJ rotation!
                                    val prevAngle = atan2(prevPos.y - cy, prevPos.x - cx)
                                    val curAngle = atan2(curPos.y - cy, curPos.x - cx)
                                    var dAngle = curAngle - prevAngle
                                    if (dAngle > PI) dAngle -= (2.0 * PI).toFloat()
                                    if (dAngle < -PI) dAngle += (2.0 * PI).toFloat()
                                    (dAngle / (2f * PI.toFloat())) * msPerFullTurn
                                } else {
                                    // Center sweep: intuitive horizontal left/right scratch!
                                    (delta.x / (radius * 2f)) * msPerPlatterWidth
                                }

                                accumulatedMs += deltaMs
                                val roundedMs = accumulatedMs.toLong()
                                latestOnDelta(roundedMs)

                                val bucket = roundedMs / 450L
                                if (bucket != lastHapticBucket) {
                                    lastHapticBucket = bucket
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                            prevPos = change.position
                        }
                    }
                }
            }
            .testTag("dj_jog_wheel"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Outer obsidian vinyl platter disc
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1D2638), Color(0xFF0D111A), Color(0xFF070A10)),
                    center = center,
                    radius = r
                ),
                radius = r,
                center = center
            )

            // Concentric vinyl micro-grooves
            val grooveRadii = listOf(0.86f, 0.76f, 0.66f, 0.56f)
            grooveRadii.forEach { frac ->
                drawCircle(
                    color = Color(0x33A0AEC6),
                    radius = r * frac,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Outer glowing ring (glows brighter while actively scratching!)
            drawCircle(
                color = if (isScrubbing) activeAccent else activeAccent.copy(alpha = 0.55f),
                radius = r - 2.dp.toPx(),
                center = center,
                style = Stroke(width = if (isScrubbing) 2.8.dp.toPx() else 1.8.dp.toPx())
            )

            // Rotating vinyl cue line + luminous platter strobe dot
            val rad = Math.toRadians(vinylAngleDeg.toDouble() - 90.0)
            val innerPt = Offset(
                x = center.x + (r * 0.52f) * cos(rad).toFloat(),
                y = center.y + (r * 0.52f) * sin(rad).toFloat()
            )
            val outerPt = Offset(
                x = center.x + (r * 0.87f) * cos(rad).toFloat(),
                y = center.y + (r * 0.87f) * sin(rad).toFloat()
            )
            drawLine(
                color = activeAccent,
                start = innerPt,
                end = outerPt,
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = activeAccent,
                radius = 3.2.dp.toPx(),
                center = outerPt
            )
        }

        // Center Play/Pause Spindle Disc
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (isScrubbing) activeAccent else ElectricCyan)
                .testTag("video_play_pause_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying && !isScrubbing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (isPlaying) R.string.cd_pause else R.string.cd_play
                ),
                tint = StudioVoid,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * Sliding DJ magnetic-tape timeline scrubber:
 * - Drag left/right anywhere along the track to scrub backward/forward smoothly while talking!
 * - Shows animated tape ticks, progress bar, CUE diamond (amber), and reaction markers (crimson).
 */
@Composable
private fun DjTapeScrubBar(
    currentPositionMs: Long,
    durationMs: Long,
    cuePositionMs: Long?,
    markerPositionsMs: List<Long>,
    isScrubbing: Boolean,
    onScrubStart: () -> Unit,
    onScrubDelta: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onSeekToAbsolute: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestDuration by rememberUpdatedState(durationMs)
    val latestOnStart by rememberUpdatedState(onScrubStart)
    val latestOnDelta by rememberUpdatedState(onScrubDelta)
    val latestOnEnd by rememberUpdatedState(onScrubEnd)
    val latestOnSeekAbs by rememberUpdatedState(onSeekToAbsolute)
    var lastBucket by remember { mutableLongStateOf(0L) }
    var dragAccumMs by remember { mutableFloatStateOf(0f) }

    val progress = (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC121723))
            .border(
                1.dp,
                if (isScrubbing) ElectricCyan.copy(alpha = 0.8f) else StudioOutlineSubtle,
                RoundedCornerShape(10.dp)
            )
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    val fraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnSeekAbs((fraction * latestDuration).toLong())
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragAccumMs = 0f
                        lastBucket = 0L
                        latestOnStart()
                    },
                    onDragEnd = {
                        latestOnEnd()
                    },
                    onDragCancel = {
                        latestOnEnd()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        // Full swipe across the tape bar covers the video duration smoothly
                        val msPerPx = (latestDuration.toFloat() / widthPx).coerceIn(12f, 220f)
                        dragAccumMs += dragAmount * msPerPx
                        val rounded = dragAccumMs.toLong()
                        latestOnDelta(rounded)

                        val bucket = rounded / 500L
                        if (bucket != lastBucket) {
                            lastBucket = bucket
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                )
            }
            .testTag("video_scrubber_slider")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val playheadX = w * progress

            // Active progress glow bar
            drawRoundRect(
                color = ElectricCyan.copy(alpha = 0.24f),
                topLeft = Offset.Zero,
                size = Size(playheadX, h),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )

            // Moving DJ ruler ticks along the tape
            val tickSpacing = 8.dp.toPx()
            val phaseOffset = -((currentPositionMs % 1000L) / 1000f) * tickSpacing * 2f
            var x = phaseOffset
            var idx = 0
            while (x < w) {
                if (x >= 2f) {
                    val isMajor = idx % 4 == 0
                    val tickH = if (isMajor) h * 0.46f else h * 0.24f
                    val topY = (h - tickH) / 2f
                    drawLine(
                        color = if (x <= playheadX) {
                            ElectricCyan.copy(alpha = if (isMajor) 0.75f else 0.35f)
                        } else {
                            Color(0x44A0AEC6)
                        },
                        start = Offset(x, topY),
                        end = Offset(x, topY + tickH),
                        strokeWidth = if (isMajor) 1.4.dp.toPx() else 1.dp.toPx()
                    )
                }
                x += tickSpacing
                idx++
            }

            // Reaction markers (CoralCrimson dots)
            markerPositionsMs.forEach { mPos ->
                val mx = w * (mPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                drawCircle(
                    color = CoralCrimson,
                    radius = 3.dp.toPx(),
                    center = Offset(mx, h - 5.dp.toPx())
                )
            }

            // DJ CUE point diamond marker (SignalAmber)
            if (cuePositionMs != null && durationMs > 0L) {
                val cx = w * (cuePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val d = 4.5.dp.toPx()
                val path = Path().apply {
                    moveTo(cx, 2.dp.toPx())
                    lineTo(cx + d, 2.dp.toPx() + d)
                    lineTo(cx, 2.dp.toPx() + d * 2f)
                    lineTo(cx - d, 2.dp.toPx() + d)
                    close()
                }
                drawPath(path = path, color = SignalAmber)
            }

            // Playhead needle line
            drawLine(
                color = if (isScrubbing) Color.White else ElectricCyan,
                start = Offset(playheadX, 2.dp.toPx()),
                end = Offset(playheadX, h - 2.dp.toPx()),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun DjJumpPad(
    label: String,
    accent: Color,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceElevated.copy(alpha = 0.92f),
        modifier = modifier
            .width(46.dp)
            .height(48.dp)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .semantics { contentDescription = contentDesc }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = StudioMonoStyle.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                ),
                color = accent
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DjCuePad(
    cuePositionMs: Long?,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val hasCue = cuePositionMs != null
    val cueCd = stringResource(R.string.cd_dj_cue)
    Box(
        modifier = Modifier
            .width(50.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (hasCue) SignalAmber.copy(alpha = 0.22f) else StudioSurfaceElevated.copy(alpha = 0.92f)
            )
            .border(
                width = if (hasCue) 1.5.dp else 1.dp,
                color = if (hasCue) SignalAmber else SignalAmber.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .semantics { contentDescription = cueCd }
            .testTag("dj_cue_button"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(R.string.dj_cue_label),
                style = StudioMonoStyle.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                ),
                color = SignalAmber
            )
            if (cuePositionMs != null) {
                Text(
                    text = formatTimecode(cuePositionMs),
                    style = StudioMonoStyle.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
