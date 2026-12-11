package com.safestitch.business.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FormatTest {
    @Test
    fun moneyUsesTwoDecimalsAndGrouping() {
        // Worked example: 1,000 polos at BDT 450 each.
        assertEquals("BDT 450,000.00", Fmt.money("450000.00"))
        assertEquals("BDT 1,234.50", Fmt.money("1234.5"))
        assertEquals("BDT -1,234.50", Fmt.money("-1234.5"))
    }

    @Test
    fun moneyRoundsHalfUp() {
        assertEquals("BDT 0.13", Fmt.money("0.125"))
        assertEquals("BDT 2.68", Fmt.money("2.675"))
    }

    @Test
    fun zeroIsShownAsZeroButMissingIsADash() {
        assertEquals("BDT 0.00", Fmt.money("0"))
        assertEquals("—", Fmt.money(null))
        assertEquals("—", Fmt.money(""))
        assertEquals("—", Fmt.money("not a number"))
    }

    @Test
    fun typedMoneyIsCheckedBeforeSending() {
        assertTrue(validMoney("450.00"))
        assertTrue(validMoney("450"))
        assertFalse(validMoney("12.345"))
        assertFalse(validMoney("1,000"))
        assertFalse(validMoney("-1"))
        assertFalse(validMoney("0"))
        assertTrue(validMoney("0", allowZero = true))
        assertFalse(validMoney(""))
    }

    @Test
    fun quantitiesKeepTheirUnitPrecision() {
        assertTrue(validQuantity("2.5"))
        assertTrue(validQuantity("12.125"))
        assertFalse(validQuantity("12.1255"))
        assertFalse(validQuantity("2.5", decimals = 0)) // pieces are whole
        assertTrue(validQuantity("1000", decimals = 0))
        assertFalse(validQuantity("0"))
        assertEquals("1,000", Fmt.qty("1000"))
        assertEquals("2.5", Fmt.qty("2.500"))
    }

    @Test
    fun timesAreShownInDhakaTime() {
        assertEquals("11 Dec 2026, 08:00", Fmt.dateTime("2026-12-11T02:00:00Z"))
        assertEquals("2026-12-11T03:30:00Z", Fmt.instantOf(LocalDate.of(2026, 12, 11), "09:30"))
        assertEquals("11 Dec 2026", Fmt.date("2026-12-11"))
        assertEquals("—", Fmt.date(null))
    }

    @Test
    fun countsUseTheSingularForOne() {
        assertEquals("1 open hazard", Fmt.count(1, "open hazard"))
        assertEquals("0 open hazards", Fmt.count(0, "open hazard"))
        assertEquals("3 revisions", Fmt.count(3, "revision"))
        assertEquals("1 row was", Fmt.count(1, "row was", "rows were"))
    }
}
