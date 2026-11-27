package com.example.ui.feature.admin

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.data.remote.AdminAdsConfigPatchBody
import com.example.domain.model.AccountStatus
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.ModerationDecisionRecord
import com.example.domain.model.ModerationStatus
import com.example.ui.components.BillDocumentViewerDialog
import com.example.ui.components.ModerationStatusBadge
import com.example.ui.components.ViewerDocumentItem
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodels.AdminDashboardViewModel
import com.example.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    viewModel: AdminDashboardViewModel,
    adManager: AdManager,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val metrics by viewModel.metrics.collectAsState()
    val requests by viewModel.requests.collectAsState()
    val users by viewModel.users.collectAsState()
    val reports by viewModel.reports.collectAsState()
    val auditEvents by viewModel.auditEvents.collectAsState()
    val adsConfig by viewModel.adsConfig.collectAsState()
    val selectedModerationFilter by viewModel.selectedModerationFilter.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val documentViewerState by viewModel.documentViewerState.collectAsState()

    var moderationDialogTarget by remember { mutableStateOf<Pair<AssistanceRequest, ModerationStatus>?>(null) }
    var moderationHistoryTarget by remember { mutableStateOf<AssistanceRequest?>(null) }

    // Protected admin session: never show disruptive ads inside moderation console
    DisposableEffect(Unit) {
        adManager.setProtectedFlowActive(true)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    val tabs = listOf("Overview", "Requests", "Users", "Reports", "Audit Log", "Ad Config")

    Scaffold(
        modifier = modifier.testTag("admin_dashboard_screen"),
        topBar = {
            TopAppBar(
                title = { Text("Administration Console") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refreshAll) {
                        Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh admin data")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = null,
                        tint = PrimaryForestGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Server-Verified RBAC Administration • All actions are audit-logged",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, color = PrimaryForestGreen)
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = PrimaryForestGreen)
            }

            if (errorMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 16.dp,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = PrimaryForestGreen
                    )
                }
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = (selectedTab == idx),
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == idx) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                when (selectedTab) {
                    // TAB 0: OVERVIEW
                    0 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item {
                                Text(
                                    text = "Live Platform Telemetry",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AdminStatBox("Total Users", "${metrics.totalUsers}", modifier = Modifier.weight(1f))
                                    AdminStatBox("Total Requests", "${metrics.totalRequests}", modifier = Modifier.weight(1f))
                                }
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AdminStatBox("Pending Review", "${metrics.pendingVerificationRequests}", color = StatusWarning, modifier = Modifier.weight(1f))
                                    AdminStatBox("Confirmed", "${metrics.mutuallyConfirmedAssistance}", color = StatusSuccess, modifier = Modifier.weight(1f))
                                }
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AdminStatBox("Open Reports", "${metrics.pendingReports}", color = if (metrics.pendingReports > 0) StatusError else StatusSuccess, modifier = Modifier.weight(1f))
                                    AdminStatBox("Active Boosts", "${metrics.activeUrgencyBoosts}", color = PrimaryForestGreen, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // TAB 1: ASSISTANCE REQUESTS HUMAN MODERATION QUEUE
                    1 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text(
                                    text = "Moderation Queue (${requests.size})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = selectedModerationFilter == null,
                                        onClick = { viewModel.setModerationFilter(null) },
                                        label = { Text("All", fontSize = 12.sp) },
                                        modifier = Modifier.testTag("chip_admin_filter_all")
                                    )
                                    ModerationStatus.entries.forEach { status ->
                                        FilterChip(
                                            selected = selectedModerationFilter == status,
                                            onClick = { viewModel.setModerationFilter(status) },
                                            label = { Text(status.label, fontSize = 12.sp) },
                                            modifier = Modifier.testTag("chip_admin_filter_${status.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                            items(requests, key = { it.id }) { req ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${req.institutionName} • ${Formatters.formatInr(req.outstandingAmount)}",
                                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                                )
                                                Text(
                                                    text = "Ref: ${req.billReference} • ${req.city}, ${req.state} • ${req.urgencyTier.label}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "Bill images attached: ${req.imageCount}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PrimaryForestGreen
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            ModerationStatusBadge(status = req.moderationStatus)
                                        }

                                        req.moderationNote?.takeIf { it.isNotBlank() }?.let { note ->
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "Last note: $note",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { moderationHistoryTarget = req },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("btn_admin_history_${req.id}"),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Icon(imageVector = Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("History", fontSize = 12.sp)
                                            }
                                            val docCount = req.imageCount.coerceAtLeast(req.images.size)
                                            if (docCount > 0 || req.documentReference != null) {
                                                OutlinedButton(
                                                    onClick = { viewModel.openAdminDocumentViewer(req) },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("btn_admin_inspect_images_${req.id}"),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Icon(imageVector = Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = if (docCount > 0) "Documents ($docCount)" else "Inspect Docs",
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (req.moderationStatus != ModerationStatus.APPROVED) {
                                                Button(
                                                    onClick = {
                                                        viewModel.moderateRequestDecision(
                                                            req.id,
                                                            ModerationStatus.APPROVED,
                                                            "Approved after bill review."
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Approve", fontSize = 11.sp)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = { moderationDialogTarget = req to ModerationStatus.NEEDS_CHANGES },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Icon(imageVector = Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Changes", fontSize = 11.sp)
                                            }
                                            if (req.moderationStatus != ModerationStatus.REJECTED) {
                                                OutlinedButton(
                                                    onClick = { moderationDialogTarget = req to ModerationStatus.REJECTED },
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Reject", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // TAB 2: USERS
                    2 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text(
                                    text = "Registered Users (${users.size})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            items(users, key = { it.id }) { user ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(text = user.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                            Text(
                                                text = "${user.email} • ${user.city}, ${user.state}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "Status: ${user.accountStatus.name} • Roles: ${user.userRoles.joinToString { it.name }}",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                        val nextStatus = if (user.accountStatus == AccountStatus.ACTIVE) AccountStatus.SUSPENDED else AccountStatus.ACTIVE
                                        OutlinedButton(
                                            onClick = { viewModel.setUserStatus(user.id, nextStatus) },
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = if (user.accountStatus == AccountStatus.ACTIVE) "Suspend" else "Restore",
                                                color = if (user.accountStatus == AccountStatus.ACTIVE) MaterialTheme.colorScheme.error else StatusSuccess,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // TAB 3: REPORTS
                    3 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text(
                                    text = "Safety & Abuse Reports (${reports.size})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            if (reports.isEmpty()) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Text("No safety reports filed.", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            } else {
                                items(reports, key = { it.id }) { rep ->
                                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = rep.reportCategory.label,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                )
                                                Text(text = rep.status, style = MaterialTheme.typography.labelSmall)
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            if (rep.reporterName.isNotBlank() || rep.reportedName.isNotBlank()) {
                                                Text(
                                                    text = "Reporter: ${rep.reporterName.ifBlank { rep.reporterId.take(8) }} → Reported: ${rep.reportedName.ifBlank { rep.reportedUserId.take(8) }}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PrimaryForestGreen
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                            }
                                            rep.assistanceRequestId?.takeIf { it.isNotBlank() }?.let { reqId ->
                                                Text(
                                                    text = "Linked Request: #${reqId.take(8)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                            }
                                            Text(text = rep.description, style = MaterialTheme.typography.bodySmall)
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = "Filed: ${Formatters.formatDateTime(rep.createdAt)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (rep.status == "PENDING_REVIEW" || rep.status == "INVESTIGATING") {
                                                Spacer(modifier = Modifier.height(10.dp))
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (rep.status == "PENDING_REVIEW") {
                                                        OutlinedButton(
                                                            onClick = { viewModel.resolveReport(rep.id, "INVESTIGATING") },
                                                            modifier = Modifier.weight(1f),
                                                            shape = RoundedCornerShape(8.dp)
                                                        ) {
                                                            Text("Investigate", fontSize = 11.sp)
                                                        }
                                                    }
                                                    Button(
                                                        onClick = { viewModel.resolveReport(rep.id, "RESOLVED") },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                                                    ) {
                                                        Text("Resolve", fontSize = 11.sp)
                                                    }
                                                    OutlinedButton(
                                                        onClick = { viewModel.resolveReport(rep.id, "DISMISSED") },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(8.dp)
                                                    ) {
                                                        Text("Dismiss", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // TAB 4: IMMUTABLE AUDIT LOG
                    4 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                Text(
                                    text = "Server Audit Log (${auditEvents.size})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            items(auditEvents, key = { it.id }) { event ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = event.eventType.label,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = PrimaryForestGreen)
                                            )
                                            Text(
                                                text = Formatters.formatDateTime(event.timestamp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = event.rawEventType,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(text = event.description, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = "Actor: ${event.actorName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // TAB 5: REMOTE AD FEATURE FLAGS
                    5 -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Text(
                                    text = "Remote Ad & Feature Flag Controls",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "Enable Live AdMob units only after AdMob app review is approved. Keep Rewarded Urgency Boost OFF until policy review is complete.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "Live Production Ad Units",
                                    subtitle = "OFF = Google official test ad unit IDs served safely.",
                                    checked = adsConfig.liveAdsEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(liveAdsEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "Rewarded Urgency Boost (SSV)",
                                    subtitle = "Optional 10-min boost for urgent requests. Disabled by default until reviewed.",
                                    checked = adsConfig.rewardedUrgencyBoostEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(rewardedUrgencyBoostEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "Native Feed Ads (1 per 7 organic cards)",
                                    subtitle = "Shyaam_Feed_Native inside Home & Discover.",
                                    checked = adsConfig.nativeFeedEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(nativeFeedEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "Leaderboard & Home Banner Ads",
                                    subtitle = "Shyaam_Leaderboard_Banner reserved slot.",
                                    checked = adsConfig.bannerEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(bannerEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "Interstitial Ads (5-min cooldown)",
                                    subtitle = "Shyaam_Interstitial on ~1/10 tab switches & ordinary settings.",
                                    checked = adsConfig.interstitialEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(interstitialEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                            item {
                                AdFlagSwitchCard(
                                    title = "App Open Ads (1 per 240 min)",
                                    subtitle = "Shyaam_App_Open on foreground return.",
                                    checked = adsConfig.appOpenEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleRemoteAdFlag(AdminAdsConfigPatchBody(appOpenEnabled = checked)) {
                                            adManager.updateRemoteConfig(it)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Moderation Note Dialog for Needs Changes / Reject
    if (moderationDialogTarget != null) {
        val (targetReq, decision) = moderationDialogTarget!!
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { moderationDialogTarget = null },
            title = {
                Text(
                    if (decision == ModerationStatus.NEEDS_CHANGES) "Request Changes"
                    else "Reject Assistance Request"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Provide clear feedback for ${targetReq.institutionName} (shown privately to the beneficiary):",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Moderator Note") },
                        placeholder = { Text("e.g. Please attach a clearer bill photo showing the due date.") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.moderateRequestDecision(targetReq.id, decision, note.trim())
                        moderationDialogTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (decision == ModerationStatus.REJECTED) MaterialTheme.colorScheme.error else PrimaryForestGreen
                    )
                ) {
                    Text("Submit Decision")
                }
            },
            dismissButton = {
                TextButton(onClick = { moderationDialogTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Private Bill Document Inspection (authenticated admin-only zoomable image & PDF viewer)
    when (val viewerState = documentViewerState) {
        is AdminDashboardViewModel.AdminDocumentViewerState.Closed -> Unit

        is AdminDashboardViewModel.AdminDocumentViewerState.LoadingList -> {
            AlertDialog(
                onDismissRequest = { viewModel.closeAdminDocumentViewer() },
                title = { Text("Loading Private Documents") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = PrimaryForestGreen,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp
                        )
                        Text(
                            text = "Fetching authorized bill attachments for ${viewerState.request.institutionName}...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.closeAdminDocumentViewer() }) { Text("Cancel") }
                }
            )
        }

        is AdminDashboardViewModel.AdminDocumentViewerState.Empty -> {
            AlertDialog(
                onDismissRequest = { viewModel.closeAdminDocumentViewer() },
                title = { Text("No Bill Documents") },
                text = {
                    Text(
                        text = viewerState.message,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.closeAdminDocumentViewer() }) { Text("Close") }
                }
            )
        }

        is AdminDashboardViewModel.AdminDocumentViewerState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.closeAdminDocumentViewer() },
                title = { Text("Documents Unavailable") },
                text = {
                    Text(
                        text = viewerState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.openAdminDocumentViewer(viewerState.request) },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                    ) {
                        Text("Retry")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.closeAdminDocumentViewer() }) { Text("Close") }
                }
            )
        }

        is AdminDashboardViewModel.AdminDocumentViewerState.Ready -> {
            val viewerDocs = remember(viewerState.items) {
                viewerState.items.map { ViewerDocumentItem.fromRemote(it) }
            }
            BillDocumentViewerDialog(
                documents = viewerDocs,
                initialIndex = 0,
                onDismiss = { viewModel.closeAdminDocumentViewer() },
                onLoadRemoteDocument = { doc ->
                    viewModel.loadPrivateDocument(viewerState.request.id, doc.id)
                }
            )
        }
    }

    // Moderation History Dialog (GET /v1/admin/requests/{id}/moderation-history)
    if (moderationHistoryTarget != null) {
        val targetReq = moderationHistoryTarget!!
        var historyItems by remember(targetReq.id) { mutableStateOf<List<ModerationDecisionRecord>>(emptyList()) }
        var historyLoading by remember(targetReq.id) { mutableStateOf(true) }
        var historyError by remember(targetReq.id) { mutableStateOf<String?>(null) }

        LaunchedEffect(targetReq.id) {
            historyLoading = true
            historyError = null
            viewModel.loadModerationHistory(targetReq.id) { res ->
                res.onSuccess { historyItems = it }
                    .onFailure { err -> historyError = err.message ?: "Could not load moderation history." }
                historyLoading = false
            }
        }

        AlertDialog(
            onDismissRequest = { moderationHistoryTarget = null },
            title = { Text("Moderation History") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${targetReq.institutionName} (${targetReq.billReference})",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    when {
                        historyLoading -> Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = PrimaryForestGreen, modifier = Modifier.size(24.dp))
                        }
                        historyError != null -> Text(
                            text = historyError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        historyItems.isEmpty() -> Text(
                            text = "No moderation decisions recorded yet for this request.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 280.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(historyItems, key = { it.id }) { entry ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = "${entry.previousStatus.label} → ${entry.decision.label}",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    color = PrimaryForestGreen
                                                )
                                            )
                                            Text(
                                                text = "Moderator: ${entry.adminName} • ${Formatters.formatDateTime(entry.createdAt)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            entry.note?.takeIf { it.isNotBlank() }?.let { note ->
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(text = note, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moderationHistoryTarget = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun AdFlagSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
fun AdminStatBox(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    color: Color = PrimaryForestGreen
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = color))
        }
    }
}
