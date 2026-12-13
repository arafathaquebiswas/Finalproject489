package com.safestitch.business.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.safestitch.business.Target
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.Me
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objs
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.notify.Notifier
import com.safestitch.business.notify.Push
import kotlinx.serialization.json.JsonObject

// ========================================================================
// BUSINESSES START
// Main Boss: list of businesses and adding a business.
// ========================================================================

// ---------- Businesses screen start ----------
@Composable
fun BusinessesScreen() {
    val graph = LocalGraph.current
    val action = rememberAction()
    val list = rememberLoad { graph.api.get("businesses/").asObjs() }
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    Page("Businesses") { padding ->
        Body(padding) {
            LoadBox(list) { rows ->
                rows.forEach { b -> ListRow(b.str("name"), "Code ${b.str("code")}") }
            }
            SectionCard("Add a business") {
                Field(name, { name = it }, "Business name", error = action.field("name"))
                Field(code, { code = it.uppercase().filter(Char::isLetterOrDigit).take(12) }, "Short code", error = action.field("code"), supporting = "Used in reports and the boss workbook, for example ALP")
                ActionButton("Add business", action, enabled = name.isNotBlank() && code.isNotBlank()) {
                    action.run("Business added") {
                        graph.api.post("businesses/", body("name" to name, "code" to code))
                        name = ""; code = ""
                        graph.refreshMe()
                        list.reload()
                    }
                }
            }
        }
    }
}

// ========================================================================
// BUSINESSES END
// ========================================================================
