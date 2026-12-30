package com.example.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object MoneyFormat {
    private val currencyFormat: NumberFormat
        get() = NumberFormat.getCurrencyInstance(Locale.US)

    fun centsToDollars(cents: Long): String {
        val bd = BigDecimal.valueOf(cents).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
        return currencyFormat.format(bd)
    }

    fun centsToPlainDecimal(cents: Long): String {
        val bd = BigDecimal.valueOf(cents).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
        return bd.toPlainString()
    }

    fun centsToSignedDollars(cents: Long): String {
        val absText = centsToDollars(abs(cents))
        return when {
            cents > 0L -> "+$absText"
            cents < 0L -> "-$absText"
            else -> "$0.00"
        }
    }

    fun parseDollarsToCents(input: String): Long? {
        val cleaned = input.trim().replace("$", "").replace(",", "")
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            bd.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun bpsToPercentText(bps: Int): String {
        val bd = BigDecimal.valueOf(bps.toLong()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
        return "${bd.stripTrailingZeros().toPlainString()}%"
    }

    fun bpsToPlainPercent(bps: Int): String {
        val bd = BigDecimal.valueOf(bps.toLong()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
        return bd.stripTrailingZeros().toPlainString()
    }

    fun parsePercentToBps(input: String): Int? {
        val cleaned = input.trim().replace("%", "")
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            bd.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun formatPercent(value: BigDecimal?): String {
        if (value == null) return "N/A"
        return "${value.setScale(2, RoundingMode.HALF_UP).toPlainString()}%"
    }

    private val dateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d, yyyy", Locale.US)
    }

    private val shortDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MM/dd/yyyy", Locale.US)
    }

    private val dateTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US)
    }

    private val threadCalendar = object : ThreadLocal<java.util.Calendar>() {
        override fun initialValue(): java.util.Calendar = java.util.Calendar.getInstance()
    }

    fun formatDate(millis: Long): String {
        return dateFormatter.get()!!.format(Date(millis))
    }

    fun formatDateShort(millis: Long): String {
        return shortDateFormatter.get()!!.format(Date(millis))
    }

    fun extractYear(millis: Long): Int {
        val cal = threadCalendar.get()!!
        cal.timeInMillis = millis
        return cal.get(java.util.Calendar.YEAR)
    }

    /**
     * Parses a user-entered date string (MM/DD/YYYY, M/D/YYYY, M-D-YYYY, or YYYY-MM-DD)
     * and returns local noon (12:00:00) on that calendar day so timezone offsets never shift the date.
     */
    fun parseDateShort(input: String): Long? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null
        val patterns = listOf("MM/dd/yyyy", "M/d/yyyy", "MM-dd-yyyy", "M-d-yyyy", "yyyy-MM-dd")
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed = fmt.parse(cleaned) ?: continue
                val cal = java.util.Calendar.getInstance().apply {
                    time = parsed
                    val year = get(java.util.Calendar.YEAR)
                    if (year !in 1990..2100) return null
                    set(java.util.Calendar.HOUR_OF_DAY, 12)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                return cal.timeInMillis
            } catch (_: Exception) {
                // Try next format
            }
        }
        return null
    }

    fun formatDateTime(millis: Long): String {
        return dateTimeFormatter.get()!!.format(Date(millis))
    }

    fun normalizeBarcode(raw: String): String = raw.trim()
}
