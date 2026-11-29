package com.mochyy.mochymusic.guardian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Two membership actions. Purchases are support referrals, not payments. */
@Composable
internal fun GuardianExpiredMembership(busy: Boolean, error: String, onSignOut: (() -> Unit)? = null, onManageData: (() -> Unit)? = null, redeem: (String) -> Unit) {
    var page by remember { mutableStateOf("expired") }
    var code by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf("") }
    var switchAccount by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    fun open(url: String) {
        linkError = ""
        runCatching { uri.openUri(url) }.onFailure {
            linkError = "Could not open Discord. Please open the link in your browser."
        }
    }
    BackHandler(enabled = onSignOut != null || page != "expired") {
        if (!busy) {
            if (page != "expired") {
                code = ""; linkError = ""; page = "expired"
            } else if (onSignOut != null) switchAccount = true
        }
    }
    GuardianAccountLayout {
        GuardianBrandHeader("VOID Music", "Membership")
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotEmpty()) GuardianAccountNotice(error)
        when (page) {
            "expired" -> {
                Text("Your premium has expired", style = MaterialTheme.typography.headlineMedium)
                Text("Your account, favorites and playlists are preserved. Renew to restore access.")
                Button(onClick = { page = "key" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Reactivate premium")
                }
                OutlinedButton(onClick = { page = "buy" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Contact owner")
                }
                if (onManageData != null) {
                    TextButton(onClick = onManageData, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Manage saved cloud data")
                    }
                }
            }
            "key" -> {
                Text("Renew your membership", style = MaterialTheme.typography.headlineMedium)
                Text("Enter the renewal key issued for your membership.")
                OutlinedTextField(code, { code = it.trim().take(43) }, singleLine = true,
                    label = { Text("Renewal code") }, visualTransformation = PasswordVisualTransformation(),
                    enabled = !busy, modifier = Modifier.fillMaxWidth())
                Button(onClick = { val entered = code; code = ""; redeem(entered) },
                    enabled = !busy && Regex("[A-Za-z0-9_-]{43}").matches(code),
                    modifier = Modifier.fillMaxWidth()) { Text("Claim renewal code") }
                TextButton(onClick = { code = ""; page = "expired" }, enabled = !busy) { Text("Back") }
            }
            "buy" -> {
                Text("Contact owner", style = MaterialTheme.typography.headlineMedium)
                Text("Contact VOID for renewal assistance. Planned annual membership: USD 3.99, cryptocurrency only. Paid memberships are not available yet; no payment is collected in this app.")
                Button(onClick = { open("https://discord.com/users/1472442073108971575") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Contact on Discord")
                }
                OutlinedButton(onClick = { open("https://discord.gg/marscm") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Join MARS Community")
                }
                Text("How to renew through MARS", style = MaterialTheme.typography.titleMedium)
                Text("1. Join the Discord server.\n2. Open a support ticket in the ticket section.\n3. Tell the owner you want to renew VOID Music.\n4. Follow the owner's instructions, then redeem your renewal key in the app.")
                Text("Never share your password, OTP or recovery code.", style = MaterialTheme.typography.bodySmall)
                if (linkError.isNotEmpty()) Text(linkError, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { linkError = ""; page = "expired" }) { Text("Back") }
            }
        }
        if (onSignOut != null && page == "expired") {
            TextButton(onClick = { switchAccount = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Sign out / switch account") }
        }
    }
    if (switchAccount && onSignOut != null) {
        AlertDialog(
            onDismissRequest = { switchAccount = false },
            title = { Text("Switch account?") },
            text = { Text("Sign out without changing your membership or deleting your library.") },
            confirmButton = {
                TextButton(onClick = { switchAccount = false; code = ""; onSignOut() }, enabled = !busy) {
                    Text("Sign out")
                }
            },
            dismissButton = { TextButton(onClick = { switchAccount = false }) { Text("Cancel") } }
        )
    }
}
