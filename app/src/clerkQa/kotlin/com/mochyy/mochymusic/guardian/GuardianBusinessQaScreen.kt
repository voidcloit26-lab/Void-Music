package com.mochyy.mochymusic.guardian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.ClerkResult
import com.clerk.api.session.SessionVerification
import com.clerk.api.session.startVerification
import com.clerk.api.session.sendEmailCode
import com.clerk.api.session.verifyWithEmailCode
import com.clerk.api.session.verifyWithPassword
import com.clerk.api.session.verifyWithTOTP
import com.clerk.api.session.sendMfaPhoneCode
import com.clerk.api.session.verifyWithMfaPhoneCode

/** Privileged QA view; backend must independently check fresh MFA every request. */
@Composable
internal fun GuardianBusinessQaScreen(client: GuardianBusinessQaClient, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var copyFeedback by remember(client) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var supportCode by remember { mutableStateOf("OK") }
    var supportCopied by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf("Overview") }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var kind by remember { mutableStateOf("lifetime") }
    var count by remember { mutableStateOf("1") }
    var collective by remember { mutableStateOf(false) }
    var claimLimit by remember { mutableStateOf("10") }
    var days by remember { mutableStateOf("30") }
    var ttl by remember { mutableStateOf("7") }
    var codes by remember { mutableStateOf<List<String>>(emptyList()) }
    var list by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var codeFilter by remember { mutableStateOf("Available") }
    var selectedCodes by remember(client) { mutableStateOf<Set<String>>(emptySet()) }
    var bulkFeedback by remember(client) { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var member by remember { mutableStateOf<JSONObject?>(null) }
    var claimHistory by remember { mutableStateOf<JSONObject?>(null) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var reverify by remember(client) { mutableStateOf(false) }
    var ownerOtp by remember(client) { mutableStateOf("") }
    DisposableEffect(client) {
        onDispose { client.clearOwnerVerification() }
    }
    var verifiedButDenied by remember(client) { mutableStateOf(false) }
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        supportCode = "OK"
        supportCopied = false
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: GuardianAccountClient.RequestFailed) {
                supportCode = "HTTP " + e.status
                error = when (e.status) {
                    401, 403 -> if (client.independentMfa)
                        "Owner verification required. Enter your VOID authenticator code, then repeat the intended action. No failed change is automatically retried."
                    else if (client.reverificationRequired)
                        "Your owner verification expired. Verify your identity again, then repeat the intended action. No failed change is automatically retried."
                    else when (client.denialHint) {
                        OwnerMfaHint.MISSING_SECOND_FACTOR ->
                            "The rejected token has no verified second factor. Check that your Clerk account has an authenticator or SMS factor enrolled and complete both factors. Guardian cannot grant owner access with a single factor."
                        OwnerMfaHint.RECENT_FACTORS ->
                            "The token reports recent first and second factors, but Guardian rejected owner authorization. Refresh or copy the support status; repeating verification may not help."
                        else -> if (verifiedButDenied)
                            "Clerk completed verification, but Guardian did not authorize the owner account. Refresh the dashboard or copy the support status. Repeated verification is not required."
                        else "Owner verification required. Use Verify owner identity below. A verified owner account and fresh MFA are required."
                    }
                    404 -> "The owner service is not enabled or its route is unavailable. Contact VOID support."
                    429 -> "Too many requests. Wait a minute, then refresh."
                    502, 503, 504 -> "The owner service is starting or temporarily unavailable. Refresh shortly."
                    else -> "The owner service could not complete this request. Refresh to check its status."
                }
                if (e.status in listOf(401,403)) { summary = null; codes = emptyList(); list = null; member = null; claimHistory = null; confirmation = null; copyFeedback = ""; selectedCodes = emptySet(); bulkFeedback = "" }
            } catch (_: java.io.IOException) {
                supportCode = "NETWORK"
                error = "The server is waking up or the connection was interrupted. Refresh to check again. Do not repeat a code creation until its history is checked."
            } catch (_: Exception) {
                supportCode = "REQUEST_FAILED"
                error = "Unable to complete the request. Refresh to check its status."
            }
            finally { busy = false }
        }
    }
    BackHandler(enabled = codes.isNotEmpty()) { /* Acknowledge the one-time codes first. */ }
    LaunchedEffect(client) { run { summary = client.request("summary") } }
    GuardianAccountLayout {
        GuardianBrandHeader("Owner dashboard", "Manage your VOID Music membership")
        TextButton(onClick = back, enabled = !busy && codes.isEmpty()) { Text("Back") }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (summary == null) "Connecting to Guardian Business. An idle server may take about a minute to start." else "Completing request…", style = MaterialTheme.typography.bodySmall)
        }
        if (error.isNotEmpty()) {
            GuardianAccountNotice(error)
            OutlinedButton(onClick = {
                supportCopied = runCatching {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("VOID support status", "VOID Music | Owner dashboard | " + supportCode +
                        " | " + (if (client.reverificationRequired) "OWNER_REVERIFICATION_REQUIRED" else client.denialHint.name)))
                }.isSuccess
            }, modifier = Modifier.fillMaxWidth()) { Text(if (supportCopied) "Support status copied" else "Copy support status") }
        }
        OutlinedButton(onClick = { run { summary = client.request("summary"); verifiedButDenied = false } },enabled=!busy) { Text("Refresh") }
        if (supportCode == "HTTP 401" || supportCode == "HTTP 403") {
            Button(onClick = { verifiedButDenied = false; reverify = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Verify owner identity")
            }
        }
        if (reverify && client.independentMfa) {
            AlertDialog(
                onDismissRequest = { if (!busy) { ownerOtp = ""; reverify = false } },
                title = { Text("Verify owner identity") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Enter the six-digit code from your VOID Music authenticator.")
                        OutlinedTextField(
                            value = ownerOtp,
                            onValueChange = { ownerOtp = it.filter { c -> c in '0'..'9' }.take(6) },
                            label = { Text("Authenticator code") },
                            singleLine = true,
                            enabled = !busy,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                        )
                        if (error.isNotEmpty()) GuardianAccountNotice(error)
                    }
                },
                confirmButton = {
                    Button(enabled = !busy && ownerOtp.length == 6, onClick = {
                        val entered = ownerOtp
                        ownerOtp = ""
                        run {
                            client.unlockOwner(entered)
                            reverify = false
                            summary = client.request("summary")
                        }
                    }) { Text("Verify") }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { ownerOtp = ""; reverify = false }) { Text("Cancel") }
                }
            )
        } else if (reverify) GuardianOwnerReverification(
            onCancel = { reverify = false },
            onVerified = {
                reverify = false
                verifiedButDenied = true
                run {
                    // A read-only retry permits token propagation, but never repeats
                    // membership mutations or relaxes the server's MFA checks.
                    summary = try {
                        client.request("summary")
                    } catch (e: GuardianAccountClient.RequestFailed) {
                        if (e.status !in listOf(401, 403)) throw e
                        kotlinx.coroutines.delay(750)
                        client.request("summary")
                    }
                    verifiedButDenied = false
                }
            }
        )
        summary?.let { info ->
            if (client.independentMfa) {
                OutlinedButton(enabled = !busy && codes.isEmpty(), onClick = {
                    run {
                        try { client.lockOwner() } finally {
                            summary = null; codes = emptyList(); list = null; member = null
                            claimHistory = null; confirmation = null; selectedCodes = emptySet()
                            copyFeedback = ""; bulkFeedback = ""; reverify = true
                        }
                    }
                }) { Text("Lock owner dashboard") }
            }
            for (pair in listOf(listOf("Overview", "Codes"), listOf("Members", "Settings"))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tab in pair) {
                        if (section == tab) Button(onClick = { section = tab }, modifier = Modifier.weight(1f), enabled = !busy) { Text(tab) }
                        else OutlinedButton(onClick = { section = tab }, modifier = Modifier.weight(1f), enabled = !busy) { Text(tab) }
                    }
                }
            }
            if (section == "Overview") {
            Text("Accounts: ${info.optInt("accounts")}")
            Text("Active memberships: ${info.optJSONObject("membership_status")?.optInt("active") ?: 0}")
            Text("Use Codes to create access keys and Members to manage access.", style = MaterialTheme.typography.bodyMedium)
            }
            if (section == "Codes") {
            Text("Create activation codes",style=MaterialTheme.typography.titleLarge)
            for (option in listOf("lifetime","annual","renewal","trial","complimentary")) {
                Row {
                    RadioButton(selected=kind==option,onClick={kind=option},enabled=!busy)
                    Text(when (option) { "lifetime" -> "Lifetime access"; "annual" -> "1 year"; "renewal" -> "Renew membership"; "trial" -> "Trial"; else -> "Complimentary access" },Modifier.padding(top=12.dp))
                }
            }
            Row {
                Checkbox(checked=collective, onCheckedChange={collective=it}, enabled=!busy)
                Text("One shared code for multiple accounts")
            }
            if (collective) OutlinedTextField(claimLimit,{claimLimit=it.filter(Char::isDigit).take(3)},label={Text("Maximum accounts (2–100)")},singleLine=true)
            else OutlinedTextField(count,{count=it.filter(Char::isDigit).take(3)},label={Text("Number of single-use codes (1–100)")},singleLine=true)
            if (kind in listOf("trial","complimentary")) OutlinedTextField(days,{days=it.filter(Char::isDigit).take(3)},label={Text("Membership duration in days")},singleLine=true)
            OutlinedTextField(ttl,{ttl=it.filter(Char::isDigit).take(2)},label={Text("Redemption deadline days (0 = no expiry)")},singleLine=true)
            Button(onClick={
                val data=JSONObject().put("kind",kind).put("count",if(collective) 1 else count.toInt()).put("ttl",if(ttl.toInt()==0) JSONObject.NULL else ttl.toInt()*86400)
                if(collective) data.put("claim_limit",claimLimit.toInt())
                if(kind in listOf("trial","complimentary")) data.put("days",days.toInt())
                run {
                    codes=emptyList()
                    val response=client.request("codes/create",data).getJSONArray("codes")
                    codes=List(response.length()){response.getString(it)}
                }
            },enabled=!busy && codes.isEmpty() && (if(collective) (claimLimit.toIntOrNull() ?: -1) in 2..100 else (count.toIntOrNull() ?: -1) in 1..100) && (ttl.toIntOrNull() ?: -1) in 0..30 &&
                (kind !in listOf("trial","complimentary") || (days.toIntOrNull() ?: -1) in 1..365)) { Text("Generate codes") }
            OutlinedButton(onClick={run { selectedCodes=emptySet(); bulkFeedback=""; list=client.request("codes/list").getJSONArray("codes") }},enabled=!busy) {Text("View activation history")}
            if (bulkFeedback.isNotEmpty()) Text(bulkFeedback)
            list?.let { rows ->
                for (pair in listOf(listOf("Available", "All"), listOf("Fully claimed", "Expired", "Cancelled"))) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (filter in pair) FilterChip(selected = codeFilter == filter,
                            onClick = { codeFilter = filter; selectedCodes = emptySet() }, label = { Text(filter) }, enabled = !busy)
                    }
                }
                if (selectedCodes.isNotEmpty()) {
                    Text("${selectedCodes.size} selected (max 40)")
                    OutlinedButton(onClick={confirmation="bulk"},enabled=!busy) {Text("Cancel selected codes")}
                    TextButton(onClick={selectedCodes=emptySet()},enabled=!busy) {Text("Clear selection")}
                }
                var matching = 0
                for(i in 0 until rows.length()) {
                    val item=rows.getJSONObject(i)
                    val limit=item.optInt("claim_limit",1)
                    val used=item.optInt("used_count",if(item.isNull("redeemed_at")) 0 else 1)
                    val expired=!item.isNull("expires_at") && item.optLong("expires_at") <= System.currentTimeMillis()/1000L
                    val state = when {
                        !item.isNull("cancelled_at") -> "Cancelled"
                        used >= limit -> "Fully claimed"
                        expired -> "Expired"
                        else -> "Available"
                    }
                    if (codeFilter != "All" && state != codeFilter) continue
                    matching++
                    Text(item.optString("kind")+" · "+state+" · "+used+"/"+limit+" claimed")
                    Text("Reference: "+item.optString("id").take(16), style=MaterialTheme.typography.bodySmall)
                    if(used<limit && !expired && item.isNull("cancelled_at")) {
                        val id = item.getString("id")
                        Row {
                            Checkbox(checked=id in selectedCodes, onCheckedChange={checked ->
                                selectedCodes = if (checked && selectedCodes.size < 40) selectedCodes + id else if (!checked) selectedCodes - id else selectedCodes
                            }, enabled=!busy && (id in selectedCodes || selectedCodes.size < 40))
                            TextButton(onClick={confirmation="code:"+id},enabled=!busy){Text("Cancel remaining claims")}
                        }
                    }
                }
                if (matching == 0) Text("No matching codes in the loaded history.")
            }
            }
            if (section == "Members") {
            Text("Member management",style=MaterialTheme.typography.titleLarge)
            OutlinedTextField(account,{account=it.trim().take(32)},label={Text("VOID account ID")},singleLine=true)
            Button(onClick={run {member=null;claimHistory=null;member=client.request("member",JSONObject().put("account",account))}},enabled=!busy && Regex("[a-f0-9]{32}").matches(account)){Text("Find member")}
            member?.let { m ->
                Text(m.optString("account")+" · "+m.optString("status"))
                OutlinedButton(onClick={run { claimHistory=client.request("codes/history",JSONObject().put("account",m.getString("account"))) }},enabled=!busy) { Text("View premium claim history") }
                claimHistory?.takeIf { it.optString("account") == m.optString("account") }?.let { history ->
                    Text("Total claims: "+history.optInt("total_claims")+" · Renewals: "+history.optInt("renewals"))
                    val events=history.getJSONArray("events")
                    for (i in 0 until events.length()) {
                        val event=events.getJSONObject(i)
                        Text("#"+event.optInt("claim_number")+" · "+event.optString("kind")+" · "+
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.optLong("claimed_at")*1000L)))
                        Text("Reference: "+event.optString("reference"),style=MaterialTheme.typography.bodySmall)
                    }
                }
                for(state in listOf("suspended","enabled","revoked")) {
                    OutlinedButton(onClick={confirmation="state:"+m.getString("account")+":"+state},enabled=!busy){Text(when(state){"suspended"->"Suspend";"enabled"->"Reinstate";else->"Revoke"})}
                }
            }
            }
            if (section == "Settings") {
            Text("Membership administration", style = MaterialTheme.typography.titleLarge)
            Text("Issue access codes in Codes. Keep accurate membership and any applicable transaction records securely outside this interface.")
            }
        }
    }
    if(codes.isNotEmpty()) AlertDialog(onDismissRequest={},title={Text("Save activation codes")},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        text={Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Shown once. Share each code privately with its intended member. Clipboard copies are sensitive; avoid shared clipboard or keyboards.")
            codes.forEachIndexed { index, value ->
                Text("Code ${index+1}")
                Text(value)
                OutlinedButton(onClick = {
                    copyFeedback = if (GuardianSecretClipboard.copy(context, value)) "Code ${index+1} copied." else "Copy unavailable."
                }) { Text("Copy code ${index+1}") }
            }
            if (copyFeedback.isNotEmpty()) Text(copyFeedback)
        }},
        confirmButton={TextButton(onClick={codes=emptyList();copyFeedback=""}){Text("I saved the codes")}})
    confirmation?.let { action ->
        AlertDialog(onDismissRequest={confirmation=null},title={Text("Confirm owner action")},
            text={Text(if(action=="bulk") "Cancel remaining claims for ${selectedCodes.size} selected codes? Existing memberships will not be revoked." else "This changes membership or activation state. Continue?")},
            confirmButton={TextButton(onClick={
                confirmation=null
                run {
                    val parts=action.split(':')
                    when(parts[0]){
                        "code"->{client.request("codes/cancel",JSONObject().put("code_id",parts[1]));selectedCodes=emptySet();list=client.request("codes/list").getJSONArray("codes")}
                        "bulk"->{
                            val ids = selectedCodes.toList()
                            if(ids.isNotEmpty()) {
                                val result=client.request("codes/cancel_many",JSONObject().put("code_ids",org.json.JSONArray(ids)))
                                selectedCodes=emptySet()
                                bulkFeedback="${result.optInt("changed")} cancelled; ${result.optInt("unchanged")} already unavailable."
                                list=client.request("codes/list").getJSONArray("codes")
                            }
                        }
                        "state"->{client.request("state",JSONObject().put("account",parts[1]).put("state",parts[2]));member=client.request("member",JSONObject().put("account",parts[1]))}
                    }
                }
            }){Text("Confirm")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
    }
}


/** Clerk performs both factors in the existing session. No local result grants owner access. */
@Composable
private fun GuardianOwnerReverification(onCancel: () -> Unit, onVerified: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sessionId = remember { Clerk.session?.id }
    val subject = remember { Clerk.userFlow.value?.id }
    var verification by remember { mutableStateOf<SessionVerification?>(null) }
    var mode by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun current() = checkNotNull(Clerk.session).also {
        check(sessionId != null && it.id == sessionId && subject != null && Clerk.userFlow.value?.id == subject)
    }
    fun action(block: suspend () -> SessionVerification) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                current()
                val result = block()
                current()
                verification = result
                if (result.status == SessionVerification.Status.COMPLETE) {
                    input = ""
                    onVerified()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Verification could not be completed. Check your factor or retry." }
            finally { busy = false }
        }
    }
    LaunchedEffect(sessionId) {
        action {
            when (val result = current().startVerification(SessionVerification.Level.MULTI_FACTOR)) {
                is ClerkResult.Success -> result.value
                is ClerkResult.Failure -> kotlin.error("Verification unavailable")
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text("Verify owner identity") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Complete your Clerk verification without signing out. The server will check your owner account again.")
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                val status = verification?.status
                if (status == SessionVerification.Status.NEEDS_FIRST_FACTOR) {
                    val factors = verification?.supportedFirstFactors.orEmpty()
                    if (mode.isEmpty()) {
                        factors.firstOrNull { it.strategy == "email_code" && it.emailAddressId != null }?.let { factor ->
                            OutlinedButton(onClick = {
                                action {
                                    when (val result = current().sendEmailCode(checkNotNull(factor.emailAddressId))) {
                                        is ClerkResult.Success -> { mode = "email"; result.value }
                                        is ClerkResult.Failure -> kotlin.error("Code unavailable")
                                    }
                                }
                            }, enabled = !busy) { Text("Send email verification code") }
                        }
                        if (factors.any { it.strategy == "password" }) {
                            OutlinedButton(onClick = { mode = "password" }, enabled = !busy) { Text("Use password") }
                        }
                        if (factors.none { it.strategy == "password" || (it.strategy == "email_code" && it.emailAddressId != null) }) Text("No supported first factor is available. Check your Clerk account security settings.")
                    } else if (mode in listOf("email", "password")) {
                        TextButton(onClick = { mode = ""; input = "" }, enabled = !busy) { Text("Choose another factor") }
                        OutlinedTextField(input, { input = it.take(256) }, label = { Text(if (mode == "password") "Password" else "Email code") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), enabled = !busy)
                        Button(onClick = {
                            val entered = input
                            input = ""
                            action {
                                val result = if (mode == "password") current().verifyWithPassword(entered) else current().verifyWithEmailCode(entered.trim())
                                when (result) {
                                    is ClerkResult.Success -> { if (result.value.status != SessionVerification.Status.NEEDS_FIRST_FACTOR) mode = ""; result.value }
                                    is ClerkResult.Failure -> kotlin.error("Invalid verification")
                                }
                            }
                        }, enabled = !busy && input.isNotBlank()) { Text("Verify") }
                    }
                } else if (status == SessionVerification.Status.NEEDS_SECOND_FACTOR) {
                    val factors = verification?.supportedSecondFactors.orEmpty()
                    if (mode.isEmpty()) {
                        if (factors.any { it.strategy == "totp" }) {
                            OutlinedButton(onClick = { mode = "totp" }, enabled = !busy) { Text("Use authenticator app") }
                        }
                        factors.firstOrNull { it.strategy == "phone_code" && it.phoneNumberId != null }?.let { factor ->
                            OutlinedButton(onClick = {
                                action {
                                    when (val result = current().sendMfaPhoneCode(checkNotNull(factor.phoneNumberId))) {
                                        is ClerkResult.Success -> { mode = "phone"; result.value }
                                        is ClerkResult.Failure -> kotlin.error("Code unavailable")
                                    }
                                }
                            }, enabled = !busy) { Text("Send SMS verification code") }
                        }
                        if (factors.none { it.strategy == "totp" || (it.strategy == "phone_code" && it.phoneNumberId != null) }) Text("No supported second factor is available. Enroll an authenticator or SMS factor in your Clerk account first.")
                    } else if (mode in listOf("totp", "phone")) {
                        TextButton(onClick = { mode = ""; input = "" }, enabled = !busy) { Text("Choose another factor") }
                        OutlinedTextField(input, { input = it.filter(Char::isDigit).take(10) }, label = { Text("Verification code") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), enabled = !busy)
                        Button(onClick = {
                            val entered = input
                            input = ""
                            action {
                                val result = if (mode == "totp") current().verifyWithTOTP(entered) else current().verifyWithMfaPhoneCode(entered)
                                when (result) {
                                    is ClerkResult.Success -> result.value
                                    is ClerkResult.Failure -> kotlin.error("Invalid verification")
                                }
                            }
                        }, enabled = !busy && input.length >= 6) { Text("Verify second factor") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Close") } }
    )
}
