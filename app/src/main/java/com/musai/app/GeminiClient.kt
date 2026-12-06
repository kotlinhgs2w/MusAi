package com.musai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiClient {
    suspend fun generate(apiKey: String, prompt: String, codingMode: Boolean): String =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Добавь Gemini API key в настройках." }
            val system = if (codingMode) {
                "Ты MusAi, внимательный AI-помощник по разработке ПО. Пиши рабочий, понятный код, объясняй ключевые решения, учитывай безопасность и версии библиотек. Если данных недостаточно, задай уточняющий вопрос. Не утверждай, что запускал код, если этого не делал."
            } else {
                "Ты MusAi — дружелюбный, точный и полезный AI-помощник. Отвечай на русском, если пользователь пишет по-русски. Структурируй ответы и не выдумывай факты."
            }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts", JSONArray().put(JSONObject().put("text", prompt))
                    )
                ))
                .put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", 4096))
            val connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 60000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val raw = stream.bufferedReader().use { it.readText() }
                if (code !in 200..299) {
                    val message = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Gemini API вернул HTTP $code")
                }
                val root = JSONObject(raw)
                root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Модель не вернула текстовый ответ. Попробуй сформулировать запрос иначе."
            } finally {
                connection.disconnect()
            }
        }
}
