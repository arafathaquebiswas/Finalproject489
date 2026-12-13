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
// CASHBOOK & EXPENSES START
// Capital and loans, expenses, reversing an entry.
// ========================================================================

private val financingKinds = listOf(
    "OWNER_CONTRIBUTION" to "Owner contribution", "PARTNER_CONTRIBUTION" to "Partner contribution", "OWNER_WITHDRAWAL" to "Owner withdrawal",
    "LOAN_RECEIVED" to "Loan received", "LOAN_REPAYMENT" to "Loan repayment",
)

// ---------- Cashbook & expenses screen start ----------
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

// ---------- Capital or loan screen start ----------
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

// ---------- Expense screen start ----------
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

// ========================================================================
// CASHBOOK & EXPENSES END
// ========================================================================
