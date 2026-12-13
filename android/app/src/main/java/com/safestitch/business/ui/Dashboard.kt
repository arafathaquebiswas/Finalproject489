package com.safestitch.business.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.arr
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.has
import com.safestitch.business.data.intOrNull
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.data.strings
import com.safestitch.business.data.text
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File

// ========================================================================
// DASHBOARD START
// Dashboard figures and charts, records behind a figure.
// ========================================================================

/** A dashboard figure: money, a piece count, or missing (null), which is never shown as zero. */
internal fun figureText(value: String?, unit: String): String = when {
    value == null -> "Not available"
    unit == "pcs" -> Fmt.qty(value) + " pcs"
    else -> Fmt.money(value)
}

private val profitKeys = setOf("cost_of_sales", "gross_profit", "operating_profit")

@Composable
private fun PeriodPicker(from: String, to: String, onChange: (String, String) -> Unit) {
    val today = Fmt.today()
    val presets = listOf(
        "This month" to (today.withDayOfMonth(1).iso() to today.iso()),
        "This year" to (today.withDayOfYear(1).iso() to today.iso()),
        "Last 12 months" to (today.minusMonths(12).plusDays(1).iso() to today.iso()),
    )
    ChipRow {
        presets.forEach { (name, range) -> FilterChip(selected = from == range.first && to == range.second, onClick = { onChange(range.first, range.second) }, label = { Text(name) }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateField(from, { onChange(it, to) }, "From", Modifier.weight(1f))
        DateField(to, { onChange(from, it) }, "To", Modifier.weight(1f))
    }
}

// ---------- Dashboard screen start ----------
@Composable
fun DashboardScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val context = LocalContext.current
    val action = rememberAction()
    val today = Fmt.today()
    var from by rememberSaveable { mutableStateOf(today.withDayOfYear(1).iso()) }
    var to by rememberSaveable { mutableStateOf(today.iso()) }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var piecesBy by rememberSaveable { mutableStateOf("style") }
    val valid = Fmt.parseDate(from) != null && Fmt.parseDate(to) != null
    val query = mapOf("business" to business, "from" to from, "to" to to)
    val summary = rememberLoad(business, from, to) { if (valid) graph.api.get("dashboard/summary/", query).asObj() else throw ApiException(400, "Enter both dates as YYYY-MM-DD.") }
    val monthly = rememberLoad(business, from, to) { if (valid) graph.api.get("dashboard/monthly/", query).asObj() else JsonObject(emptyMap()) }
    val pieces = rememberLoad(business, from, to, piecesBy) { if (valid) graph.api.get("dashboard/pieces/", query + ("by" to piecesBy)).asObj() else JsonObject(emptyMap()) }
    val outstanding = rememberLoad(business, to) { if (valid) graph.api.get("dashboard/outstanding/", query).asObj() else JsonObject(emptyMap()) }
    ReloadOn(summary, "order.updated", "hazard.updated")
    val dashBusinesses = me.businesses.filter { Cap.DASHBOARD_SALES in it.caps || Cap.DASHBOARD_FINANCE in it.caps }

    Page(
        if (me.isMainBoss && business == null) "Company dashboard" else "Dashboard",
        subtitle = business?.let { me.biz(it)?.name } ?: if (me.isMainBoss) "All businesses" else null,
        actions = {
            if (me.can(Cap.EXPORT)) IconButton(onClick = { action.run { shareWorkbook(context, graph, "exports/dashboard.xlsx", query) } }) { Icon(Icons.Filled.Share, "Export dashboard workbook") }
        },
    ) { padding ->
        Body(padding) {
            if (dashBusinesses.size > 1) ChipRow {
                FilterChip(selected = business == null, onClick = { business = null }, label = { Text(if (me.isMainBoss) "All businesses" else "All mine") })
                dashBusinesses.forEach { b -> FilterChip(selected = business == b.id, onClick = { business = b.id }, label = { Text(b.code) }) }
            }
            PeriodPicker(from, to) { f, t -> from = f; to = t }
            if (me.can(Cap.EXPORT)) Note("The export holds one sheet for each business you can see, plus a consolidated sheet.")
            LoadBox(summary) { s ->
                Note(
                    "Figures as of ${Fmt.dateTime(s.str("generated_at"))}. " +
                        (s.strOrNull("latest_record_at")?.let { "Latest record: ${Fmt.dateTime(it)}." } ?: "No records yet.") +
                        " Amounts in ${s.str("currency")}.",
                )
                val labels = s.obj("labels")
                val units = s.obj("units")
                val totals = s.obj("totals")
                SectionCard(if (s.bool("company_wide")) "Consolidated" else (business?.let { me.biz(it)?.name } ?: "Totals")) {
                    if (s.str("level") == "sales" && dashBusinesses.any { Cap.DASHBOARD_FINANCE in it.caps }) {
                        Note("Some businesses here show sales only, so profit and capital are not consolidated. Choose one business to see its finance figures.")
                    }
                    labels.keys.forEach { key ->
                        val value = totals.strOrNull(key)
                        ListRow(
                            labels.str(key),
                            if (value == null && key in profitKeys) "Cost missing for orders: ${totals.strings("cost_missing_orders").joinToString(", ").ifEmpty { "—" }}" else null,
                            trailing = { Text(figureText(value, units.str(key)), fontWeight = FontWeight.SemiBold, color = if (value == null) StatusColors.warn else MaterialTheme.colorScheme.onSurface) },
                            onClick = { nav.go(Screen.Records(key, labels.str(key), business, from, to)) },
                        )
                    }
                    if (totals.str("profit_status") == "missing_costs") {
                        Note("Profit is not shown because some delivered orders have no recorded cost. Record their materials or production cost to see profit. A cost of zero is shown as zero, not as missing.", tone = StatusColors.warn)
                    }
                }
                val list = s.objs("businesses")
                if (list.size > 1) {
                    Heading("By business")
                    list.forEach { b ->
                        val f = b.obj("figures")
                        ListRow(
                            "${b.str("code")} · ${b.str("name")}",
                            "Net sales ${figureText(f.strOrNull("net_sales"), "")} · Pieces to deliver ${figureText(f.strOrNull("pieces_pending"), "pcs")}" +
                                if (b.str("level") == "finance") " · Gross profit ${figureText(f.strOrNull("gross_profit"), "")} · Cash ${figureText(f.strOrNull("cash_balance"), "")}" else " · sales figures only",
                            onClick = { business = b.int("id") },
                        )
                    }
                }
                s.objOrNull("safety")?.let { c ->
                    SectionCard("Safety") {
                        KV("Open hazards", c.int("open").toString())
                        KV("Overdue", c.int("overdue").toString(), strong = c.int("overdue") > 0)
                        KV("Critical and open", c.int("critical_open").toString(), strong = c.int("critical_open") > 0)
                        KV("Waiting for verification", c.int("awaiting_verification").toString())
                        KV("Not yet assigned", c.int("unassigned").toString())
                        OutlinedButton(onClick = { nav.go(Screen.Attention) }) { Text("Overdue and critical hazards") }
                    }
                }
            }
            LoadBox(monthly) { m ->
                val points = m.objs("points")
                if (points.isNotEmpty()) SectionCard("By month") {
                    val labels = points.map { it.str("month") }
                    val series = mutableListOf("Net sales" to points.map { it.strOrNull("net_sales")?.toDoubleOrNull() })
                    if (m.str("level") == "finance") {
                        series += "Gross profit" to points.map { it.strOrNull("gross_profit")?.toDoubleOrNull() }
                        series += "Operating profit" to points.map { it.strOrNull("operating_profit")?.toDoubleOrNull() }
                    }
                    LineChart(labels, series, "Net sales" + (if (m.str("level") == "finance") ", gross profit and operating profit" else "") + " by month. Gaps mean profit is unknown because costs are missing.", { Fmt.money(it.toString()) })
                    Heading("Units sold")
                    BarChart(points.map { Point(it.str("month"), it.strOrNull("units_sold")) }, "Units sold by month", { Fmt.qty(it.toString()) + " pcs" })
                    if (m.str("level") == "finance") {
                        Heading("Capital and loans at month end")
                        LineChart(labels, listOf(
                            "Capital" to points.map { it.strOrNull("capital_balance")?.toDoubleOrNull() },
                            "Loans" to points.map { it.strOrNull("loan_balance")?.toDoubleOrNull() },
                        ), "Capital balance and loan balance at each month end", { Fmt.money(it.toString()) })
                    }
                }
            }
            SectionCard("Pieces delivered") {
                Choice(listOf("style" to "By style", "buyer" to "By buyer"), piecesBy) { piecesBy = it }
                LoadBox(pieces) { p ->
                    BarChart(p.objs("rows").take(12).map { Point(it.str("label"), it.str("pieces")) }, "Pieces delivered by $piecesBy", { Fmt.qty(it.toString()) + " pcs" })
                    Note("Total: ${Fmt.qty(p.str("total_pieces"))} pcs")
                }
            }
            LoadBox(outstanding) { o ->
                if (o.has("receivables")) SectionCard("Owed by buyers on ${Fmt.date(o.str("as_of"))}") {
                    KV("Total", Fmt.money(o.str("receivables_total")), strong = true)
                    KV("Overdue", Fmt.money(o.str("overdue_total")))
                    o.objs("receivables").take(10).forEach { r -> KV(r.obj("buyer").str("name"), Fmt.money(r.str("balance")) + if (r.str("overdue") != "0.00") " (overdue ${Fmt.money(r.str("overdue"))})" else "") }
                    if (o.has("payables")) {
                        HorizontalDivider()
                        KV("Owed to suppliers", Fmt.money(o.str("payables_total")), strong = true)
                        o.objs("payables").take(10).forEach { r -> KV(r.obj("supplier").str("name"), Fmt.money(r.str("balance"))) }
                    }
                }
            }
        }
    }
}

// ---------- Records behind a figure screen start ----------
@Composable
fun RecordsScreen(s: Screen.Records) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val list = rememberLoad(s) { graph.api.get("dashboard/records/", mapOf("figure" to s.figure, "from" to s.from, "to" to s.to, "only_business" to s.business)).asObj() }
    Page(s.label, subtitle = "${Fmt.date(s.from)} – ${Fmt.date(s.to)}" + (s.business?.let { " · ${me.biz(it)?.code}" } ?: "")) { padding ->
        ListBody(padding) {
            item {
                LoadBox(list) { r ->
                    val pcs = s.figure.startsWith("pieces") || s.figure.startsWith("units")
                    SectionCard {
                        KV("Total", if (r.strOrNull("total") == null) "Not available" else if (pcs) Fmt.qty(r.str("total")) + " pcs" else Fmt.money(r.str("total")), strong = true)
                        KV("Records", r.int("count").toString())
                        r.strOrNull("note")?.let { Note(it) }
                        if (r.int("count") > r.objs("rows").size) Note("Showing the first ${r.objs("rows").size}. Export the dashboard for every record.")
                    }
                }
            }
            items(list.data?.objs("rows") ?: emptyList()) { row ->
                val pcs = s.figure.startsWith("pieces") || s.figure.startsWith("units")
                val amount = row.strOrNull("amount")
                val title = listOfNotNull(
                    Fmt.label(row.str("type")),
                    row.strOrNull("number"),
                    row.strOrNull("buyer"),
                    row.strOrNull("item"),
                    row.strOrNull("category"),
                ).joinToString(" · ")
                val sub = listOfNotNull(
                    row.strOrNull("date")?.let { Fmt.date(it) },
                    row.strOrNull("due")?.let { "due ${Fmt.date(it)}" },
                    row.strOrNull("kind")?.let { Fmt.label(it) },
                    row.strOrNull("description"),
                    if (row.bool("imported")) "from Excel import" else null,
                ).joinToString(" · ")
                val target: Screen? = when (row.str("type")) {
                    "invoice" -> Screen.Invoice(row.int("id"))
                    "order", "order_cost" -> Screen.Order(row.int("id"))
                    else -> null
                }
                ListRow(
                    title, sub,
                    trailing = { Text(if (amount == null) "Cost missing" else if (pcs) Fmt.qty(amount) + " pcs" else Fmt.money(amount), color = if (amount == null) StatusColors.warn else MaterialTheme.colorScheme.onSurface) },
                    onClick = target?.let { t -> { nav.go(t) } },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Excel

// ========================================================================
// DASHBOARD END
// ========================================================================
