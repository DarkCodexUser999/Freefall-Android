package freefall.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

enum class Vendor(val title: String, val baseUrl: String, val defaultModel: String, val needsKey: Boolean) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-6-luna", true),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "anthropic/claude-haiku-5.5", true),
    ANTHROPIC("Anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", true),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-3.1-flash-lite", true),
    CUSTOM("Your own server", "", "", false),
}

data class ModelConfig(val vendor: Vendor, val model: String, val apiKey: String, val baseUrl: String = vendor.baseUrl) {
    val space get() = Space.of(model)

    /** What is wrong with this setup in plain words, or null when it can run. */
    fun problem(): String? = when {
        model.isBlank() -> "Choose a model in Settings."
        vendor.needsKey && apiKey.isBlank() -> "Add your ${vendor.title} API key in Settings."
        !Endpoints.allowed(baseUrl) -> "The server address must start with https://, or be on your own network."
        else -> null
    }
}

object Endpoints {
    /** https anywhere; plain http only to this phone or a private network address. */
    fun allowed(baseUrl: String): Boolean {
        val uri = runCatching { URI(baseUrl) }.getOrNull() ?: return false
        val host = uri.host ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> host == "localhost" || privateAddress(host)
            else -> false
        }
    }

    private fun privateAddress(host: String): Boolean {
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || parts[0] == 127 ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31)
    }
}

/** Streams the model's reply. [onText] may block: a line can wait for the user to confirm it. */
interface Planner {
    @Throws(IOException::class)
    fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit)

    /** Ends a running [stream] from another thread. */
    fun cancel()
}

class HttpPlanner(private val config: ModelConfig) : Planner {
    @Volatile private var open: HttpURLConnection? = null

    override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
        val anthropic = config.vendor == Vendor.ANTHROPIC
        val path = if (anthropic) "/messages" else "/chat/completions"
        val connection = URI(config.baseUrl.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
        open = connection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.instanceFollowRedirects = false // never carry the key to another host
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "text/event-stream")
            if (anthropic) {
                connection.setRequestProperty("x-api-key", config.apiKey)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
            } else if (config.apiKey.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            }
            val body = Payloads.build(config, system, user, jpegBase64).toString().toByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            if (connection.responseCode != 200) throw IOException(failure(connection))
            var finished = false
            connection.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") {
                        finished = true
                        break
                    }
                    val event = Payloads.read(data, anthropic)
                    event.text?.let(onText)
                    if (event.finished) finished = true
                }
            }
            if (!finished) throw IOException("the connection closed before the reply was complete")
        } finally {
            open = null
            connection.disconnect()
        }
    }

    override fun cancel() {
        open?.disconnect()
    }

    private fun failure(connection: HttpURLConnection): String {
        val body = connection.errorStream?.bufferedReader()?.use { it.readText().take(4000) }.orEmpty()
        val detail = runCatching {
            val error = JSONObject(body).get("error")
            if (error is JSONObject) error.optString("message") else error.toString()
        }.getOrDefault("")
        val safe = if (config.apiKey.isBlank()) detail else detail.replace(config.apiKey, "[key]")
        return when (connection.responseCode) {
            401, 403 -> "${config.vendor.title} refused the API key."
            404 -> "${config.vendor.title} does not know the model \"${config.model}\"."
            429 -> "${config.vendor.title} says you have reached a usage limit."
            else -> "${config.vendor.title} answered with error ${connection.responseCode}. ${safe.take(200)}".trim()
        }
    }
}

internal data class StreamEvent(val text: String? = null, val finished: Boolean = false)

internal object Payloads {
    private const val MAX_TOKENS = 4000

    fun build(config: ModelConfig, system: String, user: String, jpegBase64: String?): JSONObject =
        if (config.vendor == Vendor.ANTHROPIC) anthropic(config, system, user, jpegBase64)
        else chat(config, system, user, jpegBase64)

    private fun anthropic(config: ModelConfig, system: String, user: String, jpegBase64: String?): JSONObject {
        val content = JSONArray()
        if (jpegBase64 != null) {
            val source = JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", jpegBase64)
            content.put(JSONObject().put("type", "image").put("source", source))
        }
        content.put(JSONObject().put("type", "text").put("text", user))
        return JSONObject()
            .put("model", config.model)
            .put("max_tokens", MAX_TOKENS)
            .put("system", system)
            .put("stream", true)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
    }

    private fun chat(config: ModelConfig, system: String, user: String, jpegBase64: String?): JSONObject {
        val content = JSONArray()
        if (jpegBase64 != null) {
            val url = JSONObject().put("url", "data:image/jpeg;base64,$jpegBase64")
            content.put(JSONObject().put("type", "image_url").put("image_url", url))
        }
        content.put(JSONObject().put("type", "text").put("text", user))
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", content))
        return JSONObject()
            .put("model", config.model)
            .put("stream", true)
            .put("messages", messages)
            // OpenAI's reasoning models refuse max_tokens; the compatible servers may not know the new name.
            .put(if (config.vendor == Vendor.OPENAI) "max_completion_tokens" else "max_tokens", MAX_TOKENS)
    }

    fun read(data: String, anthropic: Boolean): StreamEvent {
        val event = try {
            JSONObject(data)
        } catch (e: org.json.JSONException) {
            throw IOException("the model server sent something unreadable")
        }
        event.optJSONObject("error")?.let { throw IOException("The model reported an error: " + it.optString("message").take(200)) }
        if (anthropic) {
            return when (event.optString("type")) {
                "content_block_delta" -> StreamEvent(text = string(event.optJSONObject("delta"), "text"))
                "message_stop" -> StreamEvent(finished = true)
                else -> StreamEvent()
            }
        }
        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: return StreamEvent()
        return StreamEvent(string(choice.optJSONObject("delta"), "content"), !choice.isNull("finish_reason"))
    }

    private fun string(o: JSONObject?, key: String): String? =
        if (o == null || o.isNull(key)) null else o.optString(key).ifEmpty { null }
}
