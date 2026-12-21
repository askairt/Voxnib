package com.voxnib.studio.ai

import org.json.JSONObject
import java.net.URLDecoder

/**
 * Pure URL + response helpers shared by [OpenAiCompatClient] and [AiSettings].
 * Kept free of Android types so they can be unit-tested on the JVM.
 */
object AiEndpoints {

    const val GEMINI_HOST = "generativelanguage.googleapis.com"
    private const val GEMINI_COMPAT_ROOT = "/v1beta/openai"

    /** Concrete endpoint suffixes users paste past the API root. */
    private val PASTED_SUFFIXES = listOf("/chat/completions", "/completions", "/models")

    /**
     * Normalizes whatever the user typed into a canonical API root:
     * - trims quotes/whitespace, drops `#fragment` and `?query`
     * - strips a pasted `/chat/completions` or `/models` suffix
     * - maps any Gemini Generative Language URL onto its OpenAI-compat root
     * - appends `/v1` to bare hosts (OpenAI, Ollama, most local servers)
     */
    fun normalizeBaseUrl(raw: String): String {
        var url = raw.trim().trim('"', '\'', ' ', '\t', '\r', '\n')
        if (url.isEmpty()) return ""
        url = url.substringBefore('#').substringBefore('?').trim().trimEnd('/')
        if (url.isEmpty()) return ""
        url = stripPastedSuffix(url)
        if (url.isEmpty()) return ""

        val schemeIdx = url.indexOf("://")
        if (schemeIdx <= 0) return url // not a full URL yet (user is still typing); leave as typed
        val scheme = url.substring(0, schemeIdx).lowercase()
        val rest = url.substring(schemeIdx + 3)
        val slash = rest.indexOf('/')
        val authority = if (slash < 0) rest else rest.substring(0, slash)
        val path = if (slash < 0) "" else rest.substring(slash).trimEnd('/')
        if (authority.isBlank()) return url

        val host = authority.substringBefore(':').substringBefore('@').lowercase()
        val base = "$scheme://$authority"
        if (host == GEMINI_HOST) return base + GEMINI_COMPAT_ROOT
        if (path.isEmpty()) return "$base/v1"
        return base + path
    }

    private fun stripPastedSuffix(url: String): String {
        for (suffix in PASTED_SUFFIXES) {
            if (url.endsWith(suffix, ignoreCase = true)) {
                return url.dropLast(suffix.length).trimEnd('/')
            }
        }
        return url
    }

    /**
     * Pulls a `?key=` / `?api_key=` value out of a pasted URL so the key can move into the
     * encrypted API key field instead of leaking into logs via the Base URL.
     */
    fun splitInlineKey(raw: String): Pair<String, String> {
        val trimmed = raw.trim()
        val q = trimmed.indexOf('?')
        if (q < 0) return trimmed to ""
        val base = trimmed.substring(0, q)
        val query = trimmed.substring(q + 1).substringBefore('#')
        var key = ""
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val name = part.substring(0, eq).trim().lowercase()
            val value = part.substring(eq + 1).trim()
            if (name == "key" || name == "api_key" || name == "apikey") {
                if (value.isNotEmpty()) key = decode(value)
            }
        }
        return base to key
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    /** True when [baseUrl] points at Google's Generative Language host. */
    fun isGeminiBaseUrl(baseUrl: String): Boolean = hostOf(baseUrl) == GEMINI_HOST

    /** Endpoint used for POST chat completions, idempotent and suffix-safe. */
    fun chatEndpoint(baseUrl: String): String {
        val clean = normalizeBaseUrl(baseUrl)
        return if (clean.isEmpty()) "" else "$clean/chat/completions"
    }

    /**
     * Endpoint used for GET model listing. Gemini's OpenAI-compat shim does not serve
     * `GET /v1beta/openai/models` (it answers 404), so Gemini is listed through the native
     * `GET /v1beta/models` endpoint instead.
     */
    fun modelsEndpoint(baseUrl: String): String {
        val clean = normalizeBaseUrl(baseUrl)
        if (clean.isEmpty()) return ""
        if (isGeminiBaseUrl(clean)) {
            return originOf(clean) + "/v1beta/models?pageSize=1000"
        }
        return "$clean/models"
    }

    /**
     * Auth header for a resolved endpoint URL. Google's native API only accepts its own API key
     * header (an API key in a bearer token header is rejected there), while the OpenAI-compat
     * shim and every other provider want the standard bearer token header.
     */
    fun authHeaders(url: String, apiKey: String): List<Pair<String, String>> {
        if (apiKey.isBlank()) return emptyList()
        val host = hostOf(url)
        val path = pathOf(url)
        return if (host == GEMINI_HOST && !path.contains("/openai")) {
            listOf("x-goog-api-key" to apiKey)
        } else {
            listOf("Authorization" to ("Bearer " + apiKey))
        }
    }

    /** Accepts `models/gemini-2.5-flash` from Google and returns the bare id the API expects. */
    fun normalizeModelId(raw: String): String {
        var id = raw.trim()
        if (id.startsWith("models/", ignoreCase = true)) id = id.substring("models/".length)
        return id.trim()
    }

    /**
     * Parses both model-list shapes:
     * - OpenAI: `{"data":[{"id":"gpt-4o-mini"}]}`
     * - Gemini native: `{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":[...]}]}`
     *
     * Gemini entries that cannot serve chat (`generateContent`) are dropped.
     */
    fun parseModels(body: String): List<String> {
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw OpenAiException("Provider returned a non-JSON models list")
        }
        val ids = LinkedHashSet<String>()

        root.optJSONArray("data")?.let { data ->
            for (i in 0 until data.length()) {
                val item = data.opt(i)
                val raw = when (item) {
                    is JSONObject -> item.optString("id", "")
                    is String -> item
                    else -> ""
                }
                val id = normalizeModelId(raw)
                if (id.isNotBlank()) ids.add(id)
            }
        }

        root.optJSONArray("models")?.let { models ->
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val raw = item.optString("name", "").ifBlank { item.optString("id", "") }
                val id = normalizeModelId(raw)
                if (id.isBlank()) continue
                val methods = item.optJSONArray("supportedGenerationMethods")
                if (methods != null && !supportsGenerateContent(methods)) continue
                ids.add(id)
            }
        }

        return ids.sorted()
    }

    private fun supportsGenerateContent(methods: org.json.JSONArray): Boolean {
        for (i in 0 until methods.length()) {
            if (methods.optString(i).equals("generateContent", ignoreCase = true)) return true
        }
        return false
    }

    private fun hostOf(url: String): String? {
        val idx = url.indexOf("://")
        if (idx < 0) return null
        val rest = url.substring(idx + 3)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank()) return null
        return authority.substringBefore(':').substringBefore('@').lowercase()
    }

    private fun pathOf(url: String): String {
        val idx = url.indexOf("://")
        if (idx < 0) return ""
        val rest = url.substring(idx + 3)
        val slash = rest.indexOf('/')
        return if (slash < 0) "" else rest.substring(slash).substringBefore('?').lowercase()
    }

    private fun originOf(url: String): String {
        val idx = url.indexOf("://")
        if (idx < 0) return url
        val rest = url.substring(idx + 3)
        val authority = rest.substringBefore('/')
        return url.substring(0, idx + 3) + authority
    }
}
