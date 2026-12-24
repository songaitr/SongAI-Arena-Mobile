
package com.songai.arena

import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import android.os.Handler
import android.os.Looper

private val Navy = Color(0xFF071329)
private val Panel = Color(0xFF0D1D3B)
private val Gold = Color(0xFFE7B957)
private val Cyan = Color(0xFF38C7F4)
private val Purple = Color(0xFF9C62FF)
private val Green = Color(0xFF39D98A)
private val Red = Color(0xFFFF5364)

data class QuizQuestion(
    val id: Long,
    val category: String,
    val difficulty: String,
    val question: String,
    val answer: String
)

class QuestionStore(context: android.content.Context) :
    SQLiteOpenHelper(context, "songai_arena.db", null, 2) {

    init {
        seedBundledQuestionsIfNeeded(context.applicationContext)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE questions(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "category TEXT NOT NULL," +
                "difficulty TEXT NOT NULL," +
                "question TEXT NOT NULL," +
                "answer TEXT NOT NULL," +
                "used INTEGER NOT NULL DEFAULT 0)"
        )

        db.execSQL("CREATE TABLE IF NOT EXISTS app_meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")

        val samples = listOf(
            arrayOf("Coğrafya", "Kolay", "Türkiye'nin en uzun nehri hangisidir?", "Kızılırmak"),
            arrayOf("Bilim", "Kolay", "Suyun kimyasal formülü nedir?", "H₂O"),
            arrayOf("Tarih", "Orta", "İstanbul hangi yıl fethedilmiştir?", "1453"),
            arrayOf("Genel Kültür", "Orta", "Dünyanın en büyük okyanusu hangisidir?", "Pasifik Okyanusu"),
            arrayOf("Müzik", "Kolay", "Bağlamada en kalın tel grubuna ne ad verilir?", "Bam telleri")
        )

        samples.forEach { row ->
            val values = ContentValues().apply {
                put("category", row[0])
                put("difficulty", row[1])
                put("question", row[2])
                put("answer", row[3])
            }
            db.insert("questions", null, values)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("CREATE TABLE IF NOT EXISTS app_meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    private fun seedBundledQuestionsIfNeeded(context: android.content.Context) {
        val db = writableDatabase
        db.execSQL("CREATE TABLE IF NOT EXISTS app_meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        val alreadySeeded = db.rawQuery(
            "SELECT value FROM app_meta WHERE key=?",
            arrayOf("bundled_questions_v1")
        ).use { it.moveToFirst() }
        if (alreadySeeded) return

        db.beginTransaction()
        try {
            var inserted = 0
            BufferedReader(
                InputStreamReader(
                    context.assets.open("SongAI_Arena_1000_Benzersiz_Soru.csv"),
                    Charsets.UTF_8
                )
            ).useLines { lines ->
                lines.drop(1).forEach { line ->
                    val fields = parseCsvLine(line)
                    if (fields.size >= 4) {
                        val category = fields[1].trim().ifBlank { "Genel Kültür" }
                        val question = fields[2].trim()
                        val answer = fields[3].trim()
                        if (question.isNotBlank() && answer.isNotBlank()) {
                            val exists = db.rawQuery(
                                "SELECT 1 FROM questions WHERE question=? LIMIT 1",
                                arrayOf(question)
                            ).use { it.moveToFirst() }
                            if (!exists) {
                                val values = ContentValues().apply {
                                    put("category", category)
                                    put("difficulty", "Orta")
                                    put("question", question)
                                    put("answer", answer)
                                }
                                db.insert("questions", null, values)
                                inserted++
                            }
                        }
                    }
                }
            }
            db.execSQL(
                "INSERT OR REPLACE INTO app_meta(key,value) VALUES(?,?)",
                arrayOf("bundled_questions_v1", inserted.toString())
            )
            db.setTransactionSuccessful()
        } catch (error: Exception) {
            android.util.Log.e("SongAI Arena", "Bundled question import failed", error)
        } finally {
            db.endTransaction()
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    fields.add(field.toString())
                    field.setLength(0)
                }
                else -> field.append(char)
            }
            index++
        }
        fields.add(field.toString())
        return fields
    }

    fun all(): List<QuizQuestion> {
        val result = mutableListOf<QuizQuestion>()
        readableDatabase.rawQuery(
            "SELECT id,category,difficulty,question,answer FROM questions ORDER BY id DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    QuizQuestion(
                        cursor.getLong(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4)
                    )
                )
            }
        }
        return result
    }

    fun add(category: String, difficulty: String, question: String, answer: String) {
        val values = ContentValues().apply {
            put("category", category)
            put("difficulty", difficulty)
            put("question", question)
            put("answer", answer)
        }
        writableDatabase.insert("questions", null, values)
    }

    fun update(item: QuizQuestion) {
        val values = ContentValues().apply {
            put("category", item.category)
            put("difficulty", item.difficulty)
            put("question", item.question)
            put("answer", item.answer)
        }
        writableDatabase.update(
            "questions",
            values,
            "id=?",
            arrayOf(item.id.toString())
        )
    }

    fun deleteMany(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        writableDatabase.delete(
            "questions",
            "id IN ($placeholders)",
            ids.map { it.toString() }.toTypedArray()
        )
    }

    fun random(): QuizQuestion? =
        all().filter { it.question.isNotBlank() }.shuffled().firstOrNull()

    fun importCsv(uri: Uri, resolver: android.content.ContentResolver): Int {
        var count = 0
        resolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                lines.drop(1).forEach { line ->
                    val parts = parseCsvLine(line)
                    if (parts.size >= 4) {
                        val category = parts[1].trim().ifBlank { "Genel Kültür" }
                        val question = parts[2].trim()
                        val answer = parts[3].trim()
                        if (question.isNotBlank() && answer.isNotBlank()) {
                            add(category, "Orta", question, answer)
                            count++
                        }
                    } else if (parts.size >= 3) {
                        val category = parts[0].trim().trim('"').ifBlank { "Genel Kültür" }
                        val question = parts[1].trim().trim('"')
                        val answer = parts[2].trim().trim('"')
                        if (question.isNotBlank() && answer.isNotBlank()) {
                            add(category, "Orta", question, answer)
                            count++
                        }
                    }
                }
            }
        }
        return count
    }}

class MainActivity : ComponentActivity() {
    private lateinit var store: QuestionStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = QuestionStore(this)
        setContent { ArenaApp(store) }
    }
}

@Composable
private fun ArenaApp(store: QuestionStore) {
    var page by remember { mutableStateOf("home") }
    var questions by remember { mutableStateOf(store.all()) }
    var current by remember { mutableStateOf<QuizQuestion?>(null) }
val context = LocalContext.current

val preferences = remember {
    context.getSharedPreferences("songai_arena_settings", android.content.Context.MODE_PRIVATE)
}

var duration by remember {
    mutableIntStateOf(preferences.getInt("duration", 30))
}

var seconds by remember { mutableIntStateOf(duration) }
var tiktokUsername by remember {
    mutableStateOf(preferences.getString("tiktok_username", "") ?: "")
}
var bridgeStarting by remember { mutableStateOf(false) }
var bridgeMessage by remember { mutableStateOf("TikTok bağlantısı henüz başlatılmadı.") }
var kickConnected by remember { mutableStateOf(false) }
var kickModeActive by remember { mutableStateOf(false) }
var kickStarting by remember { mutableStateOf(false) }
var kickMessage by remember { mutableStateOf("Kick bağlantısı henüz başlatılmadı.") }
var kickError by remember { mutableStateOf<String?>(null) }

var announcement by remember {
    mutableStateOf(
        preferences.getString(
            "announcement",
            "CEVABINIZI YORUMLARA YAZIN!"
        ) ?: "CEVABINIZI YORUMLARA YAZIN!"
    )
}
    var running by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    var aiInfo by remember {
        mutableStateOf("Yapay zekâ soru üretimi için güvenli sunucu adresi henüz tanımlanmadı.")
    }
    LaunchedEffect(duration, announcement) {
        preferences.edit()
            .putInt("duration", duration)
            .putString("announcement", announcement)
            .apply()
    }
    
    val tone = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 55) }
    var bridgeConnected by remember { mutableStateOf(false) }
var bridgeError by remember { mutableStateOf<String?>(null) }
var winner by remember { mutableStateOf<String?>(null) }

val mainHandler = remember { Handler(Looper.getMainLooper()) }

val kickBridge = remember {
    KickLiveManager(
        onStatus = { connected, error ->
            mainHandler.post {
                kickConnected = connected
                kickStarting = false
                kickError = error
                kickMessage = if (connected) "Kick hesabı bağlandı. Sohbet yorumları izleniyor." else (error ?: "Kick bağlantısı kapalı.")
            }
        },
        onAuthUrl = { url ->
            mainHandler.post {
                try {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                } catch (_: Exception) {
                    kickStarting = false
                    kickError = "Kick yetkilendirme sayfası açılamadı."
                }
            }
        },
        onChat = { username, content ->
            mainHandler.post {
                kickMessage = "Kick yorumu alındı: $username: $content"
            }
        },
        onWinner = { username, displayName, answer ->
            mainHandler.post {
                if (winner == null) {
                    val kickProfileName = username.ifBlank { displayName }.trim().removePrefix("@")
                    winner = kickProfileName.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "Kick kullanıcısı"
                    reveal = true
                    running = false
                    tone.startTone(ToneGenerator.TONE_PROP_ACK, 600)
                }
            }
        },
        onStreamConfig = { url, key ->
            mainHandler.post {
                val endpoint = url.trimEnd('/') + "/" + key
                try {
                    KickStreamService.start(context, endpoint)
                    kickMessage = "Kick yayın servisi başlatılıyor…"
                } catch (error: Exception) {
                    kickError = "Yayın servisi başlatılamadı: " + error.message
                }
            }
        }
    )
}

DisposableEffect(kickBridge) { onDispose { kickBridge.close() } }

LaunchedEffect(page, current?.id, seconds, announcement, reveal, winner) {
    if (page == "stage") {
        ArenaStreamState.question = current?.question ?: "SongAİ Arena"
        ArenaStreamState.category = current?.category ?: "CANLI YARIŞMA"
        ArenaStreamState.seconds = seconds
        ArenaStreamState.announcement = announcement
        ArenaStreamState.winner = winner ?: ""
        ArenaStreamState.answer = current?.answer ?: ""
        ArenaStreamState.reveal = reveal
    }
}

LaunchedEffect(kickModeActive) {
    val activity = context as? android.app.Activity
    activity?.requestedOrientation = if (kickModeActive) {
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }
}

DisposableEffect(Unit) {
    onDispose {
        (context as? android.app.Activity)?.requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
}

val bridge = remember {
    TikTokLiveManager(
        onStatus = { connected, error ->
            mainHandler.post {
                bridgeConnected = connected
                bridgeStarting = false
                bridgeError = error
                bridgeMessage = if (connected) "TikTok LIVE bağlantısı kuruldu." else (error ?: "TikTok LIVE bağlantısı kapalı.")
            }
        },
        onWinner = { username, displayName, answer ->
            mainHandler.post {
                if (winner == null) {
                    winner = displayName.ifBlank { username }
                    reveal = true
                    running = false
                    tone.startTone(ToneGenerator.TONE_PROP_ACK, 600)
                }
            }
        },
        onChat = { _, _ -> }
    )
}

DisposableEffect(bridge) {
    onDispose {
        bridge.close()
    }
}

LaunchedEffect(page, current?.id) {
    if (page == "stage" && current != null) {
        winner = null
        bridge.setQuestion(
            current!!.id.toString(),
            current!!.answer
        )
        kickBridge.setQuestion(current!!.id.toString(), current!!.answer)
    }
}

LaunchedEffect(reveal, winner, page) {
    if (reveal && page == "stage") {
        delay(5000)
        current = store.random()
        seconds = duration
        reveal = false
        winner = null
        running = true
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 250)
    }
}
    
    

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val count = store.importCsv(uri, context.contentResolver)
            questions = store.all()
            aiInfo = "$count soru içe aktarıldı."
        }
    }

    BackHandler(enabled = page != "home") {
        running = false
        page = "home"
    }

    LaunchedEffect(page, running, seconds) {
        if (page == "stage" && running && seconds > 0) {
            delay(1000)
            seconds--
            if (seconds in 1..10) {
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 100)
            }
            if (seconds == 0) {
                reveal = true
                running = false
                tone.startTone(ToneGenerator.TONE_PROP_NACK, 700)
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold,
            background = Navy,
            surface = Panel
        )
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color(0xFF101F40), Color(0xFF030814), Color(0xFF080D1B))
                )
            )
        ) {
            when (page) {
                "home" -> HomeScreen(
                    questions.size,
                    onTikTok = { page = "tiktok" },
                    onKick = { page = "kick" },
                    onStart = {
                        current = store.random()
                        seconds = duration
                        reveal = false
                        running = true
                        page = "stage"
                    },
                    onAdmin = { page = "admin" },
                    onBank = { page = "bank" },
                    onAi = { page = "ai" },
                    onSettings = { page = "settings" }
                )

                "kick" -> KickConnectScreen(
                    connected = kickConnected,
                    starting = kickStarting,
                    error = kickError,
                    message = kickMessage,
                    onBack = { page = "home" },
                    onStart = {
                        kickModeActive = true
                        kickStarting = true
                        kickError = null
                        kickMessage = "Kick hesabı için güvenli yetkilendirme başlatılıyor..."
                        kickBridge.connect()
                    },
                    onPublish = { kickBridge.requestStreamConfig() },
                    onStop = {
                        KickStreamService.stop(context)
                        kickModeActive = false
                        kickBridge.disconnect()
                        kickConnected = false
                        kickStarting = false
                        kickError = null
                        kickMessage = "Kick bağlantısı durduruldu."
                    }
                )

                "stage" -> StageScreen(
                    current,
                    seconds,
                    announcement,
                    reveal,
                    winner,
bridgeConnected,
bridgeError,
                    onPause = { running = !running },
                    onExit = {
                        running = false
                        page = "home"
                    },
                    onNext = {
                        current = store.random()
                        seconds = duration
                        reveal = false
                        winner = null
                        running = true
                        tone.startTone(ToneGenerator.TONE_PROP_ACK, 250)
                    },
                    onReveal = {
                        reveal = true
                        running = false
                    }
                )

                "admin" -> AdminScreen(
                    onBack = { page = "home" },
                    onBank = { page = "bank" },
                    onAi = { page = "ai" },
                    onSettings = { page = "settings" },
                    onStage = {
                        current = store.random()
                        seconds = duration
                        reveal = false
                        running = true
                        page = "stage"
                    }
                )

                "bank" -> BankScreen(
                    items = questions,
                    onBack = { page = "admin" },
                    onAdd = { category, difficulty, question, answer ->
                        store.add(category, difficulty, question, answer)
                        questions = store.all()
                    },
                    onUpdate = {
                        store.update(it)
                        questions = store.all()
                    },
                    onDeleteMany = {
                        store.deleteMany(it)
                        questions = store.all()
                    },
                    onImport = {
                        picker.launch(
                            arrayOf("text/*", "text/csv", "application/vnd.ms-excel")
                        )
                    }
                )

                "ai" -> AiScreen(
                    info = aiInfo,
                    onBack = { page = "admin" },
                    onInfo = { aiInfo = it }
                )

                "settings" -> SettingsScreen(
                    duration,
                    announcement,
                    onBack = { page = "admin" },
                    onDuration = { duration = it },
                    onAnnouncement = { announcement = it }
                )

                "tiktok" -> TikTokConnectScreen(
                    username = tiktokUsername,
                    connected = bridgeConnected,
                    starting = bridgeStarting,
                    error = bridgeError,
                    message = bridgeMessage,
                    onBack = { page = "home" },
                    onUsername = { value ->
                        tiktokUsername = value
                        preferences.edit().putString("tiktok_username", value).apply()
                    },
                    onStart = {
                        val cleanUsername = tiktokUsername.trim().removePrefix("@")
                            .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
                        if (cleanUsername.isBlank()) {
                            bridgeMessage = "Önce TikTok kullanıcı adını gir."
                        } else {
                            tiktokUsername = cleanUsername
                            preferences.edit().putString("tiktok_username", cleanUsername).apply()
                            bridgeStarting = true
                            bridgeError = null
                            bridgeMessage = "@" + cleanUsername + " için TikTok LIVE bağlantısı başlatılıyor..."
                            bridge.connect(cleanUsername)
                        }
                    },
                    onStop = {
                        bridge.disconnect()
                        bridgeConnected = false
                        bridgeStarting = false
                        bridgeError = null
                        bridgeMessage = "TikTok bağlantısı durduruldu."
                    }
                )

            }
        }
    }
}

@Composable
private fun Brand() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("♫ SongAI", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
        Text("ARENA", color = Gold, fontSize = 29.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
    }
}

@Composable
private fun PanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.fillMaxWidth()
            .background(Panel, RoundedCornerShape(20.dp))
            .border(1.dp, Gold.copy(alpha = .65f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
private fun ArenaButton(
    text: String,
    color: Color = Gold,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = Color(0xFF071329)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        if (icon != null) {
            Icon(icon, null)
            Spacer(Modifier.width(9.dp))
        }
        Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun HomeScreen(
    count: Int,
    onTikTok: () -> Unit,
    onKick: () -> Unit,
    onStart: () -> Unit,
    onAdmin: () -> Unit,
    onBank: () -> Unit,
    onAi: () -> Unit,
    onSettings: () -> Unit
) {
    val landscape = LocalContext.current.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (landscape) 12.dp else 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (landscape) 8.dp else 18.dp)
    ) {
        Spacer(Modifier.height(if (landscape) 2.dp else 24.dp))
        Brand()
        Spacer(Modifier.height(if (landscape) 2.dp else 14.dp))
        PanelCard {
            Text("CANLI YARIŞMA PLATFORMU", color = Cyan, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(if (landscape) 2.dp else 8.dp))
            Text("Sahne hazır. Yarışmayı başlat!", color = Color.White, fontSize = 19.sp)
            Text("Soru bankası: $count soru", color = Gold)
        }
        Spacer(Modifier.height(8.dp))
        ArenaButton("YARIŞMAYI BAŞLAT", Red, onStart, Icons.Default.PlayArrow)
        ArenaButton("TIKTOK BAĞLANTISI", Green, onTikTok, Icons.Default.Link)
        ArenaButton("KICK BAĞLANTISI", Color(0xFF53D337), onKick, Icons.Default.LiveTv)
        ArenaButton("YÖNETİM PANELİ", Gold, onAdmin, Icons.Default.Dashboard)
        ArenaButton("SORU BANKASI", Cyan, onBank, Icons.Default.Storage)
        ArenaButton("YAPAY ZEKÂ SORU MERKEZİ", Purple, onAi, Icons.Default.AutoAwesome)
        ArenaButton("AYARLAR", Color(0xFFB8C5D9), onSettings, Icons.Default.Settings)
        Spacer(Modifier.height(4.dp))
        Text("SONGAI ARENA • CANLI YARIŞMA", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
private fun AdminScreen(
    onBack: () -> Unit,
    onBank: () -> Unit,
    onAi: () -> Unit,
    onSettings: () -> Unit,
    onStage: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, null, tint = Gold)
            }
            Text("YÖNETİM PANELİ", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
        Brand()
        PanelCard {
            Text("Yarışma kontrol merkezi", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Yarışma ekranına geçtiğinde bu panel tamamen gizlenir.", color = Color.LightGray)
        }
        ArenaButton("YARIŞMA EKRANINI AÇ", Red, onStage, Icons.Default.LiveTv)
        ArenaButton("SORU BANKASINI YÖNET", Cyan, onBank, Icons.Default.Storage)
        ArenaButton("YAPAY ZEKÂ SORU MERKEZİ", Purple, onAi, Icons.Default.AutoAwesome)
        ArenaButton("YARIŞMA VE SES AYARLARI", Gold, onSettings, Icons.Default.Tune)
    }
}

@Composable
private fun StageScreen(
    question: QuizQuestion?,
    seconds: Int,
    announcement: String,
    reveal: Boolean,
    winner: String?,
bridgeConnected: Boolean,
bridgeError: String?,
    onPause: () -> Unit,
    onExit: () -> Unit,
    onNext: () -> Unit,
    onReveal: () -> Unit
) {
    val context = LocalContext.current
    val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    val backgroundPlayer = remember { mutableStateOf<MediaPlayer?>(null) }
    val effectPlayer = remember { mutableStateOf<MediaPlayer?>(null) }

    fun playArenaEffect(resourceId: Int) {
        backgroundPlayer.value?.let { player ->
            try {
                if (player.isPlaying) player.pause()
            } catch (_: IllegalStateException) {
            }
        }

        effectPlayer.value?.let { oldPlayer ->
            try {
                oldPlayer.stop()
            } catch (_: IllegalStateException) {
            }
            oldPlayer.release()
        }

        val player = MediaPlayer()
        effectPlayer.value = player

        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        player.setDataSource(
            context,
            Uri.parse("android.resource://${context.packageName}/$resourceId")
        )
        player.setOnPreparedListener {
            if (effectPlayer.value === player) {
                player.start()
            } else {
                player.release()
            }
        }
        player.setOnCompletionListener {
            if (effectPlayer.value === player) {
                effectPlayer.value = null
                player.release()
                backgroundPlayer.value?.let { background ->
                    try {
                        if (!background.isPlaying) background.start()
                    } catch (_: IllegalStateException) {
                    }
                }
            }
        }
        player.setOnErrorListener { _, _, _ ->
            if (effectPlayer.value === player) {
                effectPlayer.value = null
                player.release()
                backgroundPlayer.value?.let { background ->
                    try {
                        if (!background.isPlaying) background.start()
                    } catch (_: IllegalStateException) {
                    }
                }
            }
            true
        }
        player.prepareAsync()
    }

    DisposableEffect(Unit) {
        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setDataSource(
                context,
                Uri.parse("android.resource://${context.packageName}/${R.raw.arena_theme}")
            )
            isLooping = true
            setVolume(0.28f, 0.28f)
            setOnPreparedListener {
                if (effectPlayer.value == null) start()
            }
            prepareAsync()
        }
        backgroundPlayer.value = player

        onDispose {
            effectPlayer.value?.release()
            effectPlayer.value = null
            backgroundPlayer.value?.release()
            backgroundPlayer.value = null
        }
    }

    LaunchedEffect(question?.id) {
        if (question != null) {
            playArenaEffect(R.raw.arena_start)
        }
    }

    LaunchedEffect(reveal) {
        if (reveal) {
            playArenaEffect(R.raw.arena_correct)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.arena_stage),
            contentDescription = "SongAI Arena yarışma sahnesi",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color(0x66030A18)))

        Column(
            Modifier.fillMaxSize().padding(horizontal = if (landscape) 24.dp else 16.dp, vertical = if (landscape) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
    if (bridgeConnected) "● TIKTOK BAĞLI" else "● TIKTOK BEKLENİYOR",
    color = if (bridgeConnected) Green else Red,
    fontWeight = FontWeight.Bold,
    fontSize = 11.sp
)
                Text("SongAI ARENA", color = Gold, fontWeight = FontWeight.ExtraBold, fontSize = if (landscape) 14.sp else 17.sp)
                IconButton(onClick = onExit) {
                    Icon(Icons.Default.Close, null, tint = Color.White)
                }
            }

            Text("GÜNÜN SORUSU", color = Gold, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)

                        Text(
                announcement,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (landscape) 14.sp else 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
                    .background(Color(0xFF651629), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            )
            val questionText = question?.question
                ?: "Yönetim panelinden yarışmayı başlatın"
val questionFontSize = when {
    questionText.length > 150 -> 16.sp
    questionText.length > 110 -> 18.sp
    questionText.length > 75 -> 20.sp
    questionText.length > 45 -> 22.sp
    else -> 26.sp
}

            Box(
                Modifier.fillMaxWidth()
                    .height(if (landscape) 76.dp else 220.dp)
                    .padding(horizontal = if (landscape) 12.dp else 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    questionText,
                    modifier = Modifier.offset(y = if (landscape) 0.dp else (-100).dp),
                    color = Color.White,
                    fontSize = questionFontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 4,
                    softWrap = true,
                    
                    textAlign = TextAlign.Center,
                    lineHeight = questionFontSize * 1.25f
                )
            }
if (reveal) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(Color(0xFF102B25), RoundedCornerShape(14.dp))
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "DOĞRU CEVAP: ${question?.answer ?: "—"}",
            color = Green,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        if (winner != null) {
            Text(
                "🏆 KAZANAN: $winner",
                color = Gold,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center
            )
        }
    }
} else if (!bridgeConnected && bridgeError != null) {
    Text(
        "TikTok bağlantısı: $bridgeError",
        color = Red,
        fontSize = 11.sp,
        textAlign = TextAlign.Center
    )
}
            Box(
                Modifier.size(if (landscape) 104.dp else 154.dp)
                    .background(Color(0xFF030A18), RoundedCornerShape(100.dp))
                    .border(5.dp, if (seconds <= 10) Red else Cyan, RoundedCornerShape(100.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(seconds.toString(), color = Color.White, fontSize = if (landscape) 38.sp else 54.sp, fontWeight = FontWeight.Black)
                    Text("SANİYE", color = Gold, fontWeight = FontWeight.Bold)
                }
            }
            

            Spacer(Modifier.height(if (landscape) 2.dp else 12.dp))


            

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Pause, null)
                    Text("Duraklat")
                }
                Button(
                    onClick = onReveal,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Green)
                ) {
                    Text("Cevabı göster")
                }
                Button(
                    onClick = onNext,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold)
                ) {
                    Text("Sonraki")
                }
            }
        }
    }
}

@Composable
private fun BankScreen(
    items: List<QuizQuestion>,
    onBack: () -> Unit,
    onAdd: (String, String, String, String) -> Unit,
    onUpdate: (QuizQuestion) -> Unit,
    onDeleteMany: (Set<Long>) -> Unit,
    onImport: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var editing by remember { mutableStateOf<QuizQuestion?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    val filtered = items.filter {
        search.isBlank() ||
            it.question.contains(search, true) ||
            it.answer.contains(search, true) ||
            it.category.contains(search, true)
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, null, tint = Gold)
            }
            Column(Modifier.weight(1f)) {
                Text("SORU BANKASI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text("${items.size} kayıt • ${selected.size} seçili", color = Gold, fontSize = 12.sp)
            }
            IconButton(onClick = onImport) {
                Icon(Icons.Default.UploadFile, null, tint = Cyan)
            }
        }

        OutlinedButton(
            onClick = { showAdd = true },
            modifier = Modifier.fillMaxWidth().height(46.dp)
        ) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("YENİ SORU EKLE", fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore, null)
        }

        Spacer(Modifier.height(8.dp))
        Text("SORU LİSTESİ", color = Gold, fontWeight = FontWeight.Bold, fontSize = 17.sp)

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Soru, cevap veya kategori ara...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    selected = if (filtered.isNotEmpty() && filtered.all { it.id in selected }) {
                        selected - filtered.map { it.id }.toSet()
                    } else {
                        selected + filtered.map { it.id }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Tümünü seç")
            }

            Button(
                onClick = { showDelete = true },
                enabled = selected.isNotEmpty(),
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) {
                Icon(Icons.Default.Delete, null)
                Text("Sil (${selected.size})")
            }
        }

        Row(
            Modifier.fillMaxWidth()
                .background(Color(0xFF16294A), RoundedCornerShape(6.dp))
                .padding(8.dp)
        ) {
            Text("Seç", color = Gold, modifier = Modifier.width(42.dp), fontSize = 11.sp)
            Text("Kategori / Soru / Cevap", color = Gold, modifier = Modifier.weight(1f), fontSize = 11.sp)
            Text("İşlem", color = Gold, fontSize = 11.sp)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            items(filtered, key = { it.id }) { item ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(Panel, RoundedCornerShape(8.dp))
                        .border(
                            1.dp,
                            if (item.id in selected) Cyan else Color(0xFF263957),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = item.id in selected,
                        onCheckedChange = { checked ->
                            selected = if (checked) selected + item.id else selected - item.id
                        }
                    )

                    Column(Modifier.weight(1f).padding(5.dp)) {
                        Text("${item.category} • ${item.difficulty}", color = Cyan, fontSize = 11.sp)
                        Text(item.question, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Cevap: ${item.answer}", color = Gold, fontSize = 12.sp)
                    }

                    IconButton(onClick = { editing = item }) {
                        Icon(Icons.Default.Edit, null, tint = Cyan)
                    }
                }
            }
        }
    }

    if (showAdd) {
        var category by remember { mutableStateOf("Genel Kültür") }
        var difficulty by remember { mutableStateOf("Orta") }
        var question by remember { mutableStateOf("") }
        var answer by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Yeni soru ekle") },
            text = {
                Column {
                    Field("Kategori", category) { category = it }
                    Field("Zorluk", difficulty) { difficulty = it }
                    Field("Soru", question) { question = it }
                    Field("Doğru cevap", answer) { answer = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (question.isNotBlank() && answer.isNotBlank()) {
                        onAdd(category, difficulty, question, answer)
                        showAdd = false
                    }
                }) {
                    Text("Kaydet", color = Green)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) {
                    Text("İptal")
                }
            }
        )
    }

    editing?.let { item ->
        var category by remember(item.id) { mutableStateOf(item.category) }
        var difficulty by remember(item.id) { mutableStateOf(item.difficulty) }
        var question by remember(item.id) { mutableStateOf(item.question) }
        var answer by remember(item.id) { mutableStateOf(item.answer) }

        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Soruyu düzenle") },
            text = {
                Column {
                    Field("Kategori", category) { category = it }
                    Field("Zorluk", difficulty) { difficulty = it }
                    Field("Soru", question) { question = it }
                    Field("Doğru cevap", answer) { answer = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (question.isNotBlank() && answer.isNotBlank()) {
                        onUpdate(
                            item.copy(
                                category = category,
                                difficulty = difficulty,
                                question = question,
                                answer = answer
                            )
                        )
                        editing = null
                    }
                }) {
                    Text("Kaydet", color = Green)
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) {
                    Text("İptal")
                }
            }
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Soruları sil?") },
            text = { Text("${selected.size} soru kalıcı olarak silinecek. Bu işlem geri alınamaz.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMany(selected)
                    selected = emptySet()
                    showDelete = false
                }) {
                    Text("Evet, sil", color = Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text("Vazgeç")
                }
            }
        )
    }
}

@Composable
private fun Field(label: String, value: String, onValue: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, color = Color.LightGray, fontSize = 12.sp)
        BasicTextField(
            value,
            onValue,
            Modifier.fillMaxWidth()
                .background(Color(0xFF061024), RoundedCornerShape(9.dp))
                .padding(12.dp),
            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp),
            decorationBox = { inner ->
                if (value.isEmpty()) Text(label, color = Color.Gray)
                inner()
            }
        )
    }
}

@Composable
private fun AiScreen(info: String, onBack: () -> Unit, onInfo: (String) -> Unit) {
    var category by remember { mutableStateOf("Genel Kültür") }
    var difficulty by remember { mutableStateOf("Orta") }
    var amount by remember { mutableStateOf("20") }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, null, tint = Gold)
            }
            Text("YAPAY ZEKÂ SORU MERKEZİ", color = Color.White, fontWeight = FontWeight.Bold)
        }

        PanelCard {
            Text("AI ile soru üretimi", color = Purple, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "Kategori, zorluk ve soru sayısını seç. Üretilen sorular onayından sonra bankaya kaydedilecek.",
                color = Color.LightGray
            )
            Field("Kategori", category) { category = it }
            Field("Zorluk (Kolay / Orta / Zor)", difficulty) { difficulty = it }
            Field("Soru adedi", amount) { amount = it }
            ArenaButton(
                "SORU ÜRETİMİ İÇİN SUNUCUYU HAZIRLA",
                Purple,
                {
                    onInfo(
                        "AI arayüzü hazır. Gerçek üretim için güvenli bir backend ve sunucu adresi/API yapılandırması gerekiyor. API anahtarı APK içine konulmayacak. Henüz dış API çağrısı yapılmıyor."
                    )
                },
                Icons.Default.AutoAwesome
            )
        }

        Text(info, color = Gold, fontSize = 13.sp)
        Text(
            "Güvenlik: API anahtarı uygulamaya gömülmez. Sunucu tarafında saklanır.",
            color = Color.Gray,
            fontSize = 12.sp
        )
    }
}



@Composable
private fun KickConnectScreen(
    connected: Boolean,
    starting: Boolean,
    error: String?,
    message: String,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPublish: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Gold) }
            Text("KICK BAĞLANTISI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        PanelCard {
            Text("Kick LIVE hesabın", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Kick hesabını güvenli Kick giriş ekranından bağla. Şifren SongAİ Arena'ya kaydedilmez.", color = Color.LightGray)
            Text(
                if (connected) "● KICK LIVE BAĞLI" else if (starting) "● YETKİLENDİRME BEKLENİYOR" else "● KICK LIVE BAĞLI DEĞİL",
                color = if (connected) Green else if (starting) Gold else Red,
                fontWeight = FontWeight.Bold
            )
            if (!error.isNullOrBlank()) Text("Durum: $error", color = Color.LightGray, fontSize = 12.sp)
            Text(message, color = Cyan, fontSize = 12.sp)
        }
        PanelCard {
            Text("Nasıl çalışır?", color = Gold, fontWeight = FontWeight.Bold)
            Text("Bağlan düğmesine bastığında Kick giriş sayfası açılır. İzin verdikten sonra Render sunucusu Kick sohbet yorumlarını alır ve doğru cevabı veren ilk kişiyi yarışma ekranına aktarır.", color = Color.LightGray)
        }
        ArenaButton(if (starting) "KICK YETKİLENDİRMESİ AÇILIYOR..." else "KICK HESABINI BAĞLA", Green, onStart, Icons.Default.Link)
        ArenaButton("KICK’TE YAYINI BAŞLAT", Purple, onPublish, Icons.Default.LiveTv)
        ArenaButton("KICK YAYININI DURDUR / BAĞLANTIYI KES", Red, onStop, Icons.Default.Stop)
        Text("Not: Kick Developer uygulaması ve sunucu Client ID/Secret yapılandırması tamamlanmış olmalıdır. Bu bağlantı Kick'in resmî OAuth ve webhook API'sini kullanır.", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
private fun TikTokConnectScreen(
    username: String,
    connected: Boolean,
    starting: Boolean,
    error: String?,
    message: String,
    onBack: () -> Unit,
    onUsername: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, null, tint = Gold)
            }
            Text("TIKTOK BAĞLANTISI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        PanelCard {
            Text("TikTok LIVE hesabın", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Canlı yayın açtığın TikTok hesabının kullanıcı adını yaz. Şifre veya oturum bilgisi istenmez.", color = Color.LightGray)
            Field("TikTok kullanıcı adı (@ olmadan da yazabilirsin)", username, onUsername)
            Text(
                if (connected) "● TIKTOK LIVE BAĞLI" else if (starting) "● BAĞLANTI BAŞLATILIYOR" else "● TIKTOK LIVE BAĞLI DEĞİL",
                color = if (connected) Green else if (starting) Gold else Red,
                fontWeight = FontWeight.Bold
            )
            if (!error.isNullOrBlank()) Text("Durum: " + error, color = Color.LightGray, fontSize = 12.sp)
            Text(message, color = Cyan, fontSize = 12.sp)
        }
        PanelCard {
            Text("Uygulama içi bağlantı", color = Gold, fontWeight = FontWeight.Bold)
            Text("TikTok LIVE yorum bağlantısı doğrudan SongAI Arena tarafından kurulur. Harici uygulama, Termux kurulumu veya komut izni gerekmez.", color = Color.LightGray)
        }
        ArenaButton(if (starting) "BAĞLANTI BAŞLATILIYOR..." else "TIKTOK BAĞLANTISINI BAŞLAT", Green, onStart, Icons.Default.PlayArrow)
        ArenaButton("TIKTOK BAĞLANTISINI DURDUR", Red, onStop, Icons.Default.Stop)
        Text(
            "Not: İnternet bağlantısı açık olmalı ve kullanıcı adı herkese açık bir TikTok LIVE yayınına ait olmalı. Bu entegrasyon resmi TikTok API'si değildir; açık LIVE yorum akışını kullanır.",
            color = Color.Gray,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SettingsScreen(
    duration: Int,
    announcement: String,
    onBack: () -> Unit,
    onDuration: (Int) -> Unit,
    onAnnouncement: (String) -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, null, tint = Gold)
            }
            Text("YARIŞMA AYARLARI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }

        PanelCard {
            Text("Soru süresi", color = Gold, fontWeight = FontWeight.Bold)
            Text("$duration saniye", color = Color.White, fontSize = 23.sp)
            Slider(
                value = duration.toFloat(),
                onValueChange = { onDuration(it.toInt()) },
                valueRange = 10f..90f,
                steps = 15
            )
            Text("Yorum duyurusu", color = Gold, fontWeight = FontWeight.Bold)
            Field("Ekranda gösterilecek metin", announcement, onAnnouncement)
        }

        PanelCard {
            Text("Ses sistemi", color = Gold, fontWeight = FontWeight.Bold)
            Text(
                "Yarışma sahnesinde özgün atmosfer müziği döngüde çalar. Geri sayım uyarıları ayrıca verilir. Doğru cevapta kısa kutlama tonu çalar.",
                color = Color.LightGray
            )
        }
    }
}
