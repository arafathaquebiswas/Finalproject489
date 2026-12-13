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
// HOME START
// Home screen and the tiles each role sees.
// ========================================================================

private data class Tile(val title: String, val icon: ImageVector, val screen: Screen, val badge: Int = 0, val note: String? = null)

// ---------- Home tiles per role start ----------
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

// ---------- Home screen start ----------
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

// ========================================================================
// HOME END
// ========================================================================
