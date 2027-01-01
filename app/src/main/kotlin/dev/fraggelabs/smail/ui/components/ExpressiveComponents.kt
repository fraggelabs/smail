package dev.fraggelabs.smail.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fraggelabs.smail.domain.model.AutoconfigDiscoverySource
import dev.fraggelabs.smail.domain.model.MailTlsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val AvatarLightContainers = listOf(
    Color(0xFFD6E4F5),
    Color(0xFFD5EBE1),
    Color(0xFFEDE0D4),
    Color(0xFFE3DCF2),
    Color(0xFFF3DDD6),
    Color(0xFFD8E9EC),
)

private val AvatarDarkContainers = listOf(
    Color(0xFF223B55),
    Color(0xFF1F4236),
    Color(0xFF473729),
    Color(0xFF392E52),
    Color(0xFF4F3128),
    Color(0xFF1F3E44),
)

@Composable
fun SenderMonogramAvatar(
    displayLabel: String,
    seedKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    isDarkTheme: Boolean = false,
) {
    val palette = if (isDarkTheme) AvatarDarkContainers else AvatarLightContainers
    val idx = abs(seedKey.lowercase(Locale.ROOT).hashCode()) % palette.size
    val bgColor = palette[idx]
    val fgColor = MaterialTheme.colorScheme.onSurface
    val initial = displayLabel
        .trim()
        .firstOrNull { it.isLetterOrDigit() }
        ?.uppercaseChar()
        ?.toString()
        ?: "?"

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = fgColor,
        )
    }
}

@Composable
fun DiscoverySourceBadge(
    source: AutoconfigDiscoverySource,
    modifier: Modifier = Modifier,
) {
    val label = when (source) {
        AutoconfigDiscoverySource.DOMAIN_AUTOCONFIG -> "Domain Autoconfig (HTTPS)"
        AutoconfigDiscoverySource.DOMAIN_WELL_KNOWN -> "Well-Known Autoconfig (HTTPS)"
        AutoconfigDiscoverySource.DNS_SRV -> "RFC 6186 DNS SRV"
        AutoconfigDiscoverySource.MX_PROVIDER_AUTOCONFIG -> "Provider MX Autoconfig (HTTPS)"
        AutoconfigDiscoverySource.MOZILLA_ISPDB -> "Mozilla ISPDB (HTTPS)"
    }
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.VerifiedUser,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
fun TlsSecurityBadge(
    protocolPrefix: String,
    tlsMode: MailTlsMode,
    port: Int,
    modifier: Modifier = Modifier,
) {
    val modeLabel = when (tlsMode) {
        MailTlsMode.IMPLICIT_TLS -> "${protocolPrefix}S · $port"
        MailTlsMode.STARTTLS -> "$protocolPrefix STARTTLS · $port"
    }
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "TLS encrypted",
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = modeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

object RelativeTimeFormatter {

    private val TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val MONTH_DAY_FORMATTER = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
    private val FULL_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.getDefault())

    fun format(
        epochMs: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (epochMs <= 0L) return ""
        val messageZdt = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val msgDate: LocalDate = messageZdt.toLocalDate()

        return when {
            msgDate == today -> TIME_FORMATTER.format(messageZdt)
            msgDate == today.minusDays(1) -> "Yesterday"
            msgDate.year == today.year -> MONTH_DAY_FORMATTER.format(messageZdt)
            else -> FULL_DATE_FORMATTER.format(messageZdt)
        }
    }
}
