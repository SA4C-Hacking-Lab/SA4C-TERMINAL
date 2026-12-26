package com.example.blackhat.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.blackhat.model.EntrySeverity
import com.example.blackhat.model.OsintCategory
import com.example.blackhat.model.OsintToolId
import com.example.blackhat.ui.theme.CrimsonAlert
import com.example.blackhat.ui.theme.JetBrainsMonoFontFamily
import com.example.blackhat.ui.theme.MatrixEmerald
import com.example.blackhat.ui.theme.TacticalAmber

fun toolIconFor(id: OsintToolId): ImageVector = when (id) {
    OsintToolId.DNS_LOOKUP -> Icons.Rounded.Dns
    OsintToolId.WHOIS_RDAP -> Icons.Rounded.ManageSearch
    OsintToolId.SUBDOMAIN_CT -> Icons.Rounded.Hub
    OsintToolId.DNSSEC_POSTURE -> Icons.Rounded.VerifiedUser
    OsintToolId.EMAIL_SEC -> Icons.Rounded.Security
    OsintToolId.IP_GEO_ASN -> Icons.Rounded.Public
    OsintToolId.BGP_PREFIX -> Icons.Rounded.Lan
    OsintToolId.PORT_PROBE -> Icons.Rounded.Router
    OsintToolId.HOST_PING -> Icons.Rounded.NetworkPing
    OsintToolId.MY_IP -> Icons.Rounded.Radar
    OsintToolId.HTTP_HEADERS -> Icons.Rounded.Http
    OsintToolId.SSL_INSPECTOR -> Icons.Rounded.Lock
    OsintToolId.TECH_STACK -> Icons.Rounded.Layers
    OsintToolId.WEB_METADATA -> Icons.Rounded.Code
    OsintToolId.WAYBACK_ARCHIVE -> Icons.Rounded.History
    OsintToolId.USERNAME_CHECK -> Icons.Rounded.PersonSearch
    OsintToolId.EMAIL_OSINT -> Icons.Rounded.AlternateEmail
    OsintToolId.MAC_OUI -> Icons.Rounded.Memory
    OsintToolId.HASH_TOOLKIT -> Icons.Rounded.Fingerprint
}

fun categoryIconFor(category: OsintCategory): ImageVector = when (category) {
    OsintCategory.DOMAIN_DNS -> Icons.Rounded.Dns
    OsintCategory.IP_NETWORK -> Icons.Rounded.Router
    OsintCategory.WEB_SSL -> Icons.Rounded.Language
    OsintCategory.IDENTITY_OSINT -> Icons.Rounded.Email
    OsintCategory.CRYPTO_UTILS -> Icons.Rounded.Fingerprint
}

@Composable
fun severityColor(severity: EntrySeverity): Color = when (severity) {
    EntrySeverity.GOOD -> MatrixEmerald
    EntrySeverity.WARN -> TacticalAmber
    EntrySeverity.ALERT -> CrimsonAlert
    EntrySeverity.INFO -> MaterialTheme.colorScheme.primary
}

@Composable
fun SeverityBadgeChip(
    label: String,
    severity: EntrySeverity,
    modifier: Modifier = Modifier,
) {
    val accent = severityColor(severity)
    Surface(
        modifier = modifier,
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
            )
        }
    }
}

fun copyToClipboard(context: Context, label: String, text: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

fun shareTextReport(context: Context, title: String, content: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Unable to open $url", Toast.LENGTH_SHORT).show()
    }
}
