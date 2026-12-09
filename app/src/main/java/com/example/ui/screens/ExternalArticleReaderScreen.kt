package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.CurrentAffair
import com.example.util.ExternalArticleUtils

private sealed interface ExternalReaderState {
    data object Checking : ExternalReaderState
    data object WebViewReady : ExternalReaderState
    data class Fallback(val reason: String, val canRetryInApp: Boolean) : ExternalReaderState
}

/**
 * Full-screen reader for manually curated External Articles.
 *
 * Behavior:
 * 1. Clearly attributes the original Source Website Name & domain.
 * 2. Performs a header-only embedding permission check (X-Frame-Options / CSP frame-ancestors).
 * 3. Renders the original URL inside a sandboxed Android WebView when embedding is permitted.
 * 4. Automatically switches to a polished External Browser Fallback card if embedding is disallowed
 *    or if WebView encounters load/HTTP/SSL errors, while always providing an Open in Browser button.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExternalArticleReaderScreen(
    article: CurrentAffair,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    val context = LocalContext.current
    val targetUrl = remember(article.id, article.externalUrl, article.sourceUrl) {
        article.externalUrl.ifBlank { article.sourceUrl.orEmpty() }.trim()
    }
    val sourceLabel = remember(article.sourceWebsiteName, targetUrl) {
        article.sourceWebsiteName.trim().ifBlank {
            ExternalArticleUtils.extractDisplayHost(targetUrl).ifBlank { "External Source" }
        }
    }
    val displayHost = remember(targetUrl) {
        ExternalArticleUtils.extractDisplayHost(targetUrl)
    }

    var readerState by remember(article.id) { mutableStateOf<ExternalReaderState>(ExternalReaderState.Checking) }
    var reloadNonce by remember(article.id) { mutableIntStateOf(0) }
    var loadProgress by remember(article.id) { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun openInExternalBrowser() {
        if (!ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
            Toast.makeText(context, "External article URL is invalid.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No browser app found to open this link.", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler {
        val wv = webViewRef
        if (readerState is ExternalReaderState.WebViewReady && wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onBack()
        }
    }

    LaunchedEffect(article.id, targetUrl, reloadNonce) {
        if (!ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
            readerState = ExternalReaderState.Fallback(
                reason = "This article link is malformed or unavailable.",
                canRetryInApp = false
            )
            return@LaunchedEffect
        }
        readerState = ExternalReaderState.Checking
        loadProgress = 15
        when (val policy = ExternalArticleUtils.checkUrlEmbeddingPermission(targetUrl)) {
            is ExternalArticleUtils.EmbeddingPolicyResult.Allowed -> {
                readerState = ExternalReaderState.WebViewReady
            }
            is ExternalArticleUtils.EmbeddingPolicyResult.Disallowed -> {
                readerState = ExternalReaderState.Fallback(
                    reason = policy.reason,
                    canRetryInApp = false
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            } catch (_: Exception) {
            }
        }
    }

    Scaffold(
        containerColor = CaPalette.IvoryBg,
        topBar = {
            CaFullScreenTopBar(
                title = article.title,
                eyebrow = "$sourceLabel • EXTERNAL ARTICLE",
                onBack = {
                    val wv = webViewRef
                    if (readerState is ExternalReaderState.WebViewReady && wv != null && wv.canGoBack()) {
                        wv.goBack()
                    } else {
                        onBack()
                    }
                },
                onHome = onHome,
                testTagPrefix = "ca_external_reader",
                trailingAction = {
                    if (readerState is ExternalReaderState.WebViewReady) {
                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ca_external_reader_reload_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload external article",
                                tint = CaPalette.InkSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = { openInExternalBrowser() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ca_external_reader_open_browser_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open original article in external browser",
                            tint = CaPalette.Emerald
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("ca_external_reader_container")
        ) {
            // Source Website Attribution Strip
            Surface(
                color = Color(0xFFEEF2FF),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Public,
                        contentDescription = null,
                        tint = Color(0xFF3730A3),
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Source: $sourceLabel",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1E1B4B),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (displayHost.isNotBlank()) {
                            Text(
                                text = "$displayHost • ${article.category} • ${article.language}",
                                fontSize = 10.5.sp,
                                color = Color(0xFF4338CA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(
                        onClick = { openInExternalBrowser() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Text(
                            text = "Browser",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF3730A3)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = Color(0xFF3730A3),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            if (readerState is ExternalReaderState.Checking || (readerState is ExternalReaderState.WebViewReady && loadProgress in 1..99)) {
                LinearProgressIndicator(
                    progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                    color = CaPalette.Emerald,
                    trackColor = CaPalette.MintBg,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            when (val state = readerState) {
                is ExternalReaderState.Checking -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = CaPalette.Emerald)
                            Text(
                                text = "Opening article from $sourceLabel...",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CaPalette.InkPrimary
                            )
                            Text(
                                text = "Verifying in-app viewing permissions",
                                fontSize = 12.sp,
                                color = CaPalette.InkMuted
                            )
                        }
                    }
                }

                is ExternalReaderState.WebViewReady -> {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("ca_external_reader_webview"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    setSupportZoom(true)
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val nextUrl = request?.url?.toString().orEmpty()
                                        if (ExternalArticleUtils.isValidHttpUrl(nextUrl)) {
                                            return false // Allow http/https navigation inside WebView
                                        }
                                        if (nextUrl.startsWith("mailto:", ignoreCase = true) ||
                                            nextUrl.startsWith("tel:", ignoreCase = true)
                                        ) {
                                            try {
                                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(nextUrl)))
                                            } catch (_: Exception) {
                                            }
                                        }
                                        return true
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            readerState = ExternalReaderState.Fallback(
                                                reason = "This page could not be displayed inside the app. You can open it directly in your browser.",
                                                canRetryInApp = true
                                            )
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: WebResourceResponse?
                                    ) {
                                        val code = errorResponse?.statusCode ?: 0
                                        if (request?.isForMainFrame == true && code >= 400) {
                                            readerState = ExternalReaderState.Fallback(
                                                reason = "$sourceLabel blocked in-app viewing (HTTP $code). Open the original article in your browser instead.",
                                                canRetryInApp = true
                                            )
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        readerState = ExternalReaderState.Fallback(
                                            reason = "Secure in-app preview could not verify this site's certificate. Please open it in your device browser.",
                                            canRetryInApp = false
                                        )
                                    }
                                }
                                webViewRef = this
                                loadUrl(targetUrl)
                            }
                        }
                    )
                }

                is ExternalReaderState.Fallback -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp)
                            .testTag("ca_external_reader_fallback"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = CaPalette.CardWhite,
                            border = BorderStroke(1.2.dp, CaPalette.SubtleGoldBorder),
                            shadowElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEEF2FF)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = Color(0xFF3730A3),
                                        modifier = Modifier.size(30.dp)
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFFEEF2FF)
                                ) {
                                    Text(
                                        text = "SOURCE: ${sourceLabel.uppercase()}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.8.sp,
                                        color = Color(0xFF3730A3),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }

                                Text(
                                    text = article.title,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = CaPalette.InkPrimary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 24.sp
                                )

                                if (article.summary.isNotBlank()) {
                                    Text(
                                        text = article.summary,
                                        fontSize = 13.5.sp,
                                        color = CaPalette.InkSecondary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 20.sp
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CaPalette.WarmSurface,
                                    border = BorderStroke(1.dp, CaPalette.ChampagneBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = state.reason,
                                        fontSize = 12.5.sp,
                                        color = CaPalette.InkSecondary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 18.sp,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }

                                Button(
                                    onClick = { openInExternalBrowser() },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = CaPalette.Emerald),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("ca_external_open_browser_cta")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Open Original Article in Browser",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (state.canRetryInApp) {
                                    OutlinedButton(
                                        onClick = { reloadNonce++ },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry In-App View", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
