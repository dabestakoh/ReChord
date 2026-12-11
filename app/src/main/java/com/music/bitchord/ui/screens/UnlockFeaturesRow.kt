package com.music.bitchord.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.FeatureLock
import com.music.bitchord.data.settings.UnlockResult
import com.music.bitchord.ui.icons.SfIcons
import kotlinx.coroutines.launch

/**
 * The one place a friend's unlock code is entered. Once unlocked it only says so;
 * there is nothing to enter again.
 */
@Composable
internal fun UnlockFeaturesRow() {
    val unlocked by FeatureLock.unlocked.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }
    SettingsRow(
        icon = SfIcons.Lock,
        title = stringResource(R.string.unlock_extras),
        subtitle = stringResource(if (unlocked) R.string.unlock_extras_on else R.string.unlock_extras_off),
        onClick = if (unlocked) null else ({ showDialog = true }),
        trailing = if (unlocked) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            null
        },
    )
    if (showDialog && !unlocked) {
        UnlockCodeDialog(onDismiss = { showDialog = false })
    }
}

@Composable
private fun UnlockCodeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<UnlockResult?>(null) }
    val submit = {
        if (!checking && input.isNotBlank()) {
            checking = true
            failure = null
            scope.launch {
                val result = FeatureLock.tryUnlock(input)
                checking = false
                if (result == UnlockResult.Unlocked) onDismiss() else failure = result
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        title = { Text(stringResource(R.string.unlock_extras)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                UnlockedFeatureList()
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        failure = null
                    },
                    label = { Text(stringResource(R.string.unlock_code)) },
                    singleLine = true,
                    enabled = !checking,
                    isError = failure == UnlockResult.WrongCode || failure == UnlockResult.AlreadyUsed,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = when {
                            checking -> stringResource(R.string.unlock_checking)
                            failure == UnlockResult.WrongCode -> stringResource(R.string.unlock_wrong_code)
                            failure == UnlockResult.AlreadyUsed -> stringResource(R.string.unlock_already_used)
                            failure == UnlockResult.NoConnection -> stringResource(R.string.unlock_no_connection)
                            failure == UnlockResult.TooManyTries -> stringResource(R.string.unlock_too_many_tries)
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(top = 12.dp),
                    )
                    TextButton(
                        enabled = !checking,
                        onClick = {
                            clipboardText(context)?.let {
                                input = it
                                failure = null
                            }
                        },
                    ) {
                        Text(stringResource(R.string.unlock_paste))
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Text(
                    text = stringResource(R.string.unlock_support_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    enabled = !checking,
                    onClick = { runCatching { uriHandler.openUri(BUY_ME_A_COFFEE_URL) } },
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Text(
                        text = stringResource(R.string.unlock_support_action),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !checking && input.isNotBlank(), onClick = { submit() }) {
                Text(stringResource(R.string.unlock_action))
            }
        },
        dismissButton = {
            TextButton(enabled = !checking, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/** What a code opens, so nobody types one in without knowing what it is for. */
@Composable
private fun UnlockedFeatureList() {
    val features = listOf(
        R.string.unlock_feature_vinyl,
        R.string.unlock_feature_poster,
        R.string.unlock_feature_lyrics,
        R.string.unlock_feature_vinyl_motion,
        R.string.unlock_feature_colors,
    )
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.unlock_features_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        features.forEach { feature ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp).size(16.dp),
                )
                Text(text = stringResource(feature), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun clipboardText(context: Context): String? {
    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip
    return clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}

private const val BUY_ME_A_COFFEE_URL = "https://buymeacoffee.com/dabestakoh"

/** Sits where a locked setting's chevron would be. */
@Composable
internal fun LockGlyph() {
    Icon(
        imageVector = SfIcons.Lock,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
    )
}
