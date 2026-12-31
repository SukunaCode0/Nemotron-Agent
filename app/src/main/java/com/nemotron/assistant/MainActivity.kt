package com.nemotron.assistant

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TimelineItem(val time: String, val label: String, val detail: String, val kind: Kind) {
    enum class Kind { INFO, TOOL, TEXT, ERROR }
}

class AssistantState {
    var serverUrl by mutableStateOf("http://127.0.0.1:4096")
    var token by mutableStateOf("")
    var sessionId by mutableStateOf("")
    var connected by mutableStateOf(false)
    var statusText by mutableStateOf("Not connected")
    var listening by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var draft by mutableStateOf("")
    var answer by mutableStateOf("")
    var speakingEnabled by mutableStateOf(true)
    var pendingPermission by mutableStateOf<Pair<String, String>?>(null)
    var timeline by mutableStateOf(listOf<TimelineItem>())
}

class MainActivity : ComponentActivity() {

    private val state = AssistantState()
    private val prefs by lazy { getSharedPreferences("opencode_assistant", Context.MODE_PRIVATE) }
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var streamJob: Job? = null
    private var apiJob: Job? = null
    private var autoListen = false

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
        state.serverUrl = prefs.getString("serverUrl", "http://127.0.0.1:4096") ?: "http://127.0.0.1:4096"
        state.token = prefs.getString("token", "") ?: ""
        state.sessionId = prefs.getString("sessionId", "") ?: ""
        state.speakingEnabled = prefs.getBoolean("tts", true)
        tts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) state.speakingEnabled = false
        }
        setContent {
            AssistantScreen(
                state = state,
                onSend = { sendText(it) },
                onMic = { startListening() },
                onStop = { interrupt() },
                onNewSession = { newSession() },
                onRole = { requestAssistantRole() },
                onTest = { reconnect() },
                onSave = { url, tok, speak -> saveSettings(url, tok, speak) },
                onPermission = { id, decision -> answerPermission(id, decision) }
            )
        }
        reconnect()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        streamJob?.cancel()
        apiJob?.cancel()
        speech?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_ASSIST || action == "android.intent.action.VOICE_ASSIST") {
            startListening()
        }
    }

    private fun client(): OpenCodeClient = OpenCodeClient(state.serverUrl, state.token)

    private fun addEvent(label: String, detail: String, kind: TimelineItem.Kind) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        state.timeline = (state.timeline + TimelineItem(time, label, detail, kind)).takeLast(100)
    }

    private fun saveSettings(url: String, tok: String, speak: Boolean) {
        state.serverUrl = url.trim()
        state.token = tok.trim()
        state.speakingEnabled = speak
        state.sessionId = ""
        prefs.edit()
            .putString("serverUrl", state.serverUrl)
            .putString("token", state.token)
            .putString("sessionId", "")
            .putBoolean("tts", speak)
            .apply()
        addEvent("Settings", "Saved server URL and token", TimelineItem.Kind.INFO)
        reconnect()
    }

    private fun reconnect() {
        streamJob?.cancel()
        apiJob?.cancel()
        state.connected = false
        state.statusText = "Connecting..."
        if (state.serverUrl.isBlank() || state.token.isBlank()) {
            state.statusText = "Enter server URL and token in Settings"
            return
        }
        val c = try {
            client()
        } catch (e: Exception) {
            state.statusText = "Invalid server URL"
            return
        }
        streamJob = lifecycleScope.launch {
            while (true) {
                try {
                    c.subscribe(EVENT_TYPES) { ev -> handleEvent(ev) }
                } catch (e: Exception) {
                    state.connected = false
                    state.statusText = "Stream lost, retrying..."
                    delay(1500)
                    continue
                }
                break
            }
        }
        apiJob = lifecycleScope.launch {
            try {
                c.info()
                state.connected = true
                state.statusText = "Connected"
                if (state.sessionId.isBlank()) {
                    val s = c.createSession("Voice Assistant")
                    state.sessionId = s.optString("id")
                    prefs.edit().putString("sessionId", state.sessionId).apply()
                    addEvent("Session", "Created new session", TimelineItem.Kind.INFO)
                } else {
                    addEvent("Session", "Resumed session ${state.sessionId.take(8)}", TimelineItem.Kind.INFO)
                }
            } catch (e: Exception) {
                state.connected = false
                state.statusText = "Connection failed: ${e.message?.take(100)}"
                addEvent("Error", e.message?.take(200) ?: "unknown", TimelineItem.Kind.ERROR)
            }
        }
    }

    private fun handleEvent(ev: JSONObject) {
        val type = ev.optString("type")
        if (type == "server.connected" || type == "config.updated") {
            state.connected = true
            state.statusText = "Connected"
            return
        }
        val data = ev.optJSONObject("data") ?: return
        val sid = data.optString("sessionID")
        if (sid.isNotEmpty() && state.sessionId.isNotEmpty() && sid != state.sessionId) return
        when (type) {
            "session.step.started" -> {
                val model = data.optString("model")
                addEvent("Step", "model=$model", TimelineItem.Kind.INFO)
            }
            "session.tool.called" -> {
                val input = data.optJSONObject("input")
                val toolName = input?.optString("tool").orEmpty().ifBlank { data.optString("id") }
                val args = input?.toString()?.take(140).orEmpty()
                addEvent("Tool call", (toolName + " " + args).trim(), TimelineItem.Kind.TOOL)
            }
            "session.tool.progress" -> {
                val meta = data.optJSONObject("metadata")
                addEvent("Tool progress", (meta?.toString() ?: "working").take(160), TimelineItem.Kind.INFO)
            }
            "session.tool.success" -> addEvent("Tool done", data.optString("id"), TimelineItem.Kind.TOOL)
            "session.tool.failed" -> addEvent(
                "Tool failed",
                data.optJSONObject("error")?.toString()?.take(200) ?: "unknown error",
                TimelineItem.Kind.ERROR
            )
            "session.text.delta" -> {
                val delta = data.optString("delta")
                if (delta.isNotEmpty()) {
                    state.answer = state.answer + delta
                }
            }
            "permission.asked" -> {
                val id = data.optString("id")
                val action = data.optString("action")
                val resources = data.optJSONArray("resources")
                val resText = (0 until (resources?.length() ?: 0)).joinToString(", ") { resources!!.optString(it) }
                state.pendingPermission = id to "$action on ${resText.take(160)}"
                addEvent("Approval needed", ("$action: $resText").take(220), TimelineItem.Kind.ERROR)
            }
            "session.status" -> {
                val st = data.optJSONObject("status")?.optString("type") ?: ""
                if (st == "busy") state.statusText = "Working"
            }
            "session.idle" -> {
                state.statusText = "Ready"
                val reply = state.answer.trim()
                if (reply.isNotEmpty()) {
                    addEvent("Reply", reply.take(240), TimelineItem.Kind.TEXT)
                    speak(reply)
                    state.answer = ""
                }
            }
            "session.execution.failed" -> {
                state.statusText = "Error"
                addEvent("Execution failed", data.toString().take(220), TimelineItem.Kind.ERROR)
            }
        }
    }

    private fun speak(text: String) {
        if (state.speakingEnabled && tts != null) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "assistant")
        }
    }

    private fun sendText(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        if (state.serverUrl.isBlank() || state.token.isBlank()) {
            addEvent("Error", "Set server URL and token in Settings first", TimelineItem.Kind.ERROR)
            return
        }
        state.draft = ""
        state.answer = ""
        state.statusText = "Working"
        addEvent("You", text.take(200), TimelineItem.Kind.TEXT)
        lifecycleScope.launch {
            try {
                val c = client()
                if (state.sessionId.isBlank()) {
                    val s = c.createSession("Voice Assistant")
                    state.sessionId = s.optString("id")
                    prefs.edit().putString("sessionId", state.sessionId).apply()
                }
                c.sendPrompt(state.sessionId, text)
            } catch (e: Exception) {
                state.statusText = "Send failed"
                addEvent("Error", e.message?.take(200) ?: "unknown", TimelineItem.Kind.ERROR)
            }
        }
    }

    private fun interrupt() {
        if (state.sessionId.isBlank()) return
        lifecycleScope.launch {
            try {
                client().interrupt(state.sessionId)
                state.statusText = "Interrupted"
                addEvent("Stop", "Interrupted current run", TimelineItem.Kind.INFO)
            } catch (e: Exception) {
                addEvent("Error", e.message?.take(200) ?: "unknown", TimelineItem.Kind.ERROR)
            }
        }
    }

    private fun newSession() {
        state.sessionId = ""
        state.answer = ""
        state.pendingPermission = null
        prefs.edit().putString("sessionId", "").apply()
        addEvent("Session", "Starting fresh session on next message", TimelineItem.Kind.INFO)
        reconnect()
    }

    private fun answerPermission(requestId: String, decision: String) {
        state.pendingPermission = null
        if (state.sessionId.isBlank()) return
        lifecycleScope.launch {
            try {
                client().replyPermission(state.sessionId, requestId, decision)
                addEvent("Approval", "$decision", TimelineItem.Kind.INFO)
            } catch (e: Exception) {
                addEvent("Error", e.message?.take(200) ?: "unknown", TimelineItem.Kind.ERROR)
            }
        }
    }

    private fun requestAssistantRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                addEvent("Assistant", "Already the default assistant", TimelineItem.Kind.INFO)
            } else if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
            } else {
                addEvent("Assistant", "Assistant role unavailable on this device", TimelineItem.Kind.ERROR)
            }
        } else {
            addEvent("Assistant", "Requires Android 10 or newer", TimelineItem.Kind.ERROR)
        }
    }

    private fun startListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            autoListen = true
            permissionLauncher.launch(
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            )
            return
        }
        if (state.listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            addEvent("Voice", "Speech recognition is not available on this device", TimelineItem.Kind.ERROR)
            return
        }
        if (speech == null) {
            speech = SpeechRecognizer.createSpeechRecognizer(this)
            speech?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { addEvent("Voice", "Listening...", TimelineItem.Kind.INFO) }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    state.listening = false
                    addEvent("Voice", "Error ${error}", TimelineItem.Kind.ERROR)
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

    companion object {
        private val EVENT_TYPES = listOf(
            "server.connected",
            "session.step.started",
            "session.tool.called",
            "session.tool.progress",
            "session.tool.success",
            "session.tool.failed",
            "session.text.delta",
            "permission.asked",
            "session.status",
            "session.idle",
            "session.execution.failed"
        )
    }
}

@Composable
private fun AssistantScreen(
    state: AssistantState,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit,
    onRole: () -> Unit,
    onTest: () -> Unit,
    onSave: (String, String, Boolean) -> Unit,
    onPermission: (String, String) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.timeline.size) {
        if (state.timeline.isNotEmpty()) listState.animateScrollToItem(state.timeline.size - 1)
    }
    val accent = Color(0xFF93C5FD)

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF101217)) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Nemotron Assistant",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    state.statusText,
                    color = if (state.connected) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onRole) { Text("Set as assistant", color = accent) }
                TextButton(onClick = onNewSession) { Text("New", color = accent) }
                TextButton(onClick = onTest) { Text("Test", color = accent) }
                TextButton(onClick = { state.showSettings = !state.showSettings }) {
                    Text("Settings", color = accent)
                }
            }

            if (state.showSettings) {
                var url by remember { mutableStateOf(state.serverUrl) }
                var tok by remember { mutableStateOf(state.token) }
                var speak by remember { mutableStateOf(state.speakingEnabled) }
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("Server URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tok,
                        onValueChange = { tok = it },
                        label = { Text("Token (from opencode pair)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Speak replies aloud", color = Color(0xFFD1D5DB), modifier = Modifier.weight(1f))
                        Switch(checked = speak, onCheckedChange = { speak = it })
                    }
                    Button(onClick = { onSave(url, tok, speak) }) { Text("Save & connect") }
                }
            }

            val pending = state.pendingPermission
            if (pending != null) {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("Permission needed", color = Color(0xFFFCA5A5), style = MaterialTheme.typography.labelLarge)
                    Text(pending.second, color = Color(0xFFE5E7EB), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPermission(pending.first, "once") }) { Text("Allow once") }
                        Button(onClick = { onPermission(pending.first, "always") }) { Text("Always") }
                        TextButton(onClick = { onPermission(pending.first, "reject") }) {
                            Text("Reject", color = Color(0xFFFCA5A5))
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)
            ) {
                items(state.timeline) { item ->
                    val color = when (item.kind) {
                        TimelineItem.Kind.ERROR -> Color(0xFFFCA5A5)
                        TimelineItem.Kind.TOOL -> Color(0xFFFCD34D)
                        TimelineItem.Kind.TEXT -> Color(0xFFE5E7EB)
                        TimelineItem.Kind.INFO -> Color(0xFF9CA3AF)
                    }
                    Text(
                        "${item.time}  [${item.label}]  ${item.detail}",
                        color = color,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }

            if (state.answer.isNotBlank()) {
                Text(
                    state.answer,
                    color = Color(0xFFE5E7EB),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = { state.draft = it },
                    label = { Text("Ask Nemotron...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onMic, enabled = !state.listening) {
                    Text(if (state.listening) "..." else "Mic")
                }
                Button(onClick = { onSend(state.draft) }) { Text("Send") }
                if (state.statusText == "Working") {
                    TextButton(onClick = onStop) { Text("Stop", color = Color(0xFFFCA5A5)) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Messages go to your Termux OpenCode server and then to NVIDIA NIM.",
                color = Color(0xFF6B7280),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
