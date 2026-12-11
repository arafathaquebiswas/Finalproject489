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

/** Every screen of the app. Arguments are ids, so a screen always loads fresh data. */
sealed interface Screen : Serializable {
    data object Home : Screen
    data object Account : Screen
    data object ChangePassword : Screen
    data object Inbox : Screen
    data object NotificationPrefs : Screen
    data object Outbox : Screen

    data object Businesses : Screen
    data object Staff : Screen
    data object Audit : Screen

    data object Buyers : Screen
    data class Buyer(val id: Int) : Screen
    data object NewBuyer : Screen
    data object Meetings : Screen
    data class Meeting(val id: Int) : Screen
    data class NewMeeting(val buyerAccount: Int? = null, val business: Int? = null, val order: Int? = null) : Screen

    data object Catalog : Screen
    data class Garment(val id: Int) : Screen
    data object NewGarment : Screen
    data class NewOrder(val business: Int? = null, val garment: Int? = null) : Screen
    data class Orders(val awaiting: Boolean = false) : Screen
    data class Order(val id: Int) : Screen
    data class ReviseOrder(val id: Int, val counter: Boolean) : Screen

    data object Supply : Screen
    data class Bill(val id: Int) : Screen
    data object NewBill : Screen
    data object Receive : Screen
    data class IssueMaterials(val job: Int? = null) : Screen
    data object PaySupplier : Screen
    data object Jobs : Screen
    data class Job(val id: Int) : Screen
    data class Dispatch(val order: Int) : Screen
    data class SalesReturn(val order: Int) : Screen

    data object Invoices : Screen
    data class Invoice(val id: Int) : Screen
    data class NewInvoice(val order: Int) : Screen
    data object NewPayment : Screen
    data class Statement(val business: Int, val buyer: Int?) : Screen
    data object Finance : Screen
    data object NewFinancing : Screen
    data object NewExpense : Screen

    data object Threads : Screen
    data class Chat(val thread: Long) : Screen
    data object NewThread : Screen
    data class Call(val call: Int, val connection: String? = null) : Screen

    data object Dashboard : Screen
    data class Records(val figure: String, val label: String, val business: Int?, val from: String, val to: String) : Screen
    data object Sheets : Screen
    data class Dataset(val id: Int) : Screen

    data object Safety : Screen
    data class Inspect(val draft: String) : Screen
    data class Inspection(val id: Int) : Screen
    data class Hazards(val filter: String = "open") : Screen
    data class Hazard(val id: Int) : Screen
    data class ReportHazard(val business: Int? = null, val equipment: Int? = null) : Screen
    data object Attention : Screen
    data class EquipmentDetail(val id: Int) : Screen
}

class Navigator(val stack: SnapshotStateList<Screen>) {
    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    fun go(screen: Screen) {
        stack.add(screen)
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }
    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

private val StackSaver = Saver<SnapshotStateList<Screen>, ArrayList<Screen>>(
    save = { ArrayList(it) },
    restore = { mutableStateListOf<Screen>().apply { addAll(it) } },
)

@Composable
fun AppRoot(graph: AppGraph) {
    val me by graph.me.collectAsState()
    val ended by graph.sessionEnded.collectAsState()
    val snack = remember { SnackbarHostState() }
    CompositionLocalProvider(LocalGraph provides graph, LocalSnack provides snack) {
        val m = me
        when {
            m == null || ended -> AuthFlow(sessionEnded = ended)
            m.mustChangePassword -> ChangePasswordScreen(forced = true)
            else -> SignedIn(graph, m)
        }
    }
}

@Composable
private fun SignedIn(graph: AppGraph, me: Me) {
    val stack = rememberSaveable(me.id, saver = StackSaver) { mutableStateListOf<Screen>(Screen.Home) }
    val nav = remember(stack) { Navigator(stack) }
    val holder = rememberSaveableStateHolder()
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val target by graph.openTarget.collectAsState()
    val incoming by graph.incomingCall.collectAsState()

    // Ask once for permission to show phone notifications. Saying no keeps the inbox working.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(me.id) {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(graph.app)) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        Push.register(graph)
    }
    LaunchedEffect(Unit) { graph.banner.collect { snack.showSnackbar(it) } }
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        graph.openTarget.value = null
        t.notificationId?.let { id -> scope.launch { runCatching { graph.api.post("notifications/read/", body("ids" to listOf(id))) }; graph.refreshCounts() } }
        screenFor(t)?.let { nav.go(it) }
    }

    // A screen left with Back is gone: forget what it saved. Otherwise opening the same form again at
    // the same depth brings back its old fields and its old duplicate-protection key, and the server
    // then takes the new entry for a repeat of the first one and records nothing.
    val keys = stack.mapIndexed { i, s -> "${i + 1}:$s" }
    var kept by remember { mutableStateOf(keys) }
    LaunchedEffect(keys) {
        (kept - keys.toSet()).forEach { holder.removeState(it) }
        kept = keys
    }

    CompositionLocalProvider(LocalNav provides nav) {
        BackHandler(enabled = nav.canGoBack) { nav.back() }
        holder.SaveableStateProvider(keys.last()) { Route(nav.current) }
        incoming?.let { IncomingCall(it) }
    }
}

fun screenFor(t: Target): Screen? {
    val id = t.id.toIntOrNull() ?: return Screen.Inbox
    return when (t.type) {
        "order" -> Screen.Order(id)
        "thread" -> Screen.Chat(id.toLong())
        "meeting" -> Screen.Meeting(id)
        "hazard" -> Screen.Hazard(id)
        "job" -> Screen.Job(id)
        "inspection" -> Screen.Inspection(id)
        "invoice" -> Screen.Invoice(id)
        "call" -> Screen.Inbox
        else -> Screen.Inbox
    }
}

@Composable
private fun Route(screen: Screen) {
    when (screen) {
        Screen.Home -> HomeScreen()
        Screen.Account -> AccountScreen()
        Screen.ChangePassword -> ChangePasswordScreen(forced = false)
        Screen.Inbox -> InboxScreen()
        Screen.NotificationPrefs -> NotificationPrefsScreen()
        Screen.Outbox -> OutboxScreen()
        Screen.Businesses -> BusinessesScreen()
        Screen.Staff -> StaffScreen()
        Screen.Audit -> AuditScreen()
        Screen.Buyers -> BuyersScreen()
        is Screen.Buyer -> BuyerScreen(screen.id)
        Screen.NewBuyer -> NewBuyerScreen()
        Screen.Meetings -> MeetingsScreen()
        is Screen.Meeting -> MeetingScreen(screen.id)
        is Screen.NewMeeting -> NewMeetingScreen(screen)
        Screen.Catalog -> CatalogScreen()
        is Screen.Garment -> GarmentScreen(screen.id)
        Screen.NewGarment -> NewGarmentScreen()
        is Screen.NewOrder -> NewOrderScreen(screen)
        is Screen.Orders -> OrdersScreen(screen.awaiting)
        is Screen.Order -> OrderScreen(screen.id)
        is Screen.ReviseOrder -> ReviseOrderScreen(screen.id, screen.counter)
        Screen.Supply -> SupplyScreen()
        is Screen.Bill -> BillScreen(screen.id)
        Screen.NewBill -> NewBillScreen()
        Screen.Receive -> ReceiveScreen()
        is Screen.IssueMaterials -> IssueMaterialsScreen(screen.job)
        Screen.PaySupplier -> PaySupplierScreen()
        Screen.Jobs -> JobsScreen()
        is Screen.Job -> JobScreen(screen.id)
        is Screen.Dispatch -> DispatchScreen(screen.order)
        is Screen.SalesReturn -> SalesReturnScreen(screen.order)
        Screen.Invoices -> InvoicesScreen()
        is Screen.Invoice -> InvoiceScreen(screen.id)
        is Screen.NewInvoice -> NewInvoiceScreen(screen.order)
        Screen.NewPayment -> NewPaymentScreen()
        is Screen.Statement -> StatementScreen(screen.business, screen.buyer)
        Screen.Finance -> FinanceScreen()
        Screen.NewFinancing -> NewFinancingScreen()
        Screen.NewExpense -> NewExpenseScreen()
        Screen.Threads -> ThreadsScreen()
        is Screen.Chat -> ChatScreen(screen.thread)
        Screen.NewThread -> NewThreadScreen()
        is Screen.Call -> CallScreen(screen.call, screen.connection)
        Screen.Dashboard -> DashboardScreen()
        is Screen.Records -> RecordsScreen(screen)
        Screen.Sheets -> SheetsScreen()
        is Screen.Dataset -> DatasetScreen(screen.id)
        Screen.Safety -> SafetyScreen()
        is Screen.Inspect -> InspectScreen(screen.draft)
        is Screen.Inspection -> InspectionScreen(screen.id)
        is Screen.Hazards -> HazardsScreen(screen.filter)
        is Screen.Hazard -> HazardScreen(screen.id)
        is Screen.ReportHazard -> ReportHazardScreen(screen.business, screen.equipment)
        Screen.Attention -> AttentionScreen()
        is Screen.EquipmentDetail -> EquipmentScreen(screen.id)
    }
}

// ---------------------------------------------------------------- home

private data class Tile(val title: String, val icon: ImageVector, val screen: Screen, val badge: Int = 0, val note: String? = null)

private fun tilesFor(me: Me, unreadInbox: Int, unreadChats: Int, unsent: Int): List<Tile> {
    val t = mutableListOf<Tile>()
    if (me.canAny(Cap.DASHBOARD_FINANCE, Cap.DASHBOARD_SALES)) {
        t += Tile(if (me.isMainBoss) "Company dashboard" else "Dashboard", Icons.Filled.Star, Screen.Dashboard)
    }
    if (me.isCustomer) {
        t += Tile("Catalogue", Icons.Filled.ShoppingCart, Screen.Catalog, note = "Browse and order")
        t += Tile("My orders", Icons.AutoMirrored.Filled.List, Screen.Orders())
        t += Tile("Invoices & statement", Icons.Filled.Info, Screen.Invoices)
        t += Tile("Meetings", Icons.Filled.DateRange, Screen.Meetings)
    } else {
        if (me.can(Cap.ORDERS_VIEW)) t += Tile("Orders", Icons.AutoMirrored.Filled.List, Screen.Orders())
        if (me.can(Cap.ORDERS_DECIDE)) t += Tile("Orders to decide", Icons.Filled.Warning, Screen.Orders(awaiting = true))
        if (me.can(Cap.CRM)) {
            t += Tile("Buyers", Icons.Filled.Face, Screen.Buyers)
            t += Tile("Meetings", Icons.Filled.DateRange, Screen.Meetings)
        }
        if (me.can(Cap.CATALOG_MANAGE) || me.can(Cap.ORDERS_VIEW)) t += Tile("Catalogue", Icons.Filled.ShoppingCart, Screen.Catalog)
        if (me.can(Cap.PRODUCTION_VIEW)) t += Tile("Production", Icons.Filled.Build, Screen.Jobs)
        if (me.canAny(Cap.STOCK, Cap.PURCHASING)) t += Tile("Stock & purchasing", Icons.Filled.Home, Screen.Supply)
        if (me.can(Cap.SALES_VIEW)) t += Tile("Invoices & payments", Icons.Filled.Info, Screen.Invoices)
        if (me.can(Cap.FINANCE_VIEW)) t += Tile("Cashbook & expenses", Icons.Filled.Lock, Screen.Finance)
        if (me.can(Cap.SHEETS)) t += Tile("Excel sheets", Icons.AutoMirrored.Filled.List, Screen.Sheets)
    }
    t += Tile("Messages", Icons.Filled.Email, Screen.Threads, badge = unreadChats)
    t += Tile("Inbox", Icons.Filled.Notifications, Screen.Inbox, badge = unreadInbox)
    if (!me.isCustomer && me.canAny(Cap.SAFETY_VIEW, Cap.SAFETY_INSPECT, Cap.SAFETY_REPORT)) t += Tile("Safety", Icons.Filled.Warning, Screen.Safety)
    if (me.can(Cap.STAFF_MANAGE)) t += Tile("Staff & roles", Icons.Filled.Person, Screen.Staff)
    if (me.isMainBoss) t += Tile("Businesses", Icons.Filled.Settings, Screen.Businesses)
    if (me.can(Cap.AUDIT_VIEW)) t += Tile("Audit log", Icons.Filled.Lock, Screen.Audit)
    if (unsent > 0) t += Tile("Not sent yet", Icons.Filled.Refresh, Screen.Outbox, badge = unsent)
    return t
}

@Composable
fun HomeScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val inbox by graph.unreadInbox.collectAsState()
    val chats by graph.unreadChats.collectAsState()
    val unsent by (graph.account?.db?.outbox()?.count() ?: emptyFlow()).collectAsState(0)
    val connection by graph.socket.connected.collectAsState()
    LaunchedEffect(Unit) { graph.refreshCounts() }
    Page(
        title = me.companyName.ifEmpty { "SafeStitch" },
        subtitle = "${me.name} · ${me.roleLabel}",
        actions = { IconButton(onClick = { nav.go(Screen.Account) }) { Icon(Icons.Filled.AccountCircle, "Account") } },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(padding),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (me.isCustomer) Note("Buying as ${me.buyerName}. You can order from every business of ${me.companyName}.")
                    else Note(me.businesses.joinToString(" · ") { b -> b.code + " " + b.roles.joinToString("/") { Me.roleName(it) } })
                    if (connection != EventSocket.Connection.ONLINE) {
                        Note(
                            if (connection == EventSocket.Connection.CONNECTING) "Connecting for live updates…"
                            else "Offline: changes you make are kept and sent when the connection returns.",
                            tone = StatusColors.warn,
                        )
                    }
                }
            }
            items(tilesFor(me, inbox, chats, unsent)) { tile ->
                Card(
                    Modifier.fillMaxWidth().aspectRatio(1.5f).clickable { nav.go(tile.screen) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Box(Modifier.fillMaxWidth().padding(12.dp)) {
                        Column {
                            Icon(tile.icon, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.padding(top = 6.dp))
                            Text(tile.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            tile.note?.let { Note(it) }
                        }
                        Box(Modifier.align(Alignment.TopEnd)) { CountBadge(tile.badge) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- account

@Composable
fun AccountScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    val unsent by (graph.account?.db?.outbox()?.count() ?: emptyFlow()).collectAsState(0)
    Page("Account") { padding ->
        Body(padding) {
            SectionCard(me.name) {
                KV("Username", me.username)
                KV("Role", me.roleLabel)
                KV("Company", me.companyName)
                KV("Currency and time zone", "${me.currency} · ${me.timezone}")
                KV("Server", graph.session.serverUrl)
            }
            if (!me.isCustomer) SectionCard("Businesses") {
                me.businesses.forEach { b -> KV(b.label, b.roles.joinToString(", ") { Me.roleName(it) }) }
            }
            OutlinedButton(onClick = { nav.go(Screen.ChangePassword) }, Modifier.fillMaxWidth()) { Text("Change password") }
            OutlinedButton(onClick = { nav.go(Screen.NotificationPrefs) }, Modifier.fillMaxWidth()) { Text("Notification settings") }
            OutlinedButton(onClick = { nav.go(Screen.Outbox) }, Modifier.fillMaxWidth()) { Text(if (unsent > 0) "Not sent yet ($unsent)" else "Nothing waiting to be sent") }
            Heading("Sign out")
            Note("Your drafts and unsent items stay on this phone for your account only. Choose the second option on a shared phone you will not use again.")
            OutlinedButton(onClick = { confirm = false }, Modifier.fillMaxWidth()) { Text("Sign out") }
            OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth()) { Text("Sign out and remove my data from this phone") }
        }
    }
    confirm?.let { wipe ->
        ConfirmDialog(
            title = if (wipe) "Remove your data from this phone?" else "Sign out?",
            text = if (wipe && unsent > 0) "$unsent items have not reached the server yet and will be lost." else if (wipe) "Drafts and photos kept for your account on this phone will be deleted." else "You can sign in again at any time.",
            confirm = if (wipe) "Remove and sign out" else "Sign out",
            danger = wipe,
            onConfirm = { scope.launch { graph.signOut(wipe) } },
            onDismiss = { confirm = null },
        )
    }
}

/** Requests still waiting for the server: their state, why one was refused, retry or discard. */
@Composable
fun OutboxScreen() {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val items by (graph.account?.db?.outbox()?.observeAll() ?: emptyFlow()).collectAsState(emptyList())
    Page("Not sent yet", actions = { IconButton(onClick = { graph.outbox.schedule() }) { Icon(Icons.Filled.Refresh, "Send now") } }) { padding ->
        ListBody(padding) {
            if (items.isEmpty()) item { EmptyState("Everything has reached the server.") }
            items(items, key = { it.id }) { item ->
                SectionCard(item.label) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(item.state, if (item.state == OutboxItem.FAILED) "Refused" else "Waiting")
                        Spacer(Modifier.width(8.dp))
                        Note("Tries: ${item.attempts}")
                    }
                    item.lastError?.let { Note(it, tone = if (item.state == OutboxItem.FAILED) StatusColors.bad else StatusColors.warn) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { scope.launch { graph.outbox.retry(item.id) } }) { Text("Try again") }
                        TextButton(onClick = { scope.launch { graph.outbox.discard(item.id) } }) { Text("Discard") }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- calls

@Composable
private fun IncomingCall(call: kotlinx.serialization.json.JsonObject) {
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
