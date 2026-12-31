package dev.fraggelabs.smail.core.mail.autoconfig

import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.SmailLogger
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

internal data class RawAutoconfigServer(
    val type: String,
    val hostname: String,
    val port: Int?,
    val socketType: String,
    val usernameTemplate: String?,
)

internal data class RawAutoconfigDocument(
    val displayName: String?,
    val incomingServers: List<RawAutoconfigServer>,
    val outgoingServers: List<RawAutoconfigServer>,
)

/**
 * XXE-hardened Mozilla Autoconfig v1.1 XML parser.
 *
 * Security defenses:
 * - Enforces a strict size cap ([SecurityConstants.MAX_AUTOCONFIG_XML_BYTES] = 128 KiB).
 * - Rejects any `<!DOCTYPE` or `<!ENTITY` declarations up front (blocking XXE & Billion Laughs DoS
 *   even on XML parser implementations that ignore optional JAXP feature flags).
 * - Disables DOCTYPE, external general/parameter entities, external DTD loading, and entity expansion.
 */
internal object MozillaXmlParser {

    private val FORBIDDEN_DECLARATION_REGEX = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

    fun parseOrNull(xml: String): RawAutoconfigDocument? {
        if (xml.isBlank()) return null
        if (xml.toByteArray(Charsets.UTF_8).size > SecurityConstants.MAX_AUTOCONFIG_XML_BYTES) {
            return null
        }
        if (FORBIDDEN_DECLARATION_REGEX.containsMatchIn(xml)) {
            return null
        }

        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                isExpandEntityReferences = false
                // Android's Harmony/Expat DocumentBuilderFactory throws UnsupportedOperationException
                // on setXIncludeAware(false); apply it safely when supported (e.g. JVM Xerces).
                runCatching { isXIncludeAware = false }
                setFeatureSafely("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeatureSafely("http://xml.org/sax/features/external-general-entities", false)
                setFeatureSafely("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureSafely("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        }.onFailure { err ->
            SmailLogger.w(TAG, "Failed to parse autoconfig XML: ${err.javaClass.simpleName}")
        }.getOrNull() ?: return null

        val root = document.documentElement ?: return null
        if (root.tagName != "clientConfig") return null

        val providerNodes = root.getElementsByTagName("emailProvider")
        if (providerNodes.length == 0) return null
        val provider = providerNodes.item(0) as? Element ?: return null

        val displayName = provider.firstChildText("displayName")
            ?: provider.firstChildText("displayShortName")

        val incoming = extractServers(provider, "incomingServer")
        val outgoing = extractServers(provider, "outgoingServer")

        return RawAutoconfigDocument(
            displayName = displayName,
            incomingServers = incoming,
            outgoingServers = outgoing,
        )
    }

    private fun extractServers(provider: Element, tagName: String): List<RawAutoconfigServer> {
        val nodes = provider.getElementsByTagName(tagName)
        val result = mutableListOf<RawAutoconfigServer>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val type = el.getAttribute("type").trim().lowercase()
            val hostname = el.firstChildText("hostname")?.trim().orEmpty()
            val port = el.firstChildText("port")?.trim()?.toIntOrNull()
            val socketType = el.firstChildText("socketType")?.trim().orEmpty()
            val username = el.firstChildText("username")?.trim()
            if (type.isNotEmpty() && hostname.isNotEmpty()) {
                result += RawAutoconfigServer(
                    type = type,
                    hostname = hostname,
                    port = port,
                    socketType = socketType,
                    usernameTemplate = username,
                )
            }
        }
        return result
    }

    private fun Element.firstChildText(tag: String): String? {
        val list = getElementsByTagName(tag)
        if (list.length == 0) return null
        return list.item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun DocumentBuilderFactory.setFeatureSafely(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }

    private const val TAG = "MozillaXmlParser"
}
