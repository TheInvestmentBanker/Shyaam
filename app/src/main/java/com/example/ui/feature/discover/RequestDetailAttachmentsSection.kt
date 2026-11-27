package com.example.ui.feature.discover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.DocumentUploadHelper
import com.example.data.remote.PreparedDocument
import com.example.data.repository.DownloadedDocument
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.RequestImageMeta
import com.example.domain.model.RequestLifecyclePolicy
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodels.RequestDetailViewModel
import com.example.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays a clear, policy-aligned lifecycle banner for every request state:
 * PENDING_REVIEW, NEEDS_CHANGES, APPROVED, REJECTED, WITHDRAWN, EXPIRED, and other terminal states.
 */
@Composable
fun RequestLifecycleBanner(
    request: AssistanceRequest,
    isOwnRequest: Boolean,
    viewerIsAdmin: Boolean,
    modifier: Modifier = Modifier
) {
    val isTerminal = RequestLifecyclePolicy.isTerminal(request)

    data class BannerSpec(
        val title: String,
        val message: String,
        val icon: ImageVector,
        val containerColor: Color,
        val contentColor: Color,
        val borderColor: Color
    )

    val spec = when {
        request.moderationStatus == ModerationStatus.REJECTED ||
            request.assistanceStatus == AssistanceStatus.REJECTED -> BannerSpec(
            title = "Request Rejected",
            message = buildString {
                append("This request was not approved during moderation review and is closed to further edits or help offers.")
                if ((isOwnRequest || viewerIsAdmin) && !request.moderationNote.isNullOrBlank()) {
                    append("\nModerator note: ${request.moderationNote}")
                }
            },
            icon = Icons.Default.ErrorOutline,
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            borderColor = StatusError.copy(alpha = 0.45f)
        )

        request.assistanceStatus == AssistanceStatus.WITHDRAWN -> BannerSpec(
            title = "Request Withdrawn",
            message = "This request has been withdrawn by the beneficiary. Editing, attachment changes, and new help offers are closed.",
            icon = Icons.Default.ErrorOutline,
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )

        request.assistanceStatus == AssistanceStatus.EXPIRED -> BannerSpec(
            title = "Request Expired",
            message = "This assistance request has expired and is now closed. Edits, attachment updates, and new help offers are disabled.",
            icon = Icons.Default.HourglassTop,
            containerColor = StatusWarning.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            borderColor = StatusWarning.copy(alpha = 0.5f)
        )

        isTerminal -> BannerSpec(
            title = "Request ${request.assistanceStatus.label}",
            message = "This assistance request is in a completed/closed state. Further edits, attachment changes, and new help offers are closed.",
            icon = Icons.Default.CheckCircle,
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )

        request.moderationStatus == ModerationStatus.NEEDS_CHANGES -> BannerSpec(
            title = "Changes Requested by Moderator",
            message = buildString {
                if (isOwnRequest) {
                    append("Please review the moderator feedback, update your request details or supporting bill documents, and resubmit for review.")
                } else {
                    append("This request is awaiting updates from the beneficiary before publication.")
                }
                if ((isOwnRequest || viewerIsAdmin) && !request.moderationNote.isNullOrBlank()) {
                    append("\nModerator note: ${request.moderationNote}")
                }
            },
            icon = Icons.Default.Warning,
            containerColor = StatusWarning.copy(alpha = 0.16f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            borderColor = StatusWarning.copy(alpha = 0.6f)
        )

        request.moderationStatus == ModerationStatus.PENDING_REVIEW -> BannerSpec(
            title = "Pending Moderation Review",
            message = if (isOwnRequest) {
                "Your request is under human moderation review and is not yet visible in the public helper feed. You may still edit details or manage bill attachments."
            } else {
                "This request is pending human moderation review and is not open for community offers."
            },
            icon = Icons.Default.HourglassTop,
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            borderColor = PrimaryForestGreen.copy(alpha = 0.35f)
        )

        else -> BannerSpec(
            title = "Approved & Active",
            message = if (isOwnRequest) {
                "Your request is approved and visible to helpers. Review incoming help offers in Activity before sharing any contact details."
            } else {
                "Moderation approved. You can offer direct assistance—contact details are only shared after the beneficiary accepts and grants consent."
            },
            icon = Icons.Default.CheckCircle,
            containerColor = SecondaryMint.copy(alpha = 0.5f),
            contentColor = PrimaryForestGreen,
            borderColor = StatusSuccess.copy(alpha = 0.45f)
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("request_lifecycle_banner"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = spec.containerColor),
        border = BorderStroke(1.dp, spec.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = spec.contentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = spec.contentColor
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = spec.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = spec.contentColor.copy(alpha = 0.92f),
                    lineHeight = 18.sp
                )
            }
        }
    }
}

/**
 * Beneficiary-controlled bill visibility toggle with explicit privacy notice and pre-enable warning.
 * Strictly separate from helper contact-sharing consent.
 */
@Composable
fun HelperBillVisibilityCard(
    request: AssistanceRequest,
    isUpdating: Boolean,
    onSetVisibility: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isTerminal = RequestLifecyclePolicy.isTerminal(request)
    var showEnableConfirmDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("card_helper_bill_visibility"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (request.helperBillVisibility) PrimaryForestGreen.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (request.helperBillVisibility) Icons.Default.Visibility else Icons.Default.Lock,
                        contentDescription = null,
                        tint = PrimaryForestGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Helper Bill Visibility",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = when {
                                !request.helperBillVisibility -> "Private — visible only to you and moderators"
                                request.moderationStatus == ModerationStatus.APPROVED && !isTerminal ->
                                    "Enabled — approved helpers can view attachments in-app"
                                isTerminal ->
                                    "Closed — helper bill viewing ends when request is closed"
                                else ->
                                    "Saved — helpers will only gain access after moderation approval"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (request.helperBillVisibility) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = request.helperBillVisibility,
                    enabled = !isUpdating && (!isTerminal || request.helperBillVisibility),
                    onCheckedChange = { wantVisible ->
                        if (wantVisible) {
                            showEnableConfirmDialog = true
                        } else {
                            onSetVisibility(false)
                        }
                    },
                    modifier = Modifier.testTag("switch_helper_bill_visibility")
                )
            }

            if (isUpdating) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PrimaryForestGreen
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "• Helper bill viewing activates only after human moderation approval.\n• Turning visibility off blocks future helper viewing while keeping your documents safely stored.\n• Any document already viewed while enabled could have been saved or screenshot by that viewer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }

    if (showEnableConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showEnableConfirmDialog = false },
            title = { Text("Allow Helpers to View Bills?") },
            text = {
                Text(
                    text = "Once your request is approved, signed-in helpers will be able to inspect your bill images or PDF inside the view-only viewer.\n\n" +
                        "• Pending requests still stay private until moderators approve them.\n" +
                        "• You can disable this anytime to block future helper access without deleting your files.\n" +
                        "• However, Shyaam cannot erase copies or screenshots taken while visibility was enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEnableConfirmDialog = false
                        onSetVisibility(true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                    modifier = Modifier.testTag("btn_confirm_enable_bill_visibility")
                ) {
                    Text("Allow Helper Viewing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEnableConfirmDialog = false }) {
                    Text("Keep Private")
                }
            }
        )
    }
}

/**
 * Displays supporting bill documents for authorized viewers (beneficiary owner, authenticated admin,
 * or approved-request helper subject to backend authorization), with zero-permission beneficiary
 * attachment management (add JPEG/PNG/WebP via Photo Picker, add PDF via SAF, delete via DELETE API)
 * strictly gated by RequestLifecyclePolicy.canOwnerManageAttachments(...).
 */
@Composable
fun RequestBillDocumentsSection(
    attachmentsState: RequestDetailViewModel.AttachmentsUiState,
    canOwnerManageAttachments: Boolean,
    isBusy: Boolean,
    actionNotice: String?,
    onClearNotice: () -> Unit,
    onRefresh: () -> Unit,
    onAddPreparedAttachments: (List<Result<PreparedDocument>>) -> Unit,
    onRequestDeleteAttachment: (RequestImageMeta) -> Unit,
    onLoadRemoteDocument: suspend (String) -> Result<DownloadedDocument>,
    onLoadRemoteThumbnail: (suspend (String) -> Result<DownloadedDocument>)? = null,
    onOpenViewer: (List<RequestImageMeta>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPreparingLocal by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker for JPEG/PNG/WebP images
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isPreparingLocal = true
            val prepared = withContext(Dispatchers.IO) {
                uris.map { uri -> DocumentUploadHelper.prepareDocumentFromUri(context, uri) }
            }
            isPreparingLocal = false
            onAddPreparedAttachments(prepared)
        }
    }

    // Zero-permission Storage Access Framework picker for PDF documents
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isPreparingLocal = true
            val prepared = withContext(Dispatchers.IO) {
                listOf(DocumentUploadHelper.prepareDocumentFromUri(context, uri))
            }
            isPreparingLocal = false
            onAddPreparedAttachments(prepared)
        }
    }

    val loadedItems = (attachmentsState as? RequestDetailViewModel.AttachmentsUiState.Loaded)?.items.orEmpty()
    val remoteImagesCount = loadedItems.count { !isPdfMeta(it) }
    val remotePdfCount = loadedItems.count { isPdfMeta(it) }
    val totalCount = loadedItems.size
    val canAddImages = canOwnerManageAttachments &&
        !isBusy &&
        !isPreparingLocal &&
        totalCount < DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST &&
        remoteImagesCount < DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS
    val canAddPdf = canOwnerManageAttachments &&
        !isBusy &&
        !isPreparingLocal &&
        totalCount < DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST &&
        remotePdfCount < DocumentUploadHelper.MAX_PDF_ATTACHMENTS

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("card_bill_documents"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = PrimaryForestGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Supporting Bill Documents",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isBusy && attachmentsState !is RequestDetailViewModel.AttachmentsUiState.Loading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_refresh_attachments")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh bill attachments",
                        tint = PrimaryForestGreen
                    )
                }
            }

            if (canOwnerManageAttachments) {
                Text(
                    text = "Quota: $totalCount / ${DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST} files • Images: $remoteImagesCount/${DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS} • PDF: $remotePdfCount/${DocumentUploadHelper.MAX_PDF_ATTACHMENTS} (max 5 MB each)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (isBusy || isPreparingLocal) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = PrimaryForestGreen
                    )
                    Text(
                        text = if (isPreparingLocal) "Validating selected bill document..." else "Updating bill attachments...",
                        style = MaterialTheme.typography.labelSmall,
                        color = PrimaryForestGreen
                    )
                }
            }

            if (actionNotice != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("attachment_action_notice")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = actionNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onClearNotice,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss attachment notice",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            when (attachmentsState) {
                is RequestDetailViewModel.AttachmentsUiState.Hidden -> Unit

                is RequestDetailViewModel.AttachmentsUiState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = PrimaryForestGreen
                        )
                        Text(
                            text = "Loading bill attachments...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is RequestDetailViewModel.AttachmentsUiState.Unauthorized -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("attachments_unauthorized_state")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = PrimaryForestGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Private Document Access Restricted",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Text(
                                text = attachmentsState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("btn_retry_attachments")
                            ) {
                                Text("Check Access Again")
                            }
                        }
                    }
                }

                is RequestDetailViewModel.AttachmentsUiState.Unavailable -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("attachments_unavailable_state")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Document Storage Unavailable",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Text(
                                text = attachmentsState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("btn_retry_attachments")
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                is RequestDetailViewModel.AttachmentsUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("attachments_error_state")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = attachmentsState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("btn_retry_attachments")
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                is RequestDetailViewModel.AttachmentsUiState.Loaded -> {
                    if (attachmentsState.items.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("attachments_empty_state")
                        ) {
                            Text(
                                text = if (canOwnerManageAttachments) {
                                    "No bill attachments uploaded yet. Add clear JPEG, PNG, WebP photos (up to 3) or 1 PDF bill (1–10 pages) to assist moderation review."
                                } else {
                                    "No supporting bill attachments are currently attached to this request."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            attachmentsState.items.forEachIndexed { idx, meta ->
                                RemoteAttachmentRowCard(
                                    meta = meta,
                                    canDelete = canOwnerManageAttachments && !isBusy,
                                    onLoadRemoteDocument = onLoadRemoteThumbnail ?: onLoadRemoteDocument,
                                    onOpen = { onOpenViewer(attachmentsState.items, idx) },
                                    onDelete = { onRequestDeleteAttachment(meta) }
                                )
                            }
                        }
                    }
                }
            }

            // Owner attachment addition controls (strictly disabled & hidden in terminal states)
            if (canOwnerManageAttachments) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = canAddImages,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn_detail_add_images")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Images", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = { pdfPickerLauncher.launch(arrayOf(DocumentUploadHelper.MIME_PDF)) },
                        enabled = canAddPdf,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn_detail_add_pdf")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add PDF", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteAttachmentRowCard(
    meta: RequestImageMeta,
    canDelete: Boolean,
    onLoadRemoteDocument: suspend (String) -> Result<DownloadedDocument>,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val isPdf = isPdfMeta(meta)
    val typeLabel = when {
        isPdf -> "PDF"
        meta.mimeType.equals("image/png", ignoreCase = true) -> "PNG"
        meta.mimeType.equals("image/webp", ignoreCase = true) -> "WebP"
        else -> "JPEG"
    }

    val thumbnailBitmap by produceState<Bitmap?>(initialValue = null, key1 = meta.id) {
        if (!isPdf) {
            value = withContext(Dispatchers.IO) {
                onLoadRemoteDocument(meta.id).getOrNull()?.let { doc ->
                    decodeThumbnailBitmap(doc.bytes, maxDimension = 180)
                }
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("attachment_item_${meta.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPdf) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.errorContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = "PDF bill document",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "PDF",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbnailBitmap != null) {
                        Image(
                            bitmap = thumbnailBitmap!!.asImageBitmap(),
                            contentDescription = meta.filename,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = meta.filename,
                            tint = PrimaryForestGreen,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = meta.filename,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$typeLabel • ${DocumentUploadHelper.formatFileSize(meta.sizeBytes)} • ${Formatters.formatDate(meta.uploadedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to inspect in view-only viewer",
                    style = MaterialTheme.typography.labelSmall,
                    color = PrimaryForestGreen
                )
            }

            IconButton(
                onClick = onOpen,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("btn_view_attachment_${meta.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = "View ${meta.filename}",
                    tint = PrimaryForestGreen
                )
            }

            if (canDelete) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_delete_attachment_${meta.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete ${meta.filename}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

private fun isPdfMeta(meta: RequestImageMeta): Boolean =
    meta.mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true) ||
        meta.filename.endsWith(".pdf", ignoreCase = true)

private fun decodeThumbnailBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > maxDimension || (bounds.outHeight / sampleSize) > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()
}
