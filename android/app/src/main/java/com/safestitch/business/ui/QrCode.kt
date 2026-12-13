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
// QR CODE START
// Scanning QR codes and barcodes with the camera, making and printing labels.
// ========================================================================

// ---------- QR code check (is it a SafeStitch code?) start ----------
/**
 * True for scanned text that cannot be equipment, such as a website link: equipment codes have no
 * colons and fit in 40 characters. The server applies the same rule.
 */
internal fun isForeignCode(scanned: String): Boolean {
    val text = scanned.trim()
    return !text.uppercase().startsWith("SAFESTITCH:EQ:") && (":" in text || text.length > 40)
}

// ---------- Offline QR lookup start ----------
/** Finds equipment in the copy kept on this phone, for inspections without a connection. */
internal fun matchCached(list: List<JsonObject>, scanned: String, businessCode: (Int) -> String?): List<JsonObject> {
    val text = scanned.trim()
    if (text.uppercase().startsWith("SAFESTITCH:EQ:")) {
        val parts = text.split(":")
        if (parts.size != 4) return emptyList()
        return list.filter { it.str("code").equals(parts[3], true) && businessCode(it.int("business")).equals(parts[2], true) }
    }
    return list.filter { it.str("code").equals(text, true) }
}

// ---------------------------------------------------------------- QR scanning

/**
 * Label formats the scanner reads: SafeStitch QR labels, plus common barcodes, which carry
 * the equipment code (for example FE-001) that existing asset tags already print.
 */
internal val SCAN_FORMATS = listOf(
    BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX,
    BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
    BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.ITF,
)

/**
 * The camera's light values turned a quarter turn clockwise, packed without row padding.
 * Camera frames arrive sideways to a phone held upright; barcode readers scan along rows,
 * so a barcode held level in front of the phone is only readable after this turn.
 */
internal fun rotateLuminance(data: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        val row = y * rowStride
        for (x in 0 until width) out[x * height + (height - 1 - y)] = data[row + x]
    }
    return out
}

// ---------- QR / barcode scanner (camera) start ----------
/** Camera preview that reads the first QR code or barcode it sees. Needs the camera permission. */
@Composable
fun QrScanner(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val done = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            provider?.unbindAll()
            executor.shutdown()
        }
    }
    AndroidView(
        factory = { ctx ->
            val view = PreviewView(ctx)
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to SCAN_FORMATS)) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val plane = image.planes[0]
                        val buffer = plane.buffer
                        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                        val w = image.width
                        val h = image.height
                        fun decode(data: ByteArray, dataWidth: Int, width: Int, height: Int): String? = try {
                            reader.decodeWithState(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(data, dataWidth, height, 0, 0, width, height, false)))).text
                        } catch (_: Exception) {
                            null // nothing readable this way round
                        } finally {
                            reader.reset()
                        }
                        val text = decode(bytes, plane.rowStride, w, h)
                            ?: decode(rotateLuminance(bytes, w, h, plane.rowStride), h, h, w)
                        if (text != null && done.compareAndSet(false, true)) ContextCompat.getMainExecutor(ctx).execute { onCode(text) }
                    } catch (_: Exception) {
                        // a frame that could not be read; the next one is tried
                    } finally {
                        image.close()
                    }
                }
                runCatching {
                    p.unbindAll()
                    p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            view
        },
        modifier = modifier,
    )
}

// ---------- QR label image start ----------
/** A QR label image for printing and sticking on the equipment. */
internal fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
    return bmp
}

// ---------- QR label with code and name start ----------
/** The printed label: the QR code with the equipment code and name under it, so people can read it too. */
private fun labelBitmap(payload: String, code: String, name: String): Bitmap {
    val width = 600
    val out = Bitmap.createBitmap(width, 760, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(AndroidColor.WHITE)
    canvas.drawBitmap(qrBitmap(payload, width), 0f, 0f, null)
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.BLACK
        textAlign = Paint.Align.CENTER
        textSize = 56f
        typeface = Typeface.DEFAULT_BOLD
    }
    canvas.drawText(code, width / 2f, 668f, paint)
    paint.textSize = 32f
    paint.typeface = Typeface.DEFAULT
    canvas.drawText(TextUtils.ellipsize(name, paint, width - 40f, TextUtils.TruncateAt.END).toString(), width / 2f, 728f, paint)
    return out
}

// ---------- Print QR label start ----------
/** Opens the phone's print screen for the label; it can go to a printer or be saved as a PDF. */
internal fun printLabel(context: Context, e: JsonObject) {
    PrintHelper(context).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }
        .printBitmap("SafeStitch label ${e.str("code")}", labelBitmap(e.str("qr_payload"), e.str("code"), e.str("name")))
}

// ========================================================================
// QR CODE END
// ========================================================================
