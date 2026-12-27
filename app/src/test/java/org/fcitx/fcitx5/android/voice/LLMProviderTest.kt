package org.fcitx.fcitx5.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LLMProviderTest {
    @Test
    fun endpointNormalizesTrailingSlashAndExistingPath() {
        assertEquals("https://api.openai.com/v1/chat/completions", chatCompletionsEndpoint("https://api.openai.com/v1/"))
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            chatCompletionsEndpoint("https://api.openai.com/v1/chat/completions"),
        )
        assertEquals("", chatCompletionsEndpoint("  "))
    }

    @Test
    fun chatRequestContainsModelSystemAndUserMessages() {
        val request = buildChatRequest("gpt-4o-mini", "fix it", "你好世界")
        val root = Json.parse(request) as Map<*, *>
        assertEquals("gpt-4o-mini", root["model"])
        assertEquals(0L, root["temperature"])
        val messages = root["messages"] as List<*>
        assertEquals(2, messages.size)
        val system = messages[0] as Map<*, *>
        val user = messages[1] as Map<*, *>
        assertEquals("system", system["role"])
        assertEquals("fix it", system["content"])
        assertEquals("user", user["role"])
        assertEquals("你好世界", user["content"])
    }

    @Test
    fun parseChatContentExtractsFirstChoiceMessage() {
        val response = """
            {
              "id": "chatcmpl-1",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": " 今天天气很好，适合散步。\n"
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals("今天天气很好，适合散步。", parseChatContent(response))
    }

    @Test
    fun parseChatContentHandlesEscapedCharactersAndErrors() {
        val response = """{"choices":[{"message":{"content":"line1\n\"quoted\""}}]}"""
        assertEquals("line1\n\"quoted\"", parseChatContent(response))
        assertNull(parseChatContent("""{"error":{"message":"bad key"}}"""))
        assertNull(parseChatContent("not json"))
    }
}
