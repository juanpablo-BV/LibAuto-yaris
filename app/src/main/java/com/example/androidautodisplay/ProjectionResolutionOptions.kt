package com.example.androidautodisplay

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

data class ProjectionResolutionOption(
    val key: String,
    val width: Int,
    val height: Int,
    val nativeCode: Int,
    val frameWidth: Int = width,
    val frameHeight: Int = height,
    val marginWidth: Int = 0,
    val marginHeight: Int = 0
)

object ProjectionResolutionOptions {
    private val fixed16x9 = listOf(
        ProjectionResolutionOption(Constants.PROJECTION_RESOLUTION_480P, 800, 480, 1),
        ProjectionResolutionOption(Constants.PROJECTION_RESOLUTION_720P, 1280, 720, 2),
        ProjectionResolutionOption(Constants.PROJECTION_RESOLUTION_1080P, 1920, 1080, 3)
    )

    fun resolve(context: Context, qualityKey: String?, useNativeAspect: Boolean,
                useDashboardAspect: Boolean = false): ProjectionResolutionOption {
        val fixed = fixed16x9.firstOrNull { it.key == qualityKey }
            ?: fixed16x9.first { it.key == Constants.DEFAULT_PROJECTION_RESOLUTION }
        if (!useNativeAspect && !useDashboardAspect) return fixed

        val (screenWidth, screenHeight) = screenSize(context)
        val landscapeWidth = max(screenWidth, screenHeight).coerceAtLeast(64)
        val landscapeHeight = min(screenWidth, screenHeight).coerceAtLeast(64)
        val aspect = if (useDashboardAspect) {
            val prefs = context.getSharedPreferences(Constants.PROJECTION_PREFS, Context.MODE_PRIVATE)
            val map = DashboardGeometry.dashboard(landscapeWidth, landscapeHeight,
                prefs.getInt(Constants.BV_FUEL_BAND_PERCENT, DashboardGeometry.DEFAULT_BAND),
                prefs.getInt(Constants.BV_BOTTOM_BAND_PERCENT, DashboardGeometry.DEFAULT_BAND),
                prefs.getBoolean(Constants.BV_LINK_BANDS, true)).map
            map.width.toDouble() / map.height
        } else landscapeWidth.toDouble() / landscapeHeight
        val active = DashboardGeometry.activeFrame(fixed.frameWidth, fixed.frameHeight, aspect)
        return fixed.copy(width = active.width, height = active.height,
            marginWidth = active.marginWidth, marginHeight = active.marginHeight)
    }

    fun isKnownQualityKey(key: String?): Boolean {
        return fixed16x9.any { it.key == key }
    }

    fun screenSize(context: Context): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowManager = context.getSystemService(WindowManager::class.java)
            val bounds = windowManager.currentWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
            .defaultDisplay
            .getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

}
