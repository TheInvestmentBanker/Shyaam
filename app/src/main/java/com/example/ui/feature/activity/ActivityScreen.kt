package com.example.ui.feature.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.CommunicationChannel
import com.example.domain.model.ConfirmationStatus
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ContactRequest
import com.example.domain.model.ContactRequestStatus
import com.example.ui.components.ModerationStatusBadge
import com.example.ui.components.SafetyBanner
import com.example.ui.theme.PrimaryActionGreen
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.PrimaryNaturalGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SoftBorder
import com.example.ui.theme.SoftMint
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodels.ActivityViewModel
import com.example.util.Formatters
import kotlinx.coroutines.launch

@Composable
fun ActivityScreen(
    viewModel: ActivityViewModel,
    isSignedIn: Boolean,
    onNavigateToLogin: () -> Unit,
    onNavigateToRequestDetail: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.preferences.collectAsState()
    val receivedRequests by viewModel.receivedContactRequests.collectAsState()
    val sentRequests by viewModel.sentContactRequests.collectAsState()
    val consentsByContactId by viewModel.consentsByContactRequestId.collectAsState()
    val mySubmittedRequests by viewModel.mySubmittedRequests.collectAsState()
    val notifications by viewModel.notifications.collectAsState()
    val records by viewModel.allRecords.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val refreshError by viewModel.refreshError.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    if (!isSignedIn) {
        Box(
            modifier = modifier
                .testTag("activity_signed_out_view")
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SoftBorder)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.VolunteerActivism,
                        contentDescription = null,
                        tint = PrimaryForestGreen,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Sign in to manage Activity",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = PrimaryNaturalGreen
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Track your sent help offers, grant or revoke contact consent, confirm direct bill settlements, and read notifications.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SecondaryText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onNavigateToLogin,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryActionGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn_activity_sign_in")
                    ) {
                        Icon(imageVector = Icons.Default.Login, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign In", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var contactSubTab by remember { mutableIntStateOf(0) } // 0: Received, 1: Sent
    var acceptDialogTarget by remember { mutableStateOf<ContactRequest?>(null) }
    var reportAssistanceTarget by remember { mutableStateOf<ContactRequest?>(null) }

    data class ActivityTabItem(
        val title: String,
        val icon: ImageVector,
        val badgeCount: Int
    )

    val pendingTotal = receivedRequests.count { it.status == ContactRequestStatus.PENDING } +
        sentRequests.count { it.status == ContactRequestStatus.PENDING }
    val unreadNotifsCount = notifications.count { !it.isRead }

    val tabItems = listOf(
        ActivityTabItem("Contact Requests", Icons.Default.Mail, pendingTotal),
        ActivityTabItem("My Requests", Icons.Default.Description, mySubmittedRequests.size),
        ActivityTabItem("Assistance Status", Icons.Default.VolunteerActivism, records.size),
        ActivityTabItem("Notifications", Icons.Default.Notifications, unreadNotifsCount)
    )

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .testTag("activity_screen")
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Activity & Privacy Center",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = PrimaryNaturalGreen
                    )
                    Text(
                        text = "Manage consent-gated contacts, track moderation review, and confirm settlements.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryText
                    )
                }
                IconButton(
                    onClick = viewModel::refreshAll,
                    modifier = Modifier.testTag("btn_activity_refresh")
                ) {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh activity", tint = PrimaryForestGreen)
                }
            }

            if (isRefreshing) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = PrimaryActionGreen)
            }

            if (refreshError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = refreshError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::refreshAll) { Text("Retry") }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, SoftBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    edgePadding = 8.dp,
                    containerColor = Color.Transparent,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = PrimaryActionGreen,
                            height = 3.dp
                        )
                    },
                    divider = {}
                ) {
                    tabItems.forEachIndexed { index, item ->
                        val isSelected = selectedTab == index
                        Tab(
                            selected = isSelected,
                            onClick = { selectedTab = index },
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (isSelected) PrimaryActionGreen else SecondaryText
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = item.title,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) PrimaryNaturalGreen else SecondaryText,
                                        fontSize = 13.sp,
                                        maxLines = 1
                                    )
                                    if (item.badgeCount > 0) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isSelected) PrimaryActionGreen else SoftMint
                                        ) {
                                            Text(
                                                text = "${item.badgeCount}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 10.sp,
                                                    color = if (isSelected) Color.White else PrimaryNaturalGreen
                                                ),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                // TAB 0: UNIFIED CONTACT REQUESTS (Received & Sent)
                0 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = contactSubTab == 0,
                            onClick = { contactSubTab = 0 },
                            label = { Text("Received (${receivedRequests.size})") },
                            modifier = Modifier.testTag("chip_contacts_received")
                        )
                        FilterChip(
                            selected = contactSubTab == 1,
                            onClick = { contactSubTab = 1 },
                            label = { Text("Sent (${sentRequests.size})") },
                            modifier = Modifier.testTag("chip_contacts_sent")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val isViewingSent = (contactSubTab == 1)
                    val requests = if (isViewingSent) sentRequests else receivedRequests

                    if (requests.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isViewingSent) "You haven't sent any help offers yet." else "No contact offers received yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item { SafetyBanner() }
                            items(requests, key = { it.id }) { cr ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("cr_card_${cr.id}"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isViewingSent) "Offer for Request #${cr.assistanceRequestId.take(8)}" else "Offer from ${cr.donorName} (${cr.donorCity})",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            ContactStatusBadge(status = cr.status)
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Intro Note: \"${cr.introductionMessage}\"",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Created: ${Formatters.formatDateTime(cr.createdAt)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        if (!isViewingSent && cr.status == ContactRequestStatus.PENDING) {
                                            Spacer(modifier = Modifier.height(14.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { viewModel.rejectContactRequest(cr.id) },
                                                    modifier = Modifier.weight(1f),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text("Decline", color = MaterialTheme.colorScheme.error)
                                                }
                                                Button(
                                                    onClick = { acceptDialogTarget = cr },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text("Accept & Share")
                                                }
                                            }
                                        }

                                        if (isViewingSent && cr.status == ContactRequestStatus.PENDING) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            OutlinedButton(
                                                onClick = { viewModel.cancelContactRequest(cr.id) },
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text("Cancel Offer", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                            }
                                        }

                                        if (cr.status == ContactRequestStatus.ACCEPTED) {
                                            val consent = consentsByContactId[cr.id]
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Surface(
                                                color = if (consent?.consentStatus == ConsentStatus.REVOKED) {
                                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                                } else {
                                                    SecondaryMint.copy(alpha = 0.5f)
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    if (consent?.consentStatus == ConsentStatus.REVOKED) {
                                                        Text(
                                                            text = "Contact Consent Revoked",
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.error
                                                            )
                                                        )
                                                        Text(
                                                            text = "Shared contact details are no longer available.",
                                                            style = MaterialTheme.typography.bodySmall
                                                        )
                                                    } else {
                                                        Text(
                                                            text = "✓ Connection Established with Mutual Consent",
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontWeight = FontWeight.Bold,
                                                                color = PrimaryForestGreen
                                                            )
                                                        )
                                                        if (consent != null && consent.selectedChannels.isNotEmpty()) {
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            Text(
                                                                text = "Approved channels: ${consent.selectedChannels.joinToString(", ") { it.label }}",
                                                                style = MaterialTheme.typography.bodySmall
                                                            )
                                                        }
                                                        val detail = consent?.sharedContactDetail?.trim().orEmpty()
                                                        if (detail.isNotBlank()) {
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Text(
                                                                    text = "Shared contact: $detail",
                                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                                    modifier = Modifier.weight(1f)
                                                                )
                                                                IconButton(
                                                                    onClick = {
                                                                        clipboardManager.setText(AnnotatedString(detail))
                                                                        scope.launch {
                                                                            snackbarHostState.showSnackbar("Contact detail copied.")
                                                                        }
                                                                    },
                                                                    modifier = Modifier.size(36.dp)
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Default.ContentCopy,
                                                                        contentDescription = "Copy shared contact",
                                                                        tint = PrimaryForestGreen,
                                                                        modifier = Modifier.size(16.dp)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Text(
                                                            text = "Coordinate directly and pay only the official institutional biller.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (isViewingSent) {
                                                    Button(
                                                        onClick = { reportAssistanceTarget = cr },
                                                        modifier = Modifier.weight(1f),
                                                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                                                        shape = RoundedCornerShape(8.dp)
                                                    ) {
                                                        Text("Report Direct Settlement", fontSize = 12.sp)
                                                    }
                                                } else if (consent?.consentStatus != ConsentStatus.REVOKED) {
                                                    OutlinedButton(
                                                        onClick = { viewModel.revokeConsent(cr.id) },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(8.dp)
                                                    ) {
                                                        Text("Revoke Consent", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }

                // TAB 1: MY SUBMITTED REQUESTS & MODERATION STATUS
                1 -> {
                    if (mySubmittedRequests.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "You haven't submitted any bill assistance requests yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(mySubmittedRequests, key = { it.id }) { req ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onNavigateToRequestDetail(req.id) }
                                        .testTag("my_request_card_${req.id}"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = req.institutionName,
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            ModerationStatusBadge(status = req.moderationStatus)
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "${Formatters.formatInr(req.outstandingAmount)} • Due ${Formatters.formatDate(req.dueDate)} • ${req.imageCount} bill image(s)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        req.moderationNote?.takeIf { it.isNotBlank() }?.let { note ->
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "Moderator feedback: $note",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = PrimaryForestGreen
                                            )
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }

                // TAB 2: ASSISTANCE CONFIRMATION & SETTLEMENTS
                2 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = "Direct Assistance Integrity",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = PrimaryForestGreen)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "After paying the official institutional biller directly, the supporter logs settlement details. Once the beneficiary confirms, it counts toward community recognition.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (records.isEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text("No assistance settlement records yet.", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        } else {
                            items(records, key = { it.id }) { rec ->
                                val isCurrentUserBeneficiary = rec.beneficiaryId == prefs.currentUserId
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = Formatters.formatInr(rec.reportedAmount),
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                            )
                                            ConfirmationStatusBadge(status = rec.confirmationStatus)
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Supporter: ${rec.donorName.ifBlank { "Member" }}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        rec.evidenceReference?.let { ev ->
                                            Text(
                                                text = "Receipt reference: $ev",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (isCurrentUserBeneficiary && rec.confirmationStatus == ConfirmationStatus.PENDING_CONFIRMATION) {
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Text(
                                                text = "Please verify: Was your bill settled directly?",
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { viewModel.confirmAssistance(rec.id, false) },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Dispute", color = MaterialTheme.colorScheme.error)
                                                }
                                                Button(
                                                    onClick = { viewModel.confirmAssistance(rec.id, true) },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                                                ) {
                                                    Text("Confirm")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }

                // TAB 3: NOTIFICATIONS
                3 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (notifications.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = viewModel::markAllNotificationsRead) {
                                    Icon(imageVector = Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Mark all read", fontSize = 12.sp)
                                }
                            }
                        }

                        if (notifications.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text("No notifications yet.", style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(notifications, key = { it.id }) { n ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { viewModel.markNotificationRead(n.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (n.isRead) MaterialTheme.colorScheme.surface else SecondaryMint.copy(alpha = 0.35f)
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(if (n.isRead) MaterialTheme.colorScheme.surfaceVariant else PrimaryForestGreen),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Notifications,
                                                    contentDescription = null,
                                                    tint = if (n.isRead) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(text = n.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(text = n.message, style = MaterialTheme.typography.bodySmall)
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = Formatters.formatDateTime(n.createdAt),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(16.dp)) }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    // Accept & Explicit Channel Selection Modal Dialog
    if (acceptDialogTarget != null) {
        val cr = acceptDialogTarget!!
        var shareWhatsApp by remember { mutableStateOf(true) }
        var sharePhone by remember { mutableStateOf(false) }
        var shareEmail by remember { mutableStateOf(false) }
        var contactDetail by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { acceptDialogTarget = null },
            title = { Text("Choose Communication Channel") },
            text = {
                Column {
                    Text(
                        text = "Grant ${cr.donorName} permission to contact you. Enter only the contact detail you explicitly want to share:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = shareWhatsApp,
                            onCheckedChange = { shareWhatsApp = it },
                            colors = CheckboxDefaults.colors(checkedColor = PrimaryForestGreen)
                        )
                        Text("WhatsApp", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = sharePhone,
                            onCheckedChange = { sharePhone = it },
                            colors = CheckboxDefaults.colors(checkedColor = PrimaryForestGreen)
                        )
                        Text("Phone Call", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = shareEmail,
                            onCheckedChange = { shareEmail = it },
                            colors = CheckboxDefaults.colors(checkedColor = PrimaryForestGreen)
                        )
                        Text("Email", style = MaterialTheme.typography.bodyMedium)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = contactDetail,
                        onValueChange = { contactDetail = it },
                        label = { Text("Contact Number or Email to Share") },
                        placeholder = { Text("Enter phone number or email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val channels = mutableListOf<CommunicationChannel>()
                        if (shareWhatsApp) channels.add(CommunicationChannel.WHATSAPP)
                        if (sharePhone) channels.add(CommunicationChannel.PHONE_CALL)
                        if (shareEmail) channels.add(CommunicationChannel.EMAIL)
                        if (channels.isEmpty()) channels.add(CommunicationChannel.OTHER)

                        viewModel.acceptContactRequest(cr.id, channels, contactDetail.trim())
                        acceptDialogTarget = null
                    },
                    enabled = contactDetail.trim().length >= 5,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                ) {
                    Text("Grant Consent & Share")
                }
            },
            dismissButton = {
                TextButton(onClick = { acceptDialogTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Report Direct Settlement Dialog (for Donors after direct biller settlement)
    if (reportAssistanceTarget != null) {
        val cr = reportAssistanceTarget!!
        var amountInput by remember { mutableStateOf("") }
        var receiptRef by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { reportAssistanceTarget = null },
            title = { Text("Report Direct Settlement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the amount you paid directly to the official institution and an optional receipt/UTR reference so the beneficiary can verify and confirm.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Amount Paid (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = receiptRef,
                        onValueChange = { receiptRef = it },
                        label = { Text("Official Receipt / Ref ID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = amountInput.toDoubleOrNull() ?: 0.0
                        if (amt > 0.0) {
                            viewModel.reportAssistance(
                                assistanceRequestId = cr.assistanceRequestId,
                                amount = amt,
                                evidence = receiptRef.trim().ifBlank { null }
                            )
                            reportAssistanceTarget = null
                        }
                    },
                    enabled = (amountInput.toDoubleOrNull() ?: 0.0) > 0.0,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                ) {
                    Text("Submit for Confirmation")
                }
            },
            dismissButton = {
                TextButton(onClick = { reportAssistanceTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun ContactStatusBadge(status: ContactRequestStatus) {
    val (bg, fg, label) = when (status) {
        ContactRequestStatus.PENDING -> Triple(SecondaryMint, PrimaryForestGreen, "Pending Review")
        ContactRequestStatus.ACCEPTED -> Triple(StatusSuccess.copy(alpha = 0.2f), StatusSuccess, "Accepted")
        ContactRequestStatus.REJECTED -> Triple(StatusError.copy(alpha = 0.2f), StatusError, "Declined")
        ContactRequestStatus.CANCELLED -> Triple(Color.LightGray.copy(alpha = 0.3f), Color.DarkGray, "Cancelled")
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ConfirmationStatusBadge(status: ConfirmationStatus) {
    val (bg, fg, label) = when (status) {
        ConfirmationStatus.MUTUALLY_CONFIRMED -> Triple(StatusSuccess.copy(alpha = 0.2f), StatusSuccess, "Mutually Confirmed")
        ConfirmationStatus.DOCUMENTED_SETTLEMENT -> Triple(StatusSuccess.copy(alpha = 0.2f), StatusSuccess, "Documented")
        ConfirmationStatus.PENDING_CONFIRMATION -> Triple(StatusWarning.copy(alpha = 0.2f), StatusWarning, "Awaiting Confirmation")
        ConfirmationStatus.DISPUTED -> Triple(StatusError.copy(alpha = 0.2f), StatusError, "Disputed")
        ConfirmationStatus.PARTIALLY_CONFIRMED -> Triple(SecondaryMint, PrimaryForestGreen, "Partially Settled")
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
