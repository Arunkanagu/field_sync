package dev.nura.app.field.sync.core.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

/**
 * The restaurant's currency. Prices travel between phones as plain minor units, so every phone
 * must show the same currency regardless of its own language/region setting.
 */
private val APP_CURRENCY: Currency = Currency.getInstance("INR")
private val MONEY_LOCALE: Locale = Locale.forLanguageTag("en-IN")

/** Prices are stored in minor units (paise); shown as rupees, e.g. "₹216" or "₹120.50". */
fun formatMoney(minor: Long): String {
    val format = NumberFormat.getCurrencyInstance(MONEY_LOCALE)
    format.currency = APP_CURRENCY
    format.minimumFractionDigits = if (minor % 100 == 0L) 0 else 2
    format.maximumFractionDigits = 2
    return format.format(BigDecimal.valueOf(minor, 2))
}

/** The currency symbol used in price fields. */
fun currencySymbol(): String = APP_CURRENCY.getSymbol(MONEY_LOCALE)

/** Parses "120", "120.5" or "120,50" into minor units. Null when it is not a valid amount. */
fun parseMoney(text: String): Long? {
    val clean = text.trim().replace(",", ".")
    if (clean.isEmpty()) return null
    return runCatching {
        BigDecimal(clean).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
    }.getOrNull()?.takeIf { it >= 0 }
}

/** Minor units back into an editable amount, without trailing zeros: 12050 → "120.5". */
fun minorToInput(minor: Long): String = BigDecimal.valueOf(minor, 2).stripTrailingZeros().toPlainString()

/** "Just now", "4 min", "1 h 5 min": how long an order has been waiting. */
fun formatElapsed(since: Long, now: Long): String {
    val minutes = ((now - since).coerceAtLeast(0) / 60_000).toInt()
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

private val timeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dayFormatter = DateTimeFormatter.ofPattern("EEE, d MMM yyyy")

fun formatClock(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFormatter)

fun formatEpochDay(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayFormatter)
