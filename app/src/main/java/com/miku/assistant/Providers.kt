package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Список провайдеров: id, название, URL (OpenAI-compatible) и модель по умолчанию. */
object Providers {
    class P(val id: String, val label: String, val url: String, val model: String)

    val all = listOf(
        P("gemini", "Google Gemini", "", "gemini-3.5-flash-lite"),
        P("groq", "Groq (быстрый)", "https://api.groq.com/openai/v1/chat/completions", "meta-llama/llama-4-scout-17b-16e-instruct"),
        P("openrouter", "OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "openrouter/free"),
        P("openai", "OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
        P("deepseek", "DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-chat"),
        P("mistral", "Mistral", "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest"),
        P("together", "Together AI", "https://api.together.xyz/v1/chat/completions", "meta-llama/Llama-3.3-70B-Instruct-Turbo"),
        P("xai", "xAI Grok", "https://api.x.ai/v1/chat/completions", "grok-4-fast"),
        P("cerebras", "Cerebras", "https://api.cerebras.ai/v1/chat/completions", "llama-3.3-70b"),
        P("sambanova", "SambaNova", "https://api.sambanova.ai/v1/chat/completions", "Meta-Llama-3.3-70B-Instruct"),
        P("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1/chat/completions", "meta/llama-3.3-70b-instruct"),
        P("perplexity", "Perplexity", "https://api.perplexity.ai/chat/completions", "sonar"),
        P("custom", "Свой (OpenAI-compatible)", "", "")
    )

    fun byId(id: String): P = all.firstOrNull { it.id == id } ?: all[0]
}

/** Сохранённый набор «провайдер + ключ + модель». Можно держать сколько угодно. */
class KeyProfile(val name: String, val provider: String, val key: String, val url: String, val model: String) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("provider", provider).put("key", key).put("url", url).put("model", model)
    companion object {
        fun fromJson(o: JSONObject) = KeyProfile(o.optString("name"), o.optString("provider", "gemini"), o.optString("key"), o.optString("url"), o.optString("model"))
        fun list(raw: String): List<KeyProfile> = try {
            val a = JSONArray(raw); (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        } catch (_: Exception) { emptyList() }
        fun toRaw(l: List<KeyProfile>): String = JSONArray().also { a -> l.forEach { a.put(it.toJson()) } }.toString()
    }
}
