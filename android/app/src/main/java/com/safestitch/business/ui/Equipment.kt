package com.safestitch.business.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.print.PrintHelper
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.CacheEntry
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.InspectionDraft
import com.safestitch.business.data.OutboxItem
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.intOrNull
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.sync.QueuedFile
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// ========================================================================
// EQUIPMENT START
// Equipment page: inspect now, QR label, edit details.
// ========================================================================

// ---------- Equipment page (QR label, inspect now) start ----------
@Composable
fun EquipmentScreen(id: Int) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    val load = rememberLoad(id) { graph.api.get("equipment/$id/").asObj() }
    var editing by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    Page(load.data?.str("code") ?: "Equipment", subtitle = load.data?.str("name")) { padding ->
        Body(padding) {
            LoadBox(load) { e ->
                SectionCard {
                    KV("Name", e.str("name"))
                    KV("Kind", categoryLabel(e.str("category")))
                    KV("Where", e.str("location"))
                    KV("Business", me.biz(e.int("business"))?.name ?: "")
                    KV("Checklist", "${e.obj("checklist").str("title")}, version ${e.obj("checklist").int("version")}")
                    KV("Open hazards", e.int("open_hazards").toString(), strong = e.int("open_hazards") > 0)
                    if (!e.bool("is_active")) Note("Retired: no longer inspected.", tone = StatusColors.warn)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (me.can(Cap.SAFETY_INSPECT, e.int("business")) && e.bool("is_active")) ActionButton("Inspect now", action) {
                        action.run {
                            val dao = graph.account?.db?.drafts() ?: return@run
                            val open = dao.openFor(id)
                            val uuid = open?.clientUuid ?: Fmt.newKey().also {
                                dao.upsert(InspectionDraft(it, id, e.int("business"), e.toString(), e.obj("checklist").toString(), startedAt = Fmt.isoNow()))
                            }
                            nav.go(Screen.Inspect(uuid))
                        }
                    }
                    if (me.can(Cap.SAFETY_REPORT, e.int("business"))) OutlinedButton(onClick = { nav.go(Screen.ReportHazard(e.int("business"), id)) }) { Text("Report hazard") }
                }
                SectionCard("QR label") {
                    val bmp = remember(e.str("qr_payload")) { qrBitmap(e.str("qr_payload")) }
                    Image(bmp.asImageBitmap(), "QR label for ${e.str("code")}", Modifier.size(200.dp))
                    Note(e.str("qr_payload"))
                    Note("Print this and stick it on the equipment. Inspectors scan it to open the right checklist.")
                    OutlinedButton(onClick = { printLabel(context, e) }, Modifier.fillMaxWidth()) { Text("Print label") }
                }
                if (me.can(Cap.SAFETY_ASSIGN, e.int("business"))) {
                    if (!editing) TextButton(onClick = { name = e.str("name"); location = e.str("location"); editing = true }) { Text("Edit details") }
                    else SectionCard("Edit") {
                        Field(name, { name = it }, "Name", error = action.field("name"))
                        Field(location, { location = it }, "Where it is", error = action.field("location"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("Save", action) { action.run("Saved") { graph.api.patch("equipment/$id/", body("name" to name, "location" to location)); editing = false; load.reload() } }
                            OutlinedButton(onClick = {
                                action.run(if (e.bool("is_active")) "Retired" else "Back in service") { graph.api.patch("equipment/$id/", body("is_active" to !e.bool("is_active"))); editing = false; load.reload() }
                            }) { Text(if (e.bool("is_active")) "Retire" else "Return to service") }
                        }
                    }
                }
                Heading("Recent inspections")
                val recent = e.objs("recent_inspections")
                if (recent.isEmpty()) EmptyState("Not inspected yet.")
                recent.forEach { InspectionRow(it) }
                HorizontalDivider()
                TextButton(onClick = { nav.go(Screen.Hazards("open")) }) { Text("All open hazards") }
            }
        }
    }
}

// ========================================================================
// EQUIPMENT END
// ========================================================================
