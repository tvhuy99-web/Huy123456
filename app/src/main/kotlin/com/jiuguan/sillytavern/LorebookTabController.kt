package com.jiuguan.sillytavern

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class LorebookTabController(
    private val context: Context,
    private val root: View,
    private val api: CardStudioApiClient,
    private val scope: CoroutineScope,
    private val onRequestImportFile: () -> Unit,
    private val onLorebooksMutated: () -> Unit
) {

    private enum class FilterMode(val label: String) {
        ALL("Tất cả"),
        ENABLED("Đang bật"),
        DISABLED("Đang tắt"),
        CONSTANT("Luôn bật")
    }

    private val positionLabels = listOf(
        "Trước nhân vật (0)",
        "Sau nhân vật (1)",
        "Trước AN (2)",
        "Sau AN (3)",
        "Theo độ sâu (4)"
    )

    private val screenHeading: TextView = root.findViewById(R.id.lore_screen_heading)
    private val btnSelect: Button = root.findViewById(R.id.btn_lore_select)
    private val btnOptions: Button = root.findViewById(R.id.btn_lore_options)
    private val btnFilter: Button = root.findViewById(R.id.btn_lore_filter)
    private val btnAddEntry: Button = root.findViewById(R.id.btn_lore_add_entry)
    private val searchInput: EditText = root.findViewById(R.id.input_lore_search)
    private val loadingBar: ProgressBar = root.findViewById(R.id.lore_loading)
    private val emptyState: TextView = root.findViewById(R.id.lore_empty_state)
    private val recyclerView: RecyclerView = root.findViewById(R.id.lore_entries_recycler)

    private var books: List<LorebookSummary> = emptyList()
    private var currentDoc: LorebookDocument? = null
    private var lastFilteredEntries: List<LorebookEntry> = emptyList()
    private var filterMode: FilterMode = FilterMode.ALL
    private var searchQuery: String = ""
    private var hasLoadedOnce: Boolean = false

    private val adapter = LorebookEntryAdapter(
        onEdit = { entry -> showEntryEditorDialog(entry) },
        onOpenActions = { entry -> showEntryContextMenu(entry) },
        onToggleEnabled = { entry, enabled -> toggleEntryEnabled(entry, enabled) },
        onToggleConstant = { entry -> toggleEntryConstant(entry) }
    )

    init {
        ViewCompat.setAccessibilityHeading(screenHeading, true)
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
        recyclerView.itemAnimator = null

        btnSelect.setOnClickListener { showBookPicker() }
        btnOptions.setOnClickListener { showOptionsMenu() }
        btnFilter.setOnClickListener { showFilterDialog() }
        btnAddEntry.setOnClickListener { openNewEntryDialog(defaultOrder = 100) }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                applyFilterAndRender()
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }

    fun ensureLoaded() {
        if (!hasLoadedOnce) {
            reloadBooks(preferredFileId = null)
        }
    }

    fun openBookByName(fileId: String) {
        if (hasLoadedOnce && books.any { it.fileId == fileId }) {
            loadBookDetail(fileId)
        } else {
            reloadBooks(preferredFileId = fileId)
        }
    }

    fun reloadBooks(preferredFileId: String? = null) {
        scope.launch {
            setLoading(true)
            try {
                val list = api.listLorebooks()
                books = list
                hasLoadedOnce = true
                if (list.isEmpty()) {
                    currentDoc = null
                    lastFilteredEntries = emptyList()
                    btnSelect.text = "Chưa có sổ tay"
                    btnSelect.contentDescription = "Chọn sổ tay: Chưa có sổ tay"
                    btnFilter.text = "Lọc: ${filterMode.label} (0 / 0)"
                    btnAddEntry.isEnabled = false
                    adapter.submitList(emptyList())
                    emptyState.text = "Chưa có sổ tay nào. Hãy tạo mới hoặc nhập từ Tùy chọn khác."
                    emptyState.visibility = View.VISIBLE
                } else {
                    val target = preferredFileId?.takeIf { id -> list.any { it.fileId == id } }
                        ?: currentDoc?.name?.takeIf { id -> list.any { it.fileId == id } }
                        ?: list.first().fileId
                    loadBookDetail(target)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể tải danh sách sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun loadBookDetail(fileId: String) {
        scope.launch {
            setLoading(true)
            try {
                val doc = api.getLorebook(fileId)
                currentDoc = doc
                val summary = books.find { it.fileId == fileId }
                val label = summary?.name ?: fileId
                btnSelect.text = "$label (${doc.entries.size})"
                btnSelect.contentDescription = "Chọn sổ tay: $label, ${doc.entries.size} quy tắc"
                btnAddEntry.isEnabled = true
                applyFilterAndRender()
            } catch (e: Exception) {
                Toast.makeText(context, "Không thể mở sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun applyFilterAndRender() {
        val doc = currentDoc
        if (doc == null) {
            lastFilteredEntries = emptyList()
            adapter.submitList(emptyList())
            btnFilter.text = "Lọc: ${filterMode.label} (0 / 0)"
            return
        }
        val q = searchQuery.lowercase()
        val filtered = doc.entries.filter { entry ->
            val modeOk = when (filterMode) {
                FilterMode.ALL -> true
                FilterMode.ENABLED -> !entry.disabled
                FilterMode.DISABLED -> entry.disabled
                FilterMode.CONSTANT -> entry.constant
            }
            if (!modeOk) return@filter false
            if (q.isEmpty()) return@filter true
            entry.comment.lowercase().contains(q) ||
                entry.keys.any { it.lowercase().contains(q) } ||
                entry.secondaryKeys.any { it.lowercase().contains(q) } ||
                entry.content.lowercase().contains(q)
        }
        lastFilteredEntries = filtered
        btnFilter.text = "Lọc: ${filterMode.label} (${filtered.size} / ${doc.entries.size})"
        adapter.submitList(filtered)
        if (filtered.isEmpty()) {
            emptyState.text = if (doc.entries.isEmpty()) {
                "Chưa có quy tắc nào trong sổ tay này."
            } else {
                "Không có quy tắc nào khớp với bộ lọc này."
            }
            emptyState.visibility = View.VISIBLE
        } else {
            emptyState.visibility = View.GONE
        }
    }

    private fun showBookPicker() {
        if (books.isEmpty()) {
            reloadBooks()
            return
        }
        showSearchableListDialog(
            context = context,
            title = "Chọn Sổ tay Thế giới (${books.size})",
            items = books.map { it.name },
            onPicked = { index ->
                val picked = books.getOrNull(index) ?: return@showSearchableListDialog
                loadBookDetail(picked.fileId)
            }
        )
    }

    private fun showFilterDialog() {
        val modes = FilterMode.values()
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle("Lọc quy tắc sổ tay")
            .setItems(labels) { _, which ->
                filterMode = modes[which]
                applyFilterAndRender()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showOptionsMenu() {
        val hasDoc = currentDoc != null
        val options = mutableListOf(
            "Tạo mới sổ tay",
            "Nhập từ tệp JSON",
            "Nhập JSON (dán văn bản)",
            "Làm mới danh sách"
        )
        if (hasDoc) {
            options.add("Đổi tên")
            options.add("Nhân bản")
            if (books.size > 1) {
                options.add("Gộp từ sổ tay khác")
            }
            options.add("Xuất tệp JSON")
            options.add("Sao chép JSON")
            if (lastFilteredEntries.isNotEmpty()) {
                options.add("Xóa nhiều quy tắc")
            }
            options.add("Xóa sổ tay")
        }
        AlertDialog.Builder(context)
            .setTitle("Tùy chọn Sổ tay Thế giới")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Tạo mới sổ tay" -> promptBookName("Tạo mới sổ tay", "") { createBook(it) }
                    "Nhập từ tệp JSON" -> onRequestImportFile()
                    "Nhập JSON (dán văn bản)" -> showPasteJsonDialog()
                    "Làm mới danh sách" -> reloadBooks()
                    "Đổi tên" -> currentDoc?.let { doc ->
                        promptBookName("Đổi tên sổ tay", doc.name) { newName -> renameBook(doc, newName) }
                    }
                    "Nhân bản" -> currentDoc?.let { doc ->
                        promptBookName("Nhân bản sổ tay", "${doc.name} (Bản sao)") { newName -> duplicateBook(doc, newName) }
                    }
                    "Gộp từ sổ tay khác" -> openMergeDialog()
                    "Xuất tệp JSON" -> exportCurrentBook()
                    "Sao chép JSON" -> currentDoc?.let { copyToClipboard(it.name, it.rawJson.toString(2)) }
                    "Xóa nhiều quy tắc" -> openBulkDeleteDialog()
                    "Xóa sổ tay" -> confirmDeleteBook()
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showEntryContextMenu(entry: LorebookEntry) {
        val doc = currentDoc ?: return
        val title = entry.comment.ifBlank { entry.keys.firstOrNull() ?: "Không có tiêu đề" }
        val constantLabel = if (entry.constant) "Tắt Hằng số" else "Bật Hằng số"
        val actions = arrayOf(
            "Tạo mới quy tắc bên dưới",
            "Nhân bản quy tắc",
            constantLabel,
            "Sao chép nội dung",
            "Xóa quy tắc"
        )
        AlertDialog.Builder(context)
            .setTitle("Tùy chọn cho $title")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> openNewEntryDialog(defaultOrder = entry.order)
                    1 -> duplicateEntry(doc, entry)
                    2 -> toggleEntryConstant(entry)
                    3 -> copyToClipboard(title, entry.content)
                    4 -> persistEntryChange(doc, entry, delete = true)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun duplicateEntry(doc: LorebookDocument, source: LorebookEntry) {
        val nextUid = ((doc.entries.mapNotNull { it.uid.toIntOrNull() }.maxOrNull() ?: -1) + 1).toString()
        val copiedTitle = if (source.comment.isBlank()) "Bản sao #$nextUid" else "${source.comment} (Bản sao)"
        val copy = source.copy(
            uid = nextUid,
            comment = copiedTitle,
            rawJson = JSONObject(source.rawJson.toString())
        )
        persistEntryChange(doc, copy, delete = false)
    }

    private fun openMergeDialog() {
        val targetDoc = currentDoc ?: return
        val candidates = books.filter { it.fileId != targetDoc.name }
        if (candidates.isEmpty()) return
        showSearchableListDialog(
            context = context,
            title = "Chọn sổ tay nguồn để gộp vào ${targetDoc.name}",
            items = candidates.map { it.name },
            onPicked = { index ->
                val sourceBook = candidates.getOrNull(index) ?: return@showSearchableListDialog
                mergeFromBook(targetDoc, sourceBook)
            }
        )
    }

    private fun mergeFromBook(targetDoc: LorebookDocument, sourceSummary: LorebookSummary) {
        scope.launch {
            setLoading(true)
            try {
                val sourceDoc = api.getLorebook(sourceSummary.fileId)
                var nextUidNum = (targetDoc.entries.mapNotNull { it.uid.toIntOrNull() }.maxOrNull() ?: -1) + 1
                val updatedRaw = JSONObject(targetDoc.rawJson.toString())
                val entriesObj = updatedRaw.optJSONObject("entries") ?: JSONObject().also {
                    updatedRaw.put("entries", it)
                }
                val added = ArrayList<LorebookEntry>(sourceDoc.entries.size)
                for (item in sourceDoc.entries) {
                    val uidStr = nextUidNum.toString()
                    nextUidNum++
                    val cloned = item.copy(uid = uidStr, rawJson = JSONObject(item.rawJson.toString()))
                    entriesObj.put(uidStr, CardStudioApiClient.entryToJson(cloned))
                    added.add(cloned)
                }
                api.saveLorebook(targetDoc.name, updatedRaw)
                val mergedEntries = (targetDoc.entries + added)
                    .sortedWith(compareBy<LorebookEntry> { it.order }.thenBy { it.uid.toIntOrNull() ?: Int.MAX_VALUE })
                currentDoc = LorebookDocument(targetDoc.name, updatedRaw, mergedEntries)
                updateBookHeaderCount()
                applyFilterAndRender()
                onLorebooksMutated()
                Toast.makeText(context, "Đã gộp ${added.size} quy tắc từ ${sourceSummary.name}.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi gộp sổ tay: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun openBulkDeleteDialog() {
        val doc = currentDoc ?: return
        val items = lastFilteredEntries
        if (items.isEmpty()) return
        val labels = items.map { entry ->
            entry.comment.ifBlank { entry.keys.firstOrNull() ?: "Quy tắc #${entry.uid}" }
        }.toTypedArray()
        val checked = BooleanArray(items.size) { false }
        AlertDialog.Builder(context)
            .setTitle("Xóa quy tắc (${filterMode.label})")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Xóa mục đã chọn") { _, _ ->
                val toDeleteUids = items.indices.filter { checked[it] }.map { items[it].uid }.toSet()
                if (toDeleteUids.isEmpty()) {
                    Toast.makeText(context, "Chưa chọn quy tắc nào.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                deleteMultipleEntries(doc, toDeleteUids)
            }
            .setNeutralButton("Xóa tất cả đang lọc") { _, _ ->
                val allUids = items.map { it.uid }.toSet()
                deleteMultipleEntries(doc, allUids)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun deleteMultipleEntries(doc: LorebookDocument, uids: Set<String>) {
        scope.launch {
            setLoading(true)
            try {
                val updatedRaw = JSONObject(doc.rawJson.toString())
                val entriesObj = updatedRaw.optJSONObject("entries") ?: JSONObject()
                for (uid in uids) {
                    entriesObj.remove(uid)
                }
                api.saveLorebook(doc.name, updatedRaw)
                val remaining = doc.entries.filterNot { it.uid in uids }
                currentDoc = LorebookDocument(doc.name, updatedRaw, remaining)
                updateBookHeaderCount()
                applyFilterAndRender()
                onLorebooksMutated()
                Toast.makeText(context, "Đã xóa ${uids.size} quy tắc.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi xóa quy tắc: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun showPasteJsonDialog() {
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val nameInput = EditText(context).apply {
            hint = "Tên sổ tay mới"
            isSingleLine = true
        }
        val jsonInput = EditText(context).apply {
            hint = "Dán nội dung JSON sổ tay tại đây..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 6
        }
        container.addView(nameInput)
        container.addView(jsonInput)
        val scroll = ScrollView(context).apply { addView(container) }
        AlertDialog.Builder(context)
            .setTitle("Nhập JSON Sổ tay Thế giới")
            .setView(scroll)
            .setPositiveButton("Nhập") { _, _ ->
                val name = nameInput.text.toString().trim().ifBlank { "Lorebook_${System.currentTimeMillis() / 1000}" }
                val raw = jsonInput.text.toString().trim()
                if (raw.isEmpty()) {
                    Toast.makeText(context, "Nội dung JSON không được để trống.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                scope.launch {
                    setLoading(true)
                    try {
                        val imported = api.importLorebookJsonText(name, raw)
                        onLorebooksMutated()
                        Toast.makeText(context, "Đã nhập sổ tay $imported.", Toast.LENGTH_SHORT).show()
                        reloadBooks(preferredFileId = imported)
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

    private fun promptBookName(title: String, initial: String, onConfirm: (String) -> Unit) {
        val input = EditText(context).apply {
            setText(initial)
            hint = "Tên sổ tay"
            isSingleLine = true
        }
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val holder = LinearLayout(context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(holder)
            .setPositiveButton("Xác nhận") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(context, "Tên sổ tay không được để trống.", Toast.LENGTH_SHORT).show()
                } else {
                    onConfirm(name)
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun createBook(name: String) {
        scope.launch {
            setLoading(true)
            try {
                api.createEmptyLorebook(name)
                onLorebooksMutated()
                Toast.makeText(context, "Đã tạo sổ tay $name.", Toast.LENGTH_SHORT).show()
                reloadBooks(preferredFileId = name)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi tạo sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun renameBook(doc: LorebookDocument, newName: String) {
        if (newName == doc.name) return
        scope.launch {
            setLoading(true)
            try {
                api.saveLorebook(newName, doc.rawJson)
                api.deleteLorebook(doc.name)
                onLorebooksMutated()
                Toast.makeText(context, "Đã đổi tên thành $newName.", Toast.LENGTH_SHORT).show()
                reloadBooks(preferredFileId = newName)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi đổi tên: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun duplicateBook(doc: LorebookDocument, newName: String) {
        scope.launch {
            setLoading(true)
            try {
                api.saveLorebook(newName, JSONObject(doc.rawJson.toString()))
                onLorebooksMutated()
                Toast.makeText(context, "Đã nhân bản thành $newName.", Toast.LENGTH_SHORT).show()
                reloadBooks(preferredFileId = newName)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi nhân bản: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun confirmDeleteBook() {
        val doc = currentDoc ?: return
        AlertDialog.Builder(context)
            .setTitle("Xóa sổ tay")
            .setMessage("Bạn có chắc muốn xóa sổ tay \"${doc.name}\" không?")
            .setPositiveButton("Xóa") { _, _ ->
                scope.launch {
                    setLoading(true)
                    try {
                        api.deleteLorebook(doc.name)
                        currentDoc = null
                        onLorebooksMutated()
                        Toast.makeText(context, "Đã xóa sổ tay.", Toast.LENGTH_SHORT).show()
                        reloadBooks(preferredFileId = null)
                    } catch (e: Exception) {
                        Toast.makeText(context, "Lỗi xóa sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
                    } finally {
                        setLoading(false)
                    }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    fun handleImportedFile(uri: Uri, fileName: String) {
        scope.launch {
            setLoading(true)
            try {
                val importedName = api.importLorebook(context.contentResolver, uri, fileName)
                onLorebooksMutated()
                Toast.makeText(context, "Đã nhập sổ tay $importedName.", Toast.LENGTH_SHORT).show()
                reloadBooks(preferredFileId = importedName)
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi nhập sổ tay: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun exportCurrentBook() {
        val doc = currentDoc ?: return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "SillyTavern"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val safeName = doc.name.replace(Regex("[^a-zA-Z0-9._\\-\\p{L} ]"), "_").ifBlank { "lorebook" }
                    val out = File(dir, "$safeName.json")
                    FileOutputStream(out).use { fos ->
                        fos.write(doc.rawJson.toString(2).toByteArray(Charsets.UTF_8))
                    }
                    out
                }
                Toast.makeText(context, "Đã xuất: ${file.name}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi xuất sổ tay: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toggleEntryEnabled(entry: LorebookEntry, enabled: Boolean) {
        val doc = currentDoc ?: return
        val updated = entry.copy(disabled = !enabled)
        persistEntryChange(doc, updated, delete = false)
    }

    private fun toggleEntryConstant(entry: LorebookEntry) {
        val doc = currentDoc ?: return
        val updated = entry.copy(constant = !entry.constant)
        persistEntryChange(doc, updated, delete = false)
    }

    private fun openNewEntryDialog(defaultOrder: Int) {
        val doc = currentDoc ?: return
        val nextUid = ((doc.entries.mapNotNull { it.uid.toIntOrNull() }.maxOrNull() ?: -1) + 1).toString()
        val blank = LorebookEntry(
            uid = nextUid,
            keys = emptyList(),
            secondaryKeys = emptyList(),
            comment = "",
            content = "",
            constant = false,
            disabled = false,
            selective = true,
            useRegex = false,
            order = defaultOrder,
            position = 0,
            depth = 4,
            probability = 100,
            rawJson = JSONObject()
                .put("uid", nextUid.toIntOrNull() ?: 0)
                .put("selective", true)
                .put("selectiveLogic", 0)
                .put("useProbability", true)
        )
        showEntryEditorDialog(blank, isNew = true)
    }

    private fun showEntryEditorDialog(entry: LorebookEntry, isNew: Boolean = false) {
        val doc = currentDoc ?: return
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        fun addField(label: String, value: String, multiLine: Boolean = false, numeric: Boolean = false): EditText {
            val tv = TextView(context).apply {
                text = label
                textSize = 13f
            }
            val et = EditText(context).apply {
                setText(value)
                inputType = when {
                    numeric -> InputType.TYPE_CLASS_NUMBER
                    multiLine -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                if (multiLine) {
                    minLines = 4
                }
            }
            container.addView(tv)
            container.addView(et)
            return et
        }

        val inputComment = addField("Tiêu đề (Bình luận)", entry.comment)
        val inputKeys = addField("Từ khóa chính (phân cách bằng dấu phẩy)", entry.keys.joinToString(", "))
        val inputSecondary = addField("Từ khóa phụ (phân cách bằng dấu phẩy)", entry.secondaryKeys.joinToString(", "))
        val inputContent = addField("Nội dung", entry.content, multiLine = true)

        val posLabel = TextView(context).apply {
            text = "Vị trí chèn"
            textSize = 13f
        }
        val posSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, positionLabels)
            setSelection(entry.position.coerceIn(0, positionLabels.lastIndex))
        }
        container.addView(posLabel)
        container.addView(posSpinner)

        val checkEnabled = CheckBox(context).apply {
            text = "Đã bật"
            isChecked = !entry.disabled
        }
        val checkConstant = CheckBox(context).apply {
            text = "Hằng số (Luôn bật)"
            isChecked = entry.constant
        }
        val checkSelective = CheckBox(context).apply {
            text = "Chọn lọc (Selective)"
            isChecked = entry.selective
        }
        val checkRegex = CheckBox(context).apply {
            text = "Dùng Regex"
            isChecked = entry.useRegex
        }
        container.addView(checkEnabled)
        container.addView(checkConstant)
        container.addView(checkSelective)
        container.addView(checkRegex)

        val inputOrder = addField("Thứ tự chèn (Order)", entry.order.toString(), numeric = true)
        val inputDepth = addField("Độ sâu (Depth)", entry.depth.toString(), numeric = true)
        val inputProb = addField("Xác suất (%)", entry.probability.toString(), numeric = true)

        val scroll = ScrollView(context).apply { addView(container) }
        val builder = AlertDialog.Builder(context)
            .setTitle(if (isNew) "Tạo mới quy tắc" else "Chỉnh sửa quy tắc")
            .setView(scroll)
            .setPositiveButton("Lưu") { _, _ ->
                val updated = entry.copy(
                    comment = inputComment.text.toString().trim(),
                    keys = inputKeys.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    secondaryKeys = inputSecondary.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    content = inputContent.text.toString(),
                    disabled = !checkEnabled.isChecked,
                    constant = checkConstant.isChecked,
                    selective = checkSelective.isChecked,
                    useRegex = checkRegex.isChecked,
                    position = posSpinner.selectedItemPosition,
                    order = inputOrder.text.toString().toIntOrNull() ?: entry.order,
                    depth = inputDepth.text.toString().toIntOrNull() ?: entry.depth,
                    probability = (inputProb.text.toString().toIntOrNull() ?: entry.probability).coerceIn(0, 100)
                )
                persistEntryChange(doc, updated, delete = false)
            }
            .setNegativeButton("Đóng", null)

        if (!isNew) {
            builder.setNeutralButton("Xóa quy tắc") { _, _ ->
                persistEntryChange(doc, entry, delete = true)
            }
        }
        builder.show()
    }

    private fun persistEntryChange(doc: LorebookDocument, entry: LorebookEntry, delete: Boolean) {
        scope.launch {
            setLoading(true)
            try {
                val updatedRaw = JSONObject(doc.rawJson.toString())
                val entriesObj = updatedRaw.optJSONObject("entries") ?: JSONObject().also {
                    updatedRaw.put("entries", it)
                }
                if (delete) {
                    entriesObj.remove(entry.uid)
                } else {
                    entriesObj.put(entry.uid, CardStudioApiClient.entryToJson(entry))
                }
                api.saveLorebook(doc.name, updatedRaw)
                val nextEntries = if (delete) {
                    doc.entries.filterNot { it.uid == entry.uid }
                } else {
                    val replaced = doc.entries.any { it.uid == entry.uid }
                    val list = if (replaced) {
                        doc.entries.map { if (it.uid == entry.uid) entry else it }
                    } else {
                        doc.entries + entry
                    }
                    list.sortedWith(compareBy<LorebookEntry> { it.order }.thenBy { it.uid.toIntOrNull() ?: Int.MAX_VALUE })
                }
                currentDoc = LorebookDocument(doc.name, updatedRaw, nextEntries)
                updateBookHeaderCount()
                applyFilterAndRender()
                onLorebooksMutated()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi lưu quy tắc: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun updateBookHeaderCount() {
        val doc = currentDoc ?: return
        val summary = books.find { it.fileId == doc.name }
        val label = summary?.name ?: doc.name
        btnSelect.text = "$label (${doc.entries.size})"
        btnSelect.contentDescription = "Chọn sổ tay: $label, ${doc.entries.size} quy tắc"
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Đã sao chép vào bộ nhớ tạm.", Toast.LENGTH_SHORT).show()
    }

    private fun setLoading(loading: Boolean) {
        loadingBar.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private class LorebookEntryAdapter(
        private val onEdit: (LorebookEntry) -> Unit,
        private val onOpenActions: (LorebookEntry) -> Unit,
        private val onToggleEnabled: (LorebookEntry, Boolean) -> Unit,
        private val onToggleConstant: (LorebookEntry) -> Unit
    ) : ListAdapter<LorebookEntry, LorebookEntryAdapter.VH>(DIFF) {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.lore_entry_title)
            val meta: TextView = view.findViewById(R.id.lore_entry_meta)
            val toggle: MaterialSwitch = view.findViewById(R.id.lore_entry_switch)
            val btnConstant: Button = view.findViewById(R.id.btn_lore_entry_constant)
            var boundEntry: LorebookEntry? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_lorebook_entry, parent, false)
            val holder = VH(view)
            ViewCompat.setAccessibilityHeading(holder.title, true)
            ViewCompat.addAccessibilityAction(holder.title, "Tùy chọn quy tắc") { _, _ ->
                holder.boundEntry?.let(onOpenActions)
                true
            }
            return holder
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = getItem(position)
            val displayTitle = entry.comment.ifBlank {
                entry.keys.firstOrNull() ?: "Không có tiêu đề"
            }
            val keysPreview = if (entry.keys.isEmpty()) "Không có từ khóa" else entry.keys.take(4).joinToString(", ")
            val contentPreview = entry.content.trim().replace("\n", " ").take(90)
            val metaText = if (contentPreview.isNotBlank()) {
                "Thứ tự ${entry.order} · $keysPreview\n$contentPreview"
            } else {
                "Thứ tự ${entry.order} · $keysPreview"
            }

            holder.boundEntry = entry
            holder.title.text = displayTitle
            holder.title.contentDescription = "$displayTitle. Chạm để chỉnh sửa, nhấn giữ để mở tùy chọn."
            holder.title.setOnClickListener { onEdit(entry) }
            holder.title.setOnLongClickListener {
                onOpenActions(entry)
                true
            }

            holder.meta.text = metaText

            holder.toggle.setOnCheckedChangeListener(null)
            holder.toggle.isChecked = !entry.disabled
            holder.toggle.contentDescription = "Bật quy tắc $displayTitle"
            holder.toggle.setOnCheckedChangeListener { _, isChecked ->
                onToggleEnabled(entry, isChecked)
            }

            holder.btnConstant.text = if (entry.constant) "Hằng số: BẬT" else "Hằng số: TẮT"
            holder.btnConstant.contentDescription = if (entry.constant) {
                "Hằng số đang bật cho $displayTitle"
            } else {
                "Hằng số đang tắt cho $displayTitle"
            }
            holder.btnConstant.setTextColor(
                holder.itemView.context.getColor(
                    if (entry.constant) R.color.warning else R.color.cs_text_secondary
                )
            )
            holder.btnConstant.setOnClickListener { onToggleConstant(entry) }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<LorebookEntry>() {
                override fun areItemsTheSame(oldItem: LorebookEntry, newItem: LorebookEntry): Boolean {
                    return oldItem.uid == newItem.uid
                }

                override fun areContentsTheSame(oldItem: LorebookEntry, newItem: LorebookEntry): Boolean {
                    return oldItem.comment == newItem.comment &&
                        oldItem.keys == newItem.keys &&
                        oldItem.secondaryKeys == newItem.secondaryKeys &&
                        oldItem.content == newItem.content &&
                        oldItem.constant == newItem.constant &&
                        oldItem.disabled == newItem.disabled &&
                        oldItem.selective == newItem.selective &&
                        oldItem.useRegex == newItem.useRegex &&
                        oldItem.order == newItem.order &&
                        oldItem.position == newItem.position &&
                        oldItem.depth == newItem.depth &&
                        oldItem.probability == newItem.probability
                }
            }
        }
    }
}
