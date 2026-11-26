package com.docnotes.ui

import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** One row of the notes list: a month header or a note. Rows are newest first. */
sealed interface ListRow {
    val year: Int
    val month: Int // 0-11
    data class Header(override val year: Int, override val month: Int) : ListRow
    data class Item(val noteId: Long, override val year: Int, override val month: Int) : ListRow
}

enum class ScrubMode { Month, Year }

/**
 * Maps a fast-scroller position to list rows and labels. Pure logic, no Compose,
 * so the snapping rules can be unit tested.
 */
class DateIndex(val rows: List<ListRow>) {

    /** Row index for a scrubber position in [0, 1], snapped to the start of its month or year. */
    fun indexFor(fraction: Float, mode: ScrubMode): Int {
        if (rows.isEmpty()) return 0
        val raw = (fraction.coerceIn(0f, 1f) * (rows.size - 1)).toInt()
        val r = rows[raw]
        return when (mode) {
            ScrubMode.Month -> rows.indexOfFirst { it.year == r.year && it.month == r.month }
            ScrubMode.Year -> rows.indexOfFirst { it.year == r.year }
        }
    }

    fun label(index: Int, mode: ScrubMode): String {
        val r = rows.getOrNull(index) ?: return ""
        return when (mode) {
            ScrubMode.Year -> r.year.toString()
            ScrubMode.Month -> "${shortMonths[r.month]} ${r.year}"
        }
    }

    /** First row of each year with its position along the track, for the year markers. */
    fun yearMarkers(): List<Pair<Int, Float>> {
        if (rows.size < 2) return emptyList()
        val out = mutableListOf<Pair<Int, Float>>()
        rows.forEachIndexed { i, r ->
            if (i == 0 || rows[i - 1].year != r.year) out += r.year to i.toFloat() / (rows.size - 1)
        }
        return out
    }

    companion object {
        private val shortMonths: Array<String> = DateFormatSymbols.getInstance(Locale.getDefault()).shortMonths

        fun monthTitle(year: Int, month: Int): String =
            "${DateFormatSymbols.getInstance(Locale.getDefault()).months[month]} $year"

        /** Builds rows (headers + items) from notes already sorted newest first. */
        fun <T> build(
            notes: List<T>, id: (T) -> Long, createdAt: (T) -> Long,
            zone: TimeZone = TimeZone.getDefault(),
        ): DateIndex {
            val cal = Calendar.getInstance(zone)
            val rows = ArrayList<ListRow>(notes.size + 24)
            var lastKey = -1
            for (n in notes) {
                cal.timeInMillis = createdAt(n)
                val y = cal.get(Calendar.YEAR)
                val m = cal.get(Calendar.MONTH)
                val key = y * 12 + m
                if (key != lastKey) { rows += ListRow.Header(y, m); lastKey = key }
                rows += ListRow.Item(id(n), y, m)
            }
            return DateIndex(rows)
        }
    }
}
