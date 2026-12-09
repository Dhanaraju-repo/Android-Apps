package com.example.ui.screens

import android.util.Patterns
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.util.Log
import com.example.util.UserMetadataManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.AdminUserModel
import com.example.model.UserAccountStatus
import com.example.model.LoginHeaderConfigModel
import com.example.ui.components.AppscFooterMottoBar
import com.example.ui.components.AppscGroup2HeaderCard
import com.example.ui.components.AppscTopSlogan
import com.example.ui.components.AuthFlowType
import com.example.ui.components.AuthHeritageCarouselSection
import com.example.ui.components.AuthLoadingPhase
import com.example.ui.components.LuxuryAuthPalette
import com.example.ui.components.LuxuryInlineAuthStatusStrip
import com.example.ui.components.LuxuryOrbitalAuthEmblem
import com.example.ui.components.LuxurySilkShimmerOverlay
import com.example.util.AuthActionableAlert
import com.example.util.FirebaseAuthErrorHandler
import com.example.util.FirebaseSyncManager
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest

enum class CandidateAuthSubScreen {
    MAIN_LOGIN,
    EMAIL_LOGIN,
    EMAIL_SIGN_UP,
    FORGOT_PASSWORD
}

/**
 * Helper managing Firebase Authentication (Google One Tap, Email/Password Login,
 * Registration, Email Verification, Password Recovery, Safe Account Linking,
 * and Cloud Firestore User Profile & Subscription Preservation).
 */
object CandidateFirebaseAuthHelper {

    private val _authAndMetadataReady = MutableStateFlow(false)
    val authAndMetadataReadyFlow: StateFlow<Boolean> = _authAndMetadataReady.asStateFlow()

    /**
     * Preserves existing user profiles, subscription details, payment records,
     * learning progress, bookmarks, and practice history using Firebase UID as the
     * primary user identifier without overwriting existing user data.
     */
    fun finalizeAuthenticatedUserSession(
        firebaseUser: FirebaseUser?,
        fallbackEmail: String,
        fallbackName: String,
        appId: String,
        appName: String,
        onComplete: () -> Unit,
        onTenantValidationFailed: (String) -> Unit = {}
    ) {
        _authAndMetadataReady.value = false
        val normalizedAppId = com.example.util.TenantAuthManager.normalizeInternalAppId(appId)
        UserMetadataManager.orchestrateAuthAndFirestoreSync(
            firebaseUser = firebaseUser,
            fallbackEmail = fallbackEmail,
            fallbackName = fallbackName,
            appId = normalizedAppId,
            appName = appName,
            onComplete = { synchronizedProfile ->
                registerAdminUserEntry(
                    uid = synchronizedProfile.activeSessionId ?: "uid_${synchronizedProfile.email.hashCode()}",
                    appId = normalizedAppId,
                    name = synchronizedProfile.name,
                    email = synchronizedProfile.email,
                    phone = synchronizedProfile.phone,
                    isSubscribed = synchronizedProfile.isProSubscribed,
                    planTitle = synchronizedProfile.proPlanName,
                    expiry = synchronizedProfile.expiresAt
                )
                _authAndMetadataReady.value = true
                onComplete()
            },
            onTenantValidationFailed = { reason ->
                _authAndMetadataReady.value = false
                onTenantValidationFailed(reason)
            }
        )
    }

    private fun registerAdminUserEntry(
        uid: String,
        appId: String,
        name: String,
        email: String,
        phone: String,
        isSubscribed: Boolean,
        planTitle: String,
        expiry: Long
    ) {
        val normalizedAppId = com.example.util.TenantAuthManager.normalizeInternalAppId(appId)
        val existing = SampleData.findUserByGmail(email, normalizedAppId)
        SampleData.ensureAdminUser(
            AdminUserModel(
                id = uid,
                appId = normalizedAppId,
                name = name.ifBlank { existing?.name ?: "Candidate" },
                email = email,
                phone = phone.ifBlank { existing?.phone ?: "" },
                registeredAt = existing?.registeredAt ?: System.currentTimeMillis(),
                lastActiveAt = System.currentTimeMillis(),
                isPremium = isSubscribed,
                subscriptionPlan = planTitle,
                status = existing?.status ?: UserAccountStatus.ACTIVE,
                totalMcqsAttempted = existing?.totalMcqsAttempted ?: 0,
                totalMockTestsAttempted = existing?.totalMockTestsAttempted ?: 0,
                averageAccuracy = existing?.averageAccuracy ?: 0.0,
                activatedAt = existing?.activatedAt ?: System.currentTimeMillis(),
                expiresAt = expiry
            )
        )
    }
}

/**
 * Separate Email Login Screen with:
 * - Email address field
 * - Password field with Show/Hide password icon
 * - Login button (Firebase Email/Password Authentication)
 * - Forgot Password link
 * - Create Account link
 * - Resend Verification Email option when applicable
 */
@Composable
fun CandidateEmailLoginScreen(
    appName: String,
    appId: String,
    initialEmail: String = "",
    onLoginSuccess: () -> Unit,
    onNavigateToSignUp: (String) -> Unit,
    onNavigateToForgotPassword: (String) -> Unit,
    onBackToMainLogin: () -> Unit,
    onContinueWithGoogle: (String) -> Unit = { onBackToMainLogin() }
) {
    BackHandler(onBack = onBackToMainLogin)

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var email by remember { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var authPhase by remember { mutableStateOf(AuthLoadingPhase.IDLE) }
    val submitLock = remember { AtomicBoolean(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var unverifiedUser by remember { mutableStateOf<FirebaseUser?>(null) }
    var googleLinkedHintEmail by remember { mutableStateOf<String?>(null) }
    var googleLinkedConfirmed by remember { mutableStateOf(false) }
    var actionableAlert by remember { mutableStateOf<AuthActionableAlert?>(null) }

    fun resetLoginSubmitState() {
        isLoading = false
        authPhase = AuthLoadingPhase.IDLE
        submitLock.set(false)
    }

    // Watchdog prevents loading indicator from ever hanging indefinitely on stalled network/Auth calls
    LaunchedEffect(isLoading) {
        if (isLoading) {
            delay(15_000L)
            if (isLoading && authPhase != AuthLoadingPhase.SUCCESS) {
                resetLoginSubmitState()
                val cleanEmail = email.trim()
                val timeoutAlert = FirebaseAuthErrorHandler.buildTimeoutAlert(cleanEmail, appName)
                errorMessage = timeoutAlert.message
                actionableAlert = timeoutAlert
                if (cleanEmail.isNotBlank()) {
                    googleLinkedHintEmail = cleanEmail
                }
            }
        }
    }

    val goldBorderBrush = remember {
        Brush.linearGradient(
            listOf(Color(0xFFFFF3B0), Color(0xFFD4AF37), Color(0xFFB45309), Color(0xFFFDE68A))
        )
    }

    fun performEmailLogin() {
        if (isLoading || !submitLock.compareAndSet(false, true)) return
        focusManager.clearFocus()
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            submitLock.set(false)
            errorMessage = "Please enter a valid email address."
            return
        }
        if (password.length < 6) {
            submitLock.set(false)
            errorMessage = "Please enter your password (at least 6 characters)."
            return
        }

        isLoading = true
        authPhase = AuthLoadingPhase.VERIFYING
        errorMessage = null
        infoMessage = null
        googleLinkedHintEmail = null
        googleLinkedConfirmed = false
        actionableAlert = null

        val tenantAuth = try {
            FirebaseSyncManager.getTenantAuth(appId, context)
        } catch (e: Exception) {
            resetLoginSubmitState()
            val alert = FirebaseAuthErrorHandler.classifyAuthException(e, cleanEmail, appName)
            errorMessage = alert.message
            if (alert.showGoogleSignInAction) actionableAlert = alert
            return
        }

        val currentUser = tenantAuth.currentUser
        val hasGoogleOnlySameTenant = currentUser != null &&
            currentUser.email.equals(cleanEmail, ignoreCase = true) &&
            com.example.util.TenantAuthManager.isUserValidForActiveTenant(currentUser, appId, context) &&
            currentUser.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID } &&
            currentUser.providerData.none { it.providerId == EmailAuthProvider.PROVIDER_ID }

        // Do NOT attempt silent linkWithCredential or sign out a Google-only user during Email Login:
        // stop loading cleanly and guide user to Continue with Google or Reset / Set Password.
        if (hasGoogleOnlySameTenant) {
            resetLoginSubmitState()
            googleLinkedHintEmail = cleanEmail
            googleLinkedConfirmed = true
            errorMessage = null
            actionableAlert = FirebaseAuthErrorHandler.buildGoogleLinkedDetectedAlert(cleanEmail, appName)
            return
        }

        try {
            if (tenantAuth.currentUser != null) {
                try {
                    tenantAuth.signOut()
                } catch (_: Exception) {}
            }
            com.example.util.TenantAuthManager.configureAuthForTenant(tenantAuth, appId, context)
        } catch (e: Exception) {
            resetLoginSubmitState()
            errorMessage = "Unable to configure tenant authentication: ${e.localizedMessage ?: "Please try again."}"
            return
        }

        val taskHandled = AtomicBoolean(false)
        tenantAuth.signInWithEmailAndPassword(cleanEmail, password)
            .addOnCompleteListener { task ->
                if (!taskHandled.compareAndSet(false, true)) return@addOnCompleteListener
                if (task.isSuccessful) {
                    val user = task.result?.user ?: tenantAuth.currentUser
                    if (user != null && !user.isEmailVerified) {
                        unverifiedUser = user
                    }
                    authPhase = AuthLoadingPhase.PREPARING_WORKSPACE
                    CandidateFirebaseAuthHelper.finalizeAuthenticatedUserSession(
                        firebaseUser = user,
                        fallbackEmail = cleanEmail,
                        fallbackName = user?.displayName ?: "",
                        appId = appId,
                        appName = appName,
                        onComplete = {
                            authPhase = AuthLoadingPhase.SUCCESS
                            isLoading = false
                            submitLock.set(false)
                            onLoginSuccess()
                        },
                        onTenantValidationFailed = { err ->
                            resetLoginSubmitState()
                            errorMessage = err
                        }
                    )
                } else {
                    resetLoginSubmitState()
                    val ex = task.exception
                    val knownLocalTenantUser = SampleData.findUserByGmail(cleanEmail, appId) != null
                    val alert = FirebaseAuthErrorHandler.classifyAuthException(
                        exception = ex,
                        email = cleanEmail,
                        appName = appName,
                        isGoogleAccountKnownInTenant = knownLocalTenantUser,
                        isSignUpFlow = false
                    )
                    errorMessage = alert.message
                    if (alert.showGoogleSignInAction || alert.isGoogleAccountConflict) {
                        googleLinkedHintEmail = cleanEmail
                        googleLinkedConfirmed = alert.isGoogleAccountConflict
                        actionableAlert = alert
                    }

                    // Non-blocking secondary provider check when Email Enumeration Protection is disabled
                    if (alert.showGoogleSignInAction && !alert.isGoogleAccountConflict) {
                        try {
                            @Suppress("DEPRECATION")
                            tenantAuth.fetchSignInMethodsForEmail(cleanEmail)
                                .addOnSuccessListener { methodsResult ->
                                    val methods = methodsResult.signInMethods.orEmpty()
                                    if (GoogleAuthProvider.GOOGLE_SIGN_IN_METHOD in methods &&
                                        EmailAuthProvider.EMAIL_PASSWORD_SIGN_IN_METHOD !in methods
                                    ) {
                                        val confirmedAlert = FirebaseAuthErrorHandler.buildGoogleLinkedDetectedAlert(cleanEmail, appName)
                                        googleLinkedHintEmail = cleanEmail
                                        googleLinkedConfirmed = true
                                        errorMessage = confirmedAlert.message
                                        actionableAlert = confirmedAlert
                                    }
                                }
                        } catch (_: Exception) {}
                    }
                }
            }
            .addOnCanceledListener {
                if (taskHandled.compareAndSet(false, true)) {
                    resetLoginSubmitState()
                    errorMessage = "Email sign-in was cancelled. Please try again."
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("email_login_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AppscTopSlogan(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AppscGroup2HeaderCard(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AuthHeritageCarouselSection(
            appId = appId,
            carouselHeight = 204.dp,
            compactMode = false,
            initialPageIndex = 7
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = LuxuryAuthPalette.ChampagneSurface,
            border = BorderStroke(2.2.dp, goldBorderBrush),
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = onBackToMainLogin,
                        shape = CircleShape,
                        color = LuxuryAuthPalette.LavenderSurface,
                        border = BorderStroke(1.dp, LuxuryAuthPalette.LavenderBorder),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("email_login_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Login",
                                tint = LuxuryAuthPalette.PlumInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = LuxuryAuthPalette.BlushSurface,
                        border = BorderStroke(1.2.dp, LuxuryAuthPalette.BlushBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.MailOutline,
                                contentDescription = null,
                                tint = LuxuryAuthPalette.PlumInk,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "EMAIL LOGIN",
                                color = LuxuryAuthPalette.PlumInk,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(48.dp))
                }

                Text(
                    text = "Sign in with your registered Email & Password",
                    color = LuxuryAuthPalette.WarmInk,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                val currentError = errorMessage
                if (currentError != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LuxuryAuthPalette.BlushErrorSurface,
                        border = BorderStroke(1.1.dp, LuxuryAuthPalette.BlushErrorBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = LuxuryAuthPalette.RoseErrorAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = currentError,
                                color = LuxuryAuthPalette.RoseErrorInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                val currentInfo = infoMessage
                if (currentInfo != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LuxuryAuthPalette.SoftTealSurface,
                        border = BorderStroke(1.1.dp, LuxuryAuthPalette.SoftTealBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = LuxuryAuthPalette.DeepTeal,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = currentInfo,
                                color = LuxuryAuthPalette.DeepTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                val hintEmail = googleLinkedHintEmail
                if (hintEmail != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LuxuryAuthPalette.PeachSurface,
                        border = BorderStroke(1.3.dp, LuxuryAuthPalette.PeachBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_linked_guidance_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = Color(0xFFB45309),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (googleLinkedConfirmed) {
                                        "Google-Linked Account Detected"
                                    } else {
                                        "Previously Used Google Sign-In?"
                                    },
                                    color = Color(0xFF92400E),
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "If $hintEmail was registered with Google Sign-In, sign in with Google directly or reset your password to add an email login.",
                                color = Color(0xFF78350F),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                            val targetEmail = hintEmail.ifBlank { email.trim() }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onContinueWithGoogle(targetEmail) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF4A0E4E),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("guidance_continue_google_button")
                                ) {
                                    Text(
                                        text = "Use Google Sign-In",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onNavigateToForgotPassword(targetEmail) },
                                    border = BorderStroke(1.2.dp, Color(0xFFB45309)),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("guidance_reset_password_button")
                                ) {
                                    Text(
                                        text = "Reset / Set Password",
                                        color = Color(0xFF92400E),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        errorMessage = null
                        googleLinkedHintEmail = null
                        googleLinkedConfirmed = false
                    },
                    enabled = !isLoading,
                    label = { Text("Email Address", fontFamily = FontFamily.Serif) },
                    placeholder = { Text("candidate@example.com") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = "Email",
                            tint = Color(0xFF4A0E4E)
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LuxuryAuthPalette.PlumInk,
                        unfocusedBorderColor = LuxuryAuthPalette.ChampagneBorder,
                        focusedContainerColor = LuxuryAuthPalette.PeachSurface.copy(alpha = 0.55f),
                        unfocusedContainerColor = LuxuryAuthPalette.ChampagneSoft.copy(alpha = 0.6f),
                        focusedTextColor = LuxuryAuthPalette.WarmInk,
                        unfocusedTextColor = LuxuryAuthPalette.WarmInk
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("email_login_input")
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMessage = null
                    },
                    enabled = !isLoading,
                    label = { Text("Password", fontFamily = FontFamily.Serif) },
                    placeholder = { Text("Enter your password") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Password",
                            tint = Color(0xFF4A0E4E)
                        )
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { showPassword = !showPassword },
                            enabled = !isLoading,
                            modifier = Modifier.testTag("email_login_toggle_password")
                        ) {
                            Icon(
                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "Hide Password" else "Show Password",
                                tint = Color(0xFF4A0E4E)
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (!isLoading) performEmailLogin() }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LuxuryAuthPalette.PlumInk,
                        unfocusedBorderColor = LuxuryAuthPalette.ChampagneBorder,
                        focusedContainerColor = LuxuryAuthPalette.PeachSurface.copy(alpha = 0.55f),
                        unfocusedContainerColor = LuxuryAuthPalette.ChampagneSoft.copy(alpha = 0.6f),
                        focusedTextColor = LuxuryAuthPalette.WarmInk,
                        unfocusedTextColor = LuxuryAuthPalette.WarmInk
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("email_login_password_input")
                )

                // Login Button with bespoke luxury orbital emblem & silk highlight
                val loginButtonScale by animateFloatAsState(
                    targetValue = if (isLoading) 0.985f else 1f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                    label = "emailLoginBtnScale"
                )
                Surface(
                    onClick = { if (!isLoading) performEmailLogin() },
                    enabled = !isLoading,
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent,
                    border = BorderStroke(1.4.dp, Color(0xFFD4AF37)),
                    shadowElevation = if (isLoading) 2.dp else 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .graphicsLayer {
                            scaleX = loginButtonScale
                            scaleY = loginButtonScale
                        }
                        .testTag("email_login_submit_button")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    if (isLoading) {
                                        listOf(Color(0xFF5D1A53), Color(0xFF3E0B42))
                                    } else {
                                        listOf(Color(0xFF6B1D60), Color(0xFF430D4B))
                                    }
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        LuxurySilkShimmerOverlay(
                            active = isLoading && authPhase != AuthLoadingPhase.SUCCESS,
                            shimmerColor = LuxuryAuthPalette.ChampagneSurface,
                            modifier = Modifier.matchParentSize()
                        )
                        AnimatedContent(
                            targetState = Pair(isLoading, authPhase),
                            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
                            label = "emailLoginBtnContent",
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) { (loading, phase) ->
                            if (loading || phase == AuthLoadingPhase.SUCCESS) {
                                val label = when (phase) {
                                    AuthLoadingPhase.PREPARING_WORKSPACE -> "Preparing workspace…"
                                    AuthLoadingPhase.SUCCESS -> "Signed in securely"
                                    else -> "Verifying credentials…"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (phase == AuthLoadingPhase.SUCCESS) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Signed in",
                                            tint = LuxuryAuthPalette.SoftTealSurface,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .testTag("email_login_loading_spinner")
                                        )
                                    } else {
                                        LuxuryOrbitalAuthEmblem(
                                            size = 20.dp,
                                            primaryArcColor = Color(0xFFFDE68A),
                                            secondaryArcColor = LuxuryAuthPalette.BlushSurface,
                                            coreColor = LuxuryAuthPalette.ChampagneSurface,
                                            modifier = Modifier.testTag("email_login_loading_spinner")
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = label,
                                        color = LuxuryAuthPalette.ChampagneSurface,
                                        fontSize = 14.5.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Login,
                                        contentDescription = null,
                                        tint = LuxuryAuthPalette.ChampagneSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Login with Email",
                                        color = LuxuryAuthPalette.ChampagneSurface,
                                        fontSize = 15.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                LuxuryInlineAuthStatusStrip(
                    phase = authPhase,
                    flowType = AuthFlowType.EMAIL_SIGN_IN,
                    appName = appName
                )

                if (unverifiedUser != null) {
                    TextButton(
                        onClick = {
                            unverifiedUser?.sendEmailVerification()?.addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    infoMessage = "Verification email resent to ${email.trim()}."
                                } else {
                                    errorMessage = "Could not resend verification email. Please try again."
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.MarkEmailUnread,
                            contentDescription = null,
                            tint = Color(0xFFB45309),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Resend Verification Email",
                            color = Color(0xFFB45309),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            textDecoration = TextDecoration.Underline
                        )
                    }
                }

                // Forgot Password Link
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !isLoading) { onNavigateToForgotPassword(email) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("email_login_forgot_password_link"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color(0xFF4A0E4E),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Forgot Password?",
                        color = Color(0xFF4A0E4E),
                        fontSize = 13.5.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline
                    )
                }

                HorizontalDivider(color = Color(0xFFD4AF37).copy(alpha = 0.4f))

                // Create Account Link
                Surface(
                    onClick = { if (!isLoading) onNavigateToSignUp(email) },
                    enabled = !isLoading,
                    shape = RoundedCornerShape(50),
                    color = Color(0xFFFEF6F6),
                    border = BorderStroke(1.4.dp, Color(0xFF4A0E4E)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("email_login_create_account_link")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAddAlt1,
                            contentDescription = null,
                            tint = Color(0xFF4A0E4E),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Create New Account (Sign Up)",
                            color = Color(0xFF4A0E4E),
                            fontSize = 13.5.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = Color(0xFF4A0E4E),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                    TextButton(onClick = onBackToMainLogin) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = Color(0xFF4A0E4E),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Back to Candidate Login Options",
                        color = Color(0xFF4A0E4E),
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    actionableAlert?.let { alert ->
        AuthActionableAlertDialog(
            alert = alert,
            onDismiss = { actionableAlert = null },
            onSignInWithGoogle = { targetEmail ->
                actionableAlert = null
                onContinueWithGoogle(targetEmail)
            },
            onResetPassword = { targetEmail ->
                actionableAlert = null
                onNavigateToForgotPassword(targetEmail)
            },
            onCreateAccount = { targetEmail ->
                actionableAlert = null
                onNavigateToSignUp(targetEmail)
            }
        )
    }
}

/**
 * Separate Email Sign Up (Registration) Screen with:
 * - Full Name
 * - Email Address
 * - Password & Confirm Password with Show/Hide toggles
 * - Create Account button
 * - Email validation, Password validation, Password confirmation
 * - Firebase account creation + Email verification + Resend verification email
 * - Clear success and error messages
 * - Back to Login
 */
@Composable
fun CandidateEmailSignUpScreen(
    appName: String,
    appId: String,
    initialEmail: String = "",
    onSignUpComplete: () -> Unit,
    onBackToLogin: (String) -> Unit,
    onContinueWithGoogle: (String) -> Unit = { onBackToLogin(it) },
    onNavigateToForgotPassword: (String) -> Unit = { onBackToLogin(it) }
) {
    BackHandler { onBackToLogin(initialEmail) }

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var authPhase by remember { mutableStateOf(AuthLoadingPhase.IDLE) }
    val submitLock = remember { AtomicBoolean(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var actionableAlert by remember { mutableStateOf<AuthActionableAlert?>(null) }
    var createdUser by remember { mutableStateOf<FirebaseUser?>(null) }
    var verificationEmailSent by remember { mutableStateOf(false) }
    var resendStatusMessage by remember { mutableStateOf<String?>(null) }
    var verificationEmailError by remember { mutableStateOf(false) }

    fun resetSignUpSubmitState() {
        isLoading = false
        authPhase = AuthLoadingPhase.IDLE
        submitLock.set(false)
    }

    // Watchdog prevents Sign-Up loading indicator from hanging indefinitely
    LaunchedEffect(isLoading) {
        if (isLoading) {
            delay(15_000L)
            if (isLoading) {
                resetSignUpSubmitState()
                val timeoutAlert = FirebaseAuthErrorHandler.buildTimeoutAlert(email.trim(), appName, isSignUpFlow = true)
                errorMessage = timeoutAlert.message
                actionableAlert = timeoutAlert
            }
        }
    }

    val goldBorderBrush = remember {
        Brush.linearGradient(
            listOf(Color(0xFFFFF3B0), Color(0xFFD4AF37), Color(0xFFB45309), Color(0xFFFDE68A))
        )
    }

    fun completeRegistration(user: FirebaseUser) {
        authPhase = AuthLoadingPhase.PREPARING_WORKSPACE
        val profileUpdates = UserProfileChangeRequest.Builder()
            .setDisplayName(fullName.trim())
            .build()
        user.updateProfile(profileUpdates)
            .addOnCompleteListener { profileTask ->
                if (!profileTask.isSuccessful) {
                    Log.w("CandidateEmailAuth", "Could not update the new user's display name", profileTask.exception)
                }
                user.sendEmailVerification()
                    .addOnCompleteListener { verificationTask ->
                        CandidateFirebaseAuthHelper.finalizeAuthenticatedUserSession(
                            firebaseUser = user,
                            fallbackEmail = email.trim(),
                            fallbackName = fullName.trim(),
                            appId = appId,
                            appName = appName,
                            onComplete = {
                                resetSignUpSubmitState()
                                createdUser = user
                                verificationEmailSent = verificationTask.isSuccessful
                                verificationEmailError = !verificationTask.isSuccessful
                                resendStatusMessage = null
                            },
                            onTenantValidationFailed = { err ->
                                resetSignUpSubmitState()
                                errorMessage = err
                            }
                        )
                    }
            }
    }

    fun performRegistration() {
        if (isLoading || !submitLock.compareAndSet(false, true)) return
        focusManager.clearFocus()
        val cleanName = fullName.trim()
        val cleanEmail = email.trim()

        if (cleanName.length < 2) {
            submitLock.set(false)
            errorMessage = "Please enter your full name."
            return
        }
        if (cleanEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            submitLock.set(false)
            errorMessage = "Please enter a valid email address."
            return
        }
        if (password.length < 6) {
            submitLock.set(false)
            errorMessage = "Password must be at least 6 characters long."
            return
        }
        if (password != confirmPassword) {
            submitLock.set(false)
            errorMessage = "Passwords do not match. Please re-check your confirmation password."
            return
        }

        isLoading = true
        authPhase = AuthLoadingPhase.VERIFYING
        errorMessage = null
        resendStatusMessage = null

        val tenantAuth = try {
            FirebaseSyncManager.getTenantAuth(appId, context)
        } catch (e: Exception) {
            resetSignUpSubmitState()
            errorMessage = "Tenant authentication setup failed: ${e.message}"
            return
        }

        val currentUser = tenantAuth.currentUser
        val hasGoogleOnlySameTenant = currentUser != null &&
            currentUser.email.equals(cleanEmail, ignoreCase = true) &&
            com.example.util.TenantAuthManager.isUserValidForActiveTenant(currentUser, appId, context) &&
            currentUser.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID } &&
            currentUser.providerData.none { it.providerId == EmailAuthProvider.PROVIDER_ID }

        fun executeCreateEmailAccount() {
            try {
                if (tenantAuth.currentUser != null) {
                    try {
                        tenantAuth.signOut()
                    } catch (_: Exception) {}
                }
                com.example.util.TenantAuthManager.configureAuthForTenant(tenantAuth, appId, context)
            } catch (e: Exception) {
                resetSignUpSubmitState()
                errorMessage = "Unable to configure tenant authentication: ${e.localizedMessage ?: "Please try again."}"
                return
            }
            val signUpHandled = AtomicBoolean(false)
            tenantAuth.createUserWithEmailAndPassword(cleanEmail, password)
                .addOnCompleteListener { task ->
                    if (!signUpHandled.compareAndSet(false, true)) return@addOnCompleteListener
                    if (task.isSuccessful) {
                        val user = task.result?.user
                        if (user == null) {
                            resetSignUpSubmitState()
                            errorMessage = "Your account could not be initialized. Please try again."
                            return@addOnCompleteListener
                        }
                        completeRegistration(user)
                    } else {
                        resetSignUpSubmitState()
                        val knownLocalUser = SampleData.findUserByGmail(cleanEmail, appId) != null
                        val alert = FirebaseAuthErrorHandler.classifyAuthException(
                            exception = task.exception,
                            email = cleanEmail,
                            appName = appName,
                            isGoogleAccountKnownInTenant = knownLocalUser,
                            isSignUpFlow = true
                        )
                        errorMessage = alert.message
                        if (alert.showGoogleSignInAction) {
                            actionableAlert = alert
                        }
                    }
                }
                .addOnCanceledListener {
                    if (signUpHandled.compareAndSet(false, true)) {
                        resetSignUpSubmitState()
                        errorMessage = "Account creation was cancelled. Please try again."
                    }
                }
        }

        // Safe account linking ONLY if user is already Google-signed-in within the exact same tenant
        if (hasGoogleOnlySameTenant) {
            val linkHandled = AtomicBoolean(false)
            val credential = EmailAuthProvider.getCredential(cleanEmail, password)
            currentUser!!.linkWithCredential(credential)
                .addOnCompleteListener { linkTask ->
                    if (!linkHandled.compareAndSet(false, true)) return@addOnCompleteListener
                    if (linkTask.isSuccessful) {
                        val user = linkTask.result?.user ?: currentUser
                        completeRegistration(user)
                    } else {
                        resetSignUpSubmitState()
                        val alert = FirebaseAuthErrorHandler.classifyAuthException(
                            exception = linkTask.exception,
                            email = cleanEmail,
                            appName = appName,
                            isGoogleAccountKnownInTenant = true,
                            isSignUpFlow = true
                        )
                        errorMessage = alert.message
                        actionableAlert = alert
                    }
                }
                .addOnCanceledListener {
                    if (linkHandled.compareAndSet(false, true)) {
                        resetSignUpSubmitState()
                        errorMessage = "Account linking was cancelled. Please try again."
                    }
                }
            return
        }

        executeCreateEmailAccount()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("email_signup_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AppscTopSlogan(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AppscGroup2HeaderCard(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AuthHeritageCarouselSection(
            appId = appId,
            carouselHeight = 204.dp,
            compactMode = false,
            initialPageIndex = 7
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFFFCF6E8),
            border = BorderStroke(2.2.dp, goldBorderBrush),
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = { onBackToLogin(email) },
                        shape = CircleShape,
                        color = Color(0xFFF3E8FF),
                        border = BorderStroke(1.dp, Color(0xFF4A0E4E).copy(alpha = 0.4f)),
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("signup_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Login",
                                tint = Color(0xFF4A0E4E),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFFDF2F4),
                        border = BorderStroke(1.2.dp, Color(0xFF9D174D))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonAddAlt1,
                                contentDescription = null,
                                tint = Color(0xFF4A0E4E),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CREATE NEW ACCOUNT",
                                color = Color(0xFF4A0E4E),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(36.dp))
                }

                if (createdUser != null || verificationEmailSent) {
                    // Registration & Verification Sent Confirmation State
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFECFDF5),
                        border = BorderStroke(1.4.dp, Color(0xFF10B981)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MarkEmailRead,
                                contentDescription = null,
                                tint = Color(0xFF059669),
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Account Created Successfully!",
                                color = Color(0xFF065F46),
                                fontSize = 16.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (verificationEmailSent) {
                                    "A verification link has been sent to ${email.trim()}. Please verify your email address to secure your $appName account."
                                } else {
                                    "Your account was created, but its verification email has not been sent yet. Please check your connection and resend it."
                                },
                                color = if (verificationEmailSent) Color(0xFF047857) else Color(0xFF991B1B),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center
                            )
                            val currentStatusMsg = resendStatusMessage
                            if (currentStatusMsg != null) {
                                Text(
                                    text = currentStatusMsg,
                                    color = if (verificationEmailError) Color(0xFF991B1B) else Color(0xFF065F46),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            com.example.util.TenantAuthManager.configureAuthForTenant(FirebaseSyncManager.auth, appId, context)
                            createdUser?.sendEmailVerification()?.addOnCompleteListener { task ->
                                verificationEmailError = !task.isSuccessful
                                resendStatusMessage = if (task.isSuccessful) {
                                    "✓ Verification email resent to ${email.trim()}"
                                } else {
                                    "Could not resend the verification email. Check your connection and try again."
                                }
                            }
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.4.dp, Color(0xFF4A0E4E)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("resend_verification_email_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = Color(0xFF4A0E4E),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Resend Verification Email",
                            color = Color(0xFF4A0E4E),
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = onSignUpComplete,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A0E4E)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("signup_continue_button")
                    ) {
                        Text(
                            text = "Continue to Preparation Portal",
                            color = Color.White,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp
                        )
                    }
                } else {
                    Text(
                        text = "Register your candidate profile for synced syllabus, mock tests & subscriptions",
                        color = Color(0xFF1E1B4B),
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Serif,
                        textAlign = TextAlign.Center
                    )

                    val currentError = errorMessage
                    if (currentError != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFEF2F2),
                            border = BorderStroke(1.dp, Color(0xFFF87171)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = Color(0xFFDC2626),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = currentError,
                                    color = Color(0xFF991B1B),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = fullName,
                        onValueChange = {
                            fullName = it
                            errorMessage = null
                        },
                        enabled = !isLoading,
                        label = { Text("Full Name", fontFamily = FontFamily.Serif) },
                        placeholder = { Text("Enter your full name") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "Full Name",
                                tint = Color(0xFF4A0E4E)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4A0E4E),
                            unfocusedBorderColor = Color(0xFFD4AF37),
                            focusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            unfocusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            focusedTextColor = LuxuryAuthPalette.WarmInk,
                            unfocusedTextColor = LuxuryAuthPalette.WarmInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("signup_full_name_input")
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it
                            errorMessage = null
                        },
                        enabled = !isLoading,
                        label = { Text("Email Address", fontFamily = FontFamily.Serif) },
                        placeholder = { Text("candidate@example.com") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = "Email Address",
                                tint = Color(0xFF4A0E4E)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4A0E4E),
                            unfocusedBorderColor = Color(0xFFD4AF37),
                            focusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            unfocusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            focusedTextColor = LuxuryAuthPalette.WarmInk,
                            unfocusedTextColor = LuxuryAuthPalette.WarmInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("signup_email_input")
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMessage = null
                        },
                        enabled = !isLoading,
                        label = { Text("Password", fontFamily = FontFamily.Serif) },
                        placeholder = { Text("Minimum 6 characters") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Password",
                                tint = Color(0xFF4A0E4E)
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showPassword = !showPassword },
                                enabled = !isLoading,
                                modifier = Modifier.testTag("signup_toggle_password")
                            ) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "Hide Password" else "Show Password",
                                    tint = Color(0xFF4A0E4E)
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4A0E4E),
                            unfocusedBorderColor = Color(0xFFD4AF37),
                            focusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            unfocusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            focusedTextColor = LuxuryAuthPalette.WarmInk,
                            unfocusedTextColor = LuxuryAuthPalette.WarmInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("signup_password_input")
                    )

                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            errorMessage = null
                        },
                        enabled = !isLoading,
                        label = { Text("Confirm Password", fontFamily = FontFamily.Serif) },
                        placeholder = { Text("Re-enter password") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = "Confirm Password",
                                tint = Color(0xFF4A0E4E)
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showConfirmPassword = !showConfirmPassword },
                                enabled = !isLoading,
                                modifier = Modifier.testTag("signup_toggle_confirm_password")
                            ) {
                                Icon(
                                    imageVector = if (showConfirmPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showConfirmPassword) "Hide Password" else "Show Password",
                                    tint = Color(0xFF4A0E4E)
                                )
                            }
                        },
                        visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { if (!isLoading) performRegistration() }
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4A0E4E),
                            unfocusedBorderColor = Color(0xFFD4AF37),
                            focusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            unfocusedContainerColor = LuxuryAuthPalette.ChampagneSurface,
                            focusedTextColor = LuxuryAuthPalette.WarmInk,
                            unfocusedTextColor = LuxuryAuthPalette.WarmInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("signup_confirm_password_input")
                    )

                    // Create Account Button with bespoke luxury loading experience
                    val signUpBtnScale by animateFloatAsState(
                        targetValue = if (isLoading) 0.985f else 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                        label = "signUpBtnScale"
                    )
                    Surface(
                        onClick = { if (!isLoading) performRegistration() },
                        enabled = !isLoading,
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        border = BorderStroke(1.4.dp, Color(0xFFD4AF37)),
                        shadowElevation = if (isLoading) 2.dp else 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .graphicsLayer {
                                scaleX = signUpBtnScale
                                scaleY = signUpBtnScale
                            }
                            .testTag("signup_submit_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        if (isLoading) {
                                            listOf(Color(0xFF5D1A53), Color(0xFF3E0B42))
                                        } else {
                                            listOf(Color(0xFF6B1D60), Color(0xFF430D4B))
                                        }
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            LuxurySilkShimmerOverlay(
                                active = isLoading,
                                shimmerColor = LuxuryAuthPalette.ChampagneSurface,
                                modifier = Modifier.matchParentSize()
                            )
                            AnimatedContent(
                                targetState = Pair(isLoading, authPhase),
                                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
                                label = "signUpBtnContent"
                            ) { (loading, phase) ->
                                if (loading) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        LuxuryOrbitalAuthEmblem(
                                            size = 20.dp,
                                            primaryArcColor = Color(0xFFFDE68A),
                                            secondaryArcColor = LuxuryAuthPalette.BlushSurface,
                                            coreColor = LuxuryAuthPalette.ChampagneSurface,
                                            modifier = Modifier.testTag("signup_loading_spinner")
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = if (phase == AuthLoadingPhase.PREPARING_WORKSPACE) {
                                                "Finalizing profile…"
                                            } else {
                                                "Creating account…"
                                            },
                                            color = LuxuryAuthPalette.ChampagneSurface,
                                            fontSize = 14.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PersonAddAlt1,
                                            contentDescription = null,
                                            tint = LuxuryAuthPalette.ChampagneSurface,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Create Account",
                                            color = LuxuryAuthPalette.ChampagneSurface,
                                            fontSize = 15.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LuxuryInlineAuthStatusStrip(
                        phase = authPhase,
                        flowType = AuthFlowType.EMAIL_SIGN_UP,
                        appName = appName
                    )
                }

                // Back to Login
                TextButton(
                    onClick = { onBackToLogin(email) },
                    modifier = Modifier.testTag("signup_back_to_login_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = Color(0xFF4A0E4E),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Back to Login",
                        color = Color(0xFF4A0E4E),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    actionableAlert?.let { alert ->
        AuthActionableAlertDialog(
            alert = alert,
            onDismiss = { actionableAlert = null },
            onSignInWithGoogle = { targetEmail ->
                actionableAlert = null
                onContinueWithGoogle(targetEmail)
            },
            onResetPassword = { targetEmail ->
                actionableAlert = null
                onNavigateToForgotPassword(targetEmail)
            }
        )
    }
}

/**
 * Complete Firebase Password Recovery Screen:
 * - Email input
 * - Send Reset Link
 * - Firebase password reset email
 * - Privacy-preserving confirmation screen (does NOT disclose whether an email address is registered)
 * - Resend option
 * - Back to Login
 */
@Composable
fun CandidateForgotPasswordScreen(
    appId: String,
    initialEmail: String = "",
    onBackToLogin: (String) -> Unit
) {
    BackHandler { onBackToLogin(initialEmail) }

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var email by remember { mutableStateOf(initialEmail) }
    var isLoading by remember { mutableStateOf(false) }
    var authPhase by remember { mutableStateOf(AuthLoadingPhase.IDLE) }
    val submitLock = remember { AtomicBoolean(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var resetLinkDispatched by remember { mutableStateOf(false) }
    var resendCount by remember { mutableIntStateOf(0) }

    fun resetPasswordRecoveryState() {
        isLoading = false
        authPhase = AuthLoadingPhase.IDLE
        submitLock.set(false)
    }

    // Watchdog prevents Password Recovery loading indicator from hanging indefinitely
    LaunchedEffect(isLoading) {
        if (isLoading) {
            delay(15_000L)
            if (isLoading) {
                resetPasswordRecoveryState()
                errorMessage = "Password reset request timed out. Please check your connection and try again."
            }
        }
    }

    val goldBorderBrush = remember {
        Brush.linearGradient(
            listOf(Color(0xFFFFF3B0), Color(0xFFD4AF37), Color(0xFFB45309), Color(0xFFFDE68A))
        )
    }

    fun sendPasswordReset(isResend: Boolean = false) {
        if (isLoading || !submitLock.compareAndSet(false, true)) return
        focusManager.clearFocus()
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            submitLock.set(false)
            errorMessage = "Please enter a valid email address."
            return
        }

        isLoading = true
        authPhase = AuthLoadingPhase.VERIFYING
        errorMessage = null

        val resetContext = context.applicationContext ?: context
        val tenantAuth = try {
            FirebaseSyncManager.getTenantAuth(appId, resetContext)
        } catch (e: Exception) {
            resetPasswordRecoveryState()
            errorMessage = "Tenant authentication setup failed: ${e.message}"
            return
        }
        val resetHandled = AtomicBoolean(false)
        tenantAuth.sendPasswordResetEmail(cleanEmail)
            .addOnCompleteListener { task ->
                if (!resetHandled.compareAndSet(false, true)) return@addOnCompleteListener
                resetPasswordRecoveryState()
                if (task.isSuccessful) {
                    // Keep the response generic so it does not disclose whether the email is registered.
                    resetLinkDispatched = true
                    if (isResend) {
                        resendCount++
                    }
                } else {
                    val raw = task.exception?.localizedMessage.orEmpty()
                    errorMessage = if (
                        raw.contains("INVALID_TENANT_ID", ignoreCase = true) ||
                        raw.contains("TENANT", ignoreCase = true) ||
                        raw.contains("OPERATION_NOT_ALLOWED", ignoreCase = true)
                    ) {
                        mapFirebaseAuthError(task.exception)
                    } else {
                        "We couldn't send the password reset email. Check your connection and try again."
                    }
                }
            }
            .addOnCanceledListener {
                if (resetHandled.compareAndSet(false, true)) {
                    resetPasswordRecoveryState()
                    errorMessage = "Password reset request was cancelled. Please try again."
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("forgot_password_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AppscTopSlogan(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AppscGroup2HeaderCard(
            config = SampleData.getLoginHeaderConfigForApp(appId)
        )

        AuthHeritageCarouselSection(
            appId = appId,
            carouselHeight = 204.dp,
            compactMode = false,
            initialPageIndex = 7
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFFFCF6E8),
            border = BorderStroke(2.2.dp, goldBorderBrush),
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = { onBackToLogin(email) },
                        shape = CircleShape,
                        color = Color(0xFFF3E8FF),
                        border = BorderStroke(1.dp, Color(0xFF4A0E4E).copy(alpha = 0.4f)),
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("forgot_password_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Login",
                                tint = Color(0xFF4A0E4E),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFFDF2F4),
                        border = BorderStroke(1.2.dp, Color(0xFF9D174D))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockReset,
                                contentDescription = null,
                                tint = Color(0xFF4A0E4E),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "PASSWORD RECOVERY",
                                color = Color(0xFF4A0E4E),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(36.dp))
                }

                if (resetLinkDispatched) {
                    // Confirmation Screen (Privacy-preserving: does not disclose whether email is registered)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFECFDF5),
                        border = BorderStroke(1.4.dp, Color(0xFF10B981)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MarkEmailRead,
                                contentDescription = null,
                                tint = Color(0xFF059669),
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Check Your Email Inbox",
                                color = Color(0xFF065F46),
                                fontSize = 16.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "If an account is associated with ${email.trim()}, a password reset link has been sent. Please follow the instructions in the email to set a new password.",
                                color = Color(0xFF047857),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center
                            )
                            if (errorMessage != null) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    color = Color(0xFF991B1B),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (resendCount > 0) {
                                Text(
                                    text = "✓ Reset link request resent ($resendCount)",
                                    color = Color(0xFF065F46),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { if (!isLoading) sendPasswordReset(isResend = true) },
                        enabled = !isLoading,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.4.dp, Color(0xFF4A0E4E)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("forgot_password_resend_button")
                    ) {
                        if (isLoading) {
                            LuxuryOrbitalAuthEmblem(
                                size = 18.dp,
                                primaryArcColor = LuxuryAuthPalette.GoldAccent,
                                secondaryArcColor = LuxuryAuthPalette.LavenderAccent,
                                coreColor = LuxuryAuthPalette.PlumInk,
                                modifier = Modifier.testTag("forgot_password_loading_spinner")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sending reset link…",
                                color = Color(0xFF4A0E4E),
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = Color(0xFF4A0E4E),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Resend Reset Link",
                                color = Color(0xFF4A0E4E),
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Enter your email address below and we will send you a secure password reset link.",
                        color = Color(0xFF1E1B4B),
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Serif,
                        textAlign = TextAlign.Center
                    )

                    val currentError = errorMessage
                    if (currentError != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFEF2F2),
                            border = BorderStroke(1.dp, Color(0xFFF87171)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = Color(0xFFDC2626),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = currentError,
                                    color = Color(0xFF991B1B),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it
                            errorMessage = null
                        },
                        enabled = !isLoading,
                        label = { Text("Email Address", fontFamily = FontFamily.Serif) },
                        placeholder = { Text("candidate@example.com") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = "Email Address",
                                tint = Color(0xFF4A0E4E)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { if (!isLoading) sendPasswordReset(isResend = false) }
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LuxuryAuthPalette.PlumInk,
                            unfocusedBorderColor = LuxuryAuthPalette.ChampagneBorder,
                            focusedContainerColor = LuxuryAuthPalette.PeachSurface.copy(alpha = 0.55f),
                            unfocusedContainerColor = LuxuryAuthPalette.ChampagneSoft.copy(alpha = 0.6f),
                            focusedTextColor = LuxuryAuthPalette.WarmInk,
                            unfocusedTextColor = LuxuryAuthPalette.WarmInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_password_email_input")
                    )

                    val resetBtnScale by animateFloatAsState(
                        targetValue = if (isLoading) 0.985f else 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                        label = "resetBtnScale"
                    )
                    Surface(
                        onClick = { if (!isLoading) sendPasswordReset(isResend = false) },
                        enabled = !isLoading,
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        border = BorderStroke(1.4.dp, Color(0xFFD4AF37)),
                        shadowElevation = if (isLoading) 2.dp else 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .graphicsLayer {
                                scaleX = resetBtnScale
                                scaleY = resetBtnScale
                            }
                            .testTag("forgot_password_send_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        if (isLoading) {
                                            listOf(Color(0xFF5D1A53), Color(0xFF3E0B42))
                                        } else {
                                            listOf(Color(0xFF6B1D60), Color(0xFF430D4B))
                                        }
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            LuxurySilkShimmerOverlay(
                                active = isLoading,
                                shimmerColor = LuxuryAuthPalette.ChampagneSurface,
                                modifier = Modifier.matchParentSize()
                            )
                            if (isLoading) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    LuxuryOrbitalAuthEmblem(
                                        size = 20.dp,
                                        primaryArcColor = Color(0xFFFDE68A),
                                        secondaryArcColor = LuxuryAuthPalette.BlushSurface,
                                        coreColor = LuxuryAuthPalette.ChampagneSurface,
                                        modifier = Modifier.testTag("forgot_password_loading_spinner")
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Sending reset link…",
                                        color = LuxuryAuthPalette.ChampagneSurface,
                                        fontSize = 14.5.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        tint = LuxuryAuthPalette.ChampagneSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Send Reset Link",
                                        color = LuxuryAuthPalette.ChampagneSurface,
                                        fontSize = 15.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    LuxuryInlineAuthStatusStrip(
                        phase = authPhase,
                        flowType = AuthFlowType.PASSWORD_RESET,
                        appName = "Account"
                    )
                }

                // Back to Login
                TextButton(
                    onClick = { onBackToLogin(email) },
                    modifier = Modifier.testTag("forgot_password_back_to_login_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = Color(0xFF4A0E4E),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Back to Login",
                        color = Color(0xFF4A0E4E),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun AuthActionableAlertDialog(
    alert: AuthActionableAlert,
    onDismiss: () -> Unit,
    onSignInWithGoogle: ((String) -> Unit)? = null,
    onResetPassword: ((String) -> Unit)? = null,
    onCreateAccount: ((String) -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("auth_actionable_alert_dialog"),
        containerColor = Color(0xFFFCF6E8),
        icon = {
            Icon(
                imageVector = if (alert.isGoogleAccountConflict) Icons.Default.Info else Icons.Default.WarningAmber,
                contentDescription = null,
                tint = Color(0xFF4A0E4E),
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = alert.title,
                color = Color(0xFF4A0E4E),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = alert.message,
                    color = Color(0xFF1E1B4B),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                if (alert.errorCode.isNotBlank() && alert.errorCode != "UNKNOWN_AUTH_ERROR") {
                    Text(
                        text = "Code: ${alert.errorCode}",
                        color = Color(0xFF64748B),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (alert.showGoogleSignInAction && onSignInWithGoogle != null) {
                        Button(
                            onClick = { onSignInWithGoogle(alert.emailHint) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF4A0E4E),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("alert_sign_in_with_google_button")
                        ) {
                            Text(
                                text = "Sign in with Google",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                    if (alert.showResetPasswordAction && onResetPassword != null) {
                        OutlinedButton(
                            onClick = { onResetPassword(alert.emailHint) },
                            border = BorderStroke(1.2.dp, Color(0xFFB45309)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("alert_reset_password_button")
                        ) {
                            Text(
                                text = "Reset / Set Password",
                                color = Color(0xFF92400E),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                    if (alert.showCreateAccountAction && onCreateAccount != null) {
                        OutlinedButton(
                            onClick = { onCreateAccount(alert.emailHint) },
                            border = BorderStroke(1.2.dp, Color(0xFF4A0E4E)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("alert_create_account_button")
                        ) {
                            Text(
                                text = "Create New Account",
                                color = Color(0xFF4A0E4E),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("alert_dismiss_button")
            ) {
                Text(
                    text = "Close",
                    color = Color(0xFF4A0E4E),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

private fun mapFirebaseAuthError(exception: Exception?): String {
    return FirebaseAuthErrorHandler.classifyAuthException(exception).message
}
