package com.gpsphotostamp.app.camera

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.FlashMode
import com.gpsphotostamp.app.data.PhotoSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Camera2 on a thread of its own. Every call returns at once and all camera work happens on that one
 * thread, so nothing blocks the screen and no two steps can overlap. Answers come on the main thread.
 */
class CameraEngine(private val context: Context, private val listener: Listener) {

    interface Listener {
        /** The camera to use is known; the preview surface should now get this size. */
        fun onCameraChosen(spec: CameraSpec)
        fun onCameraReady(spec: CameraSpec)
        /** The camera is closed again. Another app may be using it. */
        fun onCameraFailed()
        fun onNoCamera()
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)

    // Everything below belongs to the camera thread
    private var generation = 0
    private var spec: CameraSpec? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var preview: CaptureRequest.Builder? = null
    private var flash = FlashMode.AUTO
    private var focusState: Int? = null
    private var exposureState: Int? = null
    private var openedAt = 0L
    private var shot: Shot? = null

    private class Shot(val device: Int, val done: (PhotoSource.Shot?) -> Unit) {
        private val startedAt = SystemClock.elapsedRealtime()
        val millis get() = SystemClock.elapsedRealtime() - startedAt
        var step = Step.FOCUSING
        var useFlash = false
        var measuring = false
        var frames = 0
    }

    private enum class Step { FOCUSING, METERING, EXPOSING }

    // ---- called by the screen ----

    fun choose(front: Boolean) = onCameraThread {
        val chosen = try {
            find(front) ?: find(!front)
        } catch (e: CameraAccessException) {
            AppLog.w(TAG, "Cameras not readable", e)
            null
        } catch (e: RuntimeException) {          // some phones throw odd errors here while the camera service restarts
            AppLog.w(TAG, "Cameras not readable", e)
            null
        }
        AppLog.change(TAG, "chosen", "$chosen")
        main.post { if (chosen != null) listener.onCameraChosen(chosen) else listener.onNoCamera() }
    }

    /** Opens the camera chosen before. [surface] must already have the preview size. */
    fun open(spec: CameraSpec, surface: Surface, flash: FlashMode) = onCameraThread {
        closeNow()
        this.flash = flash
        this.spec = spec
        openNow(spec, surface, generation)
    }

    fun close() = onCameraThread { closeNow() }

    /** For the moment the surface disappears: the camera must let go of it first. */
    fun closeAndWait() {
        val closed = CountDownLatch(1)
        if (!handler.post { closeNow(); closed.countDown() }) return
        closed.await(1, TimeUnit.SECONDS)
    }

    fun setFlash(mode: FlashMode) = onCameraThread {
        flash = mode
        startPreview()
    }

    /**
     * Takes a photo; [device] is how far the phone is turned (0, 90, 180, 270). [done] is always called
     * exactly once on the main thread, with null when it did not work.
     */
    fun capture(device: Int, done: (PhotoSource.Shot?) -> Unit) {
        val sent = handler.post {
            if (session == null || shot != null) {
                main.post { done(null) }
                return@post
            }
            val next = Shot(device, done)
            shot = next
            handler.postDelayed({ if (shot === next) finish(null) }, GIVE_UP_MS)
            next.useFlash = flash == FlashMode.ON ||
                flash == FlashMode.AUTO && exposureState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
            guarded { focus(next) }
        }
        if (!sent) done(null)
    }

    fun release() {
        onCameraThread { closeNow() }
        thread.quitSafely()
    }

    // ---- opening and closing ----

    private fun find(front: Boolean): CameraSpec? {
        val wanted = if (front) CameraMetadata.LENS_FACING_FRONT else CameraMetadata.LENS_FACING_BACK
        for (id in manager.cameraIdList) {
            val c = try {
                manager.getCameraCharacteristics(id)
            } catch (_: IllegalArgumentException) {
                continue                                  // listed but not usable
            }
            val facing = c[CameraCharacteristics.LENS_FACING]
            // A plugged-in camera counts as a back camera
            if (facing != wanted && !(facing == CameraMetadata.LENS_FACING_EXTERNAL && !front)) continue
            val map = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: continue
            val photos = map.getOutputSizes(ImageFormat.JPEG).orEmpty().map { Dim(it.width, it.height) }
            val previews = map.getOutputSizes(SurfaceHolder::class.java).orEmpty().map { Dim(it.width, it.height) }
            if (photos.isEmpty() || previews.isEmpty()) continue
            val capture = CameraSpec.captureSize(photos, if (lowMemory()) 8_300_000 else 16_800_000)
            return CameraSpec(
                id = id,
                front = facing == CameraMetadata.LENS_FACING_FRONT,
                sensorOrientation = c[CameraCharacteristics.SENSOR_ORIENTATION] ?: 90,
                hasFlash = c[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true,
                hasAutofocus = c[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]
                    ?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true,
                capture = capture,
                preview = CameraSpec.previewSize(previews, capture),
            )
        }
        return null
    }

    private fun lowMemory() = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice

    @SuppressLint("MissingPermission")   // a missing permission arrives as SecurityException
    private fun openNow(spec: CameraSpec, surface: Surface, mine: Int) = guarded {
        openedAt = SystemClock.elapsedRealtime()
        manager.openCamera(
            spec.id,
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (mine != generation) {          // closed again while it was opening
                        camera.close()
                        return
                    }
                    device = camera
                    guarded { startSession(camera, spec, surface, mine) }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    AppLog.w(TAG, "Another app took the camera")
                    lost(camera)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    AppLog.w(TAG, "Camera error $error")
                    lost(camera)
                }

                private fun lost(camera: CameraDevice) {
                    camera.close()
                    if (mine == generation) fail()
                }
            },
            handler,
        )
    }

    private fun startSession(camera: CameraDevice, spec: CameraSpec, surface: Surface, mine: Int) {
        val pictures = ImageReader.newInstance(spec.capture.width, spec.capture.height, ImageFormat.JPEG, 2)
        pictures.setOnImageAvailableListener({ pictureArrived(it) }, handler)
        reader = pictures

        preview = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(configured: CameraCaptureSession) {
                if (mine != generation) return
                session = configured
                startPreview()
                AppLog.i(TAG, "Camera ${spec.id} ready after ${SystemClock.elapsedRealtime() - openedAt} ms")
                main.post { listener.onCameraReady(spec) }
            }

            override fun onConfigureFailed(failed: CameraCaptureSession) {
                AppLog.w(TAG, "Camera session refused")
                if (mine == generation) fail()
            }
        }
        val outputs = listOf(surface, pictures.surface)
        if (Build.VERSION.SDK_INT >= 28) {
            camera.createCaptureSession(
                SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    outputs.map { OutputConfiguration(it) },
                    { command -> handler.post(command) },
                    callback,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(outputs, callback, handler)
        }
    }

    private fun startPreview() {
        val session = session ?: return
        val request = preview ?: return
        guarded {
            request.applyModes(flash)
            session.setRepeatingRequest(request.build(), watcher, handler)
        }
    }

    private fun closeNow() {
        generation++
        finish(null)
        session = null
        preview = null
        focusState = null
        exposureState = null
        device?.close()              // also ends the session
        device = null
        reader?.close()
        reader = null
    }

    private fun fail() {
        closeNow()
        main.post { listener.onCameraFailed() }
    }

    // ---- taking a photo: focus, then measure the light for the flash, then expose ----

    private val watcher = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            focusState = result[CaptureResult.CONTROL_AF_STATE]
            exposureState = result[CaptureResult.CONTROL_AE_STATE]
            val current = shot ?: return
            guarded {
                when (current.step) {
                    Step.FOCUSING -> if (focusState != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN &&
                        focusState != CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
                    ) meter(current)
                    // The first few results still belong to frames from before the measuring began
                    Step.METERING -> if (exposureState == CaptureResult.CONTROL_AE_STATE_PRECAPTURE) {
                        current.measuring = true
                    } else if (current.measuring || ++current.frames > EARLIER_FRAMES) {
                        expose(current)
                    }
                    Step.EXPOSING -> Unit
                }
            }
        }
    }

    /** The lens follows by itself all the time. Only when it is just moving, wait until it has arrived. */
    private fun focus(shot: Shot) {
        val moving = focusState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN
        if (spec?.hasAutofocus != true || !moving) return meter(shot)
        shot.step = Step.FOCUSING
        limit(shot, Step.FOCUSING, FOCUS_MS) { meter(shot) }
    }

    /** With flash, a weak light first lets the camera measure; otherwise faces come out white. */
    private fun meter(shot: Shot) {
        val session = session ?: return finish(null)
        val request = preview
        if (!shot.useFlash || request == null) return expose(shot)
        shot.step = Step.METERING
        limit(shot, Step.METERING, METER_MS) { expose(shot) }
        request[CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER] = CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START
        session.capture(request.build(), null, handler)
        request[CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER] = CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE
    }

    private fun expose(shot: Shot) {
        val spec = spec ?: return finish(null)
        val camera = device ?: return finish(null)
        val target = reader?.surface ?: return finish(null)
        val session = session ?: return finish(null)
        shot.step = Step.EXPOSING
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(target)
            applyModes(flash)
            set(CaptureRequest.JPEG_ORIENTATION, spec.rotationFor(shot.device))
            set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            set(CaptureRequest.JPEG_THUMBNAIL_SIZE, Size(0, 0))
        }
        session.capture(
            request.build(),
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                    val fired = result[CaptureResult.FLASH_STATE] == CaptureResult.FLASH_STATE_FIRED
                    AppLog.i(
                        TAG,
                        "Exposed after ${shot.millis} ms, flash $flash ${if (fired) "fired" else "not fired"}, " +
                            "ISO ${result[CaptureResult.SENSOR_SENSITIVITY]}, ${(result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L) / 1_000} us, " +
                            "focus ${result[CaptureResult.CONTROL_AF_STATE]}, light ${result[CaptureResult.CONTROL_AE_STATE]}, phone turned ${shot.device}",
                    )
                }

                override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                    AppLog.w(TAG, "The camera refused the photo, reason ${failure.reason}")
                    if (this@CameraEngine.shot === shot) finish(null)
                }
            },
            handler,
        )
    }

    private fun pictureArrived(source: ImageReader) {
        if (source !== reader) return                    // from a camera that is closed already
        val jpeg = try {
            source.acquireNextImage()?.use { image ->
                val buffer = image.planes[0].buffer
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            }
        } catch (e: IllegalStateException) {
            AppLog.w(TAG, "Picture not readable", e)
            null
        } catch (e: OutOfMemoryError) {
            AppLog.w(TAG, "Picture not readable", e)
            null
        }
        val spec = spec
        val current = shot
        if (current == null || spec == null) return      // too late: the shot was given up already
        if (jpeg != null) AppLog.i(TAG, "Picture after ${current.millis} ms, ${jpeg.size / 1024} KB")
        finish(jpeg?.let { PhotoSource.Shot(it, spec.rotationFor(current.device), spec.capture.width > spec.capture.height) })
    }

    private fun finish(result: PhotoSource.Shot?) {
        val current = shot ?: return
        shot = null
        if (result == null) AppLog.w(TAG, "No photo: ended while ${current.step} after ${current.millis} ms")
        main.post { current.done(result) }
    }

    /** Goes on after [millis] even if the camera never reports the step as finished. */
    private fun limit(shot: Shot, step: Step, millis: Long, next: () -> Unit) {
        handler.postDelayed({ if (this.shot === shot && shot.step == step) guarded(next) }, millis)
    }

    // ---- helpers ----

    private fun CaptureRequest.Builder.applyModes(flash: FlashMode) {
        val spec = spec ?: return
        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        if (spec.hasAutofocus) set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        set(
            CaptureRequest.CONTROL_AE_MODE,
            when {
                !spec.hasFlash || flash == FlashMode.OFF -> CameraMetadata.CONTROL_AE_MODE_ON
                flash == FlashMode.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
            },
        )
        set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
    }

    private fun onCameraThread(block: () -> Unit) {
        handler.post(block)
    }

    /** The camera can vanish at any moment. All the errors that causes mean the same: start over. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: CameraAccessException) {
            AppLog.w(TAG, "Camera lost", e)
            fail()
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Camera not allowed", e)
            fail()
        } catch (e: IllegalStateException) {
            AppLog.w(TAG, "Camera closed meanwhile", e)
            fail()
        } catch (e: IllegalArgumentException) {
            AppLog.w(TAG, "Surface or camera gone", e)
            fail()
        }
    }

    private companion object {
        const val TAG = "CameraEngine"
        const val FOCUS_MS = 900L
        const val METER_MS = 1_500L
        const val EARLIER_FRAMES = 8
        const val GIVE_UP_MS = 9_000L
    }
}
