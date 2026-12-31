package com.jiuguan.sillytavern

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

data class CharacterSummary(
    val avatar: String,
    val name: String,
    val tags: List<String>,
    val worldName: String,
    val chatSize: Int,
    val dataSize: Long
)

data class CharacterCardData(
    val avatar: String,
    val name: String,
    val description: String,
    val personality: String,
    val scenario: String,
    val firstMes: String,
    val mesExample: String,
    val systemPrompt: String,
    val postHistoryInstructions: String,
    val creatorNotes: String,
    val tags: List<String>,
    val alternateGreetings: List<String>,
    val worldName: String,
    val rawJson: JSONObject
)

data class LorebookSummary(
    val fileId: String,
    val name: String
)

data class LorebookEntry(
    val uid: String,
    val keys: List<String>,
    val secondaryKeys: List<String>,
    val comment: String,
    val content: String,
    val constant: Boolean,
    val disabled: Boolean,
    val selective: Boolean,
    val useRegex: Boolean,
    val order: Int,
    val position: Int,
    val depth: Int,
    val probability: Int,
    val rawJson: JSONObject
)

data class LorebookDocument(
    val name: String,
    val rawJson: JSONObject,
    val entries: List<LorebookEntry>
)

class CardStudioApiClient(private val rawBaseUrl: String) {

    private val baseUrl: String = rawBaseUrl.trimEnd('/')
    private var csrfToken: String? = null
    private val cookies = linkedMapOf<String, String>()

    @Synchronized
    private fun updateCookies(conn: HttpURLConnection) {
        val headerFields = conn.headerFields ?: return
        val setCookies = headerFields["Set-Cookie"] ?: headerFields["set-cookie"] ?: return
        for (raw in setCookies) {
            val pair = raw.substringBefore(';').trim()
            val idx = pair.indexOf('=')
            if (idx > 0) {
                cookies[pair.substring(0, idx).trim()] = pair.substring(idx + 1).trim()
            }
        }
    }

    @Synchronized
    private fun cookieHeader(): String? {
        if (cookies.isEmpty()) return null
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun fetchCsrfToken(forceRefresh: Boolean = false): String {
        if (!forceRefresh && !csrfToken.isNullOrBlank()) {
            return csrfToken!!
        }
        val conn = (URL("$baseUrl/csrf-token").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 10000
            cookieHeader()?.let { setRequestProperty("Cookie", it) }
        }
        try {
            val code = conn.responseCode
            updateCookies(conn)
            val body = readStream(conn, code in 200..299)
            if (code !in 200..299) {
                throw IOException("CSRF HTTP $code")
            }
            val token = JSONObject(body).optString("token", "")
            csrfToken = token
            return token
        } finally {
            conn.disconnect()
        }
    }

    private fun readStream(conn: HttpURLConnection, ok: Boolean): String {
        val stream = if (ok) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
    }

    private fun postJson(path: String, payload: JSONObject = JSONObject(), retryAuth: Boolean = true): String {
        val token = fetchCsrfToken(forceRefresh = false)
        val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            if (token.isNotBlank()) {
                setRequestProperty("X-CSRF-Token", token)
            }
            cookieHeader()?.let { setRequestProperty("Cookie", it) }
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            updateCookies(conn)
            if (code == 403 && retryAuth) {
                conn.disconnect()
                fetchCsrfToken(forceRefresh = true)
                return postJson(path, payload, retryAuth = false)
            }
            val body = readStream(conn, code in 200..299)
            if (code !in 200..299) {
                throw IOException("HTTP $code: ${body.take(240)}")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun postMultipart(
        path: String,
        fields: Map<String, String>,
        fileField: String? = null,
        fileName: String? = null,
        mimeType: String = "application/octet-stream",
        fileStreamOpener: (() -> java.io.InputStream?)? = null,
        retryAuth: Boolean = true
    ): String {
        val token = fetchCsrfToken(forceRefresh = false)
        val boundary = "----STCardStudio${UUID.randomUUID().toString().replace("-", "")}"
        val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 180000
            doOutput = true
            setChunkedStreamingMode(65536)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            if (token.isNotBlank()) {
                setRequestProperty("X-CSRF-Token", token)
            }
            cookieHeader()?.let { setRequestProperty("Cookie", it) }
        }
        try {
            BufferedOutputStream(conn.outputStream, 65536).use { out ->
                fun writeStr(s: String) {
                    out.write(s.toByteArray(StandardCharsets.UTF_8))
                }
                for ((k, v) in fields) {
                    writeStr("--$boundary\r\n")
                    writeStr("Content-Disposition: form-data; name=\"$k\"\r\n\r\n")
                    writeStr(v)
                    writeStr("\r\n")
                }
                if (fileField != null && fileName != null && fileStreamOpener != null) {
                    val safeName = fileName.replace("\"", "_")
                    writeStr("--$boundary\r\n")
                    writeStr("Content-Disposition: form-data; name=\"$fileField\"; filename=\"$safeName\"\r\n")
                    writeStr("Content-Type: $mimeType\r\n\r\n")
                    val input = fileStreamOpener() ?: throw IOException("Không thể mở tệp đã chọn")
                    BufferedInputStream(input, 65536).use { bis ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = bis.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                        }
                    }
                    writeStr("\r\n")
                }
                writeStr("--$boundary--\r\n")
                out.flush()
            }
            val code = conn.responseCode
            updateCookies(conn)
            if (code == 403 && retryAuth) {
                conn.disconnect()
                fetchCsrfToken(forceRefresh = true)
                return postMultipart(path, fields, fileField, fileName, mimeType, fileStreamOpener, retryAuth = false)
            }
            val body = readStream(conn, code in 200..299)
            if (code !in 200..299) {
                throw IOException("HTTP $code: ${body.take(240)}")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    suspend fun listCharacters(): List<CharacterSummary> = withContext(Dispatchers.IO) {
        val raw = postJson("/api/characters/all")
        val arr = JSONArray(raw)
        val result = ArrayList<CharacterSummary>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val avatar = obj.optString("avatar", "")
            if (avatar.isBlank()) continue
            val data = obj.optJSONObject("data")
            val name = obj.optString("name").ifBlank { data?.optString("name") ?: avatar.removeSuffix(".png") }
            val tags = jsonArrayToStringList(data?.optJSONArray("tags") ?: obj.optJSONArray("tags"))
            val worldName = data?.optJSONObject("extensions")?.optString("world", "") ?: ""
            result.add(
                CharacterSummary(
                    avatar = avatar,
                    name = name,
                    tags = tags,
                    worldName = worldName,
                    chatSize = obj.optInt("chat_size", 0),
                    dataSize = obj.optLong("data_size", 0L)
                )
            )
        }
        result.sortBy { it.name.lowercase() }
        result
    }

    suspend fun getCharacter(avatar: String): CharacterCardData = withContext(Dispatchers.IO) {
        val raw = postJson("/api/characters/get", JSONObject().put("avatar_url", avatar))
        val obj = JSONObject(raw)
        val data = obj.optJSONObject("data") ?: JSONObject()
        val extensions = data.optJSONObject("extensions") ?: JSONObject()
        CharacterCardData(
            avatar = obj.optString("avatar", avatar),
            name = data.optString("name").ifBlank { obj.optString("name", avatar.removeSuffix(".png")) },
            description = data.optString("description").ifBlank { obj.optString("description", "") },
            personality = data.optString("personality").ifBlank { obj.optString("personality", "") },
            scenario = data.optString("scenario").ifBlank { obj.optString("scenario", "") },
            firstMes = data.optString("first_mes").ifBlank { obj.optString("first_mes", "") },
            mesExample = data.optString("mes_example").ifBlank { obj.optString("mes_example", "") },
            systemPrompt = data.optString("system_prompt", ""),
            postHistoryInstructions = data.optString("post_history_instructions", ""),
            creatorNotes = data.optString("creator_notes", ""),
            tags = jsonArrayToStringList(data.optJSONArray("tags") ?: obj.optJSONArray("tags")),
            alternateGreetings = jsonArrayToStringList(data.optJSONArray("alternate_greetings")),
            worldName = extensions.optString("world", ""),
            rawJson = obj
        )
    }

    suspend fun saveCharacter(card: CharacterCardData): Unit = withContext(Dispatchers.IO) {
        val dataObj = JSONObject()
            .put("name", card.name)
            .put("description", card.description)
            .put("personality", card.personality)
            .put("scenario", card.scenario)
            .put("first_mes", card.firstMes)
            .put("mes_example", card.mesExample)
            .put("system_prompt", card.systemPrompt)
            .put("post_history_instructions", card.postHistoryInstructions)
            .put("creator_notes", card.creatorNotes)
            .put("tags", JSONArray(card.tags))
            .put("alternate_greetings", JSONArray(card.alternateGreetings))
            .put("extensions", JSONObject().put("world", card.worldName))

        val payload = JSONObject()
            .put("avatar", card.avatar)
            .put("name", card.name)
            .put("description", card.description)
            .put("personality", card.personality)
            .put("scenario", card.scenario)
            .put("first_mes", card.firstMes)
            .put("mes_example", card.mesExample)
            .put("tags", JSONArray(card.tags))
            .put("data", dataObj)

        postJson("/api/characters/merge-attributes", payload)
    }

    suspend fun createCharacter(card: CharacterCardData): String = withContext(Dispatchers.IO) {
        val fields = linkedMapOf(
            "ch_name" to card.name,
            "description" to card.description,
            "personality" to card.personality,
            "scenario" to card.scenario,
            "first_mes" to card.firstMes,
            "mes_example" to card.mesExample,
            "system_prompt" to card.systemPrompt,
            "post_history_instructions" to card.postHistoryInstructions,
            "creator_notes" to card.creatorNotes,
            "tags" to card.tags.joinToString(", "),
            "world" to card.worldName
        )
        postMultipart("/api/characters/create", fields).trim().trim('"')
    }

    suspend fun importCharacter(
        contentResolver: ContentResolver,
        uri: Uri,
        fileName: String,
        fileType: String
    ): String = withContext(Dispatchers.IO) {
        val raw = postMultipart(
            path = "/api/characters/import",
            fields = mapOf("file_type" to fileType),
            fileField = "avatar",
            fileName = fileName,
            mimeType = "application/octet-stream",
            fileStreamOpener = { contentResolver.openInputStream(uri) }
        )
        val obj = JSONObject(raw)
        if (obj.optBoolean("error", false)) {
            throw IOException("SillyTavern không thể nhập thẻ nhân vật này")
        }
        obj.optString("file_name", "")
    }

    suspend fun importCharacterJsonText(jsonText: String, fileName: String = "imported.json"): String = withContext(Dispatchers.IO) {
        JSONObject(jsonText)
        val bytes = jsonText.toByteArray(StandardCharsets.UTF_8)
        val raw = postMultipart(
            path = "/api/characters/import",
            fields = mapOf("file_type" to "json"),
            fileField = "avatar",
            fileName = if (fileName.endsWith(".json")) fileName else "$fileName.json",
            mimeType = "application/json",
            fileStreamOpener = { ByteArrayInputStream(bytes) }
        )
        val obj = JSONObject(raw)
        if (obj.optBoolean("error", false)) {
            throw IOException("SillyTavern không thể nhập JSON nhân vật này")
        }
        obj.optString("file_name", "")
    }

    suspend fun deleteCharacter(avatar: String, deleteChats: Boolean = false): Unit = withContext(Dispatchers.IO) {
        postJson(
            "/api/characters/delete",
            JSONObject()
                .put("avatar_url", avatar)
                .put("delete_chats", deleteChats)
        )
    }

    suspend fun listLorebooks(): List<LorebookSummary> = withContext(Dispatchers.IO) {
        val raw = postJson("/api/worldinfo/list")
        val arr = JSONArray(raw)
        val result = ArrayList<LorebookSummary>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val fileId = obj.optString("file_id", "")
            val name = obj.optString("name", fileId).ifBlank { fileId }
            if (fileId.isNotBlank()) {
                result.add(LorebookSummary(fileId = fileId, name = name))
            }
        }
        result.sortBy { it.name.lowercase() }
        result
    }

    suspend fun getLorebook(fileId: String): LorebookDocument = withContext(Dispatchers.IO) {
        val raw = postJson("/api/worldinfo/get", JSONObject().put("name", fileId))
        val obj = if (raw.isBlank()) JSONObject().put("entries", JSONObject()) else JSONObject(raw)
        val entriesObj = obj.optJSONObject("entries") ?: JSONObject()
        val list = ArrayList<LorebookEntry>()
        val keysIter = entriesObj.keys()
        while (keysIter.hasNext()) {
            val uid = keysIter.next()
            val item = entriesObj.optJSONObject(uid) ?: continue
            list.add(parseLorebookEntry(uid, item))
        }
        list.sortWith(compareBy<LorebookEntry> { it.order }.thenBy { it.uid.toIntOrNull() ?: Int.MAX_VALUE })
        LorebookDocument(name = fileId, rawJson = obj, entries = list)
    }

    suspend fun saveLorebook(fileId: String, docRawJson: JSONObject): Unit = withContext(Dispatchers.IO) {
        postJson(
            "/api/worldinfo/edit",
            JSONObject()
                .put("name", fileId)
                .put("data", docRawJson)
        )
    }

    suspend fun createEmptyLorebook(fileId: String): Unit = withContext(Dispatchers.IO) {
        val data = JSONObject().put("entries", JSONObject())
        saveLorebook(fileId, data)
    }

    suspend fun deleteLorebook(fileId: String): Unit = withContext(Dispatchers.IO) {
        postJson("/api/worldinfo/delete", JSONObject().put("name", fileId))
    }

    suspend fun importLorebook(
        contentResolver: ContentResolver,
        uri: Uri,
        fileName: String
    ): String = withContext(Dispatchers.IO) {
        val raw = postMultipart(
            path = "/api/worldinfo/import",
            fields = emptyMap(),
            fileField = "avatar",
            fileName = fileName,
            mimeType = "application/json",
            fileStreamOpener = { contentResolver.openInputStream(uri) }
        )
        JSONObject(raw).optString("name", fileName.substringBeforeLast('.'))
    }

    suspend fun importLorebookJsonText(name: String, jsonText: String): String = withContext(Dispatchers.IO) {
        JSONObject(jsonText)
        val safeFile = if (name.endsWith(".json")) name else "$name.json"
        val bytes = jsonText.toByteArray(StandardCharsets.UTF_8)
        val raw = postMultipart(
            path = "/api/worldinfo/import",
            fields = emptyMap(),
            fileField = "avatar",
            fileName = safeFile,
            mimeType = "application/json",
            fileStreamOpener = { ByteArrayInputStream(bytes) }
        )
        JSONObject(raw).optString("name", name.removeSuffix(".json"))
    }

    companion object {
        fun jsonArrayToStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) out.add(item)
            }
            return out
        }

        fun parseLorebookEntry(uid: String, item: JSONObject): LorebookEntry {
            return LorebookEntry(
                uid = uid,
                keys = jsonArrayToStringList(item.optJSONArray("key")),
                secondaryKeys = jsonArrayToStringList(item.optJSONArray("keysecondary")),
                comment = item.optString("comment", ""),
                content = item.optString("content", ""),
                constant = item.optBoolean("constant", false),
                disabled = item.optBoolean("disable", false),
                selective = item.optBoolean("selective", true),
                useRegex = item.optBoolean("use_regex", false),
                order = item.optInt("order", 100),
                position = item.optInt("position", 0),
                depth = item.optInt("depth", 4),
                probability = item.optInt("probability", 100),
                rawJson = item
            )
        }

        fun entryToJson(entry: LorebookEntry): JSONObject {
            val copy = JSONObject(entry.rawJson.toString())
            val numericUid = entry.uid.toIntOrNull()
            if (numericUid != null) {
                copy.put("uid", numericUid)
            } else {
                copy.put("uid", entry.uid)
            }
            copy.put("key", JSONArray(entry.keys))
            copy.put("keysecondary", JSONArray(entry.secondaryKeys))
            copy.put("comment", entry.comment)
            copy.put("content", entry.content)
            copy.put("constant", entry.constant)
            copy.put("disable", entry.disabled)
            copy.put("selective", entry.selective)
            copy.put("use_regex", entry.useRegex)
            copy.put("order", entry.order)
            copy.put("position", entry.position)
            copy.put("depth", entry.depth)
            copy.put("probability", entry.probability)
            return copy
        }
    }
}
