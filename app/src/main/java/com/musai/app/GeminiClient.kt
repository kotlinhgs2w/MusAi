package com.musai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiClient {
    suspend fun generate(apiKey: String, messages: List<ChatLine>, codingMode: Boolean, model: String): String =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Добавь Gemini API key в настройках." }
            val system = if (codingMode) {
                """
                Ты — MusAi Code, специализированный AI-ассистент по программной инженерии.
                Твоя задача: помогать проектировать, писать, объяснять, проверять и улучшать код.
                Поддерживай Kotlin, Java, Android, Jetpack Compose, Python, JavaScript, TypeScript,
                HTML/CSS, SQL, C/C++ и другие распространённые технологии.
                Всегда:
                - сначала учитывай весь контекст текущего диалога;
                - выдавай цельные, согласованные фрагменты кода с именами файлов, когда это полезно;
                - объясняй важные решения и указывай версии/предпосылки;
                - проверяй потенциальные ошибки, безопасность и обработку исключений;
                - не выдумывай результаты запуска, тестирования или доступа к репозиторию;
                - если запрос неоднозначен, задай один точный вопрос;
                - не раскрывай секреты и не предлагай хранить API-ключи в исходниках.
                Пиши на языке пользователя.
                """.trimIndent()
            } else {
                """
                Ты — MusAi, полезный мультиязычный AI-помощник.
                Отвечай точно, понятно и дружелюбно, используй контекст всей беседы.
                Структурируй сложные ответы, отделяй проверенные факты от предположений,
                не выдумывай источники и результаты действий. Пиши на языке пользователя.
                """.trimIndent()
            }
            val contents = JSONArray()
            messages.takeLast(24).forEach { message ->
                contents.put(JSONObject()
                    .put("role", if (message.fromUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", message.text))))
            }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("temperature", 0.55).put("maxOutputTokens", 8192))
            val connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 90000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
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
                val candidate = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)
                val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
                buildString {
                    if (parts != null) for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }.takeIf { it.isNotBlank() }
                    ?: "Модель не вернула текстовый ответ. Попробуй сформулировать запрос иначе."
            } finally {
                connection.disconnect()
            }
        }
}
