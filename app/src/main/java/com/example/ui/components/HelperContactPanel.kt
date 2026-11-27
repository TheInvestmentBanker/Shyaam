package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ConsentStatus
import com.example.domain.model.ContactConsent
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.util.ContactActionHelper
import com.example.util.ContactLaunchResult

/**
 * Displays strictly beneficiary-authorized contact channels for an accepted offer
 * with one-tap external communication actions:
 * - WhatsApp — Open Chat (https://wa.me/<international_digits>, no prefilled text)
 * - Email — Compose Email (ACTION_SENDTO mailto:<email>, blank subject & body)
 * - Instagram — View Profile (validated https://instagram.com/... URL)
 * - Facebook — View Profile (validated https://facebook.com/... URL)
 *
 * Strictly hides all cached contact details whenever consentStatus != ConsentStatus.GRANTED,
 * and exposes an explicit live authorization refresh action.
 */
@Composable
fun HelperContactPanel(
    consent: ContactConsent?,
    onUserMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRefreshAccess: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    refreshError: String? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    if (consent == null) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = RoundedCornerShape(10.dp),
            modifier = modifier
                .fillMaxWidth()
                .testTag("helper_contact_waiting_panel")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                        text = "Offer accepted! Waiting for the beneficiary to choose which contact details to share with you.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ContactAccessRefreshSection(
                    onRefreshAccess = onRefreshAccess,
                    isRefreshing = isRefreshing,
                    refreshError = refreshError
                )
            }
        }
        return
    }

    if (consent.consentStatus == ConsentStatus.REVOKED) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
            shape = RoundedCornerShape(10.dp),
            modifier = modifier
                .fillMaxWidth()
                .testTag("helper_contact_revoked_panel")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Contact Consent Revoked",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                )
                Text(
                    text = "The beneficiary has revoked contact-sharing permission. Contact details are no longer available.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                ContactAccessRefreshSection(
                    onRefreshAccess = onRefreshAccess,
                    isRefreshing = isRefreshing,
                    refreshError = refreshError
                )
            }
        }
        return
    }

    // Strict guard: never display cached contact details for EXPIRED or any non-GRANTED status.
    if (consent.consentStatus != ConsentStatus.GRANTED) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            shape = RoundedCornerShape(10.dp),
            modifier = modifier
                .fillMaxWidth()
                .testTag("helper_contact_unavailable_panel")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Contact Access Unavailable",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Text(
                    text = "Contact-sharing permission is no longer active (${consent.consentStatus.name.lowercase()}). Cached contact details are hidden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ContactAccessRefreshSection(
                    onRefreshAccess = onRefreshAccess,
                    isRefreshing = isRefreshing,
                    refreshError = refreshError
                )
            }
        }
        return
    }

    val shared = consent.sharedContacts
    val legacyDetail = consent.sharedContactDetail.trim()
    val hasStructured = shared != null && shared.hasAnyMethod()

    Surface(
        color = SecondaryMint.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, PrimaryForestGreen.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("helper_contact_authorized_panel")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Authorized Contact Methods",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = PrimaryForestGreen
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (onRefreshAccess != null) {
                    IconButton(
                        onClick = onRefreshAccess,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_refresh_contact_access")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = PrimaryForestGreen
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh contact authorization",
                                tint = PrimaryForestGreen,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            if (isRefreshing) {
                Text(
                    text = "Verifying live contact authorization with server...",
                    style = MaterialTheme.typography.labelSmall,
                    color = PrimaryForestGreen,
                    modifier = Modifier.testTag("helper_contact_refreshing_label")
                )
            }
            if (refreshError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("helper_contact_refresh_error")
                ) {
                    Text(
                        text = refreshError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (consent.selectedChannels.isNotEmpty()) {
                Text(
                    text = "Shared with you: ${consent.selectedChannels.joinToString(", ") { it.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (hasStructured && shared != null) {
                shared.whatsappNumber?.let { waNumber ->
                    ContactActionRow(
                        label = "WhatsApp — Open Chat",
                        detail = waNumber,
                        icon = Icons.AutoMirrored.Filled.Chat,
                        primary = true,
                        buttonTestTag = "btn_contact_open_whatsapp",
                        onAction = {
                            when (val res = ContactActionHelper.openWhatsAppChat(context, waNumber, shared.whatsappUrl)) {
                                is ContactLaunchResult.Launched -> Unit
                                is ContactLaunchResult.FallbackNeeded -> {
                                    if (res.copyableValue.isNotBlank()) {
                                        clipboardManager.setText(AnnotatedString(res.copyableValue))
                                    }
                                    onUserMessage(res.userMessage)
                                }
                            }
                        },
                        onCopy = {
                            clipboardManager.setText(AnnotatedString(waNumber))
                            onUserMessage("WhatsApp number copied.")
                        }
                    )
                }

                shared.alternativeEmail?.let { email ->
                    ContactActionRow(
                        label = "Email — Compose Email",
                        detail = email,
                        icon = Icons.Default.Email,
                        primary = shared.whatsappNumber == null,
                        buttonTestTag = "btn_contact_compose_email",
                        onAction = {
                            when (val res = ContactActionHelper.openEmailComposer(context, email)) {
                                is ContactLaunchResult.Launched -> Unit
                                is ContactLaunchResult.FallbackNeeded -> {
                                    if (res.copyableValue.isNotBlank()) {
                                        clipboardManager.setText(AnnotatedString(res.copyableValue))
                                    }
                                    onUserMessage(res.userMessage)
                                }
                            }
                        },
                        onCopy = {
                            clipboardManager.setText(AnnotatedString(email))
                            onUserMessage("Email address copied.")
                        }
                    )
                }

                shared.instagramUrl?.let { igUrl ->
                    ContactActionRow(
                        label = "Instagram — View Profile",
                        detail = igUrl.removePrefix("https://"),
                        icon = Icons.Default.Public,
                        primary = false,
                        buttonTestTag = "btn_contact_view_instagram",
                        onAction = {
                            when (val res = ContactActionHelper.openValidatedExternalProfile(context, igUrl, "INSTAGRAM")) {
                                is ContactLaunchResult.Launched -> Unit
                                is ContactLaunchResult.FallbackNeeded -> {
                                    if (res.copyableValue.isNotBlank()) {
                                        clipboardManager.setText(AnnotatedString(res.copyableValue))
                                    }
                                    onUserMessage(res.userMessage)
                                }
                            }
                        },
                        onCopy = {
                            clipboardManager.setText(AnnotatedString(igUrl))
                            onUserMessage("Instagram profile link copied.")
                        }
                    )
                }

                shared.facebookUrl?.let { fbUrl ->
                    ContactActionRow(
                        label = "Facebook — View Profile",
                        detail = fbUrl.removePrefix("https://"),
                        icon = Icons.Default.Public,
                        primary = false,
                        buttonTestTag = "btn_contact_view_facebook",
                        onAction = {
                            when (val res = ContactActionHelper.openValidatedExternalProfile(context, fbUrl, "FACEBOOK")) {
                                is ContactLaunchResult.Launched -> Unit
                                is ContactLaunchResult.FallbackNeeded -> {
                                    if (res.copyableValue.isNotBlank()) {
                                        clipboardManager.setText(AnnotatedString(res.copyableValue))
                                    }
                                    onUserMessage(res.userMessage)
                                }
                            }
                        },
                        onCopy = {
                            clipboardManager.setText(AnnotatedString(fbUrl))
                            onUserMessage("Facebook profile link copied.")
                        }
                    )
                }
            } else if (legacyDetail.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Shared contact: $legacyDetail",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(legacyDetail))
                            onUserMessage("Shared contact copied.")
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy shared contact",
                            tint = PrimaryForestGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "No active contact channels were returned. Tap Refresh to check live authorization.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "Communication takes place directly in external apps outside Shyaam. Shyaam never holds, collects, or transfers money—settle bills directly with the official institution.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun ContactAccessRefreshSection(
    onRefreshAccess: (() -> Unit)?,
    isRefreshing: Boolean,
    refreshError: String?
) {
    if (refreshError != null) {
        Text(
            text = refreshError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("helper_contact_refresh_error")
        )
    }
    if (onRefreshAccess != null) {
        OutlinedButton(
            onClick = onRefreshAccess,
            enabled = !isRefreshing,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("btn_refresh_contact_access")
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = PrimaryForestGreen
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Checking Access...", fontSize = 12.sp)
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Refresh Contact Access", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ContactActionRow(
    label: String,
    detail: String,
    icon: ImageVector,
    primary: Boolean,
    buttonTestTag: String,
    onAction: () -> Unit,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (primary) {
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(buttonTestTag)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White)
                    Text(text = detail, fontSize = 11.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 1)
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            OutlinedButton(
                onClick = onAction,
                border = BorderStroke(1.dp, PrimaryForestGreen),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(buttonTestTag)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = PrimaryForestGreen, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = PrimaryForestGreen)
                    Text(
                        text = detail,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = PrimaryForestGreen,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = PrimaryForestGreen,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
