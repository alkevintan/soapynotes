package com.docnotes

import com.docnotes.soap.SoapParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceholderTest {
    @Test fun dropsFiller() {
        listOf("None", "none.", "N/A", "Not documented", "Not provided", "Allergies: None",
            "No vital signs provided", "No examination findings provided.", "Not mentioned").forEach {
            assertTrue(it, SoapParser.isPlaceholder(it))
        }
    }

    @Test fun keepsRealNegatives() {
        listOf("No allergies", "No rash", "No palpitations", "Nil by mouth from midnight",
            "No acute ST changes", "Allergies: penicillin").forEach {
            assertFalse(it, SoapParser.isPlaceholder(it))
        }
    }

    @Test fun parseDropsFillerAndDuplicates() {
        val n = SoapParser.parse(
            """{"title":"t","subjective":["Chest pain","chest pain."],"objective":["None"],"assessment":[],"plan":["Aspirin"]}"""
        )
        assertEquals("- Chest pain", n.subjective)
        assertEquals("", n.objective)
        assertEquals("- Aspirin", n.plan)
    }
}
