package dev.fraggelabs.smail.core.security.html

import java.util.Locale

/**
 * Strict inline CSS allowlist filter.
 *
 * Strips all CSS functions/constructs capable of network exfiltration or UI redressing
 * (`url()`, `image-set()`, `expression()`, `@import`, `javascript:`, `position: fixed/absolute`).
 */
object CssAllowlistFilter {

    private val ALLOWED_PROPERTIES = setOf(
        "color",
        "background-color",
        "font-family",
        "font-size",
        "font-style",
        "font-weight",
        "line-height",
        "letter-spacing",
        "text-align",
        "text-decoration",
        "vertical-align",
        "margin",
        "margin-top",
        "margin-right",
        "margin-bottom",
        "margin-left",
        "padding",
        "padding-top",
        "padding-right",
        "padding-bottom",
        "padding-left",
        "border",
        "border-top",
        "border-right",
        "border-bottom",
        "border-left",
        "border-color",
        "border-width",
        "border-style",
        "border-radius",
        "border-collapse",
        "width",
        "max-width",
        "height",
        "max-height",
        "list-style-type",
    )

    private val COMPLEX_STYLING_PROPERTIES = setOf(
        "color",
        "background-color",
    )

    private val FORBIDDEN_VALUE_PATTERNS = listOf(
        "url(",
        "image-set(",
        "expression(",
        "javascript:",
        "vbscript:",
        "data:",
        "@import",
        "behavior:",
        "-moz-binding",
        "/*",
        "*/",
        "\\",
    )

    data class FilteredCss(
        val style: String,
        val hasComplexColorStyling: Boolean,
    )

    fun filterInlineStyle(rawStyle: String): FilteredCss {
        if (rawStyle.isBlank()) return FilteredCss("", hasComplexColorStyling = false)

        val safeDeclarations = mutableListOf<String>()
        var hasComplexColors = false

        rawStyle.split(';').forEach { declaration ->
            val colonIdx = declaration.indexOf(':')
            if (colonIdx <= 0) return@forEach

            val prop = declaration.substring(0, colonIdx).trim().lowercase(Locale.ROOT)
            val value = declaration.substring(colonIdx + 1).trim()
            if (prop !in ALLOWED_PROPERTIES || value.isEmpty()) return@forEach

            val normalizedValue = value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            if (FORBIDDEN_VALUE_PATTERNS.any { normalizedValue.contains(it) }) return@forEach
            if (value.any { it.code < 0x20 || it.code == 0x7F }) return@forEach

            if (prop in COMPLEX_STYLING_PROPERTIES) {
                hasComplexColors = true
            }
            safeDeclarations += "$prop: $value"
        }

        return FilteredCss(
            style = safeDeclarations.joinToString("; "),
            hasComplexColorStyling = hasComplexColors,
        )
    }
}
