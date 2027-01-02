package com.music.bitchord.playback.background

import android.os.Build
import com.music.bitchord.playback.background.PlaybackNotificationAccess.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackNotificationAccessTest {

    @Test
    fun android13FirstAskRequestsPermission() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = false,
            permissionGranted = false,
            channelMuted = false,
            askedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(Step.REQUEST_PERMISSION, step)
    }

    @Test
    fun android13DeniedOnceWithRationaleStillRequestsPermission() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = false,
            permissionGranted = false,
            channelMuted = false,
            askedBefore = true,
            shouldShowRationale = true,
        )
        assertEquals(Step.REQUEST_PERMISSION, step)
    }

    @Test
    fun android13PermanentlyDeniedOpensSettings() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = false,
            permissionGranted = false,
            channelMuted = false,
            askedBefore = true,
            shouldShowRationale = false,
        )
        assertEquals(Step.OPEN_SETTINGS, step)
    }

    @Test
    fun android13GrantedWithSystemToggleOffOpensSettings() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = false,
            permissionGranted = true,
            channelMuted = false,
            askedBefore = true,
            shouldShowRationale = false,
        )
        assertEquals(Step.OPEN_SETTINGS, step)
    }

    @Test
    fun android13GrantedWithMutedChannelOpensChannelSettings() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = true,
            permissionGranted = true,
            channelMuted = true,
            askedBefore = true,
            shouldShowRationale = false,
        )
        assertEquals(Step.OPEN_CHANNEL_SETTINGS, step)
    }

    @Test
    fun android13GrantedAndUnmutedIsEnabled() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.TIRAMISU,
            notificationsEnabled = true,
            permissionGranted = true,
            channelMuted = false,
            askedBefore = true,
            shouldShowRationale = false,
        )
        assertEquals(Step.ENABLED, step)
    }

    @Test
    fun preAndroid13DisabledOpensSettings() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.S_V2,
            notificationsEnabled = false,
            permissionGranted = true,
            channelMuted = false,
            askedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(Step.OPEN_SETTINGS, step)
    }

    @Test
    fun preAndroid13MutedChannelOpensChannelSettings() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.S_V2,
            notificationsEnabled = true,
            permissionGranted = true,
            channelMuted = true,
            askedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(Step.OPEN_CHANNEL_SETTINGS, step)
    }

    @Test
    fun preAndroid13EnabledIsEnabled() {
        val step = PlaybackNotificationAccess.nextStep(
            sdkInt = Build.VERSION_CODES.S_V2,
            notificationsEnabled = true,
            permissionGranted = true,
            channelMuted = false,
            askedBefore = false,
            shouldShowRationale = false,
        )
        assertEquals(Step.ENABLED, step)
    }
}
