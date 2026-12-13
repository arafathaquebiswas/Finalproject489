package com.safestitch.business.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.safestitch.business.BuildConfig
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.objs
import com.safestitch.business.data.asObj
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.obj
import com.safestitch.business.data.str
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

// ========================================================================
// SIGN IN START
// Sign in, demo accounts, server settings, company setup, change password.
// ========================================================================

private enum class AuthStep { LOGIN, SERVER, SETUP }

// ---------- Sign in flow start ----------
/** Sign-in for every role, server address, and the one-time company setup. */
@Composable
fun AuthFlow(sessionEnded: Boolean) {
    val graph = LocalGraph.current
    var step by rememberSaveable { mutableStateOf(AuthStep.LOGIN) }
    var needsSetup by rememberSaveable { mutableStateOf(false) }
    var reachable by rememberSaveable { mutableStateOf<String?>(null) }
    var version by rememberSaveable { mutableStateOf(0) }

    LaunchedEffect(sessionEnded) {
        // A token the server no longer accepts would make every request fail, even sign-in.
        if (sessionEnded) graph.session.clear()
    }
    LaunchedEffect(version) {
        reachable = null
        try {
            needsSetup = graph.api.get("setup/").asObj().bool("needs_setup")
        } catch (e: ApiException) {
            reachable = e.message
        }
    }
    Scaffold(snackbarHost = { SnackbarHost(LocalSnack.current) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("SafeStitch", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("Business management for garment businesses", style = MaterialTheme.typography.bodyMedium)
            when (step) {
                AuthStep.LOGIN -> LoginForm(
                    sessionEnded = sessionEnded,
                    needsSetup = needsSetup,
                    serverProblem = reachable,
                    onServer = { step = AuthStep.SERVER },
                    onSetup = { step = AuthStep.SETUP },
                    onRetry = { version++ },
                )
                AuthStep.SERVER -> ServerForm(onDone = { step = AuthStep.LOGIN; version++ })
                AuthStep.SETUP -> SetupForm(onBack = { step = AuthStep.LOGIN; version++ })
            }
        }
    }
}

// ---------- Sign in form and demo accounts start ----------
@Composable
private fun LoginForm(sessionEnded: Boolean, needsSetup: Boolean, serverProblem: String?, onServer: () -> Unit, onSetup: () -> Unit, onRetry: () -> Unit) {
    val graph = LocalGraph.current
    val action = rememberAction()
    var username by rememberSaveable { mutableStateOf(graph.session.lastUsername) }
    var password by rememberSaveable { mutableStateOf("") }
    if (sessionEnded) Note("Your session has ended. Sign in again to continue; anything not yet sent is still kept.", tone = StatusColors.warn)
    if (serverProblem != null) {
        Note("Server ${graph.session.serverUrl}: $serverProblem", tone = StatusColors.bad)
        OutlinedButton(onClick = onRetry) { Text("Try again") }
    }
    // Demo sign-ins: debug builds only, and only when the server offers them (a development
    // server with DEMO_LOGIN on). A real server answers 404, so nothing is shown.
    var demo by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    LaunchedEffect(graph.session.serverUrl, serverProblem) {
        demo = if (!BuildConfig.DEBUG || serverProblem != null) emptyList() else try {
            graph.api.get("auth/demo-accounts/").asObj().objs("accounts")
        } catch (e: ApiException) {
            emptyList()
        }
    }
    fun signIn(name: String, secret: String) = action.run {
        graph.session.clear()
        val result = graph.api.post("auth/login/", body("username" to name, "password" to secret, "device_label" to Build.MODEL)).asObj()
        password = ""
        graph.signedIn(result.str("token"), result.obj("me"))
    }
    Field(username, { username = it.trim() }, "Username", error = action.field("username"))
    Field(password, { password = it }, "Password", password = true, error = action.field("password"))
    action.error?.let { Note(it, tone = StatusColors.bad) }
    ActionButton("Sign in", action, Modifier.fillMaxWidth(), enabled = username.isNotBlank() && password.isNotEmpty()) {
        signIn(username, password)
    }
    TextButton(onClick = onServer) { Text("Server settings") }
    if (needsSetup) {
        Note("This server has no company yet.")
        OutlinedButton(onClick = onSetup, Modifier.fillMaxWidth()) { Text("Set up the company (first run)") }
    }
    if (demo.isNotEmpty()) {
        SectionCard("Demo accounts") {
            Note("Development server only. These are the [DEV SEED] demo accounts. Tap one to sign in with it.")
            demo.forEach { a ->
                ListRow(
                    title = if (a.str("name") == a.str("role")) a.str("role") else "${a.str("role")} · ${a.str("name")}",
                    subtitle = "${a.str("scope")}\nUsername: ${a.str("username")}\nPassword: ${a.str("password")}",
                    trailing = { Text("Sign in", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium) },
                    onClick = {
                        if (!action.busy) {
                            username = a.str("username")
                            signIn(a.str("username"), a.str("password"))
                        }
                    },
                )
            }
        }
    }
    Note("Staff accounts are created by the Main Boss or a Business Holder; buyer logins by a seller. Ask them for a temporary password.")
}

// ---------- Server settings start ----------
@Composable
private fun ServerForm(onDone: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(graph.session.serverUrl) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    Text("Server address", style = MaterialTheme.typography.titleMedium)
    Note("For example https://safestitch.example.com. The emulator reaches a server on this computer at http://10.0.2.2:8000 (debug builds only).")
    Field(url, { url = it.trim() }, "Address")
    result?.let { Note(it) }
    OutlinedButton(onClick = {
        val previous = graph.session.serverUrl
        graph.session.serverUrl = url
        scope.launch {
            result = try {
                val needs = graph.api.get("setup/").asObj().bool("needs_setup")
                if (needs) "Connected. This server is waiting for first-run setup." else "Connected."
            } catch (e: ApiException) {
                graph.session.serverUrl = previous
                e.message
            }
        }
    }) { Text("Test and save") }
    TextButton(onClick = onDone) { Text("Back to sign in") }
}

// ---------- Company setup (first run) start ----------
/** First run only: creates the company and the Main Boss account. The server refuses it afterwards. */
@Composable
private fun SetupForm(onBack: () -> Unit) {
    val graph = LocalGraph.current
    val action = rememberAction()
    var company by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("BDT") }
    var timezone by rememberSaveable { mutableStateOf("Asia/Dhaka") }
    var name by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    Text("Set up the company", style = MaterialTheme.typography.titleMedium)
    Note("This creates the Main Boss, who adds the businesses and their holders. It can be done once.")
    Field(company, { company = it }, "Company name", error = action.field("company_name"))
    Field(currency, { currency = it.uppercase().take(3) }, "Reporting currency", error = action.field("currency"), supporting = "One currency for all reports, for example BDT")
    Field(timezone, { timezone = it.trim() }, "Time zone", error = action.field("timezone"), supporting = "For example Asia/Dhaka")
    Field(name, { name = it }, "Your name")
    Field(username, { username = it.trim() }, "Main Boss username", error = action.field("username"))
    Field(password, { password = it }, "Password", password = true, error = action.field("password"), supporting = "At least 10 characters; not a common password")
    Field(repeat, { repeat = it }, "Repeat the password", password = true, error = if (repeat.isNotEmpty() && repeat != password) "The passwords are different" else null)
    ActionButton("Create company and sign in", action, Modifier.fillMaxWidth(), enabled = company.isNotBlank() && username.isNotBlank() && password.isNotEmpty() && password == repeat) {
        action.run {
            graph.session.clear()
            val result = graph.api.post(
                "setup/",
                body(
                    "company_name" to company, "currency" to currency, "timezone" to timezone, "display_name" to name,
                    "username" to username, "password" to password, "device_label" to Build.MODEL,
                ),
            ).asObj()
            password = ""
            repeat = ""
            graph.signedIn(result.str("token"), result.obj("me"))
        }
    }
    TextButton(onClick = onBack) { Text("Back to sign in") }
}

// ---------- Change password screen start ----------
@Composable
fun ChangePasswordScreen(forced: Boolean) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    var current by rememberSaveable { mutableStateOf("") }
    var next by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    val content: @Composable () -> Unit = {
        if (forced) Note("You signed in with a temporary password. Choose your own password to continue.")
        Field(current, { current = it }, if (forced) "Temporary password" else "Current password", password = true, error = action.field("current_password"))
        Field(next, { next = it }, "New password", password = true, error = action.field("new_password") ?: action.field("detail"), supporting = "At least 10 characters; not a common password")
        Field(repeat, { repeat = it }, "Repeat the new password", password = true, error = if (repeat.isNotEmpty() && repeat != next) "The passwords are different" else null)
        ActionButton("Change password", action, Modifier.fillMaxWidth(), enabled = current.isNotEmpty() && next.isNotEmpty() && next == repeat) {
            action.run("Password changed. Other devices were signed out.") {
                graph.api.post("me/password/", body("current_password" to current, "new_password" to next))
                current = ""; next = ""; repeat = ""
                graph.refreshMe()
            }
        }
        if (forced) TextButton(onClick = { scope.launch { graph.signOut(false) } }) { Text("Sign out") }
    }
    if (forced) {
        Scaffold(snackbarHost = { SnackbarHost(LocalSnack.current) }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Choose a new password", style = MaterialTheme.typography.headlineSmall)
                content()
            }
        }
    } else {
        Page("Change password") { padding -> Body(padding) { content() } }
    }
}

// ========================================================================
// SIGN IN END
// ========================================================================
