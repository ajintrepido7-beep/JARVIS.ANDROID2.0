package com.example.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null
    private var speech: SpeechRecognizer? = null
    private var status by mutableStateOf("Ready")
    private var transcript by mutableStateOf("")
    private var answer by mutableStateOf("Welcome. Configure your AI key, then tap Talk.")
    private var wakeEnabled by mutableStateOf(false)
    private var apiKey by mutableStateOf("")
    private var gistId by mutableStateOf("")
    private var githubToken by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("jarvis_store", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        apiKey = prefs.getString("claude_key", "") ?: ""
        gistId = prefs.getString("gist_id", "") ?: ""
        githubToken = prefs.getString("github_token", "") ?: ""

        setContent {
            MaterialTheme {
                var keyField by remember { mutableStateOf(apiKey) }
                var gistField by remember { mutableStateOf(gistId) }
                var tokenField by remember { mutableStateOf(githubToken) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    status = if (granted) "Microphone ready" else "Microphone permission denied"
                    if (granted && wakeEnabled) startListening()
                }
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("J.A.R.V.I.S.", style = MaterialTheme.typography.headlineLarge)
                        Text("Voice assistant • online AI • local memory backup")
                        Text("Status: $status")
                        OutlinedTextField(transcript, { transcript = it }, label = { Text("You said") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(answer, { answer = it }, label = { Text("JARVIS") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListening()
                                else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }, enabled = !busy) { Text("Talk") }
                            OutlinedButton(onClick = {
                                wakeEnabled = !wakeEnabled
                                if (wakeEnabled) {
                                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListening()
                                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else stopListening()
                            }) { Text(if (wakeEnabled) "Stop wake listening" else "Enable Hey JARVIS") }
                        }
                        Text("Wake phrase listening is experimental and only works while this screen is open. Say “Hey JARVIS” followed by a command.")
                        HorizontalDivider()
                        Text("AI and optional cloud memory", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(keyField, { keyField = it }, label = { Text("Anthropic API key") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(gistField, { gistField = it }, label = { Text("GitHub Gist ID (optional)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(tokenField, { tokenField = it }, label = { Text("GitHub token (optional)") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            apiKey = keyField.trim(); gistId = gistField.trim(); githubToken = tokenField.trim()
                            prefs.edit().putString("claude_key", apiKey).putString("gist_id", gistId).putString("github_token", githubToken).apply()
                            status = "Settings saved on this phone"
                        }) { Text("Save settings") }
                        Text("Prototype note: credentials are stored in app preferences. Do not use a shared device; use a dedicated, limited-scope token.")
                    }
                }
            }
        }
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status = "Speech recognition unavailable"; return }
        stopListening()
        speech = SpeechRecognizer.createSpeechRecognizer(this)
        speech?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status = "Listening…" }
            override fun onBeginningOfSpeech() { status = "Hearing you…" }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                status = "Listening paused ($error)"
                if (wakeEnabled && !busy) speech?.let { startListeningAgain() }
            }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (heard.isNotBlank()) {
                    transcript = heard
                    val normalized = heard.lowercase(Locale.US)
                    if (!wakeEnabled || normalized.contains("hey jarvis") || normalized.contains("okay jarvis")) {
                        val command = heard.replace(Regex("(?i)hey jarvis|okay jarvis"), "").trim()
                        if (command.isNotBlank()) askJarvis(command) else status = "I'm listening. Say your command."
                    } else status = "Wake phrase not heard"
                }
                if (wakeEnabled && !busy) startListeningAgain()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        startListeningAgain()
    }

    private fun startListeningAgain() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try { speech?.startListening(intent) } catch (_: Exception) { status = "Could not start microphone" }
    }

    private fun stopListening() {
        try { speech?.cancel(); speech?.destroy() } catch (_: Exception) {}
        speech = null
    }

    private fun askJarvis(userText: String) {
        if (apiKey.isBlank()) { answer = "Add your Anthropic API key in settings first."; speak(answer); return }
        busy = true; status = "Thinking…"; stopListening()
        worker.execute {
            try {
                val memory = loadMemory()
                val prompt = "You are JARVIS, a concise helpful Android voice assistant. Use these remembered notes only when relevant:\n$memory\n\nUser: $userText"
                val result = callClaude(prompt)
                saveMemory("User: $userText\nJARVIS: $result")
                runOnUiThread {
                    answer = result; status = "Ready"; busy = false; speak(result)
                    if (wakeEnabled) startListening()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    answer = "AI request failed: ${e.message ?: "connection error"}"
                    status = "Connection error"; busy = false; speak(answer)
                    if (wakeEnabled) startListening()
                }
            }
        }
    }

    private fun callClaude(prompt: String): String {
        val body = JSONObject().put("model", "claude-haiku-4-5-20251001").put("max_tokens", 700)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val response = request("https://api.anthropic.com/v1/messages", "POST", body.toString(),
            mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"))
        val json = JSONObject(response)
        val content = json.optJSONArray("content") ?: JSONArray()
        for (i in 0 until content.length()) {
            val item = content.optJSONObject(i) ?: continue
            if (item.optString("type") == "text") return item.optString("text")
        }
        return "I received an empty response."
    }

    private fun loadMemory(): String {
        val local = prefs.getString("local_memory", "") ?: ""
        if (gistId.isBlank() || githubToken.isBlank()) return local
        return try {
            val json = JSONObject(request("https://api.github.com/gists/$gistId", "GET", null,
                mapOf("Authorization" to "Bearer $githubToken", "Accept" to "application/vnd.github+json")))
            json.optJSONObject("files")?.optJSONObject("memory.txt")?.optString("content")?.takeIf { it.isNotBlank() } ?: local
        } catch (_: Exception) { local }
    }

    private fun saveMemory(entry: String) {
        val updated = (prefs.getString("local_memory", "") ?: "") + "\n" + entry
        val clipped = updated.takeLast(12000)
        prefs.edit().putString("local_memory", clipped).apply()
        if (gistId.isBlank() || githubToken.isBlank()) return
        try {
            val body = JSONObject().put("files", JSONObject().put("memory.txt", JSONObject().put("content", clipped)))
            request("https://api.github.com/gists/$gistId", "PATCH", body.toString(),
                mapOf("Authorization" to "Bearer $githubToken", "Accept" to "application/vnd.github+json"))
        } catch (_: Exception) { /* local backup remains available */ }
    }

    private fun request(url: String, method: String, body: String?, headers: Map<String, String>): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15000; readTimeout = 20000
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json"); outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code: ${response.take(300)}")
        return response
    }

    private fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") }

    override fun onDestroy() {
        stopListening(); tts?.stop(); tts?.shutdown(); worker.shutdown()
        super.onDestroy()
    }
}
