package com.music.bitchord.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.ThemeMode
import com.music.bitchord.ui.screens.TurntableStyleEditor
import com.music.bitchord.ui.theme.BitChordTheme
import com.music.bitchord.ui.theme.SystemBarIcons

/**
 * The vinyl widget's settings, opened from the widget itself on the home screen.
 *
 * Exported because older launchers start it directly. There is nothing to gain by
 * doing so: it takes a widget id to hand back and reads nothing else from outside.
 */
class VinylWidgetConfigActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Said at once, not on Done: a launcher throws the widget away on any other
        // answer, and Back from a screen that saves as it goes means "that'll do".
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        enableEdgeToEdge()
        setContent { Screen() }
    }

    @Composable
    private fun Screen() {
        val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
        val font by AppSettings.appFont.collectAsStateWithLifecycle()
        val dark = when (theme) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            else -> true
        }
        val artwork = remember { MediaWidgetSnapshot.load(this).artworkUrl }
        BitChordTheme(darkTheme = dark, amoled = theme == ThemeMode.AMOLED, font = font) {
            SystemBarIcons(dark = !dark)
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                BoxWithConstraints(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                    val height = maxHeight
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.turntable_widget),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = ::finish) { Text(stringResource(R.string.done)) }
                        }
                        TurntableStyleEditor(
                            artwork,
                            Modifier.fillMaxWidth().weight(1f),
                            availableHeight = height,
                            bottomContentPadding = 16.dp,
                        )
                    }
                }
            }
        }
    }
}
