package com.songai.arena

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

private data class QuizQuestion(val category: String, val question: String, val answer: String)
private enum class Screen { HOME, STAGE, QUESTIONS, SETTINGS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SongAiArenaApp(this) }
    }
}

private fun parseCsvLine(line: String): List<String> {
    val out = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        when {
            c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { cell.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { out.add(cell.toString()); cell.setLength(0) }
            else -> cell.append(c)
        }
        i++
    }
    out.add(cell.toString())
    return out
}

private fun loadBundledQuestions(context: Context): List<QuizQuestion> {
    val result = mutableListOf<QuizQuestion>()
    context.assets.open("questions.csv").use { stream ->
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trimStart('\uFEFF').trim()
                if (line.isBlank() || line.startsWith("<PARSED") || line.startsWith("TAB NAME:") || line.startsWith("index,")) return@forEach
                val cells = parseCsvLine(line)
                // Exported source includes a numeric index before category/question/answer.
                val offset = if (cells.size >= 4 && cells[0].toIntOrNull() != null) 1 else 0
                if (cells.size >= offset + 3) {
                    val category = cells[offset].trim()
                    val question = cells[offset + 1].trim()
                    val answer = cells[offset + 2].trim()
                    if (category.isNotBlank() && question.isNotBlank() && answer.isNotBlank()) {
                        result.add(QuizQuestion(category, question, answer))
                    }
                }
            }
        }
    }
    return result
}

private fun loadQuestions(context: Context): MutableList<QuizQuestion> {
    val prefs = context.getSharedPreferences("songai_arena", Context.MODE_PRIVATE)
    val saved = prefs.getString("questions_json", null)
    if (saved != null) {
        try {
            val arr = JSONArray(saved)
            val list = mutableListOf<QuizQuestion>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(QuizQuestion(o.optString("category"), o.optString("question"), o.optString("answer")))
            }
            if (list.isNotEmpty()) return list
        } catch (_: Exception) { }
    }
    return loadBundledQuestions(context).toMutableList()
}

private fun saveQuestions(context: Context, questions: List<QuizQuestion>) {
    val arr = JSONArray()
    questions.forEach {
        arr.put(JSONObject().put("category", it.category).put("question", it.question).put("answer", it.answer))
    }
    context.getSharedPreferences("songai_arena", Context.MODE_PRIVATE).edit()
        .putString("questions_json", arr.toString()).apply()
}

@Composable
private fun SongAiArenaApp(context: Context) {
    val prefs = remember { context.getSharedPreferences("songai_arena", Context.MODE_PRIVATE) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    var username by remember { mutableStateOf(prefs.getString("tiktok_username", "") ?: "") }
    var duration by remember { mutableIntStateOf(prefs.getInt("duration", 20).coerceIn(5, 90)) }
    var questions by remember { mutableStateOf(loadQuestions(context)) }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var search by remember { mutableStateOf("") }
    var questionText by remember { mutableStateOf("") }
    var answerText by remember { mutableStateOf("") }
    var categoryText by remember { mutableStateOf("Genel Kültür") }
    var editingIndex by remember { mutableIntStateOf(-1) }
    var current by remember { mutableStateOf<QuizQuestion?>(null) }
    var reveal by remember { mutableStateOf(false) }
    var remaining by remember { mutableIntStateOf(duration) }
    var running by remember { mutableStateOf(false) }
    var winner by remember { mutableStateOf("") }
    var manualWinner by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("TikTok LIVE bağlantısı kapalı") }
    var liveCommentCount by remember { mutableIntStateOf(0) }
    val coordinator = remember {
        LiveCommentCoordinator { selected ->
            winner = selected.username
            reveal = true
            running = false
            status = "🏆 @${selected.username} ilk doğru cevabı verdi"
        }
    }
    val liveClient = remember {
        TikTokLiveClient(
            context = context,
            onStatus = { status = it },
            onComment = { event ->
                liveCommentCount++
                coordinator.onComment(event)
            }
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            coordinator.stopQuestion()
            liveClient.disconnect()
        }
    }

    LaunchedEffect(running) {
        while (running && remaining > 0) {
            delay(1000)
            remaining = (remaining - 1).coerceAtLeast(0)
        }
        if (remaining == 0) {
            running = false
            coordinator.stopQuestion()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("SongAI ARENA", style = MaterialTheme.typography.headlineMedium)
                Text("Canlı yarışma yönetimi", color = MaterialTheme.colorScheme.secondary)
                when (screen) {
                    Screen.HOME -> {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("SORU BANKASI", style = MaterialTheme.typography.titleMedium)
                                Text("${questions.size} soru • ${questions.map { it.category }.distinct().size} kategori")
                                Text("Yayıncı: " + if (username.isBlank()) "Ayarlanmadı" else "@$username")
                                Text(status, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                        Button(onClick = {
                            if (questions.isNotEmpty()) {
                                coordinator.stopQuestion()
                                current = questions.random()
                                remaining = duration
                                reveal = false
                                winner = ""
                                running = false
                                screen = Screen.STAGE
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("YARIŞMAYI AÇ") }
                        OutlinedButton(onClick = { screen = Screen.QUESTIONS }, modifier = Modifier.fillMaxWidth()) { Text("SORU BANKASI") }
                        OutlinedButton(onClick = { screen = Screen.SETTINGS }, modifier = Modifier.fillMaxWidth()) { Text("AYARLAR") }
                    }
                    Screen.STAGE -> {
                        Text("YARIŞMA SAHNESİ", style = MaterialTheme.typography.titleLarge)
                        Text("TikTok LIVE: $status", color = MaterialTheme.colorScheme.secondary)
                        Text("Alınan yorum: $liveCommentCount")
                        Text(current?.category ?: "Kategori", color = MaterialTheme.colorScheme.secondary)
                        Text(current?.question ?: "Soru seçilmedi", style = MaterialTheme.typography.headlineSmall)
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(if (reveal) "DOĞRU CEVAP" else "CEVAP BEKLENİYOR", style = MaterialTheme.typography.labelLarge)
                                Text(if (reveal) current?.answer ?: "" else "••••••••", style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                        Text("Kalan süre: $remaining sn", style = MaterialTheme.typography.headlineMedium)
                        if (winner.isNotBlank()) Text("🏆 KAZANAN: $winner", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                coordinator.startQuestion(current?.answer.orEmpty())
                                remaining = duration
                                reveal = false
                                winner = ""
                                running = true
                            }) { Text("BAŞLAT") }
                            OutlinedButton(onClick = {
                                running = false
                                coordinator.stopQuestion()
                                reveal = true
                            }) { Text("CEVABI GÖSTER") }
                        }
                        OutlinedTextField(value = manualWinner, onValueChange = { manualWinner = it }, label = { Text("Kazanan kullanıcı adı (manuel)") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { if (manualWinner.isNotBlank()) winner = manualWinner.trim() }, modifier = Modifier.fillMaxWidth()) { Text("KAZANANI DUYUR") }
                        OutlinedButton(onClick = {
                            running = false
                            coordinator.stopQuestion()
                            if (questions.isNotEmpty()) {
                                current = questions.random()
                                remaining = duration
                                reveal = false
                                winner = ""
                                manualWinner = ""
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("SONRAKİ SORU") }
                        OutlinedButton(onClick = { running = false; coordinator.stopQuestion(); screen = Screen.HOME }) { Text("ANA MENÜ") }
                    }
                    Screen.QUESTIONS -> {
                        Text("SORU BANKASI • ${questions.size} SORU", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Soru ara") }, modifier = Modifier.fillMaxWidth())
                        val categories = listOf("Tümü") + questions.map { it.category }.distinct().sorted()
                        var categoryMenu by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { categoryMenu = true }) { Text(selectedCategory) }
                            DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                                categories.forEach { cat -> DropdownMenuItem(text = { Text(cat) }, onClick = { selectedCategory = cat; categoryMenu = false }) }
                            }
                        }
                        OutlinedTextField(value = categoryText, onValueChange = { categoryText = it }, label = { Text("Kategori") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = questionText, onValueChange = { questionText = it }, label = { Text("Soru") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = answerText, onValueChange = { answerText = it }, label = { Text("Doğru cevap") }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (categoryText.isNotBlank() && questionText.isNotBlank() && answerText.isNotBlank()) {
                                    val updated = questions.toMutableList()
                                    val q = QuizQuestion(categoryText.trim(), questionText.trim(), answerText.trim())
                                    if (editingIndex in updated.indices) updated[editingIndex] = q else updated.add(q)
                                    questions = updated
                                    saveQuestions(context, updated)
                                    editingIndex = -1
                                    questionText = ""; answerText = ""; categoryText = "Genel Kültür"
                                }
                            }) { Text(if (editingIndex >= 0) "GÜNCELLE" else "SORU EKLE") }
                            OutlinedButton(onClick = { editingIndex = -1; questionText = ""; answerText = ""; categoryText = "Genel Kültür" }) { Text("TEMİZLE") }
                        }
                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val filtered = questions.withIndex().filter { (_, q) ->
                                (selectedCategory == "Tümü" || q.category == selectedCategory) &&
                                (search.isBlank() || q.question.contains(search, true) || q.answer.contains(search, true))
                            }
                            items(filtered, key = { it.index }) { indexed ->
                                ElevatedCard {
                                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(indexed.value.category, color = MaterialTheme.colorScheme.secondary)
                                        Text(indexed.value.question)
                                        Text("Cevap: ${indexed.value.answer}")
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = {
                                                editingIndex = indexed.index
                                                categoryText = indexed.value.category
                                                questionText = indexed.value.question
                                                answerText = indexed.value.answer
                                            }) { Text("DÜZENLE") }
                                            TextButton(onClick = {
                                                val updated = questions.toMutableList()
                                                updated.removeAt(indexed.index)
                                                questions = updated
                                                saveQuestions(context, updated)
                                            }) { Text("SİL") }
                                            TextButton(onClick = {
                                                coordinator.stopQuestion()
                                                current = indexed.value
                                                remaining = duration
                                                reveal = false
                                                winner = ""
                                                screen = Screen.STAGE
                                            }) { Text("SAHNEYE AL") }
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { screen = Screen.HOME }, modifier = Modifier.fillMaxWidth()) { Text("ANA MENÜ") }
                    }
                    Screen.SETTINGS -> {
                        Text("AYARLAR", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(value = username, onValueChange = { username = it.removePrefix("@").trim() }, label = { Text("TikTok kullanıcı adı") }, modifier = Modifier.fillMaxWidth())
                        Text("Soru süresi: $duration saniye")
                        Slider(value = duration.toFloat(), onValueChange = { duration = it.toInt().coerceIn(5, 90) }, valueRange = 5f..90f)
                        Button(onClick = {
                            prefs.edit().putString("tiktok_username", username).putInt("duration", duration).apply()
                            status = if (username.isBlank()) "TikTok kullanıcı adı girilmedi" else "@$username kaydedildi"
                        }, modifier = Modifier.fillMaxWidth()) { Text("AYARLARI KAYDET") }
                        Button(
                            onClick = { liveClient.connect(username) },
                            enabled = username.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("TIKTOK LIVE'A BAĞLAN") }
                        OutlinedButton(
                            onClick = { liveClient.disconnect() },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("BAĞLANTIYI KES") }
                        Text(status, color = MaterialTheme.colorScheme.secondary)
                        Text("Bağlantı, uygulama içine gömülü Node.js motoru ve resmi olmayan TikTok LIVE Webcast entegrasyonu üzerinden çalışır. TikTok tarafındaki değişiklikler bağlantıyı etkileyebilir.", color = MaterialTheme.colorScheme.secondary)
                        OutlinedButton(onClick = { screen = Screen.HOME }, modifier = Modifier.fillMaxWidth()) { Text("GERİ") }
                    }
                }
            }
        }
    }
}
