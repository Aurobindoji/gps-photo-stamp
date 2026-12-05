package com.gpsphotostamp.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import kotlin.math.abs
import kotlin.math.max

enum class FlashMode {
    AUTO, ON, OFF
}

class Camera2Controller(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var textureView: TextureView? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    private var previewSize: Size = Size(1280, 960)
    private var sensorOrientation: Int = 90
    private var isFrontCamera: Boolean = false
    private var hasFlash: Boolean = false
    private var currentFlashMode: FlashMode = FlashMode.AUTO
    private var isCapturing: Boolean = false

    var onCameraStateChanged: ((isFront: Boolean, flash: FlashMode, flashSupported: Boolean) -> Unit)? = null
    var onCameraError: ((String) -> Unit)? = null

    fun attachTextureView(view: TextureView) {
        textureView = view
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                openCamera(width, height)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configureTransform(width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
        if (view.isAvailable) {
            openCamera(view.width, view.height)
        }
    }

    fun startIfReady() {
        val view = textureView ?: return
        if (view.isAvailable && cameraDevice == null) {
            openCamera(view.width, view.height)
        }
    }

    fun switchCamera() {
        isFrontCamera = !isFrontCamera
        val view = textureView
        closeCamera()
        if (view != null && view.isAvailable) {
            openCamera(view.width, view.height)
        }
    }

    fun cycleFlash(): FlashMode {
        currentFlashMode = when (currentFlashMode) {
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
            FlashMode.OFF -> FlashMode.AUTO
        }
        onCameraStateChanged?.invoke(isFrontCamera, currentFlashMode, hasFlash)
        updatePreviewFlash()
        return currentFlashMode
    }

    private fun startBackgroundThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("Camera2BgThread").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join(500)
        } catch (_: InterruptedException) {
        }
        backgroundThread = null
        backgroundHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(viewWidth: Int, viewHeight: Int) {
        startBackgroundThread()
        val cameraId = findCameraId(isFrontCamera) ?: findCameraId(!isFrontCamera)
        if (cameraId == null) {
            onCameraError?.invoke("No camera hardware found on this device.")
            return
        }

        try {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
            isFrontCamera = facing == CameraCharacteristics.LENS_FACING_FRONT
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            onCameraStateChanged?.invoke(isFrontCamera, currentFlashMode, hasFlash)

            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val jpegChoices = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()

            previewSize = chooseOptimalSize(previewChoices, 1920, 1080)
            val captureSize = chooseBestJpegSize(jpegChoices)

            imageReader?.close()
            imageReader = ImageReader.newInstance(
                captureSize.width,
                captureSize.height,
                ImageFormat.JPEG,
                2
            )

            configureTransform(viewWidth, viewHeight)

            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        createPreviewSession()
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        cameraDevice = null
                        onCameraError?.invoke("Camera error ($error)")
                    }
                },
                backgroundHandler
            )
        } catch (e: SecurityException) {
            onCameraError?.invoke("Camera permission required.")
        } catch (e: Exception) {
            onCameraError?.invoke(e.message ?: "Unable to start camera.")
        }
    }

    private fun createPreviewSession() {
        val camera = cameraDevice ?: return
        val view = textureView ?: return
        val surfaceTexture = view.surfaceTexture ?: return
        val reader = imageReader ?: return

        try {
            surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            val previewSurface = Surface(surfaceTexture)
            val captureSurface = reader.surface

            val previewRequestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                applyFlashToBuilder(this)
            }

            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, captureSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(
                                previewRequestBuilder.build(),
                                null,
                                backgroundHandler
                            )
                        } catch (_: Exception) {
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onCameraError?.invoke("Camera session configuration failed.")
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            onCameraError?.invoke(e.message ?: "Preview setup failed.")
        }
    }

    private fun updatePreviewFlash() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val view = textureView ?: return
        val surfaceTexture = view.surfaceTexture ?: return
        try {
            val previewSurface = Surface(surfaceTexture)
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                applyFlashToBuilder(this)
            }
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    fun capturePhoto(
        onCaptured: (jpegBytes: ByteArray, rotationDegrees: Int, isFront: Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        if (isCapturing) return
        val camera = cameraDevice
        val session = captureSession
        val reader = imageReader
        if (camera == null || session == null || reader == null) {
            onError("Camera not ready yet.")
            return
        }

        isCapturing = true
        val frontSnapshot = isFrontCamera
        val jpegRotation = computeJpegOrientation()

        reader.setOnImageAvailableListener({ r ->
            var bytes: ByteArray? = null
            try {
                val image = r.acquireLatestImage()
                if (image != null) {
                    val buffer = image.planes[0].buffer
                    bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    image.close()
                }
            } catch (_: Exception) {
            } finally {
                isCapturing = false
            }
            if (bytes != null) {
                onCaptured(bytes, jpegRotation, frontSnapshot)
            } else {
                onError("Failed to read captured photo.")
            }
        }, backgroundHandler)

        try {
            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                set(CaptureRequest.JPEG_ORIENTATION, jpegRotation)
                applyFlashToBuilder(this)
            }

            session.capture(
                captureBuilder.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        // Image delivered via ImageReader listener
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            isCapturing = false
            onError(e.message ?: "Capture failed.")
        }
    }

    fun closeCamera() {
        try {
            captureSession?.close()
            captureSession = null
            cameraDevice?.close()
            cameraDevice = null
            imageReader?.close()
            imageReader = null
        } catch (_: Exception) {
        }
        isCapturing = false
        stopBackgroundThread()
    }

    private fun applyFlashToBuilder(builder: CaptureRequest.Builder) {
        if (!hasFlash) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
            return
        }
        when (currentFlashMode) {
            FlashMode.AUTO -> {
                builder.set(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                )
            }
            FlashMode.ON -> {
                builder.set(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                )
            }
            FlashMode.OFF -> {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
            }
        }
    }

    private fun computeJpegOrientation(): Int {
        // Activity is locked to portrait (display rotation = 0)
        return if (isFrontCamera) {
            (sensorOrientation) % 360
        } else {
            (sensorOrientation) % 360
        }
    }

    private fun configureTransform(viewWidth: Int, viewHeight: Int) {
        val view = textureView ?: return
        if (viewWidth == 0 || viewHeight == 0) return
        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        // In portrait, camera sensor preview buffer is rotated 90 deg relative to screen
        val bufferW = previewSize.height.toFloat()
        val bufferH = previewSize.width.toFloat()
        val scale = max(viewWidth / bufferW, viewHeight / bufferH)
        val scaledW = bufferW * scale
        val scaledH = bufferH * scale
        val dx = (viewWidth - scaledW) / 2f
        val dy = (viewHeight - scaledH) / 2f
        matrix.setScale(scaledW / viewWidth, scaledH / viewHeight, viewRect.centerX(), viewRect.centerY())
        matrix.postTranslate(0f, 0f)
        // Only apply if aspect ratio differs noticeably
        if (abs(dx) > 1f || abs(dy) > 1f) {
            view.post { view.setTransform(matrix) }
        }
    }

    private fun findCameraId(front: Boolean): String? {
        val desired = if (front) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        for (id in cameraManager.cameraIdList) {
            val chars = cameraManager.getCameraCharacteristics(id)
            if (chars.get(CameraCharacteristics.LENS_FACING) == desired) {
                return id
            }
        }
        return cameraManager.cameraIdList.firstOrNull()
    }

    private fun chooseOptimalSize(choices: List<Size>, maxW: Int, maxH: Int): Size {
        val valid = choices.filter { it.width <= maxW && it.height <= maxH }
        return valid.maxByOrNull { it.width * it.height }
            ?: choices.minByOrNull { it.width * it.height }
            ?: Size(1280, 960)
    }

    private fun chooseBestJpegSize(choices: List<Size>): Size {
        val reasonable = choices.filter { it.width <= 4096 && it.height <= 4096 }
        return reasonable.maxByOrNull { it.width * it.height }
            ?: choices.maxByOrNull { it.width * it.height }
            ?: Size(1920, 1440)
    }
}
