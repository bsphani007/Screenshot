package com.example.screenshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat

class MediaProjectionService : Service() {

    companion object {
        private const val TAG = "MediaProjectionService"
        private const val CHANNEL_ID = "screenshot_service_channel"
        private const val NOTIFICATION_ID = 1

        const val ACTION_START = "com.example.screenshot.START"
        const val ACTION_STOP = "com.example.screenshot.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_INTENT = "extra_result_intent"
    }

    private var mediaProjectionManager: MediaProjectionManager? = null
    private var mediaProjection: MediaProjection? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        Log.d(TAG, "MediaProjectionService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                Log.d(TAG, "Starting foreground service")
                startForeground(NOTIFICATION_ID, createNotification())

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                val dataIntent = intent.getParcelableExtra<Intent>(EXTRA_RESULT_INTENT)

                if (resultCode != -1 && dataIntent != null && mediaProjection == null && mediaProjectionManager != null) {
                    try {
                        mediaProjection = mediaProjectionManager!!.getMediaProjection(resultCode, dataIntent)
                        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                            override fun onStop() {
                                Log.d(TAG, "MediaProjection in service stopped via callback")
                                cleanupProjection()
                                super.onStop()
                            }
                        }, Handler(Looper.getMainLooper()))
                        Log.d(TAG, "MediaProjection created and held by service")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to create MediaProjection in service: ${e.message}", e)
                    }
                } else {
                    Log.d(TAG, "No projection data provided to service or projection already exists")
                }
            }
            ACTION_STOP -> {
                Log.d(TAG, "Stopping foreground service")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                cleanupProjection()
            }
            else -> {
                Log.d(TAG, "onStartCommand: unknown action ${intent?.action}")
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screenshot Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Service for taking screenshots"
            }

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Taking Screenshot")
            .setContentText("Preparing to capture screen...")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "MediaProjectionService destroyed")
        cleanupProjection()
    }

    private fun cleanupProjection() {
        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping projection in service: ${e.message}", e)
        }
        mediaProjection = null
    }
}
