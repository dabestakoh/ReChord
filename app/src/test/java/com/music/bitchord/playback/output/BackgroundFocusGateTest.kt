package com.music.bitchord.playback.output

import android.app.ActivityManager.RunningAppProcessInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundFocusGateTest {
    private fun check(expected: Boolean, sdk: Int, importance: Int, restricted: Boolean) =
        assertEquals(
            "sdk $sdk, importance $importance, restricted $restricted",
            expected,
            BackgroundFocusGate.mayMoveFocus(sdk, importance, restricted),
        )

    @Test
    fun onScreenItAlwaysMay() {
        for (restricted in listOf(false, true)) {
            check(true, 35, RunningAppProcessInfo.IMPORTANCE_FOREGROUND, restricted)
        }
    }

    @Test
    fun offScreenOnlyTheForegroundServiceMakesItPossible() {
        for (sdk in listOf(35, 36, 37)) {
            check(true, sdk, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, restricted = false)
            check(false, sdk, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, restricted = true)
            check(false, sdk, RunningAppProcessInfo.IMPORTANCE_VISIBLE, restricted = false)
            check(false, sdk, RunningAppProcessInfo.IMPORTANCE_SERVICE, restricted = false)
            check(false, sdk, RunningAppProcessInfo.IMPORTANCE_CACHED, restricted = true)
        }
    }

    @Test
    fun olderAndroidDoesNotRefuse() = check(true, 34, RunningAppProcessInfo.IMPORTANCE_CACHED, restricted = true)

    @Test
    fun freshCheckBypassesTheShortCacheWindow() {
        assertFalse(BackgroundFocusGate.shouldRefresh(readAtMs = 1_000L, nowMs = 1_100L, fresh = false))
        assertTrue(BackgroundFocusGate.shouldRefresh(readAtMs = 1_000L, nowMs = 1_100L, fresh = true))
        assertTrue(BackgroundFocusGate.shouldRefresh(readAtMs = 1_000L, nowMs = 1_250L, fresh = false))
        assertTrue(BackgroundFocusGate.shouldRefresh(readAtMs = Long.MIN_VALUE, nowMs = 0L, fresh = false))
        assertTrue(BackgroundFocusGate.shouldRefresh(readAtMs = 1_000L, nowMs = 900L, fresh = false))
    }
}
