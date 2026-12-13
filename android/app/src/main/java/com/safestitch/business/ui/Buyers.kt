package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.safestitch.business.data.ApiClient
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.Me
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.intOrNull
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.data.strings
import kotlinx.serialization.json.JsonObject

// ========================================================================
// BUYERS & NOTES START
// Buyer list, new buyer, buyer page, notes and buyer login.
// ========================================================================

/** Colleagues in a business who hold [cap] (customers get the business's sellers). */
@Composable
fun rememberPeople(business: Int?, cap: String = Cap.VIEW): LoadHandle<List<JsonObject>> {
    val graph = LocalGraph.current
    return rememberLoad(business, cap) {
        if (business == null) emptyList() else graph.api.get("people/", mapOf("business" to business, "cap" to cap)).asObjs()
    }
}

@Composable
fun PeopleChooser(people: List<JsonObject>, chosen: Set<Int>, onChange: (Set<Int>) -> Unit, exclude: Int? = null) {
    ChipRow {
        people.filter { it.int("id") != exclude }.forEach { p ->
            val id = p.int("id")
            FilterChip(selected = id in chosen, onClick = { onChange(if (id in chosen) chosen - id else chosen + id) }, label = { Text(p.str("name").ifEmpty { p.str("username") }) })
        }
    }
}

// ---------- Buyers list screen start ----------
@Composable
fun BuyersScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var q by rememberSaveable { mutableStateOf("") }
    var mine by rememberSaveable { mutableStateOf(false) }
    val list = rememberLoad(business, q, mine) {
        graph.api.get("buyers/", mapOf("business" to business, "q" to q, "mine" to if (mine) 1 else null)).asObjs()
    }
    Page("Buyers", fab = { ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewBuyer) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New buyer") }) }) { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.CRM, business, { business = it }) }
            item { Field(q, { q = it }, "Search name, contact or email") }
            item { Choice(listOf(false to "All buyers", true to "Assigned to me"), mine) { mine = it } }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No buyers found.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { a ->
                val b = a.obj("buyer")
                ListRow(
                    b.str("name"),
                    listOf(currentMe().biz(a.int("business"))?.code, b.str("contact_name"), a.person("assigned_seller").let { if (it.isEmpty()) null else "Seller: $it" },
                        a.strOrNull("next_follow_up")?.let { "Follow up ${Fmt.date(it)}" }).filterNotNull().filter { it.isNotEmpty() }.joinToString(" · "),
                    trailing = { StatusChip(a.str("status")) },
                    onClick = { nav.go(Screen.Buyer(a.int("id"))) },
                )
            }
        }
    }
}

// ---------- New buyer screen start ----------
@Composable
fun NewBuyerScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var country by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    Page("New buyer") { padding ->
        Body(padding) {
            BusinessPicker(Cap.CRM, business, { business = it }, allowAll = false)
            Field(name, { name = it }, "Company name", error = action.field("name"))
            Field(contact, { contact = it }, "Contact person")
            Field(email, { email = it.trim() }, "Email", keyboard = KeyboardType.Email)
            Field(phone, { phone = it }, "Phone", keyboard = KeyboardType.Phone)
            Field(country, { country = it }, "Country")
            Field(address, { address = it }, "Address", singleLine = false)
            ActionButton("Save buyer", action, Modifier.fillMaxWidth(), enabled = business != null && name.isNotBlank()) {
                action.run {
                    val a = graph.api.post(
                        "buyers/",
                        body("business" to business, "name" to name, "contact_name" to contact, "email" to email, "phone" to phone, "country" to country, "address" to address),
                    ).asObj()
                    nav.replace(Screen.Buyer(a.int("id")))
                }
            }
        }
    }
}

// ---------- Buyer page (notes, buyer login) start ----------
@Composable
fun BuyerScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val action = rememberAction()
    val account = rememberLoad(id) { graph.api.get("buyers/$id/").asObj() }
    var note by rememberSaveable { mutableStateOf("") }
    var followUp by rememberSaveable { mutableStateOf("") }
    var loginName by rememberSaveable { mutableStateOf("") }
    var loginUser by rememberSaveable { mutableStateOf("") }
    var secret by remember { mutableStateOf<Pair<String, String>?>(null) }
    Page("Buyer") { padding ->
        Body(padding) {
            LoadBox(account) { a ->
                val b = a.obj("buyer")
                val business = a.int("business")
                val sellers = rememberPeople(business, Cap.CRM)
                SectionCard(b.str("name")) {
                    KV("Business", currentMe().biz(business)?.label ?: "")
                    KV("Contact", b.str("contact_name").ifEmpty { "—" })
                    KV("Email", b.str("email").ifEmpty { "—" })
                    KV("Phone", b.str("phone").ifEmpty { "—" })
                    KV("Country", b.str("country").ifEmpty { "—" })
                    if (b.str("address").isNotEmpty()) Note(b.str("address"))
                    KV("Next follow-up", Fmt.date(a.strOrNull("next_follow_up")))
                }
                SectionCard("Account") {
                    Dropdown("Status", listOf("PROSPECT", "ACTIVE", "INACTIVE"), a.str("status"), { Fmt.label(it) }, { s ->
                        action.run("Saved") { graph.api.patch("buyers/$id/", body("status" to s)); account.reload() }
                    })
                    Dropdown("Assigned seller", sellers.data ?: emptyList(), (sellers.data ?: emptyList()).firstOrNull { it.int("id") == a.obj("assigned_seller").int("id") }, { it.str("name").ifEmpty { it.str("username") } }, { p ->
                        action.run("Saved") { graph.api.patch("buyers/$id/", body("assigned_seller" to p.int("id"))); account.reload() }
                    })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        action.run {
                            val t = graph.api.post("threads/", body("kind" to "BUYER", "business" to business, "buyer" to b.int("id"))).asObj()
                            nav.go(Screen.Chat(t.int("id").toLong()))
                        }
                    }, Modifier.weight(1f)) { Text("Message") }
                    OutlinedButton(onClick = { nav.go(Screen.NewMeeting(buyerAccount = id, business = business)) }, Modifier.weight(1f)) { Text("Book meeting") }
                }
                if (currentMe().can(Cap.SALES_VIEW, business)) {
                    OutlinedButton(onClick = { nav.go(Screen.Statement(business, b.int("id"))) }, Modifier.fillMaxWidth()) { Text("Statement of account") }
                }
                SectionCard("Notes and follow-ups") {
                    Field(note, { note = it }, "New note", singleLine = false, error = action.field("body"))
                    DateField(followUp, { followUp = it }, "Follow up on (optional)")
                    ActionButton("Add note", action, enabled = note.isNotBlank()) {
                        action.run("Note added") {
                            graph.api.post("buyers/$id/notes/", body("body" to note, "follow_up_date" to followUp.ifBlank { null }))
                            note = ""; followUp = ""
                            account.reload()
                        }
                    }
                    a.objs("notes").forEach { n ->
                        Note("${Fmt.dateTime(n.str("created_at"))} · ${n.person("author")}" +
                            (n.objOrNull("order")?.let { " · order ${it.str("number")}" } ?: "") +
                            (n.strOrNull("follow_up_date")?.let { " · follow up ${Fmt.date(it)}" } ?: ""))
                        Text(n.str("body"))
                    }
                }
                SectionCard("Orders") {
                    if (a.objs("orders").isEmpty()) Note("No orders yet.")
                    a.objs("orders").forEach { o ->
                        ListRow(o.str("number"), Fmt.date(o.str("created_at")), trailing = { StatusChip(o.str("status")) }, onClick = { nav.go(Screen.Order(o.int("id"))) })
                    }
                }
                SectionCard("Meetings") {
                    if (a.objs("meetings").isEmpty()) Note("No meetings yet.")
                    a.objs("meetings").forEach { m -> MeetingRow(m) }
                }
                SectionCard("Buyer's sign-in") {
                    Note("A buyer login can place orders, answer revisions, message and request meetings, and sees only this buyer's records in each business.")
                    a.objs("customer_logins").forEach { u -> KV(u.str("name"), "@" + u.str("username")) }
                    Field(loginUser, { loginUser = it.trim() }, "New username", error = action.field("username"))
                    Field(loginName, { loginName = it }, "Person's name")
                    ActionButton("Create buyer login", action, enabled = loginUser.isNotBlank()) {
                        action.run {
                            val r = graph.api.post("buyers/$id/customer-login/", body("username" to loginUser, "display_name" to loginName)).asObj()
                            secret = r.obj("user").str("username") to r.str("temporary_password")
                            loginUser = ""; loginName = ""
                            account.reload()
                        }
                    }
                }
            }
        }
    }
    secret?.let { (u, p) -> SecretDialog("Buyer login created", u, p) { secret = null } }
}

// ========================================================================
// BUYERS & NOTES END
// ========================================================================
