package com.example.ui.feature.beneficiary

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.UrgencyBoostPromptDialog
import com.example.data.remote.DocumentUploadHelper
import com.example.data.repository.AttachmentUploadStatus
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.BeneficiaryRelation
import com.example.domain.model.PublicVisibility
import com.example.ui.components.BillDocumentViewerDialog
import com.example.ui.components.CategoryIcon
import com.example.ui.components.LocalAttachmentThumbnail
import com.example.ui.components.ViewerDocumentItem
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodels.CreateRequestViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateRequestScreen(
    viewModel: CreateRequestViewModel,
    currentUserId: String,
    adManager: AdManager,
    onNavigateBack: () -> Unit,
    onFinishAndGoHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val step by viewModel.currentStep.collectAsState()
    val error by viewModel.formError.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val createdRequestId by viewModel.createdRequestId.collectAsState()
    val boostEligibility by viewModel.boostEligibilityAfterSubmit.collectAsState()
    val adConfig by adManager.remoteConfig.collectAsState()

    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val beneficiaryRelation by viewModel.beneficiaryRelation.collectAsState()
    val familyMemberName by viewModel.familyMemberName.collectAsState()
    val institutionName by viewModel.institutionName.collectAsState()
    val billReference by viewModel.billReference.collectAsState()
    val billAmount by viewModel.billAmount.collectAsState()
    val outstandingAmount by viewModel.outstandingAmount.collectAsState()
    val dueDateDays by viewModel.dueDateDays.collectAsState()
    val city by viewModel.city.collectAsState()
    val state by viewModel.state.collectAsState()
    val description by viewModel.description.collectAsState()
    val publicProfileMode by viewModel.publicProfileMode.collectAsState()
    val helperBillVisibility by viewModel.helperBillVisibility.collectAsState()
    val whatsappNumber by viewModel.whatsappNumber.collectAsState()
    val alternativeEmail by viewModel.alternativeEmail.collectAsState()
    val instagramProfile by viewModel.instagramProfile.collectAsState()
    val facebookProfile by viewModel.facebookProfile.collectAsState()
    val confirmationChecked by viewModel.confirmationChecked.collectAsState()

    val selectedAttachments by viewModel.selectedAttachments.collectAsState()
    val attachmentError by viewModel.attachmentError.collectAsState()
    val isPreparingAttachments by viewModel.isPreparingAttachments.collectAsState()
    val uploadProgressText by viewModel.uploadProgressText.collectAsState()
    val isRetryingUploads by viewModel.isRetryingUploads.collectAsState()

    var showBoostDialog by remember { mutableStateOf(false) }
    var showEnableBillVisibilityWarning by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    // Zero-permission Android Photo Picker for up to 3 bill images (JPEG/PNG/WebP)
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                viewModel.setPreparingAttachments(true)
                val prepared = withContext(Dispatchers.IO) {
                    uris.map { uri -> DocumentUploadHelper.prepareDocumentFromUri(context, uri) }
                }
                viewModel.addPreparedAttachments(prepared)
                viewModel.setPreparingAttachments(false)
            }
        }
    }

    // Zero-permission Storage Access Framework picker for a single bill PDF (1-10 pages, <= 5 MB)
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                viewModel.setPreparingAttachments(true)
                val prepared = withContext(Dispatchers.IO) {
                    DocumentUploadHelper.prepareDocumentFromUri(context, uri)
                }
                viewModel.addPreparedAttachments(listOf(prepared))
                viewModel.setPreparingAttachments(false)
            }
        }
    }

    // Protected flow: ZERO disruptive ads during request creation (Steps 1-5)
    DisposableEffect(step) {
        adManager.setProtectedFlowActive(step < 6)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    Scaffold(
        modifier = modifier.testTag("create_request_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(if (step < 6) "Create Request (Step $step of 5)" else "Request Submitted") },
                navigationIcon = {
                    if (step in 1..5 && !isSubmitting) {
                        IconButton(onClick = {
                            if (step > 1) viewModel.prevStep() else onNavigateBack()
                        }) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (step < 6) {
                LinearProgressIndicator(
                    progress = { (step.toFloat() / 5f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = PrimaryForestGreen,
                    trackColor = SecondaryMint
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (error != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            when (step) {
                // STEP 1: CATEGORY
                1 -> {
                    Text(
                        text = "Step 1: Select Assistance Category",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "What type of legitimate institutional bill do you need help with?",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(20.dp))

                    AssistanceCategory.entries.forEach { cat ->
                        val isSelected = (selectedCategory == cat)
                        Card(
                            modifier = Modifier
                                .testTag("cat_option_${cat.name.lowercase()}")
                                .fillMaxWidth()
                                .clickable { viewModel.selectedCategory.value = cat },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) SecondaryMint.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                            ),
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) PrimaryForestGreen else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) PrimaryForestGreen else SecondaryMint),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CategoryIcon(
                                        category = cat,
                                        tint = if (isSelected) Color.White else PrimaryForestGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text = cat.displayName,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = when (cat) {
                                            AssistanceCategory.EDUCATION -> "Tuition, examination, semester or hostel dues"
                                            AssistanceCategory.HEALTHCARE -> "Hospital, diagnostic or pharmacy bills"
                                            AssistanceCategory.ELECTRICITY -> "State electricity board domestic power bill"
                                            AssistanceCategory.WATER -> "Municipal domestic water connection charges"
                                            AssistanceCategory.HOUSEHOLD -> "Essential household municipal charges"
                                            AssistanceCategory.OTHER -> "Other eligible verified essential bills"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }

                // STEP 2: BILL DETAILS & BENEFICIARY IDENTITY
                2 -> {
                    Text(
                        text = "Step 2: Enter Bill Details",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Submit one official institutional bill per request—for yourself or an immediate family member.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Who is this bill for?",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BeneficiaryRelation.entries.forEach { relation ->
                            FilterChip(
                                selected = beneficiaryRelation == relation,
                                onClick = {
                                    viewModel.beneficiaryRelation.value = relation
                                    if (relation == BeneficiaryRelation.SELF) {
                                        viewModel.familyMemberName.value = ""
                                    }
                                },
                                label = { Text(relation.label, fontSize = 12.sp) },
                                modifier = Modifier.testTag("chip_relation_${relation.name.lowercase()}")
                            )
                        }
                    }

                    if (beneficiaryRelation != BeneficiaryRelation.SELF) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = familyMemberName,
                            onValueChange = { viewModel.familyMemberName.value = it },
                            label = { Text("${beneficiaryRelation.label}'s First Name or Label *") },
                            placeholder = { Text("e.g. Father — Ramesh, or Daughter — Priya") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("input_family_member_name")
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = institutionName,
                        onValueChange = { viewModel.institutionName.value = it },
                        label = { Text("Institution or Biller Name") },
                        placeholder = { Text("e.g. University, Hospital, Electricity Board") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_institution_name")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = billReference,
                        onValueChange = { viewModel.billReference.value = it },
                        label = { Text("Bill Reference / Consumer ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_bill_ref")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = billAmount,
                            onValueChange = { viewModel.billAmount.value = it },
                            label = { Text("Total Bill (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_bill_amount")
                        )
                        OutlinedTextField(
                            value = outstandingAmount,
                            onValueChange = { viewModel.outstandingAmount.value = it },
                            label = { Text("Outstanding (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_outstanding_amount")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = city,
                            onValueChange = { viewModel.city.value = it },
                            label = { Text("City") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_bill_city")
                        )
                        OutlinedTextField(
                            value = state,
                            onValueChange = { viewModel.state.value = it },
                            label = { Text("State") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_bill_state")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = dueDateDays,
                        onValueChange = { viewModel.dueDateDays.value = it },
                        label = { Text("Due within (days from today)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_due_days")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = description,
                        onValueChange = { viewModel.description.value = it },
                        label = { Text("Explanation of Financial Need") },
                        placeholder = { Text("Explain why assistance is needed at this time...") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("input_description")
                    )
                }

                // STEP 3: BILL DOCUMENT & IMAGE ATTACHMENTS
                3 -> {
                    val imageCount = selectedAttachments.count { it.document.isImage }
                    val pdfCount = selectedAttachments.count { it.document.isPdf }
                    val totalSizeBytes = selectedAttachments.sumOf { it.document.sizeBytes }
                    val canAddImage = selectedAttachments.size < DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST &&
                        imageCount < DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS
                    val canAddPdf = selectedAttachments.size < DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST &&
                        pdfCount < DocumentUploadHelper.MAX_PDF_ATTACHMENTS

                    Text(
                        text = "Step 3: Supporting Bill Documents",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Attach photos or a PDF of the official institutional bill so moderators can verify your request. You can also continue without attachments if needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    // Quota & total size summary bar
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_attachment_limits_summary"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.35f)),
                        border = BorderStroke(1.dp, PrimaryForestGreen.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Selected: ${selectedAttachments.size} / ${DocumentUploadHelper.MAX_ATTACHMENTS_PER_REQUEST} files",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = PrimaryForestGreen
                                )
                                Text(
                                    text = DocumentUploadHelper.formatFileSize(totalSizeBytes),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = PrimaryForestGreen
                                )
                            }
                            Text(
                                text = "Images: $imageCount/${DocumentUploadHelper.MAX_IMAGE_ATTACHMENTS} (JPEG, PNG, WebP)  •  PDF: $pdfCount/${DocumentUploadHelper.MAX_PDF_ATTACHMENTS} (1–10 pages)  •  Max 5 MB each",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Action buttons (Photo Picker & SAF PDF Picker — zero broad storage permissions)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.clearAttachmentError()
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = canAddImage && !isPreparingAttachments && !isSubmitting,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("btn_select_bill_images"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (canAddImage) PrimaryForestGreen else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (canAddImage) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Add Images",
                                color = if (canAddImage) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.clearAttachmentError()
                                pdfPickerLauncher.launch(arrayOf(DocumentUploadHelper.MIME_PDF))
                            },
                            enabled = canAddPdf && !isPreparingAttachments && !isSubmitting,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("btn_select_bill_pdf"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (canAddPdf) PrimaryForestGreen else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (canAddPdf) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Add PDF",
                                color = if (canAddPdf) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (isPreparingAttachments) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = PrimaryForestGreen
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Validating file contents & size...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (attachmentError != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("card_attachment_validation_error")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = attachmentError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.clearAttachmentError() },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss validation message",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (selectedAttachments.isEmpty()) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("card_no_attachments_selected"),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "No bill files selected yet",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Tap Add Images or Add PDF to attach and preview your bill before submitting, or tap Continue to proceed without files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            selectedAttachments.forEachIndexed { idx, item ->
                                val doc = item.document
                                val typeLabel = when {
                                    doc.isPdf -> "PDF • ${doc.pageCount ?: 1} page(s)"
                                    doc.mimeType.equals("image/png", true) -> "PNG Image"
                                    doc.mimeType.equals("image/webp", true) -> "WebP Image"
                                    else -> "JPEG Image"
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { previewIndex = idx }
                                        .testTag("card_selected_attachment_$idx"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        LocalAttachmentThumbnail(document = doc)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = doc.filename,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "$typeLabel • ${DocumentUploadHelper.formatFileSize(doc.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (doc.isPdf) {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "Validated locally • PDF (${doc.pageCount ?: 1} page(s)) ready to upload",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PrimaryForestGreen
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { previewIndex = idx },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("btn_preview_attachment_$idx")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Visibility,
                                                contentDescription = "Preview ${doc.filename}",
                                                tint = PrimaryForestGreen
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.removeAttachment(doc.localId) },
                                            enabled = !isSubmitting,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("btn_remove_attachment_$idx")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Remove ${doc.filename}",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Privacy & Review Policy: All submitted requests remain private in Pending Review until inspected and approved by an authorized Shyaam moderator. Never include sensitive personal IDs (such as Aadhaar, PAN, or bank passwords).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // STEP 4: PUBLIC PROFILE PRIVACY & PREFERRED CONTACT DETAILS
                4 -> {
                    Text(
                        text = "Step 4: Privacy & Preferred Contact Details",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Control how your identity appears publicly and how accepted helpers may reach you.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Public Profile Display Mode",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    listOf(
                        PublicVisibility.ANONYMOUS to ("Anonymous" to "Display only 'Anonymous' and city. Name is never shown."),
                        PublicVisibility.FIRST_NAME_ONLY to ("First Name Only (Recommended)" to "Display only your first name and city."),
                        PublicVisibility.PUBLIC_NAME to ("Full Display Name" to "Display your full community display name.")
                    ).forEach { (mode, pair) ->
                        val (title, sub) = pair
                        val isSelected = (publicProfileMode == mode)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.publicProfileMode.value = mode },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) SecondaryMint.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                            ),
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) PrimaryForestGreen else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { viewModel.publicProfileMode.value = mode },
                                    colors = RadioButtonDefaults.colors(selectedColor = PrimaryForestGreen)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(text = title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                                    Text(text = sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // BILL DOCUMENT VISIBILITY FOR HELPERS (Separate from contact consent; private by default)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_create_helper_bill_visibility"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            if (helperBillVisibility) PrimaryForestGreen else MaterialTheme.colorScheme.outlineVariant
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
                                        imageVector = if (helperBillVisibility) Icons.Default.Visibility else Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = PrimaryForestGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "Helper Bill Visibility (Optional)",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = if (helperBillVisibility) {
                                                "Allowed for helpers after moderation approval"
                                            } else {
                                                "Private — only you and moderators (Recommended)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (helperBillVisibility) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = helperBillVisibility,
                                    onCheckedChange = { wantEnable ->
                                        if (wantEnable) {
                                            showEnableBillVisibilityWarning = true
                                        } else {
                                            viewModel.helperBillVisibility.value = false
                                        }
                                    },
                                    modifier = Modifier.testTag("switch_create_helper_bill_visibility")
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "• Your bill documents are always hidden while pending review.\n• If enabled, helpers can inspect attachments in-app only after moderation approval.\n• You can turn this off anytime on your request page to block future helper viewing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // PREFERRED CONTACT DETAILS SECTION
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_preferred_contact_details"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, PrimaryForestGreen.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Private contact details",
                                    tint = PrimaryForestGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Preferred Contact Details",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = PrimaryForestGreen
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Choose how you would like potential helpers to contact you. Your contact information remains private and is shared only with helpers you explicitly accept.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = SecondaryMint.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "At least one primary contact method is required: WhatsApp number OR Alternative email. Social profiles alone are optional and not sufficient on their own.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PrimaryForestGreen,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = whatsappNumber,
                                onValueChange = { viewModel.whatsappNumber.value = it },
                                label = { Text("WhatsApp Number (with country code)") },
                                placeholder = { Text("e.g. +91 9876543210") },
                                supportingText = { Text("Include country code starting with + (e.g. +91). Stored privately for this request only.") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_contact_whatsapp")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = alternativeEmail,
                                onValueChange = { viewModel.alternativeEmail.value = it },
                                label = { Text("Alternative Email") },
                                placeholder = { Text("e.g. contact@example.com") },
                                supportingText = { Text("Optional if WhatsApp is provided. Never shown publicly.") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_contact_email")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = instagramProfile,
                                onValueChange = { viewModel.instagramProfile.value = it },
                                label = { Text("Instagram Profile (Optional)") },
                                placeholder = { Text("@username or https://instagram.com/username") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_contact_instagram")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = facebookProfile,
                                onValueChange = { viewModel.facebookProfile.value = it },
                                label = { Text("Facebook Profile (Optional)") },
                                placeholder = { Text("https://facebook.com/your.profile") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_contact_facebook")
                            )
                        }
                    }
                }

                // STEP 5: REVIEW
                5 -> {
                    Text(
                        text = "Step 5: Review & Submit",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Verify your entered information before submitting to Shyaam.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    val configuredChannelsLabel = buildList {
                        if (whatsappNumber.isNotBlank()) add("WhatsApp")
                        if (alternativeEmail.isNotBlank()) add("Alternative Email")
                        if (instagramProfile.isNotBlank()) add("Instagram")
                        if (facebookProfile.isNotBlank()) add("Facebook")
                    }.joinToString(", ").ifBlank { "None" }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Summary", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Spacer(modifier = Modifier.height(8.dp))
                            ReviewRow("Category:", selectedCategory?.displayName ?: "N/A")
                            ReviewRow(
                                "Beneficiary:",
                                if (beneficiaryRelation == BeneficiaryRelation.SELF) {
                                    "Myself (Account Holder)"
                                } else {
                                    "${beneficiaryRelation.label} (${familyMemberName.trim()})"
                                }
                            )
                            ReviewRow("Institution:", institutionName)
                            ReviewRow("Reference No:", billReference)
                            ReviewRow("Outstanding:", "₹$outstandingAmount (Total: ₹$billAmount)")
                            ReviewRow("Location:", "$city, $state")
                            ReviewRow("Due in:", "$dueDateDays days")
                            val attachmentSummary = if (selectedAttachments.isEmpty()) {
                                "None selected"
                            } else {
                                val imgs = selectedAttachments.count { it.document.isImage }
                                val pdfs = selectedAttachments.count { it.document.isPdf }
                                val totalBytes = selectedAttachments.sumOf { it.document.sizeBytes }
                                val parts = buildList {
                                    if (imgs > 0) add("$imgs image${if (imgs == 1) "" else "s"}")
                                    if (pdfs > 0) add("$pdfs PDF")
                                }.joinToString(", ")
                                "${selectedAttachments.size} file(s) ($parts • ${DocumentUploadHelper.formatFileSize(totalBytes)})"
                            }
                            ReviewRow("Bill Attachments:", attachmentSummary)
                            ReviewRow("Display Mode:", publicProfileMode.name)
                            ReviewRow(
                                "Helper Bill Viewing:",
                                if (helperBillVisibility) "Allowed after approval" else "Private (owner & moderators only)"
                            )
                            ReviewRow("Private Contact:", "$configuredChannelsLabel (consent-only)")
                        }
                    }

                    if (isSubmitting && uploadProgressText != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = SecondaryMint.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("banner_upload_progress")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = PrimaryForestGreen
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = uploadProgressText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PrimaryForestGreen
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = confirmationChecked,
                            onCheckedChange = { viewModel.confirmationChecked.value = it },
                            colors = CheckboxDefaults.colors(checkedColor = PrimaryForestGreen),
                            modifier = Modifier.testTag("checkbox_confirm_accuracy")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "I certify that this bill is genuine and outstanding, and I consent to direct payment by a supporter to the official institution after human moderation approval.",
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 16.sp
                        )
                    }
                }

                // STEP 6: SUBMITTED FOR MODERATION REVIEW
                6 -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(StatusSuccess.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(48.dp))
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Submitted for Moderation Review",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Your request is currently Pending Review and remains private until a human moderator inspects your details and approves it for public discovery. You can track its review status under Activity → My Requests.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            createdRequestId?.let { reqId ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Request Reference: #${reqId.take(8)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = PrimaryForestGreen
                                )
                            }

                            // Truthful per-attachment upload summary & retry button (never hides failures or 503/400)
                            if (selectedAttachments.isNotEmpty()) {
                                val uploadedCount = selectedAttachments.count { it.uploadStatus == AttachmentUploadStatus.UPLOADED }
                                val awaitingPdfCount = selectedAttachments.count { it.uploadStatus == AttachmentUploadStatus.AWAITING_BACKEND_PDF_SUPPORT }
                                val disabledCount = selectedAttachments.count { it.uploadStatus == AttachmentUploadStatus.UPLOADS_DISABLED }
                                val failedCount = selectedAttachments.count { it.uploadStatus == AttachmentUploadStatus.FAILED }
                                val hasRetryable = selectedAttachments.any {
                                    it.uploadStatus == AttachmentUploadStatus.FAILED ||
                                        it.uploadStatus == AttachmentUploadStatus.UPLOADS_DISABLED ||
                                        it.uploadStatus == AttachmentUploadStatus.PENDING
                                }
                                val summaryParts = buildList {
                                    add("$uploadedCount of ${selectedAttachments.size} uploaded")
                                    if (awaitingPdfCount > 0) add("$awaitingPdfCount awaiting PDF support")
                                    if (disabledCount > 0) add("$disabledCount deferred (uploads disabled)")
                                    if (failedCount > 0) add("$failedCount failed")
                                }.joinToString(" • ")

                                Spacer(modifier = Modifier.height(16.dp))
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("card_post_submit_attachment_status"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Bill Attachment Status",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = summaryParts,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.testTag("text_upload_status_summary")
                                        )
                                        if (isRetryingUploads && uploadProgressText != null) {
                                            Text(
                                                text = uploadProgressText!!,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = PrimaryForestGreen
                                            )
                                        }
                                        selectedAttachments.forEachIndexed { idx, item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { previewIndex = idx }
                                                    .testTag("row_upload_status_$idx"),
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (item.uploadStatus == AttachmentUploadStatus.UPLOADING) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier
                                                            .padding(top = 2.dp)
                                                            .size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = PrimaryForestGreen
                                                    )
                                                } else {
                                                    val (icon, tint, statusTitle) = when (item.uploadStatus) {
                                                        AttachmentUploadStatus.UPLOADED ->
                                                            Triple(Icons.Default.CheckCircle, StatusSuccess, "Uploaded")
                                                        AttachmentUploadStatus.AWAITING_BACKEND_PDF_SUPPORT ->
                                                            Triple(Icons.Default.Info, StatusWarning, "Awaiting PDF backend support")
                                                        AttachmentUploadStatus.UPLOADS_DISABLED ->
                                                            Triple(Icons.Default.Warning, StatusWarning, "Server uploads disabled")
                                                        AttachmentUploadStatus.FAILED ->
                                                            Triple(Icons.Default.ErrorOutline, MaterialTheme.colorScheme.error, "Upload failed")
                                                        else ->
                                                            Triple(Icons.Default.Info, MaterialTheme.colorScheme.onSurfaceVariant, "Pending")
                                                    }
                                                    Icon(
                                                        imageVector = icon,
                                                        contentDescription = statusTitle,
                                                        tint = tint,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.document.filename,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val fallbackStatus = when (item.uploadStatus) {
                                                        AttachmentUploadStatus.UPLOADED -> "Uploaded"
                                                        AttachmentUploadStatus.AWAITING_BACKEND_PDF_SUPPORT -> "Awaiting PDF backend support"
                                                        AttachmentUploadStatus.UPLOADS_DISABLED -> "Server uploads disabled"
                                                        AttachmentUploadStatus.FAILED -> "Upload failed"
                                                        AttachmentUploadStatus.UPLOADING -> "Uploading..."
                                                        AttachmentUploadStatus.PENDING -> "Pending"
                                                    }
                                                    Text(
                                                        text = item.statusMessage ?: fallbackStatus,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        if (hasRetryable && createdRequestId != null) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            OutlinedButton(
                                                onClick = { viewModel.retryFailedUploads() },
                                                enabled = !isRetryingUploads,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("btn_retry_failed_uploads"),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, PrimaryForestGreen)
                                            ) {
                                                if (isRetryingUploads) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = PrimaryForestGreen
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text("Retrying uploads...")
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Default.Refresh,
                                                        contentDescription = null,
                                                        tint = PrimaryForestGreen,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Retry Failed Uploads", color = PrimaryForestGreen)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Optional Rewarded Urgency Boost ONLY when server confirms urgency eligibility & remote flag is ON
                            if (boostEligibility?.eligible == true && adConfig.rewardedUrgencyBoostEnabled && createdRequestId != null) {
                                Spacer(modifier = Modifier.height(16.dp))
                                OutlinedButton(
                                    onClick = { showBoostDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_post_submit_urgency_boost"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, PrimaryForestGreen)
                                ) {
                                    Icon(imageVector = Icons.Default.Bolt, contentDescription = null, tint = PrimaryForestGreen)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Optional: Boost Urgent Visibility (${boostEligibility?.durationMinutes ?: 10} min)")
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = onFinishAndGoHome,
                                modifier = Modifier
                                    .testTag("btn_finish_create_request")
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                            ) {
                                Text("Return to Dashboard")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (step in 1..5) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step > 1) {
                        OutlinedButton(
                            onClick = { viewModel.prevStep() },
                            enabled = !isSubmitting,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Back")
                        }
                    }
                    Button(
                        onClick = { viewModel.nextStep() },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .testTag("btn_step_next")
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text(if (step == 5) "Submit Request" else "Continue")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    // Local pre-submission full-screen preview (images + native PdfRenderer PDFs)
    if (previewIndex != null && selectedAttachments.isNotEmpty()) {
        val viewerDocs = remember(selectedAttachments) {
            selectedAttachments.map { ViewerDocumentItem.fromPrepared(it.document) }
        }
        BillDocumentViewerDialog(
            documents = viewerDocs,
            initialIndex = previewIndex!!.coerceIn(0, viewerDocs.lastIndex),
            onDismiss = { previewIndex = null }
        )
    }

    if (showEnableBillVisibilityWarning) {
        AlertDialog(
            onDismissRequest = { showEnableBillVisibilityWarning = false },
            title = { Text("Allow Helpers to View Bills?") },
            text = {
                Text(
                    text = "If you enable this option, signed-in helpers will be able to inspect your bill attachments in-app once moderators approve your request.\n\n" +
                        "• Pending requests remain strictly private until approved.\n" +
                        "• Turning this off later blocks future helper access without deleting your files.\n" +
                        "• However, Shyaam cannot remove copies or screenshots taken by someone who viewed your bill while enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.helperBillVisibility.value = true
                        showEnableBillVisibilityWarning = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                    modifier = Modifier.testTag("btn_confirm_create_bill_visibility")
                ) {
                    Text("Allow After Approval")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEnableBillVisibilityWarning = false }) {
                    Text("Keep Private")
                }
            }
        )
    }

    if (showBoostDialog && createdRequestId != null) {
        UrgencyBoostPromptDialog(
            durationMinutes = boostEligibility?.durationMinutes ?: 10,
            onWatchAdForBoost = {
                showBoostDialog = false
                if (activity != null && currentUserId.isNotBlank()) {
                    adManager.showRewardedUrgencyBoost(
                        activity = activity,
                        userId = currentUserId,
                        requestId = createdRequestId!!,
                        onCompletedAwaitingServerVerification = {
                            scope.launch {
                                snackbarHostState.showSnackbar("Ad completed. Server-side verification will activate your 10-minute boost.")
                            }
                        },
                        onUnavailableOrFailed = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    )
                }
            },
            onContinueNormally = { showBoostDialog = false }
        )
    }
}

@Composable
private fun ReviewRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
    }
}
