package com.example.screenshot

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.widget.Toast

class SettingsApp(private val context: Context) {

    companion object {
        private const val TAG = "SettingsApp"
    }

    /**
     * Opens the Android Settings application
     * @return true if Settings was opened successfully, false otherwise
     */
    fun open(): Boolean {
        return try {
            Log.d(TAG, "Attempting to open Settings app...")

            val intent = Intent(Settings.ACTION_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }

            context.startActivity(intent)
            Log.i(TAG, "Settings app opened successfully")
            Toast.makeText(context, "Settings opened", Toast.LENGTH_SHORT).show()
            true

        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "ActivityNotFoundException: Settings app not found or cannot be launched", e)
            Toast.makeText(context, "Settings app not found", Toast.LENGTH_LONG).show()
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException: Permission denied to launch Settings", e)
            Toast.makeText(context, "Permission denied to open Settings", Toast.LENGTH_LONG).show()
            false
        } catch (e: Exception) {
            Log.e(TAG, "Exception while opening Settings: ${e.message}", e)
            e.printStackTrace()
            Toast.makeText(context, "Failed to open Settings: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }
}
