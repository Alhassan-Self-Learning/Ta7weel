package com.ta7weel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {
    private fun assertSame(vararg variants: String) = assertEquals(
        variants.joinToString(),
        1,
        variants.map(SearchText::normalize).toSet().size
    )

    @Test
    fun arabicLetterVariantsMatch() {
        assertSame("أحمد", "احمد", "إحمد", "آحمد", "ٱحمد")
        assertSame("محاضرة", "محاضره")
        assertSame("مستشفى", "مستشفي", "مستشفی")
        assertSame("كتاب", "کتاب")
        assertSame("مسؤول", "مسوول")
        assertSame("قائمة", "قايمه")
    }

    @Test
    fun vowelMarksStretchingAndJoinedFormsDoNotMatter() {
        assertSame("مُحَمَّد", "محمد", "محـــمد")
        assertSame("سلام", "س\uFEFCم")
    }

    @Test
    fun digitsCaseAccentsAndSpacesDoNotMatter() {
        assertSame("محاضرة ٤", "محاضرة 4", "محاضرة ۴")
        assertSame("Résumé  Final.PDF", " resume final.pdf ")
    }

    @Test
    fun differentWordsStayDifferent() {
        assertTrue(SearchText.normalize("كتاب") != SearchText.normalize("كتب"))
        assertTrue("محاضره" in SearchText.normalize("تسجيل المحاضرة الأولى.m4a"))
    }
}
