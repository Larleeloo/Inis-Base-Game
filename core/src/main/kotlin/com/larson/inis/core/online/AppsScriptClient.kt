package com.larson.inis.core.online

import com.larson.inis.core.InisJson
import com.larson.inis.core.model.GameState
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Result of any backend call. */
sealed class NetResult<out T> {
    data class Ok<T>(val value: T) : NetResult<T>()

    /** Someone else wrote first; [version]/[state] are the server's current truth. */
    data class Conflict(val version: Long, val state: GameState) : NetResult<Nothing>()

    data class Error(val message: String) : NetResult<Nothing>()
}

data class CreatedGame(val code: String, val version: Long)

data class RemoteGame(val version: Long, val state: GameState?)

/**
 * Client for the Google Apps Script web app (google-apps-script/Code.gs).
 *
 * Requests POST JSON as text/plain (an Apps Script quirk) and follow the 302 redirect
 * to script.googleusercontent.com that Apps Script always answers with.
 */
class AppsScriptClient(
    baseUrl: String,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    private val url = baseUrl.trim().trimEnd('/')

    fun healthCheck(): NetResult<Boolean> {
        return try {
            http.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                if (resp.isSuccessful && body.contains("\"ok\":true")) {
                    NetResult.Ok(true)
                } else {
                    NetResult.Error("Unexpected reply (HTTP ${resp.code})")
                }
            }
        } catch (e: Exception) {
            NetResult.Error(e.message ?: "Network error")
        }
    }

    fun create(state: GameState): NetResult<CreatedGame> = post(
        buildJsonObject {
            put("op", "create")
            put("state", InisJson.json.encodeToJsonElement(GameState.serializer(), state))
        },
    ) { obj ->
        NetResult.Ok(
            CreatedGame(
                code = obj.getValue("code").jsonPrimitive.content,
                version = obj.getValue("version").jsonPrimitive.long,
            ),
        )
    }

    /** Fetch state; [sinceVersion] enables cheap polling (null state = unchanged). */
    fun get(code: String, sinceVersion: Long? = null): NetResult<RemoteGame> = post(
        buildJsonObject {
            put("op", "get")
            put("code", code)
            if (sinceVersion != null) put("sinceVersion", sinceVersion)
        },
    ) { obj ->
        val unchanged = obj["unchanged"]?.jsonPrimitive?.boolean == true
        val version = obj.getValue("version").jsonPrimitive.long
        val state = if (unchanged) {
            null
        } else {
            InisJson.json.decodeFromJsonElement(GameState.serializer(), obj.getValue("state"))
        }
        NetResult.Ok(RemoteGame(version, state))
    }

    fun put(code: String, baseVersion: Long, state: GameState): NetResult<Long> = post(
        buildJsonObject {
            put("op", "put")
            put("code", code)
            put("baseVersion", baseVersion)
            put("state", InisJson.json.encodeToJsonElement(GameState.serializer(), state))
        },
    ) { obj ->
        NetResult.Ok(obj.getValue("version").jsonPrimitive.long)
    }

    // -------------------------------------------------------------- Internals

    private fun <T> post(body: JsonObject, parse: (JsonObject) -> NetResult<T>): NetResult<T> {
        return try {
            val request = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .build()
            http.newCall(request).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) return NetResult.Error("HTTP ${resp.code}")
                val obj = Json.parseToJsonElement(text).jsonObject
                val ok = obj["ok"]?.jsonPrimitive?.boolean == true
                if (!ok) {
                    if (obj["conflict"]?.jsonPrimitive?.boolean == true) {
                        val version = obj.getValue("version").jsonPrimitive.long
                        val state = InisJson.json.decodeFromJsonElement(
                            GameState.serializer(), obj.getValue("state"),
                        )
                        return NetResult.Conflict(version, state)
                    }
                    return NetResult.Error(
                        obj["error"]?.jsonPrimitive?.content ?: "Server error",
                    )
                }
                parse(obj)
            }
        } catch (e: Exception) {
            NetResult.Error(e.message ?: "Network error")
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
