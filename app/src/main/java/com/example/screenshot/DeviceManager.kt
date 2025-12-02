package com.example.screenshot

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class DeviceManager(private val mediaProjectionManager: MediaProjectionManager) {

    companion object {
        private const val TAG = "DeviceManager"
        private const val VIRTUAL_DISPLAY_NAME = "ScreenshotDisplay"
        private const val VIRTUAL_DISPLAY_FLAGS = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
    }

    private var mediaProjection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0
    private var mediaProjectionCallback: MediaProjection.Callback? = null
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Sets the MediaProjection instance for screen capture
     */
    fun setMediaProjection(mediaProjection: MediaProjection) {
        this.mediaProjection = mediaProjection
        registerMediaProjectionCallback(mediaProjection)
    }

    /**
     * Registers a callback to handle MediaProjection state changes
     * This MUST be called before creating a VirtualDisplay
     */
    private fun registerMediaProjectionCallback(mediaProjection: MediaProjection) {
        mediaProjectionCallback?.let { callback ->
            try {
                this.mediaProjection?.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "Error unregistering existing callback: ${e.message}")
            }
        }

        mediaProjectionCallback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "MediaProjection stopped - cleaning up resources (DeviceManager)")
                handler.post {
                    cleanup()
                }
                super.onStop()
            }
        }

        try {
            mediaProjection.registerCallback(mediaProjectionCallback!!, handler)
            Log.d(TAG, "MediaProjection callback registered successfully")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register MediaProjection callback: ${e.message}")
        }
    }

    /**
     * Initializes screen dimensions from WindowManager
     */
    fun initializeScreenDimensions(windowManager: WindowManager) {
        val displayMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getMetrics(displayMetrics)
        screenWidth = displayMetrics.widthPixels
        screenHeight = displayMetrics.heightPixels
        screenDensity = displayMetrics.densityDpi
        Log.d(TAG, "Screen dimensions: ${screenWidth}x${screenHeight}, density: $screenDensity")
    }

    /**
     * Takes a screenshot and saves it to the specified path
     * NOTE: Call from a background thread
     */
    fun takeScreenshot(screenshotPath: File?): Bitmap? {
        return try {
            Log.d(TAG, "Starting screenshot capture...")

            if (screenshotPath == null) {
                Log.e(TAG, "Screenshot path is null")
                return null
            }

            if (mediaProjection == null) {
                Log.e(TAG, "MediaProjection is not set. Permission not granted.")
                return null
            }

            if (screenWidth == 0 || screenHeight == 0) {
                Log.e(TAG, "Screen dimensions not initialized")
                return null
            }

            screenshotPath.parentFile?.mkdirs()

            Log.d(TAG, "Screenshot path: ${screenshotPath.absolutePath}")
            Log.d(TAG, "Screen size: ${screenWidth}x${screenHeight}")

            if (mediaProjectionCallback == null) {
                Log.e(TAG, "MediaProjection callback is not registered! Attempting to register.")
                if (mediaProjection != null) {
                    registerMediaProjectionCallback(mediaProjection!!)
                } else {
                    Log.e(TAG, "Cannot register callback: MediaProjection is null")
                    return null
                }
            }

            cleanup()

            imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)

            virtualDisplay = try {
                mediaProjection?.createVirtualDisplay(
                    VIRTUAL_DISPLAY_NAME,
                    screenWidth,
                    screenHeight,
                    screenDensity,
                    VIRTUAL_DISPLAY_FLAGS,
                    imageReader?.surface,
                    null,
                    null
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create VirtualDisplay: ${e.message}", e)
                null
            }

            if (virtualDisplay == null) {
                Log.e(TAG, "VirtualDisplay creation failed")
                cleanup()
                return null
            }

            Log.d(TAG, "VirtualDisplay created")

            var image: Image? = null
            val start = System.currentTimeMillis()
            val timeoutMs = 2000L
            while (image == null && System.currentTimeMillis() - start < timeoutMs) {
                image = try {
                    imageReader?.acquireLatestImage()
                } catch (e: Exception) {
                    Log.w(TAG, "acquireLatestImage threw: ${e.message}")
                    null
                }
                if (image == null) {
                    try {
                        Thread.sleep(100)
                    } catch (ie: InterruptedException) {
                        Log.w(TAG, "Interrupted while waiting for image")
                        break
                    }
                }
            }

            if (image == null) {
                Log.e(TAG, "Failed to acquire image from ImageReader after waiting")
                cleanup()
                return null
            }

            Log.d(TAG, "Image acquired successfully")

            val bitmap = imageToBitmap(image)
            image.close()

            if (bitmap == null) {
                Log.e(TAG, "Failed to convert image to bitmap")
                cleanup()
                return null
            }

            Log.d(TAG, "Bitmap created: ${bitmap.width}x${bitmap.height}")

            val saved = saveBitmapToFile(bitmap, screenshotPath)
            if (saved) {
                Log.i(TAG, "Screenshot captured and saved successfully")
                cleanup()
                return bitmap
            } else {
                Log.e(TAG, "Failed to save screenshot to file")
                cleanup()
                return null
            }

        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception while taking screenshot: ${e.message}", e)
            cleanup()
            null
        } catch (e: IOException) {
            Log.e(TAG, "IO exception while taking screenshot: ${e.message}", e)
            cleanup()
            null
        } catch (e: InterruptedException) {
            Log.e(TAG, "Thread interrupted: ${e.message}", e)
            cleanup()
            null
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception while taking screenshot: ${e.message}", e)
            cleanup()
            null
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * screenWidth

            val bitmapWidth = if (rowPadding > 0) {
                screenWidth + rowPadding / pixelStride
            } else {
                screenWidth
            }

            val bitmap = Bitmap.createBitmap(bitmapWidth, screenHeight, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)

            if (rowPadding == 0) {
                bitmap
            } else {
                val croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
                bitmap.recycle()
                croppedBitmap
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert image to bitmap: ${e.message}", e)
            null
        }
    }

    private fun saveBitmapToFile(bitmap: Bitmap, file: File): Boolean {
        return try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                Log.d(TAG, "Bitmap saved successfully to ${file.absolutePath}")
                true
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to save bitmap to file: ${e.message}", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception while saving bitmap: ${e.message}", e)
            false
        }
    }

    private fun cleanup() {
        try {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
            Log.d(TAG, "Resources cleaned up")
        } catch (e: Exception) {
            Log.e(TAG, "Error during cleanup: ${e.message}", e)
        }
    }

    fun release() {
        cleanup()
        mediaProjectionCallback?.let { callback ->
            try {
                mediaProjection?.unregisterCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "Exception unregistering callback during release: ${e.message}")
            }
            mediaProjectionCallback = null
        }
        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Exception stopping mediaProjection during release: ${e.message}")
        }
        mediaProjection = null
    }
}
