package com.music.bitchord.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.DiagnosticAttachment
import com.music.bitchord.data.DiagnosticAttachmentStageResult
import com.music.bitchord.data.DiagnosticCategory
import com.music.bitchord.data.DiagnosticLogSharer
import com.music.bitchord.data.DiagnosticOutputOption
import com.music.bitchord.data.DiagnosticSubmitResult
import com.music.bitchord.data.DiagnosticSubmitUiState
import com.music.bitchord.data.DiagnosticUserReport
import com.music.bitchord.ui.icons.SfIcons
import com.music.bitchord.ui.theme.AccentRed
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SendDiagnosticReportDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    val initialOutput = remember(context) { DiagnosticLogSharer.detectActiveOutput(context) }
    var categoryName by rememberSaveable { mutableStateOf(DiagnosticCategory.PLAYBACK_AUDIO.name) }
    var outputName by rememberSaveable { mutableStateOf(initialOutput.first.name) }
    var otherOutput by rememberSaveable { mutableStateOf(initialOutput.second) }
    var description by rememberSaveable { mutableStateOf("") }
    var phoneModel by rememberSaveable { mutableStateOf(DiagnosticLogSharer.defaultPhoneModel()) }
    var androidVersion by rememberSaveable { mutableStateOf(DiagnosticLogSharer.defaultAndroidVersion()) }
    var reporter by rememberSaveable { mutableStateOf("") }

    val submitState by DiagnosticLogSharer.submitUiState.collectAsStateWithLifecycle()
    val sending = submitState is DiagnosticSubmitUiState.Sending
    var sharingFallback by remember { mutableStateOf(false) }
    var sharedAttachmentsExternally by rememberSaveable { mutableStateOf(false) }
    var stagingAttachment by remember { mutableStateOf(false) }
    var attachmentNoticeRes by remember { mutableStateOf<Int?>(null) }
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var attachments by rememberSaveable(stateSaver = DiagnosticAttachmentsSaver) {
        mutableStateOf(emptyList<DiagnosticAttachment>())
    }

    val handlePickedUri: (Uri?) -> Unit = { uri ->
        if (uri != null && !sending && !stagingAttachment) {
            stagingAttachment = true
            attachmentNoticeRes = null
            scope.launch {
                val res = DiagnosticLogSharer.stageAttachment(context, uri, attachments)
                stagingAttachment = false
                when (res) {
                    is DiagnosticAttachmentStageResult.Added -> {
                        attachments = attachments + res.attachment
                    }
                    DiagnosticAttachmentStageResult.TooMany -> {
                        attachmentNoticeRes = R.string.diagnostic_attachment_limit_reached
                    }
                    DiagnosticAttachmentStageResult.TooLarge -> {
                        attachmentNoticeRes = R.string.diagnostic_attachment_too_large
                    }
                    DiagnosticAttachmentStageResult.Unsupported -> {
                        attachmentNoticeRes = R.string.diagnostic_attachment_unsupported
                    }
                    DiagnosticAttachmentStageResult.Corrupted -> {
                        attachmentNoticeRes = R.string.diagnostic_attachment_corrupted
                    }
                }
            }
        }
    }

    val visualMediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
        onResult = handlePickedUri,
    )
    val openDocumentFallback = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        onResult = handlePickedUri,
    )
    val launchAttachmentPicker = {
        runCatching {
            visualMediaPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
            )
        }.onFailure {
            runCatching {
                openDocumentFallback.launch(arrayOf("image/*", "video/mp4", "video/webm"))
            }.onFailure {
                attachmentNoticeRes = R.string.diagnostic_attachment_unsupported
            }
        }
    }

    val selectedCategory = remember(categoryName) {
        DiagnosticCategory.entries.firstOrNull { it.name == categoryName } ?: DiagnosticCategory.OTHER
    }
    val selectedOutput = remember(outputName) {
        DiagnosticOutputOption.entries.firstOrNull { it.name == outputName } ?: DiagnosticOutputOption.PHONE_SPEAKER
    }

    val currentReport = remember(
        phoneModel,
        androidVersion,
        selectedOutput,
        otherOutput,
        selectedCategory,
        description,
        reporter,
    ) {
        DiagnosticUserReport(
            phoneModel = phoneModel,
            androidVersion = androidVersion,
            outputUsed = selectedOutput,
            otherOutput = otherOutput,
            category = selectedCategory,
            description = description,
            reporter = reporter,
        )
    }

    val readyToSend = DiagnosticLogSharer.isReadyToSend(currentReport)
    val shareTitle = stringResource(R.string.share_diagnostic_log)
    val shareError = stringResource(R.string.diagnostic_share_error)
    val idCopiedToast = stringResource(R.string.diagnostic_id_copied)

    val closeDialog = {
        if (!sending && !sharingFallback && !stagingAttachment) {
            if (!sharedAttachmentsExternally) {
                DiagnosticLogSharer.deleteStagedAttachments(attachments)
            }
            attachments = emptyList()
            DiagnosticLogSharer.resetSubmitState()
            onDismiss()
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = scheme.outline,
        focusedLabelColor = scheme.onSurface,
        unfocusedLabelColor = scheme.onSurfaceVariant,
        focusedTextColor = scheme.onSurface,
        unfocusedTextColor = scheme.onSurface,
        focusedPlaceholderColor = scheme.onSurfaceVariant.copy(alpha = 0.7f),
        unfocusedPlaceholderColor = scheme.onSurfaceVariant.copy(alpha = 0.7f),
        cursorColor = scheme.primary,
    )

    Dialog(
        onDismissRequest = closeDialog,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val compactHeight = maxHeight < 360.dp
            Surface(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .heightIn(max = minOf(maxHeight, 680.dp)),
                shape = RoundedCornerShape(24.dp),
                color = scheme.surface,
                tonalElevation = 0.dp,
                border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.2f)),
            ) {
                val sentState = submitState as? DiagnosticSubmitUiState.Sent
                if (sentState != null) {
                    DiagnosticSentContent(
                        referenceId = sentState.referenceId,
                        onCopy = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("rechord_reference_id", sentState.referenceId),
                            )
                            Toast.makeText(context, idCopiedToast, Toast.LENGTH_SHORT).show()
                        },
                        onDone = closeDialog,
                    )
                } else {
                    val formScrollState = rememberScrollState()
                    val errorKind = (submitState as? DiagnosticSubmitUiState.Failed)?.kind

                    LaunchedEffect(errorKind) {
                        if (errorKind != null && compactHeight) {
                            withFrameNanos {}
                            formScrollState.animateScrollTo(formScrollState.maxValue)
                        }
                    }

                    val headerContent: @Composable () -> Unit = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.diagnostic_dialog_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = closeDialog,
                                enabled = !sending && !sharingFallback && !stagingAttachment,
                            ) {
                                Icon(
                                    imageVector = SfIcons.Close,
                                    contentDescription = stringResource(R.string.close),
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        HorizontalDivider(color = scheme.outline.copy(alpha = 0.16f))
                    }

                    val bodyFields: @Composable () -> Unit = {
                        // 1. Issue category chips
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.diagnostic_category_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface,
                                fontWeight = FontWeight.Medium,
                            )
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                DiagnosticCategory.entries.forEach { category ->
                                    DiagnosticPillChip(
                                        label = stringResource(category.labelRes()),
                                        selected = selectedCategory == category,
                                        enabled = !sending,
                                        onClick = { categoryName = category.name },
                                    )
                                }
                            }
                        }

                        // 2. Output used chips (+ inline Specify field when Others is selected)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.diagnostic_output_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface,
                                fontWeight = FontWeight.Medium,
                            )
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                DiagnosticOutputOption.entries.forEach { option ->
                                    DiagnosticPillChip(
                                        label = stringResource(option.labelRes()),
                                        selected = selectedOutput == option,
                                        enabled = !sending,
                                        onClick = { outputName = option.name },
                                    )
                                }
                            }
                            if (selectedOutput == DiagnosticOutputOption.OTHER) {
                                OutlinedTextField(
                                    value = otherOutput,
                                    onValueChange = {
                                        otherOutput = it.take(DiagnosticLogSharer.MAX_OTHER_OUTPUT_CHARS)
                                    },
                                    enabled = !sending,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = {
                                        Text(
                                            text = stringResource(R.string.diagnostic_output_other_placeholder),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    supportingText = if (otherOutput.trim().isEmpty()) {
                                        { Text(stringResource(R.string.diagnostic_description_required)) }
                                    } else {
                                        null
                                    },
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }
                        }

                        // 3. Description of issue (required)
                        OutlinedTextField(
                            value = description,
                            onValueChange = {
                                description = it.take(DiagnosticLogSharer.MAX_DESCRIPTION_CHARS)
                                DiagnosticLogSharer.clearSubmitError()
                            },
                            enabled = !sending,
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.diagnostic_description_label)) },
                            placeholder = { Text(stringResource(R.string.diagnostic_description_placeholder)) },
                            supportingText = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = if (description.trim().isEmpty()) {
                                            stringResource(R.string.diagnostic_description_required)
                                        } else {
                                            ""
                                        },
                                        color = scheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "${description.length}/${DiagnosticLogSharer.MAX_DESCRIPTION_CHARS}",
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            },
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                        )

                        // 4. Phone model + Android version (auto-filled, editable)
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            if (maxWidth >= 400.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = phoneModel,
                                        onValueChange = {
                                            phoneModel = it.take(DiagnosticLogSharer.MAX_PHONE_MODEL_CHARS)
                                        },
                                        enabled = !sending,
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        label = { Text(stringResource(R.string.diagnostic_phone_model_label)) },
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    OutlinedTextField(
                                        value = androidVersion,
                                        onValueChange = {
                                            androidVersion = it.take(DiagnosticLogSharer.MAX_ANDROID_VERSION_CHARS)
                                        },
                                        enabled = !sending,
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        label = { Text(stringResource(R.string.diagnostic_android_version_label)) },
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = phoneModel,
                                        onValueChange = {
                                            phoneModel = it.take(DiagnosticLogSharer.MAX_PHONE_MODEL_CHARS)
                                        },
                                        enabled = !sending,
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.diagnostic_phone_model_label)) },
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    OutlinedTextField(
                                        value = androidVersion,
                                        onValueChange = {
                                            androidVersion = it.take(DiagnosticLogSharer.MAX_ANDROID_VERSION_CHARS)
                                        },
                                        enabled = !sending,
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.diagnostic_android_version_label)) },
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                        }

                        // 5. Optional reporter name/handle
                        OutlinedTextField(
                            value = reporter,
                            onValueChange = { reporter = it.take(DiagnosticLogSharer.MAX_REPORTER_CHARS) },
                            enabled = !sending,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.diagnostic_reporter_label)) },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.diagnostic_reporter_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                        )

                        // 6. Optional attachments (up to 3 screenshots or a short video <= 7.5 MB total)
                        val totalAttachmentBytes = remember(attachments) { attachments.sumOf { it.sizeBytes } }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.diagnostic_attachments_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "${attachments.size}/${DiagnosticLogSharer.MAX_ATTACHMENTS} · " +
                                        "${DiagnosticLogSharer.formatAttachmentSize(totalAttachmentBytes)} / " +
                                        DiagnosticLogSharer.formatAttachmentSize(DiagnosticLogSharer.MAX_TOTAL_ATTACHMENT_BYTES),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = stringResource(R.string.diagnostic_attachments_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            attachments.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.surfaceVariant.copy(alpha = 0.4f))
                                        .border(1.dp, scheme.outline.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = DiagnosticLogSharer.formatAttachmentSize(item.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (sending || sharingFallback) return@IconButton
                                            DiagnosticLogSharer.deleteStagedAttachment(item)
                                            attachments = attachments.filterNot { it.id == item.id }
                                            attachmentNoticeRes = null
                                        },
                                        enabled = !sending && !sharingFallback,
                                    ) {
                                        Icon(
                                            imageVector = SfIcons.Close,
                                            contentDescription = stringResource(R.string.diagnostic_attachment_remove),
                                            tint = scheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            if (attachments.size < DiagnosticLogSharer.MAX_ATTACHMENTS) {
                                OutlinedButton(
                                    onClick = { launchAttachmentPicker() },
                                    enabled = !sending && !stagingAttachment,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.onSurface),
                                    border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.45f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    if (stagingAttachment) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = scheme.primary,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.diagnostic_attachment_preparing),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.diagnostic_attachments_add),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            val attNotice = attachmentNoticeRes
                            if (attNotice != null) {
                                Text(
                                    text = stringResource(attNotice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AccentRed,
                                )
                            }
                        }

                        // Privacy notice + Preview log button (kept in body so footer stays roomy for Send)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.diagnostic_privacy_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { showPreview = true },
                                enabled = !sending,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.onSurface),
                                border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.4f)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.diagnostic_preview_log),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    val footerContent: @Composable () -> Unit = {
                        // Error banner sits attached to the footer so offline/rate-limit errors are
                        // immediately visible without scrolling.
                        if (errorKind != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AccentRed.copy(alpha = 0.12f))
                                    .border(1.dp, AccentRed.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(errorKind.errorStringRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurface,
                                )
                                OutlinedButton(
                                    onClick = {
                                        if (sharingFallback) return@OutlinedButton
                                        sharingFallback = true
                                        scope.launch {
                                            val result = DiagnosticLogSharer.shareDiagnosticLog(
                                                context = context,
                                                chooserTitle = shareTitle,
                                                userReport = currentReport,
                                                attachments = attachments,
                                            )
                                            sharingFallback = false
                                            if (result.isSuccess && attachments.isNotEmpty()) {
                                                sharedAttachmentsExternally = true
                                            }
                                            if (result.isFailure) {
                                                Toast.makeText(context, shareError, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    enabled = !sending && !sharingFallback,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.onSurface),
                                    border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.5f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = SfIcons.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.diagnostic_share_instead),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = scheme.outline.copy(alpha = 0.16f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            TextButton(
                                onClick = closeDialog,
                                enabled = !sending && !sharingFallback && !stagingAttachment,
                                colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                            ) {
                                Text(
                                    text = stringResource(R.string.cancel),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = {
                                    if (sending || stagingAttachment || !readyToSend) return@Button
                                    DiagnosticLogSharer.startSubmission(
                                        context = context,
                                        userReport = currentReport,
                                        attachments = attachments,
                                    )
                                },
                                enabled = readyToSend && !sending && !sharingFallback && !stagingAttachment,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary,
                                    disabledContainerColor = scheme.surfaceVariant.copy(alpha = 0.72f),
                                    disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                                ),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                if (sending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = scheme.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.diagnostic_sending),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.diagnostic_send_action),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Single stable composition tree so crossing compactHeight when the keyboard opens
                    // never disposes the focused TextField or drops IME focus.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (compactHeight) Modifier.verticalScroll(formScrollState) else Modifier),
                    ) {
                        headerContent()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (compactHeight) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .weight(1f, fill = false)
                                            .verticalScroll(formScrollState)
                                    },
                                )
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            bodyFields()
                        }
                        footerContent()
                    }
                }
            }
        }
    }

    if (showPreview) {
        DiagnosticLogPreviewDialog(
            userReport = currentReport,
            onDismiss = { showPreview = false },
        )
    }
}

@Composable
private fun DiagnosticSentContent(
    referenceId: String,
    onCopy: () -> Unit,
    onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = SfIcons.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = stringResource(R.string.diagnostic_sent_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
        }

        Text(
            text = stringResource(R.string.diagnostic_sent_message),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceVariant.copy(alpha = 0.5f))
                .border(1.dp, scheme.outline.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = referenceId,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                ),
                color = scheme.onSurface,
            )
            OutlinedButton(
                onClick = onCopy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.onSurface),
                border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.5f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = SfIcons.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.diagnostic_copy_id),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ),
            ) {
                Text(stringResource(R.string.done))
            }
        }
    }
}

@Composable
private fun DiagnosticLogPreviewDialog(
    userReport: DiagnosticUserReport,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var previewLines by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(userReport) {
        val text = DiagnosticLogSharer.buildFullReport(context, userReport)
        previewLines = text.lines()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .heightIn(max = minOf(maxHeight, 680.dp)),
                shape = RoundedCornerShape(24.dp),
                color = scheme.surface,
                tonalElevation = 0.dp,
                border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.2f)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.diagnostic_preview_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = SfIcons.Close,
                                contentDescription = stringResource(R.string.close),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = scheme.outline.copy(alpha = 0.16f))

                    val lines = previewLines
                    if (lines == null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.diagnostic_preview_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val lineStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .padding(16.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                                .border(1.dp, scheme.outline.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                            contentPadding = PaddingValues(12.dp),
                        ) {
                            itemsIndexed(
                                items = lines,
                                key = { index, _ -> index },
                            ) { _, line ->
                                Text(
                                    text = line.ifEmpty { " " },
                                    style = lineStyle,
                                    color = scheme.onSurface,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = scheme.outline.copy(alpha = 0.16f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                        ) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticPillChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(999.dp)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(shape)
                .indication(interactionSource, LocalIndication.current),
            shape = shape,
            color = if (selected) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.45f),
            contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
            border = if (selected) null else BorderStroke(1.dp, scheme.outline.copy(alpha = 0.28f)),
            tonalElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@StringRes
private fun DiagnosticCategory.labelRes(): Int = when (this) {
    DiagnosticCategory.PLAYBACK_AUDIO -> R.string.diagnostic_category_playback
    DiagnosticCategory.USB_DAC -> R.string.diagnostic_category_usb
    DiagnosticCategory.STREAMING_SOURCES -> R.string.diagnostic_category_streaming
    DiagnosticCategory.DOWNLOADS_LOCAL -> R.string.diagnostic_category_local
    DiagnosticCategory.CRASH_UI -> R.string.diagnostic_category_crash
    DiagnosticCategory.OTHER -> R.string.diagnostic_category_other
}

@StringRes
private fun DiagnosticOutputOption.labelRes(): Int = when (this) {
    DiagnosticOutputOption.HEADPHONE_JACK -> R.string.diagnostic_output_headphone_jack
    DiagnosticOutputOption.USB_DAC -> R.string.diagnostic_output_usb_dac
    DiagnosticOutputOption.BLUETOOTH -> R.string.diagnostic_output_bluetooth
    DiagnosticOutputOption.PHONE_SPEAKER -> R.string.diagnostic_output_phone_speaker
    DiagnosticOutputOption.OTHER -> R.string.diagnostic_output_others
}

@StringRes
private fun DiagnosticSubmitResult.FailureKind.errorStringRes(): Int = when (this) {
    DiagnosticSubmitResult.FailureKind.OFFLINE -> R.string.diagnostic_error_offline
    DiagnosticSubmitResult.FailureKind.RATE_LIMITED -> R.string.diagnostic_error_rate_limited
    DiagnosticSubmitResult.FailureKind.TOO_LARGE -> R.string.diagnostic_error_too_large
    DiagnosticSubmitResult.FailureKind.UNAVAILABLE -> R.string.diagnostic_error_unavailable
    DiagnosticSubmitResult.FailureKind.INVALID_REQUEST,
    DiagnosticSubmitResult.FailureKind.SERVER_ERROR,
    -> R.string.diagnostic_error_server
}

private val DiagnosticAttachmentsSaver = listSaver<List<DiagnosticAttachment>, String>(
    save = { list ->
        list.flatMap { item ->
            listOf(item.id, item.displayName, item.mimeType, item.sizeBytes.toString(), item.stagedPath)
        }
    },
    restore = { flat ->
        flat.chunked(5).mapNotNull { chunk ->
            if (chunk.size != 5) return@mapNotNull null
            val size = chunk[3].toLongOrNull() ?: return@mapNotNull null
            DiagnosticAttachment(
                id = chunk[0],
                displayName = chunk[1],
                mimeType = chunk[2],
                sizeBytes = size,
                stagedPath = chunk[4],
            )
        }
    },
)
