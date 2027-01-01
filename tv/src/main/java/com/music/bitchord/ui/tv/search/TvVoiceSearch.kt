package com.music.bitchord.ui.tv.search

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Outcome of a single TV voice search attempt.
 * Matches `data-model.md` (`VoiceSearchOutcome.query`, `VoiceSearchOutcome.message`).
 */
@Immutable
sealed interface VoiceSearchOutcome {
    data class Recognized(val query: String) : VoiceSearchOutcome
    data object Cancelled : VoiceSearchOutcome
    data object Unavailable : VoiceSearchOutcome
    data class Error(val message: String) : VoiceSearchOutcome
}

internal fun buildVoiceSearchIntent(prompt: String = "Search music"): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

internal fun isVoiceSearchAvailable(context: Context): Boolean = runCatching {
    context.packageManager.resolveActivity(buildVoiceSearchIntent(), 0) != null
}.getOrDefault(false)

/** Pure list overload so JVM unit tests run without Android Intent mocking. */
internal fun parseVoiceSearchResult(
    resultCode: Int,
    matches: List<String>?,
): VoiceSearchOutcome = when (resultCode) {
    Activity.RESULT_OK -> {
        val top = matches?.firstOrNull()?.trim().orEmpty()
        if (top.isEmpty()) {
            VoiceSearchOutcome.Error("Didn't catch that. Try again or type to search.")
        } else {
            VoiceSearchOutcome.Recognized(top)
        }
    }
    Activity.RESULT_CANCELED -> VoiceSearchOutcome.Cancelled
    else -> VoiceSearchOutcome.Error("Voice search couldn't finish. Try again or type to search.")
}

internal fun parseVoiceSearchResult(
    resultCode: Int,
    data: Intent?,
): VoiceSearchOutcome = parseVoiceSearchResult(
    resultCode = resultCode,
    matches = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS),
)

/** Crisp rounded microphone vector (avoids adding material-icons-extended to :tv). */
internal val TvMicIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TvMic",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 14f)
            curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
            verticalLineTo(5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
            reflectiveCurveTo(9f, 3.34f, 9f, 5f)
            verticalLineTo(11f)
            curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
            close()
            moveTo(17.91f, 11f)
            curveTo(17.42f, 11f, 17f, 11.41f, 17f, 11.9f)
            curveTo(16.69f, 14.23f, 14.57f, 16f, 12f, 16f)
            reflectiveCurveTo(7.31f, 14.23f, 7f, 11.9f)
            curveTo(7f, 11.41f, 6.58f, 11f, 6.09f, 11f)
            curveTo(5.54f, 11f, 5.1f, 11.49f, 5.16f, 12.04f)
            curveTo(5.58f, 15.17f, 7.99f, 17.64f, 11f, 17.95f)
            verticalLineTo(20f)
            curveTo(11f, 20.55f, 11.45f, 21f, 12f, 21f)
            reflectiveCurveTo(13f, 20.55f, 13f, 20f)
            verticalLineTo(17.95f)
            curveTo(16.01f, 17.64f, 18.42f, 15.17f, 18.84f, 12.04f)
            curveTo(18.9f, 11.49f, 18.46f, 11f, 17.91f, 11f)
            close()
        }
    }.build()
}
