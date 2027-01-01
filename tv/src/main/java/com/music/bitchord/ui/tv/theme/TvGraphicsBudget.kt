package com.music.bitchord.ui.tv.theme

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * Pure capability flags governing Tier B/C visual effects on Android TV hardware.
 *
 * Cards, list rows, pills, and menus never run live blur regardless of this budget;
 * progressive blur, AGSL liquid refraction, and colored card shadows remain off on TV.
 */
@Immutable
data class TvGraphicsBudget(
    val apiLevel: Int,
    val isLowRamDevice: Boolean,
    val reduceDynamicBlur: Boolean,
    val reduceAnimation: Boolean,
) {
    /** Single-layer live blur is restricted to top-bar capsule and dialog backdrop. */
    val allowSingleLayerBlur: Boolean
        get() = apiLevel >= 31 && !isLowRamDevice && !reduceDynamicBlur

    /** Continuous ambient backdrop drift pauses on low-RAM TVs or when reduced motion is on. */
    val allowAmbientDrift: Boolean
        get() = !isLowRamDevice && !reduceAnimation

    /** Unfocused lyrics RenderEffect blur requires API 31+, adequate RAM, and blur enabled. */
    val allowLyricsBlur: Boolean
        get() = apiLevel >= 31 && !isLowRamDevice && !reduceDynamicBlur
}

fun computeTvGraphicsBudget(
    apiLevel: Int,
    isLowRamDevice: Boolean,
    reduceDynamicBlur: Boolean,
    reduceAnimation: Boolean,
): TvGraphicsBudget = TvGraphicsBudget(
    apiLevel = apiLevel,
    isLowRamDevice = isLowRamDevice,
    reduceDynamicBlur = reduceDynamicBlur,
    reduceAnimation = reduceAnimation,
)

@Composable
fun rememberTvGraphicsBudget(
    reduceDynamicBlur: Boolean,
    reduceAnimation: Boolean,
): TvGraphicsBudget {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val isLowRam = remember(context, inspection) {
        if (inspection) {
            false
        } else {
            runCatching {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                    ?.isLowRamDevice == true
            }.getOrDefault(false)
        }
    }
    return remember(isLowRam, reduceDynamicBlur, reduceAnimation) {
        computeTvGraphicsBudget(
            apiLevel = Build.VERSION.SDK_INT,
            isLowRamDevice = isLowRam,
            reduceDynamicBlur = reduceDynamicBlur,
            reduceAnimation = reduceAnimation,
        )
    }
}

val LocalTvGraphicsBudget = staticCompositionLocalOf {
    TvGraphicsBudget(
        apiLevel = 31,
        isLowRamDevice = false,
        reduceDynamicBlur = false,
        reduceAnimation = false,
    )
}
