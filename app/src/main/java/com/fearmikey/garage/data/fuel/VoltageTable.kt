package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.entity.VoltagePoint
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

/** One editor row as typed. */
data class VoltageRowInput(val volts: String = "", val percent: String = "") {
    val isBlank: Boolean get() = volts.isBlank() && percent.isBlank()
}

/** What's wrong with a row of the voltage table editor. */
enum class VoltageRowError { VOLTS_INVALID, PERCENT_INVALID, VOLTS_DUPLICATE, PERCENT_NOT_RISING }

/**
 * The checked editor rows. [errors] is keyed by row index; blank rows are left out of [points] and never
 * an error. [tooFewRows] is set for a single filled row, which can't give a percentage.
 */
data class VoltageTableCheck(
    val points: List<VoltagePoint>,
    val errors: Map<Int, VoltageRowError>,
    val tooFewRows: Boolean,
) {
    val isValid: Boolean get() = errors.isEmpty() && !tooFewRows
}

/** Where a reading lies compared with the table: outside it, the first or last row's % is used. */
enum class VoltagePosition { BELOW, INSIDE, ABOVE }

/** [percent] estimated from [volts] (the average when there were two readings). */
data class VoltageEstimate(val volts: Double, val percent: Int, val position: VoltagePosition)

/**
 * Battery % from voltage for vehicles that show only their voltage (issue #168, DECISIONS D22). The user
 * enters the table; nothing assumes evenly spaced bars. Pure, tested in VoltageTableTest.
 */
object VoltageTable {
    const val MIN_ROWS = 2

    /** A typed voltage with a dot or comma decimal; null unless it's a number above 0. */
    fun parseVolts(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

    /** [volts] exactly as stored, with the locale's decimal separator ("53,4" in Portuguese). */
    fun formatVolts(volts: Double, locale: Locale): String =
        BigDecimal.valueOf(volts).stripTrailingZeros().toPlainString()
            .replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)

    /**
     * The rows that can be calculated with, lowest voltage first, or null when there's no usable table.
     * Tables from another device are checked too, so a broken one asks for setup instead of giving a wrong %.
     */
    fun usable(points: List<VoltagePoint>): List<VoltagePoint>? {
        val sorted = points.sortedBy { it.volts }
        val valid = sorted.size >= MIN_ROWS &&
            sorted.all { it.volts.isFinite() && it.volts > 0.0 && it.percent in 0..100 } &&
            sorted.zipWithNext().all { (a, b) -> a.volts < b.volts && a.percent < b.percent }
        return sorted.takeIf { valid }
    }

    /** Checks the editor's rows, in any order. */
    fun check(rows: List<VoltageRowInput>): VoltageTableCheck {
        val errors = HashMap<Int, VoltageRowError>()
        val parsed = ArrayList<Pair<Int, VoltagePoint>>()
        rows.forEachIndexed { index, row ->
            if (row.isBlank) return@forEachIndexed
            val volts = parseVolts(row.volts)
            val percent = row.percent.trim().toIntOrNull()?.takeIf { it in 0..100 }
            when {
                volts == null -> errors[index] = VoltageRowError.VOLTS_INVALID
                percent == null -> errors[index] = VoltageRowError.PERCENT_INVALID
                else -> parsed += index to VoltagePoint(volts, percent)
            }
        }
        val sorted = parsed.sortedBy { it.second.volts }
        sorted.zipWithNext().forEach { (lower, upper) ->
            if (lower.second.volts == upper.second.volts) {
                errors[upper.first] = VoltageRowError.VOLTS_DUPLICATE
            } else if (lower.second.percent >= upper.second.percent) {
                errors[upper.first] = VoltageRowError.PERCENT_NOT_RISING
            }
        }
        val filled = rows.count { !it.isBlank }
        return VoltageTableCheck(sorted.map { it.second }, errors, tooFewRows = filled in 1 until MIN_ROWS)
    }

    /**
     * The battery % at [first], or at the average of [first] and [second] when a display that jumps between
     * two values gave both. Linear between rows, the first or last row's % outside them, rounded to a whole %.
     * Null without a [usable] table.
     */
    fun estimate(points: List<VoltagePoint>, first: Double, second: Double? = null): VoltageEstimate? {
        val table = usable(points) ?: return null
        val volts = if (second == null) first else (first + second) / 2.0
        if (volts < table.first().volts) return VoltageEstimate(volts, table.first().percent, VoltagePosition.BELOW)
        if (volts > table.last().volts) return VoltageEstimate(volts, table.last().percent, VoltagePosition.ABOVE)
        val (lower, upper) = table.zipWithNext().first { (_, b) -> volts <= b.volts }
        val share = (volts - lower.volts) / (upper.volts - lower.volts)
        val percent = lower.percent + share * (upper.percent - lower.percent)
        return VoltageEstimate(volts, percent.roundToInt(), VoltagePosition.INSIDE)
    }
}
