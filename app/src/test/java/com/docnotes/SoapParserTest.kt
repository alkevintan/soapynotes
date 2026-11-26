package com.docnotes

import com.docnotes.soap.SoapFormatter
import com.docnotes.soap.SoapParser
import org.junit.Assert.assertEquals
import org.junit.Test

class SoapParserTest {
    @Test fun parsesListSections() {
        val raw = """{"title":"Review: hypertension.","subjective":["Headache x3 days","No visual change"],"objective":["BP 162/98"],"assessment":["Uncontrolled hypertension"],"plan":["Increase amlodipine to 10 mg OD","Review 2 weeks"]}"""
        val n = SoapParser.parse(raw)
        assertEquals("Review: hypertension", n.title)
        assertEquals("- Headache x3 days\n- No visual change", n.subjective)
        assertEquals("- BP 162/98", n.objective)
        assertEquals("- Increase amlodipine to 10 mg OD\n- Review 2 weeks", n.plan)
    }

    @Test fun emptyListAndNotDocumentedBecomeBlank() {
        val n = SoapParser.parse("""{"title":"t","subjective":[],"objective":["Not documented."],"assessment":[],"plan":[]}""")
        assertEquals("", n.subjective)
        assertEquals("", n.objective)
    }

    @Test fun acceptsStringSectionsToo() {
        val n = SoapParser.parse("""{"title":"t","subjective":"• one\n* two\n1. three"}""")
        assertEquals("- one\n- two\n- three", n.subjective)
    }

    @Test fun recoversTruncatedInsideList() {
        val n = SoapParser.parse("""{"title":"Cough","subjective":["Dry cough 2 weeks"],"objective":["Chest clear","Temp 37""")
        assertEquals("Cough", n.title)
        assertEquals("- Dry cough 2 weeks", n.subjective)
        assertEquals("- Chest clear\n- Temp 37", n.objective)
        assertEquals("", n.assessment)
    }

    @Test fun recoversTruncatedMidKeyAndAfterColon() {
        assertEquals(listOf("title", "subjective"), SoapParser.partialFields("""{"title":"x","subjective":["a"],"obj"""))
        assertEquals(listOf("title", "subjective"), SoapParser.partialFields("""{"title":"x","subjective":["a"],"objective":"""))
        assertEquals(listOf("title", "subjective", "objective"), SoapParser.partialFields("""{"title":"x","subjective":["a"],"objective":["""))
    }

    @Test fun recoversTruncatedEscape() {
        assertEquals("- say \"hi", SoapParser.parse("{\"title\":\"x\",\"subjective\":[\"say \\\"hi\\").subjective)
    }

    @Test fun handlesUnicodeEscapes() {
        val n = SoapParser.parse("""{"title":"t","subjective":["Temp 37.5°C"],"objective":[],"assessment":[],"plan":[]}""")
        assertEquals("- Temp 37.5°C", n.subjective)
    }

    @Test fun garbageGivesEmptyNote() {
        assertEquals("", SoapParser.parse("not json at all").subjective)
    }

    @Test fun plainTextFillsEmptySections() {
        val txt = SoapFormatter.plainText("Visit", "- a", "", "- c", "- d")
        assertEquals("Visit\n\nSUBJECTIVE\n- a\n\nOBJECTIVE\nNot documented.\n\nASSESSMENT\n- c\n\nPLAN\n- d", txt)
    }
}
