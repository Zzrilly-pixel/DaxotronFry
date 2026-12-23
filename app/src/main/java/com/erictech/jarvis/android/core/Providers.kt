package com.erictech.jarvis.android.core

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One tool the model may call. [params] is a JSON-schema object. */
data class ToolDecl(val name: String, val description: String, val params: JSONObject)
data class ToolCall(val id: String, val name: String, val args: JSONObject)

sealed class Turn {
    class User(val text: String, val imageJpeg: ByteArray? = null) : Turn()
    /** [raw] keeps a provider's own message parts (Gemini thought signatures must be sent back unchanged). */
    class Assistant(val text: String, val calls: List<ToolCall>, val raw: Any? = null) : Turn()
    class ToolResult(val callId: String, val name: String, val result: String) : Turn()
}

class Reply(val text: String, val calls: List<ToolCall>, val raw: Any? = null)

/** kind: key | quota | network | blocked | other. [code] carries the HTTP status when there was one. Messages never contain the API key. */
class ProviderError(val kind: String, message: String, val code: Int = 0) : Exception(message)

interface ChatProvider {
    /** Blocking: call from a background thread. Only the newest user image in [history] is sent. */
    fun complete(system: String, history: List<Turn>, tools: List<ToolDecl>): Reply
}

internal object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /**
     * Performs a request and returns (status, raw body). Throws [ProviderError] with kind "network" only when the
     * request never reached the server; a transient connection failure is retried a couple of times first.
     */
    fun raw(method: String, url: String, headers: Map<String, String>, body: String? = null): Pair<Int, String> {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        when (method.uppercase()) {
            "GET" -> if (body == null) b.get() else b.method("GET", body.toRequestBody(JSON))
            "HEAD" -> b.head()
            // Everything else (POST/PUT/PATCH/DELETE) carries a body; GitHub needs a body even on DELETE.
            else -> b.method(method.uppercase(), (body ?: "").toRequestBody(JSON))
        }
        var last: IOException? = null
        for (attempt in 1..3) {
            try {
                client.newCall(b.build()).execute().use { r -> return r.code to (r.body?.string() ?: "") }
            } catch (e: IOException) {
                last = e
                if (attempt < 3) try { Thread.sleep(400L * attempt) } catch (i: InterruptedException) { Thread.currentThread().interrupt(); break }
            }
        }
        throw ProviderError("network", "Network problem: ${last?.message ?: last?.javaClass?.simpleName ?: "unreachable"}")
    }

    /** Same as [raw] but throws for a non-2xx status. Returns the body as text. */
    fun request(method: String, url: String, headers: Map<String, String>, body: String? = null): String {
        val (code, text) = raw(method, url, headers, body)
        if (code !in 200..299) throw error(code, text)
        return text
    }

    fun post(url: String, headers: Map<String, String>, body: JSONObject): JSONObject = parse(request("POST", url, headers, body.toString()))

    fun get(url: String, headers: Map<String, String> = emptyMap()): JSONObject = parse(request("GET", url, headers))

    private fun parse(text: String): JSONObject = try { JSONObject(text) } catch (e: org.json.JSONException) { throw ProviderError("other", "The provider sent something I couldn't read.") }

    fun error(code: Int, body: String): ProviderError {
        val msg = try {
            val o = JSONObject(body)
            val e = o.opt("error")
            when (e) { is JSONObject -> e.optString("message"); is String -> e; else -> "" }
        } catch (ex: Exception) { "" }.take(300)
        return when (code) {
            401, 403 -> ProviderError("key", "The provider rejected the API key ($code). Check it in Settings.", code)
            400 -> if (msg.contains("API key", true)) ProviderError("key", "The API key looks invalid.", code) else ProviderError("other", "Request error: $msg", code)
            429 -> ProviderError("quota", "Rate limit or quota reached (429). Free allowances run out; try again later or check your plan.", code)
            else -> ProviderError("other", "Provider error $code: $msg", code)
        }
    }
}

private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

/** Only the last user turn that carries a picture keeps it: older frames would cost tokens for nothing. */
private fun lastImageIndex(h: List<Turn>): Int = h.indexOfLast { it is Turn.User && it.imageJpeg != null }

/** Gemini's generationConfig from the user's Settings knobs; null when they left everything at the provider default. */
private fun generationConfig(): JSONObject? {
    val g = JSONObject()
    if (Prefs.temperature >= 0f) g.put("temperature", Prefs.temperature.toDouble())
    if (Prefs.maxTokens > 0) g.put("maxOutputTokens", Prefs.maxTokens)
    return if (g.length() == 0) null else g
}

/** Adds temperature / max_tokens to an OpenAI-style body when the user set them (defaults: leave it to the provider). */
private fun tuneBody(body: JSONObject) {
    if (Prefs.temperature >= 0f) body.put("temperature", Prefs.temperature.toDouble())
    if (Prefs.maxTokens > 0) body.put("max_tokens", Prefs.maxTokens)
}

// ---------------------------------------------------------------- Gemini
class GeminiChat(private val key: String, private val model: String) : ChatProvider {
    override fun complete(system: String, history: List<Turn>, tools: List<ToolDecl>): Reply {
        val contents = JSONArray()
        val img = lastImageIndex(history)
        var i = 0
        while (i < history.size) {
            val t = history[i]
            when (t) {
                is Turn.User -> {
                    val parts = JSONArray().put(JSONObject().put("text", t.text))
                    if (i == img && t.imageJpeg != null) {
                        parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", b64(t.imageJpeg))))
                    }
                    contents.put(JSONObject().put("role", "user").put("parts", parts))
                }
                is Turn.Assistant -> {
                    val raw = t.raw
                    val parts = if (raw is JSONArray) raw else JSONArray().apply {
                        if (t.text.isNotBlank()) put(JSONObject().put("text", t.text))
                        t.calls.forEach { put(JSONObject().put("functionCall", JSONObject().put("name", it.name).put("args", it.args))) }
                    }
                    contents.put(JSONObject().put("role", "model").put("parts", parts))
                }
                is Turn.ToolResult -> {
                    val parts = JSONArray()
                    while (i < history.size && history[i] is Turn.ToolResult) {
                        val r = history[i] as Turn.ToolResult
                        parts.put(JSONObject().put("functionResponse", JSONObject().put("name", r.name).put("response", JSONObject().put("result", r.result))))
                        i++
                    }
                    i--
                    contents.put(JSONObject().put("role", "user").put("parts", parts))
                }
            }
            i++
        }
        val body = JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))).put("contents", contents)
        generationConfig()?.let { body.put("generationConfig", it) }
        if (tools.isNotEmpty()) {
            val decls = JSONArray()
            tools.forEach { decls.put(JSONObject().put("name", it.name).put("description", it.description).put("parameters", it.params)) }
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)))
        }
        val res = Http.post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", mapOf("x-goog-api-key" to key), body)
        val block = res.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        if (block.isNotEmpty()) throw ProviderError("blocked", "Gemini blocked the request ($block).")
        val parts = res.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (k in 0 until parts.length()) {
            val p = parts.getJSONObject(k)
            if (p.optBoolean("thought", false)) continue
            if (p.has("text")) text.append(p.getString("text"))
            p.optJSONObject("functionCall")?.let { fc ->
                calls.add(ToolCall("call-${System.nanoTime()}-$k", fc.getString("name"), fc.optJSONObject("args") ?: JSONObject()))
            }
        }
        return Reply(text.toString().trim(), calls, parts)
    }
}

// ---------------------------------------------------------------- Claude
class ClaudeChat(private val key: String, private val model: String) : ChatProvider {
    override fun complete(system: String, history: List<Turn>, tools: List<ToolDecl>): Reply {
        val msgs = JSONArray()
        val img = lastImageIndex(history)
        var i = 0
        while (i < history.size) {
            val t = history[i]
            when (t) {
                is Turn.User -> {
                    val c = JSONArray()
                    if (i == img && t.imageJpeg != null) {
                        c.put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64(t.imageJpeg))))
                    }
                    c.put(JSONObject().put("type", "text").put("text", t.text))
                    msgs.put(JSONObject().put("role", "user").put("content", c))
                }
                is Turn.Assistant -> {
                    val c = JSONArray()
                    if (t.text.isNotBlank()) c.put(JSONObject().put("type", "text").put("text", t.text))
                    t.calls.forEach { c.put(JSONObject().put("type", "tool_use").put("id", it.id).put("name", it.name).put("input", it.args)) }
                    msgs.put(JSONObject().put("role", "assistant").put("content", c))
                }
                is Turn.ToolResult -> {
                    val c = JSONArray()
                    while (i < history.size && history[i] is Turn.ToolResult) {
                        val r = history[i] as Turn.ToolResult
                        c.put(JSONObject().put("type", "tool_result").put("tool_use_id", r.callId).put("content", r.result))
                        i++
                    }
                    i--
                    msgs.put(JSONObject().put("role", "user").put("content", c))
                }
            }
            i++
        }
        val maxTok = if (Prefs.maxTokens in 1..32000) Prefs.maxTokens else 1024
        val body = JSONObject().put("model", model).put("max_tokens", maxTok).put("system", system).put("messages", msgs)
        if (Prefs.temperature in 0f..1f) body.put("temperature", Prefs.temperature.toDouble())
        if (tools.isNotEmpty()) {
            val arr = JSONArray()
            tools.forEach { arr.put(JSONObject().put("name", it.name).put("description", it.description).put("input_schema", it.params)) }
            body.put("tools", arr)
        }
        val res = Http.post("https://api.anthropic.com/v1/messages", mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), body)
        val content = res.optJSONArray("content") ?: JSONArray()
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (k in 0 until content.length()) {
            val b = content.getJSONObject(k)
            when (b.optString("type")) {
                "text" -> text.append(b.optString("text"))
                "tool_use" -> calls.add(ToolCall(b.getString("id"), b.getString("name"), b.optJSONObject("input") ?: JSONObject()))
            }
        }
        return Reply(text.toString().trim(), calls)
    }
}

// ------------------------------- OpenAI and every OpenAI-compatible provider (OpenRouter, Groq, DeepSeek, ... , local servers)
class OpenAIChat(private val provider: Provider, private val key: String, private val model: String) : ChatProvider {
    private val baseUrl: String = Prefs.baseUrl(provider)

    override fun complete(system: String, history: List<Turn>, tools: List<ToolDecl>): Reply {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        val img = lastImageIndex(history)
        history.forEachIndexed { i, t ->
            when (t) {
                is Turn.User -> {
                    if (i == img && t.imageJpeg != null) {
                        val c = JSONArray()
                            .put(JSONObject().put("type", "text").put("text", t.text))
                            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + b64(t.imageJpeg))))
                        msgs.put(JSONObject().put("role", "user").put("content", c))
                    } else {
                        msgs.put(JSONObject().put("role", "user").put("content", t.text))
                    }
                }
                is Turn.Assistant -> {
                    val m = JSONObject().put("role", "assistant").put("content", if (t.text.isBlank()) JSONObject.NULL else t.text)
                    if (t.calls.isNotEmpty()) {
                        val tc = JSONArray()
                        t.calls.forEach {
                            tc.put(JSONObject().put("id", it.id).put("type", "function")
                                .put("function", JSONObject().put("name", it.name).put("arguments", it.args.toString())))
                        }
                        m.put("tool_calls", tc)
                    }
                    msgs.put(m)
                }
                is Turn.ToolResult -> msgs.put(JSONObject().put("role", "tool").put("tool_call_id", t.callId).put("content", t.result))
            }
        }
        val body = JSONObject().put("model", model).put("messages", msgs)
        tuneBody(body)
        if (tools.isNotEmpty()) {
            val arr = JSONArray()
            tools.forEach {
                arr.put(JSONObject().put("type", "function").put("function",
                    JSONObject().put("name", it.name).put("description", it.description).put("parameters", it.params)))
            }
            body.put("tools", arr)
        }
        val headers = buildMap {
            if (key.isNotBlank()) put("Authorization", "Bearer $key")
            // OpenRouter likes these for attribution/ranking; harmless for other providers we don't add them to.
            if (provider == Provider.OPENROUTER) { put("HTTP-Referer", "https://github.com/Daxotron"); put("X-Title", "DaxotronQa") }
        }
        val res = Http.post(baseUrl.trimEnd('/') + "/chat/completions", headers, body)
        val msg = res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            ?: throw ProviderError("other", "The provider sent no answer.")
        val calls = ArrayList<ToolCall>()
        val tcs = msg.optJSONArray("tool_calls")
        if (tcs != null) for (k in 0 until tcs.length()) {
            val c = tcs.getJSONObject(k)
            val f = c.getJSONObject("function")
            val args = try { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
            calls.add(ToolCall(c.optString("id", "call-$k"), f.getString("name"), args))
        }
        val content = if (msg.isNull("content")) "" else msg.optString("content", "")
        return Reply(content.trim(), calls)
    }
}

object ProviderFactory {
    /** Never throws; returns the provider or an error string for the user. */
    fun create(p: Provider): Pair<ChatProvider?, String?> {
        val key = Prefs.apiKey(p)
        if (p != Provider.LOCAL && key.isBlank()) return Pair(null, "No ${p.label} API key yet. Add one in Settings.")
        val model = Prefs.model(p)
        val chat: ChatProvider = when (p.kind) {
            ProviderKind.GEMINI -> GeminiChat(key, model)
            ProviderKind.ANTHROPIC -> ClaudeChat(key, model)
            ProviderKind.OPENAI -> OpenAIChat(p, key, model)
        }
        return Pair(chat, null)
    }
}
