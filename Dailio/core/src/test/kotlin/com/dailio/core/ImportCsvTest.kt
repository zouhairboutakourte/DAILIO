package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

class ImportCsvTest {
    @Test fun `utf8 with bom decodes`() {
        val d = ImportCsv.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "café".toByteArray(Charsets.UTF_8))
        assertEquals(ImportCsv.Encoding.UTF8, d.encoding)
        assertEquals("café", d.text)
    }
    @Test fun `windows-1256 arabic bytes decode as arabic`() {
        // "مصروف" in windows-1256
        val bytes = byteArrayOf(0xE3.toByte(), 0xD5.toByte(), 0xD1.toByte(), 0xE6.toByte(), 0xDD.toByte())
        val d = ImportCsv.decode(bytes)
        assertEquals("مصروف", d.text)
        assertTrue(d.encoding == ImportCsv.Encoding.WINDOWS_1256 || d.encoding == ImportCsv.Encoding.ISO_8859_6)
    }
    @Test fun `delimiter detection prefers the consistent one`() {
        assertEquals(';', ImportCsv.detectDelimiter("a;b;c\n1;2;3\n4;5;6"))
        assertEquals('\t', ImportCsv.detectDelimiter("a\tb\tc\n1\t2\t3"))
        assertEquals(',', ImportCsv.detectDelimiter("a,b\n1,2"))
    }
    @Test fun `quoted delimiters and newlines stay inside cells`() {
        val rows = ImportCsv.parseRows("a;\"b;1\";\"x\ny\"", ';')
        assertEquals(listOf(listOf("a", "b;1", "x\ny")), rows)
    }
    @Test fun `injection starters are neutralized`() {
        assertEquals("'=1+1", ImportCsv.neutralize("=1+1"))
        assertEquals("'+x", ImportCsv.neutralize("+x"))
        assertEquals("plain", ImportCsv.neutralize("plain"))
    }
}
