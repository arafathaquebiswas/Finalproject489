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

private val unitWords = mapOf("M" to "metres", "KG" to "kg", "PCS" to "pieces")
fun unitWord(unit: String) = unitWords[unit] ?: unit.lowercase()

// ---------------------------------------------------------------- stock and purchasing

@Composable
fun SupplyScreen() {
    val me = currentMe()
    val nav = LocalNav.current
    val tabs = buildList {
        if (me.can(Cap.STOCK) || me.can(Cap.PURCHASING)) add("stock" to "Stock")
        if (me.can(Cap.PURCHASING)) { add("bills" to "Supplier bills"); add("payments" to "Payments") }
        if (me.can(Cap.STOCK)) { add("receipts" to "Goods in"); add("issues" to "Issued to jobs") }
        add("setup" to "Items & suppliers")
    }
    var tab by rememberSaveable { mutableStateOf(tabs.first().first) }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    Page(
        "Stock & purchasing",
        fab = {
            when (tab) {
                "bills" -> ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewBill) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Record bill") })
                "payments" -> ExtendedFloatingActionButton(onClick = { nav.go(Screen.PaySupplier) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Pay supplier") })
                "receipts" -> ExtendedFloatingActionButton(onClick = { nav.go(Screen.Receive) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Receive goods") })
                "issues" -> ExtendedFloatingActionButton(onClick = { nav.go(Screen.IssueMaterials()) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Issue to job") })
            }
        },
    ) { padding ->
        ListBody(padding) {
            item { Choice(tabs, tab) { tab = it } }
            item { BusinessPicker(null, business, { business = it }) }
            when (tab) {
                "stock" -> item { StockTab(business) }
                "bills" -> item { BillsTab(business) }
                "payments" -> item { SimpleList("supplier-payments/", business) { p -> ListRow("${p.obj("supplier").str("name")} · ${Fmt.money(p.str("amount"))}", "${Fmt.date(p.str("paid_on"))} · ${p.str("method")} ${p.str("reference")}".trim()) } }
                "receipts" -> item {
                    SimpleList("goods-receipts/", business) { r ->
                        ListRow("${Fmt.date(r.str("received_on"))} · ${r.str("location")}", (r.strOrNull("supplier")?.let { "From $it · " } ?: "") +
                            r.objs("lines").joinToString("; ") { "${it.str("item")} ${Fmt.qty(it.str("quantity"))} ${unitWord(it.str("unit"))}" })
                    }
                }
                "issues" -> item {
                    SimpleList("material-issues/", business) { i ->
                        ListRow("${i.obj("job").str("number")} (order ${i.obj("job").str("order")}) · ${Fmt.date(i.str("issued_on"))}",
                            i.objs("lines").joinToString("; ") { "${it.str("item")} ${Fmt.qty(it.str("quantity"))} ${unitWord(it.str("unit"))} = ${Fmt.money(it.str("amount"))}" })
                    }
                }
                "setup" -> item { SetupTab(business) }
            }
        }
    }
}

@Composable
private fun SimpleList(path: String, business: Int?, row: @Composable (JsonObject) -> Unit) {
    val graph = LocalGraph.current
    val list = rememberLoad(path, business) { graph.api.get(path, mapOf("business" to business)).asObjs() }
    LoadBox(list) { rows ->
        androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rows.isEmpty()) EmptyState("Nothing recorded yet.")
            rows.forEach { row(it) }
        }
    }
}

@Composable
private fun StockTab(business: Int?) {
    val graph = LocalGraph.current
    var kind by rememberSaveable { mutableStateOf("") }
    var item by rememberSaveable { mutableStateOf<Int?>(null) }
    val list = rememberLoad(business, kind) { graph.api.get("stock/", mapOf("business" to business, "kind" to kind)).asObjs() }
    val moves = rememberLoad(item) { if (item == null) emptyList() else graph.api.get("stock/movements/", mapOf("item" to item)).asObjs() }
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(listOf("" to "All", "FABRIC" to "Fabric", "TRIM" to "Trims", "PACKAGING" to "Packaging", "FINISHED" to "Finished"), kind) { kind = it }
        Note("Metres, kilograms and pieces are kept separately and never added together.")
        LoadBox(list) { rows ->
            if (rows.isEmpty()) EmptyState("No stock recorded.")
            rows.forEach { r ->
                ListRow(
                    "${r.obj("item").str("name")} · ${Fmt.qty(r.str("on_hand"))} ${unitWord(r.str("unit"))}",
                    "${r.obj("item").str("sku")} · ${r.obj("location").str("name")} · ${currentMe().biz(r.int("business"))?.code ?: ""}",
                    onClick = { item = r.obj("item").int("id") },
                )
            }
        }
        if (item != null) SectionCard("Movements") {
            LoadBox(moves) { rows ->
                rows.forEach { m -> Note("${Fmt.dateTime(m.str("created_at"))} · ${m.str("kind_label")} · ${Fmt.qty(m.str("quantity"))} ${unitWord(m.str("unit"))} · ${m.obj("location").str("name")}") }
            }
            TextButton(onClick = { item = null }) { Text("Close") }
        }
    }
}

@Composable
private fun BillsTab(business: Int?) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var open by rememberSaveable { mutableStateOf(true) }
    val list = rememberLoad(business, open) { graph.api.get("supplier-bills/", mapOf("business" to business, "open" to if (open) 1 else null)).asObjs() }
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(listOf(true to "Unpaid", false to "All"), open) { open = it }
        LoadBox(list) { rows ->
            if (rows.isEmpty()) EmptyState("No supplier bills.")
            rows.forEach { b ->
                ListRow("${b.obj("supplier").str("name")} · ${b.str("number")}", "Due ${Fmt.date(b.str("due_date"))} · total ${Fmt.money(b.str("total"))} · owed ${Fmt.money(b.str("balance"))}",
                    trailing = { StatusChip(b.str("status")) }, onClick = { nav.go(Screen.Bill(b.int("id"))) })
            }
        }
    }
}

@Composable
private fun SetupTab(business: Int?) {
    val graph = LocalGraph.current
    val me = currentMe()
    val action = rememberAction()
    val target = business ?: me.businesses.firstOrNull { Cap.STOCK in it.caps || Cap.PURCHASING in it.caps }?.id
    val items = rememberLoad(target) { graph.api.get("items/", mapOf("business" to target)).asObjs() }
    val suppliers = rememberLoad(target) { if (me.can(Cap.PURCHASING, target)) graph.api.get("suppliers/", mapOf("business" to target)).asObjs() else emptyList() }
    val locations = rememberLoad(target) { graph.api.get("locations/", mapOf("business" to target)).asObjs() }
    var sku by rememberSaveable { mutableStateOf("") }
    var itemName by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("FABRIC") }
    var unit by rememberSaveable { mutableStateOf("M") }
    var supplier by rememberSaveable { mutableStateOf("") }
    var supplierPhone by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Note("Adding to ${me.biz(target)?.label ?: "—"}. Choose a business above to add elsewhere.")
        SectionCard("Items") {
            LoadBox(items) { rows -> rows.forEach { KV("${it.str("sku")} · ${it.str("name")}", "${Fmt.label(it.str("kind"))} · ${it.str("unit_label")}") } }
            Field(sku, { sku = it.trim() }, "Item code", error = action.field("sku"))
            Field(itemName, { itemName = it }, "Name")
            Choice(listOf("FABRIC" to "Fabric", "TRIM" to "Trim", "PACKAGING" to "Packaging"), kind) { kind = it }
            Choice(listOf("M" to "Metres", "KG" to "Kilograms", "PCS" to "Pieces"), unit) { unit = it }
            ActionButton("Add item", action, enabled = target != null && sku.isNotBlank() && itemName.isNotBlank()) {
                action.run("Item added") { graph.api.post("items/", body("business" to target, "sku" to sku, "name" to itemName, "kind" to kind, "unit" to unit)); sku = ""; itemName = ""; items.reload() }
            }
        }
        if (me.can(Cap.PURCHASING, target)) SectionCard("Suppliers") {
            LoadBox(suppliers) { rows -> rows.forEach { KV(it.str("name"), it.str("phone")) } }
            Field(supplier, { supplier = it }, "Supplier name", error = action.field("name"))
            Field(supplierPhone, { supplierPhone = it }, "Phone", keyboard = KeyboardType.Phone)
            ActionButton("Add supplier", action, enabled = target != null && supplier.isNotBlank()) {
                action.run("Supplier added") { graph.api.post("suppliers/", body("business" to target, "name" to supplier, "phone" to supplierPhone)); supplier = ""; supplierPhone = ""; suppliers.reload() }
            }
        }
        SectionCard("Store locations") {
            LoadBox(locations) { rows -> Note(rows.joinToString(", ") { it.str("name") }.ifEmpty { "None yet" }) }
            Field(location, { location = it }, "Location name")
            ActionButton("Add location", action, enabled = target != null && location.isNotBlank()) {
                action.run("Location added") { graph.api.post("locations/", body("business" to target, "name" to location)); location = ""; locations.reload() }
            }
        }
    }
}

@Composable
fun BillScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val bill = rememberLoad(id) { graph.api.get("supplier-bills/$id/").asObj() }
    Page("Supplier bill") { padding ->
        Body(padding) {
            LoadBox(bill) { b ->
                SectionCard("${b.obj("supplier").str("name")} · ${b.str("number")}") {
                    Row { StatusChip(b.str("status")) }
                    KV("Bill date", Fmt.date(b.str("bill_date")))
                    KV("Due", Fmt.date(b.str("due_date")))
                    KV("Total", Fmt.money(b.str("total")))
                    KV("Paid", Fmt.money(b.str("paid")))
                    KV("Owed", Fmt.money(b.str("balance")), strong = true)
                    if (b.str("note").isNotEmpty()) Note(b.str("note"))
                }
                SectionCard("Lines") {
                    b.objs("lines").forEach { l -> KV("${l.str("item_name")} ${Fmt.qty(l.str("quantity"))} ${unitWord(l.str("unit"))} × ${Fmt.qty(l.str("unit_price"))}", Fmt.money(l.str("amount"))) }
                }
                SectionCard("Payments") {
                    if (b.objs("payments").isEmpty()) Note("No payments yet.")
                    b.objs("payments").forEach { p -> KV("${Fmt.date(p.str("paid_on"))} ${p.str("method")}", Fmt.money(p.str("amount"))) }
                }
                if (b.str("status") != "PAID") OutlinedButton(onClick = { nav.go(Screen.PaySupplier) }) { Text("Pay this supplier") }
            }
        }
    }
}

@Serializable
data class QtyLine(val item: Int? = null, val quantity: String = "", val price: String = "")

private val qtyLines = ListSerializer(QtyLine.serializer())

/** Lines of item + quantity (+ price) where every quantity is shown with the item's own unit. */
@Composable
private fun ItemLines(items: List<JsonObject>, json: String, onChange: (String) -> Unit, priceLabel: String?, priceOptional: Boolean = false) {
    val lines = AppJson.decodeFromString(qtyLines, json)
    fun set(l: List<QtyLine>) = onChange(AppJson.encodeToString(qtyLines, l))
    lines.forEachIndexed { i, l ->
        val item = items.firstOrNull { it.int("id") == l.item }
        val unit = item?.str("unit") ?: ""
        SectionCard("Line ${i + 1}") {
            Dropdown("Item", items, item, { "${it.str("sku")} · ${it.str("name")} (${it.str("unit_label").lowercase()})" }, { set(lines.toMutableList().also { x -> x[i] = l.copy(item = it.int("id")) }) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(l.quantity, { q -> set(lines.toMutableList().also { it[i] = l.copy(quantity = q) }) }, "Quantity (${unitWord(unit)})", Modifier.weight(1f),
                    keyboard = KeyboardType.Decimal, error = if (l.quantity.isNotEmpty() && !validQuantity(l.quantity, if (unit == "PCS") 0 else 3)) if (unit == "PCS") "Whole pieces" else "Invalid" else null)
                if (priceLabel != null) Field(l.price, { p -> set(lines.toMutableList().also { it[i] = l.copy(price = p) }) }, "$priceLabel per ${unitWord(unit).removeSuffix("s")}", Modifier.weight(1f),
                    keyboard = KeyboardType.Decimal, supporting = if (priceOptional) "Optional with a bill" else null)
            }
            TextButton(onClick = { set(lines.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
        }
    }
    OutlinedButton(onClick = { set(lines + QtyLine()) }) { Text("Add a line") }
}

private fun linesOk(json: String, items: List<JsonObject>, needPrice: Boolean): Boolean {
    val lines = AppJson.decodeFromString(qtyLines, json)
    return lines.isNotEmpty() && lines.all { l ->
        val unit = items.firstOrNull { it.int("id") == l.item }?.str("unit") ?: return@all false
        validQuantity(l.quantity, if (unit == "PCS") 0 else 3) && (!needPrice || l.price.toBigDecimalOrNull()?.let { it.signum() >= 0 } == true)
    }
}

private fun linesPayload(json: String, items: List<JsonObject>, priceKey: String?): List<Map<String, Any?>> =
    AppJson.decodeFromString(qtyLines, json).map { l ->
        buildMap {
            put("item", l.item)
            put("unit", items.firstOrNull { it.int("id") == l.item }?.str("unit"))
            put("quantity", l.quantity.trim())
            if (priceKey != null && l.price.isNotBlank()) put(priceKey, l.price.trim())
        }
    }

@Composable
fun NewBillScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var supplier by rememberSaveable { mutableStateOf<Int?>(null) }
    var number by rememberSaveable { mutableStateOf("") }
    var billDate by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var due by rememberSaveable { mutableStateOf(Fmt.today().plusDays(30).toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    var lines by rememberSaveable { mutableStateOf(AppJson.encodeToString(qtyLines, listOf(QtyLine()))) }
    val suppliers = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("suppliers/", mapOf("business" to business)).asObjs() }
    val items = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("items/", mapOf("business" to business)).asObjs().filter { it.str("kind") != "FINISHED" } }
    Page("Record supplier bill") { padding ->
        Body(padding) {
            BusinessPicker(Cap.PURCHASING, business, { business = it }, allowAll = false)
            Dropdown("Supplier", suppliers.data ?: emptyList(), suppliers.data?.firstOrNull { it.int("id") == supplier }, { it.str("name") }, { supplier = it.int("id") }, error = action.field("supplier"))
            Field(number, { number = it }, "Supplier's bill number", error = action.field("number"))
            DateField(billDate, { billDate = it }, "Bill date")
            DateField(due, { due = it }, "Due date", error = action.field("due_date"))
            ItemLines(items.data ?: emptyList(), lines, { lines = it }, "Price")
            action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
            Field(note, { note = it }, "Note")
            ActionButton("Save bill", action, Modifier.fillMaxWidth(), enabled = supplier != null && number.isNotBlank() && linesOk(lines, items.data ?: emptyList(), true)) {
                action.run {
                    val b = graph.api.post("supplier-bills/", body("business" to business, "supplier" to supplier, "number" to number, "bill_date" to billDate, "due_date" to due,
                        "note" to note, "client_ref" to key, "lines" to linesPayload(lines, items.data ?: emptyList(), "unit_price"))).asObj()
                    nav.replace(Screen.Bill(b.int("id")))
                }
            }
        }
    }
}

@Composable
fun ReceiveScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var location by rememberSaveable { mutableStateOf<Int?>(null) }
    var bill by rememberSaveable { mutableStateOf<Int?>(null) }
    var supplier by rememberSaveable { mutableStateOf<Int?>(null) }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    var lines by rememberSaveable { mutableStateOf(AppJson.encodeToString(qtyLines, listOf(QtyLine()))) }
    val me = currentMe()
    val locations = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("locations/", mapOf("business" to business)).asObjs() }
    val items = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("items/", mapOf("business" to business)).asObjs().filter { it.str("kind") != "FINISHED" } }
    val bills = rememberLoad(business) { if (business == null || !me.can(Cap.PURCHASING, business)) emptyList() else graph.api.get("supplier-bills/", mapOf("business" to business, "open" to 1)).asObjs() }
    val suppliers = rememberLoad(business) { if (business == null || !me.can(Cap.PURCHASING, business)) emptyList() else graph.api.get("suppliers/", mapOf("business" to business)).asObjs() }
    Page("Receive goods") { padding ->
        Body(padding) {
            BusinessPicker(Cap.STOCK, business, { business = it }, allowAll = false)
            Dropdown("Into store", locations.data ?: emptyList(), locations.data?.firstOrNull { it.int("id") == location }, { it.str("name") }, { location = it.int("id") }, error = action.field("location"))
            if (!bills.data.isNullOrEmpty()) Dropdown("Against supplier bill (optional)", listOf<JsonObject?>(null) + bills.data!!, bills.data!!.firstOrNull { it.int("id") == bill },
                { it?.let { b -> "${b.obj("supplier").str("name")} · ${b.str("number")}" } ?: "No bill" }, { bill = it?.int("id") })
            if (bill == null && !suppliers.data.isNullOrEmpty()) Dropdown("Supplier (optional)", listOf<JsonObject?>(null) + suppliers.data!!, suppliers.data!!.firstOrNull { it.int("id") == supplier },
                { it?.str("name") ?: "Not recorded" }, { supplier = it?.int("id") })
            DateField(date, { date = it }, "Received on")
            ItemLines(items.data ?: emptyList(), lines, { lines = it }, "Cost", priceOptional = bill != null)
            action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
            Field(note, { note = it }, "Note")
            ActionButton("Record goods received", action, Modifier.fillMaxWidth(), enabled = location != null && linesOk(lines, items.data ?: emptyList(), bill == null)) {
                action.run("Stock updated") {
                    graph.api.post("goods-receipts/", body("business" to business, "location" to location, "bill" to bill, "supplier" to supplier, "received_on" to date,
                        "note" to note, "client_ref" to key, "lines" to linesPayload(lines, items.data ?: emptyList(), "unit_cost")))
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun IssueMaterialsScreen(presetJob: Int?) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var job by rememberSaveable { mutableStateOf(presetJob) }
    var location by rememberSaveable { mutableStateOf<Int?>(null) }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var lines by rememberSaveable { mutableStateOf(AppJson.encodeToString(qtyLines, listOf(QtyLine()))) }
    val jobs = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("jobs/", mapOf("business" to business, "status" to "OPEN,IN_PROGRESS")).asObjs() }
    val locations = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("locations/", mapOf("business" to business)).asObjs() }
    val items = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("items/", mapOf("business" to business)).asObjs().filter { it.str("kind") != "FINISHED" } }
    Page("Issue materials to a job") { padding ->
        Body(padding) {
            BusinessPicker(Cap.STOCK, business, { business = it }, allowAll = false)
            Dropdown("Production job", jobs.data ?: emptyList(), jobs.data?.firstOrNull { it.int("id") == job }, { "${it.str("number")} · order ${it.obj("order").str("number")} · ${it.obj("order").str("buyer")}" }, { job = it.int("id") }, error = action.field("job"))
            Dropdown("From store", locations.data ?: emptyList(), locations.data?.firstOrNull { it.int("id") == location }, { it.str("name") }, { location = it.int("id") }, error = action.field("location"))
            DateField(date, { date = it }, "Issued on")
            ItemLines(items.data ?: emptyList(), lines, { lines = it }, null)
            Note("Materials are costed at their average purchase cost and become part of the order's cost.")
            action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
            ActionButton("Issue materials", action, Modifier.fillMaxWidth(), enabled = job != null && location != null && linesOk(lines, items.data ?: emptyList(), false)) {
                action.run("Materials issued") {
                    graph.api.post("material-issues/", body("business" to business, "job" to job, "location" to location, "issued_on" to date, "client_ref" to key,
                        "lines" to linesPayload(lines, items.data ?: emptyList(), null)))
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun PaySupplierScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var supplier by rememberSaveable { mutableStateOf<Int?>(null) }
    var bill by rememberSaveable { mutableStateOf<Int?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var method by rememberSaveable { mutableStateOf("Bank transfer") }
    var reference by rememberSaveable { mutableStateOf("") }
    val suppliers = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("suppliers/", mapOf("business" to business)).asObjs() }
    val bills = rememberLoad(business, supplier) { if (supplier == null) emptyList() else graph.api.get("supplier-bills/", mapOf("business" to business, "supplier" to supplier, "open" to 1)).asObjs() }
    Page("Pay a supplier") { padding ->
        Body(padding) {
            BusinessPicker(Cap.PURCHASING, business, { business = it }, allowAll = false)
            Dropdown("Supplier", suppliers.data ?: emptyList(), suppliers.data?.firstOrNull { it.int("id") == supplier }, { it.str("name") }, { supplier = it.int("id"); bill = null })
            Dropdown("Bill (optional)", listOf<JsonObject?>(null) + (bills.data ?: emptyList()), bills.data?.firstOrNull { it.int("id") == bill },
                { it?.let { b -> "${b.str("number")} · owed ${Fmt.money(b.str("balance"))}" } ?: "Not for a specific bill" }, { b -> bill = b?.int("id"); if (b != null && amount.isBlank()) amount = b.str("balance") })
            Field(amount, { amount = it }, "Amount (${Fmt.currency})", keyboard = KeyboardType.Decimal, error = action.field("amount"))
            DateField(date, { date = it }, "Paid on")
            Field(method, { method = it }, "Method")
            Field(reference, { reference = it }, "Reference")
            ActionButton("Record payment", action, Modifier.fillMaxWidth(), enabled = supplier != null && validMoney(amount)) {
                action.run("Payment recorded") {
                    graph.api.post("supplier-payments/", body("business" to business, "supplier" to supplier, "bill" to bill, "amount" to amount, "paid_on" to date,
                        "method" to method, "reference" to reference, "client_ref" to key))
                    nav.back()
                }
            }
        }
    }
}

// ---------------------------------------------------------------- production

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

fun JsonObject.code(me: com.safestitch.business.data.Me) = me.biz(int("business"))?.code ?: ""

@Composable
fun OptionalObject(o: JsonObject?, content: @Composable (JsonObject) -> Unit) { o?.let { content(it) } }

internal fun JsonObject.objOrEmpty(key: String) = objOrNull(key) ?: JsonObject(emptyMap())
