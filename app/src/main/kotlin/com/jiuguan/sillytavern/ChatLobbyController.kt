package com.jiuguan.sillytavern

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ChatLobbyController(
    private val context: Context,
    private val root: View,
    private val api: CardStudioApiClient,
    private val scope: CoroutineScope,
    private val onRequestImportChat: () -> Unit,
    private val onOpenChat: (avatar: String, name: String, chatFileName: String?, startNew: Boolean, greetingIndex: Int) -> Unit,
    private val onChatDeleted: (avatar: String, deletedFileName: String?) -> Unit = { _, _ -> }
) {

    private data class CharacterLobbySession(
        val character: CharacterSummary,
        val chats: List<ChatSessionSummary>
    ) {
        val latestChat: ChatSessionSummary? get() = chats.firstOrNull()
    }

    private sealed class LobbyRow {
        data class SectionHeader(val title: String) : LobbyRow()
        data class SessionItem(val session: CharacterLobbySession) : LobbyRow()
        data class NewCharacterItem(val character: CharacterSummary) : LobbyRow()
        data class InfoNote(val text: String) : LobbyRow()
    }

    private val heading: TextView = root.findViewById(R.id.lobby_screen_heading)
    private val btnRefresh: Button = root.findViewById(R.id.btn_lobby_refresh)
    private val btnImport: Button = root.findViewById(R.id.btn_lobby_import)
    private val loadingBar: ProgressBar = root.findViewById(R.id.lobby_loading)
    private val emptyState: TextView = root.findViewById(R.id.lobby_empty_state)
    private val recycler: RecyclerView = root.findViewById(R.id.lobby_recycler)

    private var loadedOnce = false
    private var allCharacters: List<CharacterSummary> = emptyList()
    private var pendingImportCharacter: CharacterSummary? = null

    private val adapter = LobbyAdapter(
        onTapSession = { session ->
            if (session.chats.size > 1) {
                showChatHistoryPicker(session)
            } else {
                onOpenChat(session.character.avatar, session.character.name, session.latestChat?.fileName, false, -1)
            }
        },
        onLongPressSession = { session -> showSessionActions(session) },
        onTapNewCharacter = { character -> openNewAdventureWithGreetingCheck(character, startNew = false) },
        onLongPressNewCharacter = { character -> showNewCharacterActions(character) }
    )

    init {
        ViewCompat.setAccessibilityHeading(heading, true)
        recycler.layoutManager = LinearLayoutManager(context)
        recycler.adapter = adapter

        btnRefresh.setOnClickListener { reloadLobby() }
        btnImport.setOnClickListener { promptImportTargetCharacter() }
    }

    fun ensureLoaded() {
        if (!loadedOnce) {
            reloadLobby()
        }
    }

    fun reloadLobby() {
        scope.launch {
            loadingBar.visibility = View.VISIBLE
            try {
                val characters = api.listCharacters()
                allCharacters = characters
                loadedOnce = true

                if (characters.isEmpty()) {
                    adapter.submitList(emptyList())
                    emptyState.visibility = View.VISIBLE
                    return@launch
                }

                val sessionsWithChats = coroutineScope {
                    characters.map { ch ->
                        async {
                            val chats = try {
                                api.listCharacterChats(ch.avatar)
                            } catch (_: Exception) {
                                emptyList()
                            }
                            CharacterLobbySession(ch, chats)
                        }
                    }.awaitAll()
                }

                val activeSessions = sessionsWithChats
                    .filter { it.chats.isNotEmpty() }
                    .sortedWith(
                        compareByDescending<CharacterLobbySession> { it.character.dateLastChat }
                            .thenBy { it.character.name.lowercase() }
                    )

                val availableCharacters = sessionsWithChats
                    .filter { it.chats.isEmpty() }
                    .map { it.character }
                    .sortedBy { it.name.lowercase() }

                val rows = ArrayList<LobbyRow>()
                if (activeSessions.isNotEmpty()) {
                    rows.add(LobbyRow.SectionHeader("Tiếp tục nhân vật (${activeSessions.size})"))
                    activeSessions.forEach { rows.add(LobbyRow.SessionItem(it)) }
                }

                if (availableCharacters.isNotEmpty()) {
                    rows.add(LobbyRow.SectionHeader("Bắt đầu cuộc phiêu lưu mới (${availableCharacters.size})"))
                    availableCharacters.forEach { rows.add(LobbyRow.NewCharacterItem(it)) }
                } else if (activeSessions.isNotEmpty()) {
                    rows.add(LobbyRow.InfoNote("Tất cả nhân vật đều đã có lịch sử trò chuyện. Nhấn giữ vào một nhân vật ở trên để tạo cuộc trò chuyện mới hoặc chọn phiên khác."))
                }

                emptyState.visibility = View.GONE
                adapter.submitList(rows)
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể tải sảnh trò chuyện: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                loadingBar.visibility = View.GONE
            }
        }
    }

    private fun showSessionActions(session: CharacterLobbySession) {
        val ch = session.character
        val latest = session.latestChat
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items.add("Tiếp tục cuộc trò chuyện gần nhất" to {
            onOpenChat(ch.avatar, ch.name, null, false, -1)
        })
        if (session.chats.size > 1) {
            items.add("Chọn phiên trò chuyện khác (${session.chats.size} phiên)" to {
                showChatHistoryPicker(session)
            })
        } else if (latest != null) {
            items.add("Xem thông tin phiên hiện tại" to {
                showChatHistoryPicker(session)
            })
        }
        items.add("Bắt đầu cuộc trò chuyện mới" to {
            openNewAdventureWithGreetingCheck(ch, startNew = true)
        })
        if (latest != null) {
            items.add("Xuất bản ghi trò chuyện (.jsonl)" to {
                promptExportChat(ch, latest)
            })
            if (session.chats.size > 1) {
                items.add("Xóa phiên trò chuyện (${session.chats.size} phiên)" to {
                    showDeleteSessionsPicker(session)
                })
            } else {
                items.add("Xóa cuộc trò chuyện" to {
                    confirmDeleteChat(ch, latest)
                })
            }
        }

        AlertDialog.Builder(context)
            .setTitle(ch.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which ->
                items.getOrNull(which)?.second?.invoke()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showChatHistoryPicker(session: CharacterLobbySession) {
        val ch = session.character
        val labels = session.chats.mapIndexed { idx, chat ->
            val preview = cleanPreviewText(chat.lastMes).take(70)
            val metaParts = buildList {
                if (chat.lastMesDate.isNotBlank()) add(chat.lastMesDate)
                if (chat.chatItems > 0) add("${chat.chatItems} tin nhắn")
            }.joinToString(" · ")
            val header = "Phiên ${idx + 1} · ${chat.fileId}"
            buildString {
                append(header)
                if (metaParts.isNotBlank()) append("\n").append(metaParts)
                if (preview.isNotBlank()) append("\n").append(preview)
            }
        }.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("Lịch sử của ${ch.name}")
            .setItems(labels) { _, which ->
                val chosen = session.chats.getOrNull(which) ?: return@setItems
                onOpenChat(ch.avatar, ch.name, chosen.fileName, false, -1)
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showNewCharacterActions(character: CharacterSummary) {
        val options = arrayOf(
            "Bắt đầu với lời chào mặc định",
            "Chọn lời chào mở đầu"
        )
        AlertDialog.Builder(context)
            .setTitle(character.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> onOpenChat(character.avatar, character.name, null, false, 0)
                    1 -> openNewAdventureWithGreetingCheck(character, startNew = false, forceDialog = true)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun openNewAdventureWithGreetingCheck(
        character: CharacterSummary,
        startNew: Boolean,
        forceDialog: Boolean = false
    ) {
        scope.launch {
            loadingBar.visibility = View.VISIBLE
            try {
                val card = api.getCharacter(character.avatar)
                val greetings = buildList {
                    add(card.firstMes)
                    addAll(card.alternateGreetings)
                }
                if (card.alternateGreetings.isEmpty() && !forceDialog) {
                    onOpenChat(character.avatar, character.name, null, startNew, 0)
                    return@launch
                }
                val labels = greetings.mapIndexed { idx, text ->
                    val title = if (idx == 0) "Lời chào mặc định" else "Lời chào thay thế #$idx"
                    val preview = cleanPreviewText(text).take(120).ifBlank { "(Trống)" }
                    "$title\n$preview"
                }.toTypedArray()

                AlertDialog.Builder(context)
                    .setTitle("Chọn lời chào · ${character.name}")
                    .setItems(labels) { _, which ->
                        onOpenChat(character.avatar, character.name, null, startNew, which)
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            } catch (_: Exception) {
                onOpenChat(character.avatar, character.name, null, startNew, 0)
            } finally {
                loadingBar.visibility = View.GONE
            }
        }
    }

    private fun promptExportChat(character: CharacterSummary, chat: ChatSessionSummary) {
        val defaultName = sanitizeFileName("${character.name}_${chat.fileId}").ifBlank { "chat_export" }
        val input = EditText(context).apply {
            setText(defaultName)
            hint = "Tên tệp (không cần .jsonl)"
            setTextColor(context.getColor(R.color.cs_text_primary))
            setHintTextColor(context.getColor(R.color.cs_text_secondary))
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(context)
            .setTitle("Xuất bản ghi trò chuyện")
            .setView(box)
            .setPositiveButton("Xuất") { _, _ ->
                val rawName = input.text?.toString()?.trim().orEmpty().ifBlank { defaultName }
                val finalName = sanitizeFileName(rawName.removeSuffix(".jsonl")).ifBlank { defaultName } + ".jsonl"
                scope.launch {
                    loadingBar.visibility = View.VISIBLE
                    try {
                        val content = api.exportCharacterChat(character.avatar, chat.fileName)
                        val outFile = withContext(Dispatchers.IO) {
                            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                            if (!dir.exists()) dir.mkdirs()
                            val target = File(dir, finalName)
                            target.writeText(content, Charsets.UTF_8)
                            target
                        }
                        Toast.makeText(context, "Đã xuất: ${outFile.name}", Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi xuất bản ghi: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        loadingBar.visibility = View.GONE
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun confirmDeleteChat(character: CharacterSummary, chat: ChatSessionSummary) {
        AlertDialog.Builder(context)
            .setTitle("Xóa cuộc trò chuyện")
            .setMessage("Xóa phiên \"${chat.fileId}\" của ${character.name}? Hành động này không thể hoàn tác.")
            .setPositiveButton("Xóa") { _, _ ->
                scope.launch {
                    loadingBar.visibility = View.VISIBLE
                    try {
                        onChatDeleted(character.avatar, chat.fileName)
                        delay(350)
                        api.deleteCharacterChat(character.avatar, chat.fileName)
                        var remaining = api.listCharacterChats(character.avatar)
                        if (remaining.any { it.fileName == chat.fileName || it.fileId == chat.fileId }) {
                            onChatDeleted(character.avatar, chat.fileName)
                            delay(400)
                            api.deleteCharacterChat(character.avatar, chat.fileName)
                            remaining = api.listCharacterChats(character.avatar)
                        }
                        if (remaining.any { it.fileName == chat.fileName || it.fileId == chat.fileId }) {
                            Toast.makeText(context, "Không thể xóa phiên vì tệp vẫn tồn tại trên máy chủ.", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, "Đã xóa phiên trò chuyện.", Toast.LENGTH_SHORT).show()
                        }
                        reloadLobby()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi xóa phiên: ${e.message}", Toast.LENGTH_LONG).show()
                        loadingBar.visibility = View.GONE
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showDeleteSessionsPicker(session: CharacterLobbySession) {
        val ch = session.character
        val chats = session.chats
        val labels = chats.mapIndexed { idx, chat ->
            val metaParts = buildList {
                if (chat.lastMesDate.isNotBlank()) add(chat.lastMesDate)
                if (chat.chatItems > 0) add("${chat.chatItems} tin nhắn")
            }.joinToString(" · ")
            val preview = cleanPreviewText(chat.lastMes).take(60)
            buildString {
                append("Phiên ${idx + 1} · ${chat.fileId}")
                if (metaParts.isNotBlank()) append("\n").append(metaParts)
                if (preview.isNotBlank()) append("\n").append(preview)
            }
        }.toTypedArray()
        val checked = BooleanArray(chats.size) { false }

        AlertDialog.Builder(context)
            .setTitle("Chọn phiên để xóa · ${ch.name}")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Xóa đã chọn") { _, _ ->
                val selected = chats.filterIndexed { index, _ -> checked[index] }
                if (selected.isEmpty()) {
                    Toast.makeText(context, "Chưa chọn phiên nào để xóa.", Toast.LENGTH_SHORT).show()
                } else if (selected.size == 1) {
                    confirmDeleteChat(ch, selected.first())
                } else {
                    confirmDeleteSelectedChats(ch, selected)
                }
            }
            .setNeutralButton("Xóa tất cả") { _, _ ->
                confirmDeleteAllChats(ch, chats)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun confirmDeleteSelectedChats(character: CharacterSummary, selectedChats: List<ChatSessionSummary>) {
        AlertDialog.Builder(context)
            .setTitle("Xóa ${selectedChats.size} phiên đã chọn")
            .setMessage("Xóa ${selectedChats.size} phiên trò chuyện đã chọn của ${character.name}? Hành động này không thể hoàn tác.")
            .setPositiveButton("Xóa") { _, _ ->
                scope.launch {
                    loadingBar.visibility = View.VISIBLE
                    try {
                        for (chat in selectedChats) {
                            onChatDeleted(character.avatar, chat.fileName)
                        }
                        delay(350)
                        for (chat in selectedChats) {
                            api.deleteCharacterChat(character.avatar, chat.fileName)
                        }
                        val targetKeys = selectedChats.flatMap { listOf(it.fileName, it.fileId) }.toSet()
                        var remaining = api.listCharacterChats(character.avatar)
                            .filter { it.fileName in targetKeys || it.fileId in targetKeys }
                        if (remaining.isNotEmpty()) {
                            for (chat in remaining) {
                                onChatDeleted(character.avatar, chat.fileName)
                            }
                            delay(400)
                            for (chat in remaining) {
                                api.deleteCharacterChat(character.avatar, chat.fileName)
                            }
                            remaining = api.listCharacterChats(character.avatar)
                                .filter { it.fileName in targetKeys || it.fileId in targetKeys }
                        }
                        val deletedCount = selectedChats.size - remaining.size
                        if (remaining.isNotEmpty()) {
                            Toast.makeText(context, "Đã xóa $deletedCount/${selectedChats.size} phiên; ${remaining.size} phiên vẫn còn trên máy chủ.", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, "Đã xóa ${selectedChats.size} phiên trò chuyện.", Toast.LENGTH_SHORT).show()
                        }
                        reloadLobby()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi xóa phiên: ${e.message}", Toast.LENGTH_LONG).show()
                        loadingBar.visibility = View.GONE
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun confirmDeleteAllChats(character: CharacterSummary, chats: List<ChatSessionSummary>) {
        AlertDialog.Builder(context)
            .setTitle("Xóa tất cả cuộc trò chuyện")
            .setMessage("Xóa toàn bộ ${chats.size} phiên trò chuyện của ${character.name}? Hành động này không thể hoàn tác.")
            .setPositiveButton("Xóa tất cả") { _, _ ->
                scope.launch {
                    loadingBar.visibility = View.VISIBLE
                    try {
                        onChatDeleted(character.avatar, null)
                        delay(350)
                        for (chat in chats) {
                            api.deleteCharacterChat(character.avatar, chat.fileName)
                        }
                        val remaining = api.listCharacterChats(character.avatar)
                        if (remaining.isNotEmpty()) {
                            onChatDeleted(character.avatar, null)
                            delay(400)
                            for (chat in remaining) {
                                api.deleteCharacterChat(character.avatar, chat.fileName)
                            }
                        }
                        Toast.makeText(context, "Đã xóa toàn bộ ${chats.size} phiên trò chuyện.", Toast.LENGTH_SHORT).show()
                        reloadLobby()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi xóa phiên: ${e.message}", Toast.LENGTH_LONG).show()
                        loadingBar.visibility = View.GONE
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun promptImportTargetCharacter() {
        if (allCharacters.isEmpty()) {
            Toast.makeText(context, "Cần có ít nhất một nhân vật trước khi nhập lịch sử trò chuyện.", Toast.LENGTH_LONG).show()
            return
        }
        if (allCharacters.size == 1) {
            pendingImportCharacter = allCharacters.first()
            onRequestImportChat()
            return
        }
        val names = allCharacters.map { it.name }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle("Chọn nhân vật để nhập lịch sử")
            .setItems(names) { _, which ->
                pendingImportCharacter = allCharacters.getOrNull(which)
                if (pendingImportCharacter != null) {
                    onRequestImportChat()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    fun handleImportedChatFile(uri: Uri, fileName: String) {
        val target = pendingImportCharacter ?: allCharacters.firstOrNull()
        pendingImportCharacter = null
        if (target == null) {
            Toast.makeText(context, "Chưa xác định nhân vật nhận lịch sử.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            loadingBar.visibility = View.VISIBLE
            try {
                api.importCharacterChat(
                    contentResolver = context.contentResolver,
                    uri = uri,
                    fileName = fileName,
                    avatar = target.avatar,
                    characterName = target.name
                )
                Toast.makeText(context, "Đã nhập lịch sử trò chuyện cho ${target.name}.", Toast.LENGTH_SHORT).show()
                reloadLobby()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi nhập lịch sử: ${e.message}", Toast.LENGTH_LONG).show()
                loadingBar.visibility = View.GONE
            }
        }
    }

    private fun cleanPreviewText(raw: String): String {
        return raw
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9\\u00C0-\\u1EF9 _.-]"), "_").trim()
    }

    private class LobbyAdapter(
        private val onTapSession: (CharacterLobbySession) -> Unit,
        private val onLongPressSession: (CharacterLobbySession) -> Unit,
        private val onTapNewCharacter: (CharacterSummary) -> Unit,
        private val onLongPressNewCharacter: (CharacterSummary) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        companion object {
            private const val TYPE_SECTION = 0
            private const val TYPE_SESSION = 1
            private const val TYPE_NEW_CHAR = 2
            private const val TYPE_NOTE = 3
        }

        private val items = ArrayList<LobbyRow>()

        fun submitList(newItems: List<LobbyRow>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int = when (items[position]) {
            is LobbyRow.SectionHeader -> TYPE_SECTION
            is LobbyRow.SessionItem -> TYPE_SESSION
            is LobbyRow.NewCharacterItem -> TYPE_NEW_CHAR
            is LobbyRow.InfoNote -> TYPE_NOTE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_SECTION -> SectionVH(inflater.inflate(R.layout.item_chat_lobby_section, parent, false))
                TYPE_SESSION -> SessionVH(inflater.inflate(R.layout.item_chat_lobby_session, parent, false))
                TYPE_NEW_CHAR -> NewCharVH(inflater.inflate(R.layout.item_chat_lobby_character, parent, false))
                else -> NoteVH(inflater.inflate(R.layout.item_chat_lobby_section, parent, false))
            }
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = items[position]) {
                is LobbyRow.SectionHeader -> (holder as SectionVH).bind(row.title)
                is LobbyRow.SessionItem -> (holder as SessionVH).bind(row.session)
                is LobbyRow.NewCharacterItem -> (holder as NewCharVH).bind(row.character)
                is LobbyRow.InfoNote -> (holder as NoteVH).bind(row.text)
            }
        }

        inner class SectionVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val titleView: TextView = itemView.findViewById(R.id.lobby_section_title)
            fun bind(title: String) {
                titleView.text = title
                titleView.setTextColor(itemView.context.getColor(R.color.cs_accent_sky))
                titleView.textSize = 15f
                ViewCompat.setAccessibilityHeading(titleView, true)
            }
        }

        inner class NoteVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val titleView: TextView = itemView.findViewById(R.id.lobby_section_title)
            fun bind(text: String) {
                titleView.text = text
                titleView.setTextColor(itemView.context.getColor(R.color.cs_text_secondary))
                titleView.textSize = 13f
                ViewCompat.setAccessibilityHeading(titleView, false)
            }
        }

        inner class SessionVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val card: View = itemView.findViewById(R.id.lobby_session_card)
            private val nameView: TextView = itemView.findViewById(R.id.lobby_session_name)
            private val previewView: TextView = itemView.findViewById(R.id.lobby_session_preview)
            private val metaView: TextView = itemView.findViewById(R.id.lobby_session_meta)

            fun bind(session: CharacterLobbySession) {
                val ch = session.character
                val latest = session.latestChat
                val countSuffix = if (session.chats.size > 1) " · ${session.chats.size} phiên" else ""
                nameView.text = "${ch.name}$countSuffix"

                val preview = latest?.lastMes
                    ?.replace(Regex("<[^>]+>"), " ")
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
                previewView.text = preview.ifBlank { "Chạm để tiếp tục cuộc trò chuyện" }

                val metaParts = buildList {
                    if (!latest?.lastMesDate.isNullOrBlank()) add(latest!!.lastMesDate)
                    if (latest != null && latest.chatItems > 0) add("${latest.chatItems} tin nhắn")
                    if (ch.worldName.isNotBlank()) add("Sổ tay: ${ch.worldName}")
                }
                metaView.text = metaParts.joinToString(" · ").ifBlank { latest?.fileId ?: "" }

                card.setOnClickListener { onTapSession(session) }
                card.setOnLongClickListener {
                    onLongPressSession(session)
                    true
                }
                ViewCompat.replaceAccessibilityAction(
                    card,
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                    "Tùy chọn cuộc trò chuyện"
                ) { _, _ ->
                    onLongPressSession(session)
                    true
                }
            }
        }

        inner class NewCharVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val card: View = itemView.findViewById(R.id.lobby_char_card)
            private val nameView: TextView = itemView.findViewById(R.id.lobby_char_name)
            private val metaView: TextView = itemView.findViewById(R.id.lobby_char_meta)

            fun bind(character: CharacterSummary) {
                nameView.text = character.name
                val metaParts = buildList {
                    if (character.worldName.isNotBlank()) add("Sổ tay: ${character.worldName}")
                    if (character.tags.isNotEmpty()) add(character.tags.take(3).joinToString(", "))
                }
                metaView.text = if (metaParts.isNotEmpty()) {
                    metaParts.joinToString(" · ")
                } else {
                    "Chạm để bắt đầu cuộc trò chuyện mới"
                }

                card.setOnClickListener { onTapNewCharacter(character) }
                card.setOnLongClickListener {
                    onLongPressNewCharacter(character)
                    true
                }
                ViewCompat.replaceAccessibilityAction(
                    card,
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                    "Tùy chọn nhân vật"
                ) { _, _ ->
                    onLongPressNewCharacter(character)
                    true
                }
            }
        }
    }
}
