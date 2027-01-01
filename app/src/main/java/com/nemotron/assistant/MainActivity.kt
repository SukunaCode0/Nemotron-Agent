package com.nemotron.assistant

import android.Manifest
import android.util.Base64
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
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

private const val LOCAL_URL = "http://127.0.0.1:4096"

private val BG_TOP = Color(0xFF0F172A)
private val BG_MID = Color(0xFF0B1020)
private val BG_BOTTOM = Color(0xFF070A12)
private val SURFACE = Color(0xFF131C2C)
private val SURFACE_2 = Color(0xFF1A2438)
private val BORDER = Color(0xFF27344B)
private val ACCENT = Color(0xFF93C5FD)
private val VIOLET = Color(0xFFA78BFA)
private val MUTED = Color(0xFF94A3B8)
private val GREEN = Color(0xFF34D399)
private val AMBER = Color(0xFFFBBF24)
private val RED = Color(0xFFF87171)
private val BLUE_GRADIENT = Brush.horizontalGradient(listOf(Color(0xFF3B82F6), Color(0xFF6366F1)))
private val USER_GRADIENT = Brush.horizontalGradient(listOf(Color(0xFF2563EB), Color(0xFF4F46E5)))
private val LOGO_GRADIENT = Brush.linearGradient(
    listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFFA855F7))
)

private fun shortText(raw: String, max: Int): String {
    val clean = raw.replace(Regex("\\s+"), " ").trim()
    return if (clean.length <= max) clean else clean.take(max - 1) + "…"
}

private fun humanizeTool(tool: String, input: JSONObject?): String {
    val name = tool.lowercase(Locale.ROOT).substringAfterLast('.')
    fun field(vararg keys: String): String {
        for (k in keys) {
            val v = input?.optString(k).orEmpty()
            if (v.isNotBlank()) return v
        }
        return ""
    }
    val cmd = field("command", "cmd", "script")
    val path = field("path", "filePath", "file_path", "file", "filename")
    val pattern = field("pattern", "query", "search", "regex", "description")
    val url = field("url", "uri")
    return when {
        name.contains("shell") || name.contains("bash") || name == "exec" ->
            if (cmd.isNotBlank()) "Running “${shortText(cmd, 60)}”" else "Running a command"
        name == "read" ->
            if (path.isNotBlank()) "Reading ${shortText(path, 44)}" else "Reading a file"
        name == "write" || name == "edit" || name == "patch" ->
            if (path.isNotBlank()) "Updating ${shortText(path, 44)}" else "Editing a file"
        name == "glob" || name == "grep" || name.contains("search") ->
            if (pattern.isNotBlank()) "Searching for “${shortText(pattern, 48)}”" else "Searching your files"
        name.contains("web") || name.contains("fetch") || name.contains("http") ->
            if (url.isNotBlank()) "Fetching ${shortText(url, 48)}" else "Looking something up"
        name.contains("todo") -> "Putting together a plan"
        name.contains("subagent") || name == "task" -> "Delegating part of the work"
        name.contains("image") -> "Creating an image"
        name.contains("question") -> "Checking in with a question"
        name.isNotBlank() -> "Using $name"
        else -> "Working on your request"
    }
}

enum class ChatKind { USER, AI, INFO }
data class ChatItem(val kind: ChatKind, val text: String)
data class TaskLine(val id: String, val done: Boolean, val failed: Boolean, val label: String)
data class ModelChoice(val providerID: String, val modelID: String, val name: String)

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
    var pendingPermission by mutableStateOf<Pair<String, String>?>(null)
    var chat by mutableStateOf(listOf<ChatItem>())
    var tasks by mutableStateOf(listOf<TaskLine>())
    var pairLink by mutableStateOf("")
    var modelLabel by mutableStateOf("Nemotron Assistant")
    var showSettings by mutableStateOf(false)
    var overlayMode by mutableStateOf(false)
    var nimProvider by mutableStateOf("nvidia")
    var nimModel by mutableStateOf("nvidia/nvidia/nemotron-3-ultra-550b-a55b")
    var nimModels by mutableStateOf(listOf<ModelChoice>())
    var nimStatus by mutableStateOf("")
    var deviceControlEnabled by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {

    private val state = AssistantState()
    private val prefs by lazy { getSharedPreferences("opencode_assistant", Context.MODE_PRIVATE) }
    private var speech: SpeechRecognizer? = null
    private var streamJob: Job? = null
    private var apiJob: Job? = null
    private var watchJob: Job? = null
    private var lastEventMs = 0L
    private var autoListen = false
    private var activeClient: OpenCodeClient? = null
    private var activeClientKey = ""
    private var tunnelUrl = ""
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
        applyOverlayWindow(isAssistIntent(intent))
        state.serverUrl = prefs.getString("serverUrl", "") ?: ""
        state.token = prefs.getString("token", "") ?: ""
        state.sessionId = prefs.getString("sessionId", "") ?: ""
        tunnelUrl = prefs.getString("tunnelUrl", "") ?: ""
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
                    onSave = { url, tok -> saveSettings(url, tok) },
                    onPermission = { id, decision -> answerPermission(id, decision) },
                    onSelectModel = { model -> selectModel(model) },
                    onRefreshModels = { refreshModels() },
                    onEmergencyStop = { emergencyStop() },
                    onDismiss = { dismissOverlay() }
                )
            }
        }
        state.nimProvider = prefs.getString("nimProvider", "nvidia") ?: "nvidia"
        state.nimModel = prefs.getString("nimModel", state.nimModel) ?: state.nimModel
        refreshDeviceControl()
        if (state.token.isNotBlank()) {
            lifecycleScope.launch {
                maybePreferLocal()
                reconnect()
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyOverlayWindow(isAssistIntent(intent))
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshDeviceControl()
    }

    private fun refreshDeviceControl() {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val cn = ComponentName(this, NemotronAccessibilityService::class.java)
        state.deviceControlEnabled = enabled.split(':').any {
            it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
        }
    }

    private fun emergencyStop() {
        NemotronAccessibilityService.halt()
        watchJob?.cancel()
        apiJob?.cancel()
        state.pendingPermission = null
        if (state.answer.isNotBlank()) {
            state.chat = (state.chat + ChatItem(ChatKind.AI, state.answer.trim())).takeLast(80)
            state.answer = ""
        }
        state.statusText = "Ready"
        lifecycleScope.launch {
            try {
                if (state.sessionId.isNotBlank()) client().interrupt(state.sessionId)
            } catch (e: Exception) {
            }
        }
        addInfo("EMERGENCY STOP: halted device actions and interrupted the agent.")
    }

    override fun onDestroy() {
        streamJob?.cancel()
        apiJob?.cancel()
        watchJob?.cancel()
        activeClient?.close()
        activeClient = null
        pairHttp.dispatcher.executorService.shutdown()
        speech?.destroy()
        super.onDestroy()
    }

    private fun isAssistIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_ASSIST ||
            action == "android.intent.action.VOICE_ASSIST" ||
            action == "android.intent.action.VOICE_COMMAND"
    }

    // Home-hold launches use the translucent overlay theme and show the app as a
    // rounded sheet over whatever was open. Opening from the launcher icon stays full screen.
    @Suppress("DEPRECATION")
    private fun applyOverlayWindow(overlay: Boolean) {
        state.overlayMode = overlay
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (overlay) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                WindowManager.LayoutParams.FLAG_DIM_BEHIND
            )
            window.setDimAmount(0.62f)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0f)
        }
    }

    @Suppress("DEPRECATION")
    private fun dismissOverlay() {
        hideKeyboard()
        finish()
        overridePendingTransition(0, 0)
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        } catch (e: Exception) {
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (isAssistIntent(intent)) {
            applyOverlayWindow(true)
            if (state.token.isNotBlank()) startListening()
        }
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

    // OpenCode V2 accepts a per-session Model.Ref: {providerID, id}. This selects NVIDIA NIM
    // directly through the API — no config file rewrite, no helper on port 4097, no restart.
    private fun selectedModelRef(): JSONObject =
        JSONObject()
            .put("providerID", state.nimProvider.ifBlank { "nvidia" })
            .put("id", state.nimModel)

    private fun refreshModels() {
        if (state.token.isBlank()) {
            state.nimStatus = "Connect with your pair link first."
            return
        }
        lifecycleScope.launch {
            try {
                val r = client().listModels()
                val arr = r.optJSONArray("data") ?: r.optJSONArray("models")
                if (arr == null) {
                    state.nimStatus = "Could not read OpenCode's model list."
                    return@launch
                }
                val choices = mutableListOf<ModelChoice>()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val pid = m.optString("providerID")
                    val mid = m.optString("modelID").ifBlank { m.optString("id") }
                    if (pid != "nvidia" || mid.isBlank() || !m.optBoolean("enabled", true)) continue
                    val name = m.optString("name").ifBlank { mid.substringAfterLast('/') }
                    choices.add(ModelChoice(pid, mid, name))
                }
                choices.sortByDescending { it.modelID == "nvidia/nemotron-3-ultra-550b-a55b" }
                state.nimModels = choices
                state.nimStatus = if (choices.isEmpty()) {
                    "NVIDIA NIM not listed yet — set your nvapi- key in Termux with 'bash setup.sh', then Refresh."
                } else {
                    "NVIDIA NIM ready (${choices.size} models)."
                }
                if (choices.isNotEmpty() && choices.none { it.modelID == state.nimModel }) {
                    selectModel(choices.first().modelID, choices.first().providerID, notify = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.nimStatus = "Could not load providers: ${e.message?.take(160)}"
            }
        }
    }

    private fun selectModel(model: String, provider: String = "nvidia", notify: Boolean = true) {
        val m = model.trim()
        if (m.isBlank()) {
            state.nimStatus = "Choose an NVIDIA NIM model"
            return
        }
        val p = state.nimModels.firstOrNull { it.modelID == m }?.providerID ?: provider.ifBlank { "nvidia" }
        state.nimProvider = p
        state.nimModel = m
        prefs.edit().putString("nimProvider", p).putString("nimModel", m).apply()
        state.nimStatus = "Using NVIDIA NIM · ${state.nimModels.firstOrNull { it.modelID == m }?.name ?: m}"
        if (notify) addInfo("Provider: NVIDIA NIM ($m)")
        if (state.sessionId.isNotBlank() && state.token.isNotBlank()) {
            lifecycleScope.launch {
                try {
                    client().switchModel(state.sessionId, selectedModelRef())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Session may be stale; the next session creation uses the selected model.
                }
            }
        }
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
            addInfo("Paste the https://… link printed by 'opencode pair --remote' first.")
            return
        }
        lifecycleScope.launch {
            try {
                val (base, code) = parsePairLink(link)
                val tok = exchangePairCode(base, code)
                val chosen = preferredServerUrl(base, tok)
                state.serverUrl = chosen
                state.token = tok
                state.sessionId = ""
                state.pairLink = ""
                tunnelUrl = base
                prefs.edit()
                    .putString("serverUrl", chosen)
                    .putString("tunnelUrl", base)
                    .putString("token", tok)
                    .putString("sessionId", "")
                    .apply()
                addInfo("Connected via ${if (chosen == LOCAL_URL) "local Termux" else chosen}")
                reconnect()
                refreshModels()
            } catch (e: Exception) {
                addInfo("Pair failed: ${e.message?.take(180) ?: "invalid link"}")
            }
        }
    }

    // A --remote pair link's token is valid on the server's loopback port too. Since Termux
    // runs on this same phone, prefer local 127.0.0.1 (fast, works without internet); fall
    // back to the tunnel URL for a genuinely remote OpenCode server.
    private fun preferredServerUrl(linkBase: String, tok: String): String {
        if (linkBase == LOCAL_URL) return LOCAL_URL
        return try {
            val raw = "opencode:$tok".toByteArray(Charsets.UTF_8)
            val auth = "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
            val req = Request.Builder()
                .url("$LOCAL_URL/api/info")
                .header("Authorization", auth)
                .header("Accept", "application/json")
                .get()
                .build()
            pairHttp.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) LOCAL_URL else linkBase
            }
        } catch (e: Exception) {
            linkBase
        }
    }

    // If an older version saved the OpenTunnel URL, switch to local Termux on this phone
    // after pairing (the paired token is valid on loopback too) so chat works offline.
    private suspend fun maybePreferLocal() {
        withContext(Dispatchers.IO) {
            if (state.token.isBlank() || state.serverUrl == LOCAL_URL || state.serverUrl.isBlank()) return@withContext
            if (preferredServerUrl(state.serverUrl, state.token) == LOCAL_URL) {
                val previous = state.serverUrl
                state.serverUrl = LOCAL_URL
                tunnelUrl = previous
                prefs.edit()
                    .putString("serverUrl", LOCAL_URL)
                    .putString("tunnelUrl", previous)
                    .apply()
                activeClient?.close()
                activeClient = null
            }
        }
    }

    private fun fallbackUrl(): String =
        tunnelUrl.takeIf { it.isNotBlank() && it != state.serverUrl } ?: ""

    private fun switchServer(url: String) {
        if (url.isBlank() || url == state.serverUrl) return
        streamJob?.cancel()
        apiJob?.cancel()
        activeClient?.close()
        activeClient = null
        activeClientKey = ""
        state.serverUrl = url
        state.connected = false
        prefs.edit().putString("serverUrl", url).apply()
        reconnect()
    }

    private fun saveSettings(url: String, tok: String) {
        state.serverUrl = normalizeUrl(url)
        state.token = tok.trim()
        state.sessionId = ""
        if (state.serverUrl != LOCAL_URL) tunnelUrl = state.serverUrl
        prefs.edit()
            .putString("serverUrl", state.serverUrl)
            .putString("tunnelUrl", tunnelUrl)
            .putString("token", state.token)
            .putString("sessionId", "")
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
                if (state.nimModels.isEmpty()) refreshModels()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val localFailed = state.serverUrl == LOCAL_URL
                val alt = if (localFailed) fallbackUrl() else ""
                if (alt.isNotBlank()) {
                    addInfo("Local Termux unreachable; falling back to your remote pair link.")
                    switchServer(alt)
                    return@launch
                }
                if (!localFailed && state.token.isNotBlank()) {
                    val local = withContext(Dispatchers.IO) { preferredServerUrl(state.serverUrl, state.token) }
                    if (local == LOCAL_URL) {
                        addInfo("Local Termux is reachable again; switching back.")
                        switchServer(LOCAL_URL)
                        return@launch
                    }
                }
                state.connected = false
                state.statusText = "Offline"
                addInfo("Connection failed: ${e.message?.take(140)}")
                if (e.message.orEmpty().contains("401")) {
                    addInfo("Token rejected. Run 'opencode pair --remote' in Termux and paste the fresh link.")
                } else if (localFailed) {
                    addInfo("Termux OpenCode is not running. In Termux: bash ~/start-assistant.sh, or re-pair with 'opencode pair --remote --yes'.")
                }
            }
        }
    }

    private suspend fun ensureSession(c: OpenCodeClient): String {
        if (state.sessionId.isNotBlank()) return state.sessionId
        val s = c.createSession("Voice Assistant", selectedModelRef())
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
        lastEventMs = System.currentTimeMillis()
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
                val id = data.optString("id")
                upsertTask(id, false, false, humanizeTool(toolName, input))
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
                val st = data.optJSONObject("status")?.optString("type")
                    ?: data.optString("type")
                if (st == "busy") state.statusText = "Working"
                if (st == "idle") finishAnswer()
            }
            "session.idle" -> finishAnswer()
            "session.execution.succeeded" -> finishAnswer()
            "session.execution.interrupted" -> finishAnswer()
            "session.execution.failed" -> {
                state.statusText = "Error"
                addInfo("Execution failed: ${data.toString().take(160)}")
                finishAnswer()
            }
        }
    }

    private fun finishAnswer() {
        watchJob?.cancel()
        watchJob = null
        state.statusText = "Ready"
        state.pendingPermission = null
        val reply = state.answer.trim()
        if (reply.isNotEmpty()) {
            state.chat = (state.chat + ChatItem(ChatKind.AI, reply)).takeLast(80)
            state.answer = ""
        }
    }

    private fun sendText(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        NemotronAccessibilityService.clearHalt()
        if (state.serverUrl.isBlank() || state.token.isBlank()) {
            addInfo("Connect with your pair link first.")
            return
        }
        // Keep the previous reply in the conversation instead of losing it when a new
        // message is sent before the idle event arrived.
        val previous = state.answer.trim()
        if (previous.isNotEmpty()) {
            state.chat = (state.chat + ChatItem(ChatKind.AI, previous)).takeLast(80)
        }
        watchJob?.cancel()
        state.draft = ""
        state.answer = ""
        state.tasks = emptyList()
        state.statusText = "Working"
        lastEventMs = System.currentTimeMillis()
        state.chat = (state.chat + ChatItem(ChatKind.USER, text)).takeLast(80)
        // Fallback completion: if OpenCode's idle/status events are missed, end the turn
        // after a few seconds of SSE silence so the streaming cursor and Stop button clear.
        watchJob = lifecycleScope.launch {
            while (isActive && state.statusText == "Working") {
                delay(1000)
                if (state.statusText == "Working" && state.pendingPermission == null &&
                    System.currentTimeMillis() - lastEventMs > 3500
                ) {
                    finishAnswer()
                    break
                }
            }
        }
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
                val localFailed = state.serverUrl == LOCAL_URL
                val alt = if (localFailed) fallbackUrl() else ""
                if (alt.isNotBlank()) {
                    addInfo("Local Termux unreachable; switched to your remote pair link. Tap send again.")
                    switchServer(alt)
                    return@launch
                }
                watchJob?.cancel()
                state.statusText = "Error"
                addInfo("Send failed: ${e.message?.take(160)}")
                if (localFailed) {
                    addInfo("Termux OpenCode is not running. In Termux: bash ~/start-assistant.sh, or re-pair with 'opencode pair --remote --yes'.")
                }
            }
        }
    }

    private fun interrupt() {
        if (state.sessionId.isBlank()) return
        watchJob?.cancel()
        finishAnswer()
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
        NemotronAccessibilityService.clearHalt()
        watchJob?.cancel()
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
    onSave: (String, String) -> Unit,
    onPermission: (String, String) -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onEmergencyStop: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetModifier = if (state.overlayMode) {
        Modifier
            .fillMaxSize()
            .padding(start = 8.dp, end = 8.dp, top = 52.dp)
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
    } else {
        Modifier.fillMaxSize()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (state.overlayMode) Modifier.clickable(onClick = onDismiss) else Modifier)
    ) {
        Box(
            modifier = sheetModifier
                .background(Brush.verticalGradient(listOf(BG_TOP, BG_MID, BG_BOTTOM)))
                .then(if (state.overlayMode) Modifier.clickable { } else Modifier)
        ) {
            if (state.overlayMode) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(width = 38.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f))
                    )
                }
            }
            Box(
                modifier = Modifier
                    .offset(x = (-90).dp, y = (-100).dp)
                    .size(320.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF3B82F6).copy(alpha = 0.16f), Color.Transparent)
                        )
                    )
            )
            Column(modifier = Modifier.fillMaxSize()) {
                AppHeader(state, onRole, onNewSession,
                    { state.showSettings = !state.showSettings },
                    onEmergencyStop, onDismiss
                )
                if (!state.connected && state.token.isBlank()) {
                    PairLoginScreen(state, onPair, onSave)
                } else {
                    ChatScreen(
                        state, onSend, onMic, onStop, onTest, onSave,
                        onPermission, onSelectModel, onRefreshModels
                    )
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
    onSettings: () -> Unit,
    onEmergencyStop: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LOGO_GRADIENT),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.size(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Nemotron", color = Color(0xFFF8FAFC), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dot = when (state.statusText) {
                        "Ready" -> GREEN
                        "Working" -> AMBER
                        "Error" -> RED
                        else -> MUTED
                    }
                    Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.size(5.dp))
                    Text(state.statusText, color = MUTED, fontSize = 11.sp, maxLines = 1)
                }
            }
            IconButton(onClick = onNewSession) {
                Icon(Icons.Rounded.Add, contentDescription = "New chat", tint = ACCENT, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onRole) {
                Icon(Icons.Rounded.Star, contentDescription = "Set as default assistant", tint = ACCENT, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = ACCENT, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onEmergencyStop) {
                Icon(
                    Icons.Rounded.Stop,
                    contentDescription = "Emergency stop",
                    tint = if (state.statusText == "Working") RED else MUTED,
                    modifier = Modifier.size(19.dp)
                )
            }
            if (state.overlayMode) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MUTED, modifier = Modifier.size(20.dp))
                }
            }
        }
        if (state.statusText == "Working" || state.pendingPermission != null || state.tasks.isNotEmpty()) {
            Button(
                onClick = onEmergencyStop,
                colors = ButtonDefaults.buttonColors(containerColor = RED),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(Modifier.size(6.dp))
                Text("EMERGENCY STOP", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(BORDER.copy(alpha = 0.5f)))
    }
}

@Composable
private fun GlowOrb(size: Dp, pulsing: Boolean = false) {
    val t = rememberInfiniteTransition(label = "orb")
    val scale by t.animateFloat(
        initialValue = 0.94f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "orbScale"
    )
    val halo by t.animateFloat(
        initialValue = 0.20f, targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "orbHalo"
    )
    val s = if (pulsing) scale else 1f
    val a = if (pulsing) halo else 0.25f
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size * 1.6f)
                .graphicsLayer { scaleX = s; scaleY = s; alpha = a }
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFF6366F1), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer { scaleX = s; scaleY = s }
                .clip(CircleShape)
                .background(LOGO_GRADIENT)
                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.42f)
            )
        }
    }
}

@Composable
private fun ChatScreen(
    state: AssistantState,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onTest: () -> Unit,
    onSave: (String, String) -> Unit,
    onPermission: (String, String) -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit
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
        if (listState.layoutInfo.totalItemsCount > 0) {
            try {
                listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1)
            } catch (e: Exception) {
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.chat.isEmpty() && !state.listening && state.tasks.isEmpty() &&
                state.answer.isBlank() && !state.showSettings
            ) {
                item { HeroGreeting(state, onSend) }
            }
            items(state.chat) { item ->
                when (item.kind) {
                    ChatKind.USER -> UserBubble(item.text)
                    ChatKind.AI -> AssistantBubble(item.text, streaming = false)
                    ChatKind.INFO -> InfoLine(item.text)
                }
            }
            if (state.listening) item { ListeningCard() }
            if (state.tasks.isNotEmpty() || state.statusText == "Working") {
                item { AgentWorkCard(state.tasks) }
            }
            if (state.answer.isNotBlank()) item { AssistantBubble(state.answer, streaming = true) }
            val pending = state.pendingPermission
            if (pending != null) item { PermissionCard(pending.second, onPermission, pending.first) }
            if (state.showSettings) {
                item {
                    SettingsCard(
                        state, onSave, onTest, onSelectModel, onRefreshModels
                    ) { state.showSettings = false }
                }
            }
        }
        ComposerDock(state, submit, onMic, onStop)
    }
}

@Composable
private fun HeroGreeting(state: AssistantState, onSuggest: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GlowOrb(76.dp, pulsing = true)
        Spacer(Modifier.height(20.dp))
        Text(
            "What can I do for you?",
            color = Color(0xFFF8FAFC), fontSize = 21.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Your personal assistant powered by " + state.nimModel.substringAfterLast('/'),
            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(24.dp))
        for (s in listOf("What can you do?", "Check free storage in Termux", "Tell me a short joke")) {
            SuggestionChip(s) { onSuggest(s) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SuggestionChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SURFACE)
            .border(1.dp, BORDER, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = VIOLET, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(9.dp))
            Text(text, color = Color(0xFFE2E8F0), fontSize = 12.sp)
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                .background(USER_GRADIENT)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(text, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun AssistantBubble(text: String, streaming: Boolean) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(LOGO_GRADIENT),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp))
                .background(SURFACE)
                .border(1.dp, BORDER, RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp))
                .padding(horizontal = 13.dp, vertical = 10.dp)
        ) {
            Column {
                MarkdownText(text)
                if (streaming) {
                    val blink by rememberInfiniteTransition(label = "cursor").animateFloat(
                        initialValue = 0.15f, targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "blink"
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.size(width = 6.dp, height = 13.dp).clip(RoundedCornerShape(3.dp))
                        .background(ACCENT.copy(alpha = blink)))
                }
            }
        }
    }
}

@Composable
private fun InfoLine(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(BORDER))
        Spacer(Modifier.size(8.dp))
        Text(text, color = MUTED, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ListeningCard() {
    val t = rememberInfiniteTransition(label = "listen")
    val b0 by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "bar0")
    val b1 by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(610, 70), RepeatMode.Reverse), label = "bar1")
    val b2 by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(700, 140), RepeatMode.Reverse), label = "bar2")
    val b3 by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(790, 210), RepeatMode.Reverse), label = "bar3")
    val b4 by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(880, 280), RepeatMode.Reverse), label = "bar4")
    val bars = listOf(b0, b1, b2, b3, b4)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SURFACE)
            .border(1.dp, ACCENT.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (b in bars) {
                Box(
                    modifier = Modifier.width(4.dp).height((8 + 22 * b).dp)
                        .clip(CircleShape).background(BLUE_GRADIENT)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Listening…", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text("Ask anything or type below", color = MUTED, fontSize = 11.sp)
    }
}

@Composable
private fun AgentWorkCard(tasks: List<TaskLine>) {
    val working = tasks.isEmpty() || tasks.any { !it.done }
    val pulse by rememberInfiniteTransition(label = "work").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SURFACE_2.copy(alpha = 0.8f))
            .border(1.dp, BORDER, RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(if (working) AMBER.copy(alpha = pulse) else GREEN)
            )
            Spacer(Modifier.size(7.dp))
            Text(
                if (working) "Nemotron is working" else "Steps completed",
                color = ACCENT, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(7.dp))
        if (tasks.isEmpty()) {
            Text("Thinking through your request…", color = MUTED, fontSize = 12.sp)
        } else {
            for (task in tasks) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    Icon(
                        if (task.failed) Icons.Rounded.Close
                        else if (task.done) Icons.Rounded.Check
                        else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (task.failed) RED else if (task.done) GREEN else AMBER,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.size(7.dp))
                    Text(
                        task.label,
                        color = if (task.done) MUTED else Color(0xFFE2E8F0),
                        fontSize = 12.sp, maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(text: String, onPermission: (String, String) -> Unit, requestId: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF241E14))
            .border(1.dp, Color(0xFF6B4E1F), RoundedCornerShape(16.dp))
            .padding(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AMBER, modifier = Modifier.size(17.dp))
            Spacer(Modifier.size(7.dp))
            Text("Needs your approval", color = AMBER, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(5.dp))
        Text(text, color = Color(0xFFE5E7EB), fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ActionChip("Allow once", primary = true) { onPermission(requestId, "once") }
            ActionChip("Always", primary = false) { onPermission(requestId, "always") }
            ActionChip("Reject", primary = false) { onPermission(requestId, "reject") }
        }
    }
}

@Composable
private fun ActionChip(label: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .then(if (primary) Modifier.background(BLUE_GRADIENT) else Modifier.background(SURFACE_2))
            .border(1.dp, if (primary) Color.Transparent else BORDER, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ComposerDock(
    state: AssistantState,
    submit: () -> Unit,
    onMic: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, BG_BOTTOM.copy(alpha = 0.95f))))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(SURFACE)
                    .border(1.dp, BORDER, RoundedCornerShape(26.dp))
                    .padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = { state.draft = it },
                    placeholder = { Text("Ask Nemotron anything…", color = MUTED, fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        cursorColor = ACCENT
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() })
                )
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (state.listening) RED else SURFACE_2)
                        .clickable { onMic() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
            if (state.draft.isNotBlank()) {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(BLUE_GRADIENT).clickable { submit() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            if (state.statusText == "Working") {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(RED.copy(alpha = 0.85f)).clickable { onStop() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        Text(
            "Messages go to your Termux OpenCode server, then NVIDIA NIM.",
            color = Color(0xFF64748B), fontSize = 10.sp,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp)
        )
    }
}

@Composable
private fun PairLoginScreen(
    state: AssistantState,
    onPair: (String) -> Unit,
    onSave: (String, String) -> Unit
) {
    var pair by remember { mutableStateOf(state.pairLink) }
    var url by remember { mutableStateOf(state.serverUrl.ifBlank { "http://127.0.0.1:4096" }) }
    var tok by remember { mutableStateOf(state.token) }
    var advanced by remember { mutableStateOf(state.showAdvanced) }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GlowOrb(68.dp, pulsing = true)
        Spacer(Modifier.height(20.dp))
        Text("Connect with one link", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Run 'opencode pair --remote' in Termux, then paste the https://… link it prints.",
            color = MUTED, fontSize = 12.sp, lineHeight = 18.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = pair,
            onValueChange = { pair = it },
            label = { Text("Paste the opencode pair --remote link", fontSize = 11.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BLUE_GRADIENT)
                .clickable { onPair(pair) }
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Connect", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Pairing uses OpenCode's encrypted remote tunnel; after pairing this app talks directly to Termux on this phone. Messages run in Termux and are sent to NVIDIA NIM.",
            color = MUTED, fontSize = 10.sp, lineHeight = 14.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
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
            Button(onClick = { onSave(url, tok) }) { Text("Save & connect") }
        }
        if (state.chat.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                state.chat.last().text,
                color = if (state.chat.last().text.startsWith("Pair failed")) RED else MUTED,
                fontSize = 11.sp, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SettingsCard(
    state: AssistantState,
    onSave: (String, String) -> Unit,
    onTest: () -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(state.serverUrl) }
    var tok by remember { mutableStateOf(state.token) }
    LaunchedEffect(Unit) { onRefreshModels() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SURFACE)
            .border(1.dp, BORDER, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Settings, contentDescription = null, tint = ACCENT, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(7.dp))
            Text("Settings", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MUTED, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Provider", color = ACCENT, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefreshModels) { Text("Refresh", fontSize = 10.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SURFACE_2)
                .border(1.dp, ACCENT, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ACCENT, modifier = Modifier.size(15.dp))
            Spacer(Modifier.size(8.dp))
            Text("NVIDIA NIM", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = GREEN, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Set your nvapi- key once in Termux with 'bash setup.sh'. Models below come from OpenCode; picking one applies it to new sessions instantly.",
            color = MUTED, fontSize = 10.sp, lineHeight = 14.sp
        )
        Spacer(Modifier.height(8.dp))
        val choices = state.nimModels.ifEmpty {
            listOf(ModelChoice("nvidia", "nvidia/nvidia/nemotron-3-ultra-550b-a55b", "Nemotron 3 Ultra 550B"))
        }
        choices.take(6).forEach { choice ->
            val selected = choice.modelID == state.nimModel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) SURFACE_2 else Color.Transparent)
                    .border(1.dp, if (selected) ACCENT else BORDER, RoundedCornerShape(10.dp))
                    .clickable { onSelectModel(choice.modelID) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    shortText(
                        if (choice.modelID.endsWith("nemotron-3-ultra-550b-a55b"))
                            "Nemotron 3 Ultra 550B" else choice.name, 40
                    ),
                    color = if (selected) Color.White else Color(0xFFCBD5E1),
                    fontSize = 11.sp, modifier = Modifier.weight(1f)
                )
                if (selected) Icon(
                    Icons.Rounded.Check, contentDescription = null, tint = GREEN,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        if (state.nimStatus.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(state.nimStatus, color = ACCENT, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(BORDER))
        Spacer(Modifier.height(10.dp))
        Text("Device control", color = ACCENT, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SURFACE_2)
                .border(1.dp, if (state.deviceControlEnabled) GREEN else BORDER, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (state.deviceControlEnabled) GREEN else AMBER,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.size(8.dp))
            Text(
                if (state.deviceControlEnabled) "Accessibility enabled" else "Accessibility off",
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                }
            }) { Text(if (state.deviceControlEnabled) "Manage" else "Enable", fontSize = 11.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "When enabled, Nemotron can open apps, tap buttons, type text and press Home/Back when you ask. Only enable if you trust the agent. The red EMERGENCY STOP button halts all actions immediately.",
            color = MUTED, fontSize = 10.sp, lineHeight = 14.sp
        )
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(BORDER))
        Spacer(Modifier.height(10.dp))
        Text("OpenCode connection", color = ACCENT, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(url, tok); onClose() }) { Text("Save & connect", fontSize = 11.sp) }
            TextButton(onClick = onTest) { Text("Reconnect", fontSize = 11.sp) }
        }
    }
}
