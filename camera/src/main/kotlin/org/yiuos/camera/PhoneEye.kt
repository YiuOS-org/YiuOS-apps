@file:androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
package org.yiuos.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.location.Location
import android.net.Uri
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.Observer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The camera of the phone. Everything is called on the main thread. */
class PhoneEye(private val context: Context, private val keep: PhoneKeep) : Eye {
    override var can by mutableStateOf(Can()); private set; override var ready by mutableStateOf(false); private set; override var trouble by mutableStateOf<String?>(null); private set; override var seeing by mutableStateOf(Seeing()); private set
    private val main = ContextCompat.getMainExecutor(context); private val behind = Executors.newSingleThreadExecutor(); private val io = Executors.newSingleThreadExecutor()
    private var request by mutableStateOf<SurfaceRequest?>(null); private var provider: ProcessCameraProvider? = null; private var camera: Camera? = null; private var setup: Setup? = null; private var owner: Owner? = null
    private var shot: ImageCapture? = null; private var film: VideoCapture<Recorder>? = null; private var analysis: ImageAnalysis? = null; private var effect: LookEffect? = null; private var state: Pair<CameraInfo, Observer<CameraState>>? = null
    private var turn = 0; private var flash = 0; private var hand = Hand(); private var wide = false; private var size = IntSize.Zero; private var transformer: MutableCoordinateTransformer? = null
    @Volatile private var every = 0L; @Volatile private var seen: ((Frame) -> Unit)? = null; @Volatile private var next = 0L

    private class Owner : LifecycleOwner { private val registry = LifecycleRegistry(this); override val lifecycle: Lifecycle get() = registry; init { registry.currentState = Lifecycle.State.RESUMED }; fun end() { registry.currentState = Lifecycle.State.DESTROYED } }

    override fun open(setup: Setup) {
        this.setup = setup; wide = false; hand = Hand(); val have = provider; if (have != null) return bind(have)
        val coming = ProcessCameraProvider.getInstance(context); coming.addListener({ try { provider = coming.get(); this.setup?.let { bind(provider!!) } } catch (e: Exception) { trouble = "The camera does not start. Restart the phone and try again" } }, main)
    }
    override fun close() { setup = null; end(); trouble = null }
    private fun end() { ready = false; state?.let { (info, observer) -> info.cameraState.removeObserver(observer) }; state = null; provider?.unbindAll(); owner?.end(); owner = null; camera = null; shot = null; film = null; analysis = null; request = null; effect?.close(); effect = null }

    private fun infos(provider: ProcessCameraProvider, front: Boolean) = provider.availableCameraInfos.filter { it.lensFacing == if (front) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK }
    private fun side(provider: ProcessCameraProvider, front: Boolean) = try { provider.getCameraInfo(if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA) } catch (_: IllegalArgumentException) { null }
    private fun other(provider: ProcessCameraProvider, front: Boolean) = infos(provider, front).firstOrNull { it.intrinsicZoomRatio < .85f }

    private fun bind(provider: ProcessCameraProvider) {
        val setup = setup ?: return; end(); val info = side(provider, setup.front) ?: side(provider, !setup.front) ?: provider.availableCameraInfos.firstOrNull() ?: run { trouble = "This phone has no camera"; return }
        val lens = if (wide) other(provider, setup.front) ?: info else info; can = able(provider, info, setup); trouble = null; val life = Owner(); owner = life
        val attempts: List<() -> SessionConfig?> = listOf({ session(setup, lens, true) }, { session(setup, lens, false) }); var last: Exception? = null
        for (attempt in attempts) try { val session = attempt() ?: continue; val bound = provider.bindToLifecycle(life, lens.cameraSelector, session); camera = bound; last = null; break } catch (e: IllegalArgumentException) { last = e; provider.unbindAll() } catch (e: IllegalStateException) { last = e; provider.unbindAll() }
        val bound = camera; if (bound == null) { trouble = if (setup.way == Way.Slow) "This phone has no slow motion" else "This way does not work with the camera of this phone"; return }
        val observer = Observer<CameraState> { now -> ready = now.type == CameraState.Type.OPEN; trouble = when (now.error?.code) { null -> null; CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Another app is using the camera"; CameraState.ERROR_CAMERA_DISABLED -> "The camera is switched off on this phone"; CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Android blocks the camera while Do not disturb is on"; CameraState.ERROR_STREAM_CONFIG -> "This way does not work with the camera of this phone"; CameraState.ERROR_CAMERA_FATAL_ERROR -> "The camera has stopped. Restart the phone"; else -> null } }
        bound.cameraInfo.cameraState.observeForever(observer); state = bound.cameraInfo to observer; turn(turn)
    }

    private fun able(provider: ProcessCameraProvider, info: CameraInfo, setup: Setup): Can {
        val facts = Camera2CameraInfo.from(info); fun <T> fact(key: CameraCharacteristics.Key<T>): T? = try { facts.getCameraCharacteristic(key) } catch (_: RuntimeException) { null }
        val skills = fact(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0); val manual = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in skills; val zoom = info.zoomState.value; val low = zoom?.minZoomRatio ?: 1f; val other = other(provider, setup.front); val videos = Recorder.getVideoCapabilities(info)
        val whites = fact(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0); val area = fact(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        return Can(info.hasFlashUnit(), infos(provider, true).isNotEmpty() && infos(provider, false).isNotEmpty(), (if (low >= .95f && other != null) other.intrinsicZoomRatio else low)..(zoom?.maxZoomRatio ?: 1f).coerceAtLeast(1f), info.exposureState.let { if (it.isExposureCompensationSupported) it.exposureCompensationRange.lower..it.exposureCompensationRange.upper else 0..0 },
            if (manual) fact(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { it.lower..it.upper } else null, if (manual) fact(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { it.lower..it.upper } else null, if (manual) fact(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f else 0f, Pro.lights.filterIndexed { i, _ -> WHITES[i] in whites },
            ImageCapture.OUTPUT_FORMAT_RAW_JPEG in ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats, SIZES.filter { (_, quality) -> videos.isQualitySupported(quality, DynamicRange.SDR) }.map { it.first }, videos.isStabilizationSupported, "video/hevc" in Recorder.getSupportedVideoMimeTypes(), fastest(info), (area?.let { it.width * it.height } ?: 0))
    }
    @SuppressLint("RestrictedApi") private fun fastest(info: CameraInfo): Int = try { if (Recorder.getHighSpeedVideoCapabilities(info) == null) 0 else info.getSupportedFrameRateRanges(HighSpeedVideoSessionConfig(VideoCapture.withOutput(Recorder.Builder().build()), Preview.Builder().build())).maxOfOrNull { it.upper } ?: 0 } catch (_: RuntimeException) { 0 }

    private fun shape(wide: Boolean, size: Size? = null) = ResolutionSelector.Builder().setAspectRatioStrategy(if (wide) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).apply { if (size != null) setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)) }.build()
    /** Without [all], only what the way cannot do without. */
    private fun session(setup: Setup, info: CameraInfo, all: Boolean): SessionConfig? {
        val way = setup.way; val options = setup.options; val film = way == Way.Video || way == Way.Slow; val wide = film || way == Way.Lapse || (options.shape == Shape.Wide && way != Way.Document && way != Way.Panorama && way != Way.Code)
        val seeing = Preview.Builder().setResolutionSelector(shape(wide)).also { if (way == Way.Pro) listen(it) }.build(); seeing.setSurfaceProvider { request = it }; val parts = ArrayList<UseCase>(); parts += seeing
        if (film) {
            val best = SIZES.firstOrNull { it.first == options.size }?.second ?: Quality.FHD; val tape = Recorder.Builder().setExecutor(io)
            if (way == Way.Slow) { if (can.slow == 0) return null; val fast = Recorder.getHighSpeedVideoCapabilities(info) ?: return null; val quality = listOf(Quality.FHD, Quality.HD, Quality.SD).firstOrNull { fast.isQualitySupported(it, DynamicRange.SDR) } ?: return null; val video = VideoCapture.withOutput(tape.setQualitySelector(QualitySelector.from(quality)).build()); this.film = video; return HighSpeedVideoSessionConfig(video, seeing, Range(can.slow, can.slow), true) }
            tape.setQualitySelector(QualitySelector.from(best, FallbackStrategy.lowerQualityOrHigherThan(best))); if (options.hevc && can.hevc) tape.setVideoMimeType("video/hevc")
            val video = VideoCapture.Builder(tape.build()).apply { if (options.steady && can.steady && all) setVideoStabilizationEnabled(true) }.build(); this.film = video; parts += video
            if (all) { val still = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setResolutionSelector(shape(true)).build(); shot = still; parts += still } else shot = null
            return SessionConfig.Builder(parts).apply { setup.look?.let { look -> effect?.close(); effect = LookEffect(look) { main.execute { trouble = "The filter does not work on this phone" } }.also { addEffect(it) } } }.build()
        }
        if (way != Way.Code && way != Way.Lapse && way != Way.Panorama) { val most = when (way) { Way.Night -> Size(3264, 2448); Way.Portrait, Way.Document -> Size(4032, 3024); else -> null }?.let { if (wide) Size(it.width, it.width * 9 / 16) else it }
            val still = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(95).setResolutionSelector(shape(wide, most)).apply { if (all && options.raw && can.raw && (way == Way.Photo || way == Way.Pro)) setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG) }.build(); shot = still; parts += still }
        if (all || shot == null) { val look = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setResolutionSelector(shape(wide, when (way) { Way.Lapse -> Size(1920, 1080); Way.Panorama, Way.Code -> Size(1280, 960); else -> Size(960, 720) })).build(); look.setAnalyzer(behind, ::frame); analysis = look; parts += look }
        return SessionConfig.Builder(parts).build()
    }

    private fun frame(image: ImageProxy) = image.use { val to = seen ?: return@use; val now = SystemClock.elapsedRealtime(); if (now < next) return@use; next = if (now - next > every) now + every else next + every
        val plane = image.planes[0]; val light = ByteArray(plane.buffer.remaining()); plane.buffer.get(light); val turn = image.imageInfo.rotationDegrees; val need = plane.rowStride * image.height
        try { to(Frame(if (light.size < need) light.copyOf(need) else light, image.width, image.height, plane.rowStride, turn) { val picture = image.toBitmap(); if (turn == 0) picture else Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, Matrix().apply { setRotate(turn.toFloat()) }, true) }) } catch (_: RuntimeException) { } }
    override fun watch(every: Long, seen: ((Frame) -> Unit)?) { this.every = every; next = 0; this.seen = seen }

    @Composable override fun Picture(modifier: Modifier, look: Look) {
        val now = request; val points = remember { MutableCoordinateTransformer() }; SideEffect { transformer = points }; val layer = rememberGraphicsLayer(); val filter = remember(look) { ColorFilter.colorMatrix(ColorMatrix(look.matrix)) }
        // A video has its filter already, from the effect.
        val painted = if (look.plain || effect != null) modifier else modifier.drawWithContent { layer.record { this@drawWithContent.drawContent() }; layer.colorFilter = filter; drawLayer(layer) }
        if (now != null) key(now) { CameraXViewfinder(now, painted.onSizeChanged { size = it }, ImplementationMode.EMBEDDED, points, contentScale = ContentScale.Crop) }
    }

    override fun zoom(x: Float) { val provider = provider ?: return; val setup = setup ?: return; val info = side(provider, setup.front) ?: return; val lens = other(provider, setup.front); val far = x < 1f && (info.zoomState.value?.minZoomRatio ?: 1f) >= .95f && lens != null; if (far != wide) { wide = far; bind(provider); flash(flash) }; camera?.cameraControl?.setZoomRatio(if (wide) (x / lens!!.intrinsicZoomRatio).coerceAtLeast(1f) else x) }
    override fun focus(x: Float, y: Float) { val now = request ?: return; val control = camera?.cameraControl ?: return; val at = transformer?.run { Offset(x * size.width, y * size.height).transform() } ?: return; val point = SurfaceOrientedMeteringPointFactory(now.resolution.width.toFloat(), now.resolution.height.toFloat()).createPoint(at.x, at.y); control.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(5, TimeUnit.SECONDS).build()) }
    override fun light(steps: Int) { if (can.light.last > 0) camera?.cameraControl?.setExposureCompensationIndex(steps) }
    override fun flash(mode: Int) { flash = mode; shot?.flashMode = when (mode) { 0 -> ImageCapture.FLASH_MODE_OFF; 1 -> ImageCapture.FLASH_MODE_AUTO; else -> ImageCapture.FLASH_MODE_ON } }
    override fun torch(on: Boolean) { if (camera?.cameraInfo?.hasFlashUnit() == true) camera?.cameraControl?.enableTorch(on) }
    override fun turn(degrees: Int) { turn = degrees; val to = when (degrees) { 90 -> Surface.ROTATION_270; 180 -> Surface.ROTATION_180; 270 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }; shot?.targetRotation = to; film?.targetRotation = to; analysis?.targetRotation = to }

    // By hand
    private fun listen(builder: Preview.Builder) { var last = 0L; Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() { override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) { val now = SystemClock.elapsedRealtime(); if (now - last < 250) return; last = now; val new = Seeing(result[CaptureResult.SENSOR_SENSITIVITY] ?: 0, result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0, result[CaptureResult.LENS_FOCUS_DISTANCE] ?: 0f); main.execute { if (hand.iso == null && hand.time == null) seeing = new else seeing = seeing.copy(near = new.near) } } }) }
    override fun hand(hand: Hand) { this.hand = hand; apply(false) }
    /** What is seen cannot take longer than a moment, so a long photo is only that long when it is taken. */
    private fun apply(photo: Boolean) = camera?.let { camera -> val set = CaptureRequestOptions.Builder(); val hand = hand
        if (hand.iso != null || hand.time != null) { var iso = hand.iso ?: seeing.iso.takeIf { it > 0 } ?: 200; var time = hand.time ?: seeing.time.takeIf { it > 0 } ?: 16_000_000L; if (!photo && time > MOMENT) { iso = (iso * (time / MOMENT)).coerceAtMost(can.iso?.last?.toLong() ?: 800L).toInt(); time = MOMENT }
            set.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF).setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, can.iso?.let { iso.coerceIn(it) } ?: iso).setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, can.times?.let { time.coerceIn(it) } ?: time).setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, time) }
        hand.white?.let { set.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, WHITES[Pro.lights.indexOf(it).coerceAtLeast(0)]) }
        hand.near?.let { set.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF).setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, it) }
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(set.build()) }

    override suspend fun shoot(into: File, raw: File?): Boolean {
        val shot = shot ?: return false; val both = raw != null && shot.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG; val long = (hand.time ?: 0) > MOMENT; if (long) try { withTimeoutOrNull(3000) { CompletableDeferred<Unit>().also { set -> apply(true)?.addListener({ set.complete(Unit) }, main) ?: set.complete(Unit) }.await() } } catch (_: Exception) { }
        val done = CompletableDeferred<Boolean>(); var saved = 0; val answer = object : ImageCapture.OnImageSavedCallback { override fun onImageSaved(results: ImageCapture.OutputFileResults) { if (++saved == if (both) 2 else 1) done.complete(true) }; override fun onError(e: ImageCaptureException) { done.complete(into.length() > 0 && saved > 0) } }
        val jpeg = ImageCapture.OutputFileOptions.Builder(into).build(); try { if (both) shot.takePicture(ImageCapture.OutputFileOptions.Builder(raw!!).build(), jpeg, main, answer) else shot.takePicture(jpeg, main, answer) } catch (_: IllegalStateException) { return false }
        return (withTimeoutOrNull(25_000 + (hand.time ?: 0) / 1_000_000 * 2) { done.await() } ?: false).also { if (long) apply(false) }
    }

    override fun record(name: String, options: Options, sound: Boolean, place: Pair<Double, Double>?, asked: Asked?, done: (String?, String?) -> Unit): Tape? {
        val film = film ?: return null; val where = place?.let { (a, b) -> Location("camera").apply { latitude = a; longitude = b } }
        val into = asked?.into; val seconds = asked?.seconds ?: 0; val bytes = asked?.bytes ?: 0
        val pending = try { if (into != null) film.output.prepareRecording(context, FileDescriptorOutputOptions.Builder(context.contentResolver.openFileDescriptor(Uri.parse(into), "rw") ?: return null).apply { where?.let { setLocation(it) }; if (seconds > 0) setDurationLimitMillis(seconds * 1000L); if (bytes > 0) setFileSizeLimit(bytes) }.build())
            else film.output.prepareRecording(context, MediaStoreOutputOptions.Builder(context.contentResolver, android.provider.MediaStore.Video.Media.getContentUri(keep.volume(options.card))).setContentValues(keep.values("$name.mp4", "video/mp4", "DCIM/Camera")).apply { where?.let { setLocation(it) }; if (seconds > 0) setDurationLimitMillis(seconds * 1000L); if (bytes > 0) setFileSizeLimit(bytes) }.build()) } catch (_: Exception) { return null }
        @SuppressLint("MissingPermission") if (sound) try { pending.withAudioEnabled() } catch (_: SecurityException) { }
        val tape = Rolling(); return try { tape.recording = pending.start(main) { event -> tape.ms = event.recordingStats.recordedDurationNanos / 1_000_000
            if (event is VideoRecordEvent.Finalize) { val link = into ?: event.outputResults.outputUri.toString().takeIf { it.isNotEmpty() }; val good = event.error != VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA && event.recordingStats.numBytesRecorded > 0; if (good && into == null && link != null) keep.remember(link)
                done(link.takeIf { good }, when { event.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> "There is no more room. The video is saved up to here"; !good -> "That was too short for a video"; event.error == VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED || event.error == VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR || event.error == VideoRecordEvent.Finalize.ERROR_UNKNOWN -> "The recording stopped by itself. The video is saved up to here"; else -> null }) } }; tape } catch (_: IllegalStateException) { null } catch (_: SecurityException) { null }
    }
    private class Rolling : Tape { var recording: Recording? = null; override var ms by mutableLongStateOf(0L); override fun pause() { recording?.pause() }; override fun resume() { recording?.resume() }; override fun stop() { recording?.stop() } }

    companion object {
        private const val MOMENT = 100_000_000L; private val SIZES = listOf(720 to Quality.HD, 1080 to Quality.FHD, 2160 to Quality.UHD)
        /** In the order of [Pro.lights]. */ private val WHITES = intArrayOf(CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT, CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT, CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT, CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CameraMetadata.CONTROL_AWB_MODE_SHADE)
    }
}
