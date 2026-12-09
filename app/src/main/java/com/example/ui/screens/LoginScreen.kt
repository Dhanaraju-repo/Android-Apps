package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import coil.size.Precision
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.data.SampleData
import com.example.model.LoginBgImageModel
import com.example.model.LoginQuotationModel
import com.example.repository.CulturalCarouselRepository
import com.example.ui.components.*
import com.example.ui.theme.LocalAppConfig
import com.example.util.FirebaseSyncManager
import com.example.util.TenantAuthManager
import com.example.util.AuthActionableAlert
import com.example.util.FirebaseAuthErrorHandler
import androidx.credentials.GetCredentialResponse
import com.example.model.LoginHeaderConfigModel
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.util.GoogleOneTapAuthManager
import java.util.concurrent.atomic.AtomicBoolean


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    onBack: () -> Unit = {},
    onNavigateToAdminDashboard: () -> Unit = {}
) {
    val config = LocalAppConfig.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isSigningIn by remember { mutableStateOf(false) }
    var authLoadingPhase by remember { mutableStateOf(AuthLoadingPhase.IDLE) }
    var activeAuthFlow by remember { mutableStateOf(AuthFlowType.ONE_TAP) }
    val authTapLock = remember { AtomicBoolean(false) }
    var useStandardGoogleSignIn by remember(config.appId) { mutableStateOf(false) }
    var loginSuccessVisible by remember { mutableStateOf(false) }
    var activeSubScreen by remember { mutableStateOf(CandidateAuthSubScreen.MAIN_LOGIN) }
    var sharedEmailState by remember { mutableStateOf("") }
    var showSupportDialog by remember { mutableStateOf(false) }
    var googleAuthAlert by remember { mutableStateOf<AuthActionableAlert?>(null) }
    var inlineGoogleError by remember { mutableStateOf<AuthActionableAlert?>(null) }

    // Pre-warm tenant auth configuration so One-Tap & Sign-In taps respond immediately
    LaunchedEffect(config.appId) {
        try {
            TenantAuthManager.ensureInitialized(context)
        } catch (_: Exception) {
            // Handled explicitly inside launchGoogleSignIn if tenant config fails
        }
    }

    fun resetSignInState() {
        isSigningIn = false
        authLoadingPhase = AuthLoadingPhase.IDLE
        authTapLock.set(false)
    }

    fun completeVerifiedLogin(flowType: AuthFlowType = activeAuthFlow) {
        activeAuthFlow = flowType
        googleAuthAlert = null
        inlineGoogleError = null
        authLoadingPhase = AuthLoadingPhase.SUCCESS
        loginSuccessVisible = true
    }

    fun showGoogleSignInFallback(alert: AuthActionableAlert? = null) {
        useStandardGoogleSignIn = true
        resetSignInState()
        if (alert != null) {
            googleAuthAlert = alert
            inlineGoogleError = alert
        }
    }

    LaunchedEffect(loginSuccessVisible) {
        if (loginSuccessVisible) {
            delay(260L)
            loginSuccessVisible = false
            resetSignInState()
            onLoginSuccess()
        }
    }

    LaunchedEffect(isSigningIn) {
        if (isSigningIn) {
            delay(20_000L)
            if (isSigningIn && !loginSuccessVisible) {
                showGoogleSignInFallback(
                    AuthActionableAlert(
                        title = "Google Sign-In Timed Out",
                        message = "Google sign-in for ${config.appName} did not finish in time. Check your connection and tap Sign in with Google to retry.",
                        errorCode = "ERROR_AUTH_TIMEOUT",
                        showGoogleSignInAction = true,
                        emailHint = sharedEmailState
                    )
                )
            }
        }
    }

    // Background Carousel Images preloading
    val apBackgroundsState = SampleData.loginBackgroundsState
    val enabledBackgrounds = remember(apBackgroundsState.size, apBackgroundsState.map { it.isEnabled to it.order }) {
        val enabled = apBackgroundsState.filter { it.isEnabled }.sortedBy { it.order }
        if (enabled.isEmpty()) {
            listOf(
                LoginBgImageModel(
                    id = "fallback",
                    url = "https://images.unsplash.com/photo-1506744038136-46273834b3fb?q=80&w=1200&auto=format&fit=crop",
                    title = "Misty Peaks of Eastern Ghats",
                    subtitle = "Sunrise Over Lambasinghi & Paderu Highlands",
                    isEnabled = true,
                    order = 0
                )
            )
        } else {
            enabled
        }
    }

    val cdnConfig by com.example.util.CdnConfigManager.configState
    val activeCdnBaseUrl = cdnConfig.effectiveBaseUrl

    LaunchedEffect(enabledBackgrounds, activeCdnBaseUrl) {
        val loader = Coil.imageLoader(context)
        // Load only the first background initially to improve performance
        enabledBackgrounds.firstOrNull()?.let { bgItem ->
            val resolvedBgUrl = com.example.util.CdnConfigManager.resolveImageUrl(bgItem.url) ?: bgItem.url
            val request = ImageRequest.Builder(context)
                .data(resolvedBgUrl)
                .memoryCacheKey(resolvedBgUrl)
                .diskCacheKey(resolvedBgUrl)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .allowHardware(true)
                .crossfade(true)
                .build()
            loader.enqueue(request)
        }
    }

    val credentialManager = remember(context) { CredentialManager.create(context) }

    // Centralized Google One Tap authentication switch observer
    val oneTapConfig by GoogleOneTapAuthManager.configFlow.collectAsStateWithLifecycle()
    val isOneTapEnabled = remember(oneTapConfig, config.appId) {
        GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)
    }

    // Observe Admin-configured Login Screen / Entire App / Global Default wallpaper in real time
    val wallpapers = SampleData.appWallpapersState
    val activeLoginWallpaper = remember(wallpapers.toList(), config.appId, SampleData.currentActiveAppId.value) {
        val currentAppId = SampleData.currentActiveAppId.value.ifBlank { config.appId }
        val enabledList = wallpapers.filter { it.isEnabled }
            .filter { it.mappedAppIds.isEmpty() || it.mappedAppIds.contains(currentAppId) || it.mappedAppIds.contains(config.appId) }
            .sortedBy { it.order }

        enabledList.find { it.screenName.equals("Login Screen", ignoreCase = true) }
            ?: enabledList.find { it.screenName.equals("Entire App", ignoreCase = true) }
            ?: enabledList.find { it.screenName.equals("Global Default", ignoreCase = true) }
    }

    val activeLoginScreenConfig = SampleData.getLoginHeaderConfigForApp(
        SampleData.currentActiveAppId.value.ifBlank { config.appId }
    )
    val useCustomLoginStyle = activeLoginScreenConfig.useCustomStyling
    val screenSolidBg = if (useCustomLoginStyle) {
        parseHexColor(activeLoginScreenConfig.screenBgColorHex, Color(0xFFF37000))
    } else Color(0xFFF37000)
    val screenGradientBrush = remember(
        activeLoginScreenConfig.screenBgColorHex,
        activeLoginScreenConfig.screenBgGradientEndHex
    ) {
        Brush.verticalGradient(
            listOf(
                parseHexColor(activeLoginScreenConfig.screenBgColorHex, Color(0xFFF37000)),
                parseHexColor(activeLoginScreenConfig.screenBgGradientEndHex, Color(0xFFF59E0B))
            )
        )
    }

    // Rich, vibrant background with real-time Admin Login Customization & Wallpaper sync
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (useCustomLoginStyle && activeLoginScreenConfig.screenBgType.equals("GRADIENT", ignoreCase = true)) {
                    Modifier.background(screenGradientBrush)
                } else {
                    Modifier.background(screenSolidBg)
                }
            )
    ) {
        val customBgUrl = if (useCustomLoginStyle &&
            activeLoginScreenConfig.screenBgType.equals("IMAGE", ignoreCase = true) &&
            activeLoginScreenConfig.screenBgImageUrl.isNotBlank()
        ) activeLoginScreenConfig.screenBgImageUrl else null

        val effectiveWallpaperUrl = customBgUrl ?: activeLoginWallpaper?.url?.takeIf { it.isNotBlank() }
        if (effectiveWallpaperUrl != null) {
            val wpRequest = remember(effectiveWallpaperUrl, activeCdnBaseUrl, context) {
                val resolvedWpUrl = com.example.util.CdnConfigManager.resolveImageUrl(effectiveWallpaperUrl) ?: effectiveWallpaperUrl
                val optimizedUrl = com.example.ui.components.optimizeImageUrlForFhd(resolvedWpUrl) ?: resolvedWpUrl
                ImageRequest.Builder(context)
                    .data(effectiveWallpaperUrl.toIntOrNull() ?: optimizedUrl)
                    .memoryCacheKey(optimizedUrl)
                    .diskCacheKey(optimizedUrl)
                    .precision(Precision.EXACT)
                    .allowRgb565(false)
                    .crossfade(true)
                    .allowHardware(true)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .build()
            }
            AsyncImage(
                model = wpRequest,
                contentDescription = "Login Screen Background",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
            if (customBgUrl != null && activeLoginScreenConfig.screenBgOverlayOpacity > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            parseHexColor(activeLoginScreenConfig.screenBgOverlayColorHex, Color.Black)
                                .copy(alpha = activeLoginScreenConfig.screenBgOverlayOpacity.coerceIn(0f, 0.85f))
                        )
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
        fun handleGoogleOneTapResponse(
            response: GetCredentialResponse,
            tenantAuth: FirebaseAuth,
            isOneTapActive: Boolean,
            onFailure: (AuthActionableAlert) -> Unit,
            onCancelled: () -> Unit
        ) {
            val activeTenantId = tenantAuth.tenantId
            val credential = response.credential
            if (!(credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            ) {
                val errorCode = "UNSUPPORTED_CREDENTIAL_TYPE"
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "CREDENTIAL_TYPE_CHECK",
                    errorCode = errorCode,
                    appId = config.appId,
                    tenantId = activeTenantId,
                    isOneTap = isOneTapActive,
                    detail = "Unexpected credential type: ${credential.type}"
                )
                onFailure(
                    AuthActionableAlert(
                        title = "Unsupported Sign-In Credential",
                        message = if (isOneTapActive) {
                            "Google One Tap returned an unexpected credential. Please tap Sign in with Google to continue."
                        } else {
                            "Google Sign-In returned an unexpected credential format. Please try signing in with Google again."
                        },
                        errorCode = errorCode,
                        showGoogleSignInAction = true
                    )
                )
                return
            }

            val googleIdTokenCredential = try {
                GoogleIdTokenCredential.createFrom(credential.data)
            } catch (parseEx: GoogleIdTokenParsingException) {
                val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                    exception = parseEx,
                    appName = config.appName
                )
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "ID_TOKEN_PARSE",
                    errorCode = alert.errorCode,
                    appId = config.appId,
                    tenantId = activeTenantId,
                    isOneTap = isOneTapActive,
                    exception = parseEx
                )
                onFailure(alert)
                return
            } catch (ex: Exception) {
                val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                    exception = ex,
                    appName = config.appName
                )
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "ID_TOKEN_PARSE",
                    errorCode = alert.errorCode,
                    appId = config.appId,
                    tenantId = activeTenantId,
                    isOneTap = isOneTapActive,
                    exception = ex
                )
                onFailure(alert)
                return
            }

            val idToken = googleIdTokenCredential.idToken.trim()
            sharedEmailState = googleIdTokenCredential.id.trim()
            if (idToken.isBlank()) {
                val errorCode = "EMPTY_GOOGLE_ID_TOKEN"
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "ID_TOKEN_VALIDATION",
                    errorCode = errorCode,
                    appId = config.appId,
                    tenantId = activeTenantId,
                    isOneTap = isOneTapActive,
                    detail = "GoogleIdTokenCredential returned a blank ID token."
                )
                onFailure(
                    AuthActionableAlert(
                        title = "Google ID Token Missing",
                        message = "Google returned an empty authentication token for ${config.appName}. Please try again.",
                        errorCode = errorCode,
                        showGoogleSignInAction = true
                    )
                )
                return
            }

            val firebaseCredential = GoogleAuthProvider.getCredential(idToken, null)
            try {
                TenantAuthManager.configureAuthForTenant(tenantAuth, config.appId, context)
            } catch (tenantEx: Exception) {
                val errorCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(tenantEx)
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "TENANT_BIND",
                    errorCode = errorCode,
                    appId = config.appId,
                    tenantId = tenantAuth.tenantId,
                    isOneTap = isOneTapActive,
                    exception = tenantEx
                )
                onFailure(
                    AuthActionableAlert(
                        title = "Firebase Tenant Configuration Error",
                        message = tenantEx.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Unable to bind authentication tenant for ${config.appName}. Please try again.",
                        errorCode = errorCode,
                        showGoogleSignInAction = true
                    )
                )
                return
            }

            val boundTenantId = tenantAuth.tenantId
            val currentTenantUser = tenantAuth.currentUser
            val canLinkSameTenant = currentTenantUser != null &&
                TenantAuthManager.isUserValidForActiveTenant(currentTenantUser, config.appId, context) &&
                currentTenantUser.providerData.none { it.providerId == GoogleAuthProvider.PROVIDER_ID }
            val authTask = if (canLinkSameTenant && currentTenantUser != null) {
                currentTenantUser.linkWithCredential(firebaseCredential)
            } else {
                tenantAuth.signInWithCredential(firebaseCredential)
            }

            authTask.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val firebaseUser = task.result?.user ?: tenantAuth.currentUser
                    if (firebaseUser?.email.isNullOrBlank()) {
                        val errorCode = "MISSING_GOOGLE_EMAIL"
                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                            stage = "FIREBASE_USER_VALIDATION",
                            errorCode = errorCode,
                            appId = config.appId,
                            tenantId = boundTenantId,
                            isOneTap = isOneTapActive,
                            detail = "FirebaseAuth succeeded but returned no email address."
                        )
                        onFailure(
                            AuthActionableAlert(
                                title = "Google Account Missing Email",
                                message = "Google Sign-In succeeded for ${config.appName}, but no email address was returned by Google. Please select a valid Google account.",
                                errorCode = errorCode,
                                showGoogleSignInAction = true
                            )
                        )
                        return@addOnCompleteListener
                    }
                    authLoadingPhase = AuthLoadingPhase.PREPARING_WORKSPACE
                    CandidateFirebaseAuthHelper.finalizeAuthenticatedUserSession(
                        firebaseUser = firebaseUser,
                        fallbackEmail = firebaseUser?.email.orEmpty(),
                        fallbackName = firebaseUser?.displayName ?: "Candidate",
                        appId = config.appId,
                        appName = config.appName,
                        onComplete = {
                            completeVerifiedLogin(
                                if (isOneTapActive) AuthFlowType.ONE_TAP else AuthFlowType.GOOGLE_STANDARD
                            )
                        },
                        onTenantValidationFailed = { err ->
                            val errorCode = "ERROR_TENANT_MISMATCH"
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "TENANT_SESSION_VALIDATION",
                                errorCode = errorCode,
                                appId = config.appId,
                                tenantId = boundTenantId,
                                isOneTap = isOneTapActive,
                                detail = err
                            )
                            onFailure(
                                AuthActionableAlert(
                                    title = "Tenant Validation Failed",
                                    message = err,
                                    errorCode = errorCode,
                                    showGoogleSignInAction = true,
                                    emailHint = firebaseUser?.email.orEmpty()
                                )
                            )
                        }
                    )
                } else if (canLinkSameTenant) {
                    val linkEx = task.exception
                    val linkErrorCode = FirebaseAuthErrorHandler.extractErrorCode(linkEx)
                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                        stage = "FIREBASE_LINK_CREDENTIAL_FALLBACK",
                        errorCode = linkErrorCode,
                        appId = config.appId,
                        tenantId = boundTenantId,
                        isOneTap = isOneTapActive,
                        detail = "linkWithCredential failed; retrying direct signInWithCredential",
                        exception = linkEx,
                        isWarningOnly = true
                    )
                    // Link failure fallback: sign directly into the Google credential for the configured tenant
                    TenantAuthManager.configureAuthForTenant(tenantAuth, config.appId, context)
                    tenantAuth.signInWithCredential(firebaseCredential)
                        .addOnCompleteListener { retryTask ->
                            if (retryTask.isSuccessful) {
                                val fUser = retryTask.result?.user ?: tenantAuth.currentUser
                                if (fUser?.email.isNullOrBlank()) {
                                    val errorCode = "MISSING_GOOGLE_EMAIL"
                                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                        stage = "FIREBASE_USER_VALIDATION_RETRY",
                                        errorCode = errorCode,
                                        appId = config.appId,
                                        tenantId = tenantAuth.tenantId,
                                        isOneTap = isOneTapActive,
                                        detail = "FirebaseAuth retry succeeded without an email address."
                                    )
                                    onFailure(
                                        AuthActionableAlert(
                                            title = "Google Account Missing Email",
                                            message = "Google Sign-In failed to provide an email address for ${config.appName}. Please try another Google account.",
                                            errorCode = errorCode,
                                            showGoogleSignInAction = true
                                        )
                                    )
                                    return@addOnCompleteListener
                                }
                                authLoadingPhase = AuthLoadingPhase.PREPARING_WORKSPACE
                                CandidateFirebaseAuthHelper.finalizeAuthenticatedUserSession(
                                    firebaseUser = fUser,
                                    fallbackEmail = fUser?.email.orEmpty(),
                                    fallbackName = fUser?.displayName ?: "Candidate",
                                    appId = config.appId,
                                    appName = config.appName,
                                    onComplete = {
                                        completeVerifiedLogin(
                                            if (isOneTapActive) AuthFlowType.ONE_TAP else AuthFlowType.GOOGLE_STANDARD
                                        )
                                    },
                                    onTenantValidationFailed = { err ->
                                        val errorCode = "ERROR_TENANT_MISMATCH"
                                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                            stage = "TENANT_SESSION_VALIDATION_RETRY",
                                            errorCode = errorCode,
                                            appId = config.appId,
                                            tenantId = tenantAuth.tenantId,
                                            isOneTap = isOneTapActive,
                                            detail = err
                                        )
                                        onFailure(
                                            AuthActionableAlert(
                                                title = "Tenant Validation Failed",
                                                message = err,
                                                errorCode = errorCode,
                                                showGoogleSignInAction = true,
                                                emailHint = fUser?.email.orEmpty()
                                            )
                                        )
                                    }
                                )
                            } else {
                                val failureEx = retryTask.exception ?: linkEx
                                val alert = FirebaseAuthErrorHandler.classifyAuthException(
                                    exception = failureEx,
                                    email = googleIdTokenCredential.id.ifBlank { sharedEmailState },
                                    appName = config.appName,
                                    isGoogleAccountKnownInTenant = false,
                                    isSignUpFlow = false,
                                    isGoogleSignInFlow = true
                                )
                                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                    stage = "FIREBASE_SIGN_IN_RETRY",
                                    errorCode = alert.errorCode,
                                    appId = config.appId,
                                    tenantId = tenantAuth.tenantId,
                                    isOneTap = isOneTapActive,
                                    exception = failureEx
                                )
                                onFailure(alert)
                            }
                        }
                        .addOnCanceledListener {
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "FIREBASE_SIGN_IN_RETRY",
                                errorCode = "FIREBASE_AUTH_CANCELLED",
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = isOneTapActive,
                                detail = "Firebase signInWithCredential retry task was cancelled.",
                                isWarningOnly = true
                            )
                            onCancelled()
                        }
                } else {
                    val failureEx = task.exception
                    val alert = FirebaseAuthErrorHandler.classifyAuthException(
                        exception = failureEx,
                        email = googleIdTokenCredential.id.ifBlank { sharedEmailState },
                        appName = config.appName,
                        isGoogleAccountKnownInTenant = false,
                        isSignUpFlow = false,
                        isGoogleSignInFlow = true
                    )
                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                        stage = "FIREBASE_SIGN_IN_WITH_CREDENTIAL",
                        errorCode = alert.errorCode,
                        appId = config.appId,
                        tenantId = boundTenantId,
                        isOneTap = isOneTapActive,
                        exception = failureEx
                    )
                    onFailure(alert)
                }
            }.addOnCanceledListener {
                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                    stage = "FIREBASE_SIGN_IN_WITH_CREDENTIAL",
                    errorCode = "FIREBASE_AUTH_CANCELLED",
                    appId = config.appId,
                    tenantId = boundTenantId,
                    isOneTap = isOneTapActive,
                    detail = "Firebase signInWithCredential task was cancelled.",
                    isWarningOnly = true
                )
                onCancelled()
            }
        }

        fun launchGoogleSignIn(preferOneTap: Boolean) {
            if (isSigningIn || loginSuccessVisible || !authTapLock.compareAndSet(false, true)) return
            val willUseOneTap = preferOneTap && GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)
            googleAuthAlert = null
            inlineGoogleError = null
            activeAuthFlow = if (willUseOneTap) AuthFlowType.ONE_TAP else AuthFlowType.GOOGLE_STANDARD
            authLoadingPhase = AuthLoadingPhase.OPENING_PROMPT
            isSigningIn = true
            coroutineScope.launch {
                try {
                    TenantAuthManager.ensureInitialized(context)
                    val clientId = try {
                        context.getString(com.example.R.string.default_web_client_id).trim()
                    } catch (_: Exception) {
                        ""
                    }
                    if (clientId.isBlank()) {
                        resetSignInState()
                        val alert = AuthActionableAlert(
                            title = "Google Sign-In Not Configured",
                            message = "OAuth Web Client ID (default_web_client_id) is missing for ${config.appName}. Verify google-services.json includes OAuth client type 3.",
                            errorCode = "MISSING_WEB_CLIENT_ID"
                        )
                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                            stage = "CONFIG_VALIDATION",
                            errorCode = alert.errorCode,
                            appId = config.appId,
                            isOneTap = preferOneTap,
                            detail = alert.message
                        )
                        googleAuthAlert = alert
                        inlineGoogleError = alert
                        return@launch
                    }
                    if (!clientId.endsWith(".apps.googleusercontent.com", ignoreCase = true)) {
                        resetSignInState()
                        val alert = AuthActionableAlert(
                            title = "Google Sign-In Not Configured",
                            message = "The configured OAuth Web Client ID for ${config.appName} is invalid. Verify the app's google-services.json has a client type 3 OAuth client.",
                            errorCode = "INVALID_WEB_CLIENT_ID"
                        )
                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                            stage = "CONFIG_VALIDATION",
                            errorCode = alert.errorCode,
                            appId = config.appId,
                            isOneTap = preferOneTap,
                            detail = alert.message
                        )
                        googleAuthAlert = alert
                        inlineGoogleError = alert
                        return@launch
                    }

                    val activity = context.findActivity()
                    if (activity == null) {
                        resetSignInState()
                        val alert = AuthActionableAlert(
                            title = "Sign-In Unavailable",
                            message = "Unable to launch Google Sign-In because the screen Activity is unavailable. Please reopen the login screen and try again.",
                            errorCode = "MISSING_ACTIVITY_CONTEXT"
                        )
                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                            stage = "ACTIVITY_RESOLUTION",
                            errorCode = alert.errorCode,
                            appId = config.appId,
                            isOneTap = preferOneTap,
                            detail = alert.message
                        )
                        googleAuthAlert = alert
                        inlineGoogleError = alert
                        return@launch
                    }

                    // Configure tenant Auth once before inspecting currentUser so multi-tenant state is accurate
                    val tenantAuth = try {
                        FirebaseSyncManager.getTenantAuth(config.appId, context)
                    } catch (e: Exception) {
                        val errorCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(e)
                        FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                            stage = "TENANT_AUTH_INIT",
                            errorCode = errorCode,
                            appId = config.appId,
                            isOneTap = preferOneTap,
                            exception = e
                        )
                        resetSignInState()
                        val alert = AuthActionableAlert(
                            title = "Firebase Tenant Configuration Error",
                            message = e.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "Firebase Authentication could not be configured for ${config.appName}. Verify the app-to-tenant mapping.",
                            errorCode = errorCode
                        )
                        googleAuthAlert = alert
                        inlineGoogleError = alert
                        return@launch
                    }
                    val existingUser = tenantAuth.currentUser
                    if (existingUser != null && !existingUser.isAnonymous && !existingUser.email.isNullOrBlank()) {
                        if (TenantAuthManager.isUserValidForActiveTenant(existingUser, config.appId, context)) {
                            sharedEmailState = existingUser.email.orEmpty()
                            authLoadingPhase = AuthLoadingPhase.PREPARING_WORKSPACE
                            CandidateFirebaseAuthHelper.finalizeAuthenticatedUserSession(
                                firebaseUser = existingUser,
                                fallbackEmail = existingUser.email.orEmpty(),
                                fallbackName = existingUser.displayName ?: "Candidate",
                                appId = config.appId,
                                appName = config.appName,
                                onComplete = {
                                    completeVerifiedLogin(activeAuthFlow)
                                },
                                onTenantValidationFailed = { err ->
                                    resetSignInState()
                                    val alert = AuthActionableAlert(
                                        title = "Tenant Validation Failed",
                                        message = err,
                                        errorCode = "ERROR_TENANT_MISMATCH",
                                        emailHint = existingUser.email.orEmpty()
                                    )
                                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                        stage = "EXISTING_SESSION_VALIDATION",
                                        errorCode = alert.errorCode,
                                        appId = config.appId,
                                        tenantId = tenantAuth.tenantId,
                                        isOneTap = preferOneTap,
                                        detail = err
                                    )
                                    googleAuthAlert = alert
                                    inlineGoogleError = alert
                                }
                            )
                            return@launch
                        } else {
                            TenantAuthManager.enforceActiveTenantSessionOrSignOut(tenantAuth, context, config.appId)
                        }
                    }

                    val isOneTapActive = preferOneTap && GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)

                    fun handleAuthenticationFailure(alert: AuthActionableAlert) {
                        inlineGoogleError = alert
                        if (isOneTapActive) {
                            showGoogleSignInFallback(alert)
                        } else {
                            resetSignInState()
                            googleAuthAlert = alert
                        }
                    }

                    fun handleAuthenticationCancellation() {
                        if (isOneTapActive) {
                            showGoogleSignInFallback()
                        } else {
                            resetSignInState()
                        }
                    }

                    suspend fun requestStandardGoogleSignIn() = credentialManager.getCredential(
                        context = activity,
                        request = GetCredentialRequest.Builder()
                            .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build())
                            .build()
                    )

                    val result = if (isOneTapActive) {
                        val googleIdOption = GetGoogleIdOption.Builder()
                            .setFilterByAuthorizedAccounts(false)
                            .setServerClientId(clientId)
                            .setAutoSelectEnabled(false)
                            .build()

                        val oneTapRequest = GetCredentialRequest.Builder()
                            .addCredentialOption(googleIdOption)
                            .build()

                        try {
                            credentialManager.getCredential(
                                context = activity,
                                request = oneTapRequest
                            )
                        } catch (e: CancellationException) {
                            resetSignInState()
                            throw e
                        } catch (cancelEx: GetCredentialCancellationException) {
                            val cancelCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(cancelEx)
                            val isSystemFailure = cancelCode != "CREDENTIAL_CANCELLED"
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "ONE_TAP_CREDENTIAL_PROMPT",
                                errorCode = cancelCode,
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = true,
                                exception = cancelEx,
                                isWarningOnly = !isSystemFailure
                            )
                            if (isSystemFailure) {
                                showGoogleSignInFallback(
                                    FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                        exception = cancelEx,
                                        appName = config.appName
                                    )
                                )
                            } else {
                                showGoogleSignInFallback()
                            }
                            return@launch
                        } catch (noCredEx: NoCredentialException) {
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "ONE_TAP_CREDENTIAL_PROMPT",
                                errorCode = "NO_GOOGLE_CREDENTIAL",
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = true,
                                detail = "No Google One Tap credential cached; falling back to standard Google Sign-In picker",
                                exception = noCredEx,
                                isWarningOnly = true
                            )
                            useStandardGoogleSignIn = true
                            activeAuthFlow = AuthFlowType.GOOGLE_STANDARD
                            authLoadingPhase = AuthLoadingPhase.OPENING_PROMPT
                            try {
                                requestStandardGoogleSignIn()
                            } catch (e: CancellationException) {
                                resetSignInState()
                                throw e
                            } catch (cancelEx: GetCredentialCancellationException) {
                                val cancelCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(cancelEx)
                                val isSystemFailure = cancelCode != "CREDENTIAL_CANCELLED"
                                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                    stage = "STANDARD_FALLBACK_PROMPT",
                                    errorCode = cancelCode,
                                    appId = config.appId,
                                    tenantId = tenantAuth.tenantId,
                                    isOneTap = false,
                                    exception = cancelEx,
                                    isWarningOnly = !isSystemFailure
                                )
                                resetSignInState()
                                if (isSystemFailure) {
                                    val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                        exception = cancelEx,
                                        appName = config.appName
                                    )
                                    googleAuthAlert = alert
                                    inlineGoogleError = alert
                                }
                                return@launch
                            } catch (fallbackEx: Exception) {
                                val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                    exception = fallbackEx,
                                    appName = config.appName
                                )
                                FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                    stage = "STANDARD_FALLBACK_PROMPT",
                                    errorCode = alert.errorCode,
                                    appId = config.appId,
                                    tenantId = tenantAuth.tenantId,
                                    isOneTap = false,
                                    exception = fallbackEx
                                )
                                resetSignInState()
                                googleAuthAlert = alert
                                inlineGoogleError = alert
                                return@launch
                            }
                        } catch (oneTapEx: Exception) {
                            val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                exception = oneTapEx,
                                appName = config.appName
                            )
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "ONE_TAP_CREDENTIAL_PROMPT",
                                errorCode = alert.errorCode,
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = true,
                                exception = oneTapEx
                            )
                            showGoogleSignInFallback(alert)
                            return@launch
                        }
                    } else {
                        try {
                            requestStandardGoogleSignIn()
                        } catch (e: CancellationException) {
                            resetSignInState()
                            throw e
                        } catch (cancelEx: GetCredentialCancellationException) {
                            val cancelCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(cancelEx)
                            val isSystemFailure = cancelCode != "CREDENTIAL_CANCELLED"
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "STANDARD_CREDENTIAL_PROMPT",
                                errorCode = cancelCode,
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = false,
                                exception = cancelEx,
                                isWarningOnly = !isSystemFailure
                            )
                            resetSignInState()
                            if (isSystemFailure) {
                                val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                    exception = cancelEx,
                                    appName = config.appName
                                )
                                googleAuthAlert = alert
                                inlineGoogleError = alert
                            }
                            return@launch
                        } catch (standardEx: Exception) {
                            val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                                exception = standardEx,
                                appName = config.appName
                            )
                            FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                                stage = "STANDARD_CREDENTIAL_PROMPT",
                                errorCode = alert.errorCode,
                                appId = config.appId,
                                tenantId = tenantAuth.tenantId,
                                isOneTap = false,
                                exception = standardEx
                            )
                            resetSignInState()
                            googleAuthAlert = alert
                            inlineGoogleError = alert
                            return@launch
                        }
                    }

                    // Account selected in Google sheet — transition cleanly into Firebase verification
                    authLoadingPhase = AuthLoadingPhase.VERIFYING
                    handleGoogleOneTapResponse(
                        response = result,
                        tenantAuth = tenantAuth,
                        isOneTapActive = isOneTapActive,
                        onFailure = ::handleAuthenticationFailure,
                        onCancelled = ::handleAuthenticationCancellation
                    )
                } catch (e: CancellationException) {
                    resetSignInState()
                    throw e
                } catch (cancelEx: GetCredentialCancellationException) {
                    val cancelCode = FirebaseAuthErrorHandler.extractCredentialErrorCode(cancelEx)
                    val isSystemFailure = cancelCode != "CREDENTIAL_CANCELLED"
                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                        stage = "GOOGLE_SIGN_IN_OUTER",
                        errorCode = cancelCode,
                        appId = config.appId,
                        isOneTap = preferOneTap,
                        exception = cancelEx,
                        isWarningOnly = !isSystemFailure
                    )
                    if (isSystemFailure) {
                        val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                            exception = cancelEx,
                            appName = config.appName
                        )
                        if (preferOneTap && GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)) {
                            showGoogleSignInFallback(alert)
                        } else {
                            resetSignInState()
                            googleAuthAlert = alert
                            inlineGoogleError = alert
                        }
                    } else if (preferOneTap && GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)) {
                        showGoogleSignInFallback()
                    } else {
                        resetSignInState()
                    }
                } catch (e: Exception) {
                    val alert = FirebaseAuthErrorHandler.classifyCredentialManagerException(
                        exception = e,
                        appName = config.appName
                    )
                    FirebaseAuthErrorHandler.logGoogleOneTapFailure(
                        stage = "GOOGLE_SIGN_IN_OUTER",
                        errorCode = alert.errorCode,
                        appId = config.appId,
                        isOneTap = preferOneTap,
                        exception = e
                    )
                    if (preferOneTap && GoogleOneTapAuthManager.isGoogleOneTapEnabled(config.appId)) {
                        showGoogleSignInFallback(alert)
                    } else {
                        resetSignInState()
                        googleAuthAlert = alert
                        inlineGoogleError = alert
                    }
                }
            }
        }

            AnimatedContent(
                targetState = activeSubScreen,
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
                },
                label = "LoginAuthScreenTransition"
            ) { subScreen ->
                when (subScreen) {
                    CandidateAuthSubScreen.MAIN_LOGIN -> {
                    CandidateGmailLoginContent(
                        appId = config.appId,
                        appName = config.appName,
                        isSigningIn = isSigningIn,
                        authLoadingPhase = authLoadingPhase,
                        activeAuthFlow = activeAuthFlow,
                        isOneTapEnabled = isOneTapEnabled && !useStandardGoogleSignIn,
                        googleAuthError = inlineGoogleError,
                        onDismissGoogleError = { inlineGoogleError = null },
                        onGoogleLogin = { launchGoogleSignIn(preferOneTap = true) },
                        onStandardGoogleLogin = { launchGoogleSignIn(preferOneTap = false) },
                        onEmailLoginClick = {
                            activeSubScreen = CandidateAuthSubScreen.EMAIL_LOGIN
                        },
                        onCreateAccountClick = {
                            activeSubScreen = CandidateAuthSubScreen.EMAIL_SIGN_UP
                        },
                        onForgotPasswordClick = {
                            activeSubScreen = CandidateAuthSubScreen.FORGOT_PASSWORD
                        },
                        onBack = onBack,
                        onAdminPanelClick = onNavigateToAdminDashboard,
                        onSupportClick = { showSupportDialog = true }
                    )
                }

                CandidateAuthSubScreen.EMAIL_LOGIN -> {
                    CandidateEmailLoginScreen(
                        appName = config.appName,
                        appId = config.appId,
                        initialEmail = sharedEmailState,
                        onLoginSuccess = { completeVerifiedLogin(AuthFlowType.EMAIL_SIGN_IN) },
                        onNavigateToSignUp = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.EMAIL_SIGN_UP
                        },
                        onNavigateToForgotPassword = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.FORGOT_PASSWORD
                        },
                        onBackToMainLogin = {
                            activeSubScreen = CandidateAuthSubScreen.MAIN_LOGIN
                        },
                        onContinueWithGoogle = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.MAIN_LOGIN
                            launchGoogleSignIn(preferOneTap = false)
                        }
                    )
                }

                CandidateAuthSubScreen.EMAIL_SIGN_UP -> {
                    CandidateEmailSignUpScreen(
                        appName = config.appName,
                        appId = config.appId,
                        initialEmail = sharedEmailState,
                        onSignUpComplete = { completeVerifiedLogin(AuthFlowType.EMAIL_SIGN_UP) },
                        onBackToLogin = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.EMAIL_LOGIN
                        },
                        onContinueWithGoogle = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.MAIN_LOGIN
                            launchGoogleSignIn(preferOneTap = false)
                        },
                        onNavigateToForgotPassword = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.FORGOT_PASSWORD
                        }
                    )
                }

                CandidateAuthSubScreen.FORGOT_PASSWORD -> {
                    CandidateForgotPasswordScreen(
                        appId = config.appId,
                        initialEmail = sharedEmailState,
                        onBackToLogin = { prefillEmail ->
                            sharedEmailState = prefillEmail
                            activeSubScreen = CandidateAuthSubScreen.EMAIL_LOGIN
                        }
                    )
                }
            }
        }

        if (showSupportDialog) {
            LoginHelpDialog(
                onDismiss = { showSupportDialog = false }
            )
        }

        googleAuthAlert?.let { alert ->
            AuthActionableAlertDialog(
                alert = alert,
                onDismiss = { googleAuthAlert = null },
                onSignInWithGoogle = { prefillEmail ->
                    sharedEmailState = prefillEmail
                    googleAuthAlert = null
                    activeSubScreen = CandidateAuthSubScreen.MAIN_LOGIN
                    launchGoogleSignIn(preferOneTap = false)
                },
                onResetPassword = { prefillEmail ->
                    sharedEmailState = prefillEmail
                    googleAuthAlert = null
                    activeSubScreen = CandidateAuthSubScreen.FORGOT_PASSWORD
                }
            )
        }

        // Non-intrusive, floating luxury handoff banner (zero dark dim scrim, zero jarring white modal)
        LuxuryAuthHandoffBanner(
            phase = authLoadingPhase,
            flowType = activeAuthFlow,
            appName = config.appName,
            userEmailHint = sharedEmailState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp)
        )
        }
    }
}

@Composable
private fun PremiumGoogleSignInProgress(modifier: Modifier = Modifier) {
    LuxuryOrbitalAuthEmblem(
        modifier = modifier.testTag("google_login_loading_spinner"),
        size = 20.dp,
        primaryArcColor = LuxuryAuthPalette.GoldAccent,
        secondaryArcColor = LuxuryAuthPalette.LavenderAccent,
        coreColor = LuxuryAuthPalette.PlumInk
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

enum class LoginStep {
    ENTER_GMAIL
}

/**
 * Main APPSC Group-2 Login Screen content reproducing the attached reference image
 * in exact element order, proportions, alignment, and visual styling.
 */
@Composable
fun CandidateGmailLoginContent(
    appId: String,
    appName: String = "",
    isSigningIn: Boolean = false,
    authLoadingPhase: AuthLoadingPhase = AuthLoadingPhase.IDLE,
    activeAuthFlow: AuthFlowType = AuthFlowType.ONE_TAP,
    isOneTapEnabled: Boolean = GoogleOneTapAuthManager.configState.value.isOneTapEnabledForApp(appId),
    googleAuthError: AuthActionableAlert? = null,
    onDismissGoogleError: () -> Unit = {},
    onGoogleLogin: () -> Unit,
    onStandardGoogleLogin: () -> Unit = onGoogleLogin,
    onEmailLoginClick: () -> Unit = {},
    onCreateAccountClick: () -> Unit = {},
    onForgotPasswordClick: () -> Unit = {},
    onBack: () -> Unit = {},
    onAdminPanelClick: () -> Unit = {},
    onSupportClick: () -> Unit = {}
) {
    val goldCardBorderBrush = remember {
        Brush.linearGradient(
            listOf(
                Color(0xFFFFF3B0),
                Color(0xFFD4AF37),
                Color(0xFFF59E0B),
                Color(0xFFFDE68A),
                Color(0xFFD4AF37)
            )
        )
    }

    val googleButtonBorderBrush = remember {
        Brush.linearGradient(
            listOf(
                Color(0xFFFDE047),
                Color(0xFFF59E0B),
                Color(0xFFD97706),
                Color(0xFFF59E0B)
            )
        )
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val viewportHeight = maxHeight
        val isCompactHeight = maxHeight < 700.dp
        val isWideScreen = maxWidth >= 600.dp
        val horizontalPadding = if (isWideScreen) 24.dp else 14.dp
        val verticalPadding = if (isCompactHeight) 8.dp else 12.dp
        val loginCfg = SampleData.getLoginHeaderConfigForApp(appId)
        val useCustom = loginCfg.useCustomStyling
        val resolvedFont = remember(loginCfg.fontFamily, useCustom) {
            if (useCustom) getTopBarFontFamilyByName(loginCfg.fontFamily) else FontFamily.Serif
        }
        val sectionSpacing = if (useCustom) loginCfg.sectionSpacingDp.coerceIn(4, 22).dp else if (isCompactHeight) 8.dp else 10.dp
        val carouselHeight = when {
            isWideScreen -> 264.dp
            isCompactHeight -> 212.dp
            else -> 232.dp
        }
        val cardHorizontalPadding = if (useCustom) loginCfg.cardPaddingHorizontalDp.coerceIn(10, 28).dp else if (isWideScreen) 24.dp else 18.dp
        val cardVerticalPadding = if (useCustom) loginCfg.cardPaddingVerticalDp.coerceIn(10, 24).dp else if (isCompactHeight) 14.dp else 16.dp
        val cardItemSpacing = if (isCompactHeight) 9.dp else 11.dp
        val resolvedBtnCorner = if (useCustom) loginCfg.buttonCornerRadiusDp.coerceIn(8, 32).dp else 50.dp
        val resolvedBtnBorderWidth = if (useCustom) loginCfg.buttonBorderThicknessDp.coerceIn(0, 4).dp else 2.dp
        val resolvedBtnFontSize = if (useCustom) loginCfg.buttonFontSizeSp.coerceIn(12, 18).sp else 15.sp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .testTag("candidate_login_screen"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(sectionSpacing)
                ) {
                    // 1. TOP SLOGAN
                    AppscTopSlogan(
                        config = loginCfg,
                        modifier = Modifier.padding(top = 2.dp, end = 2.dp)
                    )

                    // 2. HEADER CARD
                    AppscGroup2HeaderCard(
                        config = loginCfg
                    )

                    // 3. HERITAGE IMAGE CAROUSEL
                    AuthHeritageCarouselSection(
                        appId = appId,
                        carouselHeight = carouselHeight,
                        compactMode = false,
                        initialPageIndex = 7
                    )

                    // 4. CANDIDATE LOGIN CARD
                    Surface(
                        shape = RoundedCornerShape(if (useCustom) loginCfg.loginCardCornerRadiusDp.coerceIn(10, 32).dp else 26.dp),
                        color = if (useCustom) parseHexColor(loginCfg.loginCardBgColorHex, LuxuryAuthPalette.ChampagneSurface) else LuxuryAuthPalette.ChampagneSurface,
                        border = if (useCustom) {
                            BorderStroke(2.dp, parseHexColor(loginCfg.loginCardBorderColorHex, Color(0xFFD4AF37)))
                        } else {
                            BorderStroke(width = 2.2.dp, brush = goldCardBorderBrush)
                        },
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = cardHorizontalPadding, vertical = cardVerticalPadding),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(cardItemSpacing)
                        ) {
                            // CANDIDATE LOGIN Pill Badge
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (useCustom) parseHexColor(loginCfg.loginBadgeBgColorHex, LuxuryAuthPalette.BlushSurface) else LuxuryAuthPalette.BlushSurface,
                                border = BorderStroke(1.3.dp, LuxuryAuthPalette.BlushBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    GoldSparkleClusterIcon(modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = loginCfg.loginBadgeText.ifBlank { "CANDIDATE LOGIN" },
                                        color = if (useCustom) parseHexColor(loginCfg.loginBadgeTextColorHex, LuxuryAuthPalette.PlumInk) else LuxuryAuthPalette.PlumInk,
                                        fontSize = 12.sp,
                                        fontFamily = resolvedFont,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.7.sp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    GoldSparkleClusterIcon(modifier = Modifier.size(15.dp))
                                }
                            }

                            // User-friendly inline Google Sign-In error banner with captured error code
                            LuxuryAuthErrorBanner(
                                alert = googleAuthError,
                                onDismiss = onDismissGoogleError
                            )

                            val resolvedGoogleBgIdle = if (useCustom) {
                                parseHexColor(loginCfg.googleBtnBgColorHex, LuxuryAuthPalette.PeachSurface)
                            } else LuxuryAuthPalette.PeachSurface
                            val googleButtonBg by animateColorAsState(
                                targetValue = when {
                                    !isSigningIn -> resolvedGoogleBgIdle
                                    authLoadingPhase == AuthLoadingPhase.OPENING_PROMPT -> LuxuryAuthPalette.LavenderSurface
                                    authLoadingPhase == AuthLoadingPhase.VERIFYING -> resolvedGoogleBgIdle
                                    authLoadingPhase == AuthLoadingPhase.PREPARING_WORKSPACE -> LuxuryAuthPalette.ChampagneSoft
                                    authLoadingPhase == AuthLoadingPhase.SUCCESS -> LuxuryAuthPalette.SoftTealSurface
                                    else -> LuxuryAuthPalette.ChampagneSoft
                                },
                                animationSpec = tween(220),
                                label = "googleBtnBg"
                            )
                            val googleButtonScale by animateFloatAsState(
                                targetValue = if (isSigningIn) 0.985f else 1f,
                                animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
                                label = "googleBtnScale"
                            )

                            // Google Authentication Button (Adapts smoothly across One-Tap & Standard Sign-In phases)
                            Surface(
                                onClick = {
                                    if (!isSigningIn) {
                                        if (isOneTapEnabled) {
                                            onGoogleLogin()
                                        } else {
                                            onStandardGoogleLogin()
                                        }
                                    }
                                },
                                enabled = !isSigningIn,
                                shape = RoundedCornerShape(resolvedBtnCorner),
                                color = googleButtonBg,
                                border = if (resolvedBtnBorderWidth > 0.dp) {
                                    if (useCustom) BorderStroke(resolvedBtnBorderWidth, parseHexColor(loginCfg.googleBtnBorderColorHex, Color(0xFFE6C687)))
                                    else BorderStroke(width = 2.dp, brush = googleButtonBorderBrush)
                                } else null,
                                shadowElevation = if (isSigningIn) 2.dp else 4.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .graphicsLayer {
                                        scaleX = googleButtonScale
                                        scaleY = googleButtonScale
                                    }
                                    .testTag(if (isOneTapEnabled) "google_one_tap_button" else "google_sign_in_button")
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    LuxurySilkShimmerOverlay(
                                        active = isSigningIn && authLoadingPhase != AuthLoadingPhase.SUCCESS,
                                        shimmerColor = LuxuryAuthPalette.ChampagneSurface,
                                        modifier = Modifier.matchParentSize()
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        GoogleMultiColorLogo(modifier = Modifier.size(25.dp))

                                        AnimatedContent(
                                            targetState = Pair(isSigningIn, authLoadingPhase),
                                            transitionSpec = {
                                                fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                                            },
                                            label = "googleButtonLabelTransition",
                                            modifier = Modifier.weight(1f)
                                        ) { (loading, phase) ->
                                            if (loading) {
                                                val activeLabel = when (phase) {
                                                    AuthLoadingPhase.OPENING_PROMPT ->
                                                        if (isOneTapEnabled) "Opening Google One-Tap…" else "Opening Google Picker…"
                                                    AuthLoadingPhase.VERIFYING -> "Verifying with Google…"
                                                    AuthLoadingPhase.PREPARING_WORKSPACE -> "Opening workspace…"
                                                    AuthLoadingPhase.SUCCESS -> "Signed in securely"
                                                    AuthLoadingPhase.IDLE -> "Connecting with Google…"
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 6.dp)
                                                ) {
                                                    if (phase == AuthLoadingPhase.SUCCESS) {
                                                        Icon(
                                                            imageVector = Icons.Default.CheckCircle,
                                                            contentDescription = "Signed in",
                                                            tint = LuxuryAuthPalette.DeepTeal,
                                                            modifier = Modifier
                                                                .size(20.dp)
                                                                .testTag("google_login_loading_spinner")
                                                        )
                                                    } else {
                                                        PremiumGoogleSignInProgress(modifier = Modifier.size(20.dp))
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = activeLabel,
                                                        color = if (phase == AuthLoadingPhase.SUCCESS) {
                                                            LuxuryAuthPalette.DeepTeal
                                                        } else {
                                                            LuxuryAuthPalette.WarmInk
                                                        },
                                                        fontSize = 13.5.sp,
                                                        fontFamily = FontFamily.Serif,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    text = if (isOneTapEnabled) {
                                                        loginCfg.googleOneTapButtonText.ifBlank { "Continue with Google (One Tap)" }
                                                    } else {
                                                        loginCfg.googleButtonText.ifBlank { "Continue with Google" }
                                                    },
                                                    color = if (useCustom) parseHexColor(loginCfg.googleBtnTextColorHex, LuxuryAuthPalette.WarmInk) else LuxuryAuthPalette.WarmInk,
                                                    fontSize = resolvedBtnFontSize,
                                                    fontFamily = resolvedFont,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 8.dp)
                                                )
                                            }
                                        }

                                        if (isOneTapEnabled) {
                                            // FAST Pill Badge on Right (Lavender luxury surface)
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = LuxuryAuthPalette.LavenderSurface,
                                                border = BorderStroke(1.dp, LuxuryAuthPalette.LavenderBorder)
                                            ) {
                                                Text(
                                                    text = "FAST",
                                                    color = LuxuryAuthPalette.LavenderAccent,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Serif,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                                                )
                                            }
                                        } else {
                                            // Standard Google Sign-In Badge (Soft Teal luxury surface)
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = LuxuryAuthPalette.SoftTealSurface,
                                                border = BorderStroke(1.dp, LuxuryAuthPalette.SoftTealBorder)
                                            ) {
                                                Text(
                                                    text = "STANDARD",
                                                    color = LuxuryAuthPalette.DeepTeal,
                                                    fontSize = 9.sp,
                                                    fontFamily = FontFamily.Serif,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Minimal, branded inline status strip for One-Tap / Google auth feedback
                            LuxuryInlineAuthStatusStrip(
                                phase = authLoadingPhase,
                                flowType = activeAuthFlow,
                                appName = appName.ifBlank { "Portal" }
                            )

                            // OR Divider with Pill
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(1.dp)
                                        .background(LuxuryAuthPalette.ChampagneBorder)
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = LuxuryAuthPalette.PeachSurface,
                                    border = BorderStroke(1.dp, LuxuryAuthPalette.ChampagneBorder),
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = "OR",
                                        color = LuxuryAuthPalette.WarmInk,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 2.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(1.dp)
                                        .background(Color(0xFFE6C687))
                                )
                            }

                            // Login with Email Button
                            val resolvedEmailBg = if (useCustom) parseHexColor(loginCfg.emailBtnBgColorHex, Color(0xFF6B114D)) else Color(0xFF6B114D)
                            val resolvedEmailText = if (useCustom) parseHexColor(loginCfg.emailBtnTextColorHex, Color.White) else Color.White
                            Surface(
                                onClick = { if (!isSigningIn) onEmailLoginClick() },
                                enabled = !isSigningIn,
                                shape = RoundedCornerShape(resolvedBtnCorner),
                                border = if (useCustom && resolvedBtnBorderWidth > 0.dp) {
                                    BorderStroke(resolvedBtnBorderWidth, parseHexColor(loginCfg.emailBtnBorderColorHex, Color(0xFF470836)))
                                } else null,
                                shadowElevation = if (isSigningIn) 1.dp else 5.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("email_login_button")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(
                                            if (useCustom) Modifier.background(resolvedEmailBg)
                                            else Modifier.background(
                                                Brush.verticalGradient(
                                                    listOf(Color(0xFF6B114D), Color(0xFF470836))
                                                )
                                            )
                                        )
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MailOutline,
                                        contentDescription = "Login with Email",
                                        tint = resolvedEmailText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = loginCfg.emailButtonText.ifBlank { "Login with Email" },
                                        color = resolvedEmailText,
                                        fontSize = resolvedBtnFontSize,
                                        fontFamily = resolvedFont,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = resolvedEmailText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            // Create New Account (Sign Up) Button
                            val resolvedCreateBg = if (useCustom) parseHexColor(loginCfg.createAccountBtnBgColorHex, LuxuryAuthPalette.BlushSurface) else LuxuryAuthPalette.BlushSurface
                            val resolvedCreateText = if (useCustom) parseHexColor(loginCfg.createAccountBtnTextColorHex, Color(0xFF520935)) else Color(0xFF520935)
                            val resolvedCreateBorder = if (useCustom) parseHexColor(loginCfg.createAccountBtnBorderColorHex, LuxuryAuthPalette.PlumInk) else LuxuryAuthPalette.PlumInk
                            Surface(
                                onClick = { if (!isSigningIn) onCreateAccountClick() },
                                enabled = !isSigningIn,
                                shape = RoundedCornerShape(resolvedBtnCorner),
                                color = resolvedCreateBg,
                                border = if (resolvedBtnBorderWidth > 0.dp) BorderStroke(resolvedBtnBorderWidth, resolvedCreateBorder) else null,
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("create_account_button")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PersonAddAlt1,
                                        contentDescription = "Create New Account",
                                        tint = resolvedCreateText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = loginCfg.createAccountButtonText.ifBlank { "Create New Account (Sign Up)" },
                                        color = resolvedCreateText,
                                        fontSize = resolvedBtnFontSize,
                                        fontFamily = resolvedFont,
                                        fontWeight = FontWeight.ExtraBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = resolvedCreateText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            // Forgot Password? Link with Lock Icon (48dp accessible touch target)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(enabled = !isSigningIn) { onForgotPasswordClick() }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 16.dp)
                                    .testTag("forgot_password_link")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = resolvedCreateText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = loginCfg.forgotPasswordText.ifBlank { "Forgot Password?" },
                                    color = resolvedCreateText,
                                    fontSize = 14.sp,
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                )
                            }

                            // Feature Information Strip Pill (Soft Teal luxury surface)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = LuxuryAuthPalette.SoftTealSurface,
                                border = BorderStroke(1.dp, LuxuryAuthPalette.SoftTealBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    // Instant Access
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = Color(0xFF16A34A),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Instant Access",
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF0F172A),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .width(1.dp)
                                            .height(16.dp)
                                            .background(Color(0xFFE6C687))
                                    )

                                    // Sync Across Devices
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Sync,
                                            contentDescription = null,
                                            tint = Color(0xFF520935),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Sync Across Devices",
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF0F172A),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .width(1.dp)
                                            .height(16.dp)
                                            .background(Color(0xFFE6C687))
                                    )

                                    // Secure & Reliable
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        GoldShieldBadgeIcon(modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Secure & Reliable",
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF0F172A),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. LOGIN & ACCOUNT HELP BUTTON (Lavender luxury surface)
                    Surface(
                        onClick = onSupportClick,
                        shape = RoundedCornerShape(50),
                        color = LuxuryAuthPalette.LavenderSurface,
                        border = BorderStroke(1.5.dp, LuxuryAuthPalette.LavenderBorder),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .wrapContentWidth()
                            .testTag("login_help_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Help,
                                contentDescription = "Login & Account Help",
                                tint = Color(0xFF520935),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = loginCfg.helpButtonText.ifBlank { "Login & Account Help" },
                                color = Color(0xFF0F172A),
                                fontSize = 14.sp,
                                fontFamily = resolvedFont,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FeatureBadgeItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
    }
}


