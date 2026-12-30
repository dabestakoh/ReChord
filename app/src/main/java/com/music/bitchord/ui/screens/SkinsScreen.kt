package com.music.bitchord.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.skin.SkinColors
import com.music.bitchord.data.skin.SkinException
import com.music.bitchord.data.skin.SkinInfo
import com.music.bitchord.data.skin.SkinProblem
import com.music.bitchord.data.skin.SkinStore
import com.music.bitchord.ui.components.dialogs.ConfirmationAlert
import com.music.bitchord.ui.components.dialogs.InfoAlert
import com.music.bitchord.ui.components.dialogs.TextValueAlert
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.screens.settings.SettingsPageTitle
import com.music.bitchord.ui.screens.settings.SettingsGroup
import com.music.bitchord.ui.screens.settings.RowDivider
import com.music.bitchord.ui.screens.settings.ROW_INSET
import com.music.bitchord.ui.screens.settings.ICON_SIZE
import com.music.bitchord.ui.screens.settings.ICON_GAP
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

/** Which of the Skins page's alerts is up. Held at the activity, where [SkinAlertsHost] draws them. */
@Stable
class SkinAlerts {
    /** What is typed in the link field, or null when it isn't up. */
    var link by mutableStateOf<String?>(null)

    /** Why the link just tried didn't work. */
    var linkProblem by mutableStateOf<String?>(null)

    /** Why a file, or a skin being put on, didn't work. */
    var problem by mutableStateOf<String?>(null)
    var removing by mutableStateOf<SkinInfo?>(null)

    /** A skin is being fetched or unpacked. */
    var busy by mutableStateOf(false)
}

/** Every skin there is, the one in use ticked, and the two ways to add another. */
@Composable
fun SkinsScreen(
    alerts: SkinAlerts,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val skins by SkinStore.skins.collectAsStateWithLifecycle()
    val active by SkinStore.active.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { SkinStore.refresh() }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        if (source == null) return@rememberLauncherForActivityResult
        scope.launch {
            alerts.busy = true
            try {
                SkinStore.installFromFile(source).onFailure { alerts.problem = context.skinProblem(it) }
            } finally {
                alerts.busy = false
            }
        }
    }
    val choose: (String?) -> Unit = { id ->
        scope.launch { SkinStore.apply(id).onFailure { alerts.problem = context.skinProblem(it) } }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle(stringResource(R.string.skins))
        SettingsGroup(header = stringResource(R.string.skins_included), footer = stringResource(R.string.skins_footer)) {
            SkinRow(
                name = stringResource(R.string.skin_default),
                detail = stringResource(R.string.skin_default_detail),
                swatches = STOCK_SWATCHES,
                selected = active == null,
                onClick = { choose(null) },
            )
            skins.filter { it.bundled }.forEach { skin ->
                RowDivider(startInset = SKIN_TEXT_INSET)
                SkinRow(
                    name = skin.name,
                    detail = null,
                    swatches = skin.swatches(),
                    selected = active?.id == skin.id,
                    onClick = { choose(skin.id) },
                )
            }
        }
        SettingsGroup(header = stringResource(R.string.skins_added)) {
            skins.filterNot { it.bundled }.forEach { skin ->
                SkinRow(
                    name = skin.name,
                    detail = skin.author.takeIf(String::isNotEmpty)?.let { stringResource(R.string.skin_by, it) },
                    swatches = skin.swatches(),
                    selected = active?.id == skin.id,
                    onClick = { choose(skin.id) },
                    onRemove = { alerts.removing = skin },
                )
                RowDivider(startInset = SKIN_TEXT_INSET)
            }
            AddSkinRow(
                icon = SfIcons.Add,
                title = stringResource(R.string.skin_add_link),
                detail = stringResource(R.string.skin_add_link_detail),
                enabled = !alerts.busy,
                onClick = {
                    alerts.linkProblem = null
                    alerts.link = ""
                },
            )
            RowDivider()
            AddSkinRow(
                icon = SfIcons.Folder,
                title = stringResource(if (alerts.busy) R.string.skin_adding else R.string.skin_add_file),
                detail = stringResource(R.string.skin_add_file_detail),
                enabled = !alerts.busy,
                // Every type: Android has none for a skin, and would grey the file out.
                onClick = {
                    try {
                        filePicker.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        // Some car units and music players ship without one.
                        alerts.problem = context.getString(R.string.skin_error_no_picker)
                    }
                },
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** Draws whichever of [alerts] is up, over the whole app, for the reason `DriveBackupAlertsHost` gives. */
@Composable
fun SkinAlertsHost(alerts: SkinAlerts, hazeState: HazeState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    alerts.link?.let { link ->
        TextValueAlert(
            hazeState = hazeState,
            title = stringResource(R.string.skin_add_link),
            message = alerts.linkProblem ?: stringResource(R.string.skin_add_link_detail),
            placeholder = "https://",
            value = link,
            onValueChange = { alerts.link = it },
            saveLabel = stringResource(if (alerts.busy) R.string.skin_adding else R.string.skin_add),
            saveEnabled = link.isNotBlank() && !alerts.busy,
            onSave = {
                scope.launch {
                    alerts.busy = true
                    try {
                        SkinStore.installFromLink(link).fold(
                            onSuccess = { alerts.link = null },
                            onFailure = {
                                // The field may have been closed while this was still downloading.
                                val problem = context.skinProblem(it)
                                if (alerts.link == null) alerts.problem = problem else alerts.linkProblem = problem
                            },
                        )
                    } finally {
                        alerts.busy = false
                    }
                }
            },
            onDismiss = { alerts.link = null },
        )
    }

    alerts.removing?.let { skin ->
        ConfirmationAlert(
            hazeState = hazeState,
            title = stringResource(R.string.skin_remove_title, skin.name),
            description = stringResource(R.string.skin_remove_body),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = {
                alerts.removing = null
                scope.launch { SkinStore.remove(skin.id).onFailure { alerts.problem = context.skinProblem(it) } }
            },
            onDismiss = { alerts.removing = null },
        )
    }

    alerts.problem?.let { problem ->
        InfoAlert(
            hazeState = hazeState,
            title = stringResource(R.string.skin_error_title),
            description = problem,
            onDismiss = { alerts.problem = null },
        )
    }
}

private fun Context.skinProblem(error: Throwable): String {
    val detail = (error as? SkinException)?.detail.orEmpty()
    return when ((error as? SkinException)?.problem) {
        SkinProblem.TOO_NEW -> getString(R.string.skin_error_too_new)
        SkinProblem.TOO_LARGE -> getString(R.string.skin_error_too_large)
        SkinProblem.BAD_ID, SkinProblem.ID_TAKEN -> getString(R.string.skin_error_id)
        SkinProblem.NO_COLORS -> getString(R.string.skin_error_color, "dark, light")
        SkinProblem.BAD_COLOR, SkinProblem.WRONG_MODE -> getString(R.string.skin_error_color, detail)
        SkinProblem.UNREADABLE -> getString(R.string.skin_error_unreadable, detail)
        SkinProblem.MISSING_FILE -> getString(R.string.skin_error_missing_file, detail)
        SkinProblem.BAD_IMAGE -> getString(R.string.skin_error_image)
        SkinProblem.BAD_FONT -> getString(R.string.skin_error_font)
        SkinProblem.DOWNLOAD -> getString(R.string.skin_error_download)
        SkinProblem.NOT_A_SKIN -> getString(R.string.skin_error_invalid)
        SkinProblem.STORAGE, null -> getString(R.string.skin_error_storage)
    }
}

/** Background, surface and accent, dark first, as the preview shows them. */
private fun SkinInfo.swatches(): List<List<Color>> = listOfNotNull(dark, light).map(SkinColors::swatches)

private fun SkinColors.swatches() = listOf(Color(background), Color(surface), Color(primary))

private val STOCK_SWATCHES = listOf(
    listOf(Color.Black, Color(0xFF1C1C1E), Color.White),
    listOf(Color.White, Color(0xFFE5E5EA), Color.Black),
)

private val SWATCH_SIZE = 40.dp
private val SKIN_TEXT_INSET = ROW_INSET + SWATCH_SIZE + ICON_GAP

@Composable
private fun SkinRow(
    name: String,
    detail: String?,
    swatches: List<List<Color>>,
    selected: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(start = ROW_INSET, end = if (onRemove == null) ROW_INSET else 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkinSwatch(swatches)
        Spacer(Modifier.width(ICON_GAP))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(12.dp))
            Icon(
                SfIcons.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(
                    SfIcons.Trash,
                    contentDescription = "${stringResource(R.string.remove)}: $name",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** A disc of the skin's own colours: one half for each mode it has, with its accent in the middle. */
@Composable
private fun SkinSwatch(modes: List<List<Color>>) {
    Box(
        Modifier
            .size(SWATCH_SIZE)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxHeight().fillMaxWidth()) {
            modes.forEach { (background, surface, accent) ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(background),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(9.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.fillMaxWidth().weight(0.8f).background(surface))
                }
            }
        }
    }
}

@Composable
private fun AddSkinRow(icon: ImageVector, title: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = ROW_INSET, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(ICON_SIZE),
        )
        Spacer(Modifier.width(ICON_GAP))
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
