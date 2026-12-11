package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.safestitch.business.data.AppJson
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.data.strings
import com.safestitch.business.data.validMoney
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.math.BigDecimal

// ---------------------------------------------------------------- catalogue

@Composable
fun CatalogScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var q by rememberSaveable { mutableStateOf("") }
    val list = rememberLoad(business, q) { graph.api.get("catalog/", mapOf("business" to business, "q" to q)).asObjs() }
    val businesses = rememberLoad(me.isCustomer) { if (me.isCustomer) graph.api.get("businesses/").asObjs() else emptyList() }
    Page(
        "Catalogue",
        fab = {
            if (me.can(Cap.CATALOG_MANAGE)) ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewGarment) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New style") })
            else if (me.isCustomer) ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewOrder(business)) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New order") })
        },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(null, business, { business = it }) }
            item { Field(q, { q = it }, "Search style or name") }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No styles in the catalogue yet.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { g ->
                val bizName = me.biz(g.int("business"))?.code ?: businesses.data?.firstOrNull { it.int("id") == g.int("business") }?.str("code") ?: ""
                ListRow(
                    "${g.str("style_code")} · ${g.str("name")}",
                    "$bizName · from ${Fmt.money(g.str("base_price"))}" +
                        (if (g.strings("colours").isNotEmpty()) " · ${g.strings("colours").joinToString("/")}" else "") +
                        (if (g.strings("sizes").isNotEmpty()) " · ${g.strings("sizes").joinToString("/")}" else ""),
                    trailing = { if (!g.bool("is_active")) StatusChip("INACTIVE", "Hidden") },
                    onClick = { nav.go(Screen.Garment(g.int("id"))) },
                )
            }
        }
    }
}

@Composable
fun GarmentScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val garment = rememberLoad(id) { graph.api.get("catalog/$id/").asObj() }
    var price by rememberSaveable { mutableStateOf("") }
    Page("Style") { padding ->
        Body(padding) {
            LoadBox(garment) { g ->
                val manage = me.can(Cap.CATALOG_MANAGE, g.int("business"))
                SectionCard("${g.str("style_code")} · ${g.str("name")}") {
                    KV("Category", g.str("category").ifEmpty { "—" })
                    KV("Base price per piece", Fmt.money(g.str("base_price")))
                    KV("Colours", g.strings("colours").joinToString(", ").ifEmpty { "Any" })
                    KV("Sizes", g.strings("sizes").joinToString(", ").ifEmpty { "Any" })
                    if (g.str("description").isNotEmpty()) Text(g.str("description"))
                    FileLink(g.objOrNull("image"), "View photo")
                }
                if (me.isCustomer) ActionButton("Order this style", action, Modifier.fillMaxWidth()) { nav.go(Screen.NewOrder(g.int("business"), id)) }
                if (manage) SectionCard("Manage") {
                    Field(price, { price = it }, "New base price", keyboard = KeyboardType.Decimal, error = if (price.isNotEmpty() && !validMoney(price)) "Up to two decimals, more than zero" else null)
                    ActionButton("Save price", action, enabled = validMoney(price)) {
                        action.run("Saved") { graph.api.patch("catalog/$id/", body("base_price" to price)); price = ""; garment.reload() }
                    }
                    SwitchRow("Shown to buyers", g.bool("is_active"), { v -> action.run { graph.api.patch("catalog/$id/", body("is_active" to v)); garment.reload() } })
                }
            }
        }
    }
}

/** Uploads a private file for a purpose and returns its id. */
suspend fun uploadFile(graph: com.safestitch.business.AppGraph, file: File, name: String, mime: String, purpose: String, business: Int?, clientRef: String): String =
    graph.api.upload("files/", file, name, mime, mapOf("purpose" to purpose, "business" to business, "client_ref" to clientRef)).asObj().str("id")

@Composable
fun NewGarmentScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var style by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var sizes by rememberSaveable { mutableStateOf("S, M, L, XL") }
    var colours by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val take = rememberTakePhoto { photo = it.path }
    val pick = rememberPickPhoto { photo = it.path }
    fun split(s: String) = s.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    Page("New style") { padding ->
        Body(padding) {
            BusinessPicker(Cap.CATALOG_MANAGE, business, { business = it }, allowAll = false)
            Field(style, { style = it.trim() }, "Style code", error = action.field("style_code"))
            Field(name, { name = it }, "Name", error = action.field("name"))
            Field(category, { category = it }, "Category (polo, denim, jacket…)")
            Field(description, { description = it }, "Description", singleLine = false)
            Field(sizes, { sizes = it }, "Sizes, separated by commas", error = action.field("sizes"))
            Field(colours, { colours = it }, "Colours, separated by commas", error = action.field("colours"))
            Field(price, { price = it }, "Base price per piece (${Fmt.currency})", keyboard = KeyboardType.Decimal, error = action.field("base_price"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = take) { Text("Take photo") }
                OutlinedButton(onClick = pick) { Text("Choose photo") }
            }
            photo?.let { Note("Photo attached: ${File(it).name}") }
            ActionButton("Add to catalogue", action, Modifier.fillMaxWidth(), enabled = business != null && style.isNotBlank() && name.isNotBlank() && validMoney(price)) {
                action.run {
                    val image = photo?.let { uploadFile(graph, File(it), "$style.jpg", "image/jpeg", "CATALOG", business, "$key:img") }
                    val g = graph.api.post(
                        "catalog/",
                        body("business" to business, "style_code" to style, "name" to name, "category" to category, "description" to description,
                            "sizes" to split(sizes), "colours" to split(colours), "base_price" to price, "image" to image),
                    ).asObj()
                    nav.replace(Screen.Garment(g.int("id")))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- placing an order (customer)

@Serializable
data class LineDraft(val garment: Int, val colour: String = "", val size: String = "", val quantity: String = "", val price: String = "")

private val lineList = ListSerializer(LineDraft.serializer())

@Composable
fun NewOrderScreen(screen: Screen.NewOrder) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    val clientRef = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf(screen.business) }
    var linesJson by rememberSaveable { mutableStateOf("[]") }
    var delivery by rememberSaveable { mutableStateOf(Fmt.today().plusDays(45).toString()) }
    var spec by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var sample by rememberSaveable { mutableStateOf<String?>(null) }
    var sampleName by rememberSaveable { mutableStateOf("") }
    val lines = AppJson.decodeFromString(lineList, linesJson)
    fun setLines(l: List<LineDraft>) { linesJson = AppJson.encodeToString(lineList, l) }
    val catalog = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("catalog/", mapOf("business" to business, "active" to 1)).asObjs() }
    val garments = catalog.data ?: emptyList()
    if (screen.garment != null && lines.isEmpty() && garments.any { it.int("id") == screen.garment }) {
        val g = garments.first { it.int("id") == screen.garment }
        setLines(listOf(LineDraft(g.int("id"), g.strings("colours").firstOrNull() ?: "", g.strings("sizes").firstOrNull() ?: "", "", g.str("base_price"))))
    }
    val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        val dir = graph.account?.dir
        if (uri != null && dir != null) scope.launch {
            sampleName = displayName(context, uri)
            sample = copyIn(context, uri, File(dir, "sample-$clientRef")).path
        }
    }
    val total = lines.sumOf { l -> (l.quantity.toBigDecimalOrNull() ?: BigDecimal.ZERO) * (l.price.toBigDecimalOrNull() ?: BigDecimal.ZERO) }
    val pieces = lines.sumOf { it.quantity.toIntOrNull() ?: 0 }
    val valid = business != null && lines.isNotEmpty() && Fmt.parseDate(delivery) != null &&
        lines.all { (it.quantity.toIntOrNull() ?: 0) > 0 && validMoney(it.price) }

    Page("New order") { padding ->
        Body(padding) {
            BusinessPicker(null, business, { if (it != business) { business = it; setLines(emptyList()) } }, allowAll = false)
            LoadBox(catalog) { list -> if (list.isEmpty()) EmptyState("This business has no styles to order yet.") }
            lines.forEachIndexed { i, l ->
                val g = garments.firstOrNull { it.int("id") == l.garment }
                SectionCard("Line ${i + 1}") {
                    Dropdown("Style", garments, g, { "${it.str("style_code")} · ${it.str("name")}" }, { ng ->
                        setLines(lines.toMutableList().also { it[i] = LineDraft(ng.int("id"), ng.strings("colours").firstOrNull() ?: "", ng.strings("sizes").firstOrNull() ?: "", l.quantity, ng.str("base_price")) })
                    })
                    if (g != null && g.strings("colours").isNotEmpty()) Choice(g.strings("colours").map { it to it }, l.colour) { c -> setLines(lines.toMutableList().also { it[i] = l.copy(colour = c) }) }
                    if (g != null && g.strings("sizes").isNotEmpty()) Choice(g.strings("sizes").map { it to it }, l.size) { s -> setLines(lines.toMutableList().also { it[i] = l.copy(size = s) }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(l.quantity, { q -> setLines(lines.toMutableList().also { it[i] = l.copy(quantity = q.filter(Char::isDigit)) }) }, "Pieces", Modifier.weight(1f), keyboard = KeyboardType.Number)
                        Field(l.price, { p -> setLines(lines.toMutableList().also { it[i] = l.copy(price = p) }) }, "Price per piece", Modifier.weight(1f), keyboard = KeyboardType.Decimal,
                            error = if (l.price.isNotEmpty() && !validMoney(l.price)) "Invalid" else null)
                    }
                    TextButton(onClick = { setLines(lines.filterIndexed { j, _ -> j != i }) }) { Text("Remove line") }
                }
            }
            OutlinedButton(enabled = garments.isNotEmpty(), onClick = {
                val g = garments.first()
                setLines(lines + LineDraft(g.int("id"), g.strings("colours").firstOrNull() ?: "", g.strings("sizes").firstOrNull() ?: "", "", g.str("base_price")))
            }) { Text("Add a line") }
            action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
            KV("Total", "${Fmt.pieces(pieces)} · ${Fmt.money(total.toPlainString())}", strong = true)
            DateField(delivery, { delivery = it }, "Delivery date", error = action.field("delivery_date"))
            Field(spec, { spec = it }, "Specification (fabric, GSM, labels, packing…)", singleLine = false)
            Field(note, { note = it }, "Note to the seller", singleLine = false)
            OutlinedButton(onClick = { pickFile.launch("*/*") }) { Text(if (sample == null) "Attach a sample or tech pack" else "Change attachment") }
            if (sample != null) Note("Attached: $sampleName")
            Note("The seller confirms, rejects or proposes new terms. Nothing is final until a seller confirms.")
            ActionButton("Place order", action, Modifier.fillMaxWidth(), enabled = valid) {
                action.run {
                    val sampleId = sample?.let { path ->
                        val mime = context.contentResolver.getType(android.net.Uri.fromFile(File(path))) ?: guessMime(sampleName)
                        uploadFile(graph, File(path), sampleName.ifBlank { "sample" }, mime, "ORDER", business, "$clientRef:sample")
                    }
                    val o = graph.api.post(
                        "orders/",
                        body(
                            "business" to business, "client_ref" to clientRef, "delivery_date" to delivery, "specification" to spec, "note" to note,
                            "sample_file" to sampleId,
                            "lines" to lines.map { mapOf("garment" to it.garment, "colour" to it.colour, "size" to it.size, "quantity" to it.quantity.toInt(), "unit_price" to it.price) },
                        ),
                    ).asObj()
                    nav.replace(Screen.Order(o.int("id")))
                }
            }
        }
    }
}

fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    else -> "application/octet-stream"
}

// ---------------------------------------------------------------- orders list

@Composable
fun OrdersScreen(awaiting: Boolean) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var status by rememberSaveable { mutableStateOf(if (awaiting) "PENDING" else "") }
    var q by rememberSaveable { mutableStateOf("") }
    val list = rememberLoad(business, status, q) { graph.api.get("orders/", mapOf("business" to business, "status" to status, "q" to q)).asObjs() }
    ReloadOn(list, "order.updated")
    val filters = listOf("" to "All", "PENDING" to "Waiting for seller", "AWAITING_BUYER" to "Waiting for buyer", "CONFIRMED" to "Confirmed", "REJECTED,CANCELLED" to "Closed")
    Page(
        if (me.isCustomer) "My orders" else "Orders",
        fab = { if (me.isCustomer) ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewOrder()) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New order") }) },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(if (me.isCustomer) null else Cap.ORDERS_VIEW, business, { business = it }) }
            item { Choice(filters, status) { status = it } }
            item { Field(q, { q = it }, "Search order number or buyer") }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No orders.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { o ->
                ListRow(
                    "${o.str("number")} · ${if (me.isCustomer) o.obj("business").str("name") else o.obj("buyer").str("name")}",
                    "${Fmt.pieces(o.int("total_quantity"))} · ${Fmt.money(o.strOrNull("total_value"), o.str("currency"))} · deliver ${Fmt.date(o.strOrNull("delivery_date"))}" +
                        " · rev ${o.int("current_revision")}",
                    trailing = { StatusChip(o.str("status"), o.str("status_label")) },
                    onClick = { nav.go(Screen.Order(o.int("id"))) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- order detail

@Composable
fun OrderScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val order = rememberLoad(id) { graph.api.get("orders/$id/").asObj() }
    ReloadOn(order, "order.updated", "job.updated") { it.int("id") == id || it.obj("order").int("id") == id || it.int("order") == id }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    Page("Order") { padding ->
        Body(padding) {
            LoadBox(order) { o ->
                val currency = o.str("currency")
                val business = o.obj("business").int("id")
                val revisions = o.objs("revisions")
                val current = revisions.firstOrNull { it.int("number") == o.int("current_revision") }
                fun act(path: String, payload: Map<String, Any?>, done: String) = action.run(done) {
                    graph.api.post("orders/$id/$path/", com.safestitch.business.data.toJson(payload))
                    order.reload()
                }
                SectionCard("${o.str("number")} · ${o.obj("buyer").str("name")}") {
                    Row(verticalAlignment = Alignment.CenterVertically) { StatusChip(o.str("status"), o.str("status_label")) }
                    KV("Business", o.obj("business").str("name"))
                    KV("Pieces", Fmt.pieces(o.int("total_quantity")))
                    KV("Value", Fmt.money(o.strOrNull("total_value"), currency), strong = true)
                    KV("Delivery date", Fmt.date(o.strOrNull("delivery_date")))
                    KV("Placed", "${Fmt.dateTime(o.str("created_at"))} by ${o.person("created_by")}")
                    o.strOrNull("confirmed_at")?.let { KV("Confirmed", Fmt.dateTime(it)) }
                }
                if (action.status == 409) Note("${action.error} The order has been refreshed below.", tone = StatusColors.bad)
                current?.let { rev ->
                    SectionCard("Revision ${rev.int("number")} · ${Fmt.label(rev.str("side"))} · ${rev.str("status_label")}") {
                        rev.objs("lines").forEach { l ->
                            KV("${l.str("style_code")} ${l.str("colour")} ${l.str("size")}", "${l.int("quantity")} × ${Fmt.plainMoney(l.str("unit_price"))} = ${Fmt.plainMoney(l.str("amount"))}")
                        }
                        HorizontalDivider()
                        KV("Total", "${Fmt.pieces(rev.int("total_quantity"))} · ${Fmt.money(rev.str("total_value"), currency)}", strong = true)
                        KV("Delivery", Fmt.date(rev.strOrNull("delivery_date")))
                        if (rev.str("specification").isNotEmpty()) Note("Specification: ${rev.str("specification")}")
                        if (rev.str("note").isNotEmpty()) Note("Note: ${rev.str("note")}")
                        FileLink(rev.objOrNull("sample_file"))
                        Note("Proposed by ${rev.person("proposed_by")} on ${Fmt.dateTime(rev.str("created_at"))}")
                        rev.objOrNull("decided_by")?.let { Note("Decided by ${rev.person("decided_by")} on ${Fmt.dateTime(rev.str("decided_at"))}. ${rev.str("decision_reason")}") }
                    }
                    if (o.bool("can_decide")) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Confirm", action, Modifier.weight(1f)) { act("decide", mapOf("decision" to "confirm", "revision" to rev.int("number"), "key" to "$key-c${rev.int("number")}"), "Order confirmed") }
                        OutlinedButton(onClick = { dialog = "reject" }, Modifier.weight(1f)) { Text("Reject") }
                        OutlinedButton(onClick = { nav.go(Screen.ReviseOrder(id, counter = false)) }, Modifier.weight(1f)) { Text("Change terms") }
                    }
                    if (o.bool("can_respond")) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Agree", action, Modifier.weight(1f)) { act("respond", mapOf("response" to "accept", "revision" to rev.int("number"), "key" to "$key-a${rev.int("number")}"), "You agreed; the seller will confirm") }
                        OutlinedButton(onClick = { dialog = "decline" }, Modifier.weight(1f)) { Text("Decline") }
                        OutlinedButton(onClick = { nav.go(Screen.ReviseOrder(id, counter = true)) }, Modifier.weight(1f)) { Text("Counter") }
                    }
                    if (o.bool("can_cancel")) OutlinedButton(onClick = { dialog = "cancel" }, Modifier.fillMaxWidth()) { Text("Cancel order") }
                    when (dialog) {
                        "reject" -> InputDialog("Reject revision ${rev.int("number")}", "Reason for the buyer", { act("decide", mapOf("decision" to "reject", "revision" to rev.int("number"), "reason" to it, "key" to "$key-r${rev.int("number")}"), "Order rejected") }, { dialog = null })
                        "decline" -> InputDialog("Decline the new terms", "Reason (optional)", { act("respond", mapOf("response" to "decline", "revision" to rev.int("number"), "reason" to it, "key" to "$key-d${rev.int("number")}"), "Declined") }, { dialog = null }, required = false)
                        "cancel" -> InputDialog("Cancel the order", "Reason (optional)", { act("cancel", mapOf("reason" to it), "Order cancelled") }, { dialog = null }, required = false)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        action.run { nav.go(Screen.Chat(graph.api.post("orders/$id/thread/").asObj().int("id").toLong())) }
                    }, Modifier.weight(1f)) { Text("Message") }
                    if (me.isCustomer) OutlinedButton(onClick = { nav.go(Screen.NewMeeting(business = business, order = id)) }, Modifier.weight(1f)) { Text("Request meeting") }
                }
                o.objOrNull("delivery")?.let { DeliveryCard(o, it) }
                o.objOrNull("sales")?.let { SalesCard(o, it) }
                o.objOrNull("profitability")?.let { ProfitCard(it) }
                if (o.objs("notes").isNotEmpty()) SectionCard("Seller notes") {
                    o.objs("notes").forEach { n -> Note("${Fmt.dateTime(n.str("created_at"))} · ${n.person("author")}"); Text(n.str("body")) }
                }
                TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "Hide history" else "Show history (${Fmt.count(revisions.size, "revision")})") }
                if (showHistory) {
                    revisions.reversed().forEach { r ->
                        SectionCard("Revision ${r.int("number")} · ${r.str("status_label")}") {
                            KV("Total", "${Fmt.pieces(r.int("total_quantity"))} · ${Fmt.money(r.str("total_value"), currency)}")
                            KV("Delivery", Fmt.date(r.strOrNull("delivery_date")))
                            if (r.str("note").isNotEmpty()) Note(r.str("note"))
                        }
                    }
                    o.objs("events").forEach { e -> Note("${Fmt.dateTime(e.str("created_at"))} · ${e.person("actor")} · ${e.str("message")}") }
                }
            }
        }
    }
}

@Composable
private fun DeliveryCard(o: JsonObject, d: JsonObject) {
    val nav = LocalNav.current
    val me = currentMe()
    val business = o.obj("business").int("id")
    val t = d.obj("totals")
    SectionCard("Production and delivery") {
        KV("Ordered", Fmt.pieces(t.int("ordered")))
        KV("Dispatched", Fmt.pieces(t.int("dispatched")))
        KV("Returned", Fmt.pieces(t.int("returned")))
        KV("Delivered (net)", Fmt.pieces(t.int("delivered")))
        KV("Still to deliver", Fmt.pieces(t.int("pending")), strong = true)
        d.objs("lines").forEach { l ->
            val stages = l.objOrNull("stages")
            Note("${l.str("label")}: ${l.int("delivered")}/${l.int("ordered")} delivered" +
                (stages?.let { s -> " · cut ${s.int("CUTTING")}, sewn ${s.int("SEWING")}, finished ${s.int("FINISHING")}, packed ${s.int("PACKING")}" } ?: ""))
        }
        d.objs("shipments").forEach { s -> Note("Shipment ${s.str("number")} · ${Fmt.date(s.str("dispatched_on"))} · ${Fmt.pieces(s.int("pieces"))} ${s.str("carrier")} ${s.str("tracking")}".trim()) }
        d.objs("returns").forEach { r -> Note("Return ${r.str("number")} · ${Fmt.date(r.str("returned_on"))} · ${Fmt.pieces(r.int("pieces"))} · ${r.str("reason")}") }
        d.objOrNull("job")?.let { j -> OutlinedButton(onClick = { nav.go(Screen.Job(j.int("id"))) }) { Text("Production job ${j.str("number")}") } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (me.can(Cap.PRODUCTION_MANAGE, business)) OutlinedButton(onClick = { nav.go(Screen.Dispatch(o.int("id"))) }) { Text("Dispatch") }
            if (t.int("delivered") > 0 && (me.can(Cap.SALES_MANAGE, business) || me.can(Cap.PRODUCTION_MANAGE, business))) OutlinedButton(onClick = { nav.go(Screen.SalesReturn(o.int("id"))) }) { Text("Record return") }
        }
    }
}

@Composable
private fun SalesCard(o: JsonObject, s: JsonObject) {
    val nav = LocalNav.current
    val me = currentMe()
    val c = s.str("currency")
    SectionCard("Invoicing and payment") {
        KV("Delivered, not yet invoiced", Fmt.pieces(s.int("invoiceable_quantity")))
        KV("Invoiced (net of credit notes)", Fmt.money(s.str("net_invoiced_value"), c))
        KV("Paid", Fmt.money(s.str("paid"), c))
        KV("Balance due", Fmt.money(s.str("balance"), c), strong = true)
        s.objs("invoices").forEach { inv ->
            ListRow("${inv.str("number")} · ${Fmt.money(inv.str("total"), c)}", "Due ${Fmt.date(inv.str("due_date"))} · balance ${Fmt.money(inv.str("balance"), c)}",
                trailing = { StatusChip(inv.str("status")) }, onClick = { nav.go(Screen.Invoice(inv.int("id"))) })
        }
        if (s.int("invoiceable_quantity") > 0 && me.can(Cap.SALES_MANAGE, o.obj("business").int("id"))) {
            OutlinedButton(onClick = { nav.go(Screen.NewInvoice(o.int("id"))) }) { Text("Invoice delivered pieces") }
        }
    }
}

@Composable
private fun ProfitCard(p: JsonObject) {
    val c = p.str("currency")
    SectionCard("Profitability") {
        if (p.str("cost_status") == "MISSING") Note("Cost data is missing for this order, so its profit is not calculated (it is not zero). Record supplier bills and material issues or direct costs.", tone = StatusColors.bad)
        KV("Order value", Fmt.money(p.str("order_value"), c))
        KV("Materials issued", Fmt.money(p.str("materials_cost"), c))
        KV("Direct costs", Fmt.money(p.str("direct_cost"), c))
        KV("Total order cost", Fmt.money(p.str("total_cost"), c))
        KV("Cost per piece", p.strOrNull("cost_per_piece")?.let { "$c ${Fmt.qty(it)}" } ?: "—")
        KV("Pieces sold (net)", Fmt.pieces(p.int("pieces_sold")))
        KV("Net sales", Fmt.money(p.str("net_sales"), c))
        KV("Cost of pieces sold", Fmt.money(p.strOrNull("cost_of_pieces_sold"), c))
        KV("Gross profit", Fmt.money(p.strOrNull("gross_profit"), c), strong = true)
        Note("Method: ${p.str("method")}")
    }
}

/** Seller proposes new terms, or the buyer counters them. */
@Composable
fun ReviseOrderScreen(id: Int, counter: Boolean) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val order = rememberLoad(id) { graph.api.get("orders/$id/").asObj() }
    var linesJson by rememberSaveable { mutableStateOf<String?>(null) }
    var delivery by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    Page(if (counter) "Counter-offer" else "Change terms") { padding ->
        Body(padding) {
            LoadBox(order) { o ->
                val rev = o.objs("revisions").first { it.int("number") == o.int("current_revision") }
                if (linesJson == null) {
                    linesJson = AppJson.encodeToString(lineList, rev.objs("lines").map { LineDraft(it.int("garment"), it.str("colour"), it.str("size"), it.int("quantity").toString(), it.str("unit_price")) })
                    delivery = rev.str("delivery_date")
                }
                val lines = AppJson.decodeFromString(lineList, linesJson ?: "[]")
                fun set(l: List<LineDraft>) { linesJson = AppJson.encodeToString(lineList, l) }
                Note("Revision ${rev.int("number")} becomes revision ${rev.int("number") + 1}. " +
                    if (counter) "The seller then confirms or proposes again." else "The buyer must agree before you can confirm it.")
                lines.forEachIndexed { i, l ->
                    val label = rev.objs("lines").firstOrNull { it.int("garment") == l.garment && it.str("colour") == l.colour && it.str("size") == l.size }
                        ?.let { "${it.str("style_code")} ${it.str("colour")} ${it.str("size")}" } ?: "Line ${i + 1}"
                    SectionCard(label) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Field(l.quantity, { q -> set(lines.toMutableList().also { it[i] = l.copy(quantity = q.filter(Char::isDigit)) }) }, "Pieces", Modifier.weight(1f), keyboard = KeyboardType.Number)
                            Field(l.price, { p -> set(lines.toMutableList().also { it[i] = l.copy(price = p) }) }, "Price", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                            IconButton(onClick = { set(lines.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Filled.Delete, "Remove line") }
                        }
                    }
                }
                DateField(delivery, { delivery = it }, "Delivery date")
                Field(note, { note = it }, if (counter) "Message to the seller" else "Explain the change to the buyer", singleLine = false, error = action.field("note"))
                action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
                ActionButton(if (counter) "Send counter-offer" else "Send to buyer", action, Modifier.fillMaxWidth(),
                    enabled = lines.isNotEmpty() && lines.all { (it.quantity.toIntOrNull() ?: 0) > 0 && validMoney(it.price) } && (counter || note.isNotBlank())) {
                    action.run("Sent") {
                        val payload = mutableMapOf<String, Any?>(
                            "revision" to rev.int("number"), "key" to key, "delivery_date" to delivery, "note" to note,
                            "lines" to lines.map { mapOf("garment" to it.garment, "colour" to it.colour, "size" to it.size, "quantity" to it.quantity.toInt(), "unit_price" to it.price) },
                        )
                        if (counter) payload["response"] = "counter"
                        graph.api.post("orders/$id/${if (counter) "respond" else "propose"}/", com.safestitch.business.data.toJson(payload))
                        nav.back()
                    }
                }
            }
        }
    }
}

@Composable
fun MoneyLine(label: String, value: String?, currency: String? = null) =
    KV(label, Fmt.money(value, currency))

@Composable
fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
