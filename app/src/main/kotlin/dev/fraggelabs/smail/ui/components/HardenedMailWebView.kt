package dev.fraggelabs.smail.ui.components

import android.graphics.Color
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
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
import dev.fraggelabs.smail.ui.theme.LocalThemeBackdropBrush
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Strictly locked-down, zero-JavaScript HTML email renderer backed by [HardenedWebViewPool].
 *
 * Security invariants:
 * - `javaScriptEnabled = false`, zero DOM/database storage, zero file/content access, zero cookies.
 * - Served exclusively from virtual HTTPS origin `https://appassets.androidplatform.net/message.html`
 *   with permanent `Content-Security-Policy` locked to `'self'` (never relaxed to `https:`).
 * - Link taps resolve pre-analyzed [SanitizedLink] entries via `/link/<token>` (zero JS required).
 * - Opt-in remote image reload rewrites `data-smail-img-token` -> `/remote-img/<token>` in Kotlin
 *   and proxies only pre-approved HTTPS URLs through [SafeRemoteImageFetcher].
 */
private data class WebViewSurfaceStyle(
    val showCardFrame: Boolean,
    val cardColor: androidx.compose.ui.graphics.Color,
    val textColorHex: String,
    val linkColorHex: String,
    val bgCss: String,
    val webViewBgInt: Int,
)

@Composable
private fun resolveWebViewSurfaceStyle(
    isDarkTheme: Boolean,
    forceDarkCanvas: Boolean,
    hasComplexInlineStyling: Boolean,
): WebViewSurfaceStyle {
    val hasGradientBackdrop = LocalThemeBackdropBrush.current != null
    val useLightPaperCard = isDarkTheme && hasComplexInlineStyling && !forceDarkCanvas
    val colors = MaterialTheme.colorScheme
    return when {
        useLightPaperCard -> WebViewSurfaceStyle(
            showCardFrame = true,
            cardColor = androidx.compose.ui.graphics.Color(0xFFFAFAFA),
            textColorHex = "#1C1B1F",
            linkColorHex = "#1B4F8A",
            bgCss = "#FAFAFA",
            webViewBgInt = Color.parseColor("#FAFAFA"),
        )
        hasGradientBackdrop -> {
            val surface = colors.surfaceContainerLowest
            WebViewSurfaceStyle(
                showCardFrame = true,
                cardColor = surface,
                textColorHex = toCssHex(colors.onSurface.toArgb()),
                linkColorHex = toCssHex(colors.primary.toArgb()),
                bgCss = toCssHex(surface.toArgb()),
                webViewBgInt = surface.toArgb(),
            )
        }
        else -> WebViewSurfaceStyle(
            showCardFrame = false,
            cardColor = androidx.compose.ui.graphics.Color.Transparent,
            textColorHex = toCssHex(colors.onSurface.toArgb()),
            linkColorHex = toCssHex(colors.primary.toArgb()),
            bgCss = "transparent",
            webViewBgInt = Color.TRANSPARENT,
        )
    }
}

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
    val style = resolveWebViewSurfaceStyle(isDarkTheme, forceDarkCanvas, body.hasComplexInlineStyling)

    val htmlDocument = remember(body.sanitizedHtml, body.remoteImages, allowRemoteImages, style) {
        val rawSanitized = body.sanitizedHtml.orEmpty()
        val renderedBody = if (allowRemoteImages && body.hasRemoteImages) {
            HtmlSanitizer.enableRemoteImages(rawSanitized, body.remoteImages)
        } else {
            rawSanitized
        }
        buildHtmlDocument(
            bodyFragment = renderedBody,
            textColorHex = style.textColorHex,
            linkColorHex = style.linkColorHex,
            backgroundCss = style.bgCss,
        )
    }

    val htmlBytes = remember(htmlDocument) { htmlDocument.toByteArray(Charsets.UTF_8) }
    val currentLinks by rememberUpdatedState(body.links)
    val currentRemoteImages by rememberUpdatedState(body.remoteImages)
    val currentAllowRemote by rememberUpdatedState(allowRemoteImages)
    val currentHtmlBytes by rememberUpdatedState(htmlBytes)
    val currentOnLinkTapped by rememberUpdatedState(onLinkTapped)
    val currentCidResolver by rememberUpdatedState(resolveInlineCidFile)

    val webView = remember(context) { HardenedWebViewPool.acquire(context) }
    val client = remember(webView, remoteImageFetcher) {
        HardenedMailWebViewClient(
            linksProvider = { currentLinks },
            remoteImagesProvider = { currentRemoteImages },
            htmlBytesProvider = { currentHtmlBytes },
            allowRemoteImages = { currentAllowRemote },
            resolveInlineCidFile = { cid -> currentCidResolver(cid) },
            remoteImageFetcher = remoteImageFetcher,
            onLinkTapped = { link -> currentOnLinkTapped(link) },
        )
    }

    DisposableEffect(webView) {
        webView.webViewClient = client
        onDispose { HardenedWebViewPool.release(webView) }
    }

    // Keyed on structural String htmlDocument (not ByteArray), preventing duplicate reloads on recomposition.
    LaunchedEffect(webView, htmlDocument, forceDarkCanvas, isDarkTheme, style.webViewBgInt) {
        webView.webViewClient = client
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, isDarkTheme && forceDarkCanvas)
        }
        webView.setBackgroundColor(style.webViewBgInt)
        webView.loadUrl(VIRTUAL_MESSAGE_URL)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (style.showCardFrame) 18.dp else 0.dp),
        color = style.cardColor,
        border = if (style.showCardFrame) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))
        } else {
            null
        },
        tonalElevation = 0.dp,
    ) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth())
    }
}

private class HardenedMailWebViewClient(
    private val linksProvider: () -> Map<String, SanitizedLink>,
    private val remoteImagesProvider: () -> Map<String, String>,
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
            linksProvider()[token]?.let(onLinkTapped)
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
        val approvedUrl = remoteImagesProvider()[token] ?: return blockedResponse()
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
          overflow-wrap: break-word;
        }
        img { max-width: 100%; height: auto; border-radius: 8px; }
        table { max-width: 100%; border-collapse: collapse; }
        pre, code { white-space: pre-wrap; word-break: break-word; }
        a { color: $linkColorHex; text-decoration: underline; }
        blockquote {
          margin: 8px 0;
          padding-left: 12px;
          border-left: 3px solid $linkColorHex;
          opacity: 0.85;
        }
      </style>
    </head>
    <body>$bodyFragment</body>
    </html>
""".trimIndent()

private fun toCssHex(argb: Int): String = String.format("#%06X", 0xFFFFFF and argb)

private const val VIRTUAL_MESSAGE_URL = "https://${SecurityConstants.VIRTUAL_WEBVIEW_HOST}/message.html"
