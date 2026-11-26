package com.docnotes

import com.docnotes.ui.DateIndex
import com.docnotes.ui.ListRow
import com.docnotes.ui.ScrubMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DateIndexTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, m: Int, d: Int) = Calendar.getInstance(utc).apply { clear(); set(y, m, d) }.timeInMillis

    // Newest first: 3 in Nov 2026, 2 in Mar 2026, 2 in Dec 2025, 1 in Jan 2024
    private val dates = listOf(at(2026, 10, 20), at(2026, 10, 5), at(2026, 10, 1), at(2026, 2, 9), at(2026, 2, 2),
        at(2025, 11, 30), at(2025, 11, 1), at(2024, 0, 15))
    private val idx = DateIndex.build(dates.indices.toList(), { it.toLong() }, { dates[it] }, utc)

    @Test fun insertsMonthHeaders() {
        val headers = idx.rows.filterIsInstance<ListRow.Header>().map { it.year to it.month }
        assertEquals(listOf(2026 to 10, 2026 to 2, 2025 to 11, 2024 to 0), headers)
        assertEquals(dates.size + 4, idx.rows.size)
    }

    @Test fun monthModeSnapsToMonthHeader() {
        // Rows: 0 H(Nov26) 1 2 3, 4 H(Mar26) 5 6, 7 H(Dec25) 8 9, 10 H(Jan24) 11
        val i = idx.indexFor(6f / 11, ScrubMode.Month) // row 6 = item in Mar 2026
        assertEquals(4, i)
        assertEquals("Mar 2026", idx.label(i, ScrubMode.Month))
    }

    @Test fun yearModeSnapsToFirstRowOfYear() {
        val i = idx.indexFor(6f / 11, ScrubMode.Year)
        assertEquals(0, i)
        assertEquals("2026", idx.label(i, ScrubMode.Year))
        assertEquals(7, idx.indexFor(9f / 11, ScrubMode.Year)) // Dec 2025 item -> Dec 2025 header, first 2025 row
    }

    @Test fun endsOfTrack() {
        assertEquals(0, idx.indexFor(-1f, ScrubMode.Month))
        assertEquals(10, idx.indexFor(2f, ScrubMode.Month)) // Jan 2024 header
    }

    @Test fun yearMarkersAreOrderedPositions() {
        val m = idx.yearMarkers()
        assertEquals(listOf(2026, 2025, 2024), m.map { it.first })
        assertEquals(0f, m[0].second)
        assertTrue(m.zipWithNext().all { (a, b) -> a.second < b.second })
    }

    @Test fun emptyList() {
        val e = DateIndex(emptyList<ListRow>())
        assertEquals(0, e.indexFor(0.5f, ScrubMode.Year))
        assertEquals("", e.label(0, ScrubMode.Month))
    }
}
