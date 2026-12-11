package com.safestitch.business.data

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonTest {
    @Test
    fun setPathWritesAnUploadedPhotoIdIntoTheRightChecklistItem() {
        val request = parseJson("""{"items":[{"key":"access","photo":null},{"key":"pressure","photo":null}]}""")
        val out = setPath(request, "items.1.photo", JsonPrimitive("file-2")).asObj()
        val items = out.objs("items")
        assertNull(items[0].strOrNull("photo"))
        assertEquals("file-2", items[1].str("photo"))
        assertEquals("pressure", items[1].str("key"))
    }

    @Test
    fun setPathAppendsHazardPhotosInOrder() {
        var request = parseJson("""{"title":"Blocked exit","photos":[]}""")
        request = setPath(request, "photos.[]", JsonPrimitive("a"))
        request = setPath(request, "photos.[]", JsonPrimitive("b"))
        assertEquals(listOf("a", "b"), request.asObj().strings("photos"))
        assertEquals("Blocked exit", request.asObj().str("title"))
    }

    @Test
    fun setPathCreatesAMissingArray() {
        val out = setPath(parseJson("""{"title":"x"}"""), "photos.[]", JsonPrimitive("a"))
        assertEquals(1, out.jsonObject["photos"]!!.jsonArray.size)
    }

    @Test
    fun setPathSetsATopLevelField() {
        val out = setPath(parseJson("""{"client_id":"k","body":""}"""), "attachment", JsonPrimitive("f"))
        assertEquals("f", out.asObj().str("attachment"))
        assertEquals("k", out.asObj().str("client_id"))
    }

    @Test
    fun bodyEncodesNestedValuesAndNulls() {
        val b = body("a" to 1, "m" to mapOf("x" to null, "y" to "z"), "l" to listOf(1, 2), "t" to true)
        assertEquals("""{"a":1,"m":{"x":null,"y":"z"},"l":[1,2],"t":true}""", b.toString())
    }

    @Test
    fun readersAreForgivingAboutMissingAndStringNumbers() {
        val o = parseJson("""{"n":"5","s":null,"b":true,"p":{"name":"","username":"ops1"}}""").asObj()
        assertEquals(5, o.int("n"))
        assertEquals(0, o.int("missing"))
        assertEquals("", o.str("s"))
        assertNull(o.strOrNull("s"))
        assertEquals(true, o.bool("b"))
        assertEquals("ops1", o.person("p"))
        assertEquals("", o.person("nobody"))
    }
}
