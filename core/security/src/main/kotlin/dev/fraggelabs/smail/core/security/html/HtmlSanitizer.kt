package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.phishing.LinkSafetyAnalyzer
import dev.fraggelabs.smail.core.security.phishing.SanitizedLink
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Safelist
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Result of sanitizing an untrusted HTML email body.
 *
 * All fields are `@Serializable` so Room `MessageBodyEntity` can persist `links` and `remoteImages`
 * maps alongside `sanitizedHtml` and `sanitizerVersion`, preserving offline phishing inspection and
 * opt-in remote image loading without re-sanitizing on every open.
 */
@Serializable
data class SanitizedHtmlResult(
    val sanitizedHtml: String,
    val links: Map<String, SanitizedLink>,
    val remoteImages: Map<String, String>,
    val inlineCidReferences: Set<String>,
    val hasRemoteImages: Boolean,
    val hasBlockedHttpImages: Boolean,
    val hasComplexInlineStyling: Boolean,
    val sanitizerVersion: Int = SecurityConstants.HTML_SANITIZER_VERSION,
)

/**
 * Two-stage allowlist HTML email sanitizer designed for a zero-JavaScript locked-down WebView.
 */
object HtmlSanitizer {

    private const val MAX_INLINE_DATA_IMAGE_CHARS = 256 * 1024

    private val DANGEROUS_CONTAINERS = listOf(
        "script", "style", "iframe", "frame", "frameset", "object", "embed", "applet",
        "form", "input", "button", "textarea", "select", "option",
        "meta", "link", "base", "title", "head",
        "svg", "math", "noscript", "template", "canvas", "audio", "video", "source", "track",
    ).joinToString(",")

    private val SAFE_DATA_IMAGE_PREFIXES = listOf(
        "data:image/png;base64,",
        "data:image/jpeg;base64,",
        "data:image/jpg;base64,",
        "data:image/gif;base64,",
        "data:image/webp;base64,",
    )

    private val STRICT_SAFELIST: Safelist = Safelist.none()
        .addTags(
            "a", "b", "blockquote", "br", "caption", "code", "col", "colgroup",
            "dd", "del", "div", "dl", "dt", "em", "h1", "h2", "h3", "h4", "h5", "h6",
            "hr", "i", "img", "ins", "li", "mark", "ol", "p", "pre", "q", "s", "small",
            "span", "strong", "sub", "sup", "table", "tbody", "td", "tfoot", "th", "thead",
            "tr", "u", "ul",
        )
        .addAttributes("a", "href", "title")
        .addAttributes("img", "src", "alt", "title", "width", "height")
        .addAttributes("table", "border", "cellpadding", "cellspacing", "width", "align")
        .addAttributes("td", "colspan", "rowspan", "width", "align", "valign")
        .addAttributes("th", "colspan", "rowspan", "width", "align", "valign")
        .addAttributes("col", "span", "width")
        .addAttributes("colgroup", "span", "width")
        .addAttributes("div", "align")
        .addAttributes("p", "align")
        .addAttributes(":all", "style", "dir", "lang")
        .addProtocols("a", "href", "http", "https", "mailto")
        .addProtocols("img", "src", "http", "https", "cid", "data")

    fun sanitize(rawHtml: String): SanitizedHtmlResult {
        if (rawHtml.isBlank()) {
            return SanitizedHtmlResult(
                sanitizedHtml = "",
                links = emptyMap(),
                remoteImages = emptyMap(),
                inlineCidReferences = emptySet(),
                hasRemoteImages = false,
                hasBlockedHttpImages = false,
                hasComplexInlineStyling = false,
            )
        }

        val preDoc = Jsoup.parse(rawHtml)
        preDoc.select(DANGEROUS_CONTAINERS).remove()
        val preCleanedBody = preDoc.body().html()

        val outputSettings = Document.OutputSettings().prettyPrint(false)
        val safelistCleaned = Jsoup.clean(preCleanedBody, "", STRICT_SAFELIST, outputSettings)

        val doc = Jsoup.parseBodyFragment(safelistCleaned)
        doc.outputSettings(outputSettings)

        val hasComplexStyling = filterInlineStyles(doc) || doc.select("table").size >= 2
        val links = rewriteAndInspectLinks(doc)
        val imageOutcome = rewriteAndGateImages(doc)

        return SanitizedHtmlResult(
            sanitizedHtml = doc.body().html(),
            links = links,
            remoteImages = imageOutcome.remoteImages,
            inlineCidReferences = imageOutcome.inlineCidReferences,
            hasRemoteImages = imageOutcome.remoteImages.isNotEmpty(),
            hasBlockedHttpImages = imageOutcome.hasBlockedHttpImages,
            hasComplexInlineStyling = hasComplexStyling,
        )
    }

    /**
     * Zero-JS opt-in remote image activation.
     *
     * Rewrites `data-smail-img-token="<token>"` attributes on already-sanitized HTML to virtual
     * proxy paths under `https://appassets.androidplatform.net/remote-img/<token>`, keeping
     * WebView's CSP permanently locked to `'self'`.
     */
    fun enableRemoteImages(
        sanitizedHtml: String,
        remoteImages: Map<String, String>,
    ): String {
        if (sanitizedHtml.isBlank() || remoteImages.isEmpty()) return sanitizedHtml
        val doc = Jsoup.parseBodyFragment(sanitizedHtml)
        doc.outputSettings(Document.OutputSettings().prettyPrint(false))
        doc.select("img[data-smail-img-token]").forEach { img ->
            val token = img.attr("data-smail-img-token")
            if (token in remoteImages) {
                img.attr("src", "https://${SecurityConstants.VIRTUAL_WEBVIEW_HOST}/remote-img/$token")
                img.removeAttr("data-smail-img-token")
            }
        }
        return doc.body().html()
    }

    /**
     * Extracts plain readable text from already-sanitized HTML for snippets and FTS4 search indexing.
     */
    fun extractPlainText(sanitizedHtml: String): String {
        if (sanitizedHtml.isBlank()) return ""
        return Jsoup.parseBodyFragment(sanitizedHtml).text()
    }

    private fun filterInlineStyles(doc: Document): Boolean {
        var hasComplexColors = false
        doc.select("[style]").forEach { el ->
            val filtered = CssAllowlistFilter.filterInlineStyle(el.attr("style"))
            if (filtered.hasComplexColorStyling) {
                hasComplexColors = true
            }
            if (filtered.style.isBlank()) {
                el.removeAttr("style")
            } else {
                el.attr("style", filtered.style)
            }
        }
        return hasComplexColors
    }

    private fun rewriteAndInspectLinks(doc: Document): Map<String, SanitizedLink> {
        val links = linkedMapOf<String, SanitizedLink>()
        var linkIndex = 0
        doc.select("a[href]").forEach { anchor ->
            val rawHref = anchor.attr("href").trim()
            if (!LinkSafetyAnalyzer.isAllowedScheme(rawHref)) {
                anchor.removeAttr("href")
                return@forEach
            }
            val token = "link-${linkIndex++}"
            links[token] = LinkSafetyAnalyzer.analyze(
                token = token,
                visibleText = anchor.text(),
                rawHref = rawHref,
            )
            anchor.attr("href", "https://${SecurityConstants.VIRTUAL_WEBVIEW_HOST}/link/$token")
            anchor.attr("rel", "noopener noreferrer")
        }
        return links
    }

    private data class ImageRewriteOutcome(
        val remoteImages: Map<String, String>,
        val inlineCidReferences: Set<String>,
        val hasBlockedHttpImages: Boolean,
    )

    private fun rewriteAndGateImages(doc: Document): ImageRewriteOutcome {
        val remoteImages = linkedMapOf<String, String>()
        val inlineCidReferences = linkedSetOf<String>()
        var hasBlockedHttpImages = false
        var imgIndex = 0

        doc.select("img").forEach { img ->
            val rawSrc = img.attr("src").trim()
            img.removeAttr("src")
            if (rawSrc.isEmpty()) return@forEach

            val lowerSrc = rawSrc.lowercase(Locale.ROOT)
            when {
                lowerSrc.startsWith("cid:") -> {
                    val cid = rawSrc.substring(4).trim().trim('<', '>')
                    if (cid.isNotEmpty()) {
                        inlineCidReferences += cid
                        val encodedCid = URLEncoder.encode(cid, StandardCharsets.UTF_8.name())
                        img.attr("src", "https://${SecurityConstants.VIRTUAL_WEBVIEW_HOST}/cid/$encodedCid")
                    }
                }
                lowerSrc.startsWith("https://") -> {
                    val validUrl = rawSrc.toHttpUrlOrNull()
                    if (validUrl != null && validUrl.isHttps) {
                        val token = "img-${imgIndex++}"
                        remoteImages[token] = validUrl.toString()
                        img.attr("data-smail-img-token", token)
                    }
                }
                lowerSrc.startsWith("http://") -> {
                    hasBlockedHttpImages = true
                }
                SAFE_DATA_IMAGE_PREFIXES.any { lowerSrc.startsWith(it) } &&
                    rawSrc.length <= MAX_INLINE_DATA_IMAGE_CHARS -> {
                    img.attr("src", rawSrc)
                }
                else -> Unit
            }
        }

        return ImageRewriteOutcome(
            remoteImages = remoteImages,
            inlineCidReferences = inlineCidReferences,
            hasBlockedHttpImages = hasBlockedHttpImages,
        )
    }
}
