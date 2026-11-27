package com.example.ui.feature.profile

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ads.AdManager
import com.example.data.local.preferences.ThemeSetting
import com.example.domain.model.PublicVisibility
import com.example.domain.model.RecognitionPreferenceType
import com.example.domain.model.User
import com.example.domain.model.UserRole
import com.example.ui.theme.PrimaryActionGreen
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.PrimaryNaturalGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SoftBorder
import com.example.ui.theme.SoftMint
import com.example.ui.viewmodels.ProfileViewModel

fun PublicVisibility.toDisplayLabel(): String = when (this) {
    PublicVisibility.PUBLIC_NAME -> "Public display name"
    PublicVisibility.FIRST_NAME_ONLY -> "First name only"
    PublicVisibility.ANONYMOUS -> "Anonymous"
}

fun ThemeSetting.toDisplayLabel(): String = when (this) {
    ThemeSetting.SYSTEM -> "Follow system settings"
    ThemeSetting.LIGHT -> "Light mode"
    ThemeSetting.DARK -> "Dark mode"
}

fun UserRole.toDisplayLabel(): String = when (this) {
    UserRole.DONOR -> "Donor & Supporter"
    UserRole.BENEFICIARY -> "Beneficiary"
    UserRole.ADMIN -> "Community Administrator"
}

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    currentUser: User?,
    adManager: AdManager,
    onNavigateToLegal: (String) -> Unit,
    onNavigateToSafety: () -> Unit,
    onNavigateToAdmin: () -> Unit,
    onNavigateToLeaderboard: () -> Unit = {},
    onNavigateToLogin: () -> Unit = {},
    onNavigateToWelcome: () -> Unit = {},
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activity = LocalContext.current as? Activity
    val prefs by viewModel.preferences.collectAsState()
    val achievements by viewModel.donorAchievements.collectAsState()
    val feedbackMessage by viewModel.feedbackMessage.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val privacyOptionsRequired by adManager.privacyOptionsRequired.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(feedbackMessage) {
        feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showVisibilityDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showRecognitionDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    // Protected flow suppression during privacy/security/password/account-deletion dialogs
    DisposableEffect(
        showVisibilityDialog,
        showRecognitionDialog,
        showChangePasswordDialog,
        showDeleteAccountDialog,
        showEditProfileDialog
    ) {
        val sensitiveOpen = showVisibilityDialog ||
            showRecognitionDialog ||
            showChangePasswordDialog ||
            showDeleteAccountDialog ||
            showEditProfileDialog
        adManager.setProtectedFlowActive(sensitiveOpen)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    val isAdmin = currentUser?.userRoles?.contains(UserRole.ADMIN) == true

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .testTag("profile_screen")
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Account Header Card
            if (currentUser != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(PrimaryForestGreen),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = currentUser.fullName.take(1).uppercase().ifBlank { "S" },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentUser.fullName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${currentUser.city}, ${currentUser.state}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currentUser.email,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                color = SecondaryMint,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (isAdmin) "Community Member • Admin" else "Verified Shyaam Member",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = PrimaryForestGreen
                                    ),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { showEditProfileDialog = true },
                            modifier = Modifier.testTag("btn_edit_profile")
                        ) {
                            Icon(imageVector = Icons.Default.Edit, contentDescription = "Edit profile", tint = PrimaryForestGreen)
                        }
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, SoftBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "You are browsing as a guest",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PrimaryNaturalGreen
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Sign in to submit assistance requests, offer help, manage privacy settings, and track your community impact.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryText
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onNavigateToLogin,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryActionGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("btn_profile_sign_in")
                        ) {
                            Icon(imageVector = Icons.Default.Login, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign In / Register", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Real Server-Fetched Community Recognition & Badges
            if (achievements.isNotEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Community Recognition & Badges",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryNaturalGreen
                )
                Spacer(modifier = Modifier.height(8.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("donor_achievements_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, SoftBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        achievements.forEachIndexed { index, ach ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("achievement_item_${ach.id}")
                                    .padding(vertical = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(SoftMint),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EmojiEvents,
                                        contentDescription = null,
                                        tint = when (ach.rank) {
                                            1 -> Color(0xFFD99B35)
                                            2 -> Color(0xFF8E9DA2)
                                            else -> Color(0xFFB87333)
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ach.achievementType,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = PrimaryNaturalGreen
                                    )
                                    Text(
                                        text = "${ach.rankingScope} • ${ach.rankingPeriod} • ${ach.beneficiaryHouseholdsHelped} Families Helped",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SecondaryText,
                                        fontSize = 12.sp
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SoftMint
                                ) {
                                    Text(
                                        text = "Rank #${ach.rank}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = PrimaryActionGreen,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (index < achievements.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Privacy & Recognition",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    if (currentUser != null) {
                        SettingItem(
                            icon = Icons.Default.Visibility,
                            title = "Public Profile Visibility",
                            subtitle = "Current: ${currentUser.publicVisibility.toDisplayLabel()}",
                            onClick = { showVisibilityDialog = true }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        SettingItem(
                            icon = Icons.Default.Lock,
                            title = "Donor Recognition Setting",
                            subtitle = when (prefs.recognitionPreference) {
                                RecognitionPreferenceType.PUBLIC_DISPLAY_NAME -> "Participating using display name"
                                RecognitionPreferenceType.ANONYMOUS -> "Participating anonymously (Anonymous Supporter)"
                                RecognitionPreferenceType.OPT_OUT -> "Opted out of public rankings"
                            },
                            onClick = { showRecognitionDialog = true }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    }
                    SettingItem(
                        icon = Icons.Default.EmojiEvents,
                        title = "Community Leaderboard",
                        subtitle = "View rankings of mutually confirmed community supporters",
                        onClick = onNavigateToLeaderboard
                    )
                    if (privacyOptionsRequired && activity != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        SettingItem(
                            icon = Icons.Default.PrivacyTip,
                            title = "Ad Privacy & Consent Options",
                            subtitle = "Manage your Google UMP advertising consent choices",
                            onClick = { adManager.showPrivacyOptions(activity) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Application Preferences",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SettingItem(
                        icon = Icons.Default.Brightness4,
                        title = "Theme Mode",
                        subtitle = "Current: ${prefs.themeSetting.toDisplayLabel()}",
                        onClick = { showThemeDialog = true }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    SettingItem(
                        icon = Icons.Default.Explore,
                        title = "Revisit Welcome Experience",
                        subtitle = "View the Shyaam mission & opening artwork",
                        onClick = onNavigateToWelcome
                    )
                }
            }

            if (currentUser != null) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Account Security",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        SettingItem(
                            icon = Icons.Default.Key,
                            title = "Change Password",
                            subtitle = "Update your account password securely",
                            onClick = { showChangePasswordDialog = true }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        SettingItem(
                            icon = Icons.Default.DeleteForever,
                            title = "Delete Account",
                            subtitle = "Permanently deactivate account and revoke sessions",
                            onClick = { showDeleteAccountDialog = true }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Legal & Safety Policies",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SettingItem(
                        icon = Icons.Default.Description,
                        title = "Legal Center",
                        subtitle = "Terms, Donor & Beneficiary Agreements, Privacy Policy",
                        onClick = { onNavigateToLegal("terms") }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    SettingItem(
                        icon = Icons.Default.Security,
                        title = "Anti-Fraud & Safety Rules",
                        subtitle = "Zero tolerance for money mules, passwords or advance fees",
                        onClick = onNavigateToSafety
                    )
                    // Admin Console entry ONLY visible to server-verified ADMIN users
                    if (isAdmin) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        SettingItem(
                            icon = Icons.Default.AdminPanelSettings,
                            title = "Administration Console",
                            subtitle = "Moderate requests, safety reports, users & remote feature flags",
                            onClick = onNavigateToAdmin
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    SettingItem(
                        icon = Icons.Default.Info,
                        title = "About Shyaam",
                        subtitle = "Version 1.0 • Direct Bill-Settlement Facilitation",
                        onClick = { showAboutDialog = true }
                    )
                }
            }

            if (currentUser != null) {
                Spacer(modifier = Modifier.height(24.dp))
                OutlinedButton(
                    onClick = onLogout,
                    modifier = Modifier
                        .testTag("btn_profile_logout")
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Log Out", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    // Edit Profile Dialog
    if (showEditProfileDialog && currentUser != null) {
        var fullName by remember { mutableStateOf(currentUser.fullName) }
        var displayName by remember { mutableStateOf(currentUser.displayName) }
        var mobile by remember { mutableStateOf(currentUser.mobileNumber) }
        var city by remember { mutableStateOf(currentUser.city) }
        var state by remember { mutableStateOf(currentUser.state) }

        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text("Edit Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(value = displayName, onValueChange = { displayName = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = mobile, onValueChange = { mobile = it }, label = { Text("Mobile Number") }, singleLine = true)
                    OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("City") }, singleLine = true)
                    OutlinedTextField(value = state, onValueChange = { state = it }, label = { Text("State") }, singleLine = true)
                }
            },
            confirmButton = {
                val isFormValid = fullName.trim().length >= 2 &&
                    city.trim().length >= 2 &&
                    state.trim().length >= 2 &&
                    (displayName.isBlank() || displayName.trim().length >= 2) &&
                    (mobile.isBlank() || mobile.trim().length >= 7)
                Button(
                    onClick = {
                        viewModel.updateProfileDetails(fullName, displayName, mobile, city, state)
                        showEditProfileDialog = false
                    },
                    enabled = !isBusy && isFormValid,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Visibility Selection Dialog
    if (showVisibilityDialog && currentUser != null) {
        AlertDialog(
            onDismissRequest = { showVisibilityDialog = false },
            title = { Text("Profile Visibility") },
            text = {
                Column {
                    listOf(
                        PublicVisibility.PUBLIC_NAME,
                        PublicVisibility.FIRST_NAME_ONLY,
                        PublicVisibility.ANONYMOUS
                    ).forEach { vis ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.updateVisibility(vis)
                                    showVisibilityDialog = false
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = (currentUser.publicVisibility == vis),
                                onClick = {
                                    viewModel.updateVisibility(vis)
                                    showVisibilityDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = PrimaryForestGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(vis.toDisplayLabel())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showVisibilityDialog = false }) { Text("Close") } }
        )
    }

    // Theme Dialog — ONLY ordinary non-sensitive preference eligible for cooldown-gated interstitial
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Select Theme") },
            text = {
                Column {
                    ThemeSetting.entries.forEach { t ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val changed = (prefs.themeSetting != t)
                                    viewModel.updateTheme(t)
                                    showThemeDialog = false
                                    if (changed) adManager.onOrdinarySettingChanged(activity)
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = (prefs.themeSetting == t),
                                onClick = {
                                    val changed = (prefs.themeSetting != t)
                                    viewModel.updateTheme(t)
                                    showThemeDialog = false
                                    if (changed) adManager.onOrdinarySettingChanged(activity)
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = PrimaryForestGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(t.toDisplayLabel())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Close") } }
        )
    }

    // Recognition Preference Dialog
    if (showRecognitionDialog && currentUser != null) {
        AlertDialog(
            onDismissRequest = { showRecognitionDialog = false },
            title = { Text("Donor Recognition Setting") },
            text = {
                Column {
                    Text(
                        text = "Choose how your mutually confirmed contributions appear on community leaderboards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    listOf(
                        RecognitionPreferenceType.PUBLIC_DISPLAY_NAME to "Participate using my display name",
                        RecognitionPreferenceType.ANONYMOUS to "Participate anonymously (Anonymous Supporter)",
                        RecognitionPreferenceType.OPT_OUT to "Opt out of public rankings"
                    ).forEach { (pref, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.updateRecognitionPreference(pref)
                                    showRecognitionDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = (prefs.recognitionPreference == pref),
                                onClick = {
                                    viewModel.updateRecognitionPreference(pref)
                                    showRecognitionDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = PrimaryForestGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRecognitionDialog = false }) { Text("Close") } }
        )
    }

    // Change Password Dialog (Protected from ads)
    if (showChangePasswordDialog) {
        var currentPw by remember { mutableStateOf("") }
        var newPw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            title = { Text("Change Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = currentPw,
                        onValueChange = { currentPw = it },
                        label = { Text("Current Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPw,
                        onValueChange = { newPw = it },
                        label = { Text("New Password (min 8 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.changePassword(currentPw, newPw) {
                            showChangePasswordDialog = false
                        }
                    },
                    enabled = !isBusy && currentPw.isNotBlank() && newPw.length >= 8,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
                ) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showChangePasswordDialog = false }) { Text("Cancel") } }
        )
    }

    // Delete Account Confirmation Dialog (Protected from ads)
    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete Account?") },
            text = {
                Text("This permanently deactivates your account, revokes active sessions, and anonymizes your personal identifiers. Open assistance requests will be closed.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAccount {
                            showDeleteAccountDialog = false
                            onLogout()
                        }
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete Permanently") }
            },
            dismissButton = { TextButton(onClick = { showDeleteAccountDialog = false }) { Text("Cancel") } }
        )
    }

    // About Dialog
    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About Shyaam (श्याम)") },
            text = {
                Column {
                    Text("Connecting people. Inspiring humanity.", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Shyaam is an independent, non-custodial facilitation platform connecting individuals facing genuine institutional bills with compassionate supporters who settle bills directly with official institutions. Zero platform fees and zero funds held.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("OK") } }
        )
    }
}

@Composable
private fun SettingItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = PrimaryForestGreen, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
