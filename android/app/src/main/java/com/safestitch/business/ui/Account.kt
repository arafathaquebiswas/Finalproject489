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
// ACCOUNT START
// Account page: change password, notification settings, sign out.
// ========================================================================

// ---------- Account screen start ----------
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

// ========================================================================
// ACCOUNT END
// ========================================================================
