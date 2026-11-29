package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.StudioAudioEngine
import com.example.billing.PlayBillingManager
import com.example.billing.PlayBillingSnapshot
import com.example.billing.TrialEntitlementManager
import com.example.billing.TrialSnapshot
import com.example.data.AudioPreferencesRepository
import com.example.firebase.AccessControlEntry
import com.example.firebase.AccessControlRepository
import com.example.firebase.AccessOverrideStatus
import com.example.firebase.isOwnerAdminEmail
import com.example.firebase.normalizeEmail
import com.example.media.InstagramLinkResolver
import com.example.media.SplitScreenVideoExporter
import com.example.model.ActiveSheet
import com.example.model.AudioPanelTab
import com.example.model.AudioSettingsState
import com.example.model.AutoReactMode
import com.example.model.ExportStatus
import com.example.model.HeadphoneEqProfile
import com.example.model.PipCameraOverlayState
import com.example.model.ReactLayoutMode
import com.example.model.ReactionMarker
import com.example.model.RecordedTake
import com.example.model.SourcePlaybackSegment
import com.example.model.SplitRatioPreset
import com.example.model.StudioUiState
import com.example.model.SubscriptionAccessState
import com.example.model.SubscriptionUiState
import com.example.model.VideoAspectPreset
import com.example.model.VideoSourceType
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

sealed class PlayerCommand {
    data object Play : PlayerCommand()
    data object Pause : PlayerCommand()
    data class SeekBy(val deltaMs: Long) : PlayerCommand()
    data class SeekTo(val positionMs: Long) : PlayerCommand()
    data object DjScrubStart : PlayerCommand()
    data class DjScrubPreview(val positionMs: Long) : PlayerCommand()
    data class DjScrubEnd(val positionMs: Long, val resumePlayback: Boolean) : PlayerCommand()
    data class SetSpeed(val speed: Float) : PlayerCommand()
}

class ReactStudioViewModel(
    application: Application,
    private val userId: String,
    userEmail: String,
    private val accessControlRepo: AccessControlRepository
) : AndroidViewModel(application) {

    private val normalizedUserEmail: String = normalizeEmail(userEmail)
    private val isAdminOwner: Boolean = isOwnerAdminEmail(normalizedUserEmail)

    private val prefsRepo = AudioPreferencesRepository(application)
    private val splitExporter = SplitScreenVideoExporter(application)
    private val billingManager = PlayBillingManager(application)
    private val trialManager = TrialEntitlementManager(application, prefsRepo)
    val audioEngine = StudioAudioEngine(application)

    private val _uiState = MutableStateFlow(
        StudioUiState(
            noiseSuppressorSupported = audioEngine.noiseSuppressorSupported,
            echoCancelerSupported = audioEngine.echoCancelerSupported,
            agcSupported = audioEngine.agcSupported
        )
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val _playerCommands = MutableSharedFlow<PlayerCommand>(extraBufferCapacity = 16)
    val playerCommands: SharedFlow<PlayerCommand> = _playerCommands.asSharedFlow()

    private var recordingTimerJob: Job? = null
    private var autoResumeJob: Job? = null
    private var exportJob: Job? = null
    private var trialTickerJob: Job? = null
    private var latestTrialSnapshot: TrialSnapshot? = null
    private var latestMyAccessControl: AccessControlEntry? = null
    private var lastAutoMarkerAtMs = 0L
    private var wasPlayingBeforeAutoPause = false
    private var lastSpeakingState = false
    private var djScrubOriginMs = 0L
    private var wasPlayingBeforeDjScrub = false
    private var lastDjPreviewEmitAtMs = 0L
    private var seekSettleUntilMs = 0L

    // Exact hardware-clocked top-video timeline recorded during active camera capture
    private val recordedSegments = mutableListOf<SourcePlaybackSegment>()
    private var activeSegRecStartMs = 0L
    private var activeSegSourceStartMs = 0L
    private var activeSegLastSourceMs = 0L
    private var activeSegLastRecMs = 0L
    private var activeSegIsPaused = false
    private var recordingSmoothedDb = -60f
    private var recordingSpeechStartAtMs = 0L
    private var recordingLastSpeechAtMs = 0L
    private var recordingSpeakingState = false

    init {
        _uiState.update { state ->
            state.copy(
                subscription = state.subscription.copy(
                    userEmail = normalizedUserEmail,
                    isAdminOwner = isAdminOwner,
                    accessState = if (isAdminOwner) {
                        SubscriptionAccessState.ADMIN_OWNER
                    } else {
                        SubscriptionAccessState.CHECKING
                    }
                )
            )
        }
        loadInitialPreferences()
        observeAudioTelemetry()
        observeBillingAndTrial()
        observeRemoteAccessControl()
        refreshRecordedTakes()
    }

    private fun loadInitialPreferences() {
        viewModelScope.launch {
            val savedAudio = prefsRepo.audioSettingsFlow.first()
            val savedSplit = prefsRepo.splitRatioFlow.first()
            val savedLayout = prefsRepo.layoutModeFlow.first()
            audioEngine.updateSettings(savedAudio)
            _uiState.update {
                it.copy(
                    audioSettings = savedAudio,
                    splitRatio = savedSplit,
                    layoutMode = savedLayout
                )
            }
        }
    }

    private fun observeRemoteAccessControl() {
        if (!isAdminOwner && normalizedUserEmail.isNotBlank()) {
            viewModelScope.launch {
                try {
                    accessControlRepo.observeMyAccessControl(normalizedUserEmail).collect { entry ->
                        latestMyAccessControl = entry
                        recomputeSubscriptionUi(billingManager.snapshot.value, latestTrialSnapshot)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val ffe = e as? FirebaseFirestoreException ?: e.cause as? FirebaseFirestoreException
                    Log.w("ReactStudioVM", "Remote access listener unavailable (${ffe?.code})", e)
                }
            }
        }

        if (isAdminOwner) {
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        subscription = it.subscription.copy(
                            isAdminLoading = true,
                            adminErrorMessage = null
                        )
                    )
                }
                try {
                    accessControlRepo.observeAllAccessControls().collect { entries ->
                        _uiState.update {
                            it.copy(
                                subscription = it.subscription.copy(
                                    adminEntries = entries,
                                    isAdminLoading = false,
                                    adminErrorMessage = null
                                )
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val ffe = e as? FirebaseFirestoreException ?: e.cause as? FirebaseFirestoreException
                    val message = when (ffe?.code) {
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            "Permissão negada ao carregar regras. Verifique se está logado com lojadolar@gmail.com."
                        FirebaseFirestoreException.Code.UNAVAILABLE ->
                            "Sem conexão com o servidor de acessos no momento."
                        else -> "Erro ao sincronizar controle de acessos."
                    }
                    _uiState.update {
                        it.copy(
                            subscription = it.subscription.copy(
                                isAdminLoading = false,
                                adminErrorMessage = message
                            )
                        )
                    }
                }
            }
        }
    }

    private fun observeBillingAndTrial() {
        billingManager.startConnection()
        viewModelScope.launch {
            latestTrialSnapshot = trialManager.evaluateTrial()
            recomputeSubscriptionUi(billingManager.snapshot.value, latestTrialSnapshot)
        }
        viewModelScope.launch {
            billingManager.snapshot.collect { billing ->
                recomputeSubscriptionUi(billing, latestTrialSnapshot)
            }
        }
        trialTickerJob?.cancel()
        trialTickerJob = viewModelScope.launch {
            while (true) {
                delay(60_000L)
                latestTrialSnapshot = trialManager.evaluateTrial()
                recomputeSubscriptionUi(billingManager.snapshot.value, latestTrialSnapshot)
            }
        }
    }

    private fun recomputeSubscriptionUi(
        billing: PlayBillingSnapshot,
        trial: TrialSnapshot?
    ) {
        val remoteStatus = latestMyAccessControl?.parsedStatus
        val accessState = when {
            isAdminOwner -> SubscriptionAccessState.ADMIN_OWNER
            remoteStatus == AccessOverrideStatus.BLOCKED -> SubscriptionAccessState.BLOCKED_BY_ADMIN
            remoteStatus == AccessOverrideStatus.ALLOWED -> SubscriptionAccessState.COMPLIMENTARY_PRO
            billing.isSubscribed -> SubscriptionAccessState.PRO_SUBSCRIBED
            billing.isPendingPayment -> SubscriptionAccessState.PENDING_PAYMENT
            trial == null -> SubscriptionAccessState.CHECKING
            trial.isTrialActive -> SubscriptionAccessState.TRIAL_ACTIVE
            else -> SubscriptionAccessState.TRIAL_EXPIRED
        }
        val blockReason = if (accessState == SubscriptionAccessState.BLOCKED_BY_ADMIN) {
            latestMyAccessControl?.note?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(
                subscription = state.subscription.copy(
                    accessState = accessState,
                    userEmail = normalizedUserEmail,
                    isAdminOwner = isAdminOwner,
                    blockReason = blockReason,
                    trialRemainingMs = trial?.remainingMs ?: state.subscription.trialRemainingMs,
                    trialEndsAtMs = trial?.trialEndsAtMs ?: state.subscription.trialEndsAtMs,
                    isClockTampered = trial?.isClockTampered ?: false,
                    formattedAnnualPrice = billing.formattedAnnualPrice,
                    hasPlayFreeTrialOffer = billing.hasPlayFreeTrialOffer,
                    isBillingLoading = billing.isLoading,
                    isBillingUnavailable = billing.isBillingUnavailable,
                    billingMessage = billing.billingMessage
                )
            )
        }
    }

    private fun observeAudioTelemetry() {
        viewModelScope.launch {
            audioEngine.telemetry.collect { telemetry ->
                val currentBars = _uiState.value.waveformBars
                val nextBars = currentBars.drop(1) + telemetry.normalizedLevel.coerceIn(0.05f, 1f)

                _uiState.update { state ->
                    val autoMonitorAllowed = telemetry.hasHeadphones && state.audioSettings.headphoneMonitoringEnabled
                    state.copy(
                        currentMicDb = telemetry.currentDb,
                        waveformBars = nextBars,
                        isSpeaking = telemetry.isSpeaking,
                        inputDevices = telemetry.inputDevices,
                        outputDevices = telemetry.outputDevices,
                        hasHeadphonesConnected = telemetry.hasHeadphones,
                        activeInputName = telemetry.activeInputName,
                        activeOutputName = telemetry.activeOutputName,
                        audioSettings = if (!telemetry.hasHeadphones && state.audioSettings.headphoneMonitoringEnabled) {
                            state.audioSettings.copy(headphoneMonitoringEnabled = autoMonitorAllowed)
                        } else {
                            state.audioSettings
                        }
                    )
                }

                handleVoiceActivityTransition(telemetry.isSpeaking, telemetry.currentDb)
            }
        }
    }

    private fun handleVoiceActivityTransition(isSpeaking: Boolean, currentDb: Float) {
        if (isSpeaking == lastSpeakingState) return
        lastSpeakingState = isSpeaking

        val state = _uiState.value
        val settings = state.audioSettings
        if (!settings.autoReactEnabled) {
            if (state.isAutoDuckingActive || state.isAutoPausedByVoice) {
                _uiState.update { it.copy(isAutoDuckingActive = false, isAutoPausedByVoice = false) }
            }
            return
        }

        if (isSpeaking) {
            autoResumeJob?.cancel()
            val now = System.currentTimeMillis()
            if (state.sourceVideoUri != null && now - lastAutoMarkerAtMs >= 4500L) {
                lastAutoMarkerAtMs = now
                addReactionMarker(isAuto = true, peakDb = currentDb)
            }

            if (state.sourceVideoType == VideoSourceType.INSTAGRAM_EMBED) return

            when (settings.autoReactMode) {
                AutoReactMode.DUCK_VIDEO -> {
                    _uiState.update { it.copy(isAutoDuckingActive = true) }
                }
                AutoReactMode.AUTO_PAUSE -> {
                    if (state.isPlaying && state.sourceVideoUri != null) {
                        wasPlayingBeforeAutoPause = true
                        _uiState.update { it.copy(isAutoPausedByVoice = true) }
                        _playerCommands.tryEmit(PlayerCommand.Pause)
                    }
                }
                AutoReactMode.HIGHLIGHT_ONLY -> Unit
            }
        } else {
            if (state.isAutoDuckingActive) {
                _uiState.update { it.copy(isAutoDuckingActive = false) }
            }
            if (wasPlayingBeforeAutoPause && state.isAutoPausedByVoice) {
                val delayMs = (settings.autoResumeDelaySec * 1000L).toLong().coerceIn(700L, 5000L)
                autoResumeJob?.cancel()
                autoResumeJob = viewModelScope.launch {
                    delay(delayMs)
                    if (!_uiState.value.isSpeaking && !_uiState.value.isManualReacting) {
                        wasPlayingBeforeAutoPause = false
                        _uiState.update { it.copy(isAutoPausedByVoice = false) }
                        _playerCommands.tryEmit(PlayerCommand.Play)
                    }
                }
            }
        }
    }

    fun startAudioMonitoring() {
        audioEngine.startMicrophoneMonitor()
    }

    fun stopAudioMonitoring() {
        audioEngine.stopMicrophoneMonitor()
    }

    fun attachExoPlayerAudioSession(sessionId: Int) {
        audioEngine.attachPlayerEqualizer(sessionId, _uiState.value.audioSettings.eqProfile)
    }

    // --- Source Video & Instagram / Reels Link Loader ---

    fun loadSourceVideo(uri: Uri) {
        val title = resolveDisplayName(uri)
        _uiState.update {
            it.copy(
                sourceVideoUri = uri.toString(),
                sourceOriginalLink = null,
                sourceVideoType = VideoSourceType.LOCAL_VIDEO,
                sourceVideoTitle = title,
                currentPositionMs = 0L,
                durationMs = 0L,
                djCuePositionMs = null,
                isDjScrubbing = false,
                djScrubDeltaMs = 0L,
                isAutoPausedByVoice = false,
                isManualReacting = false,
                framing = it.framing.copy(
                    scale = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f,
                    aspectPreset = VideoAspectPreset.FILL
                )
            )
        }
        // Immediately probe true display dimensions (including rotation) so frame 0 is never distorted
        viewModelScope.launch(Dispatchers.IO) {
            probeVideoDimensions(uri)?.let { (w, h) ->
                _uiState.update { state ->
                    if (state.sourceVideoUri == uri.toString()) {
                        state.copy(videoNaturalWidth = w, videoNaturalHeight = h)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun loadSourceVideoUrl(rawUrl: String) {
        if (rawUrl.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingLink = true) }
            val result = InstagramLinkResolver.resolve(rawUrl)
            result.fold(
                onSuccess = { resolved ->
                    _uiState.update {
                        it.copy(
                            isResolvingLink = false,
                            sourceVideoUri = resolved.playableUri,
                            sourceOriginalLink = resolved.originalLink,
                            sourceVideoType = resolved.sourceType,
                            sourceVideoTitle = resolved.title,
                            currentPositionMs = 0L,
                            durationMs = 0L,
                            activeSheet = ActiveSheet.NONE,
                            isAutoPausedByVoice = false,
                            isManualReacting = false,
                            framing = it.framing.copy(
                                scale = 1f,
                                offsetXFraction = 0f,
                                offsetYFraction = 0f,
                                aspectPreset = VideoAspectPreset.FILL
                            ),
                            statusToast = if (resolved.sourceType == VideoSourceType.INSTAGRAM_EMBED) {
                                "Reel carregado · Use 'Enquadrar' para ajustar no palco superior"
                            } else {
                                "Vídeo carregado no palco superior"
                            }
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isResolvingLink = false,
                            statusToast = err.message ?: "Link inválido"
                        )
                    }
                }
            )
        }
    }

    fun onPlaybackStateUpdated(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionMs: Long,
        durationMs: Long,
        forcePositionUpdate: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        val keepPendingSeekPos = !forcePositionUpdate && now < seekSettleUntilMs
        _uiState.update {
            val safeDuration = durationMs.coerceAtLeast(0L)
            val resolvedPos = if (it.isDjScrubbing || keepPendingSeekPos) {
                it.currentPositionMs
            } else {
                positionMs.coerceAtLeast(0L)
            }
            if (
                it.isPlaying == isPlaying &&
                it.isBuffering == isBuffering &&
                it.currentPositionMs == resolvedPos &&
                it.durationMs == safeDuration
            ) {
                it
            } else {
                it.copy(
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    currentPositionMs = resolvedPos,
                    durationMs = safeDuration
                )
            }
        }
    }

    fun onVideoSizeChanged(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            _uiState.update { it.copy(videoNaturalWidth = width, videoNaturalHeight = height) }
        }
    }

    fun pauseVideoForEditing() {
        autoResumeJob?.cancel()
        wasPlayingBeforeAutoPause = false
        val state = _uiState.value
        if (state.isPlaying || state.isAutoPausedByVoice) {
            _uiState.update { it.copy(isPlaying = false, isAutoPausedByVoice = false) }
            _playerCommands.tryEmit(PlayerCommand.Pause)
        }
    }

    fun togglePlayPause() {
        autoResumeJob?.cancel()
        wasPlayingBeforeAutoPause = false
        _uiState.update { it.copy(isAutoPausedByVoice = false) }
        if (_uiState.value.isPlaying) {
            _playerCommands.tryEmit(PlayerCommand.Pause)
        } else {
            _uiState.update { it.copy(isManualReacting = false) }
            _playerCommands.tryEmit(PlayerCommand.Play)
        }
    }

    fun seekBy(deltaMs: Long) {
        val state = _uiState.value
        val dur = state.durationMs.coerceAtLeast(0L)
        val target = if (dur > 0L) {
            (state.currentPositionMs + deltaMs).coerceIn(0L, dur)
        } else {
            (state.currentPositionMs + deltaMs).coerceAtLeast(0L)
        }
        seekSettleUntilMs = System.currentTimeMillis() + 350L
        _uiState.update { it.copy(currentPositionMs = target) }
        _playerCommands.tryEmit(PlayerCommand.SeekTo(target))
    }

    fun seekTo(positionMs: Long) {
        val dur = _uiState.value.durationMs.coerceAtLeast(0L)
        val target = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        seekSettleUntilMs = System.currentTimeMillis() + 350L
        _uiState.update { it.copy(currentPositionMs = target) }
        _playerCommands.tryEmit(PlayerCommand.SeekTo(target))
    }

    // --- DJ Turntable Scrub & CUE Controls ---

    fun toggleDjDeckExpanded() {
        _uiState.update { it.copy(isDjDeckExpanded = !it.isDjDeckExpanded) }
    }

    fun onDjScrubStart() {
        autoResumeJob?.cancel()
        wasPlayingBeforeAutoPause = false
        val state = _uiState.value
        djScrubOriginMs = state.currentPositionMs.coerceAtLeast(0L)
        wasPlayingBeforeDjScrub = state.isPlaying
        lastDjPreviewEmitAtMs = 0L
        _uiState.update {
            it.copy(
                isDjScrubbing = true,
                djScrubDeltaMs = 0L,
                isAutoPausedByVoice = false
            )
        }
        _playerCommands.tryEmit(PlayerCommand.DjScrubStart)
    }

    fun onDjScrubMove(deltaFromStartMs: Long) {
        val state = _uiState.value
        val maxDur = state.durationMs.coerceAtLeast(0L)
        val targetMs = if (maxDur > 0L) {
            (djScrubOriginMs + deltaFromStartMs).coerceIn(0L, maxDur)
        } else {
            (djScrubOriginMs + deltaFromStartMs).coerceAtLeast(0L)
        }
        val actualDelta = targetMs - djScrubOriginMs
        _uiState.update {
            it.copy(
                isDjScrubbing = true,
                currentPositionMs = targetMs,
                djScrubDeltaMs = actualDelta
            )
        }
        val now = System.currentTimeMillis()
        if (now - lastDjPreviewEmitAtMs >= 110L) {
            lastDjPreviewEmitAtMs = now
            _playerCommands.tryEmit(PlayerCommand.DjScrubPreview(targetMs))
        }
    }

    fun onDjScrubEnd() {
        val state = _uiState.value
        val finalPos = state.currentPositionMs.coerceAtLeast(0L)
        val shouldResume = wasPlayingBeforeDjScrub
        seekSettleUntilMs = System.currentTimeMillis() + 400L
        _uiState.update {
            it.copy(
                isDjScrubbing = false,
                djScrubDeltaMs = 0L,
                isPlaying = shouldResume
            )
        }
        _playerCommands.tryEmit(
            PlayerCommand.DjScrubEnd(
                positionMs = finalPos,
                resumePlayback = shouldResume
            )
        )
    }

    fun onDjCueTap() {
        val state = _uiState.value
        val existingCue = state.djCuePositionMs
        if (existingCue == null) {
            val pos = state.currentPositionMs.coerceAtLeast(0L)
            _uiState.update {
                it.copy(
                    djCuePositionMs = pos,
                    statusToast = "Ponto CUE marcado! Toque novamente para voltar a este momento."
                )
            }
        } else {
            seekTo(existingCue)
        }
    }

    fun onDjCueLongPress() {
        val pos = _uiState.value.currentPositionMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                djCuePositionMs = pos,
                statusToast = "Novo ponto CUE salvo neste instante!"
            )
        }
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val currentIdx = speeds.indexOfFirst { it == _uiState.value.playbackSpeed }
        val nextSpeed = speeds[(currentIdx + 1) % speeds.size]
        _uiState.update { it.copy(playbackSpeed = nextSpeed) }
        _playerCommands.tryEmit(PlayerCommand.SetSpeed(nextSpeed))
    }

    fun toggleVideoMute() {
        _uiState.update { it.copy(isVideoMuted = !it.isVideoMuted) }
    }

    // --- Video Framing Controls ---

    fun setFramingMode(enabled: Boolean) {
        if (enabled) {
            pauseVideoForEditing()
        }
        _uiState.update { it.copy(isFramingMode = enabled) }
    }

    fun updateFramingTransform(zoomFactor: Float, panXFraction: Float, panYFraction: Float) {
        pauseVideoForEditing()
        _uiState.update { state ->
            val newScale = (state.framing.scale * zoomFactor).coerceIn(0.5f, 4.0f)
            val maxOffset = (newScale * 0.75f).coerceAtLeast(0.65f)
            val newX = (state.framing.offsetXFraction + panXFraction).coerceIn(-maxOffset, maxOffset)
            val newY = (state.framing.offsetYFraction + panYFraction).coerceIn(-maxOffset, maxOffset)
            state.copy(
                framing = state.framing.copy(
                    scale = newScale,
                    offsetXFraction = newX,
                    offsetYFraction = newY
                )
            )
        }
    }

    fun setFramingScale(scale: Float) {
        pauseVideoForEditing()
        _uiState.update { state ->
            val clamped = scale.coerceIn(0.5f, 4.0f)
            state.copy(framing = state.framing.copy(scale = clamped))
        }
    }

    fun setAspectPreset(preset: VideoAspectPreset) {
        _uiState.update { state ->
            state.copy(
                framing = state.framing.copy(
                    aspectPreset = preset,
                    scale = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f
                )
            )
        }
    }

    fun toggleRuleOfThirds() {
        _uiState.update { state ->
            state.copy(framing = state.framing.copy(showRuleOfThirds = !state.framing.showRuleOfThirds))
        }
    }

    fun resetFraming() {
        _uiState.update { state ->
            state.copy(
                framing = state.framing.copy(
                    scale = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f,
                    aspectPreset = VideoAspectPreset.FILL
                )
            )
        }
    }

    // --- Split Layout, Full-Screen 9:16 PiP & Camera ---

    fun cycleSplitRatio() {
        val next = _uiState.value.splitRatio.next()
        _uiState.update { it.copy(splitRatio = next) }
        viewModelScope.launch { prefsRepo.saveSplitRatio(next) }
    }

    fun setLayoutMode(mode: ReactLayoutMode) {
        val current = _uiState.value
        if (current.layoutMode == mode) return
        if (current.isRecording) {
            showStatusToast("Finalize a gravação atual para trocar o formato do layout.")
            return
        }
        val adjustedPip = if (mode == ReactLayoutMode.PIP_CUTOUT && current.pipOverlay.widthFraction < 0.40f) {
            current.pipOverlay.copy(widthFraction = 0.44f)
        } else if (mode != ReactLayoutMode.PIP_CUTOUT && current.pipOverlay.widthFraction > 0.48f) {
            current.pipOverlay.copy(widthFraction = 0.36f)
        } else {
            current.pipOverlay
        }
        val hintToast = when (mode) {
            ReactLayoutMode.SPLIT_SCREEN -> "Modo Tela Dividida ativado"
            ReactLayoutMode.PIP_SQUARE -> "Fundo 9:16 + Câmera Quadrada · Arraste ou pince sua câmera"
            ReactLayoutMode.PIP_CIRCLE -> "Fundo 9:16 + Câmera Redonda · Arraste ou pince sua câmera"
            ReactLayoutMode.PIP_CUTOUT -> "Recorte de fundo ativado · Arraste ou pince sua silhueta"
        }
        _uiState.update {
            it.copy(
                layoutMode = mode,
                pipOverlay = adjustedPip,
                isFramingMode = false,
                statusToast = hintToast
            )
        }
        viewModelScope.launch { prefsRepo.saveLayoutMode(mode) }
    }

    fun updatePipOverlayTransform(
        deltaXFraction: Float,
        deltaYFraction: Float,
        zoomFactor: Float,
        minCenterX: Float = 0.08f,
        maxCenterX: Float = 0.92f,
        minCenterY: Float = 0.06f,
        maxCenterY: Float = 0.94f,
        maxWidthFraction: Float = 0.72f
    ) {
        _uiState.update { state ->
            val current = state.pipOverlay
            val safeMaxW = maxWidthFraction.coerceIn(0.20f, 0.72f)
            val safeMinX = minCenterX.coerceIn(0.04f, 0.96f)
            val safeMaxX = maxCenterX.coerceIn(safeMinX, 0.96f)
            val safeMinY = minCenterY.coerceIn(0.04f, 0.96f)
            val safeMaxY = maxCenterY.coerceIn(safeMinY, 0.96f)

            val newWidth = (current.widthFraction * zoomFactor).coerceIn(0.20f, safeMaxW)
            val newCenterX = (current.centerXFraction + deltaXFraction).coerceIn(safeMinX, safeMaxX)
            val newCenterY = (current.centerYFraction + deltaYFraction).coerceIn(safeMinY, safeMaxY)
            state.copy(
                pipOverlay = current.copy(
                    centerXFraction = newCenterX,
                    centerYFraction = newCenterY,
                    widthFraction = newWidth
                )
            )
        }
    }

    fun clampPipOverlayToBounds(
        minCenterX: Float,
        maxCenterX: Float,
        minCenterY: Float,
        maxCenterY: Float,
        maxWidthFraction: Float
    ) {
        _uiState.update { state ->
            val current = state.pipOverlay
            val safeMaxW = maxWidthFraction.coerceIn(0.20f, 0.72f)
            val safeMinX = minCenterX.coerceIn(0.04f, 0.96f)
            val safeMaxX = maxCenterX.coerceIn(safeMinX, 0.96f)
            val safeMinY = minCenterY.coerceIn(0.04f, 0.96f)
            val safeMaxY = maxCenterY.coerceIn(safeMinY, 0.96f)

            val clampedW = current.widthFraction.coerceIn(0.20f, safeMaxW)
            val clampedX = current.centerXFraction.coerceIn(safeMinX, safeMaxX)
            val clampedY = current.centerYFraction.coerceIn(safeMinY, safeMaxY)
            if (
                abs(clampedW - current.widthFraction) < 0.001f &&
                abs(clampedX - current.centerXFraction) < 0.001f &&
                abs(clampedY - current.centerYFraction) < 0.001f
            ) {
                state
            } else {
                state.copy(
                    pipOverlay = current.copy(
                        centerXFraction = clampedX,
                        centerYFraction = clampedY,
                        widthFraction = clampedW
                    )
                )
            }
        }
    }

    fun resetPipOverlay() {
        _uiState.update { state ->
            val defaultWidth = if (state.layoutMode == ReactLayoutMode.PIP_CUTOUT) 0.42f else 0.35f
            state.copy(
                pipOverlay = PipCameraOverlayState(
                    centerXFraction = 0.74f,
                    centerYFraction = 0.36f,
                    widthFraction = defaultWidth
                )
            )
        }
    }

    fun toggleCameraLens() {
        if (_uiState.value.isRecording) {
            showStatusToast("Finalize a gravação atual para trocar de câmera.")
            return
        }
        _uiState.update {
            val nextFront = !it.isFrontCamera
            it.copy(
                isFrontCamera = nextFront,
                isCameraMirrored = nextFront,
                cameraZoomRatio = 1.0f
            )
        }
    }

    fun toggleCameraMirror() {
        _uiState.update { it.copy(isCameraMirrored = !it.isCameraMirrored) }
    }

    // --- Reaction, Recording & Combined Video Export ---

    fun toggleManualReaction() {
        val state = _uiState.value
        val enteringReaction = !state.isManualReacting
        _uiState.update { it.copy(isManualReacting = enteringReaction, isAutoPausedByVoice = false) }
        if (enteringReaction) {
            if (state.isPlaying) {
                _playerCommands.tryEmit(PlayerCommand.Pause)
            }
            addReactionMarker(isAuto = false, peakDb = state.currentMicDb)
        } else {
            if (state.sourceVideoUri != null && !state.isPlaying) {
                _playerCommands.tryEmit(PlayerCommand.Play)
            }
        }
    }

    fun addReactionMarker(isAuto: Boolean = false, peakDb: Float = _uiState.value.currentMicDb) {
        val state = _uiState.value
        val count = state.reactionMarkers.size + 1
        val marker = ReactionMarker(
            id = UUID.randomUUID().toString(),
            videoPositionMs = state.currentPositionMs,
            recordingElapsedMs = state.recordingElapsedMs,
            peakDb = peakDb,
            label = if (isAuto) "Reação por voz #$count" else "Reação #$count",
            isAutoDetected = isAuto
        )
        _uiState.update { it.copy(reactionMarkers = (listOf(marker) + it.reactionMarkers).take(30)) }
    }

    /**
     * Releases StudioAudioEngine's AudioRecord right before CameraX starts VideoCapture so the
     * camera recorder gets exclusive, drift-free microphone access (prevents A/V desync on phones).
     */
    fun prepareForCameraRecording() {
        audioEngine.stopMicrophoneMonitor()
    }

    fun onRecordingStarted(exactSourcePositionMs: Long, isSourcePlaying: Boolean) {
        recordingTimerJob?.cancel()
        autoResumeJob?.cancel()
        wasPlayingBeforeAutoPause = false
        recordedSegments.clear()
        activeSegRecStartMs = 0L
        activeSegSourceStartMs = exactSourcePositionMs
        activeSegLastSourceMs = exactSourcePositionMs
        activeSegLastRecMs = 0L
        activeSegIsPaused = !isSourcePlaying
        recordingSmoothedDb = -60f
        recordingSpeechStartAtMs = 0L
        recordingLastSpeechAtMs = 0L
        recordingSpeakingState = false

        _uiState.update {
            val hasExoVideo = it.sourceVideoUri != null &&
                it.sourceVideoType != VideoSourceType.INSTAGRAM_EMBED
            it.copy(
                isRecording = true,
                isFramingMode = false,
                isManualReacting = false,
                isAutoPausedByVoice = false,
                isPlaying = if (hasExoVideo) true else it.isPlaying,
                recordingElapsedMs = 0L,
                recordingSourceStartMs = exactSourcePositionMs,
                exportStatus = ExportStatus.Idle,
                statusToast = if (hasExoVideo) {
                    "Gravando · Vídeo superior iniciado em sincronia"
                } else {
                    "Gravação iniciada"
                }
            )
        }
        val startAt = System.currentTimeMillis()
        recordingTimerJob = viewModelScope.launch {
            while (true) {
                delay(250L)
                _uiState.update { state ->
                    val wallElapsed = System.currentTimeMillis() - startAt
                    if (wallElapsed > state.recordingElapsedMs) {
                        state.copy(recordingElapsedMs = wallElapsed)
                    } else {
                        state
                    }
                }
            }
        }
    }

    /**
     * Driven directly by CameraX's VideoRecordEvent.Status hardware clock so top-video timeline
     * segments and live voice reactions stay 100% locked to the recorded MP4 timestamps.
     */
    fun onRecordingStatusTick(
        recordedDurationMs: Long,
        audioAmplitude: Double,
        liveSourcePositionMs: Long,
        isSourcePlaying: Boolean
    ) {
        val recMs = recordedDurationMs.coerceAtLeast(activeSegLastRecMs)
        val deltaRecMs = recMs - activeSegLastRecMs
        val isPausedNow = !isSourcePlaying

        // Detect play/pause transitions, loop wrap-arounds, or manual seeks on the top video
        val expectedSourcePos = if (activeSegIsPaused) {
            activeSegLastSourceMs
        } else {
            activeSegLastSourceMs + deltaRecMs
        }
        val jumped = !isPausedNow && !activeSegIsPaused && abs(liveSourcePositionMs - expectedSourcePos) > 400L
        val stateChanged = isPausedNow != activeSegIsPaused

        if (stateChanged || jumped) {
            closeActiveSegment(recMs)
            activeSegRecStartMs = recMs
            activeSegSourceStartMs = liveSourcePositionMs
            activeSegIsPaused = isPausedNow
        }

        activeSegLastRecMs = recMs
        activeSegLastSourceMs = liveSourcePositionMs

        // Feed CameraX's own mic amplitude into VU meter + Auto-React VAD (no competing AudioRecord!)
        val amp = audioAmplitude.coerceIn(1e-6, 1.0)
        val rawDb = (20.0 * log10(amp)).toFloat().coerceIn(-60f, 0f)
        recordingSmoothedDb = if (rawDb > recordingSmoothedDb) {
            recordingSmoothedDb * 0.45f + rawDb * 0.55f
        } else {
            recordingSmoothedDb * 0.78f + rawDb * 0.22f
        }
        val now = System.currentTimeMillis()
        val threshold = _uiState.value.audioSettings.voiceThresholdDb
        if (recordingSmoothedDb >= threshold) {
            if (recordingSpeechStartAtMs == 0L) recordingSpeechStartAtMs = now
            recordingLastSpeechAtMs = now
            if (now - recordingSpeechStartAtMs >= 120L) {
                recordingSpeakingState = true
            }
        } else {
            recordingSpeechStartAtMs = 0L
            if (recordingSpeakingState && now - recordingLastSpeechAtMs >= 550L) {
                recordingSpeakingState = false
            }
        }

        val normalized = ((recordingSmoothedDb + 60f) / 60f).coerceIn(0.05f, 1f)
        _uiState.update { state ->
            val nextBars = state.waveformBars.drop(1) + normalized
            state.copy(
                recordingElapsedMs = recMs,
                currentMicDb = recordingSmoothedDb,
                waveformBars = nextBars,
                isSpeaking = recordingSpeakingState
            )
        }
        handleVoiceActivityTransition(recordingSpeakingState, recordingSmoothedDb)
    }

    private fun closeActiveSegment(endRecMs: Long) {
        val segDur = (endRecMs - activeSegRecStartMs).coerceAtLeast(0L)
        if (segDur >= 150L) {
            recordedSegments.add(
                SourcePlaybackSegment(
                    sourceStartMs = activeSegSourceStartMs,
                    sourceEndMs = if (activeSegIsPaused) {
                        activeSegSourceStartMs
                    } else {
                        (activeSegSourceStartMs + segDur).coerceAtLeast(activeSegLastSourceMs)
                    },
                    durationMs = segDur,
                    isPaused = activeSegIsPaused
                )
            )
        }
    }

    fun onRecordingFinalized(
        savedUri: Uri?,
        errorMessage: String?,
        resumeAudioMonitor: Boolean = true
    ) {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        val elapsed = maxOf(_uiState.value.recordingElapsedMs, activeSegLastRecMs)
        closeActiveSegment(elapsed)
        val markerCount = _uiState.value.reactionMarkers.size

        if (resumeAudioMonitor) {
            audioEngine.startMicrophoneMonitor()
        }

        if (savedUri != null) {
            val newTake = RecordedTake(
                id = UUID.randomUUID().toString(),
                uriString = savedUri.toString(),
                displayName = resolveDisplayName(savedUri),
                createdAtMs = System.currentTimeMillis(),
                durationMs = elapsed,
                markerCount = markerCount,
                isCombined = false
            )
            _uiState.update {
                it.copy(
                    isRecording = false,
                    recordingElapsedMs = 0L,
                    lastRecordedTake = newTake,
                    exportStatus = ExportStatus.Idle,
                    activeSheet = ActiveSheet.EXPORT_SHARE,
                    recordedTakes = listOf(newTake) + it.recordedTakes.filterNot { t -> t.uriString == newTake.uriString },
                    statusToast = "Reação gravada! Combine ou compartilhe agora."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isRecording = false,
                    recordingElapsedMs = 0L,
                    statusToast = errorMessage ?: "Gravação encerrada"
                )
            }
        }
    }

    fun openExportShareForTake(take: RecordedTake) {
        _uiState.update {
            it.copy(
                lastRecordedTake = take,
                exportStatus = if (take.isCombined) {
                    ExportStatus.CombinedReady(take.uriString, take.displayName)
                } else {
                    ExportStatus.Idle
                },
                activeSheet = ActiveSheet.EXPORT_SHARE
            )
        }
    }

    fun combineWithMainVideo() {
        val state = _uiState.value
        val sourceUri = state.sourceVideoUri ?: run {
            _uiState.update { it.copy(exportStatus = ExportStatus.Error("Carregue um vídeo principal primeiro.")) }
            return
        }
        if (state.sourceVideoType == VideoSourceType.INSTAGRAM_EMBED) {
            _uiState.update {
                it.copy(
                    exportStatus = ExportStatus.Error(
                        "Reels em modo incorporado não liberam o arquivo MP4 original para junção automática. Compartilhe sua reação ou carregue um vídeo da galeria/MP4."
                    )
                )
            }
            return
        }
        val take = state.lastRecordedTake ?: run {
            _uiState.update { it.copy(exportStatus = ExportStatus.Error("Nenhuma gravação selecionada.")) }
            return
        }

        val segmentsSnapshot = recordedSegments.toList()
        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update { it.copy(exportStatus = ExportStatus.Combining(0.02f)) }
            val result = splitExporter.exportSplitScreen(
                sourceVideoUri = sourceUri,
                reactionVideoUri = take.uriString,
                sourceStartMs = state.recordingSourceStartMs,
                sourceDurationMs = state.durationMs,
                reactionDurationMs = take.durationMs.coerceAtLeast(2_000L),
                recordedSegments = segmentsSnapshot,
                isSourceMuted = state.isVideoMuted,
                splitRatio = state.splitRatio,
                layoutMode = state.layoutMode,
                pipOverlay = state.pipOverlay,
                framing = state.framing,
                mirrorBottomCamera = state.isFrontCamera && state.isCameraMirrored,
                onProgress = { progress ->
                    _uiState.update { it.copy(exportStatus = ExportStatus.Combining(progress)) }
                }
            )
            result.fold(
                onSuccess = { output ->
                    val combinedTake = RecordedTake(
                        id = UUID.randomUUID().toString(),
                        uriString = output.mediaStoreUri.toString(),
                        displayName = output.displayName,
                        createdAtMs = System.currentTimeMillis(),
                        durationMs = take.durationMs,
                        markerCount = take.markerCount,
                        isCombined = true
                    )
                    _uiState.update {
                        it.copy(
                            lastRecordedTake = combinedTake,
                            exportStatus = ExportStatus.CombinedReady(
                                combinedUri = output.mediaStoreUri.toString(),
                                displayName = output.displayName
                            ),
                            recordedTakes = listOf(combinedTake) + it.recordedTakes.filterNot { t ->
                                t.uriString == combinedTake.uriString
                            },
                            statusToast = "Vídeo combinado salvo na Galeria!"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            exportStatus = ExportStatus.Error(
                                err.message ?: "Não foi possível combinar os vídeos neste dispositivo."
                            )
                        )
                    }
                }
            )
        }
    }

    fun buildDirectShareLink(): String {
        val state = _uiState.value
        val source = state.sourceOriginalLink
        if (!source.isNullOrBlank()) {
            val firstMarkerSec = state.reactionMarkers.firstOrNull()?.let { it.videoPositionMs / 1000L }
            return if (firstMarkerSec != null && firstMarkerSec > 0L) {
                "$source?t=$firstMarkerSec"
            } else {
                source
            }
        }
        val pkg = getApplication<Application>().packageName
        return "https://play.google.com/store/apps/details?id=$pkg"
    }

    fun refreshRecordedTakes() {
        viewModelScope.launch(Dispatchers.IO) {
            val list = mutableListOf<RecordedTake>()
            runCatching {
                val projection = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.DATE_ADDED
                )
                val selection = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("ReactStudio_%")
                val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

                getApplication<Application>().contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    while (cursor.moveToNext() && list.size < 30) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: "ReactStudio.mp4"
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        list.add(
                            RecordedTake(
                                id = id.toString(),
                                uriString = contentUri.toString(),
                                displayName = name,
                                createdAtMs = cursor.getLong(dateCol) * 1000L,
                                durationMs = cursor.getLong(durCol),
                                markerCount = 0,
                                isCombined = name.contains("Combined", ignoreCase = true)
                            )
                        )
                    }
                }
            }
            if (list.isNotEmpty()) {
                _uiState.update { it.copy(recordedTakes = list) }
            }
        }
    }

    // --- Google Play Subscription & 4-Day Trial ---

    fun refreshSubscriptionState() {
        billingManager.refreshAll()
        viewModelScope.launch {
            latestTrialSnapshot = trialManager.evaluateTrial()
            recomputeSubscriptionUi(billingManager.snapshot.value, latestTrialSnapshot)
        }
    }

    fun launchAnnualSubscription(activity: Activity) {
        billingManager.clearBillingMessage()
        billingManager.launchSubscriptionPurchase(activity)
    }

    fun restoreSubscriptionPurchases() {
        billingManager.restorePurchases()
    }

    fun openSubscriptionManagement(targetContext: Context) {
        billingManager.openSubscriptionManagement(targetContext)
    }

    // --- Owner Admin Remote Access Control (Complimentary Testers & Moderation) ---

    fun grantOrBlockEmail(
        rawEmail: String,
        status: AccessOverrideStatus,
        note: String
    ) {
        if (!isAdminOwner) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    subscription = it.subscription.copy(
                        isAdminMutating = true,
                        adminErrorMessage = null
                    )
                )
            }
            val result = accessControlRepo.upsertAccessControl(rawEmail, status, note)
            result.fold(
                onSuccess = { normalized ->
                    val toast = if (status == AccessOverrideStatus.ALLOWED) {
                        "Acesso cortesia liberado para $normalized"
                    } else {
                        "Acesso bloqueado para $normalized"
                    }
                    _uiState.update {
                        it.copy(
                            subscription = it.subscription.copy(
                                isAdminMutating = false,
                                adminErrorMessage = null
                            ),
                            statusToast = toast
                        )
                    }
                },
                onFailure = { err ->
                    val ffe = err as? FirebaseFirestoreException ?: err.cause as? FirebaseFirestoreException
                    val friendly = when (ffe?.code) {
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            "Permissão negada no servidor. Confirme o login com lojadolar@gmail.com."
                        FirebaseFirestoreException.Code.UNAVAILABLE ->
                            "Sem internet para salvar a regra agora."
                        else -> err.message ?: "Não foi possível salvar a regra de acesso."
                    }
                    _uiState.update {
                        it.copy(
                            subscription = it.subscription.copy(
                                isAdminMutating = false,
                                adminErrorMessage = friendly
                            )
                        )
                    }
                }
            )
        }
    }

    fun removeAccessRule(entryId: String) {
        if (!isAdminOwner) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    subscription = it.subscription.copy(
                        isAdminMutating = true,
                        adminErrorMessage = null
                    )
                )
            }
            val result = accessControlRepo.deleteAccessControl(entryId)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            subscription = it.subscription.copy(
                                isAdminMutating = false,
                                adminErrorMessage = null
                            ),
                            statusToast = "Regra removida · Conta voltou ao fluxo padrão da Google Play"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            subscription = it.subscription.copy(
                                isAdminMutating = false,
                                adminErrorMessage = err.message ?: "Erro ao remover regra."
                            )
                        )
                    }
                }
            )
        }
    }

    fun clearAdminError() {
        _uiState.update {
            it.copy(subscription = it.subscription.copy(adminErrorMessage = null))
        }
    }

    // --- Audio Settings ---

    fun updateAudioSettings(transform: (AudioSettingsState) -> AudioSettingsState) {
        val current = _uiState.value.audioSettings
        val updated = transform(current)
        _uiState.update { it.copy(audioSettings = updated) }
        audioEngine.updateSettings(updated)
        viewModelScope.launch { prefsRepo.saveAudioSettings(updated) }
    }

    fun selectInputDevice(deviceId: Int) {
        updateAudioSettings { it.copy(selectedInputDeviceId = deviceId) }
        audioEngine.refreshAudioDevices()
    }

    fun selectOutputDevice(deviceId: Int) {
        updateAudioSettings { it.copy(selectedOutputDeviceId = deviceId) }
        audioEngine.refreshAudioDevices()
    }

    // --- Sheets & Toasts ---

    fun openSheet(sheet: ActiveSheet, audioTab: AudioPanelTab? = null) {
        if (sheet == ActiveSheet.AUDIO_CONSOLE) {
            audioEngine.refreshAudioDevices()
        } else if (sheet == ActiveSheet.TAKES_HISTORY) {
            refreshRecordedTakes()
        }
        _uiState.update {
            it.copy(
                activeSheet = sheet,
                activeAudioTab = audioTab ?: it.activeAudioTab
            )
        }
    }

    fun selectAudioTab(tab: AudioPanelTab) {
        _uiState.update { it.copy(activeAudioTab = tab) }
    }

    fun closeSheet() {
        _uiState.update { it.copy(activeSheet = ActiveSheet.NONE) }
    }

    fun clearStatusToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    fun showStatusToast(message: String) {
        _uiState.update { it.copy(statusToast = message) }
    }

    private fun probeVideoDimensions(uri: Uri): Pair<Int, Int>? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(getApplication<Application>(), uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                ?: return null
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                ?: return null
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                ?: 0
            if (rawW <= 0 || rawH <= 0) return null
            if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return runCatching {
            getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Vídeo selecionado"
    }

    override fun onCleared() {
        super.onCleared()
        recordingTimerJob?.cancel()
        autoResumeJob?.cancel()
        exportJob?.cancel()
        trialTickerJob?.cancel()
        billingManager.release()
        audioEngine.release()
    }

    class Factory(
        private val application: Application,
        private val userId: String,
        private val userEmail: String,
        private val accessControlRepo: AccessControlRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(ReactStudioViewModel::class.java)) {
                return ReactStudioViewModel(
                    application = application,
                    userId = userId,
                    userEmail = userEmail,
                    accessControlRepo = accessControlRepo
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
