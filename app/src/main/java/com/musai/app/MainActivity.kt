package com.musai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private enum class Page { Home, Chat, Coder, History, Settings }
private data class ChatLine(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MusAiApp() }
    }
}

@Composable
private fun MusAiApp() {
    var dark by remember { mutableStateOf(true) }
    var page by remember { mutableStateOf(Page.Home) }
    var apiKey by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val chats = remember { mutableStateListOf<ChatLine>() }
    var savedHistory by remember { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val client = remember { GeminiClient() }

    fun submit(coding: Boolean) {
        val prompt = input.trim()
        if (prompt.isBlank() || apiKey.isBlank()) {
            error = if (apiKey.isBlank()) "Сначала добавь Gemini API key в разделе «Настройки»." else "Напиши сообщение."
            return
        }
        sendMessage(prompt, coding, apiKey, client, scope, { busy = it }, { chats.add(it) }, { error = it }, { savedHistory = savedHistory + prompt })
        input = ""
        error = null
    }

    val bgTop = if (dark) Color(0xFF100B1C) else Color(0xFFF8F5FF)
    val bgBottom = if (dark) Color(0xFF080710) else Color(0xFFEDE5FF)
    val panel = if (dark) Color(0xFF251B38).copy(alpha = 0.78f) else Color.White.copy(alpha = 0.76f)
    val text = if (dark) Color(0xFFF8F3FF) else Color(0xFF241638)
    val muted = if (dark) Color(0xFFB9A9D0) else Color(0xFF77668F)
    val accent = Color(0xFFB78BFF)
    val gradient = Brush.linearGradient(listOf(bgTop, bgBottom, if (dark) Color(0xFF24133C) else Color(0xFFE1D3FF)))

    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = accent, background = bgTop, surface = panel, onSurface = text)
        else lightColorScheme(primary = Color(0xFF8050C8), background = bgTop, surface = panel, onSurface = text)
    ) {
        Box(
            Modifier.fillMaxSize().background(gradient)
                .pointerInput(page) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, amount -> total += amount },
                        onDragEnd = {
                            val pages = Page.values()
                            val index = pages.indexOf(page)
                            if (total < -70) page = pages[(index + 1).coerceAtMost(pages.lastIndex)]
                            if (total > 70) page = pages[(index - 1).coerceAtLeast(0)]
                            total = 0f
                        }
                    )
                }
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                TopBar(dark, text, muted, onTheme = { dark = !dark })
                Spacer(Modifier.height(12.dp))
                AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { selected ->
                    when (selected) {
                        Page.Home -> HomeScreen(panel, text, muted, accent,
                            onChat = { page = Page.Chat }, onCode = { page = Page.Coder }, onSettings = { page = Page.Settings })
                        Page.Chat -> ConversationScreen("AI Chat", false, chats, input, busy, error, panel, text, muted, accent,
                            onInput = { input = it }, onSend = { sendMessage(input, false, apiKey, client, scope, { busy = it }, { chats = chats + it }, { error = it }, { savedHistory = savedHistory + input }); input = ""; error = null })
                        Page.Coder -> ConversationScreen("AI Coder", true, chats, input, busy, error, panel, text, muted, accent,
                            onInput = { input = it }, onSend = { sendMessage(input, true, apiKey, client, scope, { busy = it }, { chats = chats + it }, { error = it }, { savedHistory = savedHistory + input }); input = ""; error = null })
                        Page.History -> HistoryScreen(savedHistory, panel, text, muted)
                        Page.Settings -> SettingsScreen(apiKey, { apiKey = it }, dark, { dark = it }, panel, text, muted)
                    }
                }
                Spacer(Modifier.weight(1f))
                BottomBar(page, panel, text, muted, accent) { page = it }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

private fun sendMessage(
    prompt: String, coding: Boolean, key: String, client: GeminiClient,
    scope: kotlinx.coroutines.CoroutineScope, setBusy: (Boolean) -> Unit,
    addLine: (ChatLine) -> Unit, setError: (String?) -> Unit, save: () -> Unit
) {
    if (prompt.isBlank() || key.isBlank()) {
        setError(if (key.isBlank()) "Сначала добавь Gemini API key в разделе «Настройки»." else "Напиши сообщение.")
        return
    }
    val clean = prompt.trim()
    addLine(ChatLine(clean, true))
    save()
    setBusy(true)
    scope.launch {
        try {
            addLine(ChatLine(client.generate(key, clean, coding), false))
        } catch (e: Exception) {
            setError(e.message ?: "Не удалось связаться с Gemini.")
        } finally {
            setBusy(false)
        }
    }
}

@Composable
private fun TopBar(dark: Boolean, text: Color, muted: Color, onTheme: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(Brush.linearGradient(listOf(Color(0xFFB88CFF), Color(0xFF6840B8)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("MusAi", color = text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Your creative intelligence", color = muted, fontSize = 11.sp)
        }
        IconButton(onClick = onTheme) {
            Icon(if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, "Переключить тему", tint = text)
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(color).padding(18.dp), content = content)
}

@Composable
private fun HomeScreen(panel: Color, text: Color, muted: Color, accent: Color, onChat: () -> Unit, onCode: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(16.dp))
        Text("Привет! ✨", color = muted, fontSize = 15.sp)
        Text("Что создадим\nсегодня?", color = text, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("MUSAI INTELLIGENCE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(8.dp))
            Text("Идеи превращаются в результат.", color = text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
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
            FeatureCard("AI Coder", "Код и проекты", Icons.Rounded.Code, panel, text, muted, Modifier.weight(1f), onCode)
            FeatureCard("Настройки", "Модель и тема", Icons.Rounded.Tune, panel, text, muted, Modifier.weight(1f), onSettings)
        }
        Spacer(Modifier.height(14.dp))
        Text("ТВОЯ AI-СТУДИЯ", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = accent)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Gemini 2.5 Flash", color = text, fontWeight = FontWeight.SemiBold)
                    Text("Подключи свой API-ключ в настройках", color = muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, panel: Color, text: Color, muted: Color, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier.clickable(onClick = onClick), panel) {
        Icon(icon, null, tint = Color(0xFFB78BFF), modifier = Modifier.size(25.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, color = text, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun ConversationScreen(
    title: String, coding: Boolean, lines: List<ChatLine>, input: String, busy: Boolean, error: String?,
    panel: Color, text: Color, muted: Color, accent: Color, onInput: (String) -> Unit, onSend: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Text(title, color = text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text(if (coding) "Помощник по программированию" else "Твой AI-помощник", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        if (lines.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), panel) {
                Icon(if (coding) Icons.Rounded.Terminal else Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(8.dp))
                Text(if (coding) "Опиши задачу или вставь фрагмент кода." else "Спроси о чём угодно или поделись идеей.", color = text, fontWeight = FontWeight.Medium)
                Text("Ответы генерируются через Gemini API.", color = muted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(lines) { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = 310.dp).clip(RoundedCornerShape(18.dp)).background(if (line.fromUser) accent.copy(alpha = 0.24f) else panel).padding(13.dp)) {
                            Text(if (line.fromUser) "Ты" else "MusAi", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(line.text, color = text, fontSize = 14.sp)
                        }
                    }
                }
                if (busy) item { Text("MusAi печатает…", color = muted, fontSize = 12.sp) }
            }
        }
        if (error != null) {
            Text(error, color = Color(0xFFFF8A9A), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(panel).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(value = input, onValueChange = onInput, modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp), textStyle = androidx.compose.ui.text.TextStyle(color = text, fontSize = 14.sp), decorationBox = { inner ->
                Box { if (input.isEmpty()) Text("Напиши сообщение…", color = muted, fontSize = 14.sp); inner() }
            })
            IconButton(onClick = onSend, enabled = !busy) {
                Icon(Icons.Rounded.Send, "Отправить", tint = accent)
            }
        }
    }
}

@Composable
private fun HistoryScreen(history: List<String>, panel: Color, text: Color, muted: Color) {
    Column {
        Text("История", color = text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Недавние запросы на этом экране", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        if (history.isEmpty()) Text("Пока здесь пусто. Начни диалог, и запросы появятся здесь.", color = muted)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(history.reversed()) { item ->
                GlassCard(Modifier.fillMaxWidth(), panel) { Text(item, color = text, fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun SettingsScreen(apiKey: String, onKey: (String) -> Unit, dark: Boolean, onDark: (Boolean) -> Unit, panel: Color, text: Color, muted: Color) {
    Column {
        Text("Настройки", color = text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Настрой MusAi под себя", color = muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("GEMINI API", color = Color(0xFFB78BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("API-ключ", color = text, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = apiKey, onValueChange = onKey, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Вставь свой ключ") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Text("Ключ хранится только в памяти приложения и не записывается в репозиторий. После перезапуска его нужно ввести снова.", color = muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), panel) {
            Text("ВНЕШНИЙ ВИД", color = Color(0xFFB78BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Тёмная тема", color = text, fontWeight = FontWeight.SemiBold)
                    Text(if (dark) "Чёрно-фиолетовое стекло" else "Бело-фиолетовое стекло", color = muted, fontSize = 11.sp)
                }
                Switch(checked = dark, onCheckedChange = onDark)
            }
        }
    }
}

@Composable
private fun BottomBar(selected: Page, panel: Color, text: Color, muted: Color, accent: Color, onSelect: (Page) -> Unit) {
    val entries = listOf(
        Page.Home to (Icons.Rounded.Home to "Главная"),
        Page.Chat to (Icons.Rounded.ChatBubbleOutline to "Чат"),
        Page.Coder to (Icons.Rounded.Code to "Код"),
        Page.History to (Icons.Rounded.History to "История"),
        Page.Settings to (Icons.Rounded.Settings to "Настройки")
    )
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(panel).padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        entries.forEach { (page, pair) ->
            Column(Modifier.weight(1f).clickable { onSelect(page) }.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(pair.first, null, tint = if (selected == page) accent else muted, modifier = Modifier.size(21.dp))
                Text(pair.second, color = if (selected == page) text else muted, fontSize = 9.sp)
            }
        }
    }
}
