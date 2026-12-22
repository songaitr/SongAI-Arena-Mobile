package com.songai.arena

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private enum class Screen { HOME, STAGE, QUESTIONS, SETTINGS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SongAiArenaApp() }
    }
}

@Composable
private fun SongAiArenaApp() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    var username by remember { mutableStateOf("") }
    var duration by remember { mutableIntStateOf(20) }
    var connected by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("Türkiye'nin başkenti neresidir?") }
    var answer by remember { mutableStateOf("Ankara") }
    var reveal by remember { mutableStateOf(false) }
    var remaining by remember { mutableIntStateOf(duration) }
    var running by remember { mutableStateOf(false) }
    var winner by remember { mutableStateOf("") }
    val questions = remember { mutableStateListOf(
        "Türkiye'nin başkenti neresidir?" to "Ankara",
        "En büyük gezegen hangisidir?" to "Jüpiter",
        "Bir yılda kaç ay vardır?" to "12"
    ) }

    LaunchedEffect(running) {
        while (running && remaining > 0) {
            delay(1000)
            remaining -= 1
        }
        if (remaining == 0) running = false
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("SongAI ARENA", style = MaterialTheme.typography.headlineMedium)
                Text("İnteraktif yarışma sahnesi", color = MaterialTheme.colorScheme.secondary)
                when (screen) {
                    Screen.HOME -> {
                        Button(onClick = { screen = Screen.STAGE }, modifier = Modifier.fillMaxWidth()) { Text("YARIŞMAYI AÇ") }
                        OutlinedButton(onClick = { screen = Screen.QUESTIONS }, modifier = Modifier.fillMaxWidth()) { Text("SORU BANKASI") }
                        OutlinedButton(onClick = { screen = Screen.SETTINGS }, modifier = Modifier.fillMaxWidth()) { Text("AYARLAR") }
                        Text("TikTok: " + if (connected) "Bağlı" else "Bağlı değil")
                    }
                    Screen.STAGE -> {
                        Text("YARIŞMA SAHNESİ", style = MaterialTheme.typography.titleLarge)
                        Text(question, style = MaterialTheme.typography.headlineSmall)
                        Text(if (reveal) "DOĞRU CEVAP: $answer" else "Cevap bekleniyor…")
                        Text("Kalan süre: $remaining sn", style = MaterialTheme.typography.headlineMedium)
                        if (winner.isNotBlank()) Text("🏆 KAZANAN: $winner", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { remaining = duration; reveal = false; winner = ""; running = true }) { Text("BAŞLAT") }
                            OutlinedButton(onClick = { running = false; reveal = true }) { Text("CEVABI GÖSTER") }
                        }
                        OutlinedButton(onClick = { screen = Screen.HOME }) { Text("ANA MENÜ") }
                    }
                    Screen.QUESTIONS -> {
                        Text("SORU BANKASI", style = MaterialTheme.typography.titleLarge)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(questions) { item ->
                                ElevatedCard(onClick = { question = item.first; answer = item.second; remaining = duration; reveal = false; screen = Screen.STAGE }) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(item.first)
                                        Text("Cevap: " + item.second, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { screen = Screen.HOME }) { Text("GERİ") }
                    }
                    Screen.SETTINGS -> {
                        Text("AYARLAR", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(value = username, onValueChange = { username = it.removePrefix("@") }, label = { Text("TikTok kullanıcı adı") }, modifier = Modifier.fillMaxWidth())
                        Text("Yayıncı: " + if (username.isBlank()) "Belirtilmedi" else "@$username")
                        Text("Soru süresi: $duration saniye")
                        Slider(value = duration.toFloat(), onValueChange = { duration = it.toInt().coerceIn(5, 90) }, valueRange = 5f..90f)
                        Button(onClick = { connected = false }, modifier = Modifier.fillMaxWidth()) { Text("TikTok bağlantısını kes") }
                        Text("Bağlantı modülü henüz etkinleştirilmedi. TikTok kapalı olsa da yarışma kullanılabilir.", color = MaterialTheme.colorScheme.secondary)
                        OutlinedButton(onClick = { screen = Screen.HOME }) { Text("GERİ") }
                    }
                }
            }
        }
    }
}
