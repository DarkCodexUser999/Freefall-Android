package freefall.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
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

/**
 * Talks to the model over HTTP. A busy server or a dropped connection is tried again, but only while nothing of the
 * reply has arrived: after that, commands may already have run. [onRetry] hears why, in words for the user.
 */
class HttpPlanner(
    private val config: ModelConfig,
    private val retryWaits: List<Long> = listOf(500, 1500, 3000),
    private val onRetry: (String) -> Unit = {},
) : Planner {
    @Volatile private var open: HttpURLConnection? = null
    @Volatile private var cancelled = false

    /** Worth another try. */
    private class Temporary(message: String, val waitAtLeast: Long = 0, val now: Boolean = false) : IOException(message)

    /** The server does not know this amount of thinking. */
    private class OtherEffort : IOException()

    override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
        var tries = 0
        while (true) {
            var started = false
            try {
                return once(system, user, jpegBase64) {
                    started = true
                    onText(it)
                }
            } catch (e: OtherEffort) {
                effortIndex.merge(config.model, 1, Int::plus)
            } catch (e: Temporary) {
                if (started || cancelled || tries >= retryWaits.size) throw e
                val wait = if (e.now && tries == 0) 0 else maxOf(retryWaits[tries], e.waitAtLeast)
                if (wait > 0) onRetry("${config.vendor.title} is busy. Trying again…")
                tries++
                val end = System.nanoTime() + wait * 1_000_000
                while (System.nanoTime() < end && !cancelled) Thread.sleep(50)
                if (cancelled) throw e
            }
        }
    }

    private fun once(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
        val anthropic = config.vendor == Vendor.ANTHROPIC
        val path = if (anthropic) "/messages" else "/chat/completions"
        val connection = URI(config.baseUrl.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
        open = connection
        var clean = false
        var talking = false // The rest of an exception then comes from us or from the reply, not from the connection.
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.instanceFollowRedirects = false // never carry the key to another host
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "text/event-stream")
            connection.setRequestProperty("Accept-Encoding", "identity") // Compression would hold lines back.
            if (anthropic) {
                connection.setRequestProperty("x-api-key", config.apiKey)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
            } else if (config.apiKey.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            }
            val body = Payloads.build(config, system, user, jpegBase64, effort()).toString().toByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            if (connection.responseCode != 200) throw failure(connection)
            var finished = false
            connection.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") {
                        finished = true
                        continue // Read to the end, so the connection can carry the next request.
                    }
                    val event = Payloads.read(data, anthropic)
                    event.text?.let {
                        talking = true
                        onText(it)
                        talking = false
                    }
                    if (event.finished) finished = true
                }
            }
            if (!finished) throw Temporary("The connection closed before the reply was complete.")
            clean = true
        } catch (e: ModelError) {
            throw Temporary(e.message.orEmpty())
        } catch (e: SocketTimeoutException) {
            throw IOException("${config.vendor.title} took too long to answer.")
        } catch (e: IOException) {
            if (talking || e is Temporary || e is OtherEffort || e is Refused) throw e
            // Often a kept connection that the server had already closed, so the first retry is immediate.
            throw Temporary("I can't reach ${config.vendor.title}. Check the internet connection.", now = true)
        } finally {
            open = null
            if (!clean) connection.disconnect() // Otherwise it stays open: setting up a new one costs a few round trips.
        }
    }

    private fun effort(): String? = Payloads.efforts(config.vendor).getOrNull(effortIndex[config.model] ?: 0)

    override fun cancel() {
        cancelled = true
        open?.disconnect()
    }

    /** An answer that will not change by asking again. */
    private class Refused(message: String) : IOException(message)

    private fun failure(connection: HttpURLConnection): IOException {
        val body = connection.errorStream?.bufferedReader()?.use { it.readText().take(4000) }.orEmpty()
        val detail = runCatching {
            val error = JSONObject(body).get("error")
            if (error is JSONObject) error.optString("message") else error.toString()
        }.getOrDefault("")
        val safe = if (config.apiKey.isBlank()) detail else detail.replace(config.apiKey, "[key]")
        val code = connection.responseCode
        val name = config.vendor.title
        val wait = connection.getHeaderField("Retry-After")?.toLongOrNull()?.times(1000)
        return when {
            code == 400 && effort() != null && "reasoning" in detail.lowercase() -> OtherEffort()
            code == 401 || code == 403 -> Refused("$name refused the API key.")
            code == 404 -> Refused("$name does not know the model \"${config.model}\".")
            code == 429 && wait != null && wait <= LONGEST_WAIT -> Temporary("$name says you have reached a usage limit.", wait)
            code == 429 -> Refused("$name says you have reached a usage limit. Wait a minute and try again.")
            code in listOf(500, 502, 503, 504, 529) && (wait ?: 0) <= LONGEST_WAIT ->
                Temporary("$name is too busy right now (error $code). Try again in a minute.", wait ?: 0)
            else -> Refused("$name answered with error $code. ${safe.take(200)}".trim())
        }
    }

    companion object {
        private const val LONGEST_WAIT = 5000L

        /** How many of [Payloads.efforts] each model has turned down. */
        private val effortIndex = ConcurrentHashMap<String, Int>()

        /** Opens the connection while the user is still typing or talking. Sends no key and nothing about them. */
        fun warmUp(config: ModelConfig) {
            try {
                val connection = URI(config.baseUrl).toURL().openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                (if (connection.responseCode < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes() }
            } catch (e: IOException) {
                // The real request will report it.
            }
        }
    }
}

internal class ModelError(message: String) : IOException(message)

internal data class StreamEvent(val text: String? = null, val finished: Boolean = false)

internal object Payloads {
    private const val MAX_TOKENS = 4000

    /** How little the model may think, best first. Newer models reject some of these, so there is a next one to try. */
    fun efforts(vendor: Vendor): List<String> = when (vendor) {
        Vendor.GEMINI -> listOf("minimal", "none")
        Vendor.OPENAI -> listOf("low")
        else -> emptyList()
    }

    fun build(config: ModelConfig, system: String, user: String, jpegBase64: String?, effort: String?): JSONObject =
        if (config.vendor == Vendor.ANTHROPIC) anthropic(config, system, user, jpegBase64)
        else chat(config, system, user, jpegBase64, effort)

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

    private fun chat(config: ModelConfig, system: String, user: String, jpegBase64: String?, effort: String?): JSONObject {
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
            .apply { if (effort != null) put("reasoning_effort", effort) }
    }

    fun read(data: String, anthropic: Boolean): StreamEvent {
        val event = try {
            JSONObject(data)
        } catch (e: org.json.JSONException) {
            throw ModelError("The model server sent something unreadable.")
        }
        event.optJSONObject("error")?.let { throw ModelError("The model reported an error: " + it.optString("message").take(200)) }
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
