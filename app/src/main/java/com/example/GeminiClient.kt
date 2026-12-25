package com.example

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

interface LiveSocketListener {
    fun onSetupComplete()
    fun onAudioChunk(pcm24kBytes: ByteArray)
    fun onInputTranscription(text: String)
    fun onOutputTranscription(text: String)
    fun onInterrupted()
    fun onTurnComplete()
    fun onClosed(reason: String)
    fun onError(message: String)
}

/**
 * Direct Gemini Live WebSocket (BidiGenerateContent) and REST generateContent client
 * using the user's API key from EncryptedSharedPreferences.
 */
class GeminiClient {
    companion object {
        private const val TAG = "GeminiClient"
        private const val LIVE_WS_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val REST_BASE =
            "https://generativelanguage.googleapis.com/v1beta/models"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Required for persistent WebSockets
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val restClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var liveSocket: WebSocket? = null

    fun connectLive(
        apiKey: String,
        modelName: String,
        systemInstruction: String,
        voiceName: String = NOVA_VOICE_NAME,
        listener: LiveSocketListener,
    ) {
        closeLive()

        val encodedKey = URLEncoder.encode(apiKey.trim(), "UTF-8")
        val normalizedModel = if (modelName.trim().startsWith("models/")) {
            modelName.trim()
        } else {
            "models/${modelName.trim()}"
        }

        val request = Request.Builder()
            .url("$LIVE_WS_BASE?key=$encodedKey")
            .build()

        liveSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val setupPayload = JSONObject().put(
                        "setup",
                        JSONObject()
                            .put("model", normalizedModel)
                            .put(
                                "generationConfig",
                                JSONObject()
                                    .put("responseModalities", JSONArray().put("AUDIO"))
                                    .put(
                                        "speechConfig",
                                        JSONObject().put(
                                            "voiceConfig",
                                            JSONObject().put(
                                                "prebuiltVoiceConfig",
                                                JSONObject().put("voiceName", voiceName),
                                            ),
                                        ),
                                    ),
                            )
                            .put(
                                "systemInstruction",
                                JSONObject().put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", systemInstruction)),
                                ),
                            )
                            .put("inputAudioTranscription", JSONObject())
                            .put("outputAudioTranscription", JSONObject()),
                    )
                    webSocket.send(setupPayload.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleServerJson(text, listener)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleServerJson(bytes.utf8(), listener)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    listener.onClosed(reason.ifBlank { "Connection closed ($code)" })
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val httpInfo = response?.let { " (HTTP ${it.code})" } ?: ""
                    Log.e(TAG, "Live WebSocket failure$httpInfo", t)
                    listener.onError(
                        friendlySocketError(t, response?.code),
                    )
                }
            },
        )
    }

    private fun handleServerJson(raw: String, listener: LiveSocketListener) {
        val json = runCatching { JSONObject(raw) }.getOrElse {
            Log.w(TAG, "Ignoring malformed server frame")
            return
        }

        if (json.has("setupComplete")) {
            listener.onSetupComplete()
            return
        }

        val serverContent = json.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            listener.onInterrupted()
        }

        serverContent.optJSONObject("inputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotBlank() }
            ?.let { listener.onInputTranscription(it) }

        serverContent.optJSONObject("interimInputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotBlank() }
            ?.let { listener.onInputTranscription(it) }

        serverContent.optJSONObject("outputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotBlank() }
            ?.let { listener.onOutputTranscription(it) }

        val modelTurn = serverContent.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData")
                if (inlineData != null) {
                    val mime = inlineData.optString("mimeType")
                    val b64 = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && b64.isNotEmpty()) {
                        runCatching { Base64.decode(b64, Base64.DEFAULT) }
                            .getOrNull()
                            ?.let { listener.onAudioChunk(it) }
                    }
                }
                val text = part.optString("text")
                if (text.isNotBlank()) {
                    listener.onOutputTranscription(text)
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            listener.onTurnComplete()
        }
    }

    fun sendPcmAudio16k(pcmBytes: ByteArray, length: Int = pcmBytes.size) {
        val socket = liveSocket ?: return
        if (length <= 0) return
        val encoded = Base64.encodeToString(pcmBytes, 0, length, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "mediaChunks",
                JSONArray().put(
                    JSONObject()
                        .put("mimeType", "audio/pcm;rate=16000")
                        .put("data", encoded),
                ),
            ),
        )
        socket.send(payload.toString())
    }

    fun sendClientTextTurn(text: String) {
        val socket = liveSocket ?: return
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text))),
                    ),
                )
                .put("turnComplete", true),
        )
        socket.send(payload.toString())
    }

    fun closeLive() {
        runCatching { liveSocket?.close(1000, "Session stopped") }
        liveSocket = null
    }

    suspend fun generateChatReply(
        apiKey: String,
        modelName: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userPrompt: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Add your Gemini API key in Settings first."))
        }
        val cleanModel = modelName.trim().removePrefix("models/").ifBlank { DEFAULT_CHAT_MODEL }
        val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
        val url = "$REST_BASE/$cleanModel:generateContent?key=$encodedKey"

        val contents = JSONArray()
        history.takeLast(8).forEach { msg ->
            contents.put(
                JSONObject()
                    .put("role", if (msg.fromUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.text))),
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt))),
        )

        val bodyJson = JSONObject()
            .put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction)),
                ),
            )
            .put("contents", contents)
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.75)
                    .put("maxOutputTokens", 180),
            )

        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA))
            .build()

        runCatching {
            restClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiMsg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    val friendly = when (response.code) {
                        400 -> if (apiMsg.isNotBlank()) apiMsg else "Request rejected by Gemini ($cleanModel)."
                        401, 403 -> "Your API key wasn't accepted. Check it in Settings."
                        404 -> "Model '$cleanModel' wasn't found. Try changing it in Settings."
                        429 -> "Rate limit reached. Give Nova a quick breather."
                        else -> "Gemini returned HTTP ${response.code}."
                    }
                    throw IllegalStateException(friendly)
                }
                val parsed = JSONObject(body)
                val candidates = parsed.optJSONArray("candidates")
                val text = candidates
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    .orEmpty()
                if (text.isEmpty()) {
                    throw IllegalStateException("Nova didn't have words just now—try again.")
                }
                text
            }
        }
    }

    private fun friendlySocketError(t: Throwable, code: Int?): String {
        return when (code) {
            401, 403 -> "API key rejected by Gemini Live. Check your key in Settings."
            404 -> "Live model not found. Edit the Live model name in Settings."
            429 -> "Gemini Live rate limit reached. Try again shortly."
            else -> t.message?.take(90) ?: "Couldn't connect to Gemini Live."
        }
    }
}
