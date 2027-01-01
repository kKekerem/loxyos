/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai

import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Every company that speaks the "chat completions" interface (item 351: the user can add the key of any of them). The
 * conversation is kept in the blocks [AiChat] and [ClaudeEngine] use and is put into this interface's words when it is sent,
 * so a conversation is the same thing whoever answers it.
 */
class OpenEngine(private val key: String, private val model: String, private val host: String) : AiEngine {

    override fun models(): List<AiModel> {
        val c = open("/models")
        try {
            if (c.responseCode != 200) throw fault(c)
            val data = JSONObject(c.inputStream.bufferedReader().use(BufferedReader::readText)).getJSONArray("data")
            val all = (0 until data.length()).map { data.getJSONObject(it) }.filter { !OTHER_WORK.containsMatchIn(it.getString("id")) }
            // the newest first; a list without dates has the newest at its end
            val sorted = if (all.any { it.optLong("created") > 0 }) all.sortedByDescending { it.optLong("created") } else all.reversed()
            return sorted.take(MOST).map { m ->
                val id = m.getString("id")
                AiModel(id, m.optString("name").ifEmpty { id.removePrefix("models/") })
            }
        } catch (e: IOException) {
            throw AiException(AiFault.NO_NET, e.message)
        } catch (e: JSONException) {
            throw AiException(AiFault.OTHER, e.message)
        } finally {
            c.disconnect()
        }
    }

    override fun ask(history: JSONArray, system: String, tools: List<AiTool>, gone: () -> Boolean, say: (String) -> Unit, does: (String) -> Unit) {
        repeat(ROUNDS) {
            val turn = send(history, system, tools, gone, say)
            if (gone()) return
            if (turn.stop == "content_filter") throw AiException(AiFault.REFUSED)
            if (turn.stop == "length") {
                history.put(ClaudeEngine.message("assistant", turn.blocks(false)))
                throw AiException(AiFault.CUT)
            }
            history.put(ClaudeEngine.message("assistant", turn.blocks(true)))
            if (turn.calls.isEmpty()) return
            val results = JSONArray()
            for (call in turn.calls) results.put(useTool(call.id, call.name, call.input(), tools, does))
            history.put(ClaudeEngine.message("user", results))
        }
        throw AiException(AiFault.OTHER, "too many rounds")
    }

    private fun send(history: JSONArray, system: String, tools: List<AiTool>, gone: () -> Boolean, say: (String) -> Unit): OpenStream {
        val c = open("/chat/completions")
        val s = OpenStream(say)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body(history, system, tools).toString().toByteArray()) }
            if (c.responseCode != 200) throw fault(c)
            c.inputStream.bufferedReader().use { r ->
                while (!gone() && !s.done) s.line(r.readLine() ?: break)
            }
            // not every company says that it is done, but all say why they stopped
            if (!s.done && s.stop == null && !gone()) throw AiException(AiFault.NO_NET, "the stream ended early")
            return s
        } catch (e: IOException) {
            if (gone()) return s
            throw AiException(AiFault.NO_NET, e.message)
        } finally {
            c.disconnect()
        }
    }

    internal fun body(history: JSONArray, system: String, tools: List<AiTool>): JSONObject {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        for (i in 0 until history.length()) put(history.getJSONObject(i), messages)
        val b = JSONObject().put("model", model).put("stream", true).put("messages", messages)
        if (tools.isNotEmpty()) {
            val list = JSONArray()
            for (t in tools) {
                list.put(
                    JSONObject().put("type", "function")
                        .put("function", JSONObject().put("name", t.name).put("description", t.about).put("parameters", t.input))
                )
            }
            b.put("tools", list)
        }
        return b
    }

    /** One message of the conversation in this interface's words; what tools answered are messages of their own there. */
    private fun put(m: JSONObject, out: JSONArray) {
        val blocks = m.getJSONArray("content")
        val words = StringBuilder()
        val parts = JSONArray()
        val calls = JSONArray()
        var seen = false
        for (i in 0 until blocks.length()) {
            val b = blocks.getJSONObject(i)
            when (b.optString("type")) {
                "text" -> {
                    if (words.isNotEmpty()) words.append('\n')
                    words.append(b.getString("text"))
                    parts.put(JSONObject().put("type", "text").put("text", b.getString("text")))
                }
                "image" -> {
                    seen = true
                    val s = b.getJSONObject("source")
                    val at = "data:" + s.getString("media_type") + ";base64," + s.getString("data")
                    parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", at)))
                }
                "tool_use" -> {
                    val call = JSONObject().put("id", b.getString("id")).put("type", "function")
                        .put("function", JSONObject().put("name", b.getString("name")).put("arguments", b.getJSONObject("input").toString()))
                    b.optJSONObject(EXTRA)?.let { call.put(EXTRA, it) }
                    calls.put(call)
                }
                "tool_result" -> out.put(JSONObject().put("role", "tool").put("tool_call_id", b.getString("tool_use_id")).put("content", b.optString("content")))
            }
        }
        if (words.isEmpty() && !seen && calls.length() == 0) return
        val message = JSONObject().put("role", m.getString("role"))
        message.put("content", if (seen) parts else if (words.isEmpty()) JSONObject.NULL else words.toString())
        if (calls.length() > 0) message.put("tool_calls", calls)
        out.put(message)
    }

    private fun open(path: String): HttpURLConnection {
        val c = URL(host + path).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 90_000
        c.instanceFollowRedirects = false
        c.setRequestProperty("Authorization", "Bearer $key")
        return c
    }

    private fun fault(c: HttpURLConnection): AiException {
        val text = c.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
        return OpenStream.fault(c.responseCode, OpenStream.error(text))
    }

    companion object {
        /** What a company wants back with a tool's call although it means nothing here. */
        internal const val EXTRA = "extra_content"
        private const val ROUNDS = 8
        private const val MOST = 30
        /** Models for something else than a conversation. */
        private val OTHER_WORK =
            Regex("embed|tts|whisper|audio|realtime|transcri|image|dall-e|moderation|sora|video|veo|ocr|guard|instruct|aqa|lyria|live|robotics|speech|music", RegexOption.IGNORE_CASE)
    }
}

/** An answer as it arrives: text and the tools the model wants, in pieces. */
internal class OpenStream(private val say: (String) -> Unit) {
    class Call {
        var id = ""
        var name = ""
        val json = StringBuilder()
        var extra: JSONObject? = null

        fun input(): JSONObject? = if (json.isBlank()) JSONObject() else try {
            JSONObject(json.toString())
        } catch (e: JSONException) {
            null
        }
    }

    private val text = StringBuilder()
    val calls = ArrayList<Call>()
    var stop: String? = null
        private set
    var done = false
        private set

    fun line(line: String) {
        if (!line.startsWith("data:")) return
        val d = line.substring(5).trim()
        if (d == "[DONE]") {
            done = true
            return
        }
        val e = try {
            JSONObject(d)
        } catch (x: JSONException) {
            throw AiException(AiFault.OTHER, "unreadable event")
        }
        if (!e.isNull("error")) throw fault(0, e.optJSONObject("error") ?: JSONObject().put("message", e.get("error").toString()))
        val c = e.optJSONArray("choices")?.optJSONObject(0) ?: return
        c.optJSONObject("delta")?.let { piece ->
            val t = piece.word("content")
            if (t.isNotEmpty()) {
                text.append(t)
                say(t)
            }
            val list = piece.optJSONArray("tool_calls") ?: return@let
            for (i in 0 until list.length()) take(list.getJSONObject(i))
        }
        c.word("finish_reason").let { if (it.isNotEmpty()) stop = it }
    }

    private fun take(t: JSONObject) {
        val at = t.optInt("index", -1)
        val id = t.word("id")
        val call = when {
            at >= 0 -> {
                while (calls.size <= at) calls.add(Call())
                calls[at]
            }
            // without a number a new name is a new call
            id.isNotEmpty() || calls.isEmpty() -> Call().also { calls.add(it) }
            else -> calls.last()
        }
        if (id.isNotEmpty()) call.id = id
        t.optJSONObject(OpenEngine.EXTRA)?.let { call.extra = it }
        val f = t.optJSONObject("function") ?: return
        if (call.name.isEmpty()) call.name = f.word("name")
        call.json.append(f.word("arguments"))
    }

    /** The answer as the conversation keeps it. */
    fun blocks(tools: Boolean): JSONArray {
        val out = JSONArray()
        if (text.isNotBlank()) out.put(JSONObject().put("type", "text").put("text", text.toString()))
        if (tools) {
            calls.forEachIndexed { i, c ->
                if (c.id.isEmpty()) c.id = "call_$i"
                val b = JSONObject().put("type", "tool_use").put("id", c.id).put("name", c.name).put("input", c.input() ?: JSONObject())
                c.extra?.let { b.put(OpenEngine.EXTRA, it) }
                out.put(b)
            }
        }
        if (out.length() == 0) out.put(JSONObject().put("type", "text").put("text", "…"))
        return out
    }

    companion object {
        /** A string that may be missing or null. */
        private fun JSONObject.word(name: String) = if (isNull(name)) "" else optString(name)

        /** The error of an answer: an object, or the first of a list. */
        fun error(body: String): JSONObject? = try {
            (if (body.trimStart().startsWith("[")) JSONArray(body).optJSONObject(0) else JSONObject(body))?.let { it.optJSONObject("error") ?: it }
        } catch (e: JSONException) {
            null
        }

        fun fault(code: Int, error: JSONObject?): AiException {
            val says = error?.word("message").orEmpty()
            val kind = error?.let { it.word("code") + " " + it.word("type") }.orEmpty()
            return when {
                "insufficient_quota" in kind || "credit" in says.lowercase() && code in 400..429 -> AiException(AiFault.NO_CREDIT, says)
                // some say 400 to a wrong key
                "invalid_api_key" in kind || code == 400 && "api key" in says.lowercase() -> AiException(AiFault.BAD_KEY, says)
                code == 400 && "context_length" in kind -> AiException(AiFault.TOO_LONG, says)
                else -> ClaudeEngine.fault(code, "", says)
            }
        }
    }
}
