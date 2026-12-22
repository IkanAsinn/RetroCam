package com.retrocam

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.retrocam.camera.CameraUiState
import com.retrocam.camera.Facing
import com.retrocam.camera.FlashMode
import com.retrocam.capture.CapturePipeline
import com.retrocam.capture.ShotRequest
import com.retrocam.data.Settings
import com.retrocam.data.TimerSetting
import com.retrocam.data.cycleNext
import com.retrocam.filmengine.DateStampFormat
import com.retrocam.filmengine.PhotoRatio
import com.retrocam.filmengine.FilmCameraEffect
import com.retrocam.filmengine.Highlight
import com.retrocam.logic.CaptureWait
import com.retrocam.logic.WindSound
import com.retrocam.logic.Countdown
import com.retrocam.logic.LensMapping
import com.retrocam.logic.ShutterGate
import com.retrocam.logic.StrengthMath
import com.retrocam.profiles.CameraProfile
import com.retrocam.profiles.FlareMode
import com.retrocam.profiles.GrainLevel
import com.retrocam.profiles.LeakMode
import kotlin.math.roundToInt
import com.retrocam.profiles.EffectToggles
import com.retrocam.profiles.LensKind
import com.retrocam.logic.ExposureLogic
import com.retrocam.logic.FocusRingLogic
import com.retrocam.logic.LockAction
import com.retrocam.logic.FlashLogic
import com.retrocam.profiles.ParamsMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One immutable snapshot for the whole screen. Derived in the ViewModel so composables stay dumb. */
data class CameraScreenState(
    val ready: Boolean = false,
    val profiles: List<CameraProfile> = emptyList(),
    val selectedIndex: Int = 0,
    val settings: Settings = Settings(),
    val camera: CameraUiState? = null,
    val countdown: Int? = null,
    val saving: Int = 0,
    val thumbnail: Uri? = null,
) {
    val selected: CameraProfile? get() = profiles.getOrNull(selectedIndex)
}

/** The print of the last shot. [picture] arrives when the film is developed; until then the paper is blank. */
data class PrintJob(val id: Long, val profile: CameraProfile, val portrait: Boolean, val degrees: Float, val picture: ImageBitmap? = null)

/** One-shot things the UI shows and forgets. */
sealed interface UiEvent {
    data object ScreenFlash : UiEvent

    /** The shutter fired: play the blades. */
    data object Shutter : UiEvent
    data class Message(@StringRes val res: Int) : UiEvent
}

private data class Transient(val countdown: Int? = null, val saving: Int = 0, val thumbnail: Uri? = null)

private data class PreviewInputs(
    val profile: CameraProfile,
    val toggles: EffectToggles,
    val lens: LensKind,
    val highlight: Highlight?,
    val strengthPercent: Int,
)

class CameraViewModel(private val container: AppContainer) : ViewModel() {
    private val controller = container.controller
    private val settingsRepo = container.settingsRepository
    private val pipeline: CapturePipeline get() = container.capturePipeline

    private val _settings = MutableStateFlow(Settings())
    private val _loaded = MutableStateFlow(false)
    private val _profiles = MutableStateFlow<List<CameraProfile>>(emptyList())
    private val _transient = MutableStateFlow(Transient())
    private val bound = MutableStateFlow(false)

    /**
     * Exposure compensation the user chose, in EV. Session-only on purpose: not in [Settings], so it resets to 0
     * on a fresh launch but survives camera-type switches, facing switches and the gallery.
     */
    private val exposureEv = MutableStateFlow(0f)
    private val events = Channel<UiEvent>(Channel.BUFFERED)

    private val _print = MutableStateFlow<PrintJob?>(null)

    /** Newest print on its way out of the camera; null when there is none or the animation is off. */
    val print: StateFlow<PrintJob?> = _print
    private var printId = 0L

    private val gate = ShutterGate()
    private val captureWait = CaptureWait()
    private var windJob: Job? = null
    private var countdownJob: Job? = null
    private var pinchBase: Float? = null

    /** The single preview effect; released in [onCleared]. */
    private val effect = FilmCameraEffect { t ->
        Log.e(TAG, "preview effect error", t)
        message(R.string.msg_preview_error)
    }
    private val highlight: StateFlow<Highlight?> = effect.highlight

    val uiEvents: Flow<UiEvent> = events.receiveAsFlow()
    val surfaceRequest = controller.surfaceRequest
    val uiRotationDegrees: StateFlow<Float> = container.orientationWatcher.uiRotationDegrees

    val state: StateFlow<CameraScreenState> = combine(
        _settings, _profiles, controller.state, _transient, _loaded,
    ) { settings, profiles, camera, t, loaded ->
        val index = profiles.indexOfFirst { it.id == settings.cameraId }.coerceAtLeast(0)
        CameraScreenState(loaded && profiles.isNotEmpty(), profiles, index, settings, camera, t.countdown, t.saving, t.thumbnail)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CameraScreenState())

    init {
        loadProfilesAndSettings()
        observeOrientation()
        observeCameraSettings()
        observePreviewParams()
        viewModelScope.launch {
            combine(_profiles, _settings) { list, s ->
                (list.firstOrNull { it.id == s.cameraId } ?: list.firstOrNull())?.takeIf { s.shutterSound }?.let(WindSound::of)
            }.distinctUntilChanged().collect { if (it != null) container.shutterFeedback.prepare(it) }
        }
        // Thumbnail = newest RetroCam photo; reloads after every capture and every delete in the gallery.
        viewModelScope.launch { container.photoLibrary.changes.collect { refreshThumbnail() } }
    }

    private suspend fun refreshThumbnail() {
        val newest = try {
            Result.success(container.photoLibrary.newest())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        val uri = newest.getOrElse { safely { container.photoSaver.lastSaved() } }
        _transient.update { it.copy(thumbnail = uri) }
    }

    /** Suspends while a photo is being exposed; call it before leaving the viewfinder. */
    suspend fun awaitCapture() = captureWait.untilIdle()

    /** The gallery is opening: release the camera (it rebinds when the camera screen returns). */
    fun releaseCamera() {
        _print.value = null // do not replay it when the gallery closes
        cancelTimer()
        bound.value = false
        safely { controller.unbind() }
    }

    // ---------------------------------------------------------------- startup

    @OptIn(FlowPreview::class)
    private fun loadProfilesAndSettings() = viewModelScope.launch {
        val profiles = withContext(Dispatchers.Default) { safely { container.profileRepository.all() } ?: emptyList() }
        val stored = safely { settingsRepo.settings.first() } ?: Settings()
        val id = stored.cameraId?.takeIf { wanted -> profiles.any { it.id == wanted } } ?: profiles.firstOrNull()?.id
        _profiles.value = profiles
        _settings.value = stored.copy(cameraId = id)
        _loaded.value = true
        // Persist every later change; conflated so a burst of taps writes once.
        // Strength-only changes (slider drag) wait 250 ms so a drag writes once; everything else saves at once.
        var lastRest: Settings? = null
        launch {
            _settings.drop(1)
                .debounce { s ->
                    val rest = s.copy(strengthPercent = emptyMap())
                    val onlyStrength = rest == lastRest
                    lastRest = rest
                    if (onlyStrength) 250L else 0L
                }
                .collectLatest { s -> safely { settingsRepo.save(s) } }
        }
    }

    /** Called once the camera permission is granted; CameraX ties the camera to [owner]'s lifecycle (released in onStop). */
    suspend fun bindCamera(owner: LifecycleOwner) {
        try {
            controller.bind(owner, effect)
            bound.value = true
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "bind failed", t)
            message(R.string.msg_camera_error)
        }
    }

    private fun observeOrientation() = viewModelScope.launch {
        container.orientationWatcher.surfaceRotation.collect { r -> safely { controller.setTargetRotation(r) } }
    }

    /** Push flash / facing / zoom-unlock settings to the controller whenever they change (and once bound). */
    private fun observeCameraSettings() {
        viewModelScope.launch {
            combine(bound, _settings.map { it.flash }.distinctUntilChanged(), hasFlashUnit(), cameraFacing()) { b, mode, unit, facing ->
                if (b) FlashLogic.effective(mode, facing, unit) else null
            }.collect { mode -> if (mode != null) safely { controller.setFlashMode(mode) } }
        }
        viewModelScope.launch {
            combine(bound, _settings.map { it.facing }.distinctUntilChanged()) { b, f -> if (b) f else null }
                .collect { f ->
                    if (f != null && controller.state.value?.facing != f) safely { controller.setFacing(f) }
                }
        }
        viewModelScope.launch {
            // The controller re-applies the EV after every rebind itself; this covers the very first bind.
            bound.collect { b -> if (b) safely { controller.setExposureEv(exposureEv.value) } }
        }
        viewModelScope.launch {
            combine(bound, _settings.map { it.zoomUnlocked }.distinctUntilChanged()) { b, u -> if (b) u else null }
                .collect { u -> if (u != null) safely { controller.setFullZoomUnlocked(u) } }
        }
    }

    private fun cameraFacing(): Flow<Facing> = controller.state.map { it?.facing ?: Facing.BACK }.distinctUntilChanged()

    /** Light source for front-camera flash; the screen registers it while it is on screen and clears it on dispose. */
    fun setScreenFlash(flash: androidx.camera.core.ImageCapture.ScreenFlash?) = safely { controller.setScreenFlash(flash) }

    private fun hasFlashUnit(): Flow<Boolean> = controller.state.map { it?.hasFlashUnit ?: false }.distinctUntilChanged()

    /** Selected profile + toggles + lens + flash + highlight -> shader params -> preview effect. */
    private fun observePreviewParams() {
        val inputs = combine(
            combine(_profiles, _settings.map { it.cameraId }.distinctUntilChanged()) { list, id ->
                list.firstOrNull { it.id == id } ?: list.firstOrNull()
            },
            _settings.map { it.toggles }.distinctUntilChanged(),
            controller.state.map { it?.lensKind }.distinctUntilChanged(),
            combine(highlight, _settings.map { it.strengthFor(it.cameraId) }.distinctUntilChanged()) { h, st -> h to st },
        ) { profile, toggles, lens, (bright, strength) ->
            profile?.let {
                PreviewInputs(it, toggles, lens?.let(LensMapping::toLensKind) ?: LensKind.MAIN, bright, strength)
            }
        }
        viewModelScope.launch(Dispatchers.Default) {
            inputs.collectLatest { input ->
                if (input == null) return@collectLatest
                try {
                    val lut = container.profileRepository.lut(input.profile.id)
                    val params = ParamsMapper.toFilmParams(
                        profile = input.profile,
                        toggles = input.toggles.copy(dust = false), // sits on the negative; in the finder it looks like dead pixels
                        lens = input.lens,
                        flashActive = false, // a real camera never shows its flash in the viewfinder
                        seed = PREVIEW_SEED,
                        brightHighlight = input.highlight != null,
                        highlightX = input.highlight?.x,
                        highlightY = input.highlight?.y,
                    ).copy(strength = StrengthMath.toStrength(input.strengthPercent))
                    effect.update(params, lut)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.e(TAG, "preview params failed", t)
                }
            }
        }
    }

    // ---------------------------------------------------------------- settings

    private fun update(transform: (Settings) -> Settings) {
        if (_loaded.value) _settings.update(transform)
    }

    fun selectCamera(id: String) = update { if (it.cameraId == id) it else it.copy(cameraId = id) }

    /** Swipe: +1 = next camera type, -1 = previous. Stops at the ends. */
    fun selectRelative(delta: Int) {
        val list = _profiles.value
        val current = list.indexOfFirst { it.id == _settings.value.cameraId }.coerceAtLeast(0)
        list.getOrNull(current + delta)?.let { selectCamera(it.id) }
    }

    /** Film strength (percent, 0..100) of the currently selected camera type. */
    fun setStrength(percent: Int) = update { s ->
        val id = s.cameraId ?: return@update s
        s.withStrength(id, percent)
    }

    fun cycleFlash() {
        val cam = controller.state.value
        if (cam == null) return
        val next = FlashLogic.next(_settings.value.flash, cam.facing, cam.hasFlashUnit)
        // A locked AE fights the flash's pre-capture metering (also the screen flash): turning the flash on releases the lock.
        if (cam.aeLocked && !ExposureLogic.aeLockAllowed(next, true)) {
            safely { controller.setAeLocked(false) }
            message(R.string.msg_ae_lock_released_flash)
        }
        update { it.copy(flash = next) }
    }
    fun toggleFilmFlash() = update { it.copy(filmFlash = !it.filmFlash) }
    fun setGrain(level: GrainLevel) = update { it.copy(grain = level) }
    fun setFlare(mode: FlareMode) = update { it.copy(flare = mode) }
    fun setLeaks(mode: LeakMode) = update { it.copy(leaks = mode) }
    fun setDust(on: Boolean) = update { it.copy(dust = on) }
    fun toggleDateStamp() = update { it.copy(dateStamp = !it.dateStamp) }
    fun cycleTimer() = update { it.copy(timer = it.timer.cycleNext()) }
    fun setShutterSound(on: Boolean) = update { it.copy(shutterSound = on) }
    fun setDateFormat(format: DateStampFormat) = update { it.copy(dateFormat = format) }
    fun cycleRatio() = update { it.copy(ratio = it.ratio.cycleNext()) }
    fun setRatio(ratio: PhotoRatio) = update { it.copy(ratio = ratio) }
    fun setFrameOption(on: Boolean) = update { it.copy(frameOption = on) }
    fun setExifLocation(on: Boolean) = update { it.copy(exifLocation = on) }
    fun setZoomUnlocked(on: Boolean) = update { it.copy(zoomUnlocked = on) }
    fun setCaptureAnimation(on: Boolean) {
        update { it.copy(captureAnimation = on) }
        if (!on) _print.value = null
    }

    /** The print [id] has reached the tray (or was tapped). */
    fun printDone(id: Long) = _print.update { if (it?.id == id) null else it }
    fun setMirrorFront(on: Boolean) = update { it.copy(mirrorFront = on) }

    fun switchFacing() {
        val cam = controller.state.value ?: return
        val target = if (cam.facing == Facing.BACK) Facing.FRONT else Facing.BACK
        val available = if (target == Facing.FRONT) cam.hasFront else cam.hasBack
        if (available) update { it.copy(facing = target) }
    }

    // ---------------------------------------------------------------- exposure

    /** Slider moved to [index] of the bound camera's range (clamped). */
    fun setExposureIndex(index: Int) {
        val info = controller.state.value?.exposure?.takeIf { it.supported } ?: return
        val ev = ExposureLogic.evForIndex(info, index)
        exposureEv.value = ev
        safely { controller.setExposureEv(ev) }
    }

    fun resetExposure() = setExposureIndex(0)

    /** AE/AF lock on/off. Refused (with a message) while the flash is ON or AUTO. */
    fun toggleAeLock() {
        val cam = controller.state.value ?: return
        when (FocusRingLogic.lockButton(cam.aeLocked, lockAllowed(cam))) {
            LockAction.UNLOCK -> safely { controller.setAeLocked(false) }
            LockAction.REFUSED -> message(R.string.msg_ae_lock_flash)
            LockAction.LOCK -> safely { controller.setAeLocked(true) }
        }
    }

    private fun lockAllowed(cam: CameraUiState) =
        FocusRingLogic.lockAllowed(_settings.value.flash, cam.facing, cam.hasFlashUnit)

    // ---------------------------------------------------------------- viewfinder gestures

    /** Tap on the viewfinder: releases a held AE/AF lock, then focuses (and meters) at the new point. */
    fun focusAt(x: Float, y: Float, width: Float, height: Float) {
        val locked = controller.state.value?.aeLocked == true
        if (FocusRingLogic.tapPlan(locked).unlockFirst) safely { controller.setAeLocked(false) }
        safely { controller.focusAt(x, y, width, height) }
    }

    /** Long press on the viewfinder: focus at the point and lock AE/AF there. */
    fun focusAndLockAt(x: Float, y: Float, width: Float, height: Float) {
        val cam = controller.state.value ?: return
        val plan = FocusRingLogic.longPressPlan(cam.aeLocked, lockAllowed(cam))
        if (plan.unlockFirst) safely { controller.setAeLocked(false) }
        if (plan.lockAfterFocus) {
            safely { controller.focusAndLockAt(x, y, width, height) }
        } else {
            safely { controller.focusAt(x, y, width, height) }
            if (plan.refused) message(R.string.msg_ae_lock_flash)
        }
    }

    fun onPinch(scale: Float) {
        val cam = controller.state.value ?: return
        val base = pinchBase ?: cam.zoomRatio
        val target = (base * scale).coerceIn(cam.minZoom, cam.maxZoom)
        pinchBase = target
        safely { controller.setZoomRatio(target) }
    }

    fun onPinchEnd() {
        pinchBase = null
    }

    fun setZoom(ratio: Float) {
        pinchBase = null
        safely { controller.setZoomRatio(ratio) }
    }

    // ---------------------------------------------------------------- shutter

    /** Shutter button or volume key. During a countdown a press cancels it. */
    fun onShutter() {
        if (!bound.value || !_loaded.value) return
        if (countdownJob?.isActive == true) {
            cancelTimer()
            return
        }
        val seconds = _settings.value.timer.seconds
        if (_settings.value.timer != TimerSetting.OFF && seconds > 0) {
            countdownJob = viewModelScope.launch {
                try {
                    Countdown.run(seconds) { remaining -> _transient.update { it.copy(countdown = remaining) } }
                } finally {
                    _transient.update { it.copy(countdown = null) }
                }
                takePicture()
            }
        } else {
            takePicture()
        }
    }

    fun cancelTimer() {
        countdownJob?.cancel()
        countdownJob = null
    }

    fun onScreenStopped() = cancelTimer()

    private fun takePicture() {
        when (gate.tryBeginCapture(SystemClock.elapsedRealtime())) {
            ShutterGate.Decision.ACCEPT -> Unit
            ShutterGate.Decision.QUEUE_FULL -> {
                message(R.string.msg_still_saving)
                return
            }
            ShutterGate.Decision.BUSY_CAPTURING, ShutterGate.Decision.TOO_SOON -> return
        }
        val settings = _settings.value
        val camera = controller.state.value
        val profile = _profiles.value.firstOrNull { it.id == settings.cameraId } ?: _profiles.value.firstOrNull()
        if (camera == null || profile == null) {
            gate.captureFailed()
            return
        }
        val screenFlash = FlashLogic.usesScreenFlash(settings.flash, camera.facing)
        val flashOn = !screenFlash && settings.flash == FlashMode.ON && camera.hasFlashUnit // unit flash: brief white blink
        val bright = highlight.value
        container.shutterFeedback.click(settings.shutterSound)
        container.shutterFeedback.stopWind()
        windJob?.cancel()
        if (settings.shutterSound) {
            windJob = viewModelScope.launch {
                val wind = WindSound.of(profile)
                delay(wind.delayMs)
                container.shutterFeedback.wind(wind)
            }
        }
        val job = ++printId
        if (settings.captureAnimation) {
            events.trySend(UiEvent.Shutter)
            val turned = uiRotationDegrees.value
            _print.value = PrintJob(job, profile, portrait = (turned / 90f).roundToInt() % 2 == 0, degrees = turned)
        }
        if (flashOn) events.trySend(UiEvent.ScreenFlash)

        val capture = viewModelScope.launch {
            val frame = try {
                controller.capture()
            } catch (e: CancellationException) {
                gate.captureFailed()
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "capture failed", t)
                gate.captureFailed()
                windJob?.cancel()
                container.shutterFeedback.stopWind() // nothing was exposed, so nothing winds on
                printDone(job)
                message(R.string.msg_capture_failed)
                return@launch
            }
            gate.captureFinished()
            update { it.copy(shotCount = it.shotCount + 1) } // only an exposed frame moves the counter
            publishSaving()
            if (!flashOn && !screenFlash && frame.flashFired) events.trySend(UiEvent.ScreenFlash) // Auto flash decided to fire

            // Processing outlives this screen: a photo already taken must still be saved.
            container.appScope.launch {
                try {
                    val location = if (settings.exifLocation) withContext(Dispatchers.IO) { container.locationProvider.lastKnown() } else null
                    val uri = pipeline.process(
                        ShotRequest(frame, profile, settings, bright, location),
                        onPreview = if (!settings.captureAnimation) null else { bmp ->
                            _print.update { if (it?.id == job) it.copy(picture = bmp.asImageBitmap()) else it }
                        },
                    )
                    _transient.update { it.copy(thumbnail = uri) }
                    container.photoLibrary.notifyChanged()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.e(TAG, "save failed", t)
                    printDone(job)
                    update { it.copy(shotCount = (it.shotCount - 1).coerceAtLeast(0)) }
                    message(R.string.msg_save_failed)
                } finally {
                    withContext(NonCancellable + Dispatchers.Main) {
                        gate.processingFinished()
                        publishSaving()
                    }
                }
            }
        }
        captureWait.track(capture)
    }

    private fun publishSaving() = _transient.update { it.copy(saving = gate.processing) }

    // ---------------------------------------------------------------- misc

    fun message(@StringRes res: Int) {
        events.trySend(UiEvent.Message(res))
    }

    override fun onCleared() {
        cancelTimer()
        safely { controller.unbind() }
        safely { controller.close() }
        safely { effect.release() }
        container.renderer.requestRelease() // deferred while a photo is still being saved
        container.shutterFeedback.release()
    }

    private inline fun <T> safely(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w(TAG, "non-fatal failure", t)
        null
    }

    companion object {
        private const val TAG = "CameraViewModel"
        private const val PREVIEW_SEED = 0x5EED

        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = CameraViewModel(container) as T
        }
    }
}
