package com.psurvival.worker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameForegroundGuardTest {
    @Test fun allowsOnlyTheExactSelectedGamePackage() {
        assertTrue(GameForegroundGuard.isSelectedGame("com.global.ztmslg", "com.global.ztmslg"))
        assertTrue(GameForegroundGuard.isSelectedGame("com.example.clone", "com.example.clone"))
    }

    @Test fun blocksOtherForegroundApps() {
        assertFalse(GameForegroundGuard.isSelectedGame("com.android.settings", "com.global.ztmslg"))
        assertFalse(GameForegroundGuard.isSelectedGame("com.global.ztmslg", "com.example.clone"))
    }

    @Test fun blocksMissingPackageIdentity() {
        assertFalse(GameForegroundGuard.isSelectedGame("", "com.global.ztmslg"))
        assertFalse(GameForegroundGuard.isSelectedGame("com.global.ztmslg", ""))
    }
}
