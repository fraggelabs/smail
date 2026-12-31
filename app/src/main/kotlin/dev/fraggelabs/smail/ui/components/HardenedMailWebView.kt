package dev.fraggelabs.smail.ui.components

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewFeature
import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.html.HtmlSanitizer
import dev.fraggelabs.smail.core.security.html.RasterImageSniffer
import dev.fraggelabs.smail.core.security.html.SafeRemoteImageFetcher
import dev.fraggelabs.smail.core.security.phishing.SanitizedLink
import dev.fraggelabs.smail.domain.model.MessageBodyContent
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Strictly locked-down, zero-JavaScript HTML email renderer.
 *
 * Security invariants:
 * - `javaScriptEnabled = false`, zero DOM/database storage, zero file/content access, zero cookies.
 * - Served exclusively from virtual HTTPS origin `https://appassets.androidplatform.net/message.html`
 *   with permanent `Content-Security-Policy` locked to `'self'` (never relaxed to `https:`).
 * - Link taps resolve pre-analyzed [SanitizedLink] entries via `/link/<token>` (zero JS required).
 * - Opt-in remote image reload rewrites `data-smail-img-token` -> `/remote-img/<token>` in Kotlin
 *   and proxies only pre-approved HTTPS URLs through [SafeRemoteImageFetcher].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HardenedMailWebView(
    body: MessageBodyContent,
    allowRemoteImages: Boolean,
    isDarkTheme: Boolean,
    forceDarkCanvas: Boolean,
    resolveInlineCidFile: (cid: String) -> File?,
    remoteImageFetcher: SafeRemoteImageFetcher,
    onLinkTapped: (SanitizedLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val useLightPaperCard = isDarkTheme && body.hasComplexInlineStyling && !forceDarkCanvas
    val textColorHex = if (useLightPaperCard) {
        "#1C1B1F"
    } else {
        toCssHex(MaterialTheme.colorScheme.onSurface.toArgb())
    }
    val linkColorHex = if (useLightPaperCard) {
        "#1B4F8A"
    } else {
        toCssHex(MaterialTheme.colorScheme.primary.toArgb())
    }
    val bgCss = if (useLightPaperCard) "#FAFAFA" else "transparent"

    val htmlBytes = remember(
        body.sanitizedHtml,
        body.remoteImages,
        allowRemoteImages,
        textColorHex,
        linkColorHex,
        bgCss,
    ) {
        val rawSanitized = body.sanitizedHtml.orEmpty()
        val renderedBody = if (allowRemoteImages && body.hasRemoteImages) {
            HtmlSanitizer.enableRemoteImages(rawSanitized, body.remoteImages)
        } else {
            rawSanitized
        }
        buildHtmlDocument(
            bodyFragment = renderedBody,
            textColorHex = textColorHex,
            linkColorHex = linkColorHex,
            backgroundCss = bgCss,
        ).toByteArray(Charsets.UTF_8)
    }

    val currentAllowRemote by rememberUpdatedState(allowRemoteImages)
    val currentHtmlBytes by rememberUpdatedState(htmlBytes)
    val currentOnLinkTapped by rememberUpdatedState(onLinkTapped)
    val currentCidResolver by rememberUpdatedState(resolveInlineCidFile)

    val webView = remember(context) {
        createLockedDownWebView(context)
    }

    val client = remember(body.links, body.remoteImages, remoteImageFetcher) {
        HardenedMailWebViewClient(
            links = body.links,
            remoteImages = body.remoteImages,
            htmlBytesProvider = { currentHtmlBytes },
            allowRemoteImages = { currentAllowRemote },
            resolveInlineCidFile = { cid -> currentCidResolver(cid) },
            remoteImageFetcher = remoteImageFetcher,
            onLinkTapped = { link -> currentOnLinkTapped(link) },
        )
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.clearHistory()
            webView.clearCache(true)
            webView.destroy()
        }
    }

    LaunchedEffect(webView, client, htmlBytes, forceDarkCanvas, isDarkTheme) {
        webView.webViewClient = client
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(
                webView.settings,
                isDarkTheme && forceDarkCanvas,
            )
        }
        webView.setBackgroundColor(if (useLightPaperCard) Color.parseColor("#FAFAFA") else Color.TRANSPARENT)
        webView.loadUrl(VIRTUAL_MESSAGE_URL)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (useLightPaperCard) 18.dp else 0.dp),
        color = if (useLightPaperCard) {
            androidx.compose.ui.graphics.Color(0xFFFAFAFA)
        } else {
            androidx.compose.ui.graphics.Color.Transparent
        },
        tonalElevation = 0.dp,
    ) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun createLockedDownWebView(context: android.content.Context): WebView {
    CookieManager.getInstance().setAcceptCookie(false)
    return WebView(context).apply {
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = WebView.OVER_SCROLL_NEVER
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        settings.apply {
            javaScriptEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            domStorageEnabled = false
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = false
            builtInZoomControls = false
            displayZoomControls = false
        }
    }
}

private class HardenedMailWebViewClient(
    private val links: Map<String, SanitizedLink>,
    private val remoteImages: Map<String, String>,
    private val htmlBytesProvider: () -> ByteArray,
    private val allowRemoteImages: () -> Boolean,
    private val resolveInlineCidFile: (String) -> File?,
    private val remoteImageFetcher: SafeRemoteImageFetcher,
    private val onLinkTapped: (SanitizedLink) -> Unit,
) : WebViewClientCompat() {

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse {
        val url = request.url
        if (url.scheme != "https" || url.host != SecurityConstants.VIRTUAL_WEBVIEW_HOST) {
            return blockedResponse()
        }
        val path = url.path.orEmpty()
        return when {
            path == "/message.html" -> WebResourceResponse(
                "text/html",
                "utf-8",
                200,
                "OK",
                mapOf(
                    "Content-Security-Policy" to SecurityConstants.HTML_CSP_HEADER,
                    "X-Content-Type-Options" to "nosniff",
                    "Referrer-Policy" to "no-referrer",
                ),
                ByteArrayInputStream(htmlBytesProvider()),
            )
            path.startsWith("/cid/") -> serveInlineCid(path.removePrefix("/cid/"))
            path.startsWith("/remote-img/") && allowRemoteImages() ->
                serveProxiedRemoteImage(path.removePrefix("/remote-img/"))
            else -> blockedResponse()
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (
            url.scheme == "https" &&
            url.host == SecurityConstants.VIRTUAL_WEBVIEW_HOST &&
            url.path?.startsWith("/link/") == true
        ) {
            val token = url.path.orEmpty().removePrefix("/link/")
            links[token]?.let(onLinkTapped)
        }
        return true
    }

    private fun serveInlineCid(encodedCid: String): WebResourceResponse {
        val cid = runCatching { URLDecoder.decode(encodedCid, StandardCharsets.UTF_8.name()) }
            .getOrNull() ?: return blockedResponse()
        val file = resolveInlineCidFile(cid) ?: return blockedResponse()
        val verifiedMime = RasterImageSniffer.sniffFromFile(file) ?: return blockedResponse()
        return WebResourceResponse(
            verifiedMime,
            null,
            200,
            "OK",
            mapOf("X-Content-Type-Options" to "nosniff"),
            FileInputStream(file),
        )
    }

    private fun serveProxiedRemoteImage(token: String): WebResourceResponse {
        val approvedUrl = remoteImages[token] ?: return blockedResponse()
        val fetched = remoteImageFetcher.fetchSafeRasterImage(approvedUrl) ?: return blockedResponse()
        return WebResourceResponse(
            fetched.mimeType,
            null,
            200,
            "OK",
            mapOf(
                "X-Content-Type-Options" to "nosniff",
                "Cache-Control" to "no-store",
            ),
            ByteArrayInputStream(fetched.bytes),
        )
    }

    private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )
}

private fun buildHtmlDocument(
    bodyFragment: String,
    textColorHex: String,
    linkColorHex: String,
    backgroundCss: String,
): String = """
    <!DOCTYPE html>
    <html>
    <head>
      <meta charset="utf-8">
      <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=2.0">
      <meta http-equiv="Content-Security-Policy" content="${SecurityConstants.HTML_CSP_HEADER}">
      <style>
        html, body {
          margin: 0;
          padding: 12px 14px;
          background: $backgroundCss;
          color: $textColorHex;
          font-family: -apple-system, Roboto, sans-serif;
          font-size: 15px;
          line-height: 1.55;
          word-wrap: break-word;
          overflow-wrap: anywhere;
        }
        a { color: $linkColorHex; text-decoration: underline; }
        img { max-width: 100%; height: auto; border-radius: 6px; }
        pre, code { white-space: pre-wrap; font-size: 13px; }
        blockquote {
          margin: 8px 0;
          padding-left: 12px;
          border-left: 3px solid rgba(128, 128, 128, 0.45);
          opacity: 0.85;
        }
        table { max-width: 100% !important; border-collapse: collapse; }
      </style>
    </head>
    <body>$bodyFragment</body>
    </html>
""".trimIndent()

private fun toCssHex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

private const val VIRTUAL_MESSAGE_URL = "https://${SecurityConstants.VIRTUAL_WEBVIEW_HOST}/message.html"
