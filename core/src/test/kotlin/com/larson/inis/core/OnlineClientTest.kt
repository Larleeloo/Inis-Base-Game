package com.larson.inis.core

import com.larson.inis.core.model.GameAction
import com.larson.inis.core.online.AppsScriptClient
import com.larson.inis.core.online.NetResult
import com.larson.inis.core.session.OnlineSession
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Drives the online client and session against an in-memory fake of the Apps Script
 * backend (same protocol as google-apps-script/Code.gs, including redirects).
 */
class OnlineClientTest {

    /** Minimal reimplementation of Code.gs semantics. */
    private class FakeBackend : Dispatcher() {
        val files = mutableMapOf<String, Pair<Long, String>>() // code -> (version, stateJson)
        var nextCode = "ABCDE"

        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.method == "GET") return json("""{"ok":true,"service":"inis-games"}""")
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            return when (body.getValue("op").jsonPrimitive.content) {
                "create" -> {
                    val code = nextCode
                    files[code] = 1L to body.getValue("state").toString()
                    json("""{"ok":true,"code":"$code","version":1}""")
                }
                "get" -> {
                    val code = body.getValue("code").jsonPrimitive.content
                    val (version, state) = files[code]
                        ?: return json("""{"ok":false,"error":"No game with code $code"}""")
                    val since = body["sinceVersion"]?.jsonPrimitive?.long
                    if (since == version) {
                        json("""{"ok":true,"unchanged":true,"version":$version}""")
                    } else {
                        json("""{"ok":true,"version":$version,"state":$state}""")
                    }
                }
                "put" -> {
                    val code = body.getValue("code").jsonPrimitive.content
                    val (version, state) = files[code]
                        ?: return json("""{"ok":false,"error":"No game with code $code"}""")
                    val base = body.getValue("baseVersion").jsonPrimitive.long
                    if (base != version) {
                        json("""{"ok":false,"conflict":true,"version":$version,"state":$state}""")
                    } else {
                        files[code] = (version + 1) to body.getValue("state").toString()
                        json("""{"ok":true,"version":${version + 1}}""")
                    }
                }
                else -> json("""{"ok":false,"error":"unknown op"}""")
            }
        }

        private fun json(s: String) = MockResponse()
            .setHeader("Content-Type", "application/json")
            .setBody(s)
    }

    @Test
    fun createGetPutRoundTrip() {
        val server = MockWebServer()
        server.dispatcher = FakeBackend()
        server.start()
        try {
            val client = AppsScriptClient(server.url("/exec").toString())

            val lobby = TestDriver.lobby(2)
            val created = client.create(lobby)
            assertIs<NetResult.Ok<com.larson.inis.core.online.CreatedGame>>(created)
            val code = created.value.code

            val fetched = client.get(code)
            assertIs<NetResult.Ok<com.larson.inis.core.online.RemoteGame>>(fetched)
            assertEquals(lobby, fetched.value.state)

            // Cheap poll: unchanged.
            val unchanged = client.get(code, sinceVersion = 1L)
            assertIs<NetResult.Ok<com.larson.inis.core.online.RemoteGame>>(unchanged)
            assertEquals(null, unchanged.value.state)

            // Write v2.
            val started = TestDriver.started(2)
            val put = client.put(code, 1L, started)
            assertIs<NetResult.Ok<Long>>(put)
            assertEquals(2L, put.value)

            // Stale write conflicts and returns the server truth.
            val conflict = client.put(code, 1L, lobby)
            assertIs<NetResult.Conflict>(conflict)
            assertEquals(2L, conflict.version)
            assertEquals(started, conflict.state)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun sessionSubmitAppliesEngineAndUploads() = runBlocking {
        val server = MockWebServer()
        val backend = FakeBackend()
        server.dispatcher = backend
        server.start()
        try {
            val client = AppsScriptClient(server.url("/exec").toString())

            // Host creates a lobby with themselves already seated.
            var lobby = TestDriver.lobby(1)
            lobby = lobby.copy(
                players = lobby.players.map { it.copy(deviceId = "host-device") },
            )
            val created = client.create(lobby) as NetResult.Ok
            val session = OnlineSession(
                client = client,
                code = created.value.code,
                deviceId = "host-device",
                scope = this,
                initialVersion = created.value.version,
                initialState = lobby,
            )
            assertEquals(0, session.mySeat)

            // A second player joins through the session.
            session.submit(-1, GameAction.Join("P1", "guest-device"))
            assertEquals(2, session.state.value!!.players.size)
            assertEquals(2L, backend.files.getValue(created.value.code).first)

            // The guest's own session sees the update via refresh.
            val guest = OnlineSession(
                client = client,
                code = created.value.code,
                deviceId = "guest-device",
                scope = this,
                initialVersion = 1L,
                initialState = lobby,
            )
            guest.refresh()
            assertEquals(2, guest.state.value!!.players.size)
            assertEquals(1, guest.mySeat)

            // Conflicting write from a stale session surfaces an error and adopts truth.
            val stale = OnlineSession(
                client = client,
                code = created.value.code,
                deviceId = "host-device",
                scope = this,
                initialVersion = 1L,
                initialState = lobby,
            )
            stale.submit(-1, GameAction.Join("P2", "third-device"))
            assertNotNull(stale.error.value)
            assertEquals(2, stale.state.value!!.players.size)
            assertTrue(stale.state.value!!.players.any { it.deviceId == "guest-device" })
        } finally {
            server.shutdown()
        }
    }
}
