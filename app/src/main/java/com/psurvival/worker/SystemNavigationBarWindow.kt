package com.psurvival.worker

import android.view.accessibility.AccessibilityWindowInfo

/**
 * Narrow exception for the Redmi/Android system navigation bar.
 *
 * Do not generalize this to com.android.systemui: notification shade,
 * heads-up notifications, control center and other system overlays must
 * continue to fail closed. Unknown titles or geometries are rejected.
 */
internal object SystemNavigationBarWindow {
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    private const val NAVIGATION_BAR_TITLE = "NavigationBar0"
    private const val MAX_DISPLAY_HEIGHT_FRACTION = 0.10

    fun isAllowed(
        windowType: Int,
        packageName: String,
        title: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        displayWidth: Int,
        displayHeight: Int
    ): Boolean {
        if (windowType != AccessibilityWindowInfo.TYPE_SYSTEM) return false
        // Some Android builds expose a null accessibility root for system-owned bars.
        // In that case the exact system-window type + title + strict edge geometry
        // is the available identity; do not accept any non-empty foreign package.
        if (packageName.isNotEmpty() && packageName != SYSTEM_UI_PACKAGE) return false
        if (title != NAVIGATION_BAR_TITLE) return false
        if (displayWidth <= 0 || displayHeight <= 0) return false
        if (left != 0 || right != displayWidth || bottom != displayHeight) return false
        val height = bottom - top
        if (height <= 0) return false
        val maxHeight = (displayHeight * MAX_DISPLAY_HEIGHT_FRACTION).toInt().coerceAtLeast(1)
        return height <= maxHeight
    }
}
