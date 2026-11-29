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
    var account by remember { mutableStateOf("") }
    var member by remember { mutableStateOf<JSONObject?>(null) }
    var claimHistory by remember { mutableStateOf<JSONObject?>(null) }
    var price by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<String?>(null) }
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
                    401, 403 -> "Owner verification required. Sign in again and complete two-factor authentication."
                    404 -> "The owner service is not enabled or its route is unavailable. Contact VOID support."
                    429 -> "Too many requests. Wait a minute, then refresh."
                    502, 503, 504 -> "The owner service is starting or temporarily unavailable. Refresh shortly."
                    else -> "The owner service could not complete this request. Refresh to check its status."
                }
                if (e.status in listOf(401,403)) { summary = null; codes = emptyList(); list = null; member = null; claimHistory = null; confirmation = null; copyFeedback = "" }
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
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("VOID support status", "VOID Music | Owner dashboard | " + supportCode))
                }.isSuccess
            }, modifier = Modifier.fillMaxWidth()) { Text(if (supportCopied) "Support status copied" else "Copy support status") }
        }
        OutlinedButton(onClick = { run { summary = client.request("summary") } },enabled=!busy) { Text("Refresh") }
        summary?.let { info ->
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
            Text("Annual reference price: USD " + "%.2f".format(java.util.Locale.US,info.optInt("annual_price_usd_cents")/100.0))
            Text("Use Codes to create access keys, Members to manage access, and Settings to change the reference price.", style = MaterialTheme.typography.bodyMedium)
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
            OutlinedButton(onClick={run { list=client.request("codes/list").getJSONArray("codes") }},enabled=!busy) {Text("View activation history")}
            list?.let { rows ->
                for(i in 0 until rows.length()) {
                    val item=rows.getJSONObject(i)
                    val limit=item.optInt("claim_limit",1)
                    val used=item.optInt("used_count",if(item.isNull("redeemed_at")) 0 else 1)
                    val expired=!item.isNull("expires_at") && item.optLong("expires_at") <= System.currentTimeMillis()/1000L
                    Text(item.optString("kind")+" · "+when{
                        !item.isNull("cancelled_at")->"Cancelled"
                        used>=limit->"Fully claimed"
                        expired->"Expired"
                        else->"Available"
                    }+" · "+used+"/"+limit+" claimed")
                    if(used<limit && !expired && item.isNull("cancelled_at")) {
                        TextButton(onClick={confirmation="code:"+item.getString("id")},enabled=!busy){Text("Cancel remaining claims")}
                    }
                }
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
            Text("Reference price",style=MaterialTheme.typography.titleLarge)
            OutlinedTextField(price,{price=it.filter(Char::isDigit).take(7)},label={Text("USD cents")},singleLine=true)
            OutlinedButton(onClick={confirmation="price:"+price},enabled=!busy && (price.toIntOrNull() ?: -1) in 1..1000000){Text("Change reference price")}
            Text("No in-app payments are enabled.")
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
            text={Text("This changes membership or activation state. Continue?")},
            confirmButton={TextButton(onClick={
                confirmation=null
                run {
                    val parts=action.split(':')
                    when(parts[0]){
                        "code"->{client.request("codes/cancel",JSONObject().put("code_id",parts[1]));list=client.request("codes/list").getJSONArray("codes")}
                        "state"->{client.request("state",JSONObject().put("account",parts[1]).put("state",parts[2]));member=client.request("member",JSONObject().put("account",parts[1]))}
                        "price"->{client.request("price",JSONObject().put("cents",parts[1].toInt()));summary=client.request("summary")}
                    }
                }
            }){Text("Confirm")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
    }
}
