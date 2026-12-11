package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.safestitch.business.Target
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.Me
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.notify.Notifier
import com.safestitch.business.notify.Push
import kotlinx.serialization.json.JsonObject

// ---------------------------------------------------------------- businesses (Main Boss)

@Composable
fun BusinessesScreen() {
    val graph = LocalGraph.current
    val action = rememberAction()
    val list = rememberLoad { graph.api.get("businesses/").asObjs() }
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    Page("Businesses") { padding ->
        Body(padding) {
            LoadBox(list) { rows ->
                rows.forEach { b -> ListRow(b.str("name"), "Code ${b.str("code")}") }
            }
            SectionCard("Add a business") {
                Field(name, { name = it }, "Business name", error = action.field("name"))
                Field(code, { code = it.uppercase().filter(Char::isLetterOrDigit).take(12) }, "Short code", error = action.field("code"), supporting = "Used in reports and the boss workbook, for example ALP")
                ActionButton("Add business", action, enabled = name.isNotBlank() && code.isNotBlank()) {
                    action.run("Business added") {
                        graph.api.post("businesses/", body("name" to name, "code" to code))
                        name = ""; code = ""
                        graph.refreshMe()
                        list.reload()
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- staff and roles

@Composable
fun StaffScreen() {
    val graph = LocalGraph.current
    val me = currentMe()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var secret by remember { mutableStateOf<Pair<String, String>?>(null) }
    val list = rememberLoad(business) { graph.api.get("staff/", mapOf("business" to business)).asObjs() }
    Page(
        "Staff & roles",
        fab = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add") }) },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.STAFF_MANAGE, business, { business = it }) }
            item {
                LoadBox(list) { rows ->
                    if (rows.isEmpty()) EmptyState("No staff yet. Add the first person.")
                }
            }
            items(list.data ?: emptyList(), key = { it.int("id") }) { m ->
                val flags = listOfNotNull(
                    if (m.bool("can_verify_safety")) "verifies safety" else null,
                    if (m.bool("can_post_imports")) "posts imports" else null,
                    if (!m.bool("is_active")) "role removed" else null,
                ).joinToString(", ")
                ListRow(
                    m.person("user"),
                    "${me.biz(m.int("business"))?.code ?: ""} · ${Me.roleName(m.str("role"))} · @${m.obj("user").str("username")}" + if (flags.isNotEmpty()) " · $flags" else "",
                    trailing = { StatusChip(if (m.bool("is_active")) "ACTIVE" else "INACTIVE") },
                    onClick = { selected = m },
                )
            }
        }
    }
    if (adding) AddStaffDialog(business, list.data ?: emptyList(), onDone = { result ->
        adding = false
        if (result != null) {
            list.reload()
            result.strOrNull("temporary_password")?.let { secret = result.obj("user").str("username") to it }
        }
    })
    selected?.let { m ->
        StaffActions(m, onClose = { changed, temp ->
            selected = null
            if (changed) list.reload()
            if (temp != null) secret = m.obj("user").str("username") to temp
        })
    }
    secret?.let { (user, pass) -> SecretDialog("Temporary password", user, pass) { secret = null } }
}

@Composable
private fun AddStaffDialog(initialBusiness: Int?, existing: List<JsonObject>, onDone: (JsonObject?) -> Unit) {
    val graph = LocalGraph.current
    val me = currentMe()
    val action = rememberAction()
    val businesses = me.with(Cap.STAFF_MANAGE)
    var business by rememberSaveable { mutableStateOf(initialBusiness ?: businesses.firstOrNull()?.id) }
    val roles = buildList { if (me.isMainBoss) add("HOLDER"); add("SELLER"); add("OPERATIONS") }
    var role by rememberSaveable { mutableStateOf("SELLER") }
    var existingUser by rememberSaveable { mutableStateOf<Int?>(null) }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var verify by rememberSaveable { mutableStateOf(false) }
    var imports by rememberSaveable { mutableStateOf(false) }
    val people = existing.map { it.obj("user") }.distinctBy { it.int("id") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Add a role") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Dropdown("Business", businesses, businesses.firstOrNull { it.id == business }, { it.label }, { business = it.id })
                Dropdown("Role", roles, role, { Me.roleName(it) }, { role = it }, error = action.field("role"))
                Dropdown("Person", listOf<JsonObject?>(null) + people, people.firstOrNull { it.int("id") == existingUser }, { it?.let { p -> "${p.str("name")} (@${p.str("username")})" } ?: "A new person" }, { existingUser = it?.int("id") })
                if (existingUser == null) {
                    Field(username, { username = it.trim() }, "Username", error = action.field("username"))
                    Field(displayName, { displayName = it }, "Full name")
                    Field(phone, { phone = it }, "Phone (optional)")
                }
                SwitchRow("Can verify fixed hazards", verify, { verify = it })
                SwitchRow("Can post Excel rows to the accounts", imports, { imports = it })
                action.error?.let { Note(it, tone = StatusColors.bad) }
            }
        },
        confirmButton = {
            TextButton(enabled = !action.busy && business != null && (existingUser != null || username.isNotBlank()), onClick = {
                action.run {
                    val result = graph.api.post(
                        "staff/",
                        body(
                            "business" to business, "role" to role, "user" to existingUser,
                            "username" to username, "display_name" to displayName, "phone" to phone,
                            "can_verify_safety" to verify, "can_post_imports" to imports,
                        ),
                    ).asObj()
                    onDone(result)
                }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun StaffActions(m: JsonObject, onClose: (changed: Boolean, temp: String?) -> Unit) {
    val graph = LocalGraph.current
    val action = rememberAction()
    var confirmReset by remember { mutableStateOf(false) }
    val id = m.int("id")
    AlertDialog(
        onDismissRequest = { onClose(false, null) },
        title = { Text(m.person("user")) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KV("Role", Me.roleName(m.str("role")))
                KV("Phone", m.str("phone").ifEmpty { "—" })
                KV("Since", Fmt.date(m.str("created_at")))
                SwitchRow("Can verify fixed hazards", m.bool("can_verify_safety"), { v ->
                    action.run { graph.api.patch("staff/$id/", body("can_verify_safety" to v)); onClose(true, null) }
                })
                SwitchRow("Can post Excel rows to the accounts", m.bool("can_post_imports"), { v ->
                    action.run { graph.api.patch("staff/$id/", body("can_post_imports" to v)); onClose(true, null) }
                })
                OutlinedButton(onClick = {
                    action.run { graph.api.patch("staff/$id/", body("is_active" to !m.bool("is_active"))); onClose(true, null) }
                }, Modifier.fillMaxWidth()) { Text(if (m.bool("is_active")) "Remove this role" else "Give the role back") }
                OutlinedButton(onClick = { confirmReset = true }, Modifier.fillMaxWidth()) { Text("Reset password") }
                action.error?.let { Note(it, tone = StatusColors.bad) }
            }
        },
        confirmButton = { TextButton(onClick = { onClose(false, null) }) { Text("Close") } },
    )
    if (confirmReset) {
        ConfirmDialog(
            "Reset the password?",
            "They are signed out everywhere and must sign in with a temporary password you give them.",
            "Reset",
            onConfirm = {
                action.run {
                    val temp = graph.api.post("staff/$id/reset-password/").asObj().str("temporary_password")
                    onClose(false, temp)
                }
            },
            onDismiss = { confirmReset = false },
        )
    }
}

// ---------------------------------------------------------------- audit

@Composable
fun AuditScreen() {
    val graph = LocalGraph.current
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    val list = rememberLoad(business, filter) { graph.api.get("audit/", mapOf("business" to business, "action" to filter)).asObjs() }
    val filters = listOf(
        "" to "All", "order." to "Order decisions", "staff." to "Roles", "finance." to "Cash & corrections",
        "sales." to "Sales", "purchase." to "Purchasing", "import." to "Imports", "export." to "Exports", "hazard." to "Hazards",
    )
    Page("Audit log") { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.AUDIT_VIEW, business, { business = it }) }
            item { Choice(filters, filter) { filter = it } }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No recorded events.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { e ->
                ListRow(
                    Fmt.label(e.str("action").replace('.', ' ')),
                    "${Fmt.dateTime(e.str("created_at"))} · ${e.person("actor").ifEmpty { "System" }}\n" +
                        e.obj("data").entries.joinToString(", ") { (k, v) -> "$k: ${v.toString().trim('"')}" },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- inbox

@Composable
fun InboxScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val action = rememberAction()
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val older = remember { mutableStateListOf<JsonObject>() }
    val page = rememberLoad(unreadOnly) {
        older.clear()
        graph.api.get("notifications/", mapOf("unread" to if (unreadOnly) 1 else null)).asObj()
    }
    ReloadOn(page, "notification")
    val rows = (page.data?.objs("results") ?: emptyList()) + older
    Page(
        "Inbox",
        actions = {
            IconButton(onClick = { action.run { graph.api.post("notifications/read/", body("all" to true)); page.reload(); graph.refreshCounts() } }) { Icon(Icons.Filled.Done, "Mark all read") }
            IconButton(onClick = { nav.go(Screen.NotificationPrefs) }) { Icon(Icons.Filled.Settings, "Notification settings") }
        },
    ) { padding ->
        ListBody(padding) {
            item {
                if (!Notifier.allowed(context)) Note("Phone notifications are off for SafeStitch. Everything still arrives here in the inbox.", tone = StatusColors.warn)
                Choice(listOf(false to "All", true to "Unread"), unreadOnly) { unreadOnly = it }
                LoadBox(page) { if (rows.isEmpty()) EmptyState("Nothing here yet.") }
            }
            items(rows, key = { it.int("id") }) { n ->
                val unread = n.strOrNull("read_at") == null
                ListRow(
                    (if (unread) "● " else "") + n.str("title"),
                    "${Fmt.dateTime(n.str("created_at"))} · ${Notifier.categories.firstOrNull { it.first == n.str("category") }?.second ?: n.str("category")}\n${n.str("body")}",
                    onClick = {
                        action.run {
                            if (unread) graph.api.post("notifications/read/", body("ids" to listOf(n.int("id"))))
                            graph.refreshCounts()
                            screenFor(Target(n.str("target_type"), n.str("target_id"), null))?.let { if (it != Screen.Inbox) nav.go(it) else page.reload() }
                        }
                    },
                )
            }
            if (rows.size >= 100) item {
                OutlinedButton(onClick = {
                    action.run {
                        val more = graph.api.get("notifications/", mapOf("before_id" to rows.last().int("id"), "unread" to if (unreadOnly) 1 else null)).asObj().objs("results")
                        older.addAll(more)
                    }
                }, Modifier.fillMaxWidth()) { Text("Older") }
            }
        }
    }
}

@Composable
fun NotificationPrefsScreen() {
    val graph = LocalGraph.current
    val action = rememberAction()
    val prefs = rememberLoad { graph.api.get("notifications/preferences/").asObjs() }
    Page("Notification settings") { padding ->
        Body(padding) {
            Note(
                if (Push.configured()) "Phone notifications are sent when the app is closed. The inbox always keeps a copy unless you hide a category from it."
                else "Phone push is not set up on this server build; the inbox and live updates while the app is open still work.",
            )
            LoadBox(prefs) { rows ->
                rows.forEach { p ->
                    SectionCard(p.str("label")) {
                        fun save(inbox: Boolean, push: Boolean) = action.run {
                            graph.api.put("notifications/preferences/", body("preferences" to listOf(mapOf("category" to p.str("category"), "inbox_enabled" to inbox, "push_enabled" to push))))
                            prefs.reload()
                        }
                        SwitchRow("Show in the inbox", p.bool("inbox_enabled"), { save(it, p.bool("push_enabled")) })
                        SwitchRow("Phone notification", p.bool("push_enabled"), { save(p.bool("inbox_enabled"), it) })
                    }
                }
            }
        }
    }
}

@Composable
fun SimpleRowPair(left: String, right: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left)
        Text(right)
    }
}
