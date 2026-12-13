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

// ========================================================================
// CATALOGUE START
// Garment styles: list, new style, style page.
// ========================================================================

// ---------- Catalogue screen start ----------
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

// ---------- Style page start ----------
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

// ---------- New style screen start ----------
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

// ========================================================================
// CATALOGUE END
// ========================================================================
