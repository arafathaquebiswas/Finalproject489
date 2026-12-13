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

// ========================================================================
// NAVIGATION START
// The list of all screens and moving from one screen to another.
// ========================================================================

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

// ---------- App root (sign in or home) start ----------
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

// ---------- Open a screen from a notification start ----------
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

// ---------- Screen list (which file opens which screen) start ----------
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

// ========================================================================
// NAVIGATION END
// ========================================================================
