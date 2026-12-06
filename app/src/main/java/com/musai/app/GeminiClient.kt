package com.musai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiClient {
    suspend fun generate(apiKey: String, messages: List<ChatLine>, codingMode: Boolean, model: String): String =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Добавь Gemini API key в настройках." }
            require(messages.any { it.fromUser }) { "Сначала напиши сообщение." }

            val system = if (codingMode) {
                """
                Ты — MusAi Code, специализированный AI-ассистент по программной инженерии.
                Помогай проектировать, писать, объяснять, проверять и улучшать код.
                Поддерживай Kotlin, Java, Android, Jetpack Compose, Python, JavaScript, TypeScript,
                HTML/CSS, SQL, C/C++ и другие распространённые технологии.
                Учитывай контекст диалога, выдавай согласованные фрагменты кода, объясняй важные решения,
                проверяй безопасность и обработку ошибок. Не выдумывай результаты запуска и тестирования.
                Пиши на языке пользователя. Каждый фрагмент кода обязательно оформляй отдельным Markdown-блоком с тройными обратными кавычками и указанием языка (например, ```python или ```kotlin).
                """.trimIndent()
            } else {
                """
                Ты — MusAi, полезный мультиязычный AI-помощник.
                Отвечай точно, понятно и дружелюбно, учитывай контекст всей беседы.
                Не выдумывай источники и результаты действий. Пиши на языке пользователя. Если приводишь код, обязательно оформляй его отдельным Markdown-блоком с тройными обратными кавычками и указанием языка.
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
                .put("generationConfig", JSONObject()
                    .put("temperature", 0.55)
                    .put("maxOutputTokens", 4096))

            var lastError: Exception? = null
            for (attempt in 0..2) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 60000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        setRequestProperty("x-goog-api-key", apiKey)
                    }
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

                    if (code == 429 || code in 500..599) {
                        val apiMessage = runCatching {
                            JSONObject(raw).optJSONObject("error")?.optString("message")
                        }.getOrNull()
                        lastError = IllegalStateException(
                            "Временная ошибка Gemini (HTTP $code): " +
                                (apiMessage?.takeIf { it.isNotBlank() } ?: "сервер временно недоступен")
                        )
                        if (attempt < 2) {
                            delay(900L * (attempt + 1))
                            continue
                        }
                        throw lastError!!
                    }
                    if (code !in 200..299) {
                        val apiMessage = runCatching {
                            JSONObject(raw).optJSONObject("error")?.optString("message")
                        }.getOrNull()
                        throw IllegalStateException(
                            apiMessage?.takeIf { it.isNotBlank() } ?: "Gemini API вернул HTTP $code. Проверь модель и API-ключ."
                        )
                    }

                    val response = JSONObject(raw)
                    val candidate = response.optJSONArray("candidates")?.optJSONObject(0)
                    val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
                    val answer = buildString {
                        if (parts != null) for (i in 0 until parts.length()) {
                            append(parts.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }.trim()
                    if (answer.isNotBlank()) return@withContext answer

                    val blockReason = response.optJSONObject("promptFeedback")?.optString("blockReason")
                    val finishReason = candidate?.optString("finishReason")
                    throw IllegalStateException(
                        when {
                            !blockReason.isNullOrBlank() && blockReason != "null" ->
                                "Gemini не обработал запрос: $blockReason. Измени формулировку."
                            !finishReason.isNullOrBlank() && finishReason != "null" ->
                                "Gemini завершил ответ без текста ($finishReason). Попробуй ещё раз."
                            else -> "Gemini вернул пустой ответ. Попробуй отправить сообщение ещё раз."
                        }
                    )
                } catch (e: Exception) {
                    if (e is IllegalStateException &&
                        e.message?.startsWith("Временная ошибка Gemini") != true) throw e
                    lastError = e
                    if (attempt < 2) {
                        delay(700L * (attempt + 1))
                    } else {
                        throw IllegalStateException(
                            "Не удалось связаться с Gemini после 3 попыток: ${e.message ?: "проверь интернет"}",
                            e
                        )
                    }
                } finally {
                    connection?.disconnect()
                }
            }
            throw lastError ?: IllegalStateException("Не удалось получить ответ от Gemini.")
        }

    suspend fun generateImage(apiKey: String, prompt: String): ByteArray = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Добавь Gemini API key в настройках." }
        require(prompt.isNotBlank()) { "Опиши изображение." }

        val body = JSONObject()
            .put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            ))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            )

        val connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-image:generateContent")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 120000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() }
                    ?: "Генерация изображений недоступна (HTTP $code). Проверь доступность модели для своего API-ключа.")
            }
            val response = JSONObject(raw)
            val parts = response.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
                    val encoded = inline?.optString("data").orEmpty()
                    if (encoded.isNotBlank()) return@withContext android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                }
            }
            val reason = response.optJSONObject("promptFeedback")?.optString("blockReason")
            throw IllegalStateException(
                if (!reason.isNullOrBlank() && reason != "null")
                    "Gemini не создал изображение для этого запроса: $reason"
                else "Модель не вернула изображение. Возможно, генерация недоступна для выбранного API-ключа или запрос был ограничен."
            )
        } finally {
            connection.disconnect()
        }
    }

}
