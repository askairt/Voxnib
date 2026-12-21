package com.voxnib.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiEndpointsTest {

    // --- Base URL normalization -------------------------------------------------------------

    @Test
    fun `gemini preset base url keeps its openai compat root`() {
        val raw = AiProviderPresets.Gemini.baseUrl
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", AiEndpoints.normalizeBaseUrl(raw))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            AiEndpoints.chatEndpoint(raw)
        )
    }

    @Test
    fun `gemini native root is mapped to the openai compat root`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            AiEndpoints.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            AiEndpoints.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            AiEndpoints.normalizeBaseUrl("https://generativelanguage.googleapis.com")
        )
    }

    @Test
    fun `pasted endpoint suffix and trailing slash are stripped`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            AiEndpoints.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            AiEndpoints.normalizeBaseUrl("  https://generativelanguage.googleapis.com/v1beta/openai/models/  ")
        )
        assertEquals(
            "https://api.openai.com/v1",
            AiEndpoints.normalizeBaseUrl("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://api.deepseek.com/v1",
            AiEndpoints.normalizeBaseUrl("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://api.openai.com/v1",
            AiEndpoints.normalizeBaseUrl("https://api.openai.com")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1",
            AiEndpoints.normalizeBaseUrl("http://127.0.0.1:11434")
        )
        assertEquals("", AiEndpoints.normalizeBaseUrl("   "))
    }

    // --- Endpoints --------------------------------------------------------------------------

    @Test
    fun `gemini model listing uses the native models endpoint because the shim 404s`() {
        val url = AiEndpoints.modelsEndpoint("https://generativelanguage.googleapis.com/v1beta/openai")
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000", url)
    }

    @Test
    fun `openai model listing and chat endpoints are unchanged`() {
        assertEquals("https://api.openai.com/v1/models", AiEndpoints.modelsEndpoint("https://api.openai.com/v1"))
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiEndpoints.chatEndpoint("https://api.openai.com/v1")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/models",
            AiEndpoints.modelsEndpoint("https://openrouter.ai/api/v1/")
        )
        assertEquals("", AiEndpoints.chatEndpoint(""))
        assertEquals("", AiEndpoints.modelsEndpoint("   "))
    }

    @Test
    fun `compat helper functions delegate to the same endpoints`() {
        val gemini = AiProviderPresets.Gemini.baseUrl
        assertEquals(AiEndpoints.modelsEndpoint(gemini), OpenAiCompatClient.modelsEndpoint(gemini))
        assertEquals(AiEndpoints.chatEndpoint(gemini), OpenAiCompatClient.chatEndpoint(gemini))
    }

    // --- Auth headers -----------------------------------------------------------------------

    @Test
    fun `gemini native endpoints use x-goog-api-key instead of bearer`() {
        val models = AiEndpoints.modelsEndpoint(AiProviderPresets.Gemini.baseUrl)
        assertEquals(
            listOf("x-goog-api-key" to "AIza-test"),
            AiEndpoints.authHeaders(models, "AIza-test")
        )
    }

    @Test
    fun `gemini openai compat chat endpoint still uses bearer`() {
        val chat = AiEndpoints.chatEndpoint(AiProviderPresets.Gemini.baseUrl)
        assertEquals(
            listOf("Authorization" to "Bearer AIza-test"),
            AiEndpoints.authHeaders(chat, "AIza-test")
        )
    }

    @Test
    fun `other providers use bearer and blank keys send nothing`() {
        assertEquals(
            listOf("Authorization" to "Bearer sk-test"),
            AiEndpoints.authHeaders("https://api.openai.com/v1/models", "sk-test")
        )
        assertTrue(AiEndpoints.authHeaders("https://api.openai.com/v1/models", "").isEmpty())
        assertTrue(AiEndpoints.authHeaders("http://127.0.0.1:11434/v1/models", "  ").isEmpty())
    }

    // --- Inline key extraction --------------------------------------------------------------

    @Test
    fun `inline key query param is lifted out of the url`() {
        val (base, key) = AiEndpoints.splitInlineKey(
            "https://generativelanguage.googleapis.com/v1beta/openai?key=AIzaTESTKEY"
        )
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", base)
        assertEquals("AIzaTESTKEY", key)

        val (noQuery, noKey) = AiEndpoints.splitInlineKey("https://api.openai.com/v1")
        assertEquals("https://api.openai.com/v1", noQuery)
        assertEquals("", noKey)
    }

    // --- Model list parsing -----------------------------------------------------------------

    @Test
    fun `openai model list shape is parsed and sorted`() {
        val body = """{"object":"list","data":[{"id":"gpt-4o-mini"},{"id":"gpt-4o"},{"id":""}]}"""
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), AiEndpoints.parseModels(body))
    }

    @Test
    fun `gemini native model list strips the models prefix and drops non chat models`() {
        val body = """
            {
              "models": [
                {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent","countTokens"]},
                {"name":"models/gemini-2.0-flash","supportedGenerationMethods":["generateContent"]},
                {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
                {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}
              ]
            }
        """.trimIndent()
        assertEquals(
            listOf("gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-pro"),
            AiEndpoints.parseModels(body)
        )
    }

    @Test
    fun `gemini openai style list with models prefix is normalized too`() {
        val body = """{"object":"list","data":[{"id":"models/gemini-2.5-flash"},{"id":"models/gemini-2.5-flash"}]}"""
        assertEquals(listOf("gemini-2.5-flash"), AiEndpoints.parseModels(body))
    }

    @Test
    fun `non json model list throws a friendly error`() {
        try {
            AiEndpoints.parseModels("<html>404</html>")
            fail("expected OpenAiException")
        } catch (e: OpenAiException) {
            assertEquals("Provider returned a non-JSON models list", e.message)
        }
    }

    @Test
    fun `parseModelsResponse delegates to the shared parser`() {
        val body = """{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}]}"""
        assertEquals(listOf("gemini-2.5-flash"), OpenAiCompatClient.parseModelsResponse(body))
    }

    @Test
    fun `model id normalization strips google prefix only`() {
        assertEquals("gemini-2.5-flash", AiEndpoints.normalizeModelId("models/gemini-2.5-flash"))
        assertEquals("gemini-2.5-flash", AiEndpoints.normalizeModelId("  gemini-2.5-flash "))
        assertEquals("google/gemini-2.0-flash", AiEndpoints.normalizeModelId("google/gemini-2.0-flash"))
    }

    // --- Settings sanitization --------------------------------------------------------------

    @Test
    fun `settings sanitize gemini url inline key and model prefix`() {
        val settings = AiSettings(
            presetId = AiProviderPresets.Gemini.id,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/?key=AIzaINLINE",
            model = "models/gemini-2.5-flash"
        ).sanitized()
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", settings.baseUrl)
        assertEquals("gemini-2.5-flash", settings.model)
        assertEquals("AIzaINLINE", settings.apiKey)
    }

    @Test
    fun `explicit api key wins over an inline one`() {
        val settings = AiSettings(
            presetId = AiProviderPresets.Gemini.id,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai?key=AIzaINLINE",
            apiKey = "AIzaEXPLICIT",
            model = "gemini-2.5-flash"
        ).sanitized()
        assertEquals("AIzaEXPLICIT", settings.apiKey)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", settings.baseUrl)
        assertFalse(settings.baseUrl.contains("key="))
    }

    @Test
    fun `changing preset to gemini yields a working base url`() {
        val gemini = AiProviderPresets.findById("gemini")
        val settings = AiSettings(presetId = gemini.id, baseUrl = gemini.baseUrl, model = gemini.defaultModel).sanitized()
        assertTrue(AiEndpoints.isGeminiBaseUrl(settings.baseUrl))
        assertTrue(AiEndpoints.modelsEndpoint(settings.baseUrl).contains("/v1beta/models"))
    }

    @Test
    fun `chat payload omits reasoning_effort when Auto and sends it when set`() {
        val autoPayload = OpenAiCompatClient.buildChatPayload(
            ChatRequest(
                baseUrl = "https://api.openai.com/v1",
                apiKey = "k",
                model = "o3-mini",
                messages = listOf(OpenAiMessage.user("hi")),
                reasoningEffort = AiReasoningEffort.AUTO.apiValue
            )
        )
        assertFalse(autoPayload.has("reasoning_effort"))

        val lowPayload = OpenAiCompatClient.buildChatPayload(
            ChatRequest(
                baseUrl = "https://api.openai.com/v1",
                apiKey = "k",
                model = "o3-mini",
                messages = listOf(OpenAiMessage.user("hi")),
                reasoningEffort = AiReasoningEffort.LOW.apiValue
            )
        )
        assertEquals("low", lowPayload.getString("reasoning_effort"))
    }
}
