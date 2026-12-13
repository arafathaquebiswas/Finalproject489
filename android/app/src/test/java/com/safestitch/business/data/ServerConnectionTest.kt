package com.safestitch.business.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class ServerConnectionTest {
    private lateinit var server: MockWebServer
    private var unauthorized = 0
    private lateinit var api: ApiClient

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
        api = ApiClient({ server.url("/").toString() }, { "sst_test" }) { unauthorized++ }
    }

    @After
    fun stop() {
        runCatching { server.shutdown() }
    }

    private fun failure(block: suspend () -> Unit): ApiException = runBlocking {
        try {
            block()
            fail("Expected an ApiException")
            throw IllegalStateException()
        } catch (e: ApiException) {
            e
        }
    }

    @Test
    fun sendsTheTokenAndDropsEmptyQueryValues() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"results":[]}"""))
        val out = api.get("threads/", mapOf("business" to null, "kind" to "", "limit" to 50)).asObj()
        val request = server.takeRequest()
        assertEquals("/api/v1/threads/?limit=50", request.path)
        assertEquals("Bearer sst_test", request.getHeader("Authorization"))
        assertTrue(out.objs("results").isEmpty())
    }

    @Test
    fun fieldErrorsAreKeptPerField() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"quantity":["Enter a whole number of pieces."]}"""))
        val e = failure { api.post("orders/", body("quantity" to "2.5")) }
        assertEquals(400, e.status)
        assertEquals("Enter a whole number of pieces.", e.message)
        assertEquals("Enter a whole number of pieces.", e.fieldErrors["quantity"])
        assertFalse(e.isTransient)
    }

    @Test
    fun aConflictKeepsTheWholeBodyForMeetingClashes() {
        server.enqueue(
            MockResponse().setResponseCode(409)
                .setBody("""{"detail":"This time clashes with another meeting.","conflicts":[{"meeting":4,"title":"Fit review","people":["Seller One"]}]}"""),
        )
        val e = failure { api.post("meetings/", body()) }
        assertTrue(e.isConflict)
        assertEquals("This time clashes with another meeting.", e.message)
        val clash = e.raw!!.asObj().objs("conflicts").single()
        assertEquals(listOf("Seller One"), clash.strings("people"))
    }

    @Test
    fun anEndedSessionIsReportedOnceButNotForAWrongPassword() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":"Invalid token."}"""))
        failure { api.get("me/") }
        assertEquals(1, unauthorized)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":"Wrong username or password."}"""))
        val e = failure { api.post("auth/login/", body("username" to "a", "password" to "b")) }
        assertEquals("Wrong username or password.", e.message)
        assertEquals(1, unauthorized)
    }

    @Test
    fun serverErrorsWithoutABodyAreTransient() {
        server.enqueue(MockResponse().setResponseCode(503))
        val e = failure { api.get("dashboard/summary/") }
        assertTrue(e.isTransient)
        assertTrue(e.message.contains("503"))
    }

    @Test
    fun anUnreachableServerIsStatusZero() {
        server.shutdown()
        val e = failure { api.get("me/") }
        assertEquals(0, e.status)
        assertTrue(e.isNetwork)
        assertTrue(e.isTransient)
    }

    @Test
    fun uploadsAreMultipartWithTheirFields() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"f1"}"""))
        val file = File.createTempFile("photo", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            val out = api.upload("files/", file, "exit.jpg", "image/jpeg", mapOf("purpose" to "HAZARD", "business" to 3, "client_ref" to "k:0")).asObj()
            assertEquals("f1", out.str("id"))
            val request = server.takeRequest()
            val sent = request.body.readUtf8()
            assertTrue(request.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
            assertTrue(sent.contains("filename=\"exit.jpg\""))
            assertTrue(sent.contains("name=\"client_ref\"") && sent.contains("k:0"))
            assertTrue(sent.contains("name=\"purpose\"") && sent.contains("HAZARD"))
        } finally {
            file.delete()
        }
    }
}
