package com.jiuguan.sillytavern

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class CharacterTabController(
    private val context: Context,
    private val root: View,
    private val api: CardStudioApiClient,
    private val scope: CoroutineScope,
    private val onRequestImportFile: () -> Unit,
    private val onOpenCharacterChat: (avatar: String, name: String) -> Unit,
    private val onOpenLorebook: (worldName: String) -> Unit,
    private val onCharactersMutated: () -> Unit
) {

    private val screenHeading: TextView = root.findViewById(R.id.char_screen_heading)
    private val sectionHeading: TextView = root.findViewById(R.id.char_section_heading)
    private val altGreetingsHeading: TextView = root.findViewById(R.id.char_alt_greetings_heading)
    private val altGreetingsContainer: LinearLayout = root.findViewById(R.id.char_alt_greetings_container)
    private val btnAddAltGreeting: Button = root.findViewById(R.id.btn_char_add_alt_greeting)

    private val btnSelect: Button = root.findViewById(R.id.btn_char_select)
    private val btnOptions: Button = root.findViewById(R.id.btn_char_options)
    private val btnOpenChat: Button = root.findViewById(R.id.btn_char_open_chat)
    private val btnSave: Button = root.findViewById(R.id.btn_char_save)
    private val loadingBar: ProgressBar = root.findViewById(R.id.char_loading)
    private val subTabs: TabLayout = root.findViewById(R.id.char_sub_tabs)
    private val emptyState: TextView = root.findViewById(R.id.char_empty_state)

    private val sectionBasic: LinearLayout = root.findViewById(R.id.char_section_basic)
    private val sectionDialogue: LinearLayout = root.findViewById(R.id.char_section_dialogue)
    private val sectionWorld: LinearLayout = root.findViewById(R.id.char_section_world)
    private val sectionAdvanced: LinearLayout = root.findViewById(R.id.char_section_advanced)

    private val inputName: EditText = root.findViewById(R.id.input_char_name)
    private val inputDescription: EditText = root.findViewById(R.id.input_char_description)
    private val inputPersonality: EditText = root.findViewById(R.id.input_char_personality)
    private val inputTags: EditText = root.findViewById(R.id.input_char_tags)
    private val inputScenario: EditText = root.findViewById(R.id.input_char_scenario)
    private val inputFirstMes: EditText = root.findViewById(R.id.input_char_first_mes)
    private val inputMesExample: EditText = root.findViewById(R.id.input_char_mes_example)
    private val inputSystemPrompt: EditText = root.findViewById(R.id.input_char_system_prompt)
    private val inputPostHistory: EditText = root.findViewById(R.id.input_char_post_history)
    private val inputCreatorNotes: EditText = root.findViewById(R.id.input_char_creator_notes)

    private val btnPickWorld: Button = root.findViewById(R.id.btn_char_pick_world)
    private val btnOpenWorld: Button = root.findViewById(R.id.btn_char_open_world)

    private val subTabLabels = listOf("Cơ bản", "Hội thoại & Kịch bản", "Sổ tay", "Nâng cao")

    private var characters: List<CharacterSummary> = emptyList()
    private var selectedCard: CharacterCardData? = null
    private var alternateGreetings: MutableList<String> = mutableListOf()
    private var isCreatingNew: Boolean = false
    private var linkedWorldName: String = ""
    private var activeSubTabIndex: Int = 0
    private var hasLoadedOnce: Boolean = false

    init {
        ViewCompat.setAccessibilityHeading(screenHeading, true)
        ViewCompat.setAccessibilityHeading(sectionHeading, true)
        ViewCompat.setAccessibilityHeading(altGreetingsHeading, true)

        setupSubTabs()
        btnSelect.setOnClickListener { showCharacterPicker() }
        btnSelect.setOnLongClickListener {
            showSelectedCharacterQuickMenu()
            true
        }
        btnOptions.setOnClickListener { showOptionsMenu() }
        btnOpenChat.setOnClickListener { openSelectedCharacterChat() }
        btnSave.setOnClickListener { saveCurrentCharacter() }
        btnAddAltGreeting.setOnClickListener { openAltGreetingEditor(index = null) }
        btnPickWorld.setOnClickListener { pickLinkedWorld() }
        btnOpenWorld.setOnClickListener {
            if (linkedWorldName.isNotBlank()) {
                onOpenLorebook(linkedWorldName)
            } else {
                Toast.makeText(context, "Nhân vật chưa gắn sổ tay nào.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupSubTabs() {
        subTabs.removeAllTabs()
        subTabLabels.forEach { title ->
            subTabs.addTab(subTabs.newTab().setText(title))
        }
        subTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                activeSubTabIndex = tab.position
                updateVisibleSection()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    fun ensureLoaded() {
        if (!hasLoadedOnce) {
            reloadCharacters(preferredAvatar = null)
        }
    }

    private suspend fun seedDefaultCharacterIfNeeded(): String? {
        val prefs = context.getSharedPreferences("card_studio_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("seeded_default_tue_thu_sinh_v1", false)) return null
        return try {
            val raw = context.assets.open("default-character.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rootObj = JSONObject(raw)
            val charName = rootObj.optString("name", "Tuệ Thu Sinh丨AvarsiSkull Ver")
            val existingChars = api.listCharacters()
            var importedAvatar: String? = existingChars.find { it.name == charName }?.avatar
            if (importedAvatar == null) {
                val imported = api.importCharacterJsonText(raw, "Tue_Thu_Sinh_Mac_Dinh.json")
                if (imported.isNotBlank()) {
                    importedAvatar = if (imported.endsWith(".png")) imported else "$imported.png"
                }
            }
            val charBook = rootObj.optJSONObject("data")?.optJSONObject("character_book")
            val bookName = charBook?.optString("name", charName)?.ifBlank { charName } ?: charName
            val entriesArr = charBook?.optJSONArray("entries")
            if (entriesArr != null && entriesArr.length() > 0) {
                val existingBooks = api.listLorebooks()
                if (existingBooks.none { it.fileId == bookName || it.name == bookName }) {
                    val entriesMap = JSONObject()
                    for (i in 0 until entriesArr.length()) {
                        val item = entriesArr.optJSONObject(i) ?: continue
                        val ext = item.optJSONObject("extensions") ?: JSONObject()
                        val converted = JSONObject()
                            .put("uid", i)
                            .put("key", item.optJSONArray("keys") ?: org.json.JSONArray())
                            .put("keysecondary", item.optJSONArray("secondary_keys") ?: org.json.JSONArray())
                            .put("comment", item.optString("comment", ""))
                            .put("content", item.optString("content", ""))
                            .put("constant", item.optBoolean("constant", false))
                            .put("selective", item.optBoolean("selective", true))
                            .put("selectiveLogic", ext.optInt("selectiveLogic", 0))
                            .put("order", item.optInt("insertion_order", 100))
                            .put("position", ext.optInt("position", 0))
                            .put("disable", !item.optBoolean("enabled", true))
                            .put("use_regex", item.optBoolean("use_regex", false))
                            .put("probability", ext.optInt("probability", 100))
                            .put("useProbability", ext.optBoolean("useProbability", true))
                            .put("depth", ext.optInt("depth", 4))
                            .put("displayIndex", ext.optInt("display_index", i))
                            .put("excludeRecursion", ext.optBoolean("exclude_recursion", false))
                            .put("preventRecursion", ext.optBoolean("prevent_recursion", false))
                            .put("delayUntilRecursion", ext.optBoolean("delay_until_recursion", false))
                            .put("role", ext.optInt("role", 0))
                        entriesMap.put(i.toString(), converted)
                    }
                    api.saveLorebook(bookName, JSONObject().put("entries", entriesMap))
                }
            }
            prefs.edit().putBoolean("seeded_default_tue_thu_sinh_v1", true).apply()
            onCharactersMutated()
            importedAvatar
        } catch (_: Exception) {
            null
        }
    }

    fun reloadCharacters(preferredAvatar: String? = null) {
        scope.launch {
            setLoading(true)
            try {
                val seededAvatar = seedDefaultCharacterIfNeeded()
                val list = api.listCharacters()
                characters = list
                hasLoadedOnce = true
                if (list.isEmpty()) {
                    isCreatingNew = false
                    selectedCard = null
                    alternateGreetings.clear()
                    bindEmpty()
                } else {
                    val targetAvatar = preferredAvatar
                        ?: seededAvatar?.takeIf { av -> list.any { it.avatar == av } }
                        ?: selectedCard?.avatar?.takeIf { av -> list.any { it.avatar == av } }
                        ?: list.first().avatar
                    loadCharacterDetail(targetAvatar)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể tải danh sách nhân vật: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun loadCharacterDetail(avatar: String) {
        scope.launch {
            setLoading(true)
            try {
                val card = api.getCharacter(avatar)
                isCreatingNew = false
                selectedCard = card
                bindCard(card)
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể tải nhân vật: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun bindEmpty() {
        btnSelect.text = "Chưa có nhân vật"
        btnSelect.contentDescription = "Chọn nhân vật: Chưa có nhân vật"
        btnOpenChat.isEnabled = false
        btnSave.isEnabled = false
        emptyState.visibility = View.VISIBLE
        sectionHeading.visibility = View.GONE
        sectionBasic.visibility = View.GONE
        sectionDialogue.visibility = View.GONE
        sectionWorld.visibility = View.GONE
        sectionAdvanced.visibility = View.GONE
    }

    private fun bindCard(card: CharacterCardData) {
        val label = if (isCreatingNew) "Nhân vật mới (chưa lưu)" else card.name
        btnSelect.text = label
        btnSelect.contentDescription = "Chọn nhân vật: $label. Nhấn giữ để mở tùy chọn nhanh."
        btnOpenChat.isEnabled = !isCreatingNew && card.avatar.isNotBlank()
        btnSave.isEnabled = true
        emptyState.visibility = View.GONE
        sectionHeading.visibility = View.VISIBLE

        inputName.setText(card.name)
        inputDescription.setText(card.description)
        inputPersonality.setText(card.personality)
        inputTags.setText(card.tags.joinToString(", "))
        inputScenario.setText(card.scenario)
        inputFirstMes.setText(card.firstMes)
        inputMesExample.setText(card.mesExample)
        inputSystemPrompt.setText(card.systemPrompt)
        inputPostHistory.setText(card.postHistoryInstructions)
        inputCreatorNotes.setText(card.creatorNotes)

        alternateGreetings = card.alternateGreetings.toMutableList()
        renderAlternateGreetings()

        linkedWorldName = card.worldName
        updateWorldButtons()
        updateVisibleSection()
    }

    private fun renderAlternateGreetings() {
        altGreetingsHeading.text = "Lời chào thay thế (${alternateGreetings.size})"
        altGreetingsContainer.removeAllViews()
        val dp = context.resources.displayMetrics.density
        alternateGreetings.forEachIndexed { index, text ->
            val cardLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_cs_input)
                val pad = (10 * dp).toInt()
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }
            val titleView = TextView(context).apply {
                this.text = "Lời chào thay thế #${index + 1}"
                setTextColor(context.getColor(R.color.cs_accent_sky))
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                minHeight = (40 * dp).toInt()
                gravity = android.view.Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                contentDescription = "Lời chào thay thế số ${index + 1}. Chạm để sửa, nhấn giữ để mở tùy chọn."
                setOnClickListener { openAltGreetingEditor(index) }
                setOnLongClickListener {
                    showAltGreetingActions(index)
                    true
                }
            }
            ViewCompat.setAccessibilityHeading(titleView, true)
            ViewCompat.addAccessibilityAction(titleView, "Tùy chọn lời chào") { _, _ ->
                showAltGreetingActions(index)
                true
            }
            val previewView = TextView(context).apply {
                this.text = text.ifBlank { "(Trống)" }
                setTextColor(context.getColor(R.color.cs_text_secondary))
                textSize = 13f
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            cardLayout.addView(titleView)
            cardLayout.addView(previewView)
            altGreetingsContainer.addView(cardLayout)
        }
    }

    private fun openAltGreetingEditor(index: Int?) {
        val initial = if (index != null) alternateGreetings.getOrElse(index) { "" } else ""
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val input = EditText(context).apply {
            setText(initial)
            hint = "Nhập nội dung lời chào..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 6
        }
        val holder = ScrollView(context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        val builder = AlertDialog.Builder(context)
            .setTitle(if (index == null) "Thêm lời chào thay thế" else "Sửa lời chào thay thế #${index + 1}")
            .setView(holder)
            .setPositiveButton("Xác nhận") { _, _ ->
                val value = input.text.toString()
                if (index == null) {
                    alternateGreetings.add(value)
                } else if (index in alternateGreetings.indices) {
                    alternateGreetings[index] = value
                }
                renderAlternateGreetings()
            }
            .setNegativeButton("Đóng", null)
        if (index != null) {
            builder.setNeutralButton("Đặt làm Chính") { _, _ ->
                promoteAltGreeting(index)
            }
        }
        builder.show()
    }

    private fun showAltGreetingActions(index: Int) {
        if (index !in alternateGreetings.indices) return
        val actions = arrayOf(
            "Chỉnh sửa",
            "Đặt làm Lời chào chính",
            "Sao chép nội dung",
            "Xóa lời chào này"
        )
        AlertDialog.Builder(context)
            .setTitle("Lời chào thay thế #${index + 1}")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> openAltGreetingEditor(index)
                    1 -> promoteAltGreeting(index)
                    2 -> copyToClipboard("Lời chào thay thế", alternateGreetings[index])
                    3 -> {
                        alternateGreetings.removeAt(index)
                        renderAlternateGreetings()
                        Toast.makeText(context, "Đã xóa lời chào thay thế. Nhấn Lưu thay đổi để ghi nhận.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun promoteAltGreeting(index: Int) {
        if (index !in alternateGreetings.indices) return
        val currentMain = inputFirstMes.text.toString()
        val promoted = alternateGreetings.removeAt(index)
        alternateGreetings.add(0, currentMain)
        inputFirstMes.setText(promoted)
        renderAlternateGreetings()
        Toast.makeText(context, "Đã đặt làm lời chào chính. Nhấn Lưu thay đổi để ghi nhận.", Toast.LENGTH_SHORT).show()
    }

    private fun updateWorldButtons() {
        val label = if (linkedWorldName.isBlank()) "Chưa chọn" else linkedWorldName
        btnPickWorld.text = "Sổ tay gắn kèm: $label"
        btnPickWorld.contentDescription = "Chọn sổ tay gắn kèm, hiện tại: $label"
        btnOpenWorld.isEnabled = linkedWorldName.isNotBlank()
    }

    private fun updateVisibleSection() {
        if (selectedCard == null && !isCreatingNew) return
        sectionHeading.text = subTabLabels.getOrElse(activeSubTabIndex) { "Cơ bản" }
        sectionBasic.visibility = if (activeSubTabIndex == 0) View.VISIBLE else View.GONE
        sectionDialogue.visibility = if (activeSubTabIndex == 1) View.VISIBLE else View.GONE
        sectionWorld.visibility = if (activeSubTabIndex == 2) View.VISIBLE else View.GONE
        sectionAdvanced.visibility = if (activeSubTabIndex == 3) View.VISIBLE else View.GONE
    }

    private fun collectCardFromInputs(): CharacterCardData {
        val base = selectedCard
        val tags = inputTags.text.toString()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return CharacterCardData(
            avatar = if (isCreatingNew) "" else (base?.avatar ?: ""),
            name = inputName.text.toString().trim(),
            description = inputDescription.text.toString(),
            personality = inputPersonality.text.toString(),
            scenario = inputScenario.text.toString(),
            firstMes = inputFirstMes.text.toString(),
            mesExample = inputMesExample.text.toString(),
            systemPrompt = inputSystemPrompt.text.toString(),
            postHistoryInstructions = inputPostHistory.text.toString(),
            creatorNotes = inputCreatorNotes.text.toString(),
            tags = tags,
            alternateGreetings = alternateGreetings.toList(),
            worldName = linkedWorldName,
            rawJson = base?.rawJson ?: JSONObject()
        )
    }

    private fun saveCurrentCharacter() {
        val card = collectCardFromInputs()
        if (card.name.isBlank()) {
            Toast.makeText(context, "Tên nhân vật không được để trống.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            setLoading(true)
            try {
                if (isCreatingNew) {
                    val createdAvatar = api.createCharacter(card)
                    isCreatingNew = false
                    onCharactersMutated()
                    Toast.makeText(context, "Đã tạo nhân vật ${card.name}.", Toast.LENGTH_SHORT).show()
                    reloadCharacters(preferredAvatar = createdAvatar.ifBlank { null })
                } else {
                    api.saveCharacter(card)
                    selectedCard = card
                    btnSelect.text = card.name
                    btnSelect.contentDescription = "Chọn nhân vật: ${card.name}. Nhấn giữ để mở tùy chọn nhanh."
                    onCharactersMutated()
                    Toast.makeText(context, "Đã lưu thay đổi nhân vật.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi lưu nhân vật: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun startCreateNew() {
        isCreatingNew = true
        val blank = CharacterCardData(
            avatar = "",
            name = "",
            description = "",
            personality = "",
            scenario = "",
            firstMes = "",
            mesExample = "",
            systemPrompt = "",
            postHistoryInstructions = "",
            creatorNotes = "",
            tags = emptyList(),
            alternateGreetings = emptyList(),
            worldName = "",
            rawJson = JSONObject()
        )
        selectedCard = blank
        bindCard(blank)
        subTabs.getTabAt(0)?.select()
        inputName.requestFocus()
    }

    private fun openSelectedCharacterChat() {
        val card = selectedCard ?: return
        if (isCreatingNew || card.avatar.isBlank()) {
            Toast.makeText(context, "Hãy lưu nhân vật trước khi mở trò chuyện.", Toast.LENGTH_SHORT).show()
            return
        }
        onOpenCharacterChat(card.avatar, card.name)
    }

    private fun showSelectedCharacterQuickMenu() {
        val card = selectedCard ?: return
        if (isCreatingNew || card.avatar.isBlank()) return
        val actions = arrayOf(
            "Mở trò chuyện",
            "Sao chép JSON",
            "Xuất tệp JSON",
            "Xóa nhân vật"
        )
        AlertDialog.Builder(context)
            .setTitle(card.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> onOpenCharacterChat(card.avatar, card.name)
                    1 -> copyToClipboard(card.name, card.rawJson.toString(2))
                    2 -> exportCurrentCharacterJson()
                    3 -> confirmDeleteCharacter(card.avatar, card.name)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showCharacterPicker() {
        if (characters.isEmpty()) {
            reloadCharacters()
            return
        }
        showSearchableListDialog(
            context = context,
            title = "Chọn nhân vật (${characters.size})",
            items = characters.map { item ->
                val suffix = if (item.tags.isNotEmpty()) " · ${item.tags.take(2).joinToString(", ")}" else ""
                item.name + suffix
            },
            onPicked = { index ->
                val picked = characters.getOrNull(index) ?: return@showSearchableListDialog
                loadCharacterDetail(picked.avatar)
            },
            onLongPressed = { index ->
                val picked = characters.getOrNull(index) ?: return@showSearchableListDialog
                val actions = arrayOf("Mở trò chuyện ngay", "Mở chỉnh sửa", "Xóa nhân vật")
                AlertDialog.Builder(context)
                    .setTitle(picked.name)
                    .setItems(actions) { _, which ->
                        when (which) {
                            0 -> onOpenCharacterChat(picked.avatar, picked.name)
                            1 -> loadCharacterDetail(picked.avatar)
                            2 -> confirmDeleteCharacter(picked.avatar, picked.name)
                        }
                    }
                    .setNegativeButton("Đóng", null)
                    .show()
            }
        )
    }

    private fun showOptionsMenu() {
        val hasExisting = selectedCard != null && !isCreatingNew
        val labels = mutableListOf(
            "Tạo mới",
            "Nhập thẻ từ tệp (PNG, CHARX, JSON)",
            "Nhập JSON (dán văn bản)",
            "Làm mới danh sách"
        )
        if (hasExisting) {
            labels.add("Xuất tệp JSON")
            labels.add("Sao chép JSON")
            labels.add("Xóa nhân vật")
        }
        AlertDialog.Builder(context)
            .setTitle("Tùy chọn nhân vật")
            .setItems(labels.toTypedArray()) { _, which ->
                when (labels[which]) {
                    "Tạo mới" -> startCreateNew()
                    "Nhập thẻ từ tệp (PNG, CHARX, JSON)" -> onRequestImportFile()
                    "Nhập JSON (dán văn bản)" -> showPasteJsonDialog()
                    "Làm mới danh sách" -> reloadCharacters()
                    "Xuất tệp JSON" -> exportCurrentCharacterJson()
                    "Sao chép JSON" -> selectedCard?.let { copyToClipboard(it.name, it.rawJson.toString(2)) }
                    "Xóa nhân vật" -> selectedCard?.let { confirmDeleteCharacter(it.avatar, it.name) }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showPasteJsonDialog() {
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val input = EditText(context).apply {
            hint = "Dán nội dung JSON thẻ nhân vật tại đây..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 6
        }
        val holder = ScrollView(context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(context)
            .setTitle("Nhập JSON nhân vật")
            .setView(holder)
            .setPositiveButton("Nhập") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isEmpty()) {
                    Toast.makeText(context, "Nội dung JSON không được để trống.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                scope.launch {
                    setLoading(true)
                    try {
                        val importedName = api.importCharacterJsonText(raw)
                        onCharactersMutated()
                        Toast.makeText(context, "Đã nhập nhân vật từ JSON.", Toast.LENGTH_SHORT).show()
                        val preferred = if (importedName.endsWith(".png")) importedName else "$importedName.png"
                        reloadCharacters(preferredAvatar = if (importedName.isNotBlank()) preferred else null)
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi nhập JSON: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        setLoading(false)
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    fun handleImportedFile(uri: Uri, fileName: String) {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val fileType = when (ext) {
            "png", "charx", "json", "yaml", "yml", "byaf" -> ext
            else -> "png"
        }
        scope.launch {
            setLoading(true)
            Toast.makeText(context, "Đang nhập thẻ nhân vật...", Toast.LENGTH_SHORT).show()
            try {
                val importedName = api.importCharacter(context.contentResolver, uri, fileName, fileType)
                onCharactersMutated()
                Toast.makeText(context, "Đã nhập nhân vật thành công.", Toast.LENGTH_SHORT).show()
                val preferred = if (importedName.endsWith(".png")) importedName else "$importedName.png"
                reloadCharacters(preferredAvatar = if (importedName.isNotBlank()) preferred else null)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi nhập nhân vật: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun exportCurrentCharacterJson() {
        val card = selectedCard ?: return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "SillyTavern"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val safeName = card.name.replace(Regex("[^a-zA-Z0-9._\\-\\p{L} ]"), "_").ifBlank { "character" }
                    val out = File(dir, "$safeName.json")
                    FileOutputStream(out).use { fos ->
                        fos.write(card.rawJson.toString(2).toByteArray(Charsets.UTF_8))
                    }
                    out
                }
                Toast.makeText(context, "Đã xuất: ${file.name}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi xuất nhân vật: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmDeleteCharacter(avatar: String, name: String) {
        if (avatar.isBlank()) return
        AlertDialog.Builder(context)
            .setTitle("Xóa nhân vật")
            .setMessage("Bạn có chắc muốn xóa \"$name\" không?")
            .setPositiveButton("Xóa nhân vật") { _, _ -> performDelete(avatar, deleteChats = false) }
            .setNeutralButton("Xóa kèm lịch sử chat") { _, _ -> performDelete(avatar, deleteChats = true) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun performDelete(avatar: String, deleteChats: Boolean) {
        scope.launch {
            setLoading(true)
            try {
                api.deleteCharacter(avatar, deleteChats)
                if (selectedCard?.avatar == avatar) {
                    selectedCard = null
                }
                onCharactersMutated()
                Toast.makeText(context, "Đã xóa nhân vật.", Toast.LENGTH_SHORT).show()
                reloadCharacters(preferredAvatar = null)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi xóa nhân vật: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun pickLinkedWorld() {
        scope.launch {
            setLoading(true)
            try {
                val books = api.listLorebooks()
                val options = mutableListOf("Không gắn sổ tay")
                options.addAll(books.map { it.name })
                showSearchableListDialog(
                    context = context,
                    title = "Chọn Sổ tay Thế giới",
                    items = options,
                    onPicked = { index ->
                        linkedWorldName = if (index == 0) "" else books[index - 1].fileId
                        updateWorldButtons()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể tải danh sách sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Đã sao chép vào bộ nhớ tạm.", Toast.LENGTH_SHORT).show()
    }

    private fun setLoading(loading: Boolean) {
        loadingBar.visibility = if (loading) View.VISIBLE else View.GONE
    }
}

fun showSearchableListDialog(
    context: Context,
    title: String,
    items: List<String>,
    onPicked: (originalIndex: Int) -> Unit,
    onLongPressed: ((originalIndex: Int) -> Unit)? = null
) {
    val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, pad / 2)
    }
    val searchInput = EditText(context).apply {
        hint = "Tìm kiếm..."
        isSingleLine = true
    }
    val listView = ListView(context)
    container.addView(searchInput)
    container.addView(listView)

    var filteredIndices = items.indices.toList()
    val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, items.toMutableList())
    listView.adapter = adapter

    searchInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            val query = s?.toString()?.trim()?.lowercase().orEmpty()
            filteredIndices = if (query.isEmpty()) {
                items.indices.toList()
            } else {
                items.indices.filter { items[it].lowercase().contains(query) }
            }
            adapter.clear()
            adapter.addAll(filteredIndices.map { items[it] })
            adapter.notifyDataSetChanged()
        }

        override fun afterTextChanged(s: Editable?) {}
    })

    val dialog = AlertDialog.Builder(context)
        .setTitle(title)
        .setView(container)
        .setNegativeButton("Đóng", null)
        .create()

    listView.setOnItemClickListener { _, _, position, _ ->
        val origIndex = filteredIndices.getOrNull(position) ?: return@setOnItemClickListener
        dialog.dismiss()
        onPicked(origIndex)
    }

    if (onLongPressed != null) {
        listView.setOnItemLongClickListener { _, _, position, _ ->
            val origIndex = filteredIndices.getOrNull(position) ?: return@setOnItemLongClickListener false
            dialog.dismiss()
            onLongPressed(origIndex)
            true
        }
    }

    dialog.show()
}
