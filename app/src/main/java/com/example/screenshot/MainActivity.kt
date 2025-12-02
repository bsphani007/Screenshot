package com.example.screenshot

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.media.projection.MediaProjection
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
        private const val SCREENSHOT_DELAY_MS = 500L
        private const val CALCULATOR_OPEN_DELAY_MS = 4000L
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_INTENT = "extra_result_intent"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var deviceManager: DeviceManager
    private var screenshotPath: File? = null
    private var isCalculatorScreenshotMode = false
    private var mMediaProjection: MediaProjection? = null

    // Activity result launcher for MediaProjection permission
    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            try {
                Log.i(TAG, "MediaProjection permission granted")

                val mediaProjection = mediaProjectionManager.getMediaProjection(
                    result.resultCode,
                    result.data!!
                )

                if (mediaProjection != null) {
                    mMediaProjection = mediaProjection

                    // Register local callback to clear local instance (deviceManager & service register their own)
                    mediaProjection.registerCallback(object : MediaProjection.Callback() {
                        override fun onStop() {
                            super.onStop()
                            Log.d(TAG, "MediaProjection stopped via callback (Activity)")
                            mMediaProjection = null
                        }
                    }, handler)

                    // Give DeviceManager the projection immediately
                    deviceManager.setMediaProjection(mediaProjection)

                    // Start/notify the foreground service with projection extras so service can hold it
                    try {
                        val serviceIntent = Intent(this, MediaProjectionService::class.java).apply {
                            action = MediaProjectionService.ACTION_START
                            putExtra(EXTRA_RESULT_CODE, result.resultCode)
                            putExtra(EXTRA_RESULT_INTENT, result.data)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            ContextCompat.startForegroundService(this, serviceIntent)
                        } else {
                            startService(serviceIntent)
                        }
                        Log.d(TAG, "Started MediaProjectionService with permission data")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to start service with projection: ${e.message}", e)
                    }

                    // Initialize screen dimensions
                    val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                    deviceManager.initializeScreenDimensions(windowManager)

                    // Continue flow depending on mode
                    if (isCalculatorScreenshotMode) {
                        Log.d(TAG, "Permission granted during Settings flow - moving app to background and opening Settings")
                        moveTaskToBack(true)

                        handler.postDelayed({
                            val settingsApp = SettingsApp(this)
                            val opened = settingsApp.open()
                            if (!opened) {
                                Log.e(TAG, "Failed to open Settings after permission granted")
                                Toast.makeText(this, "Failed to open Settings app", Toast.LENGTH_SHORT).show()
                                isCalculatorScreenshotMode = false
                                return@postDelayed
                            }
                            handler.postDelayed({
                                try {
                                    deviceManager.setMediaProjection(mMediaProjection!!)
                                    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                                    deviceManager.initializeScreenDimensions(wm)
                                    takeScreenshotAfterDelay(CALCULATOR_OPEN_DELAY_MS)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Error scheduling screenshot after opening Settings: ${e.message}", e)
                                    isCalculatorScreenshotMode = false
                                }
                            }, 500)
                        }, 300)
                    } else {
                        Log.d(TAG, "Regular screenshot mode - taking screenshot immediately (post-permission)")
                        takeScreenshotAfterDelay(SCREENSHOT_DELAY_MS)
                    }

                } else {
                    Log.e(TAG, "MediaProjection is null")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get MediaProjection: ${e.message}", e)
            }
        } else {
            Log.e(TAG, "MediaProjection permission denied - result code: ${result.resultCode}, data: ${result.data}")
            val modeText = if (isCalculatorScreenshotMode) "Settings Screenshot" else "Regular Screenshot"
            Log.e(TAG, "=== $modeText Flow FAILED: Permission Denied ===")
            Toast.makeText(this, "Screen capture permission denied", Toast.LENGTH_SHORT).show()

            if (isCalculatorScreenshotMode) {
                closeSettingsAndReturnToApp()
            }

            isCalculatorScreenshotMode = false
            stopForegroundService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        deviceManager = DeviceManager(mediaProjectionManager)

        val btnTakeScreenshot = findViewById<Button>(R.id.btnTakeScreenshot)
        btnTakeScreenshot.setOnClickListener {
            Log.d(TAG, "Take Screenshot button clicked")
            isCalculatorScreenshotMode = false
            executeScreenshotFlow()
        }

        val btnCalculatorScreenshot = findViewById<Button>(R.id.btnCalculatorScreenshot)
        btnCalculatorScreenshot.setOnClickListener {
            Log.d(TAG, "Settings Screenshot button clicked")
            isCalculatorScreenshotMode = true
            executeCalculatorScreenshotFlow()
        }
    }

    private fun executeScreenshotFlow() {
        try {
            Log.d(TAG, "=== Starting Regular Screenshot Flow ===")

            screenshotPath = try {
                getScreenshotFile().apply {
                    Log.d(TAG, "Step 1: Created screenshot file: ${absolutePath}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Step 1: Failed to create screenshot file: ${e.message}", e)
                null
            }

            if (screenshotPath == null) {
                Log.e(TAG, "Cannot proceed without screenshot path")
                Toast.makeText(this, "Failed to create screenshot file", Toast.LENGTH_SHORT).show()
                return
            }

            Log.d(TAG, "Step 1: Screenshot will be saved to: ${screenshotPath?.absolutePath}")

            Log.d(TAG, "Step 2: Starting foreground service... (without projection data; will attach later if needed)")
            startForegroundService()

            if (mMediaProjection != null) {
                Log.d(TAG, "Step 3: Using cached MediaProjection instance")
                deviceManager.setMediaProjection(mMediaProjection!!)
                val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                deviceManager.initializeScreenDimensions(windowManager)
                takeScreenshotAfterDelay(SCREENSHOT_DELAY_MS)
            } else {
                Log.d(TAG, "Step 3: Waiting for service to start, then requesting permission...")
                handler.postDelayed({
                    requestScreenCapturePermission()
                }, 300)
            }

        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception in screenshot flow: ${e.message}", e)
            e.printStackTrace()
        }
    }

    private fun executeCalculatorScreenshotFlow() {
        try {
            Log.d(TAG, "=== Starting Settings Screenshot Flow ===")

            screenshotPath = try {
                getScreenshotFile("Settings_").apply {
                    Log.d(TAG, "Step 1: Created Settings screenshot file: ${absolutePath}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Step 1: Failed to create screenshot file: ${e.message}", e)
                null
            }

            if (screenshotPath == null) {
                Log.e(TAG, "Cannot proceed without screenshot path")
                Toast.makeText(this, "Failed to create screenshot file", Toast.LENGTH_SHORT).show()
                isCalculatorScreenshotMode = false
                return
            }

            Log.d(TAG, "Step 1: Screenshot will be saved to: ${screenshotPath?.absolutePath}")

            Log.d(TAG, "Step 2: Starting foreground service...")
            startForegroundService()

            // Request permission first if not already available
            if (mMediaProjection == null) {
                Log.d(TAG, "No cached MediaProjection - requesting permission BEFORE moving to background")
                requestScreenCapturePermission()
                return
            }

            Log.d(TAG, "Have cached MediaProjection - proceeding to move to background and open Settings")
            moveTaskToBack(true)

            handler.postDelayed({
                Log.d(TAG, "Opening Settings app...")
                val settingsApp = SettingsApp(this)
                val settingsOpened = settingsApp.open()

                if (!settingsOpened) {
                    Log.e(TAG, "Failed to open Settings - aborting Settings screenshot flow")
                    Toast.makeText(this, "Failed to open Settings app", Toast.LENGTH_SHORT).show()
                    isCalculatorScreenshotMode = false
                    return@postDelayed
                }

                Log.i(TAG, "Settings opened successfully")


                handler.postDelayed({
                    Log.d(TAG, "Scheduling Settings screenshot capture using cached projection")
                    deviceManager.setMediaProjection(mMediaProjection!!)
                    val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                    deviceManager.initializeScreenDimensions(windowManager)
                    takeScreenshotAfterDelay(CALCULATOR_OPEN_DELAY_MS)
                }, 500)

            }, 300)

        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception in Settings screenshot flow: ${e.message}", e)
            e.printStackTrace()
            isCalculatorScreenshotMode = false
        }
    }

    private fun requestScreenCapturePermission() {
        try {
            Log.d(TAG, "Requesting MediaProjection permission...")
            val captureIntent = mediaProjectionManager.createScreenCaptureIntent()
            screenCaptureLauncher.launch(captureIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to request screen capture permission: ${e.message}", e)
        }
    }

    private fun takeScreenshotAfterDelay(delayMs: Long = SCREENSHOT_DELAY_MS) {
        Log.d(TAG, "Scheduling screenshot capture after ${delayMs}ms delay")
        handler.postDelayed({
            try {
                if (screenshotPath == null) {
                    Log.e(TAG, "Screenshot path is null")
                    return@postDelayed
                }

                val modeText = if (isCalculatorScreenshotMode) "Settings Screenshot" else "Regular Screenshot"
                Log.d(TAG, "=== Taking $modeText ===")

                Thread {
                    try {
                        if (mMediaProjection == null) {
                            Log.d(TAG, "No local MediaProjection instance; deviceManager must rely on service-held projection")
                        } else {
                            deviceManager.setMediaProjection(mMediaProjection!!)
                        }

                        val screenshot = deviceManager.takeScreenshot(screenshotPath)

                        runOnUiThread {
                            if (screenshot != null) {
                                val savedPath = screenshotPath?.absolutePath
                                Log.i(TAG, "=== $modeText SUCCESS ===")
                                Log.i(TAG, "Screenshot captured successfully")
                                Log.d(TAG, "Screenshot saved to: $savedPath")

                                val message = if (isCalculatorScreenshotMode) {
                                    "Settings screenshot taken\n$savedPath"
                                } else {
                                    "Screenshot taken\n$savedPath"
                                }

                                if (isCalculatorScreenshotMode) {
                                    Log.d(TAG, "Closing Settings and returning to our app...")
                                    closeSettingsAndReturnToApp()
                                }

                                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                            } else {
                                Log.e(TAG, "=== $modeText FAILED ===")
                                Log.e(TAG, "Screenshot capture failed")
                                val message = if (isCalculatorScreenshotMode) {
                                    "Failed to capture Settings screenshot"
                                } else {
                                    "Failed to capture screenshot"
                                }
                                Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()

                                if (isCalculatorScreenshotMode) {
                                    closeSettingsAndReturnToApp()
                                }
                            }

                            if (isCalculatorScreenshotMode) {
                                Log.d(TAG, "Resetting Settings screenshot mode flag")
                                isCalculatorScreenshotMode = false
                            }

                            Log.d(TAG, "=== $modeText Flow Complete ===")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Unexpected exception while taking screenshot on background thread: ${e.message}", e)
                        runOnUiThread {
                            isCalculatorScreenshotMode = false
                            Toast.makeText(this@MainActivity, "Error capturing screenshot: ${e.localizedMessage ?: e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }.start()

            } catch (e: Exception) {
                Log.e(TAG, "Unexpected exception while scheduling screenshot: ${e.message}", e)
                e.printStackTrace()
                isCalculatorScreenshotMode = false
            }
        }, delayMs)
    }

    private fun startForegroundService() {
        try {
            val serviceIntent = Intent(this, MediaProjectionService::class.java).apply {
                action = MediaProjectionService.ACTION_START
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, serviceIntent)
            } else {
                startService(serviceIntent)
            }
            Log.d(TAG, "Foreground service started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start foreground service: ${e.message}", e)
        }
    }

    private fun stopForegroundService() {
        try {
            val serviceIntent = Intent(this, MediaProjectionService::class.java).apply {
                action = MediaProjectionService.ACTION_STOP
            }
            stopService(serviceIntent)
            Log.d(TAG, "Foreground service stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop foreground service: ${e.message}", e)
        }
    }

    private fun closeSettingsAndReturnToApp() {
        try {
            Log.d(TAG, "Bringing our app to front to close Settings...")
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
            Log.d(TAG, "Returned to our app - Settings should now be in background")
        } catch (e: Exception) {
            Log.e(TAG, "Error returning to app: ${e.message}", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        deviceManager.release()
        stopForegroundService()
    }

    private fun getScreenshotFile(prefix: String = ""): File {
        val screenshotsDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            "Screenshots"
        )

        if (!screenshotsDir.exists()) {
            screenshotsDir.mkdirs()
            Log.d(TAG, "Created Screenshots directory: ${screenshotsDir.absolutePath}")
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "${prefix}Screenshot_${timestamp}.png"

        val file = File(screenshotsDir, fileName)
        Log.d(TAG, "Generated screenshot file path: ${file.absolutePath}")
        return file
    }
}
