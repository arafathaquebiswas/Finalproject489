package com.safestitch.business.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// ========================================================================
// FORMATS START
// How money, dates and numbers are shown and checked.
// ========================================================================

/**
 * Display rules. Money stays a decimal string from the server and is only formatted here,
 * never converted to floating point. Times are shown in the company's time zone.
 */
object Fmt {
    @Volatile var zone: ZoneId = ZoneId.of("Asia/Dhaka")
        private set
    @Volatile var currency: String = "BDT"
        private set

    fun configure(me: Me) {
        currency = me.currency
        zone = runCatching { ZoneId.of(me.timezone) }.getOrDefault(ZoneId.of("Asia/Dhaka"))
    }

    private val symbols = DecimalFormatSymbols(Locale.US)
    private val moneyFormat get() = DecimalFormat("#,##0.00", symbols)
    private val qtyFormat get() = DecimalFormat("#,##0.###", symbols)
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
    private val dateTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.UK)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)

    fun decimal(value: String?): BigDecimal? = value?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { BigDecimal(it) }.getOrNull() }

    /** "BDT 450,000.00"; a missing value shows a dash, never zero. */
    fun money(value: String?, currency: String? = null): String {
        val d = decimal(value) ?: return "—"
        return "${currency ?: this.currency} ${moneyFormat.format(d.setScale(2, RoundingMode.HALF_UP))}"
    }

    fun plainMoney(value: String?): String = decimal(value)?.let { moneyFormat.format(it.setScale(2, RoundingMode.HALF_UP)) } ?: "—"

    fun qty(value: String?): String = decimal(value)?.let { qtyFormat.format(it) } ?: "—"

    fun pieces(value: Int): String = "${qtyFormat.format(value)} pcs"

    fun date(value: String?): String {
        if (value.isNullOrBlank()) return "—"
        return runCatching { LocalDate.parse(value.take(10)).format(dateFormat) }.getOrDefault(value)
    }

    fun dateTime(value: String?): String {
        if (value.isNullOrBlank()) return "—"
        return runCatching { Instant.parse(value).atZone(zone).format(dateTimeFormat) }.getOrElse { date(value) }
    }

    fun time(value: String?): String =
        value?.let { runCatching { Instant.parse(it).atZone(zone).format(timeFormat) }.getOrNull() } ?: ""

    fun today(): LocalDate = LocalDate.now(zone)

    fun isoNow(): String = Instant.now().toString()

    /** "2026-12-11" from what a person typed, or null if it is not a date. */
    fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim()) }.getOrNull()

    /** ISO instant for a local date and "HH:mm" time in the company zone. */
    fun instantOf(date: LocalDate, hhmm: String): String? = runCatching {
        val (h, m) = hhmm.trim().split(":").map { it.toInt() }
        date.atTime(h, m).atZone(zone).toInstant().toString()
    }.getOrNull()

    fun localDateOf(iso: String?): LocalDate? = iso?.let { runCatching { Instant.parse(it).atZone(zone).toLocalDate() }.getOrNull() }

    fun newKey(): String = UUID.randomUUID().toString()

    /** "1 revision", "3 revisions". */
    fun count(n: Int, one: String, many: String = one + "s"): String = "$n " + if (n == 1) one else many

    fun label(code: String): String = code.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun fileSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}

/** Money typed by a person: digits with up to two decimals, no grouping or currency signs. */
fun validMoney(text: String, allowZero: Boolean = false): Boolean {
    val d = runCatching { BigDecimal(text.trim()) }.getOrNull() ?: return false
    if (d.scale() > 2) return false
    return if (allowZero) d.signum() >= 0 else d.signum() > 0
}

fun validQuantity(text: String, decimals: Int = 3): Boolean {
    val d = runCatching { BigDecimal(text.trim()) }.getOrNull() ?: return false
    return d.signum() > 0 && d.scale() <= decimals
}

// ========================================================================
// FORMATS END
// ========================================================================
