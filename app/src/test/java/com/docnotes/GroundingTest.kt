package com.docnotes

import com.docnotes.soap.Grounding
import org.junit.Assert.assertEquals
import org.junit.Test

class GroundingTest {
    private val t = "Patient came in this morning around 8 am, complained of chest pains and difficulty breathing, " +
        "took his blood pressure 120 over 60 and body temperature of 38. I prescribed aspirin and took return after 3 days."

    private fun flagged(text: String, transcript: String = t) =
        Grounding.ungrounded(text, transcript).map { text.substring(it.first, it.last + 1) }

    @Test fun faithfulNoteHasNoFlags() {
        listOf("Chest pain", "Difficulty breathing", "Blood pressure 120/60", "BP 120/60", "Body temperature 38",
            "Temp 38°C", "Prescribed aspirin", "Follow-up in 3 days", "Return in three days")
            .forEach { assertEquals(it, emptyList<String>(), flagged(it)) }
    }

    @Test fun inventedContentIsFlagged() {
        assertEquals(listOf("Exertional"), flagged("Exertional chest pain"))
        assertEquals(listOf("Angina", "pectoris", "myocardial", "infarction"),
            flagged("Angina pectoris, myocardial infarction"))
        assertEquals(listOf("allergies"), flagged("No allergies"))
    }

    @Test fun numbersMustMatch() {
        assertEquals(listOf("300", "mg"), flagged("Aspirin 300 mg"))
        assertEquals(listOf("130"), flagged("Blood pressure 130/60"))
        assertEquals(emptyList<String>(), flagged("Ex-smoker, 25 pack years", "ex smoker twenty five pack years"))
    }

    @Test fun sidesMustMatchExactly() {
        assertEquals(listOf("left"), flagged("Pulling at left ear", "pulling at her right ear"))
        assertEquals(emptyList<String>(), flagged("Right ear pain", "pain in the right ear"))
    }

    @Test fun abbreviations() {
        assertEquals(emptyList<String>(), flagged("HR 84, sats 98%", "heart rate 84, saturations 98 percent"))
        assertEquals(emptyList<String>(), flagged("Swelling over lateral ankle", "swollen over the outer ankle"))
    }

    @Test fun verbForms() {
        assertEquals(emptyList<String>(), flagged("Give loperamide. Tell to rest. Ask to return.",
            "I gave loperamide, told him to rest and asked him to return"))
    }
}
