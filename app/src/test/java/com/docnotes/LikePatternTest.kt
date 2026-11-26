package com.docnotes

import com.docnotes.data.likePattern
import org.junit.Assert.assertEquals
import org.junit.Test

class LikePatternTest {
    @Test fun wrapsAndTrims() = assertEquals("%chest pain%", likePattern("  chest pain "))
    @Test fun escapesWildcards() = assertEquals("%50\\% of\\_cases%", likePattern("50% of_cases"))
    @Test fun escapesBackslash() = assertEquals("%a\\\\b%", likePattern("a\\b"))
}
