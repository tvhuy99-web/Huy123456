package com.jiuguan.sillytavern

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.jiuguan.sillytavern.aistudio.AiStudioTextPlugin
import com.jiuguan.sillytavern.aistudio.GeminiWebTextPlugin
import com.jiuguan.sillytavern.aistudio.JSObject
import com.jiuguan.sillytavern.aistudio.Plugin
import com.jiuguan.sillytavern.aistudio.PluginCall
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object AiStudioOpenAiBridge {
    const val PORT = 8009
    private val activeGenerations = AtomicInteger(0)

    fun isGenerating(): Boolean = activeGenerations.get() > 0
    const val AISTUDIO_BASE_URL = "http://127.0.0.1:$PORT/aistudio/v1"
    const val GEMINI_WEB_BASE_URL = "http://127.0.0.1:$PORT/gemini-web/v1"
    private const val PREFS_NAME = "web_providers_bridge"
    private const val KEY_AISTUDIO_MODELS = "aistudio_models_json"
    private const val KEY_AISTUDIO_THINKING = "aistudio_thinking_map_json"
    private const val KEY_GEMINI_WEB_MODE = "gemini_web_mode"
    private const val KEY_GEMINI_WEB_MODELS_CHAT = "gemini_web_models_chat_json"
    private const val KEY_GEMINI_WEB_MODELS_TASK = "gemini_web_models_task_json"

    private val lock = Any()
    private val aiStudioPlugin = AiStudioTextPlugin()
    private val geminiWebPlugin = GeminiWebTextPlugin()
    private val activeStreams = ConcurrentHashMap<String, StreamSession>()
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val streamWriteExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var attachedActivity: Activity? = null
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var pluginsAttached = false

    private class StreamSession(
        val requestId: String,
        val model: String,
        val out: OutputStream,
        val socket: Socket,
        val onAbort: () -> Unit
    ) {
        private val writeLock = Any()
        private var lastText = ""
        private var lastReasoning = ""
        @Volatile
        var closed = false

        fun sendProgress(fullText: String, fullReasoning: String) {
            synchronized(writeLock) {
                if (closed) return
                val textDelta = computeTextDelta(lastText, fullText, isFinal = false)
                val reasoningDelta = computeDelta(lastReasoning, fullReasoning)
                if (textDelta.isNotEmpty()) lastText = fullText
                if (reasoningDelta.isNotEmpty()) lastReasoning = fullReasoning
                if (textDelta.isEmpty() && reasoningDelta.isEmpty()) return
                val delta = JSONObject()
                if (textDelta.isNotEmpty()) delta.put("content", textDelta)
                if (reasoningDelta.isNotEmpty()) delta.put("reasoning_content", reasoningDelta)
                writeChunk(delta, null)
            }
        }

        fun finish(finalText: String, finalReasoning: String) {
            synchronized(writeLock) {
                if (closed) return
                val textDelta = computeTextDelta(lastText, finalText, isFinal = true)
                val reasoningDelta = computeDelta(lastReasoning, finalReasoning)
                if (textDelta.isNotEmpty() || reasoningDelta.isNotEmpty()) {
                    if (textDelta.isNotEmpty()) lastText = finalText
                    if (reasoningDelta.isNotEmpty()) lastReasoning = finalReasoning
                    val delta = JSONObject()
                    if (textDelta.isNotEmpty()) delta.put("content", textDelta)
                    if (reasoningDelta.isNotEmpty()) delta.put("reasoning_content", reasoningDelta)
                    writeChunk(delta, null)
                }
                writeChunk(JSONObject(), "stop")
                writeRaw("data: [DONE]\n\n")
                closed = true
            }
        }

        private fun computeTextDelta(previous: String, current: String, isFinal: Boolean): String {
            if (current.isEmpty() || current == previous) return ""
            if (previous.isEmpty()) return current
            if (current.startsWith(previous)) return current.substring(previous.length)
            if (isFinal || current.length >= previous.length + 120) {
                return "\n\n" + current
            }
            return ""
        }

        fun fail(message: String) {
            synchronized(writeLock) {
                if (closed) return
                val err = JSONObject().put("error", JSONObject().put("message", message))
                writeRaw("data: $err\n\n")
                writeRaw("data: [DONE]\n\n")
                closed = true
            }
        }

        private fun computeDelta(previous: String, current: String): String {
            if (current.isEmpty() || current == previous) return ""
            if (previous.isEmpty()) return current
            if (current.startsWith(previous)) return current.substring(previous.length)
            return ""
        }

        private fun writeChunk(delta: JSONObject, finishReason: String?) {
            val choice = JSONObject()
                .put("index", 0)
                .put("delta", delta)
                .put("finish_reason", finishReason ?: JSONObject.NULL)
            val payload = JSONObject()
                .put("id", "chatcmpl-$requestId")
                .put("object", "chat.completion.chunk")
                .put("created", System.currentTimeMillis() / 1000L)
                .put("model", model)
                .put("choices", JSONArray().put(choice))
            writeRaw("data: $payload\n\n")
        }

        private fun writeRaw(text: String) {
            try {
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            } catch (_: Exception) {
                closed = true
                onAbort()
            }
        }
    }

    fun attach(activity: Activity) {
        synchronized(lock) {
            attachedActivity = activity
            appContext = activity.applicationContext
            if (!pluginsAttached) {
                aiStudioPlugin.attach(activity, activity.applicationContext) { event, data ->
                    handlePluginEvent("aistudio", event, data)
                }
                geminiWebPlugin.attach(activity, activity.applicationContext) { event, data ->
                    handlePluginEvent("gemini-web", event, data)
                }
                pluginsAttached = true
            } else {
                aiStudioPlugin.updateActivity(activity)
                geminiWebPlugin.updateActivity(activity)
            }
            ensureServerStarted()
        }
    }

    fun onPause() {
        if (pluginsAttached) {
            aiStudioPlugin.dispatchPause()
            geminiWebPlugin.dispatchPause()
        }
    }

    fun onStop() {
        if (pluginsAttached && isGenerating()) {
            aiStudioPlugin.dispatchPause()
            geminiWebPlugin.dispatchPause()
        }
    }

    fun onResume() {
        if (pluginsAttached) {
            aiStudioPlugin.dispatchResume()
            geminiWebPlugin.dispatchResume()
        }
    }

    fun onDestroy(activity: Activity) {
        synchronized(lock) {
            if (attachedActivity !== activity) return
            attachedActivity = null
            if (pluginsAttached) {
                aiStudioPlugin.dispatchDestroy()
                geminiWebPlugin.dispatchDestroy()
                pluginsAttached = false
            }
            try {
                serverSocket?.close()
            } catch (_: Exception) {
            }
            serverSocket = null
        }
    }

    private fun prefs(): SharedPreferences? {
        return appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun recordDiag(source: String, level: String, stage: String, message: String, reqId: String = "") {
        val ctx = appContext ?: return
        val mapped = when (level.lowercase(Locale.US)) {
            "error" -> "error"
            "warn", "warning" -> "warn"
            else -> "info"
        }
        val tag = if (source == "gemini-web") "Gemini Web" else "AI Studio"
        val reqPart = if (reqId.isNotBlank()) "[#${reqId.take(12)}]" else ""
        DiagnosticStore.record(ctx, mapped, source, "[$tag][$stage]$reqPart $message")
    }

    private fun handlePluginEvent(source: String, eventName: String, data: JSObject) {
        if (eventName == "diagnostic") {
            val stage = data.optString("stage", "NATIVE")
            val level = data.optString("level", "info")
            val reqId = data.optString("requestId", "")
            val msg = data.optString("message", "")
            val detailsObj = data.optJSONObject("details")
            val detailStr = if (detailsObj != null && detailsObj.length() > 0) {
                val parts = mutableListOf<String>()
                val keys = detailsObj.keys()
                var count = 0
                while (keys.hasNext() && count < 12) {
                    val k = keys.next()
                    val v = detailsObj.opt(k)
                    if (v != null && v !== JSONObject.NULL) {
                        parts.add("$k=$v")
                        count++
                    }
                }
                if (parts.isNotEmpty()) " | " + parts.joinToString(" ") else ""
            } else ""
            recordDiag(source, level, stage, msg + detailStr, reqId)
            return
        }
        if (eventName != "textProgress") return
        val reqId = data.optString("requestId", "")
        if (reqId.isEmpty()) return
        val session = activeStreams[reqId] ?: return
        val fullText = data.optString("text", "")
        val fullReasoning = data.optString("reasoning", "")
        streamWriteExecutor.execute {
            session.sendProgress(fullText, fullReasoning)
        }
    }

    private fun ensureServerStarted() {
        if (serverSocket != null && !serverSocket!!.isClosed) return
        try {
            val socket = ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            executor.execute {
                while (!socket.isClosed) {
                    try {
                        val client = socket.accept()
                        executor.execute { handleClient(client) }
                    } catch (_: IOException) {
                        if (socket.isClosed) break
                    }
                }
            }
            recordDiag("aistudio", "info", "BRIDGE_READY", "Local bridge listening on 127.0.0.1:$PORT")
        } catch (ex: Exception) {
            recordDiag("aistudio", "error", "BRIDGE_START_FAILED", ex.message ?: ex.javaClass.simpleName)
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 600_000
                val input = BufferedInputStream(client.getInputStream())
                val output = client.getOutputStream()
                val req = readHttpRequest(input) ?: return
                if (req.method == "OPTIONS") {
                    writeHttpJson(output, 204, "")
                    return
                }
                val path = req.path.substringBefore('?').replace(Regex("/+"), "/").trimEnd('/')
                when {
                    req.method == "GET" && path == "/aistudio/v1/models" -> {
                        writeHttpJson(output, 200, buildOpenAiModelsResponse(readAiStudioModels(), "default"))
                    }
                    req.method == "GET" && path == "/gemini-web/v1/models" -> {
                        val mode = getGeminiWebMode()
                        writeHttpJson(output, 200, buildOpenAiModelsResponse(readGeminiWebModels(mode), "auto"))
                    }
                    req.method == "POST" && path == "/aistudio/v1/chat/completions" -> {
                        handleChatCompletions(client, output, req.body, isGeminiWeb = false)
                    }
                    req.method == "POST" && path == "/gemini-web/v1/chat/completions" -> {
                        handleChatCompletions(client, output, req.body, isGeminiWeb = true)
                    }
                    req.method == "GET" && path == "/control/state" -> {
                        handleControlState(output)
                    }
                    req.method == "POST" && path.startsWith("/control/") -> {
                        handleControlPost(output, path, req.body)
                    }
                    else -> {
                        recordDiag("aistudio", "warn", "BRIDGE_404", "${req.method} $path")
                        writeHttpJson(
                            output,
                            404,
                            JSONObject().put("error", JSONObject().put("message", "Not found: $path")).toString()
                        )
                    }
                }
            } catch (ex: Exception) {
                recordDiag("aistudio", "error", "BRIDGE_HTTP_ERROR", ex.message ?: ex.javaClass.simpleName)
            }
        }
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    private fun readLineCrLf(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readHttpRequest(input: BufferedInputStream): HttpRequest? {
        val requestLine = readLineCrLf(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val method = parts[0].uppercase(Locale.US)
        val path = parts[1]
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLineCrLf(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                    line.substring(colon + 1).trim()
            }
        }
        val transferEncoding = headers["transfer-encoding"]?.lowercase(Locale.US) ?: ""
        val bodyBytes = if (transferEncoding.contains("chunked")) {
            readChunkedBody(input)
        } else {
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLength > 0) readFixedBytes(input, contentLength) else ByteArray(0)
        }
        return HttpRequest(method, path, headers, String(bodyBytes, StandardCharsets.UTF_8))
    }

    private fun readFixedBytes(input: BufferedInputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) buffer else buffer.copyOf(offset)
    }

    private fun readChunkedBody(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLineCrLf(input) ?: break
            val sizeHex = sizeLine.substringBefore(';').trim()
            val chunkSize = sizeHex.toIntOrNull(16) ?: break
            if (chunkSize == 0) {
                readLineCrLf(input)
                break
            }
            out.write(readFixedBytes(input, chunkSize))
            readLineCrLf(input)
        }
        return out.toByteArray()
    }

    private fun writeHttpJson(out: OutputStream, status: Int, body: String) {
        val statusText = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = StringBuilder()
            .append("HTTP/1.1 $status $statusText\r\n")
            .append("Content-Type: application/json; charset=utf-8\r\n")
            .append("Content-Length: ${bodyBytes.size}\r\n")
            .append("Access-Control-Allow-Origin: *\r\n")
            .append("Access-Control-Allow-Headers: *\r\n")
            .append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            .append("Connection: close\r\n\r\n")
        out.write(headers.toString().toByteArray(StandardCharsets.UTF_8))
        if (bodyBytes.isNotEmpty()) out.write(bodyBytes)
        out.flush()
    }

    private fun writeSseHeaders(out: OutputStream) {
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/event-stream; charset=utf-8\r\n" +
            "Cache-Control: no-cache\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Headers: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        out.flush()
    }

    private fun invokePlugin(plugin: Plugin, method: (PluginCall) -> Unit, args: JSONObject = JSONObject(), timeoutSec: Long = 600): JSObject {
        val future = CompletableFuture<JSObject>()
        val call = PluginCall(
            args,
            { res -> future.complete(res) },
            { err -> future.completeExceptionally(RuntimeException(err)) }
        )
        method(call)
        return future.get(timeoutSec, TimeUnit.SECONDS)
    }

    private fun flattenMessages(messages: JSONArray?): String {
        if (messages == null || messages.length() == 0) return ""
        val parts = mutableListOf<String>()
        for (i in 0 until messages.length()) {
            val msg = messages.optJSONObject(i) ?: continue
            val role = msg.optString("role", "user").trim()
            val text = extractContentText(msg.opt("content")).trim()
            if (text.isEmpty()) continue
            if (messages.length() == 1) {
                parts.add(text)
            } else {
                val label = when (role.lowercase(Locale.US)) {
                    "system" -> "[System]"
                    "assistant" -> "[Assistant]"
                    "user" -> "[User]"
                    else -> "[$role]"
                }
                parts.add("$label\n$text")
            }
        }
        return parts.joinToString("\n\n")
    }

    private fun extractContentText(content: Any?): String {
        if (content == null || content === JSONObject.NULL) return ""
        if (content is String) return content
        if (content is JSONArray) {
            val sb = StringBuilder()
            for (i in 0 until content.length()) {
                val item = content.opt(i)
                if (item is String) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(item)
                } else if (item is JSONObject) {
                    val text = item.optString("text", "")
                    if (text.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(text)
                    }
                }
            }
            return sb.toString()
        }
        return content.toString()
    }

    private fun handleChatCompletions(socket: Socket, output: OutputStream, body: String, isGeminiWeb: Boolean) {
        val json = try {
            JSONObject(if (body.isBlank()) "{}" else body)
        } catch (_: Exception) {
            writeHttpJson(output, 400, JSONObject().put("error", JSONObject().put("message", "Invalid JSON body")).toString())
            return
        }
        val prompt = flattenMessages(json.optJSONArray("messages"))
        if (prompt.isBlank()) {
            writeHttpJson(output, 400, JSONObject().put("error", JSONObject().put("message", "Empty prompt")).toString())
            return
        }
        val requestedModel = json.optString("model", if (isGeminiWeb) "auto" else "default").trim()
        val model = requestedModel.ifEmpty { if (isGeminiWeb) "auto" else "default" }
        val stream = json.optBoolean("stream", false)
        val requestId = UUID.randomUUID().toString()
        val args = JSONObject()
            .put("requestId", requestId)
            .put("prompt", prompt)
            .put("model", model)
        if (isGeminiWeb) {
            args.put("webMode", getGeminiWebMode())
            args.put("thinkingLevel", "default")
        } else {
            args.put("thinkingLevel", getAiStudioThinkingLevel(model))
        }

        val diagSource = if (isGeminiWeb) "gemini-web" else "aistudio"
        recordDiag(diagSource, "info", "BRIDGE_GEN_START", "model=$model stream=$stream promptChars=${prompt.length}", requestId)
        val plugin: Plugin = if (isGeminiWeb) geminiWebPlugin else aiStudioPlugin
        var streamSession: StreamSession? = null
        if (stream) {
            writeSseHeaders(output)
            streamSession = StreamSession(requestId, model, output, socket) {
                val cancelArgs = JSONObject().put("requestId", requestId)
                val noop = PluginCall(cancelArgs, {}, {})
                if (isGeminiWeb) geminiWebPlugin.cancel(noop) else aiStudioPlugin.cancel(noop)
            }
            activeStreams[requestId] = streamSession
        }

        if (activeGenerations.incrementAndGet() == 1) {
            appContext?.let { NodeService.setGenerationActive(it, true) }
        }
        try {
            val result = invokePlugin(
                plugin,
                { call -> if (isGeminiWeb) geminiWebPlugin.generate(call) else aiStudioPlugin.generate(call) },
                args,
                600
            )
            val text = result.optString("text", "")
            val reasoning = result.optString("reasoning", "")
            if (stream && streamSession != null) {
                streamSession.finish(text, reasoning)
            } else {
                val msg = JSONObject().put("role", "assistant").put("content", text)
                if (reasoning.isNotEmpty()) msg.put("reasoning_content", reasoning)
                val choice = JSONObject()
                    .put("index", 0)
                    .put("message", msg)
                    .put("finish_reason", "stop")
                val resp = JSONObject()
                    .put("id", "chatcmpl-$requestId")
                    .put("object", "chat.completion")
                    .put("created", System.currentTimeMillis() / 1000L)
                    .put("model", model)
                    .put("choices", JSONArray().put(choice))
                writeHttpJson(output, 200, resp.toString())
            }
        } catch (ex: Exception) {
            val errMsg = ex.cause?.message ?: ex.message ?: "Generation failed"
            recordDiag(diagSource, "error", "BRIDGE_GEN_ERROR", errMsg, requestId)
            if (stream && streamSession != null) {
                streamSession.fail(errMsg)
            } else {
                writeHttpJson(
                    output,
                    500,
                    JSONObject().put("error", JSONObject().put("message", errMsg)).toString()
                )
            }
        } finally {
            if (stream) activeStreams.remove(requestId)
            if (activeGenerations.decrementAndGet() <= 0) {
                activeGenerations.set(0)
                appContext?.let { NodeService.setGenerationActive(it, false) }
            }
        }
    }

    private fun handleControlState(output: OutputStream) {
        val aiVis = try {
            invokePlugin(aiStudioPlugin, { aiStudioPlugin.getVisibility(it) }, timeoutSec = 10).optBoolean("visible", false)
        } catch (_: Exception) {
            false
        }
        val gwVis = try {
            invokePlugin(geminiWebPlugin, { geminiWebPlugin.getVisibility(it) }, timeoutSec = 10).optBoolean("visible", false)
        } catch (_: Exception) {
            false
        }
        val mode = getGeminiWebMode()
        val state = JSONObject()
            .put("aistudio", JSONObject()
                .put("baseUrl", AISTUDIO_BASE_URL)
                .put("visible", aiVis)
                .put("models", readAiStudioModels())
                .put("thinkingMap", readAiStudioThinkingMap())
            )
            .put("gemini_web", JSONObject()
                .put("baseUrl", GEMINI_WEB_BASE_URL)
                .put("visible", gwVis)
                .put("webMode", mode)
                .put("modelsChat", readGeminiWebModels("chat"))
                .put("modelsTask", readGeminiWebModels("task"))
            )
        writeHttpJson(output, 200, state.toString())
    }

    private fun handleControlPost(output: OutputStream, path: String, body: String) {
        val json = try {
            JSONObject(if (body.isBlank()) "{}" else body)
        } catch (_: Exception) {
            JSONObject()
        }
        try {
            val result: JSONObject = when (path) {
                "/control/aistudio/open-session" -> {
                    invokePlugin(aiStudioPlugin, { aiStudioPlugin.openSession(it) }, json, 30)
                }
                "/control/aistudio/visibility" -> {
                    invokePlugin(aiStudioPlugin, { aiStudioPlugin.setVisibility(it) }, json, 30)
                }
                "/control/aistudio/list-models" -> {
                    val res = invokePlugin(aiStudioPlugin, { aiStudioPlugin.listModels(it) }, json, 90)
                    val models = res.optJSONArray("models") ?: JSONArray()
                    if (models.length() > 0) saveAiStudioModels(models)
                    res
                }
                "/control/aistudio/clear-models" -> {
                    saveAiStudioModels(JSONArray())
                    JSONObject().put("ok", true)
                }
                "/control/aistudio/list-thinking" -> {
                    val model = normalizeModelKey(json.optString("model", "default"))
                    val res = invokePlugin(aiStudioPlugin, { aiStudioPlugin.listThinkingLevels(it) }, JSONObject().put("model", model), 60)
                    val options = res.optJSONArray("options") ?: JSONArray()
                    saveAiStudioThinkingOptions(model, options)
                    res
                }
                "/control/aistudio/set-thinking" -> {
                    val model = normalizeModelKey(json.optString("model", "default"))
                    val level = json.optString("thinkingLevel", "default")
                    saveAiStudioThinkingLevel(model, level)
                    JSONObject().put("ok", true).put("model", model).put("thinkingLevel", level)
                }
                "/control/aistudio/clear-site" -> {
                    val res = invokePlugin(aiStudioPlugin, { aiStudioPlugin.clearSiteData(it) }, json, 30)
                    clearAllCachedWebCatalogs()
                    res
                }
                "/control/gemini-web/open-session" -> {
                    invokePlugin(geminiWebPlugin, { geminiWebPlugin.openSession(it) }, json, 30)
                }
                "/control/gemini-web/visibility" -> {
                    invokePlugin(geminiWebPlugin, { geminiWebPlugin.setVisibility(it) }, json, 30)
                }
                "/control/gemini-web/set-mode" -> {
                    val mode = if (json.optString("webMode", "chat") == "task") "task" else "chat"
                    prefs()?.edit()?.putString(KEY_GEMINI_WEB_MODE, mode)?.apply()
                    JSONObject().put("ok", true).put("webMode", mode)
                }
                "/control/gemini-web/list-models" -> {
                    val mode = if (json.optString("webMode", getGeminiWebMode()) == "task") "task" else "chat"
                    val req = JSONObject()
                        .put("requestId", UUID.randomUUID().toString())
                        .put("webMode", mode)
                    val res = invokePlugin(geminiWebPlugin, { geminiWebPlugin.listModels(it) }, req, 90)
                    val models = res.optJSONArray("models") ?: JSONArray()
                    if (models.length() > 0) saveGeminiWebModels(mode, models)
                    res
                }
                "/control/gemini-web/clear-models" -> {
                    val mode = if (json.optString("webMode", getGeminiWebMode()) == "task") "task" else "chat"
                    saveGeminiWebModels(mode, JSONArray())
                    JSONObject().put("ok", true)
                }
                "/control/gemini-web/clear-site" -> {
                    val res = invokePlugin(geminiWebPlugin, { geminiWebPlugin.clearSiteData(it) }, json, 30)
                    clearAllCachedWebCatalogs()
                    res
                }
                else -> {
                    writeHttpJson(output, 404, JSONObject().put("error", "Unknown control route").toString())
                    return
                }
            }
            writeHttpJson(output, 200, result.toString())
        } catch (ex: Exception) {
            val msg = ex.cause?.message ?: ex.message ?: "Control request failed"
            writeHttpJson(output, 500, JSONObject().put("error", msg).toString())
        }
    }

    private fun buildOpenAiModelsResponse(cached: JSONArray, defaultId: String): String {
        val data = JSONArray()
        val seen = HashSet<String>()
        data.put(JSONObject().put("id", defaultId).put("object", "model"))
        seen.add(defaultId)
        for (i in 0 until cached.length()) {
            val item = cached.opt(i)
            val id = when (item) {
                is JSONObject -> item.optString("id", "").trim()
                is String -> item.trim()
                else -> ""
            }
            if (id.isNotEmpty() && seen.add(id)) {
                data.put(JSONObject().put("id", id).put("object", "model"))
            }
        }
        return JSONObject().put("object", "list").put("data", data).toString()
    }

    private fun normalizeModelKey(model: String): String {
        val cleaned = model.trim().replaceFirst(Regex("^models/", RegexOption.IGNORE_CASE), "")
        return cleaned.ifEmpty { "default" }
    }

    private fun readAiStudioModels(): JSONArray {
        val raw = prefs()?.getString(KEY_AISTUDIO_MODELS, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun saveAiStudioModels(models: JSONArray) {
        prefs()?.edit()?.putString(KEY_AISTUDIO_MODELS, models.toString())?.apply()
    }

    private fun readAiStudioThinkingMap(): JSONObject {
        val raw = prefs()?.getString(KEY_AISTUDIO_THINKING, "{}") ?: "{}"
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    private fun getAiStudioThinkingLevel(model: String): String {
        val entry = readAiStudioThinkingMap().optJSONObject(normalizeModelKey(model))
        return entry?.optString("level", "default")?.ifBlank { "default" } ?: "default"
    }

    private fun saveAiStudioThinkingOptions(model: String, options: JSONArray) {
        val map = readAiStudioThinkingMap()
        val key = normalizeModelKey(model)
        val entry = map.optJSONObject(key) ?: JSONObject()
        entry.put("options", options)
        if (!entry.has("level")) entry.put("level", "default")
        map.put(key, entry)
        prefs()?.edit()?.putString(KEY_AISTUDIO_THINKING, map.toString())?.apply()
    }

    private fun saveAiStudioThinkingLevel(model: String, level: String) {
        val map = readAiStudioThinkingMap()
        val key = normalizeModelKey(model)
        val entry = map.optJSONObject(key) ?: JSONObject()
        entry.put("level", level.ifBlank { "default" })
        map.put(key, entry)
        prefs()?.edit()?.putString(KEY_AISTUDIO_THINKING, map.toString())?.apply()
    }

    private fun getGeminiWebMode(): String {
        return if (prefs()?.getString(KEY_GEMINI_WEB_MODE, "chat") == "task") "task" else "chat"
    }

    private fun readGeminiWebModels(mode: String): JSONArray {
        val key = if (mode == "task") KEY_GEMINI_WEB_MODELS_TASK else KEY_GEMINI_WEB_MODELS_CHAT
        val raw = prefs()?.getString(key, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun saveGeminiWebModels(mode: String, models: JSONArray) {
        val key = if (mode == "task") KEY_GEMINI_WEB_MODELS_TASK else KEY_GEMINI_WEB_MODELS_CHAT
        prefs()?.edit()?.putString(key, models.toString())?.apply()
    }

    private fun clearAllCachedWebCatalogs() {
        prefs()?.edit()
            ?.remove(KEY_AISTUDIO_MODELS)
            ?.remove(KEY_AISTUDIO_THINKING)
            ?.remove(KEY_GEMINI_WEB_MODELS_CHAT)
            ?.remove(KEY_GEMINI_WEB_MODELS_TASK)
            ?.apply()
    }
}
