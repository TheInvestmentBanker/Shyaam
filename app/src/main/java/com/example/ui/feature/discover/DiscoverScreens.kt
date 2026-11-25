package com.example.ui.feature.discover

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.ads.FeedAdPlacer
import com.example.ads.FeedSlot
import com.example.ads.ShyaamNativeAdCard
import com.example.ads.UrgencyBoostPromptDialog
import com.example.data.remote.DocumentUploadHelper
import com.example.data.remote.PreparedDocument
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ReportCategory
import com.example.domain.model.UrgencyTier
import com.example.domain.model.User
import com.example.ui.components.AssistanceCard
import com.example.ui.components.CategoryChip
import com.example.ui.components.CategoryIcon
import com.example.ui.components.ModerationStatusBadge
import com.example.ui.components.StatusBadge
import com.example.ui.components.UrgencyBadge
import com.example.ui.components.VerificationBadge
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusError
import com.example.ui.viewmodels.DiscoverViewModel
import com.example.ui.viewmodels.RequestDetailViewModel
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
    val isLoading by viewModel.isLoading.collectAsState()
    val loadError by viewModel.loadError.collectAsState()
    val offerResult by viewModel.offerHelpResult.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val boostEligibility by viewModel.boostEligibility.collectAsState()
    val adConfig by adManager.remoteConfig.collectAsState()

    val context = LocalContext.current
    val activity = context as? Activity
    var showOfferSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var showBoostDialog by remember { mutableStateOf(false) }
    var introMessage by remember { mutableStateOf("Namaste, I would like to help settle this bill directly.") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val additionalImagesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(DocumentUploadHelper.MAX_IMAGES_PER_REQUEST)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val prepared = mutableListOf<PreparedDocument>()
            var firstErr: String? = null
            for (uri in uris) {
                DocumentUploadHelper.prepareFromUri(context, uri)
                    .onSuccess { prepared.add(it) }
                    .onFailure { err -> if (firstErr == null) firstErr = err.message }
            }
            if (prepared.isNotEmpty()) {
                viewModel.uploadAdditionalImages(prepared)
            } else if (firstErr != null) {
                scope.launch { snackbarHostState.showSnackbar(firstErr!!) }
            }
        }
    }

    // Suppress disruptive ads whenever user is submitting an offer or filing a safety report
    DisposableEffect(showOfferSheet, showReportDialog) {
        adManager.setProtectedFlowActive(showOfferSheet || showReportDialog)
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

    val isOwnRequest = currentUser != null && request?.beneficiaryId == currentUser.id
    val isClosed = request?.assistanceStatus in setOf(
        AssistanceStatus.CLOSED,
        AssistanceStatus.WITHDRAWN,
        AssistanceStatus.MUTUALLY_CONFIRMED,
        AssistanceStatus.DOCUMENTED
    )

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
            if (request != null && !isClosed) {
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
                            Button(
                                onClick = {
                                    if (currentUser == null) onNavigateToLogin() else showOfferSheet = true
                                },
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

                // Optional Rewarded Urgency Boost banner for the request owner (strictly when server-eligible & feature enabled)
                if (isOwnRequest && boostEligibility?.eligible == true && adConfig.rewardedUrgencyBoostEnabled) {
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

                // Institution Details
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
                        DetailRow("Submission Date:", Formatters.formatDate(req.createdAt))
                        if (req.imageCount > 0 || req.documentReference != null) {
                            val imgLabel = if (req.imageCount > 0) {
                                "${req.imageCount} / ${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST} private bill image(s) (moderator review only)"
                            } else {
                                "Attached (private, moderator review only)"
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
                            req.moderationNote?.takeIf { it.isNotBlank() }?.let { note ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Moderator Note: $note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!isClosed && req.imageCount < DocumentUploadHelper.MAX_IMAGES_PER_REQUEST) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        additionalImagesPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("btn_detail_add_bill_images"),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Attach Bill Images (${req.imageCount}/${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST})")
                                }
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
                            text = req.description,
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
                            text = "1. Your offer will be sent to the beneficiary for review.\n2. No contact info is disclosed until they explicitly accept.\n3. The beneficiary decides whether to share WhatsApp, Phone, or Email.",
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = introMessage,
                    onValueChange = { introMessage = it },
                    label = { Text("Introductory Note (Optional)") },
                    modifier = Modifier.fillMaxWidth().testTag("input_offer_intro"),
                    minLines = 2,
                    maxLines = 4
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        viewModel.offerHelp(introMessage)
                        showOfferSheet = false
                    },
                    enabled = !isSubmitting,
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
                        label = { Text("Description of suspicious activity") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (reportDesc.trim().length >= 5) {
                            viewModel.reportRequest(reportCategory, reportDesc.trim()) {
                                showReportDialog = false
                            }
                        }
                    },
                    enabled = reportDesc.trim().length >= 5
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
