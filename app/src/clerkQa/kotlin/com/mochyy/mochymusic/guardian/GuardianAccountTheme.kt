package com.mochyy.mochymusic.guardian

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.R

/** Same monochrome palette and typography supplied by MochyTheme to the player. */
@Composable
internal fun GuardianBrandHeader(title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(22.dp)
        Box(Modifier.size(64.dp)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surface)), shape)
            .border(1.dp, colors.onSurface.copy(alpha = 0.12f), shape),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_mochy_mark), contentDescription = null,
                modifier = Modifier.size(36.dp), tint = colors.onSurface)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = 0.62f))
        }
    }
}

@Composable
internal fun GuardianAccountLayout(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
internal fun GuardianAccountNotice(message: String) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Text(message, modifier = Modifier.fillMaxWidth().background(colors.surfaceVariant, shape)
        .border(1.dp, colors.error.copy(alpha = 0.4f), shape).padding(16.dp),
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
}


/** Themed, neutral access summary. Display-only: Guardian still decides access. */
@Composable
internal fun GuardianMembershipCard(kind: String, status: String, expiry: Long?, serverTime: Long?) {
    val colors = MaterialTheme.colorScheme
    val title = when (kind) {
        "lifetime" -> if (expiry == null) "Lifetime Access" else "Membership"
        "annual" -> "1-Year Access"
        "trial" -> "Trial Access"
        "complimentary" -> "Complimentary Access"
        else -> "Membership"
    }
    val level = serverTime?.let { MembershipReminder.level(expiry, it, status == "active") }
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = colors.surfaceVariant) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (status == "active" && kind == "lifetime" && expiry == null) {
                Text("No scheduled expiration", style = MaterialTheme.typography.bodyMedium)
            }
            if (expiry != null) {
                Text("Expires: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(expiry * 1000L)),
                    style = MaterialTheme.typography.bodyMedium)
                if (status == "active" && serverTime != null) {
                    Text("${MembershipReminder.remainingDays(expiry, serverTime)} days remaining",
                        style = MaterialTheme.typography.headlineSmall)
                    Text("As of last membership verification", style = MaterialTheme.typography.labelSmall)
                }
            }
            val reminder = when (level) {
                MembershipReminder.Level.MONTH -> "Your access expires within 30 days."
                MembershipReminder.Level.WEEK -> "Your access expires within 7 days."
                MembershipReminder.Level.THREE_DAYS -> "Your access expires within 3 days."
                MembershipReminder.Level.LAST_DAY -> "Your access expires within 24 hours."
                MembershipReminder.Level.EXPIRED -> if (status == "expired") "Your membership has expired." else null
                else -> null
            }
            if (reminder != null && status in setOf("active", "expired")) {
                Text("$reminder Contact Support to renew.", color = colors.tertiary,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun GuardianSupportButton(enabled: Boolean = true) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val failed = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    OutlinedButton(onClick = {
        failed.value = !runCatching { uri.openUri("https://discord.gg/marscm") }.isSuccess
    }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text("Contact Support")
    }
    if (failed.value) Text("Open discord.gg/marscm in your browser.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}
