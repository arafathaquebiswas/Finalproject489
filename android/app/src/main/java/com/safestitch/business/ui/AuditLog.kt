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
// AUDIT LOG START
// Who did what and when.
// ========================================================================

// ---------- Audit log screen start ----------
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

// ========================================================================
// AUDIT LOG END
// ========================================================================
