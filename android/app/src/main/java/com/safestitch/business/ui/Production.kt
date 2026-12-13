package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.safestitch.business.data.AppJson
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.data.validMoney
import com.safestitch.business.data.validQuantity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject

// ========================================================================
// PRODUCTION START
// Production jobs, stages (cutting to packing), dispatch, returns.
// ========================================================================

// ---------- Production list screen start ----------
@Composable
fun JobsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var status by rememberSaveable { mutableStateOf("OPEN,IN_PROGRESS") }
    var mine by rememberSaveable { mutableStateOf(false) }
    val list = rememberLoad(business, status, mine) { graph.api.get("jobs/", mapOf("business" to business, "status" to status, "mine" to if (mine) 1 else null)).asObjs() }
    ReloadOn(list, "job.updated")
    Page("Production") { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.PRODUCTION_VIEW, business, { business = it }) }
            item { Choice(listOf("OPEN,IN_PROGRESS" to "In progress", "COMPLETED" to "Packed", "" to "All"), status) { status = it } }
            item { Choice(listOf(false to "All jobs", true to "Assigned to me"), mine) { mine = it } }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No production jobs.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { j ->
                val packed = j.obj("stages").int("PACKING")
                ListRow(
                    "${j.str("number")} · order ${j.obj("order").str("number")}",
                    "${j.obj("order").str("buyer")} · packed $packed/${j.int("ordered")}" + j.person("assigned_to").let { if (it.isEmpty()) "" else " · $it" },
                    trailing = { StatusChip(j.str("status"), j.str("status_label")) },
                    onClick = { nav.go(Screen.Job(j.int("id"))) },
                )
            }
        }
    }
}

private val stageNames = listOf("CUTTING" to "Cutting", "SEWING" to "Sewing", "FINISHING" to "Finishing", "PACKING" to "Packing")

// ---------- Production job screen (record progress) start ----------
@Composable
fun JobScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val job = rememberLoad(id) { graph.api.get("jobs/$id/").asObj() }
    ReloadOn(job, "job.updated") { it.int("id") == id }
    var line by rememberSaveable { mutableStateOf<Int?>(null) }
    var stage by rememberSaveable { mutableStateOf("CUTTING") }
    var qty by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf(Fmt.newKey()) }
    Page("Production job") { padding ->
        Body(padding) {
            LoadBox(job) { j ->
                val manage = me.can(Cap.PRODUCTION_MANAGE, j.int("business"))
                val team = rememberPeople(j.int("business"), Cap.PRODUCTION_VIEW)
                SectionCard("${j.str("number")} · order ${j.obj("order").str("number")}") {
                    Row { StatusChip(j.str("status"), j.str("status_label")) }
                    KV("Buyer", j.obj("order").str("buyer"))
                    KV("Pieces ordered", Fmt.pieces(j.int("ordered")))
                    stageNames.forEach { (k, label) ->
                        val done = j.obj("stages").int(k)
                        KV(label, "$done / ${j.int("ordered")}")
                        LinearProgressIndicator(progress = { if (j.int("ordered") == 0) 0f else done.toFloat() / j.int("ordered") }, modifier = Modifier.fillMaxWidth())
                    }
                    if (manage) Dropdown("Responsible", team.data ?: emptyList(), team.data?.firstOrNull { it.int("id") == j.obj("assigned_to").int("id") }, { it.str("name").ifEmpty { it.str("username") } }, { p ->
                        action.run("Assigned") { graph.api.post("jobs/$id/assign/", body("user" to p.int("id"))); job.reload() }
                    }) else KV("Responsible", j.person("assigned_to").ifEmpty { "—" })
                }
                SectionCard("Lines") {
                    j.objs("lines").forEach { l ->
                        val s = l.obj("stages")
                        KV(l.str("label"), "${l.int("quantity")} pcs")
                        Note("cut ${s.int("CUTTING")} · sewn ${s.int("SEWING")} · finished ${s.int("FINISHING")} · packed ${s.int("PACKING")}")
                    }
                }
                if (manage && j.str("status") != "CANCELLED") SectionCard("Record progress") {
                    Dropdown("Line", j.objs("lines"), j.objs("lines").firstOrNull { it.int("id") == line }, { it.str("label") }, { line = it.int("id") })
                    Choice(stageNames, stage) { stage = it }
                    Field(qty, { qty = it.filter(Char::isDigit) }, "Pieces completed at this stage", keyboard = KeyboardType.Number, error = action.field("quantity"))
                    Field(note, { note = it }, "Note (optional)")
                    Note("A stage cannot exceed the stage before it; packing adds finished garments to stock.")
                    ActionButton("Save progress", action, enabled = line != null && (qty.toIntOrNull() ?: 0) > 0) {
                        action.run("Progress saved") {
                            graph.api.post("jobs/$id/stages/", body("job_line" to line, "stage" to stage, "quantity" to qty.toInt(), "note" to note, "client_ref" to key))
                            qty = ""; note = ""; key = Fmt.newKey()
                            job.reload()
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (me.can(Cap.STOCK, j.int("business"))) OutlinedButton(onClick = { nav.go(Screen.IssueMaterials(id)) }, Modifier.weight(1f)) { Text("Issue materials") }
                    if (manage) OutlinedButton(onClick = { nav.go(Screen.Dispatch(j.obj("order").int("id"))) }, Modifier.weight(1f)) { Text("Dispatch") }
                }
                if (me.can(Cap.ORDERS_VIEW, j.int("business"))) OutlinedButton(onClick = { nav.go(Screen.Order(j.obj("order").int("id"))) }, Modifier.fillMaxWidth()) { Text("Open the order") }
                SectionCard("Recent entries") {
                    j.objs("entries").take(30).forEach { e -> Note("${Fmt.dateTime(e.str("recorded_at"))} · ${Fmt.label(e.str("stage"))} +${e.int("quantity")} · ${e.person("recorded_by")} ${e.str("note")}".trim()) }
                }
            }
        }
    }
}

// ---------- Dispatch screen start ----------
/** Dispatch packed pieces (partial deliveries allowed). */
@Composable
fun DispatchScreen(orderId: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val delivery = rememberLoad(orderId) { graph.api.get("orders/$orderId/delivery/").asObj() }
    val qty = remember { mutableStateMapOf<Int, String>() }
    var carrier by rememberSaveable { mutableStateOf("") }
    var tracking by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    Page("Dispatch") { padding ->
        Body(padding) {
            LoadBox(delivery) { d ->
                Note("Only packed pieces that are not yet delivered can be dispatched. Leave a line at 0 to send it later.")
                d.objs("lines").forEach { l ->
                    val ready = l.int("ready_to_dispatch").coerceAtLeast(0)
                    SectionCard(l.str("label")) {
                        KV("Ordered / delivered", "${l.int("ordered")} / ${l.int("delivered")}")
                        KV("Packed and ready", "$ready")
                        Field(qty[l.int("order_line")] ?: "", { qty[l.int("order_line")] = it.filter(Char::isDigit) }, "Pieces to dispatch", keyboard = KeyboardType.Number,
                            error = qty[l.int("order_line")]?.toIntOrNull()?.let { if (it > ready) "Only $ready ready" else null })
                    }
                }
                Field(carrier, { carrier = it }, "Carrier")
                Field(tracking, { tracking = it }, "Tracking or challan number")
                DateField(date, { date = it }, "Dispatched on")
                Field(note, { note = it }, "Note")
                action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
                val chosen = qty.filterValues { (it.toIntOrNull() ?: 0) > 0 }
                ActionButton("Record dispatch", action, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()) {
                    action.run("Dispatch recorded") {
                        graph.api.post("orders/$orderId/shipments/", body("lines" to chosen.map { (k, v) -> mapOf("order_line" to k, "quantity" to v.toInt()) },
                            "carrier" to carrier, "tracking" to tracking, "dispatched_on" to date, "note" to note, "client_ref" to key))
                        nav.back()
                    }
                }
            }
        }
    }
}

// ---------- Record a return screen start ----------
@Composable
fun SalesReturnScreen(orderId: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val delivery = rememberLoad(orderId) { graph.api.get("orders/$orderId/delivery/").asObj() }
    val qty = remember { mutableStateMapOf<Int, String>() }
    var reason by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    Page("Record a return") { padding ->
        Body(padding) {
            LoadBox(delivery) { d ->
                Note("Returned pieces go back to finished stock and are owed again on the order. Issue a credit note from the invoice if the buyer was billed.")
                d.objs("lines").filter { it.int("delivered") > 0 }.forEach { l ->
                    SectionCard(l.str("label")) {
                        KV("Delivered", "${l.int("delivered")}")
                        Field(qty[l.int("order_line")] ?: "", { qty[l.int("order_line")] = it.filter(Char::isDigit) }, "Pieces returned", keyboard = KeyboardType.Number)
                    }
                }
                Field(reason, { reason = it }, "Reason", singleLine = false, error = action.field("reason"))
                DateField(date, { date = it }, "Returned on")
                action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
                val chosen = qty.filterValues { (it.toIntOrNull() ?: 0) > 0 }
                ActionButton("Record return", action, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && reason.isNotBlank()) {
                    action.run("Return recorded") {
                        graph.api.post("orders/$orderId/returns/", body("lines" to chosen.map { (k, v) -> mapOf("order_line" to k, "quantity" to v.toInt()) },
                            "reason" to reason, "returned_on" to date, "client_ref" to key))
                        nav.back()
                    }
                }
            }
        }
    }
}

// ========================================================================
// PRODUCTION END
// ========================================================================
