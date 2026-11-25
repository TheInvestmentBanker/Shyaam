package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AssistanceCategory
import com.example.domain.model.AssistanceRequest
import com.example.domain.model.AssistanceStatus
import com.example.domain.model.ModerationStatus
import com.example.domain.model.UrgencyTier
import com.example.domain.model.VerificationStatus
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.util.Formatters

@Composable
fun ShyaamWordmark(
    modifier: Modifier = Modifier,
    showTagline: Boolean = true,
    isDark: Boolean = false
) {
    Column(
        modifier = modifier.testTag("shyaam_wordmark"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) SecondaryMint else PrimaryForestGreen),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "श्या",
                    color = if (isDark) PrimaryForestGreen else Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "SHYAAM",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp
                ),
                color = if (isDark) Color.White else PrimaryForestGreen
            )
        }
        if (showTagline) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Connecting people. Inspiring humanity.",
                style = MaterialTheme.typography.bodySmall,
                color = if (isDark) SecondaryMint else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun StatusBadge(
    status: AssistanceStatus,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor) = when (status) {
        AssistanceStatus.AVAILABLE -> StatusSuccessContainer to StatusSuccess
        AssistanceStatus.CONNECTED, AssistanceStatus.ASSISTANCE_IN_PROGRESS -> StatusInfoContainer to StatusInfo
        AssistanceStatus.MUTUALLY_CONFIRMED, AssistanceStatus.DOCUMENTED -> StatusSuccessContainer to StatusSuccess
        AssistanceStatus.CONTACT_REQUESTED, AssistanceStatus.HELP_REPORTED -> StatusWarningContainer to StatusWarning
        AssistanceStatus.UNDER_REVIEW, AssistanceStatus.SUBMITTED -> StatusInfoContainer to StatusInfo
        AssistanceStatus.REJECTED, AssistanceStatus.EXPIRED, AssistanceStatus.WITHDRAWN -> StatusErrorContainer to StatusError
        AssistanceStatus.CLOSED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        AssistanceStatus.DRAFT, AssistanceStatus.VERIFIED_DEMO -> StatusInfoContainer to StatusInfo
    }

    Surface(
        modifier = modifier.testTag("status_badge_${status.name.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        color = bgColor
    ) {
        Text(
            text = status.label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun VerificationBadge(
    status: VerificationStatus,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor, label) = when (status) {
        VerificationStatus.VERIFIED_DEMO, VerificationStatus.DOCUMENT_MATCHED ->
            Triple(StatusSuccessContainer, StatusSuccess, "Verified")
        VerificationStatus.UNDER_REVIEW ->
            Triple(StatusWarningContainer, StatusWarning, "Under Review")
        VerificationStatus.REJECTED ->
            Triple(StatusErrorContainer, StatusError, "Not Verified")
        VerificationStatus.SUBMITTED_DEMO ->
            Triple(StatusInfoContainer, StatusInfo, "Submitted")
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
        )
    }
}

@Composable
fun ModerationStatusBadge(
    status: ModerationStatus,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor) = when (status) {
        ModerationStatus.APPROVED -> StatusSuccessContainer to StatusSuccess
        ModerationStatus.PENDING_REVIEW -> StatusWarningContainer to StatusWarning
        ModerationStatus.NEEDS_CHANGES -> StatusInfoContainer to StatusInfo
        ModerationStatus.REJECTED -> StatusErrorContainer to StatusError
    }

    Surface(
        modifier = modifier.testTag("moderation_badge_${status.name.lowercase()}"),
        shape = RoundedCornerShape(10.dp),
        color = bgColor
    ) {
        Text(
            text = status.label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun UrgencyBadge(
    tier: UrgencyTier,
    boostActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor) = when (tier) {
        UrgencyTier.CRITICAL -> StatusErrorContainer to StatusError
        UrgencyTier.URGENT -> StatusWarningContainer to StatusWarning
        UrgencyTier.UPCOMING -> StatusInfoContainer to StatusInfo
        UrgencyTier.NORMAL -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = bgColor
        ) {
            Text(
                text = tier.label,
                color = textColor,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
        if (boostActive) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SecondaryMint
            ) {
                Text(
                    text = "Boosted",
                    color = PrimaryForestGreen,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun CategoryIcon(category: AssistanceCategory, tint: Color, modifier: Modifier = Modifier) {
    val vector: ImageVector = when (category) {
        AssistanceCategory.EDUCATION -> Icons.Default.School
        AssistanceCategory.HEALTHCARE -> Icons.Default.MedicalServices
        AssistanceCategory.ELECTRICITY -> Icons.Default.Bolt
        AssistanceCategory.WATER -> Icons.Default.WaterDrop
        AssistanceCategory.HOUSEHOLD -> Icons.Default.Home
        AssistanceCategory.OTHER -> Icons.Default.Category
    }
    Icon(imageVector = vector, contentDescription = category.displayName, tint = tint, modifier = modifier)
}

@Composable
fun CategoryChip(
    category: AssistanceCategory,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .testTag("category_chip_${category.name.lowercase()}")
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(20.dp),
        color = if (isSelected) PrimaryForestGreen else MaterialTheme.colorScheme.surface,
        border = if (isSelected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryIcon(
                category = category,
                tint = if (isSelected) Color.White else PrimaryForestGreen,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = category.displayName,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun AssistanceCard(
    request: AssistanceRequest,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .testTag("assistance_card_${request.id}")
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.SoftBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header: Category & Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SecondaryMint),
                        contentAlignment = Alignment.Center
                    ) {
                        CategoryIcon(category = request.category, tint = PrimaryForestGreen, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = request.category.displayName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${request.city}, ${request.state}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusBadge(status = request.assistanceStatus)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Institution name
            Text(
                text = request.institutionName,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Description preview
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = request.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Amount & Due Date row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Outstanding Bill",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.formatInr(request.outstandingAmount),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = PrimaryForestGreen
                        )
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Due Date",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.formatDate(request.dueDate),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (request.isUrgent) StatusError else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Footer: Beneficiary display name, Urgency & Verification
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Seeker: ${request.beneficiaryDisplayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    UrgencyBadge(tier = request.urgencyTier, boostActive = request.boostActive)
                }
                VerificationBadge(status = request.verificationStatus)
            }
        }
    }
}

@Composable
fun SafetyBanner(
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .testTag("safety_banner")
            .fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = PrimaryForestGreen,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "Safe & Direct Assistance Platform",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryForestGreen
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Shyaam never holds or transfers money. Preferred assistance is direct bill payment to the institution. Contact details are shared only after explicit beneficiary consent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }
    }
}
