package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import com.safestitch.business.data.validMoney
import kotlinx.serialization.json.JsonObject

// ========================================================================
// INVOICES & PAYMENTS START
// Invoices, payments received, credit notes, statements.
// ========================================================================

// ---------- Invoices & payments screen start ----------
@Composable
fun InvoicesScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val me = currentMe()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf("invoices") }
    var open by rememberSaveable { mutableStateOf(false) }
    val invoices = rememberLoad(business, open) { graph.api.get("invoices/", mapOf("business" to business, "open" to if (open) 1 else null)).asObjs() }
    val payments = rememberLoad(business, tab) { if (tab != "payments") emptyList() else graph.api.get("payments/", mapOf("business" to business)).asObjs() }
    Page(
        if (me.isCustomer) "Invoices & statement" else "Invoices & payments",
        actions = {
            if (me.can(Cap.EXPORT)) IconButton(onClick = {
                action.run { shareWorkbook(context, graph, "exports/invoices.xlsx", mapOf("business" to business)) }
            }) { Icon(Icons.Filled.Share, "Export invoices to Excel") }
        },
        fab = { if (me.can(Cap.SALES_MANAGE)) ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewPayment) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Payment received") }) },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(if (me.isCustomer) null else Cap.SALES_VIEW, business, { business = it }) }
            item { Choice(listOf("invoices" to "Invoices", "payments" to "Payments"), tab) { tab = it } }
            if (me.isCustomer) item {
                ChipRow { me.businesses.forEach { b -> OutlinedButton(onClick = { nav.go(Screen.Statement(b.id, null)) }) { Text("Statement · ${b.code}") } } }
            }
            if (tab == "invoices") {
                item { Choice(listOf(false to "All", true to "Unpaid"), open) { open = it } }
                item { LoadBox(invoices) { if (it.isEmpty()) EmptyState("No invoices.") } }
                items(invoices.data ?: emptyList(), key = { it.int("id") }) { inv ->
                    ListRow(
                        "${inv.str("number")} · ${if (me.isCustomer) me.biz(inv.int("business"))?.name ?: "" else inv.obj("buyer").str("name")}",
                        "Order ${inv.obj("order").str("number")} · ${Fmt.date(inv.str("issue_date"))} · due ${Fmt.date(inv.str("due_date"))}\n" +
                            "Total ${Fmt.money(inv.str("total"), inv.str("currency"))} · balance ${Fmt.money(inv.str("balance"), inv.str("currency"))}",
                        trailing = { StatusChip(inv.str("status")) },
                        onClick = { nav.go(Screen.Invoice(inv.int("id"))) },
                    )
                }
            } else {
                item { LoadBox(payments) { if (it.isEmpty()) EmptyState("No payments recorded.") } }
                items(payments.data ?: emptyList(), key = { it.int("id") }) { p ->
                    ListRow(
                        "${p.obj("buyer").str("name")} · ${Fmt.money(p.str("amount"))}",
                        "${Fmt.date(p.str("received_on"))} · ${Fmt.label(p.str("kind"))}" + (p.objOrNull("order")?.let { " · order ${it.str("number")}" } ?: "") +
                            (if (p.str("unapplied") != "0.00") " · unapplied ${Fmt.money(p.str("unapplied"))}" else ""),
                    )
                }
            }
        }
    }
}

// ---------- Invoice page (credit note) start ----------
@Composable
fun InvoiceScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val invoice = rememberLoad(id) { graph.api.get("invoices/$id/").asObj() }
    var crediting by rememberSaveable { mutableStateOf(false) }
    val creditQty = remember { mutableStateMapOf<Int, String>() }
    var creditAmount by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    Page("Invoice") { padding ->
        Body(padding) {
            LoadBox(invoice) { inv ->
                val c = inv.str("currency")
                SectionCard("${inv.str("number")} · ${inv.obj("buyer").str("name")}") {
                    Row { StatusChip(inv.str("status")) }
                    KV("Order", inv.obj("order").str("number"))
                    KV("Issued", Fmt.date(inv.str("issue_date")))
                    KV("Due", Fmt.date(inv.str("due_date")))
                    inv.objs("lines").forEach { l -> KV("${l.str("label")} ${l.int("quantity")} × ${Fmt.plainMoney(l.str("unit_price"))}", Fmt.plainMoney(l.str("amount"))) }
                    HorizontalDivider()
                    KV("Total", Fmt.money(inv.str("total"), c))
                    KV("Credit notes", Fmt.money(inv.str("credited"), c))
                    KV("Paid", Fmt.money(inv.str("paid"), c))
                    KV("Balance", Fmt.money(inv.str("balance"), c), strong = true)
                    if (inv.str("note").isNotEmpty()) Note(inv.str("note"))
                }
                if (inv.objs("payments").isNotEmpty()) SectionCard("Payments applied") {
                    inv.objs("payments").forEach { p -> KV("${Fmt.date(p.str("received_on"))} ${Fmt.label(p.str("kind"))}", Fmt.money(p.str("amount"), c)) }
                }
                if (inv.objs("credit_notes").isNotEmpty()) SectionCard("Credit notes") {
                    inv.objs("credit_notes").forEach { n -> KV("${n.str("number")} · ${Fmt.date(n.str("issued_on"))} · ${n.str("reason")}", Fmt.money(n.str("amount"), c)) }
                }
                OutlinedButton(onClick = { nav.go(Screen.Order(inv.obj("order").int("id"))) }, Modifier.fillMaxWidth()) { Text("Open order ${inv.obj("order").str("number")}") }
                if (!me.isCustomer && me.can(Cap.SALES_MANAGE, inv.int("business"))) {
                    if (!crediting) OutlinedButton(onClick = { crediting = true }, Modifier.fillMaxWidth()) { Text("Issue a credit note") }
                    else SectionCard("Credit note") {
                        Note("Credit returned pieces line by line, or enter an amount for a price correction.")
                        inv.objs("lines").forEach { l ->
                            Field(creditQty[l.int("order_line")] ?: "", { creditQty[l.int("order_line")] = it.filter(Char::isDigit) }, "${l.str("label")}: pieces to credit", keyboard = KeyboardType.Number)
                        }
                        val byLine = creditQty.filterValues { (it.toIntOrNull() ?: 0) > 0 }
                        if (byLine.isEmpty()) Field(creditAmount, { creditAmount = it }, "Or an amount ($c)", keyboard = KeyboardType.Decimal, error = action.field("amount"))
                        Field(reason, { reason = it }, "Reason", error = action.field("reason"))
                        action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
                        ActionButton("Issue credit note", action, enabled = reason.isNotBlank() && (byLine.isNotEmpty() || validMoney(creditAmount))) {
                            action.run("Credit note issued") {
                                graph.api.post("invoices/$id/credit-notes/", body(
                                    "reason" to reason, "client_ref" to key,
                                    "lines" to byLine.map { (k, v) -> mapOf("order_line" to k, "quantity" to v.toInt()) },
                                    "amount" to if (byLine.isEmpty()) creditAmount else null,
                                ))
                                crediting = false
                                invoice.reload()
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Invoice delivered pieces screen start ----------
@Composable
fun NewInvoiceScreen(orderId: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    val order = rememberLoad(orderId) { graph.api.get("orders/$orderId/").asObj() }
    val qty = remember { mutableStateMapOf<Int, String>() }
    var issue by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var due by rememberSaveable { mutableStateOf(Fmt.today().plusDays(30).toString()) }
    var note by rememberSaveable { mutableStateOf("") }
    Page("Invoice delivered pieces") { padding ->
        Body(padding) {
            LoadBox(order) { o ->
                val sales = o.obj("sales")
                Note("Only delivered pieces that are not yet invoiced can be billed, at the confirmed price.")
                sales.objs("lines").filter { it.int("invoiceable") > 0 }.forEach { l ->
                    SectionCard(l.str("label")) {
                        KV("Delivered / invoiced", "${l.int("delivered")} / ${l.int("invoiced")}")
                        Field(qty[l.int("order_line")] ?: l.int("invoiceable").toString(), { qty[l.int("order_line")] = it.filter(Char::isDigit) }, "Pieces to invoice (up to ${l.int("invoiceable")})", keyboard = KeyboardType.Number)
                    }
                }
                DateField(issue, { issue = it }, "Invoice date")
                DateField(due, { due = it }, "Due date")
                Field(note, { note = it }, "Note")
                action.field("lines")?.let { Note(it, tone = StatusColors.bad) }
                ActionButton("Issue invoice", action, Modifier.fillMaxWidth()) {
                    action.run {
                        val lines = sales.objs("lines").filter { it.int("invoiceable") > 0 }.map { l ->
                            mapOf("order_line" to l.int("order_line"), "quantity" to ((qty[l.int("order_line")] ?: l.int("invoiceable").toString()).toIntOrNull() ?: 0))
                        }
                        val inv = graph.api.post("orders/$orderId/invoices/", body("lines" to lines, "issue_date" to issue, "due_date" to due, "note" to note, "client_ref" to key)).asObj()
                        nav.replace(Screen.Invoice(inv.int("id")))
                    }
                }
            }
        }
    }
}

// ---------- Payment received screen start ----------
@Composable
fun NewPaymentScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var buyer by rememberSaveable { mutableStateOf<Int?>(null) }
    var kind by rememberSaveable { mutableStateOf("PAYMENT") }
    var invoice by rememberSaveable { mutableStateOf<Int?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var method by rememberSaveable { mutableStateOf("Bank transfer") }
    var reference by rememberSaveable { mutableStateOf("") }
    val buyers = rememberLoad(business) { if (business == null) emptyList() else graph.api.get("buyers/", mapOf("business" to business)).asObjs() }
    val invoices = rememberLoad(business, buyer) { if (buyer == null) emptyList() else graph.api.get("invoices/", mapOf("business" to business, "buyer" to buyer, "open" to 1)).asObjs() }
    Page("Payment received") { padding ->
        Body(padding) {
            BusinessPicker(Cap.SALES_MANAGE, business, { business = it; buyer = null }, allowAll = false)
            Dropdown("Buyer", buyers.data ?: emptyList(), buyers.data?.firstOrNull { it.obj("buyer").int("id") == buyer }, { it.obj("buyer").str("name") }, { buyer = it.obj("buyer").int("id"); invoice = null }, error = action.field("buyer"))
            Choice(listOf("PAYMENT" to "Payment", "DEPOSIT" to "Deposit / advance"), kind) { kind = it }
            if (kind == "PAYMENT") Dropdown("Invoice (optional)", listOf<JsonObject?>(null) + (invoices.data ?: emptyList()), invoices.data?.firstOrNull { it.int("id") == invoice },
                { it?.let { i -> "${i.str("number")} · balance ${Fmt.money(i.str("balance"))}" } ?: "Oldest invoices first" }, { i -> invoice = i?.int("id"); if (i != null && amount.isBlank()) amount = i.str("balance") })
            Field(amount, { amount = it }, "Amount (${Fmt.currency})", keyboard = KeyboardType.Decimal, error = action.field("amount"))
            DateField(date, { date = it }, "Received on")
            Field(method, { method = it }, "Method")
            Field(reference, { reference = it }, "Reference")
            Note("Payments settle the chosen invoice or the oldest unpaid ones; any remainder stays as an advance for the buyer.")
            ActionButton("Record payment", action, Modifier.fillMaxWidth(), enabled = buyer != null && validMoney(amount)) {
                action.run("Payment recorded") {
                    graph.api.post("payments/", body("business" to business, "buyer" to buyer, "kind" to kind, "invoice" to invoice, "amount" to amount, "received_on" to date,
                        "method" to method, "reference" to reference, "client_ref" to key))
                    nav.back()
                }
            }
        }
    }
}

// ---------- Statement of account screen start ----------
@Composable
fun StatementScreen(business: Int, buyer: Int?) {
    val graph = LocalGraph.current
    val statement = rememberLoad(business, buyer) { graph.api.get("statements/", mapOf("business" to business, "buyer" to buyer)).asObj() }
    Page("Statement of account") { padding ->
        Body(padding) {
            LoadBox(statement) { s ->
                val c = s.str("currency")
                SectionCard("${s.obj("buyer").str("name")} with ${s.obj("business").str("name")}") {
                    KV("Outstanding invoices", Fmt.money(s.str("outstanding"), c), strong = true)
                    KV("Unapplied advances", Fmt.money(s.str("advance"), c))
                    KV("Net balance", Fmt.money(s.str("balance"), c))
                }
                SectionCard("Entries") {
                    if (s.objs("entries").isEmpty()) Note("No entries yet.")
                    s.objs("entries").forEach { e ->
                        val amount = if (e.str("debit") != "0.00") "+${Fmt.plainMoney(e.str("debit"))}" else "−${Fmt.plainMoney(e.str("credit"))}"
                        KV("${Fmt.date(e.str("date"))} ${Fmt.label(e.str("kind"))} ${e.str("reference")}", "$amount → ${Fmt.plainMoney(e.str("balance"))}")
                    }
                }
            }
        }
    }
}

@Composable
fun SmallPerson(o: JsonObject, key: String) = Note(o.person(key))

// ========================================================================
// INVOICES & PAYMENTS END
// ========================================================================
