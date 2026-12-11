package com.safestitch.business.ui

import com.safestitch.business.data.asObjs
import com.safestitch.business.data.int
import com.safestitch.business.data.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRulesTest {
    private val equipment = parseJson(
        """[{"id":1,"business":10,"code":"FE-012"},{"id":2,"business":20,"code":"FE-012"},{"id":3,"business":10,"code":"EP-001"}]""",
    ).asObjs()
    private val codes = mapOf(10 to "KNT", 20 to "WVN")

    @Test
    fun aScannedLabelFindsEquipmentInTheRightBusinessOffline() {
        val found = matchCached(equipment, "SAFESTITCH:EQ:WVN:FE-012") { codes[it] }
        assertEquals(listOf(2), found.map { it.int("id") })
    }

    @Test
    fun aTypedCodeUsedByTwoBusinessesIsAmbiguous() {
        assertEquals(2, matchCached(equipment, "fe-012") { codes[it] }.size)
        assertEquals(listOf(3), matchCached(equipment, " ep-001 ") { codes[it] }.map { it.int("id") })
    }

    @Test
    fun aForeignQrCodeMatchesNothing() {
        assertTrue(matchCached(equipment, "SAFESTITCH:EQ:FE-012") { codes[it] }.isEmpty())
        assertTrue(matchCached(equipment, "https://example.com") { codes[it] }.isEmpty())
    }

    @Test
    fun aWebsiteLinkOrLongTextIsNamedAsNotAnEquipmentCode() {
        assertTrue(isForeignCode("https://example.com/menu"))
        assertTrue(isForeignCode("WIFI:S:Factory;T:WPA;;"))
        assertTrue(isForeignCode("X".repeat(41)))
        // SafeStitch labels, even malformed ones, and plain codes and barcodes go on to be looked up.
        assertEquals(false, isForeignCode("SAFESTITCH:EQ:FE-012"))
        assertEquals(false, isForeignCode("SAFESTITCH:EQ:KNT:FE-012"))
        assertEquals(false, isForeignCode(" FE-012 "))
        assertEquals(false, isForeignCode("4006381333931"))
    }

    @Test
    fun onlyTheSellerMovesAMeetingAndInvitedPeopleAnswerIt() {
        val booked = parseJson(
            """{"status":"BOOKED","organiser":{"id":5},"participants":[
              {"user":{"id":5},"response":"ACCEPTED"},{"user":{"id":7},"response":"PENDING"},{"user":{"id":9},"response":"DECLINED"}]}""",
        ) as kotlinx.serialization.json.JsonObject
        // The organiser moves and cancels but has nothing to answer.
        assertEquals(MeetingRights(answer = null, changeTime = true, cancel = true), meetingRights(booked, 5, isCustomer = false, staff = true))
        // An invited colleague answers; with seller rights they may also move it.
        assertEquals(MeetingRights(answer = "PENDING", changeTime = true, cancel = true), meetingRights(booked, 7, isCustomer = false, staff = true))
        // The invited buyer answers and may cancel, but never moves the time.
        assertEquals(MeetingRights(answer = "DECLINED", changeTime = false, cancel = true), meetingRights(booked, 9, isCustomer = true, staff = false))
        // A colleague without seller rights who is not invited gets no buttons.
        assertEquals(MeetingRights(answer = null, changeTime = false, cancel = false), meetingRights(booked, 11, isCustomer = false, staff = false))
        // A request is answered by the seller's Accept/Decline, not by invitees; a closed meeting allows nothing.
        val requested = parseJson(booked.toString().replace("BOOKED", "REQUESTED")) as kotlinx.serialization.json.JsonObject
        assertEquals(null, meetingRights(requested, 9, isCustomer = true, staff = false).answer)
        val cancelled = parseJson(booked.toString().replace("BOOKED", "CANCELLED")) as kotlinx.serialization.json.JsonObject
        assertEquals(MeetingRights(answer = null, changeTime = false, cancel = false), meetingRights(cancelled, 5, isCustomer = false, staff = true))
    }

    @Test
    fun changingTheTimeKeepsTheMeetingsLength() {
        assertEquals(45, minutesBetween("2026-12-12T04:00:00Z", "2026-12-12T04:45:00Z"))
        assertEquals(null, minutesBetween("", "2026-12-12T04:45:00Z"))
    }

    @Test
    fun dashboardShowsMissingCostAsNotAvailableAndZeroAsZero() {
        assertEquals("Not available", figureText(null, "BDT"))
        assertEquals("BDT 0.00", figureText("0.00", "BDT"))
        assertEquals("1,000 pcs", figureText("1000", "pcs"))
    }
}
