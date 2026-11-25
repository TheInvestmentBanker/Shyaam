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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.UrgencyBoostPromptDialog
import com.example.data.remote.DocumentUploadHelper
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.PublicVisibility
import com.example.ui.components.CategoryIcon
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusSuccess
import com.example.ui.viewmodels.CreateRequestViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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
    val institutionName by viewModel.institutionName.collectAsState()
    val billReference by viewModel.billReference.collectAsState()
    val billAmount by viewModel.billAmount.collectAsState()
    val outstandingAmount by viewModel.outstandingAmount.collectAsState()
    val dueDateDays by viewModel.dueDateDays.collectAsState()
    val city by viewModel.city.collectAsState()
    val state by viewModel.state.collectAsState()
    val description by viewModel.description.collectAsState()
    val selectedImages by viewModel.selectedImages.collectAsState()
    val publicProfileMode by viewModel.publicProfileMode.collectAsState()
    val confirmationChecked by viewModel.confirmationChecked.collectAsState()

    var showBoostDialog by remember { mutableStateOf(false) }

    // Protected flow: ZERO disruptive ads during request creation or bill image upload (Steps 1-5)
    DisposableEffect(step) {
        adManager.setProtectedFlowActive(step < 6)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    // Zero-permission Android Photo Picker (images only — JPEG / PNG / WebP, max 7 per request, no videos or PDFs)
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(DocumentUploadHelper.MAX_IMAGES_PER_REQUEST)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val preparedList = mutableListOf<com.example.data.remote.PreparedDocument>()
            var firstError: String? = null
            for (uri in uris) {
                val res = DocumentUploadHelper.prepareFromUri(context, uri)
                res.onSuccess { preparedList.add(it) }
                    .onFailure { err -> if (firstError == null) firstError = err.message }
            }
            if (preparedList.isNotEmpty()) {
                viewModel.addPreparedImages(preparedList)
            }
            if (firstError != null) {
                viewModel.formError.value = firstError
            }
        }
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

                // STEP 2: BILL DETAILS
                2 -> {
                    Text(
                        text = "Step 2: Enter Bill Details",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Provide accurate details directly from your official institutional bill.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))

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

                // STEP 3: PRIVATE BILL IMAGES UPLOAD (Zero-Permission Android Photo Picker — Images Only, Max 7)
                3 -> {
                    Text(
                        text = "Step 3: Attach Bill Images (${selectedImages.size}/${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST})",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Attach up to 7 clear photos or screenshots of your official bill (JPEG, PNG, or WebP; max 5 MB per image). Videos and PDFs are not accepted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.3f)),
                        border = BorderStroke(1.dp, PrimaryForestGreen)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = null,
                                tint = PrimaryForestGreen,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            if (selectedImages.isNotEmpty()) {
                                Text(
                                    text = "${selectedImages.size} of ${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST} Bill Image(s) Selected",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(10.dp))

                                selectedImages.forEachIndexed { idx, img ->
                                    val sizeKb = (img.bytes.size / 1024).coerceAtLeast(1)
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${idx + 1}. ${img.filename}",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1
                                                )
                                                Text(
                                                    text = "${img.mimeType} • $sizeKb KB",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            IconButton(
                                                onClick = { viewModel.removePreparedImage(idx) },
                                                modifier = Modifier.testTag("btn_remove_bill_image_$idx")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Remove bill image ${idx + 1}",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (selectedImages.size < DocumentUploadHelper.MAX_IMAGES_PER_REQUEST) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedButton(
                                        onClick = {
                                            imagePickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier.testTag("btn_add_more_bill_images")
                                    ) {
                                        Icon(imageVector = Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add More Images (${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST - selectedImages.size} left)")
                                    }
                                }
                            } else {
                                Text(
                                    text = "No bill images attached yet (Recommended)",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Accepted: JPEG, PNG, WebP • Max 7 images • Max 5 MB each",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = {
                                        imagePickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                                    modifier = Modifier.testTag("btn_pick_bill_images")
                                ) {
                                    Icon(imageVector = Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Select Bill Images")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Privacy protection: Original bill images are private and accessible only to you and authorized Shyaam moderators during review. They are never publicly exposed or shared directly with donors. Please mask unrelated personal IDs (like Aadhaar or bank details) before uploading.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // STEP 4: PUBLIC PROFILE PRIVACY
                4 -> {
                    Text(
                        text = "Step 4: Choose Public Profile Mode",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Control how your identity appears on the discovery feed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(20.dp))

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

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Summary", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Spacer(modifier = Modifier.height(8.dp))
                            ReviewRow("Category:", selectedCategory?.displayName ?: "N/A")
                            ReviewRow("Institution:", institutionName)
                            ReviewRow("Reference No:", billReference)
                            ReviewRow("Outstanding:", "₹$outstandingAmount (Total: ₹$billAmount)")
                            ReviewRow("Location:", "$city, $state")
                            ReviewRow("Due in:", "$dueDateDays days")
                            ReviewRow(
                                "Bill Images:",
                                if (selectedImages.isEmpty()) "None attached" else "${selectedImages.size} private image(s)"
                            )
                            ReviewRow("Display Mode:", publicProfileMode.name)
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
