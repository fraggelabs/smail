package dev.fraggelabs.smail.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewClientCompat
import java.io.ByteArrayInputStream

/**
 * Single-slot pool of strictly locked-down, zero-JS [WebView] instances.
 *
 * Eliminates the ~500–1000ms Chromium WebView cold-creation penalty when opening or reopening
 * cached HTML emails while preserving full security isolation:
 * - Zero JS, zero cookies, zero DOM/database storage, zero file/content access, `LOAD_NO_CACHE`.
 * - On release, immediately installs [InertBlockedWebViewClient] (dropping all per-message
 *   references), navigates to `about:blank`, clears history & cache, detaches from parent, and
 *   resets the wrapper context to `applicationContext` to guarantee zero Activity leaks.
 */
object HardenedWebViewPool {

    private var pooledWebView: WebView? = null
    private var prewarmScheduled = false

    fun prewarm(context: Context) {
        if (pooledWebView != null || prewarmScheduled) return
        val appContext = context.applicationContext
        prewarmScheduled = true
        Looper.getMainLooper().queue.addIdleHandler {
            if (pooledWebView == null) {
                runCatching {
                    val webView = createLockedDownWebView(MutableContextWrapper(appContext))
                    webView.webViewClient = InertBlockedWebViewClient
                    webView.loadUrl("about:blank")
                    pooledWebView = webView
                }
            }
            false
        }
    }

    fun acquire(context: Context): WebView {
        val existing = pooledWebView
        if (existing != null) {
            pooledWebView = null
            (existing.parent as? ViewGroup)?.removeView(existing)
            (existing.context as? MutableContextWrapper)?.baseContext = context
            return existing
        }
        return createLockedDownWebView(MutableContextWrapper(context))
    }

    fun release(webView: WebView) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.webViewClient = InertBlockedWebViewClient
        webView.loadUrl("about:blank")
        webView.clearHistory()
        webView.clearCache(true)
        (webView.context as? MutableContextWrapper)?.baseContext = webView.context.applicationContext

        if (pooledWebView == null) {
            pooledWebView = webView
        } else {
            webView.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createLockedDownWebView(context: Context): WebView {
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

    private object InertBlockedWebViewClient : WebViewClientCompat() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse = WebResourceResponse(
            "text/plain",
            "utf-8",
            403,
            "Blocked",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0)),
        )

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean = true
    }
}
