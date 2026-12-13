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
// EXCEL SHEETS START
// Upload, read, chart and post Excel sheets.
// ========================================================================

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

// ---------- Excel sheets list screen start ----------
@Composable
fun SheetsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf("sheets") }
    var uploadTo by rememberSaveable { mutableStateOf<Int?>(null) }
    var duplicateOf by remember { mutableStateOf<JsonObject?>(null) }
    val list = rememberLoad(business) { graph.api.get("datasets/", mapOf("business" to business)).asObjs() }
    val history = rememberLoad(business, tab) { if (tab == "imports") graph.api.get("imports/", mapOf("business" to business)).asObjs() else emptyList() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = uploadTo ?: business ?: me.with(Cap.SHEETS).firstOrNull()?.id
        if (uri != null && target != null) action.run {
            val name = displayName(context, uri)
            if (!name.lowercase().endsWith(".xlsx")) throw ApiException(400, "Only .xlsx workbooks can be analysed. Save the file as .xlsx first.")
            val dir = File(context.cacheDir, "uploads").apply { mkdirs() }
            val file = copyIn(context, uri, File(dir, "upload-${System.currentTimeMillis()}.xlsx"))
            try {
                val d = graph.api.upload("datasets/", file, name, XLSX, mapOf("business" to target, "name" to name.removeSuffix(".xlsx"), "client_ref" to Fmt.newKey())).asObj()
                list.reload()
                if (d.objs("same_file_uploaded_before").isNotEmpty()) duplicateOf = d else nav.go(Screen.Dataset(d.int("id")))
            } finally {
                file.delete()
            }
        }
    }
    Page(
        "Excel sheets",
        fab = {
            if (me.can(Cap.SHEETS)) ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf(XLSX, "application/octet-stream")) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Upload .xlsx") })
        },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.SHEETS, business, { business = it }) }
            if (me.with(Cap.SHEETS).size > 1) item {
                Column {
                    Note("Upload into:")
                    BusinessPicker(Cap.SHEETS, uploadTo ?: business, { uploadTo = it }, allowAll = false)
                }
            }
            item { Choice(listOf("sheets" to "Uploaded sheets", "imports" to "Import history"), tab) { tab = it } }
            item {
                Note("Sheets are analysed apart from the accounts. Formulas in a workbook are never run: the value Excel saved last is read. Nothing reaches the accounts until someone allowed to post confirms it.")
            }
            if (tab == "sheets") {
                item { LoadBox(list) { if (it.isEmpty()) EmptyState("No sheets uploaded yet.") } }
                items(list.data ?: emptyList(), key = { it.int("id") }) { d ->
                    ListRow(
                        d.str("name"),
                        "${me.biz(d.int("business"))?.code ?: ""} · ${d.obj("file").str("name")} · " +
                            (if (d.str("status") == "READY") "${d.int("row_count")} rows from '${d.str("sheet_name")}'" else "choose a sheet") +
                            " · ${d.person("created_by")} · ${Fmt.dateTime(d.str("created_at"))}",
                        trailing = { if (d.int("error_count") > 0) StatusChip("WARN", "${d.int("error_count")} row errors") },
                        onClick = { nav.go(Screen.Dataset(d.int("id"))) },
                    )
                }
            } else {
                item { LoadBox(history) { if (it.isEmpty()) EmptyState("Nothing has been posted from Excel yet.") } }
                items(history.data ?: emptyList(), key = { it.int("id") }) { b -> ImportRow(b) }
            }
        }
    }
    duplicateOf?.let { d ->
        val before = d.objs("same_file_uploaded_before")
        ConfirmDialog(
            "This file was uploaded before",
            "The same workbook (identical contents, perhaps under another name) is already here as: " +
                before.joinToString("; ") { "'${it.str("name")}' on ${Fmt.date(it.str("created_at"))}" } +
                ". Rows already posted from it will not be posted twice.",
            "Open the new copy",
            onConfirm = { duplicateOf = null; nav.go(Screen.Dataset(d.int("id"))) },
            onDismiss = { duplicateOf = null },
        )
    }
}

@Composable
private fun ImportRow(b: JsonObject) {
    val nav = LocalNav.current
    ListRow(
        "${b.str("file")} · ${b.str("sheet")}",
        "Posted ${Fmt.count(b.int("rows_posted"), "row")} (${Fmt.money(b.str("total_posted"))}) as operating expenses · " +
            "${b.int("rows_duplicate")} already posted · ${b.int("rows_rejected")} refused · ${b.person("posted_by")} · ${Fmt.dateTime(b.str("posted_at"))}",
        onClick = b.intOrNull("dataset")?.let { id -> { nav.go(Screen.Dataset(id)) } },
    )
}

/** One cell as Excel showed it. */
private fun cellText(v: kotlinx.serialization.json.JsonElement?): String = v.text()

@Composable
private fun Table(header: List<String>, rows: List<List<String>>, rowLabels: List<String>? = null, flagged: Set<Int> = emptySet()) {
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row {
            if (rowLabels != null) Text("Row", Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
            header.forEach { Text(it, Modifier.width(120.dp).padding(end = 6.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 2) }
        }
        HorizontalDivider()
        rows.forEachIndexed { i, r ->
            Row {
                if (rowLabels != null) Text(rowLabels[i], Modifier.width(48.dp), style = MaterialTheme.typography.bodySmall, color = if (i in flagged) StatusColors.bad else MaterialTheme.colorScheme.outline)
                r.forEach { Text(it, Modifier.width(120.dp).padding(end = 6.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            }
        }
    }
}

// ---------- Excel sheet page (read, chart, post) start ----------
@Composable
fun DatasetScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val context = LocalContext.current
    val action = rememberAction()
    val detail = rememberLoad(id) { graph.api.get("datasets/$id/").asObj() }
    val sheets = rememberLoad(id) { graph.api.get("datasets/$id/sheets/").asObjs() }
    var parsed by remember { mutableStateOf<JsonObject?>(null) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var headerRow by rememberSaveable { mutableStateOf("1") }
    var deleting by remember { mutableStateOf(false) }
    val d = parsed ?: detail.data
    // Whether rows were posted comes from the reloaded sheet: [parsed] is the result of reading the
    // sheet, from before any posting, and would keep offering Delete for a sheet that is now an import record.
    val posted = (detail.data ?: d)?.objs("imports")?.isNotEmpty() == true
    val bid = d?.int("business")
    Page(
        d?.str("name") ?: "Sheet",
        subtitle = d?.let { "${me.biz(it.int("business"))?.code} · ${it.obj("file").str("name")}" },
        actions = {
            if (d != null && me.can(Cap.EXPORT, bid) && d.str("status") == "READY") IconButton(onClick = { action.run { shareWorkbook(context, graph, "datasets/$id/export.xlsx", emptyMap()) } }) { Icon(Icons.Filled.Share, "Export as .xlsx") }
            if (d != null && !posted) IconButton(onClick = { deleting = true }) { Icon(Icons.Filled.Delete, "Delete this sheet") }
        },
    ) { padding ->
        Body(padding) {
            LoadBox(detail) {
                if (d == null) return@LoadBox
                SectionCard("1. Choose the sheet") {
                    LoadBox(sheets) { list ->
                        val chosen = sheet ?: d.strOrNull("sheet_name") ?: list.firstOrNull()?.str("name")
                        Dropdown("Sheet", list.map { it.str("name") }, chosen, { n -> "$n (${list.first { it.str("name") == n }.int("rows")} rows)" }, { sheet = it })
                        list.firstOrNull { it.str("name") == chosen }?.let { s ->
                            Note("First rows of '${s.str("name")}' as saved by Excel:")
                            val preview = s.arr("preview").map { row -> (row as? JsonArray)?.map { cellText(it) } ?: emptyList() }
                            Table(List(preview.maxOfOrNull { it.size } ?: 0) { i -> ('A' + i).toString() }, preview, List(preview.size) { (it + 1).toString() })
                        }
                        Field(headerRow, { headerRow = it.filter(Char::isDigit) }, "Row that holds the column names", keyboard = KeyboardType.Number, error = action.field("header_row"))
                        if (posted) Note("Rows from this sheet were posted, so the sheet choice is fixed and it is kept as the import record.")
                        else ActionButton("Read this sheet", action, enabled = chosen != null) {
                            action.run { parsed = graph.api.post("datasets/$id/sheet/", body("sheet" to chosen, "header_row" to (headerRow.toIntOrNull() ?: 1))).asObj(); detail.reload() }
                        }
                    }
                }
                if (d.str("status") == "READY") {
                    DatasetResults(id, d, parsed, onPosted = { detail.reload() })
                }
                if (d.objs("imports").isNotEmpty()) {
                    Heading("Posted from this sheet")
                    d.objs("imports").forEach { ImportRow(it) }
                }
            }
        }
    }
    if (deleting) ConfirmDialog("Delete this sheet?", "The uploaded file and its rows are removed. Nothing was posted from it.", "Delete", danger = true,
        onConfirm = { deleting = false; action.run { graph.api.delete("datasets/$id/"); nav.back() } }, onDismiss = { deleting = false })
}

@Composable
private fun DatasetResults(id: Int, d: JsonObject, parsed: JsonObject?, onPosted: () -> Unit) {
    val graph = LocalGraph.current
    val me = currentMe()
    val columns = d.objs("columns")
    val byKey = columns.associateBy { it.str("key") }
    val numbers = columns.filter { it.str("type") == "number" }
    val dates = columns.filter { it.str("type") == "date" }
    val texts = columns.filter { it.str("type") == "text" }
    val roles = d.obj("suggested_roles")

    SectionCard("2. What was read") {
        KV("Sheet", d.str("sheet_name"))
        KV("Rows", d.int("row_count").toString())
        KV("Rows with problems", d.int("error_count").toString(), strong = d.int("error_count") > 0)
        if (d.int("formula_count") > 0) Note("${d.int("formula_count")} cells hold formulas. They were not run: the result Excel saved last was read, and a formula with no saved result is reported as a problem.", tone = StatusColors.warn)
        if (d.bool("truncated")) Note("The sheet is longer than the limit, so only the first rows were read.", tone = StatusColors.warn)
        Note("Columns: " + columns.joinToString(", ") { "${it.str("name")} (${it.str("type")})" })
        val preview = parsed?.objs("preview") ?: emptyList()
        if (preview.isNotEmpty()) {
            Table(columns.map { it.str("name") }, preview.map { r -> r.arr("values").map { cellText(it) } }, preview.map { it.int("row").toString() },
                preview.mapIndexedNotNull { i, r -> if (r.arr("errors").isNotEmpty()) i else null }.toSet())
        }
        parsed?.objs("errors")?.takeIf { it.isNotEmpty() }?.let { errs ->
            Heading("Row problems")
            errs.take(30).forEach { e -> Note("Row ${e.int("row")}: ${e.strings("errors").joinToString("; ")}", tone = StatusColors.bad) }
            if (errs.size > 30) Note("…and ${errs.size - 30} more rows.")
        }
    }

    // ---------------- chart
    val chartAction = rememberAction()
    var x by rememberSaveable(id) { mutableStateOf(roles.strOrNull("category") ?: roles.strOrNull("date") ?: columns.firstOrNull()?.str("key")) }
    var measure by rememberSaveable(id) { mutableStateOf(roles.strOrNull("sales") ?: roles.strOrNull("quantity") ?: numbers.firstOrNull()?.str("key")) }
    var agg by rememberSaveable { mutableStateOf("sum") }
    var bucket by rememberSaveable { mutableStateOf("month") }
    var chart by remember { mutableStateOf<JsonObject?>(null) }
    SectionCard("3. Graph") {
        Dropdown("Group by", columns.map { it.str("key") }, x, { byKey[it]?.str("name") ?: it }, { x = it })
        Choice(listOf("sum" to "Total", "avg" to "Average", "count" to "Count rows"), agg) { agg = it }
        if (agg != "count") Dropdown("Value", numbers.map { it.str("key") }, measure, { byKey[it]?.str("name") ?: it }, { measure = it })
        if (byKey[x]?.str("type") == "date") Choice(listOf("day" to "Day", "month" to "Month", "quarter" to "Quarter", "year" to "Year"), bucket) { bucket = it }
        ActionButton("Draw", chartAction, enabled = x != null && (agg == "count" || measure != null)) {
            chartAction.run { chart = graph.api.post("datasets/$id/chart/", body("x" to x, "measure" to if (agg == "count") null else measure, "aggregation" to agg, "bucket" to bucket)).asObj() }
        }
        chart?.let { c ->
            BarChart(c.objs("points").map { Point(it.str("label"), it.str("value")) }, "${Fmt.label(c.str("aggregation"))} of ${c.objOrNull("measure")?.str("name") ?: "rows"} by ${c.obj("x").str("name")}", { Fmt.qty(it.toString()) })
            Note("Used ${Fmt.count(c.int("rows_used"), "row")}; left out ${Fmt.count(c.int("rows_excluded"), "row")} with missing or wrong values." + (c.strOrNull("total")?.let { " Total ${Fmt.qty(it)}." } ?: ""))
            c.objs("excluded_examples").take(5).forEach { e -> Note("Row ${e.int("row")}: ${e.strings("errors").joinToString("; ")}", tone = StatusColors.warn) }
        }
    }

    // ---------------- profit
    val profitAction = rememberAction()
    var pDate by rememberSaveable(id) { mutableStateOf(roles.strOrNull("date") ?: dates.firstOrNull()?.str("key")) }
    var pSales by rememberSaveable(id) { mutableStateOf(roles.strOrNull("sales")) }
    var pCogs by rememberSaveable(id) { mutableStateOf(roles.strOrNull("cost_of_sales")) }
    var pOpex by rememberSaveable(id) { mutableStateOf(roles.strOrNull("operating_expenses")) }
    var profit by remember { mutableStateOf<JsonObject?>(null) }
    val optional = listOf<String?>(null) + numbers.map { it.str("key") }
    SectionCard("4. Sales and profit from this sheet") {
        if (dates.isEmpty()) Note("This sheet has no date column, so it cannot be graphed by period.")
        else {
            Dropdown("Date", dates.map { it.str("key") }, pDate, { byKey[it]?.str("name") ?: it }, { pDate = it })
            Dropdown("Sales", numbers.map { it.str("key") }, pSales, { byKey[it]?.str("name") ?: it }, { pSales = it })
            Dropdown("Cost of goods sold (optional)", optional, pCogs, { it?.let { k -> byKey[k]?.str("name") } ?: "No such column" }, { pCogs = it })
            Dropdown("Operating expenses (optional)", optional, pOpex, { it?.let { k -> byKey[k]?.str("name") } ?: "No such column" }, { pOpex = it })
            ActionButton("Show", profitAction, enabled = pDate != null && pSales != null) {
                profitAction.run {
                    profit = graph.api.post("datasets/$id/profit/", body("mapping" to mapOf("date" to pDate, "sales" to pSales, "cost_of_sales" to pCogs, "operating_expenses" to pOpex), "bucket" to bucket)).asObj()
                }
            }
            profit?.let { p ->
                val pts = p.objs("points")
                val series = mutableListOf("Sales" to pts.map { it.strOrNull("sales")?.toDoubleOrNull() })
                if (p.bool("profit_available")) series += "Gross profit" to pts.map { it.strOrNull("gross_profit")?.toDoubleOrNull() }
                if (pts.any { it.strOrNull("operating_profit") != null }) series += "Operating profit" to pts.map { it.strOrNull("operating_profit")?.toDoubleOrNull() }
                LineChart(pts.map { it.str("label") }, series, "Sales and profit by period from the uploaded sheet", { Fmt.money(it.toString()) })
                p.strOrNull("message")?.let { Note(it, tone = StatusColors.warn) }
                Note("These figures come from the sheet only and are not part of the accounts.")
            }
        }
    }

    // ---------------- post
    if (me.can(Cap.IMPORTS_POST, d.int("business"))) {
        val postAction = rememberAction()
        var eDate by rememberSaveable(id) { mutableStateOf(roles.strOrNull("date") ?: dates.firstOrNull()?.str("key")) }
        var eAmount by rememberSaveable(id) { mutableStateOf(roles.strOrNull("operating_expenses")) }
        var eCategory by rememberSaveable(id) { mutableStateOf<String?>(null) }
        var eDescription by rememberSaveable(id) { mutableStateOf<String?>(null) }
        var eId by rememberSaveable(id) { mutableStateOf<String?>(null) }
        var paid by rememberSaveable { mutableStateOf(true) }
        var confirm by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<JsonObject?>(null) }
        val anyText = listOf<String?>(null) + (texts + numbers).map { it.str("key") }
        SectionCard("5. Post as operating expenses") {
            Note("Each valid row becomes one operating expense in ${me.biz(d.int("business"))?.name}. Rows with problems are refused and listed. Posting the same rows again posts nothing.")
            Dropdown("Date", dates.map { it.str("key") }, eDate, { byKey[it]?.str("name") ?: it }, { eDate = it })
            Dropdown("Amount", numbers.map { it.str("key") }, eAmount, { byKey[it]?.str("name") ?: it }, { eAmount = it })
            Dropdown("Category (optional)", anyText, eCategory, { it?.let { k -> byKey[k]?.str("name") } ?: "None: use 'Imported'" }, { eCategory = it })
            Dropdown("Description (optional)", anyText, eDescription, { it?.let { k -> byKey[k]?.str("name") } ?: "None" }, { eDescription = it })
            Dropdown("Row ID column (optional)", anyText, eId, { it?.let { k -> byKey[k]?.str("name") } ?: "None: identify rows by their contents" }, { eId = it })
            Note("With a row ID column, a row edited and uploaded again is recognised by its ID rather than posted as new.")
            SwitchRow("Already paid", paid, { paid = it }, supporting = if (paid) "Each expense is also taken out of the cashbook." else "Recorded as owed; pay it later from Finance.")
            ActionButton("Post…", postAction, enabled = eDate != null && eAmount != null) { confirm = true }
            result?.let { r ->
                if (r.bool("duplicate")) Note(r.str("message"), tone = StatusColors.warn)
                else Note("Posted ${Fmt.count(r.int("rows_posted"), "row")}, total ${Fmt.money(r.str("total_posted"))}. ${Fmt.count(r.int("rows_duplicate"), "row was", "rows were")} already posted before; ${r.int("rows_rejected")} refused.", tone = StatusColors.good)
                r.objs("rejected").take(20).forEach { e -> Note("Row ${e.int("row")}: ${e.str("error")}", tone = StatusColors.bad) }
            }
        }
        if (confirm) ConfirmDialog(
            "Post to the accounts?",
            "Rows from '${d.str("sheet_name")}' will be recorded as operating expenses${if (paid) " paid from cash" else " still owed"}. This is recorded in the audit log.",
            "Post",
            onConfirm = {
                confirm = false
                postAction.run {
                    result = graph.api.post("datasets/$id/post-expenses/", body(
                        "mapping" to mapOf("date" to eDate, "amount" to eAmount, "category" to eCategory, "description" to eDescription, "id" to eId).filterValues { it != null },
                        "paid" to paid,
                    )).asObj()
                    onPosted()
                }
            },
            onDismiss = { confirm = false },
        )
    }
}

// ========================================================================
// EXCEL SHEETS END
// ========================================================================
