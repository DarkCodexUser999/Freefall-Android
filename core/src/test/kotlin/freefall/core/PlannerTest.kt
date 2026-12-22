package freefall.core

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var path = ""
    private var headers = mapOf<String, String>()
    private var body = JSONObject()

    private val statuses = ArrayDeque<Int>()
    private val efforts = mutableListOf<String>()
    private val notices = mutableListOf<String>()

    private fun serve(status: Int, reply: String) {
        server.createContext("/") { x ->
            val code = statuses.removeFirstOrNull() ?: status
            path = x.requestURI.path
            headers = x.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }
            body = JSONObject(x.requestBody.bufferedReader().readText())
            efforts += body.optString("reasoning_effort")
            val bytes = (if (code == status) reply else """{"error":{"message":"Invalid reasoning_effort"}}""").toByteArray()
            x.sendResponseHeaders(code, bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After fun close() = server.stop(0)

    private fun run(vendor: Vendor, model: String = "m"): String {
        val out = StringBuilder()
        HttpPlanner(ModelConfig(vendor, model, "key1", "http://127.0.0.1:${server.address.port}/v1"), listOf(1, 1, 1)) { notices += it }
            .stream("sys", "hello", "aW1n") { out.append(it) }
        return out.toString()
    }

    @Test fun chatCompletions() {
        serve(200, """
            : comment
            data: {"choices":[{"delta":{"role":"assistant","content":null},"finish_reason":null}]}
            data: {"choices":[{"delta":{"content":"press "},"finish_reason":null}]}
            data: {"choices":[{"delta":{"content":"#1"},"finish_reason":"stop"}]}
            data: {"choices":[],"usage":{"total_tokens":3}}
            data: [DONE]
        """.trimIndent() + "\n")
        assertEquals("press #1", run(Vendor.OPENAI))
        assertEquals("/v1/chat/completions", path)
        assertEquals("Bearer key1", headers["authorization"])
        assertTrue(body.has("max_completion_tokens"))
    }

    @Test fun anthropicMessages() {
        serve(200, """
            data: {"type":"message_start","message":{}}
            data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"done"}}
            data: {"type":"message_stop"}
        """.trimIndent() + "\n")
        assertEquals("done", run(Vendor.ANTHROPIC))
        assertEquals("/v1/messages", path)
        assertEquals("key1", headers["x-api-key"])
        assertEquals("sys", body.getString("system"))
    }

    @Test fun aCutOffReplyIsAnError() {
        serve(200, "data: {\"choices\":[{\"delta\":{\"content\":\"press\"},\"finish_reason\":null}]}\n")
        assertThrows(IOException::class.java) { run(Vendor.OPENROUTER) }
    }

    @Test fun errorsNeverShowTheKey() {
        serve(500, """{"error":{"message":"bad key1 here"}}""")
        val e = assertThrows(IOException::class.java) { run(Vendor.OPENROUTER) }
        assertFalse(e.message!!.contains("key1"))
    }

    private val ok = "data: {\"choices\":[{\"delta\":{\"content\":\"done\"},\"finish_reason\":\"stop\"}]}\ndata: [DONE]\n"

    @Test fun aBusyServerIsTriedAgain() {
        statuses += listOf(503, 500, 503)
        serve(200, ok)
        assertEquals("done", run(Vendor.OPENROUTER))
        assertEquals(3, notices.size)
    }

    @Test fun aServerThatStaysBusyIsReported() {
        serve(503, "{}")
        val e = assertThrows(IOException::class.java) { run(Vendor.GEMINI) }
        assertEquals("Google Gemini is too busy right now (error 503). Try again in a minute.", e.message)
        assertEquals(4, efforts.size)
    }

    @Test fun aWrongKeyIsNotTriedAgain() {
        serve(401, "{}")
        assertThrows(IOException::class.java) { run(Vendor.GEMINI) }
        assertEquals(1, efforts.size)
    }

    @Test fun thinksAsLittleAsTheModelAllows() {
        statuses += 400
        serve(200, ok)
        assertEquals("done", run(Vendor.GEMINI, "picky"))
        assertEquals("done", run(Vendor.GEMINI, "picky"))
        assertEquals(listOf("minimal", "none", "none"), efforts)
    }

    @Test fun plainHttpStaysOnThePrivateNetwork() {
        for (ok in listOf("https://a.example/v1", "http://192.168.1.4:11434/v1", "http://127.0.0.1:1/v1", "http://10.0.2.2/v1"))
            assertTrue(ok, Endpoints.allowed(ok))
        for (bad in listOf("http://a.example/v1", "http://172.32.0.1/v1", "http://192.168.1.4.evil.test", "ftp://10.0.0.1", "", "nonsense"))
            assertFalse(bad, Endpoints.allowed(bad))
    }
}
