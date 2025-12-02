package com.example.screenshot

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.util.Log
import android.widget.Toast

class Calculator(private val context: Context) {
    
    companion object {
        private const val TAG = "Calculator"
        // Common calculator package names
        private val CALCULATOR_PACKAGES = listOf(
            "com.sec.android.app.popupcalculator",  // Samsung
            "com.android.calculator2",              // AOSP
            "com.google.android.calculator",        // Google Calculator
            "com.coloros.calculator",               // ColorOS/Oppo
            "com.miui.calculator",                  // Xiaomi/MIUI
            "com.huawei.calculator",                // Huawei
            "com.sony.drbd.calculator",             // Sony
            "com.lge.calculator",                   // LG
            "com.hp.android.calculator",            // HP
            "com.microblink.photomath",             // PhotoMath
            "com.xlythe.calculator.holo",           // Holo Calculator
        )
    }
    
    /**
     * Opens the calculator application
     * @return true if calculator was opened successfully, false otherwise
     */
    fun open(): Boolean {
        return try {
            Log.d(TAG, "Attempting to open calculator...")
            
            val intent = getCalculatorIntent()
            
            if (intent != null) {
                // Verify the intent can be resolved before attempting to launch
                val packageManager = context.packageManager
                if (intent.resolveActivity(packageManager) == null) {
                    Log.e(TAG, "Intent cannot be resolved - no activity can handle this intent")
                    Toast.makeText(context, "Calculator app found but cannot be launched", Toast.LENGTH_LONG).show()
                    return false
                }
                
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                
                // Log intent details for debugging
                val component = intent.component
                Log.d(TAG, "Launching calculator - Package: ${component?.packageName}, Class: ${component?.className}")
                
                context.startActivity(intent)
                Log.i(TAG, "Calculator opened successfully")
                Toast.makeText(context, "Calculator opened", Toast.LENGTH_SHORT).show()
                true
            } else {
                Log.e(TAG, "Could not find calculator application")
                Toast.makeText(context, "Calculator app not found. Check logcat for details.", Toast.LENGTH_LONG).show()
                false
            }
            
        } catch (e: android.content.ActivityNotFoundException) {
            Log.e(TAG, "ActivityNotFoundException: Calculator app not found or cannot be launched", e)
            Toast.makeText(context, "Calculator app not found. Please install a calculator app.", Toast.LENGTH_LONG).show()
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException: Permission denied to launch calculator", e)
            Toast.makeText(context, "Permission denied to open calculator", Toast.LENGTH_LONG).show()
            false
        } catch (e: Exception) {
            Log.e(TAG, "Exception while opening calculator: ${e.message}", e)
            Log.e(TAG, "Exception type: ${e.javaClass.simpleName}")
            e.printStackTrace()
            Toast.makeText(context, "Failed to open calculator: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }
    
    /**
     * Gets the intent to launch the calculator app
     */
    private fun getCalculatorIntent(): Intent? {
        val packageManager = context.packageManager
        
        // First, try to find calculator using known package names
        Log.d(TAG, "Searching for calculator app by package name...")
        for (packageName in CALCULATOR_PACKAGES) {
            try {
                val intent = packageManager.getLaunchIntentForPackage(packageName)
                if (intent != null) {
                    Log.i(TAG, "✓ Found calculator: $packageName")
                    // Verify it can actually launch
                    if (intent.resolveActivity(packageManager) != null) {
                        return intent
                    } else {
                        Log.w(TAG, "Calculator found but cannot launch: $packageName")
                    }
                } else {
                    Log.v(TAG, "✗ Calculator not found: $packageName")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error checking package $packageName: ${e.message}")
            }
        }
        
        // Try to find calculator by ACTION_MAIN with CATEGORY_APP_CALCULATOR
        Log.d(TAG, "Searching for calculator using ACTION_MAIN with CATEGORY_APP_CALCULATOR...")
        try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_CALCULATOR)
            }
            
            val resolveInfo = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            if (resolveInfo != null) {
                val packageName = resolveInfo.activityInfo.packageName
                Log.i(TAG, "✓ Found calculator via ACTION_MAIN: $packageName")
                // Create a proper launch intent using the resolved package
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                if (launchIntent != null) {
                    return launchIntent
                }
            } else {
                Log.v(TAG, "✗ No calculator found via ACTION_MAIN")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error using ACTION_MAIN: ${e.message}")
        }
        
        // Try to query all calculator activities directly
        Log.d(TAG, "Querying all calculator activities...")
        try {
            val calculatorIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_CALCULATOR)
            }
            // Try with MATCH_DEFAULT_ONLY first
            var activities = packageManager.queryIntentActivities(calculatorIntent, PackageManager.MATCH_DEFAULT_ONLY)
            
            // If no results, try without the flag to get more results
            if (activities.isEmpty()) {
                Log.d(TAG, "No results with MATCH_DEFAULT_ONLY, trying without flag...")
                activities = packageManager.queryIntentActivities(calculatorIntent, 0)
            }
            
            if (activities.isNotEmpty()) {
                Log.i(TAG, "Found ${activities.size} calculator activity(ies)")
                for (resolveInfo in activities) {
                    val packageName = resolveInfo.activityInfo.packageName
                    val activityName = resolveInfo.activityInfo.name
                    Log.i(TAG, "Found calculator activity: $packageName/$activityName")
                    
                    // Try getLaunchIntentForPackage first
                    var launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                    if (launchIntent != null && launchIntent.resolveActivity(packageManager) != null) {
                        Log.i(TAG, "✓ Using calculator via launch intent: $packageName")
                        return launchIntent
                    }
                    
                    // If that fails, create intent directly from ResolveInfo
                    launchIntent = Intent().apply {
                        action = Intent.ACTION_MAIN
                        addCategory(Intent.CATEGORY_LAUNCHER)
                        setClassName(packageName, activityName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    if (launchIntent.resolveActivity(packageManager) != null) {
                        Log.i(TAG, "✓ Using calculator via direct intent: $packageName")
                        return launchIntent
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error querying calculator activities: ${e.message}")
        }
        
        // Last resort: Try to find and launch any calculator app found on device
        Log.d(TAG, "Attempting to find calculator apps by scanning all apps...")
        val foundIntent = debugListCalculatorApps(packageManager)
        if (foundIntent != null) {
            return foundIntent
        }
        
        return null
    }
    
    /**
     * Debug method to list all calculator-related apps installed on the device
     * Returns an intent if a calculator app is found
     */
    private fun debugListCalculatorApps(packageManager: PackageManager): Intent? {
        try {
            val mainIntent = Intent(Intent.ACTION_MAIN, null)
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_DEFAULT_ONLY)
            
            val calculatorApps = mutableListOf<Pair<String, String>>()
            for (resolveInfo in apps) {
                val packageName = resolveInfo.activityInfo.packageName
                val appName = resolveInfo.loadLabel(packageManager).toString()
                val appNameLower = appName.lowercase()
                
                if (appNameLower.contains("calcul") || packageName.contains("calcul")) {
                    calculatorApps.add(Pair(packageName, appName))
                }
            }
            
            if (calculatorApps.isNotEmpty()) {
                Log.i(TAG, "Found ${calculatorApps.size} calculator-related app(s) on device:")
                calculatorApps.forEach { (packageName, appName) ->
                    Log.i(TAG, "  - $packageName ($appName)")
                }
                
                // Try to get launch intent for each calculator app found
                for ((packageName, appName) in calculatorApps) {
                    try {
                        // First try getLaunchIntentForPackage
                        var launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                        if (launchIntent != null && launchIntent.resolveActivity(packageManager) != null) {
                            Log.i(TAG, "✓ Successfully created launch intent for: $packageName ($appName)")
                            return launchIntent
                        }
                        
                        // If that fails, try to find the activity directly
                        val resolveInfo = apps.find { 
                            it.activityInfo.packageName == packageName 
                        }
                        if (resolveInfo != null) {
                            launchIntent = Intent().apply {
                                action = Intent.ACTION_MAIN
                                addCategory(Intent.CATEGORY_LAUNCHER)
                                setClassName(
                                    resolveInfo.activityInfo.packageName,
                                    resolveInfo.activityInfo.name
                                )
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            if (launchIntent.resolveActivity(packageManager) != null) {
                                Log.i(TAG, "✓ Successfully created direct intent for: $packageName ($appName)")
                                return launchIntent
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to create launch intent for $packageName: ${e.message}")
                    }
                }
            } else {
                Log.w(TAG, "No calculator apps found on device")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error listing calculator apps: ${e.message}", e)
        }
        return null
    }
}

