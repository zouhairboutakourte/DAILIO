package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

class ImportNormalizeTest {
    @Test fun `arabic-indic and persian digits fold to ascii`() {
        assertEquals("123", ImportNormalize.text("١٢٣"))
        assertEquals("456", ImportNormalize.text("۴۵۶"))
    }
    @Test fun `tatweel diacritics and bidi marks are stripped`() {
        assertEquals("مصروف", ImportNormalize.text("مَـصْـرُوف"))
        assertEquals("abc", ImportNormalize.text("a\u200Eb\u202Ac\u202C"))
        assertEquals("abc", ImportNormalize.text("\uFEFFabc"))
    }
    @Test fun `alias folds accents and case`() {
        assertEquals("depenses", ImportNormalize.alias("Dépenses"))
        assertEquals("categorie", ImportNormalize.alias("  Catégorie "))
    }
    @Test fun `arabic decimal and thousands marks survive as punctuation`() {
        assertEquals("12.5", ImportNormalize.text("12٫5"))
    }
    @Test fun `matches exact token and prefix`() {
        assertTrue(ImportNormalize.matches("depenses", "depenses"))
        assertTrue(ImportNormalize.matches("depenses octobre", "depenses"))
        assertFalse(ImportNormalize.matches("depenses2026", "depenses"))
    }
}
