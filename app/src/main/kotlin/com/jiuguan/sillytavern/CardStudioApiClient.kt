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
    val dataSize: Long,
    val dateLastChat: Long = 0L,
    val activeChat: String = ""
)

data class ChatSessionSummary(
    val fileName: String,
    val fileId: String,
    val lastMes: String,
    val lastMesDate: String,
    val chatItems: Int,
    val fileSize: String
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
    val creator: String = "",
    val characterVersion: String = "",
    val nickname: String = "",
    val fav: Boolean = false,
    val talkativeness: Double = 0.5,
    val depthPrompt: String = "",
    val depthPromptDepth: Int = 4,
    val depthPromptRole: String = "system",
    val tags: List<String> = emptyList(),
    val alternateGreetings: List<String> = emptyList(),
    val groupOnlyGreetings: List<String> = emptyList(),
    val worldName: String = "",
    val regexScripts: JSONArray = JSONArray(),
    val tavernHelperScripts: JSONArray = JSONArray(),
    val rawJson: JSONObject = JSONObject()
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
    val sticky: Int = 0,
    val cooldown: Int = 0,
    val delay: Int = 0,
    val selectiveLogic: Int = 0,
    val role: Int = 0,
    val excludeRecursion: Boolean = false,
    val preventRecursion: Boolean = false,
    val delayUntilRecursion: Boolean = false,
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
                    dataSize = obj.optLong("data_size", 0L),
                    dateLastChat = obj.optLong("date_last_chat", 0L),
                    activeChat = obj.optString("chat", "")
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
        val depthPromptObj = extensions.optJSONObject("depth_prompt") ?: JSONObject()
        val talkStr = extensions.optString("talkativeness", "").ifBlank { obj.optString("talkativeness", "0.5") }
        val talkVal = talkStr.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 0.5
        val isFav = extensions.optBoolean("fav", false) ||
            obj.optBoolean("fav", false) ||
            obj.optString("fav", "").equals("true", ignoreCase = true)
        val regexArr = extensions.optJSONArray("regex_scripts")?.let { JSONArray(it.toString()) } ?: JSONArray()
        val tavernArr = extensions.optJSONArray("TavernHelper_scripts")?.let { JSONArray(it.toString()) } ?: JSONArray()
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
            creatorNotes = data.optString("creator_notes", "").ifBlank { obj.optString("creatorcomment", "") },
            creator = data.optString("creator", ""),
            characterVersion = data.optString("character_version", ""),
            nickname = data.optString("nickname", ""),
            fav = isFav,
            talkativeness = talkVal,
            depthPrompt = depthPromptObj.optString("prompt", ""),
            depthPromptDepth = depthPromptObj.optInt("depth", 4),
            depthPromptRole = depthPromptObj.optString("role", "system").ifBlank { "system" },
            tags = jsonArrayToStringList(data.optJSONArray("tags") ?: obj.optJSONArray("tags")),
            alternateGreetings = jsonArrayToStringList(data.optJSONArray("alternate_greetings")),
            groupOnlyGreetings = jsonArrayToStringList(data.optJSONArray("group_only_greetings")),
            worldName = extensions.optString("world", ""),
            regexScripts = regexArr,
            tavernHelperScripts = tavernArr,
            rawJson = obj
        )
    }

    suspend fun saveCharacter(card: CharacterCardData): Unit = withContext(Dispatchers.IO) {
        val depthPromptObj = JSONObject()
            .put("prompt", card.depthPrompt)
            .put("depth", card.depthPromptDepth)
            .put("role", card.depthPromptRole)

        val extensionsObj = JSONObject()
            .put("world", card.worldName)
            .put("fav", card.fav)
            .put("talkativeness", card.talkativeness.toString())
            .put("depth_prompt", depthPromptObj)

        val origExt = card.rawJson.optJSONObject("data")?.optJSONObject("extensions")
        if (card.regexScripts.length() > 0 || origExt?.has("regex_scripts") == true) {
            extensionsObj.put("regex_scripts", card.regexScripts)
        }
        if (card.tavernHelperScripts.length() > 0 || origExt?.has("TavernHelper_scripts") == true) {
            extensionsObj.put("TavernHelper_scripts", card.tavernHelperScripts)
        }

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
            .put("creator", card.creator)
            .put("character_version", card.characterVersion)
            .put("nickname", card.nickname)
            .put("tags", JSONArray(card.tags))
            .put("alternate_greetings", JSONArray(card.alternateGreetings))
            .put("group_only_greetings", JSONArray(card.groupOnlyGreetings))
            .put("extensions", extensionsObj)

        val payload = JSONObject()
            .put("avatar", card.avatar)
            .put("name", card.name)
            .put("description", card.description)
            .put("personality", card.personality)
            .put("scenario", card.scenario)
            .put("first_mes", card.firstMes)
            .put("mes_example", card.mesExample)
            .put("creatorcomment", card.creatorNotes)
            .put("fav", card.fav)
            .put("talkativeness", card.talkativeness.toString())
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
            "creator" to card.creator,
            "character_version" to card.characterVersion,
            "talkativeness" to card.talkativeness.toString(),
            "fav" to card.fav.toString(),
            "depth_prompt_prompt" to card.depthPrompt,
            "depth_prompt_depth" to card.depthPromptDepth.toString(),
            "depth_prompt_role" to card.depthPromptRole,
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

    suspend fun getGlobalLorebooks(): Set<String> = withContext(Dispatchers.IO) {
        val raw = postJson("/api/settings/get")
        val outer = JSONObject(raw)
        val settingsStr = outer.optString("settings", "")
        if (settingsStr.isBlank()) return@withContext emptySet()
        val settingsObj = JSONObject(settingsStr)
        val wi = settingsObj.optJSONObject("world_info") ?: return@withContext emptySet()
        val arr = wi.optJSONArray("globalSelect") ?: return@withContext emptySet()
        jsonArrayToStringList(arr).toSet()
    }

    suspend fun setGlobalLorebook(bookName: String, enabled: Boolean): Set<String> = withContext(Dispatchers.IO) {
        val raw = postJson("/api/settings/get")
        val outer = JSONObject(raw)
        val settingsStr = outer.optString("settings", "{}")
        val settingsObj = if (settingsStr.isBlank()) JSONObject() else JSONObject(settingsStr)
        val wi = settingsObj.optJSONObject("world_info") ?: JSONObject().also {
            settingsObj.put("world_info", it)
        }
        val current = jsonArrayToStringList(wi.optJSONArray("globalSelect")).toMutableList()
        if (enabled) {
            if (bookName !in current) current.add(bookName)
        } else {
            current.removeAll { it == bookName }
        }
        wi.put("globalSelect", JSONArray(current))
        postJson("/api/settings/save", settingsObj)
        current.toSet()
    }


    suspend fun listCharacterChats(avatar: String): List<ChatSessionSummary> = withContext(Dispatchers.IO) {
        val raw = postJson(
            "/api/characters/chats",
            JSONObject()
                .put("avatar_url", avatar)
                .put("simple", false)
        )
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val items = ArrayList<ChatSessionSummary>()
        fun addObj(obj: JSONObject?) {
            if (obj == null) return
            val fileName = obj.optString("file_name", "").trim()
            if (fileName.isEmpty()) return
            val fileId = obj.optString("file_id", "").ifBlank { fileName.removeSuffix(".jsonl") }
            items.add(
                ChatSessionSummary(
                    fileName = fileName,
                    fileId = fileId,
                    lastMes = obj.optString("mes", ""),
                    lastMesDate = obj.optString("last_mes", ""),
                    chatItems = obj.optInt("chat_items", 0),
                    fileSize = obj.optString("file_size", "")
                )
            )
        }
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                addObj(arr.optJSONObject(i))
            }
        } else if (trimmed.startsWith("{")) {
            val obj = JSONObject(trimmed)
            if (obj.optBoolean("error", false)) return@withContext emptyList()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                addObj(obj.optJSONObject(key))
            }
        }
        items.sortWith(
            compareByDescending<ChatSessionSummary> { it.lastMesDate.toLongOrNull() ?: 0L }
                .thenByDescending { it.fileName }
        )
        items
    }

    suspend fun exportCharacterChat(avatar: String, fileName: String): String = withContext(Dispatchers.IO) {
        val raw = postJson(
            "/api/chats/export",
            JSONObject()
                .put("avatar_url", avatar)
                .put("is_group", false)
                .put("file", fileName)
                .put("format", "jsonl")
        )
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            val obj = JSONObject(trimmed)
            if (obj.has("result")) {
                return@withContext obj.optString("result", "")
            }
        }
        raw
    }

    suspend fun deleteCharacterChat(avatar: String, chatFileName: String): Unit = withContext(Dispatchers.IO) {
        val raw = postJson(
            "/api/chats/delete",
            JSONObject()
                .put("avatar_url", avatar)
                .put("chatfile", chatFileName)
        ).trim()
        if (raw.startsWith("{")) {
            val obj = JSONObject(raw)
            if (obj.optBoolean("error", false) || (obj.has("ok") && !obj.optBoolean("ok", true))) {
                throw IOException("Máy chủ không thể xóa tệp phiên trò chuyện.")
            }
        }
    }

    suspend fun importCharacterChat(
        contentResolver: ContentResolver,
        uri: Uri,
        fileName: String,
        avatar: String,
        characterName: String,
        userName: String = "User"
    ): String = withContext(Dispatchers.IO) {
        val ext = fileName.substringAfterLast('.', "jsonl").lowercase()
        val fileType = if (ext == "json") "json" else "jsonl"
        postMultipart(
            path = "/api/chats/import",
            fields = mapOf(
                "file_type" to fileType,
                "avatar_url" to avatar,
                "character_name" to characterName,
                "user_name" to userName
            ),
            fileField = "avatar",
            fileName = fileName,
            mimeType = "application/octet-stream",
            fileStreamOpener = { contentResolver.openInputStream(uri) }
        )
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
                sticky = item.optInt("sticky", 0),
                cooldown = item.optInt("cooldown", 0),
                delay = item.optInt("delay", 0),
                selectiveLogic = item.optInt("selectiveLogic", 0),
                role = item.optInt("role", 0),
                excludeRecursion = item.optBoolean("excludeRecursion", false),
                preventRecursion = item.optBoolean("preventRecursion", false),
                delayUntilRecursion = item.optBoolean("delayUntilRecursion", false),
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
            copy.put("sticky", entry.sticky)
            copy.put("cooldown", entry.cooldown)
            copy.put("delay", entry.delay)
            copy.put("selectiveLogic", entry.selectiveLogic)
            copy.put("role", entry.role)
            copy.put("excludeRecursion", entry.excludeRecursion)
            copy.put("preventRecursion", entry.preventRecursion)
            copy.put("delayUntilRecursion", entry.delayUntilRecursion)
            return copy
        }
    }
}
