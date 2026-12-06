package com.musai.app

import android.os.Bundle
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private enum class Page { Home, Chat, Coder, ImageGen, History, Settings }
data class ChatLine(val text: String, val fromUser: Boolean)

private fun loadMessages(prefs: android.content.SharedPreferences, key: String): List<ChatLine> =
    runCatching {
        val array = JSONArray(prefs.getString(key, "[]") ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { ChatLine(it.optString("text"), it.optBoolean("fromUser")) }
        }
    }.getOrDefault(emptyList())

private fun saveMessages(prefs: android.content.SharedPreferences, key: String, messages: List<ChatLine>) {
    val array = JSONArray()
    messages.forEach { array.put(JSONObject().put("text", it.text).put("fromUser", it.fromUser)) }
    prefs.edit().putString(key, array.toString()).apply()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MusAiApp() }
    }
}

@Composable
private fun MusAiApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("musai_preferences", android.content.Context.MODE_PRIVATE) }
    var dark by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
    var page by remember { mutableStateOf(Page.Home) }
    var apiKey by remember { mutableStateOf(SecureKeyStore.read(context).orEmpty()) }
    var model by remember { mutableStateOf(prefs.getString("model", "gemini-3.8-flash") ?: "gemini-3.8-flash") }
    var chatInput by remember { mutableStateOf("") }
    var coderInput by remember { mutableStateOf("") }
    var imagePrompt by remember { mutableStateOf("") }
    var imageBusy by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var generatedBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var chatBusy by remember { mutableStateOf(false) }
    var coderBusy by remember { mutableStateOf(false) }
    var chatError by remember { mutableStateOf<String?>(null) }
    var coderError by remember { mutableStateOf<String?>(null) }
    var chatJob by remember { mutableStateOf<Job?>(null) }
    var coderJob by remember { mutableStateOf<Job?>(null) }
    val chatLines = remember { mutableStateListOf<ChatLine>().apply { addAll(loadMessages(prefs, "chat_messages")) } }
    val coderLines = remember { mutableStateListOf<ChatLine>().apply { addAll(loadMessages(prefs, "coder_messages")) } }
    var savedHistory by remember { mutableStateOf(prefs.getStringSet("history", emptySet()).orEmpty().toList().reversed()) }
    val scope = rememberCoroutineScope()
    val client = remember { GeminiClient() }
    val currentLines = if (page == Page.Coder) coderLines else chatLines
    val panel = if (dark) Color(0xCC251B38) else Color(0xDFFFFFFF)
    val foreground = if (dark) Color(0xFFF8F3FF) else Color(0xFF241638)
    val muted = if (dark) Color(0xFFB9A9D0) else Color(0xFF77668F)
    val accent = if (dark) Color(0xFFC39AFF) else Color(0xFF8050C8)
    val background = Brush.linearGradient(
        listOf(if (dark) Color(0xFF100B1C) else Color(0xFFF8F5FF),
            if (dark) Color(0xFF080710) else Color(0xFFEDE5FF),
            if (dark) Color(0xFF24133C) else Color(0xFFE1D3FF))
    )

    fun saveHistory(prompt: String) {
        savedHistory = (listOf(prompt) + savedHistory).distinct().take(100)
        prefs.edit().putStringSet("history", savedHistory.toSet()).apply()
    }

    fun submit(coding: Boolean) {
        val prompt = (if (coding) coderInput else chatInput).trim()
        if (if (coding) coderBusy else chatBusy) return
        if (prompt.isBlank() || apiKey.isBlank()) {
            val message = if (apiKey.isBlank()) "Добавь Gemini API key в настройках." else "Напиши сообщение."
            if (coding) coderError = message else chatError = message
            return
        }
        val target = if (coding) coderLines else chatLines
        target.add(ChatLine(prompt, true))
        saveMessages(prefs, if (coding) "coder_messages" else "chat_messages", target)
        saveHistory(prompt)
        if (coding) coderInput = "" else chatInput = ""
        if (coding) coderError = null else chatError = null
        if (coding) coderBusy = true else chatBusy = true
        val contextLines = target.toList()
        val requestJob = scope.launch {
            try {
                val answer = client.generate(apiKey, contextLines, coding, model)
                target.add(ChatLine(answer, false))
                saveMessages(prefs, if (coding) "coder_messages" else "chat_messages", target)
            } catch (e: CancellationException) {
                target.add(ChatLine("Запрос отменён.", false))
                saveMessages(prefs, if (coding) "coder_messages" else "chat_messages", target)
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Не удалось связаться с Gemini."
                if (coding) coderError = message else chatError = message
                target.add(ChatLine("Не удалось получить ответ: $message", false))
                saveMessages(prefs, if (coding) "coder_messages" else "chat_messages", target)
            } finally {
                if (coding) coderBusy = false else chatBusy = false
                if (coding) coderJob = null else chatJob = null
            }
        }
        if (coding) coderJob = requestJob else chatJob = requestJob
    }

    fun cancelRequest(coding: Boolean) {
        if (coding) {
            coderJob?.cancel()
            coderBusy = false
            coderError = "Отмена запроса…"
        } else {
            chatJob?.cancel()
            chatBusy = false
            chatError = "Отмена запроса…"
        }
    }

    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = accent, background = Color(0xFF100B1C), surface = panel, onSurface = foreground)
        else lightColorScheme(primary = accent, background = Color(0xFFF8F5FF), surface = panel, onSurface = foreground)
    ) {
        Box(Modifier.fillMaxSize().background(background).pointerInput(page) {
            var drag = 0f
            detectHorizontalDragGestures(
                onHorizontalDrag = { _, amount -> drag += amount },
                onDragEnd = {
                    val pages = Page.values()
                    val index = pages.indexOf(page)
                    if (drag < -80) page = pages[(index + 1).coerceAtMost(pages.lastIndex)]
                    if (drag > 80) page = pages[(index - 1).coerceAtLeast(0)]
                    drag = 0f
                }
            )
        }) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                TopBar(dark, foreground) {
                    dark = !dark
                    prefs.edit().putBoolean("dark_theme", dark).apply()
                }
                Spacer(Modifier.height(12.dp))
                AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "navigation") { selected ->
                    when (selected) {
                        Page.Home -> HomeScreen(panel, foreground, muted, accent,
                            { page = Page.Chat }, { page = Page.Coder }, { page = Page.Settings }, { page = Page.ImageGen })
                        Page.Chat, Page.Coder -> ConversationScreen(
                            if (selected == Page.Coder) "AI Coder" else "AI Chat",
                            selected == Page.Coder,
                            if (selected == Page.Coder) coderLines.toList() else chatLines.toList(),
                            if (selected == Page.Coder) coderInput else chatInput,
                            if (selected == Page.Coder) coderBusy else chatBusy,
                            if (selected == Page.Coder) coderError else chatError, panel, foreground, muted, accent,
                            { if (selected == Page.Coder) coderInput = it else chatInput = it },
                            { submit(selected == Page.Coder) },
                            { cancelRequest(selected == Page.Coder) },
                            { if (selected == Page.Coder) coderLines.clear() else chatLines.clear()
                              saveMessages(prefs, if (selected == Page.Coder) "coder_messages" else "chat_messages", emptyList())
                              if (selected == Page.Coder) coderError = null else chatError = null },
                            { page = Page.Home },
                            { saveMessages(prefs, if (selected == Page.Coder) "coder_messages" else "chat_messages",
                                if (selected == Page.Coder) coderLines else chatLines) }
                        )
                        Page.ImageGen -> ImageGenerationScreen(
                            imagePrompt, { imagePrompt = it }, imageBusy, imageError, generatedBitmap,
                            panel, foreground, muted, accent, { page = Page.Home }, {
                                if (apiKey.isBlank()) {
                                    imageError = "Добавь Gemini API key в настройках."
                                } else if (imagePrompt.isBlank()) {
                                    imageError = "Опиши изображение."
                                } else if (!imageBusy) {
                                    imageBusy = true
                                    imageError = null
                                    generatedBitmap = null
                                    scope.launch {
                                        try {
                                            val bytes = client.generateImage(apiKey, imagePrompt)
                                            generatedBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                ?: throw IllegalStateException("Gemini вернул изображение в неподдерживаемом формате.")
                                        } catch (e: Exception) {
                                            imageError = e.message ?: "Не удалось создать изображение."
                                        } finally {
                                            imageBusy = false
                                        }
                                    }
                                }
                            }
                        )
                        Page.History -> HistoryScreen(savedHistory, panel, foreground, muted) {
                            savedHistory = emptyList()
                            prefs.edit().remove("history").apply()
                        }
                        Page.Settings -> SettingsScreen(
                            apiKey, { apiKey = it; SecureKeyStore.write(context, it) },
                            model, { model = it; prefs.edit().putString("model", it).apply() },
                            dark, { dark = it; prefs.edit().putBoolean("dark_theme", it).apply() },
                            panel, foreground, muted
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                BottomBar(page, panel, foreground, muted, accent) { page = it }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TopBar(dark: Boolean, foreground: Color, onTheme: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(
            Brush.linearGradient(listOf(Color(0xFFB88CFF), Color(0xFF6840B8)))
        ), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("MusAi", color = foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Your creative intelligence", color = foreground.copy(alpha = 0.65f), fontSize = 11.sp)
        }
        IconButton(onClick = onTheme) {
            Icon(if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, "Переключить тему", tint = foreground)
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(color.copy(alpha = 0.98f), color.copy(alpha = 0.82f))))
        .then(Modifier.padding(1.dp))
        .clip(RoundedCornerShape(25.dp))
        .background(color)
        .padding(18.dp), content = content)
}

@Composable
private fun HomeScreen(panel: Color, foreground: Color, muted: Color, accent: Color,
                       onChat: () -> Unit, onCode: () -> Unit, onSettings: () -> Unit, onImages: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(16.dp))
        Text("Привет! ✨", color = muted, fontSize = 15.sp)
        Text("Что создадим\nсегодня?", color = foreground, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("MUSAI INTELLIGENCE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(8.dp))
            Text("Идеи превращаются в результат.", color = foreground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Общайся, исследуй, создавай и программируй вместе с AI.", color = muted, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onChat, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null)
                Spacer(Modifier.width(8.dp))
                Text("Начать диалог")
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureCard("AI Coder", "Код и проекты", Icons.Rounded.Code, panel, foreground, muted, Modifier.weight(1f), onCode)
            FeatureCard("Настройки", "Модель и тема", Icons.Rounded.Tune, panel, foreground, muted, Modifier.weight(1f), onSettings)
        }
        Spacer(Modifier.height(14.dp))
        FeatureCard("Создать изображение", "Генерация по описанию", Icons.Rounded.Image, panel, foreground, muted, Modifier.fillMaxWidth(), onImages)
        Spacer(Modifier.height(14.dp))
        Text("ТВОЯ AI-СТУДИЯ", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = accent)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Gemini API", color = foreground, fontWeight = FontWeight.SemiBold)
                    Text("Чат, код, объяснение и анализ", color = muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                        panel: Color, foreground: Color, muted: Color, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier.clickable(onClick = onClick), panel) {
        Icon(icon, null, tint = Color(0xFFB78BFF), modifier = Modifier.size(25.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, color = foreground, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun ConversationScreen(title: String, coding: Boolean, lines: List<ChatLine>,
    input: String, busy: Boolean, error: String?, panel: Color, foreground: Color,
    muted: Color, accent: Color, onInput: (String) -> Unit, onSend: () -> Unit, onCancel: () -> Unit,
    onClear: () -> Unit, onHome: () -> Unit, onSave: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onHome) { Icon(Icons.Rounded.ArrowBack, "В главное меню", tint = foreground) }
            Column(Modifier.weight(1f)) {
                Text(title, color = foreground, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text(if (coding) "Помощник по программированию" else "Твой AI-помощник", color = muted, fontSize = 12.sp)
            }
            IconButton(onClick = onSave) { Icon(Icons.Rounded.Save, "Сохранить чат", tint = accent) }
            IconButton(onClick = onClear) { Icon(Icons.Rounded.Add, "Новый диалог", tint = foreground) }
        }
        Spacer(Modifier.height(12.dp))
        if (lines.isEmpty()) {
            GlassCard(Modifier.weight(1f).fillMaxWidth(), panel) {
                Icon(if (coding) Icons.Rounded.Terminal else Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(8.dp))
                Text(if (coding) "Опиши задачу, вставь код или попроси найти ошибку." else "Спроси о чём угодно или поделись идеей.", color = foreground, fontWeight = FontWeight.Medium)
                Text("MusAi использует контекст текущего диалога.", color = muted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(lines) { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (line.fromUser) accent.copy(alpha = 0.22f) else panel).padding(13.dp)) {
                            Text(if (line.fromUser) "Ты" else "MusAi", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(line.text, color = foreground, fontSize = 14.sp)
                        }
                    }
                }
                if (busy) item { Text("MusAi печатает…", color = muted, fontSize = 12.sp) }
            }
        }
        if (error != null) Text(error, color = Color(0xFFFF8A9A), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(panel).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(value = input, onValueChange = onInput,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp),
                textStyle = androidx.compose.ui.text.TextStyle(color = foreground, fontSize = 14.sp),
                decorationBox = { inner ->
                    Box { if (input.isEmpty()) Text("Напиши сообщение…", color = muted, fontSize = 14.sp); inner() }
                })
            if (busy) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Rounded.Stop, "Остановить запрос", tint = Color(0xFFFF718D))
                }
            } else {
                IconButton(onClick = onSend) { Icon(Icons.Rounded.Send, "Отправить", tint = accent) }
            }
        }
    }
}


@Composable
private fun RichMessage(text: String, foreground: Color, muted: Color, panel: Color, accent: Color) {
    val matches = remember(text) { Regex("```([\\w+#.-]*)\\s*\\n([\\s\\S]*?)```").findAll(text).toList() }
    if (matches.isEmpty()) {
        SelectionContainer { Text(text, color = foreground, fontSize = 14.sp) }
    } else {
        var cursor = 0
        matches.forEach { match ->
            val before = text.substring(cursor, match.range.first).trim()
            if (before.isNotEmpty()) {
                SelectionContainer { Text(before, color = foreground, fontSize = 14.sp) }
                Spacer(Modifier.height(8.dp))
            }
            CodeSnippet(match.groupValues[1].ifBlank { "code" }, match.groupValues[2].trimEnd(), panel, foreground, muted, accent)
            Spacer(Modifier.height(8.dp))
            cursor = match.range.last + 1
        }
        val after = text.substring(cursor).trim()
        if (after.isNotEmpty()) SelectionContainer { Text(after, color = foreground, fontSize = 14.sp) }
    }
}

@Composable
private fun CodeSnippet(language: String, code: String, panel: Color, foreground: Color, muted: Color, accent: Color) {
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF171320)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(language.uppercase(), color = Color(0xFFC5A6FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                Icon(Icons.Rounded.ContentCopy, null, tint = Color(0xFFC5A6FF), modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Копировать", color = Color(0xFFC5A6FF), fontSize = 11.sp)
            }
        }
        SelectionContainer {
            Text(code, color = Color(0xFFF2EFFF), fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()))
        }
    }
}

@Composable
private fun ImageGenerationScreen(
    prompt: String, onPrompt: (String) -> Unit, busy: Boolean, error: String?,
    bitmap: android.graphics.Bitmap?, panel: Color, foreground: Color, muted: Color, accent: Color,
    onBack: () -> Unit, onGenerate: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Назад", tint = foreground) }
            Column {
                Text("Генерация изображений", color = foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Создай картинку по описанию", color = muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("ОПИШИ ИЗОБРАЖЕНИЕ", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = prompt, onValueChange = onPrompt, modifier = Modifier.fillMaxWidth(),
                minLines = 3, maxLines = 5, placeholder = { Text("Например: уютный футуристический город на закате, цифровая иллюстрация…") })
            Spacer(Modifier.height(10.dp))
            Button(onClick = onGenerate, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.AutoAwesome, null)
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "Создаю изображение…" else "Создать изображение")
            }
        }
        if (error != null) Text(error, color = Color(0xFFFF8A9A), fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        if (bitmap != null) {
            Spacer(Modifier.height(12.dp))
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = "Созданное изображение",
                modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)))
        } else if (!busy && error == null) {
            Spacer(Modifier.height(14.dp))
            Text("Результат появится здесь. Для генерации нужен API-ключ и доступ к модели генерации изображений.", color = muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun HistoryScreen(history: List<String>, panel: Color, foreground: Color, muted: Color, onClear: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("История", color = foreground, fontSize = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Очистить") }
        }
        Text("Последние запросы", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        if (history.isEmpty()) Text("История пока пуста. Начни диалог.", color = muted)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(history) { item -> GlassCard(Modifier.fillMaxWidth(), panel) { Text(item, color = foreground, fontSize = 14.sp) } }
        }
    }
}

@Composable
private fun SettingsScreen(apiKey: String, onKey: (String) -> Unit, model: String, onModel: (String) -> Unit,
    dark: Boolean, onDark: (Boolean) -> Unit, panel: Color, foreground: Color, muted: Color) {
    Column(Modifier.fillMaxWidth()) {
        Text("Настройки", color = foreground, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Настрой MusAi под себя", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("GEMINI API", color = Color(0xFFB78BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("API-ключ", color = foreground, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = apiKey, onValueChange = onKey, modifier = Modifier.fillMaxWidth(),
                singleLine = true, placeholder = { Text("Вставь ключ от Google AI Studio") },
                visualTransformation = PasswordVisualTransformation())
            Text("Ключ шифруется Android Keystore на устройстве. Не вставляй его в GitHub или публичные чаты.", color = muted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            Text("Модель", color = foreground, fontWeight = FontWeight.SemiBold)
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(when (model) { "gemini-3.8-flash" -> "Gemini 3.8 Flash"; "gemini-3.5-flash-lite" -> "Gemini 3.5 Flash-Lite"; else -> model })
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Rounded.ExpandMore, null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text("Gemini 3.8 Flash") }, onClick = { onModel("gemini-3.8-flash"); expanded = false })
                    DropdownMenuItem(text = { Text("Gemini 3.5 Flash-Lite") }, onClick = { onModel("gemini-3.5-flash-lite"); expanded = false })
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("ВНЕШНИЙ ВИД", color = Color(0xFFB78BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Тёмная тема", color = foreground, fontWeight = FontWeight.SemiBold)
                    Text(if (dark) "Чёрно-фиолетовое стекло" else "Бело-фиолетовое стекло", color = muted, fontSize = 11.sp)
                }
                Switch(checked = dark, onCheckedChange = onDark)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("MusAi — независимый клиент. Gemini принадлежит Google. Доступность и бесплатные лимиты API зависят от региона и условий Google.", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun BottomBar(selected: Page, panel: Color, foreground: Color, muted: Color,
    accent: Color, onSelect: (Page) -> Unit) {
    val entries = listOf(
        Page.Home to (Icons.Rounded.Home to "Главная"),
        Page.Chat to (Icons.Rounded.ChatBubbleOutline to "Чат"),
        Page.Coder to (Icons.Rounded.Code to "Код"),
        Page.History to (Icons.Rounded.History to "История"),
        Page.Settings to (Icons.Rounded.Settings to "Настройки")
    )
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(panel).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly) {
        entries.forEach { (destination, pair) ->
            Column(Modifier.weight(1f).clickable { onSelect(destination) }.padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(pair.first, null, tint = if (selected == destination) accent else muted, modifier = Modifier.size(21.dp))
                Text(pair.second, color = if (selected == destination) foreground else muted, fontSize = 9.sp)
            }
        }
    }
}
