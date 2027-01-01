package com.nemotron.assistant

import android.Manifest
import android.app.PictureInPictureParams
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private val BG_TOP = Color(0xFF1B2A47)
private val BG_MID = Color(0xFF0E121A)
private val BG_BOTTOM = Color(0xFF0A0D13)
private val SURFACE = Color(0xFF151C28)
private val BORDER = Color(0xFF2B364A)
private val ACCENT = Color(0xFF93C5FD)
private val MUTED = Color(0xFF94A3B8)
private val GREEN = Color(0xFF34D399)
private val AMBER = Color(0xFFFBBF24)
private val RED = Color(0xFFF87171)
private val BLUE_GRADIENT = Brush.horizontalGradient(listOf(Color(0xFF2563EB), Color(0xFF4F46E5)))
private val LOGO_GRADIENT = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF6366F1)))

enum class ChatKind { USER, AI, INFO }
data class ChatItem(val kind: ChatKind, val text: String)
data class TaskLine(val id: String, val done: Boolean, val failed: Boolean, val label: String)

class AssistantState {
    var serverUrl by mutableStateOf("http://127.0.0.1:4096")
    var token by mutableStateOf("")
    var sessionId by mutableStateOf("")
    var connected by mutableStateOf(false)
    var statusText by mutableStateOf("Setup")
    var listening by mutableStateOf(false)
    var showAdvanced by mutableStateOf(false)
    var draft by mutableStateOf("")
    var answer by mutableStateOf("")
    var speakingEnabled by mutableStateOf(true)
    var pendingPermission by mutableStateOf<Pair<String, String>?>(null)
    var chat by mutableStateOf(listOf<ChatItem>())
    var tasks by mutableStateOf(listOf<TaskLine>())
    var pairLink by mutableStateOf("")
    var modelLabel by mutableStateOf("Nemotron Assistant")
    var showSettings by mutableStateOf(false)
    var inPip by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {

    private val state = AssistantState()
    private val prefs by lazy { getSharedPreferences("opencode_assistant", Context.MODE_PRIVATE) }
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var streamJob: Job? = null
    private var apiJob: Job? = null
    private var autoListen = false
    private var activeClient: OpenCodeClient? = null
    private var activeClientKey = ""
    private var pendingPip = false
    private var activityResumed = false
    private val pairHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (autoListen && grants[Manifest.permission.RECORD_AUDIO] == true) {
            autoListen = false
            startListening()
        }
    }

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state.serverUrl = prefs.getString("serverUrl", "") ?: ""
        state.token = prefs.getString("token", "") ?: ""
        state.sessionId = prefs.getString("sessionId", "") ?: ""
        state.speakingEnabled = prefs.getBoolean("tts", true)
        tts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) state.speakingEnabled = false
        }
        setContent {
            val colors = darkColorScheme(
                primary = Color(0xFF3B82F6),
                onPrimary = Color.White,
                secondary = ACCENT,
                background = BG_BOTTOM,
                surface = SURFACE,
                onBackground = Color(0xFFF8FAFC),
                onSurface = Color(0xFFF8FAFC)
            )
            MaterialTheme(colorScheme = colors) {
                AssistantApp(
                    state = state,
                    onSend = { sendText(it) },
                    onMic = { startListening() },
                    onStop = { interrupt() },
                    onNewSession = { newSession() },
                    onRole = { requestAssistantRole() },
                    onTest = { reconnect() },
                    onPair = { connectWithPairLink(it) },
                    onSave = { url, tok, speak -> saveSettings(url, tok, speak) },
                    onPermission = { id, decision -> answerPermission(id, decision) },
                    onFloat = { requestPip() },
                    onExpand = { exitPip() }
                )
            }
        }
        if (state.token.isNotBlank()) reconnect()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        maybeEnterPip()
    }

    override fun onPause() {
        activityResumed = false
        super.onPause()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        state.inPip = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        streamJob?.cancel()
        apiJob?.cancel()
        activeClient?.close()
        activeClient = null
        pairHttp.dispatcher.executorService.shutdown()
        speech?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_ASSIST || action == "android.intent.action.VOICE_ASSIST") {
            if (state.token.isNotBlank()) {
                requestPip()
                startListening()
            }
        }
    }

    private fun requestPip() {
        if (isInPictureInPictureMode) return
        pendingPip = true
        window?.decorView?.post { maybeEnterPip() }
    }

    private fun maybeEnterPip() {
        if (!pendingPip || !activityResumed || isInPictureInPictureMode) return
        pendingPip = false
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(4, 3))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(true) }
            .build()
        try {
            enterPictureInPictureMode(params)
        } catch (e: Exception) {
            addInfo("Floating window unavailable: ${e.message?.take(100)}")
        }
    }

    private fun exitPip() {
        pendingPip = false
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun client(): OpenCodeClient {
        val url = state.serverUrl.trim()
        val key = url + "\n" + state.token.trim()
        if (activeClient == null || activeClientKey != key) {
            activeClient?.close()
            activeClient = OpenCodeClient(url, state.token.trim())
            activeClientKey = key
        }
        return activeClient!!
    }

    private fun normalizeUrl(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) {
            u = "http://$u"
        }
        return u
    }

    private fun addInfo(text: String) {
        state.chat = (state.chat + ChatItem(ChatKind.INFO, text)).takeLast(80)
    }

    private fun parsePairLink(raw: String): Pair<String, String> {
        val uri = Uri.parse(raw)
        val scheme = uri.scheme
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("Link must start with http:// or https://")
        }
        val host = uri.host ?: throw IllegalArgumentException("No host found in link")
        val port = uri.port
        val base = "$scheme://$host" + (if (port > 0) ":$port" else "")
        val segs = uri.pathSegments
        if (segs.size < 3 || segs[0] != "auth" || segs[1] != "connect") {
            throw IllegalArgumentException("Expected an /auth/connect/CODE link from 'opencode pair'")
        }
        return base to segs[2]
    }

    private suspend fun exchangePairCode(baseUrl: String, code: String): String = withContext(Dispatchers.IO) {
        val url = (baseUrl.trimEnd('/') + "/auth/connect/" + Uri.encode(code)).toHttpUrl()
        val req = Request.Builder().url(url).header("Accept", "application/json").get().build()
        pairHttp.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Pairing rejected (HTTP ${resp.code}): ${body.take(160)}")
            }
            val tok = JSONObject(body).optString("token")
            if (tok.isBlank()) throw IOException("Pairing response contained no token")
            tok
        }
    }

    private fun connectWithPairLink(input: String) {
        val link = input.trim()
        if (link.isEmpty()) {
            addInfo("Paste the link printed by 'opencode pair' first.")
            return
        }
        lifecycleScope.launch {
            try {
                val (base, code) = parsePairLink(link)
                val tok = exchangePairCode(base, code)
                state.serverUrl = base
                state.token = tok
                state.sessionId = ""
                state.pairLink = ""
                prefs.edit()
                    .putString("serverUrl", base)
                    .putString("token", tok)
                    .putString("sessionId", "")
                    .apply()
                addInfo("Connected to $base")
                reconnect()
            } catch (e: Exception) {
                addInfo("Pair failed: ${e.message?.take(180) ?: "invalid link"}")
            }
        }
    }

    private fun saveSettings(url: String, tok: String, speak: Boolean) {
        state.serverUrl = normalizeUrl(url)
        state.token = tok.trim()
        state.speakingEnabled = speak
        state.sessionId = ""
        prefs.edit()
            .putString("serverUrl", state.serverUrl)
            .putString("token", state.token)
            .putString("sessionId", "")
            .putBoolean("tts", speak)
            .apply()
        addInfo("Saved connection settings.")
        reconnect()
    }

    private fun reconnect() {
        streamJob?.cancel()
        apiJob?.cancel()
        state.connected = false
        state.statusText = if (state.token.isBlank()) "Setup" else "Connecting"
        if (state.serverUrl.isBlank() || state.token.isBlank()) return
        val c = try {
            client()
        } catch (e: Exception) {
            state.statusText = "Setup"
            return
        }
        streamJob = lifecycleScope.launch {
            while (isActive) {
                try {
                    c.subscribe { ev -> handleEvent(ev) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    state.connected = false
                    state.statusText = "Reconnecting"
                    delay(1500)
                    continue
                }
                state.connected = false
                state.statusText = "Reconnecting"
                delay(1500)
            }
        }
        apiJob = lifecycleScope.launch {
            try {
                c.info()
                state.connected = true
                state.statusText = "Ready"
                ensureSession(c)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.connected = false
                state.statusText = "Offline"
                addInfo("Connection failed: ${e.message?.take(140)}")
                if (e.message.orEmpty().contains("401")) {
                    addInfo("Token rejected. Run 'opencode pair' in Termux and paste the fresh link.")
                }
            }
        }
    }

    private suspend fun ensureSession(c: OpenCodeClient): String {
        if (state.sessionId.isNotBlank()) return state.sessionId
        val s = c.createSession("Voice Assistant")
        // OpenCode V2 wraps HTTP responses as {"data": ...}.
        val payload = s.optJSONObject("data") ?: s
        val id = payload.optString("id").ifBlank { s.optString("id") }
        if (id.isNotBlank()) {
            state.sessionId = id
            prefs.edit().putString("sessionId", id).apply()
        } else {
            addInfo("Could not create session: ${s.toString().take(160)}")
        }
        return state.sessionId
    }

    private fun upsertTask(id: String, done: Boolean, failed: Boolean, label: String? = null) {
        if (id.isBlank()) return
        val idx = state.tasks.indexOfFirst { it.id == id }
        state.tasks = if (idx >= 0) {
            state.tasks.mapIndexed { i, t ->
                if (i == idx) t.copy(
                    done = done || t.done,
                    failed = failed || t.failed,
                    label = if (label.isNullOrBlank()) t.label else label
                ) else t
            }
        } else {
            (state.tasks + TaskLine(id, done, failed, label ?: "working")).takeLast(8)
        }
    }

    private fun handleEvent(ev: JSONObject) {
        val type = ev.optString("type")
        if (type == "server.connected" || type == "config.updated") {
            state.connected = true
            state.statusText = "Ready"
            return
        }
        val data = ev.optJSONObject("data") ?: return
        val sid = data.optString("sessionID")
        if (sid.isNotEmpty() && state.sessionId.isNotEmpty() && sid != state.sessionId) return
        when (type) {
            "session.step.started" -> {
                val model = data.optString("model")
                if (model.isNotBlank()) state.modelLabel = model
            }
            "session.tool.called" -> {
                val input = data.optJSONObject("input")
                val candidates = listOf(
                    data.optString("tool"),
                    input?.optString("tool").orEmpty(),
                    data.optString("name"),
                    input?.optString("name").orEmpty(),
                    data.optString("id")
                )
                val toolName = candidates.firstOrNull { it.isNotBlank() } ?: "tool"
                val args = input?.toString()?.take(90).orEmpty()
                val id = data.optString("id")
                upsertTask(id, false, false, (toolName + " " + args).trim())
            }
            "session.tool.progress" -> {
                upsertTask(data.optString("id"), false, false)
            }
            "session.tool.success" -> upsertTask(data.optString("id"), true, false)
            "session.tool.failed" -> {
                upsertTask(data.optString("id"), true, true)
                addInfo("Tool failed: ${data.optJSONObject("error")?.toString()?.take(140) ?: "unknown error"}")
            }
            "session.text.delta" -> {
                val delta = data.optString("delta")
                if (delta.isNotEmpty()) state.answer += delta
            }
            "permission.asked" -> {
                val id = ev.optString("id").ifBlank { data.optString("id") }
                val action = data.optString("action")
                val resources = data.optJSONArray("resources")
                val resText = (0 until (resources?.length() ?: 0)).joinToString(", ") { resources!!.optString(it) }
                state.pendingPermission = id to ("$action on ${resText.take(140)}")
            }
            "session.status" -> {
                val st = data.optJSONObject("status")?.optString("type") ?: ""
                if (st == "busy") state.statusText = "Working"
                if (st == "idle") finishAnswer()
            }
            "session.idle" -> finishAnswer()
            "session.execution.failed" -> {
                state.statusText = "Error"
                addInfo("Execution failed: ${data.toString().take(160)}")
            }
        }
    }

    private fun finishAnswer() {
        state.statusText = "Ready"
        state.pendingPermission = null
        val reply = state.answer.trim()
        if (reply.isNotEmpty()) {
            state.chat = (state.chat + ChatItem(ChatKind.AI, reply)).takeLast(80)
            speak(reply)
            state.answer = ""
        }
    }

    private fun speak(text: String) {
        if (state.speakingEnabled && tts != null) {
            try {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "assistant")
            } catch (e: Exception) {
                addInfo("Speech playback failed: ${e.message?.take(120) ?: "unknown error"}")
            }
        }
    }

    private fun sendText(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        if (state.serverUrl.isBlank() || state.token.isBlank()) {
            addInfo("Connect with your pair link first.")
            return
        }
        state.draft = ""
        state.answer = ""
        state.tasks = emptyList()
        state.statusText = "Working"
        state.chat = (state.chat + ChatItem(ChatKind.USER, text)).takeLast(80)
        lifecycleScope.launch {
            try {
                val c = client()
                val sid = ensureSession(c)
                if (sid.isBlank()) {
                    state.statusText = "Error"
                    return@launch
                }
                try {
                    c.sendPrompt(sid, text)
                } catch (e: IOException) {
                    if (!e.message.orEmpty().contains("404")) throw e
                    state.sessionId = ""
                    val fresh = ensureSession(c)
                    if (fresh.isBlank()) throw e
                    c.sendPrompt(fresh, text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.statusText = "Error"
                addInfo("Send failed: ${e.message?.take(160)}")
            }
        }
    }

    private fun interrupt() {
        if (state.sessionId.isBlank()) return
        lifecycleScope.launch {
            try {
                client().interrupt(state.sessionId)
                state.statusText = "Ready"
                addInfo("Stopped current run.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addInfo("Stop failed: ${e.message?.take(160)}")
            }
        }
    }

    private fun newSession() {
        state.sessionId = ""
        state.answer = ""
        state.tasks = emptyList()
        state.chat = emptyList()
        state.pendingPermission = null
        prefs.edit().putString("sessionId", "").apply()
        reconnect()
    }

    private fun answerPermission(requestId: String, decision: String) {
        state.pendingPermission = null
        if (state.sessionId.isBlank()) return
        lifecycleScope.launch {
            try {
                client().replyPermission(state.sessionId, requestId, decision)
                addInfo("Permission: $decision")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addInfo("Permission reply failed: ${e.message?.take(160)}")
            }
        }
    }

    private fun requestAssistantRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                addInfo("Already the default assistant.")
            } else if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
            } else {
                addInfo("Assistant role unavailable on this device.")
            }
        } else {
            addInfo("Requires Android 10 or newer.")
        }
    }

    private fun startListening() {
        if (state.token.isBlank()) {
            addInfo("Connect with your pair link first.")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            autoListen = true
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        if (state.listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            addInfo("Speech recognition is not available on this device.")
            return
        }
        if (speech == null) {
            speech = SpeechRecognizer.createSpeechRecognizer(this)
            speech?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { state.listening = true }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    state.listening = false
                    addInfo("Voice error $error")
                }
                override fun onResults(results: Bundle?) {
                    state.listening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull().orEmpty()
                    if (text.isNotEmpty()) sendText(text)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    matches?.firstOrNull()?.let { state.draft = it }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        state.listening = true
        speech?.startListening(intent)
    }

}

@Composable
private fun AssistantApp(
    state: AssistantState,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit,
    onRole: () -> Unit,
    onTest: () -> Unit,
    onPair: (String) -> Unit,
    onSave: (String, String, Boolean) -> Unit,
    onPermission: (String, String) -> Unit,
    onFloat: () -> Unit,
    onExpand: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = BG_BOTTOM) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(BG_TOP, BG_MID, BG_BOTTOM))
                )
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AppHeader(state, onRole, onNewSession, onTest, onFloat) { state.showSettings = !state.showSettings }
                if (state.inPip) {
                    PipScreen(state, onMic, onStop, onExpand)
                } else if (!state.connected && state.token.isBlank()) {
                    PairLoginScreen(state, onPair, onSave)
                } else {
                    ChatScreen(state, onSend, onMic, onStop, onPermission, onSave)
                }
            }
        }
    }
}

@Composable
private fun AppHeader(
    state: AssistantState,
    onRole: () -> Unit,
    onNewSession: () -> Unit,
    onTest: () -> Unit,
    onFloat: () -> Unit,
    onSettings: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LOGO_GRADIENT),
                contentAlignment = Alignment.Center
            ) {
                Text("N", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            }
            Spacer(Modifier.size(9.dp))
            Text(
                text = state.modelLabel,
                color = Color(0xFFF8FAFC),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
            val pillColor = when (state.statusText) {
                "Ready" -> Color(0xFF10B981)
                "Working" -> AMBER
                "Error" -> RED
                else -> Color(0xFFF59E0B)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(pillColor.copy(alpha = 0.16f))
                    .border(1.dp, pillColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(state.statusText, color = pillColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onRole) { Text("ASSISTANT", color = ACCENT, fontSize = 10.sp) }
            TextButton(onClick = onNewSession) { Text("NEW", color = ACCENT, fontSize = 10.sp) }
            TextButton(onClick = onTest) { Text("TEST", color = ACCENT, fontSize = 10.sp) }
            TextButton(onClick = onFloat) { Text("FLOAT", color = ACCENT, fontSize = 10.sp) }
            TextButton(onClick = onSettings) { Text("SETTINGS", color = ACCENT, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun PipScreen(
    state: AssistantState,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BG_TOP, BG_BOTTOM)))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when (state.statusText) {
                            "Ready" -> GREEN
                            "Error" -> RED
                            else -> AMBER
                        }
                    )
            )
            Spacer(Modifier.size(6.dp))
            Text(
                state.statusText,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onExpand) { Text("OPEN", color = ACCENT, fontSize = 9.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable { onExpand() }
        ) {
            val line = when {
                state.listening -> "Listening…"
                state.answer.isNotBlank() -> state.answer
                state.pendingPermission != null -> "Permission needed — tap OPEN"
                state.statusText == "Working" -> "Working on it…"
                state.chat.isNotEmpty() -> state.chat.last().text
                else -> "Tap MIC to talk"
            }
            Text(line, color = Color(0xFFF8FAFC), fontSize = 11.sp, lineHeight = 15.sp, maxLines = 4)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .then(if (state.listening) Modifier.background(RED) else Modifier.background(BLUE_GRADIENT))
                    .clickable { onMic() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (state.listening) "…" else "MIC",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (state.statusText == "Working") {
                TextButton(onClick = onStop) { Text("STOP", color = RED, fontSize = 9.sp) }
            }
        }
    }
}

@Composable
private fun PairLoginScreen(state: AssistantState, onPair: (String) -> Unit, onSave: (String, String, Boolean) -> Unit) {
    var pair by remember { mutableStateOf(state.pairLink) }
    var url by remember { mutableStateOf(state.serverUrl.ifBlank { "http://127.0.0.1:4096" }) }
    var tok by remember { mutableStateOf(state.token) }
    var speak by remember { mutableStateOf(state.speakingEnabled) }
    var advanced by remember { mutableStateOf(state.showAdvanced) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(LOGO_GRADIENT),
            contentAlignment = Alignment.Center
        ) {
            Text("N", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text("Connect with one link", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "No server URL or token to type. Run opencode pair in Termux, then paste the link it prints.",
            color = MUTED, fontSize = 12.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(16.dp))
        StepLine("1", "Open Termux and run opencode pair")
        Spacer(Modifier.height(7.dp))
        StepLine("2", "Copy the printed link or scan its QR")
        Spacer(Modifier.height(7.dp))
        StepLine("3", "Paste below and tap Connect")
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = pair,
            onValueChange = { pair = it },
            label = { Text("Paste the opencode pair link", fontSize = 11.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BLUE_GRADIENT)
                .clickable { onPair(pair) }
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Connect", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { advanced = !advanced }) {
            Text(
                if (advanced) "Hide manual setup" else "Advanced: manual URL + token",
                color = MUTED, fontSize = 11.sp
            )
        }
        if (advanced) {
            OutlinedTextField(
                value = url, onValueChange = { url = it },
                label = { Text("Server URL") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = tok, onValueChange = { tok = it },
                label = { Text("Token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speak replies aloud", color = Color(0xFFCBD5E1), modifier = Modifier.weight(1f), fontSize = 12.sp)
                Switch(checked = speak, onCheckedChange = { speak = it })
            }
            Button(onClick = { onSave(url, tok, speak) }) { Text("Save & connect") }
        }
        if (state.chat.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(state.chat.last().text, color = if (state.chat.last().text.startsWith("Pair failed")) RED else MUTED, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StepLine(num: String, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(
            modifier = Modifier
                .size(19.dp)
                .clip(CircleShape)
                .background(Color(0xFF1E3A8A)),
            contentAlignment = Alignment.Center
        ) {
            Text(num, color = Color(0xFFBFDBFE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = Color(0xFFCBD5E1), fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ChatScreen(
    state: AssistantState,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onPermission: (String, String) -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    val listState = rememberLazyListState()
    val submit: () -> Unit = {
        val msg = state.draft.trim()
        if (msg.isNotEmpty()) onSend(msg)
    }
    LaunchedEffect(
        state.chat.size, state.tasks.size, state.answer.length,
        state.pendingPermission, state.listening, state.statusText, state.showSettings
    ) {
        val count = state.chat.size +
            (if (state.listening) 1 else 0) +
            (if (state.tasks.isNotEmpty() || state.statusText == "Working") 1 else 0) +
            (if (state.answer.isNotBlank()) 1 else 0) +
            (if (state.pendingPermission != null) 1 else 0) +
            (if (state.showSettings) 1 else 0)
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.chat) { item ->
                when (item.kind) {
                    ChatKind.USER -> Bubble(item.text, user = true)
                    ChatKind.AI -> Bubble(item.text, user = false)
                    ChatKind.INFO -> Text(
                        item.text, color = MUTED, fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
            if (state.listening) {
                item { ListeningOrb() }
            }
            if (state.tasks.isNotEmpty() || state.statusText == "Working") {
                item { TasksCard(state.tasks) }
            }
            if (state.answer.isNotBlank()) {
                item { Bubble(state.answer, user = false) }
            }
            val pending = state.pendingPermission
            if (pending != null) {
                item { PermissionCard(pending.second, onPermission, pending.first) }
            }
            if (state.showSettings) {
                item {
                    SettingsCard(state, onSave) { state.showSettings = false }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = { state.draft = it },
                label = { Text("Ask Nemotron…", fontSize = 11.sp) },
                singleLine = true,
                shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(BLUE_GRADIENT)
                    .clickable { onMic() },
                contentAlignment = Alignment.Center
            ) {
                Text(if (state.listening) "…" else "MIC", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = submit) { Text("SEND", color = ACCENT, fontSize = 10.sp) }
            if (state.statusText == "Working") {
                TextButton(onClick = onStop) { Text("STOP", color = RED, fontSize = 10.sp) }
            }
        }
        Text(
            "Messages go to your Termux OpenCode server and then to NVIDIA NIM.",
            color = Color(0xFF6B7280), fontSize = 10.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
        )
    }
}

@Composable
private fun Bubble(text: String, user: Boolean) {
    val shape = if (user) RoundedCornerShape(16.dp, 16.dp, 5.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .clip(shape)
                .then(
                    if (user) Modifier.background(BLUE_GRADIENT)
                    else Modifier.background(SURFACE).border(1.dp, BORDER, shape)
                )
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Text(text, color = Color(0xFFF8FAFC), fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun ListeningOrb() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF3B82F6).copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.size(42.dp).clip(CircleShape).background(LOGO_GRADIENT),
                contentAlignment = Alignment.Center
            ) {
                Text("MIC", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column {
            Text("Listening…", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("Say your command", color = ACCENT, fontSize = 11.sp)
        }
    }
}

@Composable
private fun TasksCard(tasks: List<TaskLine>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF131C2B))
            .border(1.dp, Color(0xFF263854), RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (tasks.any { !it.done }) AMBER else GREEN)
            )
            Text("Agent tasks · live", color = ACCENT, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(5.dp))
        for (t in tasks) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (t.failed) RED else if (t.done) GREEN else AMBER)
                )
                Text(t.label, color = Color(0xFFCBD5E1), fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PermissionCard(text: String, onPermission: (String, String) -> Unit, requestId: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF221C14))
            .border(1.dp, Color(0xFF6B4E1F), RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Text("Permission needed", color = AMBER, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(text, color = Color(0xFFE5E7EB), fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Allow once", primary = true) { onPermission(requestId, "once") }
            Chip("Always", primary = false) { onPermission(requestId, "always") }
            Chip("Reject", primary = false) { onPermission(requestId, "reject") }
        }
    }
}

@Composable
private fun Chip(label: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .then(if (primary) Modifier.background(BLUE_GRADIENT) else Modifier.background(Color(0xFFFFFFFF).copy(alpha = 0.08f)))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(label, color = if (primary) Color.White else Color(0xFFE5E7EB), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingsCard(state: AssistantState, onSave: (String, String, Boolean) -> Unit, onClose: () -> Unit) {
    var url by remember { mutableStateOf(state.serverUrl) }
    var tok by remember { mutableStateOf(state.token) }
    var speak by remember { mutableStateOf(state.speakingEnabled) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SURFACE)
            .border(1.dp, BORDER, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text("Manual connection", color = ACCENT, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Server URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = tok, onValueChange = { tok = it },
            label = { Text("Token") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Speak replies aloud", color = Color(0xFFCBD5E1), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Switch(checked = speak, onCheckedChange = { speak = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(url, tok, speak); onClose() }) { Text("Save & connect") }
            TextButton(onClick = onClose) { Text("Close", color = MUTED) }
        }
    }
}
