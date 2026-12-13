package com.safestitch.business.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.safestitch.business.AppGraph
import com.safestitch.business.Target
import com.safestitch.business.calls.CallScreen
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Me
import com.safestitch.business.data.OutboxItem
import com.safestitch.business.data.asObj
import com.safestitch.business.data.body
import com.safestitch.business.data.int
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.notify.Notifier
import com.safestitch.business.notify.Push
import com.safestitch.business.realtime.EventSocket
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.io.Serializable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.text.font.FontStyle
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.bool
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.strOrNull
import com.safestitch.business.sync.QueuedFile
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.io.File

// ========================================================================
// MESSAGES & VIDEO CALL START
// Chat list, team chat, conversation, starting and answering calls.
// ========================================================================

// ---------- Incoming call (Answer / Decline) start ----------
@Composable
internal fun IncomingCall(call: kotlinx.serialization.json.JsonObject) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val video = call.str("kind") == "VIDEO"
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (video) "Incoming video call" else "Incoming voice call") },
        text = { Text("${call.person("started_by")} is calling.", textAlign = TextAlign.Start) },
        confirmButton = {
            TextButton(enabled = !action.busy, onClick = {
                action.run {
                    val answer = graph.api.post("calls/${call.int("id")}/accept/").asObj()
                    graph.incomingCall.value = null
                    nav.go(Screen.Call(call.int("id"), answer["connection"]?.toString()))
                }
            }) { Text("Answer") }
        },
        dismissButton = {
            TextButton(enabled = !action.busy, onClick = {
                action.run {
                    try {
                        graph.api.post("calls/${call.int("id")}/decline/")
                    } catch (_: ApiException) {
                    }
                    graph.incomingCall.value = null
                }
            }) { Text("Decline") }
        },
    )
}

fun threadTitle(t: JsonObject, me: com.safestitch.business.data.Me): String = when {
    t.str("kind") == "INTERNAL" -> t.str("title").ifEmpty { "Team conversation" }
    me.isCustomer -> t.obj("business").str("name") + (t.objOrNull("order")?.let { " · order ${it.str("number")}" } ?: "")
    else -> t.obj("buyer").str("name") + (t.objOrNull("order")?.let { " · order ${it.str("number")}" } ?: "")
}

// ---------- Messages list screen start ----------
@Composable
fun ThreadsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var kind by rememberSaveable { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    val list = rememberLoad(business, kind) { graph.api.get("threads/", mapOf("business" to business, "kind" to kind)).asObj() }
    ReloadOn(list, "message.new", "thread.receipts")
    Page(
        "Messages",
        fab = {
            if (me.isCustomer) {
                Box {
                    ExtendedFloatingActionButton(onClick = { choosing = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Message a business") })
                    DropdownMenu(choosing, { choosing = false }) {
                        me.businesses.forEach { b ->
                            DropdownMenuItem(text = { Text(b.name) }, onClick = {
                                choosing = false
                                action.run { nav.go(Screen.Chat(graph.api.post("threads/", body("kind" to "BUYER", "business" to b.id)).asObj().int("id").toLong())) }
                            })
                        }
                    }
                }
            } else if (me.can(Cap.CHAT_INTERNAL)) {
                ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewThread) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Team chat") })
            }
        },
    ) { padding ->
        ListBody(padding) {
            if (!me.isCustomer) {
                item { BusinessPicker(null, business, { business = it }) }
                item { Choice(listOf("" to "All", "BUYER" to "Buyers", "INTERNAL" to "Team"), kind) { kind = it } }
            }
            item { LoadBox(list) { if (it.objs("results").isEmpty()) EmptyState("No conversations yet.") } }
            items(list.data?.objs("results") ?: emptyList(), key = { it.int("id") }) { t ->
                val last = t.objOrNull("last_message")
                ListRow(
                    threadTitle(t, me),
                    (if (!me.isCustomer) "${me.biz(t.obj("business").int("id"))?.code ?: ""} · " else "") +
                        (last?.let { "${it.person("sender").ifEmpty { "SafeStitch" }}: ${it.str("body").ifEmpty { if (it.bool("has_attachment")) "📎 attachment" else "" }}" } ?: "No messages yet") +
                        (t.strOrNull("last_message_at")?.let { " · ${Fmt.dateTime(it)}" } ?: ""),
                    trailing = { CountBadge(t.int("unread")) },
                    onClick = { nav.go(Screen.Chat(t.int("id").toLong())) },
                )
            }
        }
    }
}

// ---------- Team chat screen start ----------
@Composable
fun NewThreadScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var members by rememberSaveable { mutableStateOf(setOf<Int>()) }
    val people = rememberPeople(business, Cap.CHAT_INTERNAL)
    Page("Team conversation") { padding ->
        Body(padding) {
            BusinessPicker(Cap.CHAT_INTERNAL, business, { business = it; members = emptySet() }, allowAll = false)
            Field(title, { title = it }, "Name of the conversation", error = action.field("title"))
            Heading("Members")
            LoadBox(people) { PeopleChooser(it, members, { m -> members = m }, exclude = me.id) }
            Note("Only members can read a team conversation. Buyers never see it.")
            ActionButton("Start", action, Modifier.fillMaxWidth(), enabled = business != null && title.isNotBlank() && members.isNotEmpty()) {
                action.run {
                    val t = graph.api.post("threads/", body("kind" to "INTERNAL", "business" to business, "title" to title, "members" to members.toList())).asObj()
                    nav.replace(Screen.Chat(t.int("id").toLong()))
                }
            }
        }
    }
}

// ---------- Conversation screen (chat, voice and video call buttons) start ----------
@Composable
fun ChatScreen(threadId: Long) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    val thread = rememberLoad(threadId) { graph.api.get("threads/$threadId/").asObj() }
    val messages = remember(threadId) { mutableStateListOf<JsonObject>() }
    var hasMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf<String?>(null) }
    var typingAt by remember { mutableLongStateOf(0L) }
    var lastTypingSent by remember { mutableLongStateOf(0L) }
    var text by rememberSaveable { mutableStateOf("") }
    var showMembers by remember { mutableStateOf(false) }
    val pending by (graph.account?.db?.outbox()?.observeThread(threadId) ?: emptyFlow()).collectAsState(emptyList())
    val listState = rememberLazyListState()

    fun merge(rows: List<JsonObject>) {
        rows.forEach { m ->
            val i = messages.indexOfFirst { it.int("id") == m.int("id") }
            if (i >= 0) messages[i] = m else messages.add(m)
        }
        messages.sortBy { it.int("id") }
    }

    suspend fun refresh() {
        try {
            val page = graph.api.get("threads/$threadId/messages/", mapOf("limit" to 50)).asObj()
            merge(page.objs("results"))
            if (messages.size <= 50) hasMore = page.bool("has_more")
            loadError = null
            messages.lastOrNull()?.let { last ->
                if (last.obj("sender").int("id") != me.id) {
                    graph.api.post("threads/$threadId/receipts/", body("up_to" to last.int("id"), "read" to true))
                    graph.refreshCounts()
                }
            }
        } catch (e: ApiException) {
            loadError = e.message
        }
    }

    LaunchedEffect(threadId) { refresh() }
    LaunchedEffect(threadId) {
        graph.events.collect { ev ->
            when (ev.kind) {
                "message.new" -> if (ev.payload.int("thread").toLong() == threadId) refresh()
                "thread.receipts" -> if (ev.payload.int("thread").toLong() == threadId && ev.payload.int("user") != me.id) refresh()
                "thread.typing" -> if (ev.payload.int("thread").toLong() == threadId) {
                    typing = ev.payload.obj("user").str("name")
                    typingAt = System.currentTimeMillis()
                }
            }
        }
    }
    LaunchedEffect(threadId) { graph.outbox.sent.collect { if (it.item.threadId == threadId) refresh() } }
    LaunchedEffect(typingAt) {
        delay(4000)
        if (System.currentTimeMillis() - typingAt >= 4000) typing = null
    }
    val total = messages.size + pending.size
    LaunchedEffect(total) { if (total > 0) listState.animateScrollToItem(total - 1 + if (hasMore) 1 else 0) }

    fun queue(bodyText: String, file: QueuedFile?) {
        val key = Fmt.newKey()
        val t = thread.data
        scope.launch {
            try {
                graph.outbox.enqueue(
                    kind = OutboxItem.MESSAGE,
                    path = "threads/$threadId/messages/",
                    body = body("client_id" to key, "body" to bodyText),
                    label = "Message in ${t?.let { threadTitle(it, me) } ?: "a conversation"}: ${bodyText.take(40).ifEmpty { "attachment" }}",
                    clientKey = key,
                    files = listOfNotNull(file),
                    threadId = threadId,
                )
                graph.outbox.flush()
            } catch (_: ApiException) {
            }
        }
    }

    val takePhoto = rememberTakePhoto { f -> queue("", QueuedFile(f.path, f.name, "image/jpeg", "MESSAGE", thread.data?.obj("business")?.int("id"), "attachment")) }
    val pickPhoto = rememberPickPhoto { f -> queue("", QueuedFile(f.path, f.name, "image/jpeg", "MESSAGE", thread.data?.obj("business")?.int("id"), "attachment")) }
    var attachMenu by remember { mutableStateOf(false) }

    fun startCall(kind: String) = action.run {
        val call = graph.api.post("calls/", body("thread" to threadId, "kind" to kind, "client_key" to Fmt.newKey())).asObj()
        nav.go(Screen.Call(call.int("id"), call["connection"]?.toString()))
    }

    Page(
        thread.data?.let { threadTitle(it, me) } ?: "Conversation",
        subtitle = typing?.let { "$it is typing…" } ?: thread.data?.let { if (it.str("kind") == "INTERNAL") "Team · ${it.objs("participants").count { p -> p.bool("active") }} members" else it.obj("business").str("name") },
        actions = {
            IconButton(onClick = { startCall("AUDIO") }) { Icon(Icons.Filled.Call, "Voice call") }
            IconButton(onClick = { startCall("VIDEO") }) { Icon(Icons.Filled.Face, "Video call") }
            IconButton(onClick = { showMembers = !showMembers }) { Icon(Icons.Filled.Person, "People in this conversation") }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (showMembers) thread.data?.let { MembersPanel(it) { thread.reload() } }
            loadError?.let { Note(it, Modifier.padding(8.dp), tone = StatusColors.bad) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasMore) item {
                    TextButton(onClick = {
                        action.run {
                            val first = messages.firstOrNull()?.int("id") ?: return@run
                            val page = graph.api.get("threads/$threadId/messages/", mapOf("before" to first, "limit" to 50)).asObj()
                            merge(page.objs("results"))
                            hasMore = page.bool("has_more")
                        }
                    }) { Text("Earlier messages") }
                }
                items(messages, key = { "m" + it.int("id") }) { m -> MessageBubble(m, mine = m.obj("sender").int("id") == me.id) }
                items(pending, key = { "p" + it.id }) { p -> PendingBubble(p) }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = { attachMenu = true }) { Icon(Icons.Filled.Add, "Attach a photo") }
                    DropdownMenu(attachMenu, { attachMenu = false }) {
                        DropdownMenuItem(text = { Text("Take photo") }, onClick = { attachMenu = false; takePhoto() })
                        DropdownMenuItem(text = { Text("Choose photo") }, onClick = { attachMenu = false; pickPhoto() })
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        val now = System.currentTimeMillis()
                        if (now - lastTypingSent > 3000) { lastTypingSent = now; graph.socket.send("typing", "thread" to threadId) }
                    },
                    placeholder = { Text("Message") },
                    modifier = Modifier.weight(1f),
                    maxLines = 5,
                )
                IconButton(enabled = text.isNotBlank(), onClick = { queue(text.trim(), null); text = "" }) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: JsonObject, mine: Boolean) {
    val kind = m.str("kind")
    if (kind != "TEXT") {
        Text("${Fmt.dateTime(m.str("created_at"))} · ${m.str("body")}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline, fontStyle = FontStyle.Italic)
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(Modifier.padding(10.dp)) {
                if (!mine) Text(m.person("sender"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (m.str("body").isNotEmpty()) Text(m.str("body"))
                FileLink(m.objOrNull("attachment"))
                m.objOrNull("order")?.let { Note("Order ${it.str("number")}") }
                val tick = when (m.strOrNull("status")) {
                    "read" -> " · ✓✓ read"
                    "delivered" -> " · ✓✓"
                    "sent" -> " · ✓"
                    else -> ""
                }
                Text(Fmt.dateTime(m.str("created_at")) + tick, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** A message still in this phone's queue: kept across restarts until the server has it. */
@Composable
private fun PendingBubble(p: OutboxItem) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val payload = runCatching { parseJson(p.body).asObj() }.getOrNull()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), shape = MaterialTheme.shapes.medium, modifier = Modifier.widthIn(max = 300.dp)) {
            Column(Modifier.padding(10.dp)) {
                Text(payload?.str("body")?.ifEmpty { "📎 photo" } ?: "")
                if (p.state == OutboxItem.FAILED) {
                    Note("Not sent: ${p.lastError ?: "refused"}", tone = StatusColors.bad)
                    Row {
                        TextButton(onClick = { scope.launch { graph.outbox.retry(p.id); graph.outbox.flush() } }) { Text("Retry") }
                        TextButton(onClick = { scope.launch { graph.outbox.discard(p.id) } }) { Text("Delete") }
                    }
                } else {
                    Note("🕓 Waiting to send" + if (p.attempts > 0) " (no connection)" else "", tone = StatusColors.warn)
                }
            }
        }
    }
}

@Composable
private fun MembersPanel(t: JsonObject, changed: () -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    var adding by remember { mutableStateOf(setOf<Int>()) }
    val internal = t.str("kind") == "INTERNAL"
    val people = rememberPeople(if (internal) t.obj("business").int("id") else null, Cap.CHAT_INTERNAL)
    SectionCard("People", Modifier.padding(8.dp)) {
        t.objs("participants").filter { it.bool("active") }.forEach { p -> Note(p.person("user") + if (p.bool("is_customer")) " (buyer)" else "") }
        if (internal) {
            val current = t.objs("participants").filter { it.bool("active") }.map { it.obj("user").int("id") }.toSet()
            PeopleChooser((people.data ?: emptyList()).filter { it.int("id") !in current }, adding, { adding = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = adding.isNotEmpty(), onClick = { action.run("Added") { graph.api.post("threads/${t.int("id")}/members/", body("members" to adding.toList())); adding = emptySet(); changed() } }) { Text("Add") }
                OutlinedButton(onClick = { action.run { graph.api.post("threads/${t.int("id")}/leave/"); nav.back() } }) { Text("Leave") }
            }
        } else if (!me.isCustomer) {
            Note("Sales staff of this business can read buyer conversations.")
        }
    }
}

@Composable
fun FileName(path: String) = Text(File(path).name)

// ========================================================================
// MESSAGES & VIDEO CALL END
// ========================================================================
