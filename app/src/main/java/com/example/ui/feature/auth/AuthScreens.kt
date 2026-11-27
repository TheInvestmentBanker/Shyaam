package com.example.ui.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.AdManager
import com.example.data.repository.AuthRepository
import com.example.ui.components.SafetyBanner
import com.example.ui.components.ShyaamWordmark
import com.example.ui.theme.PrimaryActionGreen
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.PrimaryNaturalGreen
import com.example.ui.theme.PureWhiteSurface
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SoftBorder
import com.example.ui.theme.SoftMint
import com.example.ui.theme.WarmWhiteBackground
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(
    isSessionInitialized: Boolean = true,
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var minBrandDelayElapsed by remember { mutableStateOf(false) }
    var maxWaitElapsed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(550)
        minBrandDelayElapsed = true
    }

    LaunchedEffect(Unit) {
        delay(3000)
        maxWaitElapsed = true
    }

    LaunchedEffect(minBrandDelayElapsed, isSessionInitialized, maxWaitElapsed) {
        if (minBrandDelayElapsed && (isSessionInitialized || maxWaitElapsed)) {
            onSplashFinished()
        }
    }

    Box(
        modifier = modifier
            .testTag("splash_screen")
            .fillMaxSize()
            .background(WarmWhiteBackground),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            ShyaamWordmark(showTagline = true, isDark = false)
            Spacer(modifier = Modifier.height(28.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = PrimaryActionGreen,
                strokeWidth = 2.5.dp
            )
        }
    }
}

@Composable
fun WelcomeScreen(
    onExploreClick: () -> Unit,
    onLoginClick: () -> Unit,
    onRegisterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showParticipationIntro by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.testTag("welcome_screen"),
        containerColor = WarmWhiteBackground
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                ShyaamWordmark(showTagline = true, isDark = false)
                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = PureWhiteSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    border = BorderStroke(1.dp, SoftBorder)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.shyaam_welcome),
                            contentDescription = "Shyaam - A little help can change a life",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "A little help can change a life.",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 24.sp
                    ),
                    color = PrimaryNaturalGreen,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Sometimes, the smallest act of kindness becomes someone's biggest reason to smile.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 22.sp),
                    textAlign = TextAlign.Center,
                    color = SecondaryText
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (!showParticipationIntro) {
                    Button(
                        onClick = { showParticipationIntro = true },
                        modifier = Modifier
                            .testTag("btn_get_started")
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PrimaryActionGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Get Started", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    TextButton(
                        onClick = onLoginClick,
                        modifier = Modifier
                            .testTag("btn_welcome_login")
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            text = "Already have an account? Log in.",
                            color = PrimaryActionGreen,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    Text(
                        text = "One unified Shyaam account lets you both help others and request assistance whenever needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryText,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Card(
                        modifier = Modifier
                            .testTag("welcome_option_donor")
                            .fillMaxWidth()
                            .clickable { onRegisterClick() },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = PureWhiteSurface),
                        border = BorderStroke(1.5.dp, PrimaryActionGreen)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(SoftMint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Favorite, null, tint = PrimaryActionGreen, modifier = Modifier.size(22.dp))
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Create Your Account",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PrimaryNaturalGreen
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Help with verified essential bills directly or submit an urgent bill for community support.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = SecondaryText
                                )
                            }
                            Icon(Icons.Default.ArrowForward, null, tint = PrimaryActionGreen)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier
                            .testTag("welcome_option_explore")
                            .fillMaxWidth()
                            .clickable { onExploreClick() },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = PureWhiteSurface),
                        border = BorderStroke(1.dp, SoftBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(WarmWhiteBackground),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Handshake, null, tint = PrimaryNaturalGreen, modifier = Modifier.size(22.dp))
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Browse Verified Needs First",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = PrimaryNaturalGreen
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Explore community requests without immediate commitment. Sign in anytime to offer or request help.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = SecondaryText
                                )
                            }
                            Icon(Icons.Default.ArrowForward, null, tint = PrimaryNaturalGreen)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showParticipationIntro = false }) {
                            Text("← Back", color = SecondaryText, fontSize = 13.sp)
                        }
                        TextButton(
                            onClick = onLoginClick,
                            modifier = Modifier.testTag("btn_welcome_login_alt")
                        ) {
                            Text("Log in", color = PrimaryActionGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                SafetyBanner()
            }
        }
    }
}

@Composable
fun LoginScreen(
    authRepository: AuthRepository,
    adManager: AdManager,
    onLoginSuccess: () -> Unit,
    onNavigateBack: () -> Unit,
    onRegisterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Protect authentication flow from any disruptive ads
    DisposableEffect(Unit) {
        adManager.setProtectedFlowActive(true)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var showForgotDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(modifier = modifier.testTag("login_screen")) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            ShyaamWordmark(showTagline = false)
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Welcome Back",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Sign in to your Shyaam account",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    errorMessage = null
                },
                label = { Text("Email Address") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier
                    .testTag("input_login_identifier")
                    .fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    errorMessage = null
                },
                label = { Text("Password") },
                singleLine = true,
                enabled = !isLoading,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .testTag("input_login_password")
                    .fillMaxWidth()
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (infoMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = infoMessage!!,
                    color = PrimaryForestGreen,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { showForgotDialog = true },
                    enabled = !isLoading,
                    modifier = Modifier.testTag("btn_forgot_password")
                ) {
                    Text("Forgot Password?", style = MaterialTheme.typography.bodySmall, color = PrimaryForestGreen)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (email.isBlank() || password.isBlank()) {
                        errorMessage = "Please enter your email and password."
                        return@Button
                    }
                    scope.launch {
                        isLoading = true
                        errorMessage = null
                        val result = authRepository.login(email, password)
                        isLoading = false
                        result.onSuccess {
                            onLoginSuccess()
                        }.onFailure { err ->
                            errorMessage = err.message ?: "Sign-in failed."
                        }
                    }
                },
                enabled = !isLoading,
                modifier = Modifier
                    .testTag("btn_submit_login")
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Log In")
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Don't have an account?", style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = onRegisterClick,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("btn_go_to_register")
                ) {
                    Text("Sign Up", color = PrimaryForestGreen, fontWeight = FontWeight.Bold)
                }
            }

            TextButton(onClick = onNavigateBack, enabled = !isLoading) {
                Text("Back", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showForgotDialog) {
        var resetModeIsToken by remember { mutableStateOf(false) }
        var resetEmail by remember { mutableStateOf(email) }
        var resetToken by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var confirmNewPassword by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }
        var dialogBusy by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!dialogBusy) showForgotDialog = false },
            title = { Text(if (resetModeIsToken) "Enter Reset Token" else "Reset Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !resetModeIsToken,
                            onClick = {
                                resetModeIsToken = false
                                dialogError = null
                            },
                            label = { Text("Request Reset") },
                            modifier = Modifier.testTag("chip_forgot_request_reset")
                        )
                        FilterChip(
                            selected = resetModeIsToken,
                            onClick = {
                                resetModeIsToken = true
                                dialogError = null
                            },
                            label = { Text("Have Token") },
                            modifier = Modifier.testTag("chip_forgot_enter_token")
                        )
                    }

                    if (!resetModeIsToken) {
                        Text(
                            "Enter the email address associated with your Shyaam account to request password recovery.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = resetEmail,
                            onValueChange = { resetEmail = it; dialogError = null },
                            label = { Text("Email Address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            enabled = !dialogBusy,
                            modifier = Modifier.fillMaxWidth().testTag("input_forgot_email")
                        )
                    } else {
                        Text(
                            "Enter your password reset token and choose a new password (min. 8 characters).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = resetToken,
                            onValueChange = { resetToken = it; dialogError = null },
                            label = { Text("Reset Token") },
                            singleLine = true,
                            enabled = !dialogBusy,
                            modifier = Modifier.fillMaxWidth().testTag("input_reset_token")
                        )
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it; dialogError = null },
                            label = { Text("New Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !dialogBusy,
                            modifier = Modifier.fillMaxWidth().testTag("input_reset_new_password")
                        )
                        OutlinedTextField(
                            value = confirmNewPassword,
                            onValueChange = { confirmNewPassword = it; dialogError = null },
                            label = { Text("Confirm New Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !dialogBusy,
                            modifier = Modifier.fillMaxWidth().testTag("input_reset_confirm_password")
                        )
                    }

                    if (dialogError != null) {
                        Text(
                            text = dialogError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !dialogBusy,
                    onClick = {
                        if (!resetModeIsToken) {
                            if (resetEmail.isBlank()) {
                                dialogError = "Please enter your email address."
                                return@Button
                            }
                            scope.launch {
                                dialogBusy = true
                                dialogError = null
                                authRepository.forgotPassword(resetEmail)
                                    .onSuccess { msg ->
                                        infoMessage = msg
                                        showForgotDialog = false
                                    }
                                    .onFailure { err ->
                                        dialogError = err.message ?: "Could not request password reset."
                                    }
                                dialogBusy = false
                            }
                        } else {
                            when {
                                resetToken.trim().length < 20 ->
                                    dialogError = "Please enter a valid reset token (at least 20 characters)."
                                newPassword.length < 8 ->
                                    dialogError = "New password must be at least 8 characters long."
                                newPassword != confirmNewPassword ->
                                    dialogError = "Passwords do not match."
                                else -> {
                                    scope.launch {
                                        dialogBusy = true
                                        dialogError = null
                                        authRepository.resetPassword(resetToken, newPassword)
                                            .onSuccess { msg ->
                                                infoMessage = msg
                                                errorMessage = null
                                                showForgotDialog = false
                                            }
                                            .onFailure { err ->
                                                dialogError = err.message ?: "Could not reset password."
                                            }
                                        dialogBusy = false
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("btn_confirm_password_recovery")
                ) {
                    Text(if (dialogBusy) "Submitting..." else if (resetModeIsToken) "Reset Password" else "Submit")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !dialogBusy,
                    onClick = { showForgotDialog = false }
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun RegisterScreen(
    authRepository: AuthRepository,
    adManager: AdManager,
    onRegisterSuccess: () -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        adManager.setProtectedFlowActive(true)
        onDispose { adManager.setProtectedFlowActive(false) }
    }

    var fullName by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var mobileNumber by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var acceptedTerms by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(modifier = modifier.testTag("register_screen")) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ShyaamWordmark(showTagline = false)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Create Your Account",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "One unified account to help others directly or submit genuine bills for yourself or an immediate family member",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(18.dp))

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it; errorMessage = null },
                label = { Text("Full Name *") },
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_fullname")
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Public Display Name (optional)") },
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_displayname")
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = mobileNumber,
                onValueChange = { mobileNumber = it; errorMessage = null },
                label = { Text("Mobile Number *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_mobile")
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it; errorMessage = null },
                label = { Text("Email Address *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_email")
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = city,
                    onValueChange = { city = it; errorMessage = null },
                    label = { Text("City *") },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f).testTag("input_reg_city")
                )
                OutlinedTextField(
                    value = state,
                    onValueChange = { state = it; errorMessage = null },
                    label = { Text("State *") },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f).testTag("input_reg_state")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; errorMessage = null },
                label = { Text("Password (min. 8 characters) *") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_password")
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it; errorMessage = null },
                label = { Text("Confirm Password *") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().testTag("input_reg_confirm_password")
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = acceptedTerms,
                    onCheckedChange = { acceptedTerms = it; errorMessage = null },
                    enabled = !isLoading,
                    colors = CheckboxDefaults.colors(checkedColor = PrimaryForestGreen),
                    modifier = Modifier.testTag("checkbox_accept_terms")
                )
                Text(
                    text = "I accept the Shyaam Terms of Use, Privacy Policy, and understand Shyaam never handles money or payments.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    when {
                        fullName.isBlank() || mobileNumber.isBlank() || email.isBlank() || city.isBlank() || state.isBlank() ->
                            errorMessage = "Please complete all required fields."
                        password.length < 8 ->
                            errorMessage = "Password must be at least 8 characters long."
                        password != confirmPassword ->
                            errorMessage = "Passwords do not match."
                        !acceptedTerms ->
                            errorMessage = "Please accept the Terms of Use and Privacy Policy to continue."
                        else -> {
                            scope.launch {
                                isLoading = true
                                errorMessage = null
                                val res = authRepository.register(
                                    fullName = fullName,
                                    displayName = displayName.ifBlank { null },
                                    email = email,
                                    mobileNumber = mobileNumber,
                                    password = password,
                                    city = city,
                                    state = state
                                )
                                isLoading = false
                                res.onSuccess { onRegisterSuccess() }
                                    .onFailure { err -> errorMessage = err.message ?: "Registration failed." }
                            }
                        }
                    }
                },
                enabled = !isLoading,
                modifier = Modifier
                    .testTag("btn_submit_register")
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryForestGreen)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("Create Account")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Already have an account?", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onLoginClick, enabled = !isLoading) {
                    Text("Log In", color = PrimaryForestGreen, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
