package com.fearmikey.garage.data.sync

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/** An address that answers 200 with something other than the sync API's JSON (issue #164). */
class NotSyncApiTest {
    private lateinit var server: HttpServer
    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun answer(path: String, body: String, contentType: String? = null) {
        server.createContext(path) { ex ->
            contentType?.let { ex.responseHeaders.add("Content-Type", it) }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }

    private fun api(url: String = base) = GarageSyncApi(OkHttpClient(), url, "anna", "app-password", "device-1", 50, "1.8.0")

    private fun infoFailure(url: String = base) = assertThrows(NotSyncApiException::class.java) { api(url).info() }

    @Test
    fun webPageIsNamedInsteadOfTheJsonParserError() {
        answer("/", "<!DOCTYPE html>\n<html></html>", "text/html; charset=UTF-8")
        val e = infoFailure()
        assertTrue(e.webPage)
        assertNull(e.redirectedTo)
        assertTrue(e.message!!, "web page" in e.message!!)
        assertFalse(e.message!!, "JsonReader" in e.message!!)
    }

    @Test
    fun redirectToASignInPageShowsWhereItWentWithoutTheQuery() {
        answer("/login", "<!doctype html><html></html>")
        server.createContext("/status") { ex ->
            ex.responseHeaders.add("Location", "$base/login?next=secret")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        val e = infoFailure("$base/status")
        assertTrue(e.webPage)
        assertEquals("$base/login", e.redirectedTo)
        assertTrue(e.message!!, "(redirected to $base/login)" in e.message!!)
    }

    @Test
    fun otherNonJsonAnswersAreNotCalledAWebPage() {
        answer("/", "It works")
        assertFalse(infoFailure().webPage)
    }

    @Test
    fun emptyAndNonObjectAnswersAreRefusedToo() {
        answer("/api/sync/v1/info", "")
        answer("/list/api/sync/v1/info", "[]")
        assertFalse(infoFailure().webPage)
        assertFalse(infoFailure("$base/list").webPage)
    }

    @Test
    fun realAnswerStillParses() {
        answer("/", """{"apiVersion":1,"minApiVersion":1,"serverVersion":"1.4.1","serverTime":5,"empty":true}""", "application/json")
        assertEquals("1.4.1", api().info().serverVersion)
    }
}
