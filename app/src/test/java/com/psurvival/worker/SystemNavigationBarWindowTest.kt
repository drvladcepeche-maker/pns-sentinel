package com.psurvival.worker

import android.view.accessibility.AccessibilityWindowInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemNavigationBarWindowTest {
    private fun allowed(
        type: Int = AccessibilityWindowInfo.TYPE_SYSTEM,
        packageName: String = "com.android.systemui",
        title: String = "NavigationBar0",
        left: Int = 0,
        top: Int = 1556,
        right: Int = 720,
        bottom: Int = 1650,
        displayWidth: Int = 720,
        displayHeight: Int = 1650
    ) = SystemNavigationBarWindow.isAllowed(
        type, packageName, title, left, top, right, bottom, displayWidth, displayHeight
    )

    @Test fun acceptsOnlyExactBottomNavigationBarGeometry() {
        assertTrue(allowed())
    }

    @Test fun acceptsRootlessSystemNavigationBarWhenAndroidOmitsWindowRoot() {\n        assertTrue(allowed(packageName = ""))\n    }\n\n    @Test fun rejectsStatusBarAtTop() {
        assertFalse(allowed(title = "StatusBar", top = 0, bottom = 49))
    }

    @Test fun rejectsNotificationShadeAndUnknownSystemWindows() {
        assertFalse(allowed(title = "NotificationShade", top = 0, bottom = 900))
        assertFalse(allowed(title = "NotificationModalWindowManager", top = 200, bottom = 900))
        assertFalse(allowed(title = "UnknownSystemWindow"))
    }

    @Test fun rejectsOtherPackagesAndNonSystemWindowTypes() {
        assertFalse(allowed(packageName = "com.example.overlay"))
        assertFalse(allowed(type = AccessibilityWindowInfo.TYPE_APPLICATION))
        assertFalse(allowed(type = AccessibilityWindowInfo.TYPE_INPUT_METHOD))
    }

    @Test fun rejectsPartialWidthOrNonBottomAnchoredWindows() {
        assertFalse(allowed(left = 10))
        assertFalse(allowed(right = 719))
        assertFalse(allowed(bottom = 1649))
        assertFalse(allowed(top = 1500, bottom = 1649))
    }

    @Test fun rejectsOversizedOrInvalidGeometry() {
        assertFalse(allowed(top = 1400))
        assertFalse(allowed(top = 1650))
        assertFalse(allowed(displayWidth = 0))
        assertFalse(allowed(displayHeight = 0))
    }

    @Test fun rejectsDifferentNavigationBarTitles() {
        assertFalse(allowed(title = "NavigationBar"))
        assertFalse(allowed(title = "NavigationBar1"))
    }
}
