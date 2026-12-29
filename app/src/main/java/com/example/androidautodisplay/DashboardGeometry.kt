package com.example.androidautodisplay

import kotlin.math.roundToInt

/** Pixel geometry shared by UI, AA negotiation and tests; no Android dependencies. */
internal object DashboardGeometry {
    data class Box(val left: Int, val top: Int, val width: Int, val height: Int) {
        val right: Int get() = left + width
        val bottom: Int get() = top + height
    }

    data class Dashboard(val rail: Box, val map: Box, val panel: Box, val telemetry: Box, val footer: Box, val logo: Box)

    fun dashboard(width: Int, height: Int, fuelPercent: Int = 14, bottomPercent: Int = 17): Dashboard {
        require(width >= 64 && height >= 64)
        val gap = (minOf(width, height) * 0.012).roundToInt().coerceAtLeast(2)
        val footerTop = (height * (100 - bottomPercent.coerceIn(14, 25)) / 100.0).roundToInt()
        val railRight = (width * 0.095).roundToInt()
        val telemetryLeft = (width * (100 - fuelPercent.coerceIn(11, 22)) / 100.0).roundToInt()
        val bodyHeight = footerTop - gap * 2
        return Dashboard(
            rail = Box(gap, gap, railRight - gap * 2, bodyHeight),
            // AA owns its own navigation rail, map, messages and media. It occupies
            // the entire body on Home; the native rail and menu are alternate views.
            map = Box(gap, gap, telemetryLeft - gap * 2, bodyHeight),
            panel = Box(railRight, gap, telemetryLeft - railRight - gap, bodyHeight),
            telemetry = Box(telemetryLeft, gap, width - telemetryLeft - gap, bodyHeight),
            footer = Box(gap, footerTop, telemetryLeft - gap * 2, height - footerTop - gap),
            logo = Box(telemetryLeft, footerTop, width - telemetryLeft - gap, height - footerTop - gap)
        )
    }

    data class ActiveFrame(val width: Int, val height: Int, val marginWidth: Int, val marginHeight: Int)

    /** Fit an active AA rectangle into one supported encoded frame using symmetric margins. */
    fun activeFrame(frameWidth: Int, frameHeight: Int, aspect: Double): ActiveFrame {
        require(frameWidth >= 2 && frameHeight >= 2 && aspect.isFinite() && aspect > 0)
        fun even(value: Double, limit: Int): Int = (value.roundToInt() / 2 * 2).coerceIn(2, limit)
        val w: Int
        val h: Int
        if (aspect >= frameWidth.toDouble() / frameHeight) {
            w = frameWidth
            h = even(frameWidth / aspect, frameHeight)
        } else {
            w = even(frameHeight * aspect, frameWidth)
            h = frameHeight
        }
        return ActiveFrame(w, h, frameWidth - w, frameHeight - h)
    }

    data class VideoFit(val viewportWidth: Int, val viewportHeight: Int, val surfaceWidth: Int,
                        val surfaceHeight: Int, val surfaceLeft: Int, val surfaceTop: Int)

    /** Keep the entire active image visible. Only crop the protocol's declared padding. */
    fun fitVideo(containerWidth: Int, containerHeight: Int, activeWidth: Int, activeHeight: Int,
                 frameWidth: Int, frameHeight: Int, marginWidth: Int, marginHeight: Int): VideoFit {
        require(minOf(containerWidth, containerHeight, activeWidth, activeHeight, frameWidth, frameHeight) > 0)
        require(activeWidth + marginWidth == frameWidth && activeHeight + marginHeight == frameHeight)
        val scale = minOf(containerWidth.toDouble() / activeWidth, containerHeight.toDouble() / activeHeight)
        val viewportWidth = (activeWidth * scale).roundToInt().coerceIn(1, containerWidth)
        val viewportHeight = (activeHeight * scale).roundToInt().coerceIn(1, containerHeight)
        val surfaceWidth = (viewportWidth.toDouble() * frameWidth / activeWidth).roundToInt().coerceAtLeast(1)
        val surfaceHeight = (viewportHeight.toDouble() * frameHeight / activeHeight).roundToInt().coerceAtLeast(1)
        return VideoFit(viewportWidth, viewportHeight, surfaceWidth, surfaceHeight,
            -(surfaceWidth.toDouble() * marginWidth / (2.0 * frameWidth)).roundToInt(),
            -(surfaceHeight.toDouble() * marginHeight / (2.0 * frameHeight)).roundToInt())
    }

    fun touchAxis(local: Float, surface: Int, frame: Int, margin: Int, active: Int): Int {
        require(surface > 0 && frame > 0 && active > 0)
        return ((local.toDouble() / surface) * frame - margin / 2.0).toInt().coerceIn(0, active - 1)
    }
}
