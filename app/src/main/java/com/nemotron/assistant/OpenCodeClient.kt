package com.nemotron.assistant

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

class OpenCodeClient(private val baseUrl: String, private val token: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()

    fun close() {
        http.dispatcher.cancelAll()
        http.connectionPool.evictAll()
        http.dispatcher.executorService.shutdown()
    }

    private fun endpoint(path: String): String = baseUrl.trimEnd('/') + path

    // OpenCode V2 authenticates with HTTP Basic: username "opencode" and password
    // equal to the service password or the session token issued by /auth/connect/:code.
    private fun authHeader(): String {
        val raw = "opencode:$token".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    private fun build(method: String, path: String, json: String? = null): Request {
        val body = json?.toRequestBody("application/json; charset=utf-8".toMediaType())
        val b = Request.Builder()
            .url(endpoint(path))
            .header("Authorization", authHeader())
            .header("Accept", "application/json")
        return when (method) {
            "GET" -> b.get()
            "DELETE" -> b.delete(body)
            else -> b.post(body ?: "{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
        }.build()
    }

    private fun execute(req: Request): JSONObject {
        http.newCall(req).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${text.take(400)}")
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    suspend fun info(): JSONObject = withContext(Dispatchers.IO) {
        execute(build("GET", "/api/info"))
    }

    suspend fun createSession(title: String = "Voice Assistant"): JSONObject = withContext(Dispatchers.IO) {
        execute(build("POST", "/api/session", JSONObject().put("title", title).toString()))
    }

    suspend fun sendPrompt(sessionId: String, text: String): JSONObject = withContext(Dispatchers.IO) {
        execute(build("POST", "/api/session/$sessionId/prompt", JSONObject().put("text", text).toString()))
    }

    suspend fun replyPermission(sessionId: String, requestId: String, decision: String): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("decision", decision).toString()
            execute(build("POST", "/api/session/$sessionId/permission/$requestId/reply", body))
        }

    suspend fun interrupt(sessionId: String): JSONObject = withContext(Dispatchers.IO) {
        execute(build("POST", "/api/session/$sessionId/interrupt"))
    }

    suspend fun getConfig(url: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeader())
            .header("Accept", "application/json")
            .get()
            .build()
        execute(req)
    }

    suspend fun postConfig(url: String, json: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeader())
            .header("Accept", "application/json")
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    suspend fun subscribe(onEvent: (JSONObject) -> Unit) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(endpoint("/api/event"))
            .header("Authorization", authHeader())
            .header("Accept", "text/event-stream")
            .get()
            .build()
        val call = http.newCall(req)
        val cancelOnDispose = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Event stream HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Event stream had no body")
                val reader = InputStreamReader(body.byteStream(), Charsets.UTF_8).buffered()
                while (true) {
                    ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) {
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isNotEmpty() && payload != "[DONE]") {
                            try {
                                onEvent(JSONObject(payload))
                            } catch (e: Exception) {
                                Log.w("OpenCode", "Ignoring malformed event: ${payload.take(200)}", e)
                            }
                        }
                    }
                }
            }
        } finally {
            cancelOnDispose?.dispose()
            call.cancel()
        }
    }
}
