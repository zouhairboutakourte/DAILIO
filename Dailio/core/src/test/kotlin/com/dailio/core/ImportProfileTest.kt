package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

class ImportProfileTest {
    @Test fun `json round trip keeps every field`() {
        val p = ImportProfile.DAILIO_BUDGET_WORKBOOK
        val q = ImportProfile.fromJson(p.toJson())
        assertEquals(p, q)
    }
    @Test fun `unknown fields are ignored for forward compatibility`() {
        val json = """{"schema":1,"id":"x1","name":"X","futureField":{"a":1},"headers":{"date":["date"],"amount":["montant"]}}"""
        val p = ImportProfile.fromJson(json)
        assertEquals("x1", p.id)
    }
    @Test fun `unsupported schema is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { ImportProfile.fromJson("""{"schema":2,"id":"x1","name":"X"}""") }
    }
    @Test fun `bad id and unknown kind are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { ImportProfile.fromJson("""{"schema":1,"id":"Bad Id","name":"X"}""") }
        assertThrows(IllegalArgumentException::class.java) { ImportProfile.fromJson("""{"schema":1,"id":"x1","name":"X","kindKeywords":{"TRANSFER":["x"]}}""") }
    }
    @Test fun `unknown currency is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            ImportProfile(schema = 1, id = "x1", name = "X", currency = "XXX")
        }
    }
    @Test fun `built in profiles are valid and distinct`() {
        val bs = ImportProfile.builtIns()
        assertEquals(3, bs.size)
        assertEquals(3, bs.map { it.id }.distinct().size)
        assertTrue(bs.all { it.schema == ImportProfile.SCHEMA_VERSION })
    }
}
