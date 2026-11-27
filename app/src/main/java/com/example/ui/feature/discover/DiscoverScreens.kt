package com.example.ui.feature.discover

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.FeedAdPlacer
import com.example.ads.FeedSlot
import com.example.ads.ShyaamNativeAdCard
import com.example.ads.UrgencyBoostPromptDialog
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.BeneficiaryRelationFormat
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ContactRequestStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.PublicVisibility
import com.example.domain.model.ReportCategory
import com.example.domain.model.RequestContactPreferences
import com.example.domain.model.RequestImageMeta
import com.example.domain.model.RequestLifecyclePolicy
import com.example.domain.model.UrgencyTier
import com.example.domain.model.User
import com.example.domain.model.UserRole
import com.example.ui.components.AssistanceCard
import com.example.ui.components.BillDocumentViewerDialog
import com.example.ui.components.CategoryChip
import com.example.ui.components.CategoryIcon
import com.example.ui.components.HelperContactPanel
import com.example.ui.components.ModerationStatusBadge
import com.example.ui.components.StatusBadge
import com.example.ui.components.UrgencyBadge
import com.example.ui.components.VerificationBadge
import com.example.ui.components.ViewerDocumentItem
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusError
import com.example.ui.viewmodels.DiscoverViewModel
import com.example.ui.viewmodels.RequestDetailViewModel
import com.example.util.ContactActionHelper
import com.example.util.Formatters
import kotlinx.coroutines.launch

@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    adManager: AdManager,
    onNavigateToRequestDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val query by viewModel.searchQuery.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val selectedState by viewModel.selectedState.collectAsState()
    val onlyUrgent by viewModel.onlyUrgent.collectAsState()
    val selectedTier by viewModel.selectedUrgencyTier.collectAsState()
    val filteredRequests by viewModel.filteredRequests.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val hasMore by viewModel.hasMore.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val adConfig by adManager.remoteConfig.collectAsState()

    val feedSlots = remember(filteredRequests, adConfig.nativeFeedEnabled, adConfig.nativeAdEveryNOrganicCards) {
        FeedAdPlacer.buildFeedSlots(
            requests = filteredRequests,
            nativeAdsEnabled = adConfig.nativeFeedEnabled,
            everyNOrganicCards = adConfig.nativeAdEveryNOrganicCards
        )
    }

    val indianStates = listOf(
        "Andhra Pradesh", "Assam", "Bihar", "Chandigarh", "Delhi", "Gujarat", "Haryana",
        "Himachal Pradesh", "Jharkhand", "Karnataka", "Kerala", "Madhya Pradesh",
        "Maharashtra", "Odisha", "Punjab", "Rajasthan", "Tamil Nadu", "Telangana",
        "Uttar Pradesh", "Uttarakhand", "West Bengal"
    )
    var stateMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .testTag("discover_screen")
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Search Field + Refresh
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onSearchQueryChanged,
                placeholder = { Text("Search by biller, city, state, or reason...") },
                leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = PrimaryForestGreen) },
                trailingIcon = {
                    if (query.isNotBlank()) {
                        IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                            Icon(imageVector = Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .testTag("search_discover_input")
                    .weight(1f)
            )
            IconButton(
                onClick = viewModel::refresh,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("btn_discover_refresh")
            ) {
                Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh feed", tint = PrimaryForestGreen)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Category Horizontal Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistanceCategory.entries.forEach { cat ->
                CategoryChip(
                    category = cat,
                    isSelected = (selectedCategory == cat),
                    onClick = { viewModel.onCategorySelected(cat) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Urgency Tier + State Filters
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                OutlinedButton(
                    onClick = { stateMenuExpanded = true },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("btn_filter_state")
                ) {
                    Icon(imageVector = Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = selectedState ?: "All States", fontSize = 12.sp)
                }

                DropdownMenu(
                    expanded = stateMenuExpanded,
                    onDismissRequest = { stateMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("All States") },
                        onClick = {
                            viewModel.onStateSelected(null)
                            stateMenuExpanded = false
                        }
                    )
                    indianStates.forEach { stateName ->
                        DropdownMenuItem(
                            text = { Text(stateName) },
                            onClick = {
                                viewModel.onStateSelected(stateName)
                                stateMenuExpanded = false
                            }
                        )
                    }
                }
            }

            FilterChip(
                selected = onlyUrgent,
                onClick = viewModel::toggleUrgent,
                label = { Text("Urgent Only", fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = StatusError.copy(alpha = 0.2f),
                    selectedLabelColor = StatusError
                ),
                modifier = Modifier.testTag("chip_filter_urgent")
            )

            UrgencyTier.entries.forEach { tier ->
                FilterChip(
                    selected = selectedTier == tier,
                    onClick = { viewModel.onUrgencyTierSelected(tier) },
                    label = { Text(tier.label, fontSize = 12.sp) },
                    modifier = Modifier.testTag("chip_tier_${tier.name.lowercase()}")
                )
            }

            if (selectedCategory != null || selectedState != null || onlyUrgent || selectedTier != null || query.isNotBlank()) {
                TextButton(onClick = viewModel::clearFilters) {
                    Text("Clear All", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (isLoading) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = PrimaryForestGreen)
        }

        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::refresh) { Text("Retry") }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "${filteredRequests.size} Assistance Opportunities Available",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (filteredRequests.isEmpty() && !isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (selectedCategory != null || selectedState != null || onlyUrgent || selectedTier != null || query.isNotBlank()) {
                            "No assistance requests match your filter criteria."
                        } else {
                            "No open assistance requests are available right now. Pull or tap refresh to check again."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = viewModel::clearFilters) {
                        Text("Refresh / Reset Filters")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = feedSlots,
                    key = { slot ->
                        when (slot) {
                            is FeedSlot.OrganicRequest -> "disc_req_${slot.request.id}"
                            is FeedSlot.NativeAdSlot -> "disc_${slot.slotKey}"
                        }
                    }
                ) { slot ->
                    when (slot) {
                        is FeedSlot.OrganicRequest -> {
                            AssistanceCard(
                                request = slot.request,
                                onClick = { onNavigateToRequestDetail(slot.request.id) }
                            )
                        }
                        is FeedSlot.NativeAdSlot -> {
                            ShyaamNativeAdCard(adManager = adManager)
                        }
                    }
                }
                if (hasMore) {
                    item(key = "discover_load_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoadingMore) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = PrimaryForestGreen
                                )
                            } else {
                                OutlinedButton(
                                    onClick = viewModel::loadMore,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_discover_load_more"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Load More Requests")
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistanceDetailScreen(
    viewModel: RequestDetailViewModel,
    currentUser: User?,
    adManager: AdManager,
    onNavigateBack: () -> Unit,
    onNavigateToLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val request by viewModel.request.collectAsState()
    val myContactRequest by viewModel.myContactRequest.collectAsState()
    val myContactConsent by viewModel.myContactConsent.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val loadError by viewModel.loadError.collectAsState()
    val offerResult by viewModel.offerHelpResult.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val boostEligibility by viewModel.boostEligibility.collectAsState()
    val attachmentsState by viewModel.attachmentsState.collectAsState()
    val attachmentActionBusy by viewModel.attachmentActionBusy.collectAsState()
    val attachmentActionNotice by viewModel.attachmentActionNotice.collectAsState()
    val isRefreshingSharedContact by viewModel.isRefreshingSharedContact.collectAsState()
    val sharedContactRefreshError by viewModel.sharedContactRefreshError.collectAsState()
    val ownContactPreferences by viewModel.ownContactPreferences.collectAsState()
    val isLoadingOwnContactPrefs by viewModel.isLoadingOwnContactPreferences.collectAsState()
    val billVisibilityUpdating by viewModel.billVisibilityUpdating.collectAsState()
    val moderationHistory by viewModel.moderationHistory.collectAsState()
    val adConfig by adManager.remoteConfig.collectAsState()

    val context = LocalContext.current
    val activity = context as? Activity
    val clipboardManager = LocalClipboardManager.current
    var showOfferSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showBoostDialog by remember { mutableStateOf(false) }
    var viewerPayload by remember { mutableStateOf<Pair<List<ViewerDocumentItem>, Int>?>(null) }
    var deleteAttachmentTarget by remember { mutableStateOf<RequestImageMeta?>(null) }
    var introMessage by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Suppress disruptive ads whenever user is in a protected flow or inspecting bill documents
    DisposableEffect(showOfferSheet, showReportDialog, showEditDialog, viewerPayload, deleteAttachmentTarget) {
        adManager.setProtectedFlowActive(
            showOfferSheet || showReportDialog || showEditDialog || viewerPayload != null || deleteAttachmentTarget != null
        )
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    LaunchedEffect(offerResult) {
        offerResult?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissResult()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissResult()
        }
    }

    val viewerIsAdmin = currentUser?.userRoles?.contains(UserRole.ADMIN) == true
    val isOwnRequest = currentUser != null && request?.beneficiaryId == currentUser.id
    val isTerminal = request?.let { RequestLifecyclePolicy.isTerminal(it) } == true
    val canOwnerEdit = request?.let { RequestLifecyclePolicy.canOwnerEditRequest(it, currentUser?.id) } == true
    val canOwnerManageAttachments = request?.let { RequestLifecyclePolicy.canOwnerManageAttachments(it, currentUser?.id) } == true
    val canViewBillDocuments = request?.let {
        RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(it, currentUser?.id, viewerIsAdmin)
    } == true

    Scaffold(
        modifier = modifier.testTag("assistance_detail_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Assistance Request") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (currentUser != null && !isOwnRequest) {
                        IconButton(onClick = { showReportDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = "Report concern",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            val activeReq = request
            if (activeReq != null && !isTerminal) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    tonalElevation = 8.dp,
                    shadowElevation = 8.dp
                ) {
                    Box(modifier = Modifier.padding(16.dp)) {
                        if (isOwnRequest) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.closeOwnRequest(withdraw = true) },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_withdraw_request"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Withdraw", color = MaterialTheme.colorScheme.error)
                                }
                                Button(
                                    onClick = { viewModel.closeOwnRequest(withdraw = false) },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_close_request"),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                                ) {
                                    Text("Mark Closed")
                                }
                            }
                        } else {
                            val existingOffer = myContactRequest
                            when {
                                existingOffer?.status == ContactRequestStatus.PENDING -> {
                                    OutlinedButton(
                                        onClick = { viewModel.cancelMyOffer(existingOffer.id) },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .testTag("btn_cancel_pending_offer")
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 52.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = if (isSubmitting) "Cancelling..." else "CANCEL PENDING HELP OFFER",
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                existingOffer?.status == ContactRequestStatus.ACCEPTED -> {
                                    val statusLabel = when (myContactConsent?.consentStatus) {
                                        ConsentStatus.GRANTED -> "OFFER ACCEPTED — USE CONTACT ACTIONS ABOVE"
                                        ConsentStatus.REVOKED -> "CONTACT CONSENT REVOKED BY BENEFICIARY"
                                        else -> "OFFER ACCEPTED — AWAITING SHARED CONTACT"
                                    }
                                    Button(
                                        onClick = {},
                                        enabled = false,
                                        modifier = Modifier
                                            .testTag("btn_offer_accepted_status")
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 52.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = statusLabel,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                                activeReq.moderationStatus == ModerationStatus.APPROVED &&
                                    (currentUser == null || RequestLifecyclePolicy.canHelperOfferHelp(activeReq, currentUser.id)) -> {
                                    Button(
                                        onClick = {
                                            if (currentUser == null) onNavigateToLogin() else showOfferSheet = true
                                        },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .testTag("btn_offer_help")
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 52.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                                    ) {
                                        Icon(imageVector = Icons.Default.Send, contentDescription = null, tint = Color.White)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (currentUser == null) "SIGN IN TO OFFER HELP" else "OFFER HELP",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        val req = request
        if (req == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = PrimaryForestGreen)
                } else {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_unavailable_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Request Unavailable",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = loadError ?: "Unable to load this assistance request right now. Please check your connection and try again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onNavigateBack,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Go Back")
                                }
                                Button(
                                    onClick = viewModel::refreshRequest,
                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_detail_retry")
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                // Category, Urgency & Status Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(SecondaryMint),
                            contentAlignment = Alignment.Center
                        ) {
                            CategoryIcon(category = req.category, tint = PrimaryForestGreen, modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = req.category.displayName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${req.city}, ${req.state}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    StatusBadge(status = req.assistanceStatus)
                }

                Spacer(modifier = Modifier.height(10.dp))

                UrgencyBadge(
                    tier = req.urgencyTier,
                    boostActive = req.boostActive
                )

                Spacer(modifier = Modifier.height(12.dp))

                RequestLifecycleBanner(
                    request = req,
                    isOwnRequest = isOwnRequest,
                    viewerIsAdmin = viewerIsAdmin
                )

                // Optional Rewarded Urgency Boost banner for the request owner (strictly when active, server-eligible & enabled)
                if (isOwnRequest && !isTerminal && boostEligibility?.eligible == true && adConfig.rewardedUrgencyBoostEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_urgency_boost_option"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.55f)),
                        border = BorderStroke(1.dp, PrimaryForestGreen)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.Bolt, contentDescription = null, tint = PrimaryForestGreen)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Optional Urgent Visibility Boost",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = PrimaryForestGreen
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Your request is eligible for a one-time ${boostEligibility?.durationMinutes ?: 10}-minute visibility boost within urgent requests. Completely optional.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { showBoostDialog = true },
                                modifier = Modifier.testTag("btn_open_urgency_boost_dialog"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Boost Urgent Visibility (${boostEligibility?.durationMinutes ?: 10} min)")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Outstanding Amount Spotlight Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.4f)),
                    border = BorderStroke(1.dp, PrimaryForestGreen.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column {
                                Text(
                                    text = "Outstanding Bill Amount",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = Formatters.formatInr(req.outstandingAmount),
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        color = PrimaryForestGreen
                                    )
                                )
                            }
                            VerificationBadge(status = req.verificationStatus)
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Total Bill: ${Formatters.formatInr(req.billAmount)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Due: ${Formatters.formatDate(req.dueDate)}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (req.isUrgent) StatusError else MaterialTheme.colorScheme.onSurface
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val parsedDescription = remember(req.description) {
                    BeneficiaryRelationFormat.parse(req.description)
                }

                // Institution Details & Request Timeline
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Institutional Details",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        DetailRow("Institution / Biller:", req.institutionName)
                        DetailRow("Account / Reference:", req.billReference)
                        DetailRow("Beneficiary Name:", req.beneficiaryDisplayName)
                        parsedDescription.relationSummary?.let { relation ->
                            DetailRow("On Behalf Of:", relation)
                        }
                        DetailRow("Submission Date:", Formatters.formatDate(req.createdAt))
                        if (req.amountConfirmedSoFar > 0.0) {
                            DetailRow("Confirmed So Far:", Formatters.formatInr(req.amountConfirmedSoFar))
                        }
                        if (canViewBillDocuments && (req.imageCount > 0 || req.documentReference != null)) {
                            val imgLabel = if (req.imageCount > 0) {
                                "${req.imageCount} attachment(s) (inspect below)"
                            } else {
                                "Attached (inspect below)"
                            }
                            DetailRow("Supporting Bill:", imgLabel)
                        }

                        if (isOwnRequest) {
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Moderation Review:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ModerationStatusBadge(status = req.moderationStatus)
                            }
                            DetailRow("Last Updated:", Formatters.formatDateTime(req.updatedAt))
                            req.moderatedAt?.let { moderatedTs ->
                                DetailRow("Last Reviewed:", Formatters.formatDateTime(moderatedTs))
                            }
                            req.moderationNote?.takeIf { it.isNotBlank() }?.let { note ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Moderator Feedback: $note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PrimaryForestGreen
                                )
                            }
                            if (moderationHistory.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Moderation History (${moderationHistory.size})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                moderationHistory.take(5).forEach { entry ->
                                    Text(
                                        text = "${entry.previousStatus.name} -> ${entry.decision.name} • ${Formatters.formatDateTime(entry.createdAt)}" +
                                            (entry.note?.takeIf { it.isNotBlank() }?.let { "\nNote: $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 3.dp)
                                    )
                                }
                            }
                            if (canOwnerEdit) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        viewModel.refreshOwnContactPreferences()
                                        showEditDialog = true
                                    },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("btn_edit_resubmit_request"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        when (req.moderationStatus) {
                                            ModerationStatus.NEEDS_CHANGES -> "Edit & Resubmit for Review"
                                            ModerationStatus.APPROVED -> "Edit Request & Contact Details"
                                            else -> "Edit Request Details"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Beneficiary-controlled helper bill visibility preference (strictly owner-only control)
                if (isOwnRequest) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HelperBillVisibilityCard(
                        request = req,
                        isUpdating = billVisibilityUpdating,
                        onSetVisibility = viewModel::setHelperBillVisibility
                    )
                }

                // Supporting Bill Documents (strictly hidden from helpers for non-approved/terminal states;
                // actual document access always enforces backend authorization)
                if (canViewBillDocuments && attachmentsState !is RequestDetailViewModel.AttachmentsUiState.Hidden) {
                    Spacer(modifier = Modifier.height(16.dp))
                    RequestBillDocumentsSection(
                        attachmentsState = attachmentsState,
                        canOwnerManageAttachments = canOwnerManageAttachments,
                        isBusy = attachmentActionBusy,
                        actionNotice = attachmentActionNotice,
                        onClearNotice = viewModel::clearAttachmentNotice,
                        onRefresh = viewModel::refreshAttachments,
                        onAddPreparedAttachments = viewModel::uploadAdditionalAttachments,
                        onRequestDeleteAttachment = { meta -> deleteAttachmentTarget = meta },
                        onLoadRemoteDocument = { imageId -> viewModel.downloadPrivateDocument(imageId) },
                        onLoadRemoteThumbnail = { imageId -> viewModel.downloadPrivateDocument(imageId, variant = "thumbnail") },
                        onOpenViewer = { items, index ->
                            viewerPayload = items.map { ViewerDocumentItem.fromRemote(it) } to index
                        }
                    )
                }

                // Helper's existing contact offer status & authorized one-tap contact panel
                if (!isOwnRequest && myContactRequest != null) {
                    val offer = myContactRequest!!
                    val consent = myContactConsent
                    Spacer(modifier = Modifier.height(16.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_my_help_offer_status"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, PrimaryForestGreen.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Your Help Offer (${offer.status.name})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryForestGreen
                            )
                            if (offer.introductionMessage.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Your Note: \"${offer.introductionMessage}\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (offer.status == ContactRequestStatus.ACCEPTED) {
                                Spacer(modifier = Modifier.height(10.dp))
                                HelperContactPanel(
                                    consent = consent,
                                    onUserMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    },
                                    onRefreshAccess = { viewModel.refreshAuthorizedSharedContact(offer.id) },
                                    isRefreshing = isRefreshingSharedContact,
                                    refreshError = sharedContactRefreshError
                                )
                            } else if (offer.status == ContactRequestStatus.PENDING) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Awaiting beneficiary review. No contact information is disclosed unless they accept your offer and explicitly choose which contact details to share.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (offer.status == ContactRequestStatus.REJECTED) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "The beneficiary declined this offer. No contact details were shared.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Financial Need Description
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Explanation of Need",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = parsedDescription.body,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 22.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Privacy & Safety Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = PrimaryForestGreen, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Privacy & Safety Rules",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryForestGreen
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "• Contact details are never publicly visible.\n• Beneficiary must accept before any communication happens.\n• Shyaam holds zero money. Settle directly with the official institution.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(80.dp))
            }
        }
    }

    // Optional Rewarded Urgency Boost Confirmation Dialog
    if (showBoostDialog && request != null && currentUser != null) {
        UrgencyBoostPromptDialog(
            durationMinutes = boostEligibility?.durationMinutes ?: 10,
            onWatchAdForBoost = {
                showBoostDialog = false
                if (activity != null) {
                    adManager.showRewardedUrgencyBoost(
                        activity = activity,
                        userId = currentUser.id,
                        requestId = request!!.id,
                        onCompletedAwaitingServerVerification = {
                            scope.launch {
                                snackbarHostState.showSnackbar("Ad completed. Verifying boost server-side...")
                                viewModel.refreshRequest()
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

    // OFFER HELP Bottom Sheet
    if (showOfferSheet && request != null) {
        val req = request!!
        ModalBottomSheet(
            onDismissRequest = { showOfferSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Text(
                    text = "Offer Help to ${req.beneficiaryDisplayName}",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "You are offering to assist with the outstanding bill of ${Formatters.formatInr(req.outstandingAmount)} for ${req.institutionName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(14.dp))

                Card(
                    colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Important Consent & Safety Notice:",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, color = PrimaryForestGreen)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "1. Your offer will be sent to the beneficiary for review.\n2. Accepting an offer does not automatically reveal contact details.\n3. The beneficiary explicitly chooses which contact methods (WhatsApp, Email, Instagram, or Facebook) to share with you.",
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val trimmedIntro = introMessage.trim()
                val introTooLong = trimmedIntro.length > 1000

                OutlinedTextField(
                    value = introMessage,
                    onValueChange = { if (it.length <= 1000) introMessage = it },
                    label = { Text("Short Introductory Note (Optional)") },
                    placeholder = { Text("e.g. Namaste, I would like to help settle this bill directly.") },
                    supportingText = {
                        Text(
                            if (introTooLong) "Keep your note under 1000 characters."
                            else "Optional (${trimmedIntro.length}/1000). You can send your offer with or without a message."
                        )
                    },
                    isError = introTooLong,
                    modifier = Modifier.fillMaxWidth().testTag("input_offer_intro"),
                    minLines = 2,
                    maxLines = 4
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        viewModel.offerHelp(trimmedIntro)
                        showOfferSheet = false
                    },
                    enabled = !isSubmitting && !introTooLong,
                    modifier = Modifier
                        .testTag("btn_confirm_offer_help")
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                ) {
                    Text(if (isSubmitting) "Submitting Offer..." else "Send Offer of Help", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Safety Report Dialog
    if (showReportDialog && request != null) {
        var reportDesc by remember { mutableStateOf("") }
        var reportCategory by remember { mutableStateOf(ReportCategory.DUPLICATE_BILL) }

        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report Concern") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select reason for reporting this request:", style = MaterialTheme.typography.bodySmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReportCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = reportCategory == cat,
                                onClick = { reportCategory = cat },
                                label = { Text(cat.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reportDesc,
                        onValueChange = { reportDesc = it },
                        label = { Text("Description of suspicious activity (min. 10 chars)") },
                        supportingText = if (reportDesc.isNotBlank() && reportDesc.trim().length < 10) {
                            { Text("Please enter at least 10 characters (${reportDesc.trim().length}/10).") }
                        } else null,
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (reportDesc.trim().length >= 10) {
                            viewModel.reportRequest(reportCategory, reportDesc.trim()) {
                                showReportDialog = false
                            }
                        }
                    },
                    enabled = reportDesc.trim().length >= 10
                ) {
                    Text("Submit Report")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Edit & Resubmit Own Request Dialog (permitted while request is non-terminal, including APPROVED requests)
    if (showEditDialog && request != null && canOwnerEdit) {
        val currentReq = request!!
        var editInstitution by remember(currentReq.id) { mutableStateOf(currentReq.institutionName) }
        var editOutstanding by remember(currentReq.id) { mutableStateOf(currentReq.outstandingAmount.toInt().toString()) }
        var changeDueDate by remember(currentReq.id) { mutableStateOf(false) }
        val initialDaysEstimate = ((currentReq.dueDate - System.currentTimeMillis() + 43_200_000L) / 86_400_000L)
            .coerceIn(0L, 365L)
        var editDueDays by remember(currentReq.id) { mutableStateOf(initialDaysEstimate.toString()) }
        var editCity by remember(currentReq.id) { mutableStateOf(currentReq.city) }
        var editState by remember(currentReq.id) { mutableStateOf(currentReq.state) }
        var editDescription by remember(currentReq.id) { mutableStateOf(currentReq.description) }
        var editVisibility by remember(currentReq.id) { mutableStateOf(currentReq.publicVisibility) }

        var editWhatsapp by remember(currentReq.id, ownContactPreferences) {
            mutableStateOf(ownContactPreferences?.whatsappNumber.orEmpty())
        }
        var editAltEmail by remember(currentReq.id, ownContactPreferences) {
            mutableStateOf(ownContactPreferences?.alternativeEmail.orEmpty())
        }
        var editInstagram by remember(currentReq.id, ownContactPreferences) {
            mutableStateOf(ownContactPreferences?.instagramUrl.orEmpty())
        }
        var editFacebook by remember(currentReq.id, ownContactPreferences) {
            mutableStateOf(ownContactPreferences?.facebookUrl.orEmpty())
        }
        var contactFieldsEdited by remember(currentReq.id) { mutableStateOf(false) }
        var editValidationError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isSubmitting) showEditDialog = false },
            title = {
                Text(
                    when (currentReq.moderationStatus) {
                        ModerationStatus.NEEDS_CHANGES -> "Edit & Resubmit Request"
                        ModerationStatus.APPROVED -> "Edit Request & Contact Details"
                        else -> "Edit Request Details"
                    }
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (currentReq.moderationStatus == ModerationStatus.APPROVED) {
                            "Updating description, city/state, or private contact details keeps your request live. Changing institution, outstanding amount, or due date triggers a quick moderation re-review."
                        } else {
                            "Update bill or private contact details below. Supporting bill attachments can be managed in the Supporting Bill Documents section."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editInstitution,
                        onValueChange = { editInstitution = it; editValidationError = null },
                        label = { Text("Institution / Biller") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_institution")
                    )
                    OutlinedTextField(
                        value = editOutstanding,
                        onValueChange = { editOutstanding = it; editValidationError = null },
                        label = { Text("Outstanding (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_outstanding")
                    )
                    // Due Date Preservation: exact timestamp preserved unless user explicitly opts to change it
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Current Due Date: ${Formatters.formatDateTime(currentReq.dueDate)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = changeDueDate,
                                    onCheckedChange = { checked ->
                                        changeDueDate = checked
                                        editValidationError = null
                                    },
                                    modifier = Modifier.testTag("checkbox_edit_change_due_date")
                                )
                                Text(
                                    text = if (changeDueDate) "Set new due date" else "Keep exact due date unchanged",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (changeDueDate) {
                                OutlinedTextField(
                                    value = editDueDays,
                                    onValueChange = { editDueDays = it; editValidationError = null },
                                    label = { Text("New due within (days from now)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("input_edit_due_days")
                                )
                                val previewDays = editDueDays.toLongOrNull()
                                if (previewDays != null && previewDays in 0L..365L) {
                                    val previewTs = System.currentTimeMillis() + previewDays * 86_400_000L
                                    Text(
                                        text = "New Due Date Preview: ${Formatters.formatDateTime(previewTs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PrimaryForestGreen
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editCity,
                            onValueChange = { editCity = it; editValidationError = null },
                            label = { Text("City") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = editState,
                            onValueChange = { editState = it; editValidationError = null },
                            label = { Text("State") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { editDescription = it; editValidationError = null },
                        label = { Text("Explanation of Need (min. 15 chars)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_description")
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PublicVisibility.entries.forEach { vis ->
                            FilterChip(
                                selected = editVisibility == vis,
                                onClick = { editVisibility = vis },
                                label = { Text(vis.name.replace('_', ' '), fontSize = 11.sp) }
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Private Contact Preferences (Consent-Gated)",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = PrimaryForestGreen
                    )
                    if (isLoadingOwnContactPrefs && ownContactPreferences == null) {
                        Text(
                            text = "Loading saved private contact preferences...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = editWhatsapp,
                        onValueChange = { editWhatsapp = it; contactFieldsEdited = true; editValidationError = null },
                        label = { Text("WhatsApp (+country code)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_contact_whatsapp")
                    )
                    OutlinedTextField(
                        value = editAltEmail,
                        onValueChange = { editAltEmail = it; contactFieldsEdited = true; editValidationError = null },
                        label = { Text("Alternative Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_contact_email")
                    )
                    OutlinedTextField(
                        value = editInstagram,
                        onValueChange = { editInstagram = it; contactFieldsEdited = true; editValidationError = null },
                        label = { Text("Instagram (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_contact_instagram")
                    )
                    OutlinedTextField(
                        value = editFacebook,
                        onValueChange = { editFacebook = it; contactFieldsEdited = true; editValidationError = null },
                        label = { Text("Facebook (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_edit_contact_facebook")
                    )

                    if (editValidationError != null) {
                        Text(
                            text = editValidationError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSubmitting,
                    onClick = {
                        val amt = editOutstanding.toDoubleOrNull() ?: 0.0
                        val days = if (changeDueDate) editDueDays.toLongOrNull() else null
                        val updatedDueDateMs = if (changeDueDate && days != null) {
                            System.currentTimeMillis() + (days * 86_400_000L)
                        } else {
                            null
                        }
                        val hasAnyContactInput = editWhatsapp.isNotBlank() ||
                            editAltEmail.isNotBlank() ||
                            editInstagram.isNotBlank() ||
                            editFacebook.isNotBlank()
                        val validatedPrefs: RequestContactPreferences? =
                            if (contactFieldsEdited || ownContactPreferences != null || hasAnyContactInput) {
                                val res = ContactActionHelper.validatePreferredContactDetails(
                                    whatsappRaw = editWhatsapp,
                                    alternativeEmailRaw = editAltEmail,
                                    instagramRaw = editInstagram,
                                    facebookRaw = editFacebook
                                )
                                if (res.isFailure) {
                                    editValidationError = res.exceptionOrNull()?.message
                                        ?: "Provide a valid WhatsApp number or alternative email."
                                    return@Button
                                }
                                res.getOrNull()
                            } else {
                                null
                            }
                        when {
                            editInstitution.trim().length < 2 ->
                                editValidationError = "Institution name must be at least 2 characters."
                            amt <= 0.0 || amt > currentReq.billAmount ->
                                editValidationError = "Outstanding amount must be between ₹1 and total bill (${Formatters.formatInr(currentReq.billAmount)})."
                            changeDueDate && (days == null || days !in 0L..365L) ->
                                editValidationError = "Due days must be between 0 and 365."
                            editCity.isBlank() || editState.isBlank() ->
                                editValidationError = "City and state are required."
                            editDescription.trim().length < 15 ->
                                editValidationError = "Description must be at least 15 characters."
                            else -> {
                                viewModel.updateOwnRequestDetails(
                                    institutionName = editInstitution,
                                    outstandingAmount = amt,
                                    updatedDueDateMs = updatedDueDateMs,
                                    city = editCity,
                                    state = editState,
                                    description = editDescription,
                                    publicVisibility = editVisibility,
                                    contactPreferences = validatedPrefs
                                ) {
                                    showEditDialog = false
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                    modifier = Modifier.testTag("btn_confirm_edit_request")
                ) {
                    Text(if (isSubmitting) "Saving..." else "Save Changes")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSubmitting,
                    onClick = { showEditDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirm Deletion of Own Bill Attachment
    val targetToDelete = deleteAttachmentTarget
    if (targetToDelete != null && canOwnerManageAttachments) {
        AlertDialog(
            onDismissRequest = { deleteAttachmentTarget = null },
            title = { Text("Remove Bill Attachment?") },
            text = {
                Text(
                    text = "Remove \"${targetToDelete.filename}\" from this assistance request? You can upload a replacement while the request remains editable.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAttachment(targetToDelete.id)
                        deleteAttachmentTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("btn_confirm_delete_attachment")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteAttachmentTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Full-screen View-Only Bill Document Viewer (images with zoom/pan + native PdfRenderer PDFs)
    val activeViewer = viewerPayload
    if (activeViewer != null) {
        BillDocumentViewerDialog(
            documents = activeViewer.first,
            initialIndex = activeViewer.second,
            onDismiss = { viewerPayload = null },
            onLoadRemoteDocument = { doc -> viewModel.downloadPrivateDocument(doc.id) }
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
    }
}
