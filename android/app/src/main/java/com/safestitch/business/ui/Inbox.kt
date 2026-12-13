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

// ========================================================================
// INBOX & NOTIFICATION SETTINGS START
// All notifications, and choosing which ones to receive.
// ========================================================================

// ---------- Inbox screen start ----------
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

// ---------- Notification settings screen start ----------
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

// ========================================================================
// INBOX & NOTIFICATION SETTINGS END
// ========================================================================
