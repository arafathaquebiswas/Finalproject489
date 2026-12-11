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

// ---------------------------------------------------------------- invoices and collections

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

// ---------------------------------------------------------------- capital, cashbook and expenses

private val financingKinds = listOf(
    "OWNER_CONTRIBUTION" to "Owner contribution", "PARTNER_CONTRIBUTION" to "Partner contribution", "OWNER_WITHDRAWAL" to "Owner withdrawal",
    "LOAN_RECEIVED" to "Loan received", "LOAN_REPAYMENT" to "Loan repayment",
)

@Composable
fun FinanceScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val me = currentMe()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf("cash") }
    var from by rememberSaveable { mutableStateOf(Fmt.today().withDayOfYear(1).toString()) }
    var to by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var reversing by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val period = mapOf("business" to business, "from" to from, "to" to to)
    val cash = rememberLoad(business, from, to, tab) { if (tab != "cash") emptyList() else graph.api.get("cashbook/", period).asObjs() }
    val expenses = rememberLoad(business, from, to, tab) { if (tab != "expenses") emptyList() else graph.api.get("expenses/", period).asObjs() }
    val summary = rememberLoad(business, from, to) { graph.api.get("finance/summary/", period).asObj() }
    Page(
        "Cashbook & expenses",
        actions = {
            if (me.can(Cap.EXPORT)) IconButton(onClick = { action.run { shareWorkbook(context, graph, "exports/expenses.xlsx", period) } }) { Icon(Icons.Filled.Share, "Export expenses to Excel") }
        },
        fab = {
            if (me.can(Cap.FINANCE_MANAGE)) ExtendedFloatingActionButton(
                onClick = { nav.go(if (tab == "cash") Screen.NewFinancing else Screen.NewExpense) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(if (tab == "cash") "Capital or loan" else "Expense") },
            )
        },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.FINANCE_VIEW, business, { business = it }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(from, { from = it }, "From", Modifier.weight(1f))
                    DateField(to, { to = it }, "To", Modifier.weight(1f))
                }
            }
            item {
                LoadBox(summary) { s ->
                    val rows = s.objs("businesses")
                    SectionCard("Capital and cash") {
                        rows.forEach { r ->
                            Heading(r.obj("business").str("name"))
                            KV("Capital balance", Fmt.money(r.strOrNull("capital_balance")))
                            KV("Loan balance", Fmt.money(r.strOrNull("loan_balance")))
                            KV("Cash balance", Fmt.money(r.strOrNull("cash_balance")), strong = true)
                            KV("Gross profit", r.strOrNull("gross_profit")?.let { Fmt.money(it) } ?: "Not available: cost data missing")
                            KV("Operating profit", r.strOrNull("operating_profit")?.let { Fmt.money(it) } ?: "Not available")
                        }
                        Note("Capital, loans and withdrawals change cash, never profit.")
                    }
                }
            }
            item { Choice(listOf("cash" to "Cashbook", "expenses" to "Expenses"), tab) { tab = it } }
            if (tab == "cash") {
                item { LoadBox(cash) { if (it.isEmpty()) EmptyState("No cash entries in this period.") } }
                items(cash.data ?: emptyList(), key = { it.int("id") }) { e ->
                    ListRow(
                        "${e.str("kind_label")} · ${Fmt.money(e.str("signed_amount"))}",
                        "${Fmt.date(e.str("entry_date"))} · ${e.str("description")}" + (if (e.str("counterparty").isNotEmpty()) " · ${e.str("counterparty")}" else "") +
                            (if (e.bool("reversed")) " · reversed" else "") + (e.strOrNull("reversal_of")?.let { " · reverses #$it" } ?: ""),
                        trailing = {
                            if (e.bool("financing") && !e.bool("reversed") && e.strOrNull("reversal_of") == null && me.can(Cap.FINANCE_MANAGE, e.int("business")))
                                TextButton(onClick = { reversing = "cash" to e.int("id") }) { Text("Reverse") }
                        },
                    )
                }
            } else {
                item { LoadBox(expenses) { if (it.isEmpty()) EmptyState("No expenses in this period.") } }
                items(expenses.data ?: emptyList(), key = { it.int("id") }) { x ->
                    ListRow(
                        "${x.str("category")} · ${Fmt.money(x.str("amount"))}",
                        "${Fmt.date(x.str("incurred_on"))} · ${if (x.str("kind") == "DIRECT") "Direct cost of order ${x.objOrNull("order")?.str("number")}" else "Operating"} · ${x.str("description")}" +
                            (if (x.strOrNull("import_batch") != null) " · from Excel" else "") + (if (!x.bool("paid")) " · unpaid" else "") +
                            (if (x.bool("reversed")) " · reversed: ${x.str("reversal_reason")}" else ""),
                        trailing = {
                            if (!x.bool("reversed") && me.can(Cap.FINANCE_MANAGE, x.int("business"))) TextButton(onClick = { reversing = "expense" to x.int("id") }) { Text("Reverse") }
                        },
                    )
                }
            }
        }
    }
    reversing?.let { (what, id) ->
        InputDialog("Reverse this entry?", "Reason (kept in the audit log)", { reason ->
            action.run("Reversed") {
                graph.api.post(if (what == "cash") "cashbook/$id/reverse/" else "expenses/$id/reverse/", body("reason" to reason))
                cash.reload(); expenses.reload(); summary.reload()
            }
        }, { reversing = null }, text = "Entries are never deleted. A reversing entry is added and both stay visible.")
    }
}

@Composable
fun NewFinancingScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var kind by rememberSaveable { mutableStateOf("OWNER_CONTRIBUTION") }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var counterparty by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    Page("Capital or loan") { padding ->
        Body(padding) {
            BusinessPicker(Cap.FINANCE_MANAGE, business, { business = it }, allowAll = false)
            Dropdown("Type", financingKinds, financingKinds.firstOrNull { it.first == kind }, { it.second }, { kind = it.first }, error = action.field("kind"))
            Field(amount, { amount = it }, "Amount (${Fmt.currency})", keyboard = KeyboardType.Decimal, error = action.field("amount"))
            DateField(date, { date = it }, "Date")
            Field(counterparty, { counterparty = it }, "Owner, partner or lender")
            Field(description, { description = it }, "Description")
            Note("Contributions and loans increase cash and capital or debt; they are not income and do not change profit.")
            ActionButton("Record", action, Modifier.fillMaxWidth(), enabled = business != null && validMoney(amount)) {
                action.run("Recorded") {
                    graph.api.post("cashbook/", body("business" to business, "kind" to kind, "amount" to amount, "entry_date" to date, "counterparty" to counterparty,
                        "description" to description, "client_ref" to key))
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun NewExpenseScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val key = rememberSaveable { Fmt.newKey() }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var kind by rememberSaveable { mutableStateOf("OPERATING") }
    var order by rememberSaveable { mutableStateOf<Int?>(null) }
    var category by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().toString()) }
    var paid by rememberSaveable { mutableStateOf(true) }
    val orders = rememberLoad(business, kind) { if (business == null || kind != "DIRECT") emptyList() else graph.api.get("orders/", mapOf("business" to business, "status" to "CONFIRMED")).asObjs() }
    Page("Expense") { padding ->
        Body(padding) {
            BusinessPicker(Cap.FINANCE_MANAGE, business, { business = it }, allowAll = false)
            Choice(listOf("OPERATING" to "Operating expense", "DIRECT" to "Direct cost of an order"), kind) { kind = it }
            if (kind == "DIRECT") Dropdown("Order", orders.data ?: emptyList(), orders.data?.firstOrNull { it.int("id") == order }, { "${it.str("number")} · ${it.obj("buyer").str("name")}" }, { order = it.int("id") }, error = action.field("order"))
            Field(category, { category = it }, "Category (rent, salaries, washing, freight…)")
            Field(description, { description = it }, "Description")
            Field(amount, { amount = it }, "Amount (${Fmt.currency})", keyboard = KeyboardType.Decimal, error = action.field("amount"))
            DateField(date, { date = it }, "Date")
            SwitchRow("Paid now (cash out)", paid, { paid = it })
            ActionButton("Record expense", action, Modifier.fillMaxWidth(), enabled = business != null && validMoney(amount) && (kind == "OPERATING" || order != null)) {
                action.run("Expense recorded") {
                    graph.api.post("expenses/", body("business" to business, "kind" to kind, "order" to order, "category" to category, "description" to description,
                        "amount" to amount, "incurred_on" to date, "paid" to paid, "client_ref" to key))
                    nav.back()
                }
            }
        }
    }
}

@Composable
fun SmallPerson(o: JsonObject, key: String) = Note(o.person(key))
