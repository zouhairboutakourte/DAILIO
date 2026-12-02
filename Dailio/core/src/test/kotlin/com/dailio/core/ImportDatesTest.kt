package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.math.BigDecimal
import java.time.LocalDate

class ImportDatesTest {
    private val p = ImportProfile.GENERIC_EXPENSES
    @Test fun `month year text parses in english and french`() {
        assertEquals(LocalDate.of(2026, 10, 1), ImportDates.monthYear("Oct 2026"))
        assertEquals(LocalDate.of(2026, 10, 1), ImportDates.monthYear("octobre 2026"))
        assertNull(ImportDates.monthYear("13 2026"))
    }
    @Test fun `numeric date honors day order`() {
        assertEquals(LocalDate.of(2026, 3, 25), ImportDates.numeric("25/03/2026", DayOrder.DMY))
        assertEquals(LocalDate.of(2026, 3, 25), ImportDates.numeric("03/25/2026", DayOrder.MDY))
        assertNull(ImportDates.numeric("25/03/2026", DayOrder.MDY))
    }
    @Test fun `day order vote picks the only consistent order`() {
        assertEquals(DayOrder.DMY, ImportDates.voteDayOrder(listOf("25/03/2026", "17/11/2026"), p))
        assertEquals(DayOrder.MDY, ImportDates.voteDayOrder(listOf("03/25/2026", "11/17/2026"), p))
        assertEquals(DayOrder.AUTO, ImportDates.voteDayOrder(listOf("05/06/2026", "07/08/2026"), p))
        assertEquals(DayOrder.AUTO, ImportDates.voteDayOrder(listOf("25/03/2026", "11/17/2026"), p))
    }
    @Test fun `profile day order wins over the vote`() {
        val dmy = ImportProfile.DAILIO_BUDGET_WORKBOOK
        assertEquals(DayOrder.DMY, ImportDates.voteDayOrder(listOf("05/06/2026"), dmy))
    }
    @Test fun `excel serials respect 1900 and 1904 epochs`() {
        val one = XlsxCell("44927", BigDecimal("44927"))   // 2023-01-01 in 1900 system
        assertEquals(LocalDate.of(2023, 1, 1), ImportDates.parseCell(one, false, p, DayOrder.DMY))
        val same1904 = XlsxCell("43465", BigDecimal("43465")) // 2023-01-01 in 1904 system
        assertEquals(LocalDate.of(2023, 1, 1), ImportDates.parseCell(same1904, true, p, DayOrder.DMY))
    }
    @Test fun `years outside 2000 to 2100 are refused`() {
        assertNull(ImportDates.parseCell(XlsxCell("1000", BigDecimal("1000")), false, p, DayOrder.DMY)) // 1902
    }
}
