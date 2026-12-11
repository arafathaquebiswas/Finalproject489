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

// ---------------------------------------------------------------- shared pickers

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

// ---------------------------------------------------------------- buyers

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

// ---------------------------------------------------------------- meetings

/** What the viewer may do with a meeting, mirroring the server's rules in crm/meetings.py:
 * only the seller side (CRM) moves a meeting; staff and the invited buyer may cancel an open
 * one; an invited person other than the organiser answers a booked one ([answer] is their
 * current answer, or null when they have nothing to answer). */
internal data class MeetingRights(val answer: String?, val changeTime: Boolean, val cancel: Boolean)

/** The meetings a booking clashes with, as the server lists them ("Busy" for ones the viewer may not see). */
@Composable
private fun ClashList(clashes: List<JsonObject>) {
    clashes.forEach { c -> Note("${c.str("title").ifEmpty { "Busy" }} · ${Fmt.dateTime(c.str("starts_at"))}–${Fmt.time(c.str("ends_at"))} · ${c.strings("people").joinToString(", ")}") }
}

/** Whole minutes from one server time to another, or null if either cannot be read. */
internal fun minutesBetween(startIso: String, endIso: String): Int? = runCatching {
    java.time.Duration.between(java.time.Instant.parse(startIso), java.time.Instant.parse(endIso)).toMinutes().toInt()
}.getOrNull()

internal fun meetingRights(m: JsonObject, meId: Int, isCustomer: Boolean, staff: Boolean): MeetingRights {
    val status = m.str("status")
    val open = status == "REQUESTED" || status == "BOOKED"
    val mine = m.objs("participants").firstOrNull { it.obj("user").int("id") == meId }
    val answer = mine?.str("response")?.takeIf { status == "BOOKED" && m.obj("organiser").int("id") != meId }
    return MeetingRights(answer = answer, changeTime = open && staff, cancel = open && (staff || (isCustomer && mine != null)))
}

@Composable
fun MeetingRow(m: JsonObject) {
    val nav = LocalNav.current
    ListRow(
        m.str("title"),
        "${Fmt.dateTime(m.str("starts_at"))}–${Fmt.time(m.str("ends_at"))} · ${m.obj("buyer").str("name")}" + (m.str("location").let { if (it.isEmpty()) "" else " · $it" }),
        trailing = { StatusChip(m.str("status")) },
        onClick = { nav.go(Screen.Meeting(m.int("id"))) },
    )
}

@Composable
fun MeetingsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var upcoming by rememberSaveable { mutableStateOf(true) }
    val list = rememberLoad(business, upcoming) {
        val from = if (upcoming) Fmt.today().minusDays(1).atStartOfDay(Fmt.zone).toInstant().toString() else null
        graph.api.get("meetings/", mapOf("business" to business, "from" to from)).asObjs().let { if (upcoming) it else it.reversed() }
    }
    ReloadOn(list, "notification") { it.str("category") == "MEETINGS" }
    Page("Meetings", fab = { ExtendedFloatingActionButton(onClick = { nav.go(Screen.NewMeeting()) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(if (currentMe().isCustomer) "Request" else "Book") }) }) { padding ->
        ListBody(padding) {
            item { if (!currentMe().isCustomer) BusinessPicker(Cap.CRM, business, { business = it }) }
            item { Choice(listOf(true to "Upcoming", false to "All"), upcoming) { upcoming = it } }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No meetings.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { MeetingRow(it) }
        }
    }
}

private val durations = listOf(30 to "30 min", 45 to "45 min", 60 to "1 hour", 90 to "1½ hours", 120 to "2 hours")

@Composable
fun NewMeetingScreen(screen: Screen.NewMeeting) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf(screen.business) }
    var accountId by rememberSaveable { mutableStateOf(screen.buyerAccount) }
    var seller by rememberSaveable { mutableStateOf<Int?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var agenda by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("Video call in SafeStitch") }
    var date by rememberSaveable { mutableStateOf(Fmt.today().plusDays(1).toString()) }
    var time by rememberSaveable { mutableStateOf("10:00") }
    var minutes by rememberSaveable { mutableStateOf(60) }
    var reminder by rememberSaveable { mutableStateOf("30") }
    var guests by rememberSaveable { mutableStateOf(setOf<Int>()) }
    var clashes by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    val accounts = rememberLoad(business, me.isCustomer) {
        if (me.isCustomer || business == null) emptyList() else graph.api.get("buyers/", mapOf("business" to business)).asObjs()
    }
    val people = rememberPeople(business, if (me.isCustomer) Cap.CRM else Cap.VIEW)
    val start = Fmt.parseDate(date)?.let { Fmt.instantOf(it, time) }
    val end = start?.let { java.time.Instant.parse(it).plusSeconds(minutes * 60L).toString() }

    fun submit(allow: Boolean) = action.run {
        val payload = body(
            "business" to business, "buyer_account" to accountId, "seller" to seller, "order" to screen.order,
            "title" to title, "agenda" to agenda, "location" to location, "starts_at" to start, "ends_at" to end,
            "timezone" to me.timezone, "reminder_minutes" to (reminder.toIntOrNull() ?: 30), "participants" to guests.toList(),
            "allow_conflicts" to allow,
        )
        try {
            val m = graph.api.post("meetings/", payload).asObj()
            nav.replace(Screen.Meeting(m.int("id")))
        } catch (e: com.safestitch.business.data.ApiException) {
            if (e.status == 409) clashes = e.raw?.asObj()?.objs("conflicts") ?: emptyList()
            throw e
        }
    }

    Page(if (me.isCustomer) "Request a meeting" else "Book a meeting") { padding ->
        Body(padding) {
            if (me.isCustomer) {
                BusinessPicker(null, business, { business = it; seller = null }, allowAll = false)
                Dropdown("Seller", people.data ?: emptyList(), (people.data ?: emptyList()).firstOrNull { it.int("id") == seller }, { it.str("name").ifEmpty { it.str("username") } }, { seller = it.int("id") }, error = action.field("seller"))
                Note("Leave the seller empty to meet the seller assigned to you. The seller confirms the time.")
            } else {
                BusinessPicker(Cap.CRM, business, { business = it; accountId = null }, allowAll = false)
                Dropdown("Buyer", accounts.data ?: emptyList(), (accounts.data ?: emptyList()).firstOrNull { it.int("id") == accountId }, { it.obj("buyer").str("name") }, { accountId = it.int("id") }, error = action.field("buyer_account"))
            }
            Field(title, { title = it }, "Title")
            Field(agenda, { agenda = it }, "Agenda", singleLine = false)
            Field(location, { location = it }, "Place")
            DateField(date, { date = it }, "Date")
            Field(time, { time = it }, "Start time (HH:MM, ${me.timezone})", error = if (start == null) "Use a time such as 14:30" else action.field("starts_at"))
            Choice(durations, minutes) { minutes = it }
            Field(reminder, { reminder = it.filter(Char::isDigit) }, "Reminder before (minutes)", keyboard = KeyboardType.Number, error = action.field("reminder_minutes"))
            if (!me.isCustomer) {
                Heading("Colleagues to invite")
                PeopleChooser(people.data ?: emptyList(), guests, { guests = it }, exclude = me.id)
                Note("The buyer's logins are invited automatically.")
            }
            if (clashes.isNotEmpty()) {
                SectionCard("Already booked at this time") {
                    ClashList(clashes)
                    ActionButton("Book anyway", action) { submit(true) }
                }
            }
            ActionButton(if (me.isCustomer) "Send request" else "Book meeting", action, Modifier.fillMaxWidth(),
                enabled = business != null && start != null && (me.isCustomer || accountId != null)) { submit(false) }
        }
    }
}

@Composable
fun MeetingScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val meeting = rememberLoad(id) { graph.api.get("meetings/$id/").asObj() }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var newDate by rememberSaveable { mutableStateOf("") }
    var newTime by rememberSaveable { mutableStateOf("") }
    var newMinutes by rememberSaveable { mutableStateOf(60) }
    var outcome by rememberSaveable { mutableStateOf("") }
    var nextAction by rememberSaveable { mutableStateOf("") }
    var nextDate by rememberSaveable { mutableStateOf("") }
    // Meetings that clash with the last accept or time change, and which of the two it was.
    var clashes by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var clashFrom by remember { mutableStateOf("") }
    ReloadOn(meeting, "notification") { it.str("target_type") == "meeting" && it.str("target_id") == id.toString() }
    Page("Meeting") { padding ->
        Body(padding) {
            LoadBox(meeting) { m ->
                val status = m.str("status")
                val staff = !me.isCustomer && me.can(Cap.CRM, m.int("business"))
                fun act(name: String, extra: Map<String, Any?> = emptyMap(), onDone: () -> Unit = {}) = action.run("Done") {
                    clashes = emptyList()
                    try {
                        graph.api.post("meetings/$id/$name/", com.safestitch.business.data.toJson(extra + ("version" to m.int("version"))))
                    } catch (e: com.safestitch.business.data.ApiException) {
                        if (e.status == 409) {
                            clashes = e.raw?.asObj()?.objs("conflicts") ?: emptyList()
                            clashFrom = name
                        }
                        throw e
                    }
                    onDone()
                    meeting.reload()
                }
                SectionCard(m.str("title")) {
                    Row { StatusChip(status) }
                    KV("When", "${Fmt.dateTime(m.str("starts_at"))}–${Fmt.time(m.str("ends_at"))}")
                    KV("Time zone", m.str("timezone"))
                    KV("Buyer", m.obj("buyer").str("name"))
                    KV("Place", m.str("location").ifEmpty { "—" })
                    m.objOrNull("order")?.let { o -> OutlinedButton(onClick = { nav.go(Screen.Order(o.int("id"))) }) { Text("Order ${o.str("number")}") } }
                    KV("Organiser", m.person("organiser"))
                    KV("Reminder", "${m.int("reminder_minutes")} min before")
                    if (m.str("agenda").isNotEmpty()) Note(m.str("agenda"))
                    if (m.str("status_reason").isNotEmpty()) Note("Reason: ${m.str("status_reason")}")
                }
                val rights = meetingRights(m, me.id, me.isCustomer, staff)
                SectionCard("People") {
                    m.objs("participants").forEach { p -> KV(p.person("user") + if (p.bool("is_customer")) " (buyer)" else "", Fmt.label(p.str("response"))) }
                    rights.answer?.let { answer ->
                        Note(if (answer == "PENDING") "You are invited. Will you attend?" else "Your answer: ${Fmt.label(answer)}. You can change it.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (answer != "ACCEPTED") ActionButton("I'll attend", action) { act("respond", mapOf("response" to "ACCEPTED")) }
                            if (answer != "DECLINED") OutlinedButton(onClick = { act("respond", mapOf("response" to "DECLINED")) }) { Text("Can't attend") }
                        }
                    }
                }
                if (status == "COMPLETED") SectionCard("Outcome") {
                    Text(m.str("outcome"))
                    if (m.str("next_action").isNotEmpty()) KV("Next step", m.str("next_action") + (m.strOrNull("next_action_date")?.let { " by ${Fmt.date(it)}" } ?: ""))
                }
                if (status == "BOOKED") {
                    ActionButton("Join video call", action, Modifier.fillMaxWidth()) {
                        action.run {
                            val call = graph.api.post("calls/", body("meeting" to id, "kind" to "VIDEO", "client_key" to "meeting-$id-${me.id}-${m.int("version")}")).asObj()
                            nav.go(Screen.Call(call.int("id"), call["connection"]?.toString()))
                        }
                    }
                }
                if (status == "REQUESTED" && staff) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Accept", action) { act("accept") }
                        OutlinedButton(onClick = { dialog = "decline" }) { Text("Decline") }
                    }
                    if (clashFrom == "accept" && clashes.isNotEmpty()) {
                        ClashList(clashes)
                        ActionButton("Accept anyway", action) { act("accept", mapOf("allow_conflicts" to true)) }
                    }
                }
                if (rights.changeTime || rights.cancel) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rights.changeTime) OutlinedButton(onClick = {
                            newDate = Fmt.localDateOf(m.str("starts_at"))?.toString() ?: ""
                            newTime = Fmt.time(m.str("starts_at"))
                            newMinutes = minutesBetween(m.str("starts_at"), m.str("ends_at"))?.takeIf { d -> durations.any { it.first == d } } ?: 60
                            dialog = "reschedule"
                        }) { Text("Change time") }
                        if (rights.cancel) OutlinedButton(onClick = { dialog = "cancel" }) { Text("Cancel meeting") }
                    }
                }
                if (me.isCustomer && rights.cancel) Note("Only the seller can change the time. To ask for another time, message your seller, or cancel and send a new request.")
                if (dialog == "reschedule" && rights.changeTime) SectionCard("New time") {
                    DateField(newDate, { newDate = it }, "Date")
                    Field(newTime, { newTime = it }, "Start time (HH:MM)")
                    Choice(durations, newMinutes) { newMinutes = it }
                    val s = Fmt.parseDate(newDate)?.let { Fmt.instantOf(it, newTime) }
                    // The form stays open until the server takes the new time, so a refused
                    // time (a clash, a past time) can be corrected without typing it again.
                    fun save(allow: Boolean) {
                        val e = java.time.Instant.parse(s!!).plusSeconds(newMinutes * 60L).toString()
                        act("reschedule", mapOf("starts_at" to s, "ends_at" to e, "allow_conflicts" to allow)) { dialog = null }
                    }
                    ActionButton("Save new time", action, enabled = s != null) { save(false) }
                    if (clashFrom == "reschedule" && clashes.isNotEmpty()) {
                        ClashList(clashes)
                        ActionButton("Move anyway", action, enabled = s != null) { save(true) }
                    }
                }
                if (status == "BOOKED" && staff) SectionCard("Record the outcome") {
                    Field(outcome, { outcome = it }, "Decision or outcome", singleLine = false, error = action.field("outcome"))
                    Field(nextAction, { nextAction = it }, "Next step (optional)")
                    DateField(nextDate, { nextDate = it }, "Next step by (optional)")
                    ActionButton("Mark completed", action, enabled = outcome.isNotBlank()) {
                        act("complete", mapOf("outcome" to outcome, "next_action" to nextAction, "next_action_date" to nextDate.ifBlank { null }))
                    }
                }
                action.error?.let { Note(it, tone = StatusColors.bad) }
                when (dialog) {
                    "decline" -> InputDialog("Decline the request", "Reason for the buyer", { act("decline", mapOf("reason" to it)) }, { dialog = null })
                    "cancel" -> InputDialog("Cancel the meeting", "Reason", { act("cancel", mapOf("reason" to it)) }, { dialog = null }, required = false)
                }
            }
        }
    }
}
