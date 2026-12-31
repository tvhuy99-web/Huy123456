package com.jiuguan.sillytavern

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.text.InputType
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

    private val selectiveLogicLabels = listOf(
        "AND ANY (0)",
        "NOT ALL (1)",
        "NOT ANY (2)",
        "AND ALL (3)"
    )

    private val roleLabels = listOf(
        "Hệ thống (0)",
        "Người dùng (1)",
        "Trợ lý (2)"
    )

    private val screenHeading: TextView = root.findViewById(R.id.lore_screen_heading)
    private val btnSelect: Button = root.findViewById(R.id.btn_lore_select)
    private val btnOptions: Button = root.findViewById(R.id.btn_lore_options)
    private val btnFilter: Button = root.findViewById(R.id.btn_lore_filter)
    private val btnAddEntry: Button = root.findViewById(R.id.btn_lore_add_entry)
    private val loadingBar: ProgressBar = root.findViewById(R.id.lore_loading)
    private val emptyState: TextView = root.findViewById(R.id.lore_empty_state)
    private val recyclerView: RecyclerView = root.findViewById(R.id.lore_entries_recycler)

    private var books: List<LorebookSummary> = emptyList()
    private var globalLorebooks: Set<String> = emptySet()
    private var currentDoc: LorebookDocument? = null
    private var lastFilteredEntries: List<LorebookEntry> = emptyList()
    private var filterMode: FilterMode = FilterMode.ALL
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
                globalLorebooks = try {
                    api.getGlobalLorebooks()
                } catch (_: Exception) {
                    globalLorebooks
                }
                books = list
                hasLoadedOnce = true
                if (list.isEmpty()) {
                    currentDoc = null
                    lastFilteredEntries = emptyList()
                    btnSelect.text = "Chưa có sổ tay"
                    btnSelect.contentDescription = "Chọn sổ tay: Chưa có sổ tay"
                    btnFilter.text = "Lọc: ${filterMode.label} (0 / 0)"
                    btnAddEntry.visibility = View.GONE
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
                updateBookHeaderCount()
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
            btnAddEntry.visibility = View.GONE
            return
        }
        val filtered = doc.entries.filter { entry ->
            when (filterMode) {
                FilterMode.ALL -> true
                FilterMode.ENABLED -> !entry.disabled
                FilterMode.DISABLED -> entry.disabled
                FilterMode.CONSTANT -> entry.constant
            }
        }
        lastFilteredEntries = filtered
        btnFilter.text = "Lọc: ${filterMode.label} (${filtered.size} / ${doc.entries.size})"
        btnAddEntry.visibility = if (doc.entries.isEmpty()) View.VISIBLE else View.GONE
        adapter.submitList(filtered)
        if (filtered.isEmpty()) {
            emptyState.text = if (doc.entries.isEmpty()) {
                "Sổ tay này chưa có quy tắc nào."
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
            items = books.map { item ->
                if (item.fileId in globalLorebooks || item.name in globalLorebooks) {
                    "${item.name} [Toàn cầu]"
                } else {
                    item.name
                }
            },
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

    private fun isBookGlobal(bookId: String): Boolean {
        return bookId in globalLorebooks
    }

    private fun toggleCurrentBookGlobal() {
        val doc = currentDoc ?: return
        val nextGlobal = !isBookGlobal(doc.name)
        scope.launch {
            setLoading(true)
            try {
                globalLorebooks = api.setGlobalLorebook(doc.name, nextGlobal)
                updateBookHeaderCount()
                onLorebooksMutated()
                Toast.makeText(
                    context,
                    if (nextGlobal) "Đã bật áp dụng toàn cầu cho \"${doc.name}\"." else "Đã bỏ áp dụng toàn cầu cho \"${doc.name}\".",
                    Toast.LENGTH_SHORT
                ).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi cập nhật toàn cầu: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                setLoading(false)
            }
        }
    }

    private fun showOptionsMenu() {
        val doc = currentDoc
        val options = mutableListOf(
            "Tạo mới sổ tay",
            "Nhập từ tệp JSON",
            "Nhập JSON (dán văn bản)"
        )
        if (doc != null) {
            options.add("Đổi tên")
            options.add("Nhân bản")
            if (books.size > 1) {
                options.add("Gộp từ sổ tay khác")
            }
            options.add(if (isBookGlobal(doc.name)) "Bỏ áp dụng toàn cầu" else "Áp dụng toàn cầu")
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
                    "Đổi tên" -> doc?.let { d ->
                        promptBookName("Đổi tên sổ tay", d.name) { newName -> renameBook(d, newName) }
                    }
                    "Nhân bản" -> doc?.let { d ->
                        promptBookName("Nhân bản sổ tay", "${d.name} (Bản sao)") { newName -> duplicateBook(d, newName) }
                    }
                    "Gộp từ sổ tay khác" -> openMergeDialog()
                    "Áp dụng toàn cầu", "Bỏ áp dụng toàn cầu" -> toggleCurrentBookGlobal()
                    "Xuất tệp JSON" -> promptExportCurrentBook()
                    "Sao chép JSON" -> doc?.let { copyToClipboard(it.name, it.rawJson.toString(2)) }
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
        val actions = arrayOf(
            "Tạo mới quy tắc",
            "Nhân bản quy tắc",
            "Sao chép nội dung",
            "Xóa"
        )
        AlertDialog.Builder(context)
            .setTitle("Tùy chọn cho $title")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> openNewEntryDialog(defaultOrder = entry.order)
                    1 -> duplicateEntry(doc, entry)
                    2 -> copyToClipboard(title, entry.content)
                    3 -> persistEntryChange(doc, entry, delete = true)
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
                val wasGlobal = isBookGlobal(doc.name)
                api.saveLorebook(newName, doc.rawJson)
                api.deleteLorebook(doc.name)
                if (wasGlobal) {
                    api.setGlobalLorebook(doc.name, false)
                    globalLorebooks = api.setGlobalLorebook(newName, true)
                }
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
                        if (isBookGlobal(doc.name)) {
                            globalLorebooks = api.setGlobalLorebook(doc.name, false)
                        }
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

    private fun promptExportCurrentBook() {
        val doc = currentDoc ?: return
        val defaultName = doc.name.replace(Regex("[^a-zA-Z0-9._\\-\\p{L} ]"), "_").ifBlank { "lorebook" }
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val input = EditText(context).apply {
            setText(defaultName)
            hint = "Nhập tên tệp (không cần .json)"
            isSingleLine = true
        }
        val holder = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(context)
            .setTitle("Xuất Sổ tay Thế giới (JSON)")
            .setView(holder)
            .setPositiveButton("Xuất") { _, _ ->
                val chosen = input.text.toString().trim().removeSuffix(".json")
                    .replace(Regex("[^a-zA-Z0-9._\\-\\p{L} ]"), "_")
                    .ifBlank { defaultName }
                exportCurrentBook(doc, chosen)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun exportCurrentBook(doc: LorebookDocument, fileBaseName: String) {
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "SillyTavern"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val out = File(dir, "$fileBaseName.json")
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
                    minLines = 5
                }
            }
            container.addView(tv)
            container.addView(et)
            return et
        }

        fun addSpinner(label: String, options: List<String>, selectedIndex: Int): Spinner {
            val tv = TextView(context).apply {
                text = label
                textSize = 13f
            }
            val sp = Spinner(context).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
                setSelection(selectedIndex.coerceIn(0, options.lastIndex))
            }
            container.addView(tv)
            container.addView(sp)
            return sp
        }

        val inputComment = addField("Tiêu đề (Bình luận)", entry.comment)
        val inputKeys = addField("Từ khóa chính (phân cách bằng dấu phẩy)", entry.keys.joinToString(", "))
        val inputSecondary = addField("Từ khóa phụ (phân cách bằng dấu phẩy)", entry.secondaryKeys.joinToString(", "))
        val inputContent = addField("Nội dung", entry.content, multiLine = true)

        val posSpinner = addSpinner("Vị trí chèn", positionLabels, entry.position)
        val logicSpinner = addSpinner("Logic chọn lọc (Selective Logic)", selectiveLogicLabels, entry.selectiveLogic)
        val roleSpinner = addSpinner("Vai trò chèn (Role)", roleLabels, entry.role)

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
        val checkExcludeRec = CheckBox(context).apply {
            text = "Loại trừ đệ quy (Exclude Recursion)"
            isChecked = entry.excludeRecursion
        }
        val checkPreventRec = CheckBox(context).apply {
            text = "Chặn đệ quy (Prevent Recursion)"
            isChecked = entry.preventRecursion
        }
        val checkDelayRec = CheckBox(context).apply {
            text = "Trì hoãn đệ quy (Delay Until Recursion)"
            isChecked = entry.delayUntilRecursion
        }
        container.addView(checkEnabled)
        container.addView(checkConstant)
        container.addView(checkSelective)
        container.addView(checkRegex)
        container.addView(checkExcludeRec)
        container.addView(checkPreventRec)
        container.addView(checkDelayRec)

        val inputOrder = addField("Thứ tự chèn (Order)", entry.order.toString(), numeric = true)
        val inputDepth = addField("Độ sâu (Depth)", entry.depth.toString(), numeric = true)
        val inputProb = addField("Xác suất (%)", entry.probability.toString(), numeric = true)
        val inputSticky = addField("Sticky (Duy trì số lượt)", entry.sticky.toString(), numeric = true)
        val inputCooldown = addField("Cooldown (Hồi chiêu số lượt)", entry.cooldown.toString(), numeric = true)
        val inputDelay = addField("Delay (Trễ số lượt)", entry.delay.toString(), numeric = true)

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
                    selectiveLogic = logicSpinner.selectedItemPosition,
                    role = roleSpinner.selectedItemPosition,
                    excludeRecursion = checkExcludeRec.isChecked,
                    preventRecursion = checkPreventRec.isChecked,
                    delayUntilRecursion = checkDelayRec.isChecked,
                    order = inputOrder.text.toString().toIntOrNull() ?: entry.order,
                    depth = inputDepth.text.toString().toIntOrNull() ?: entry.depth,
                    probability = (inputProb.text.toString().toIntOrNull() ?: entry.probability).coerceIn(0, 100),
                    sticky = (inputSticky.text.toString().toIntOrNull() ?: entry.sticky).coerceAtLeast(0),
                    cooldown = (inputCooldown.text.toString().toIntOrNull() ?: entry.cooldown).coerceAtLeast(0),
                    delay = (inputDelay.text.toString().toIntOrNull() ?: entry.delay).coerceAtLeast(0)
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
        val baseName = summary?.name ?: doc.name
        val globalSuffix = if (isBookGlobal(doc.name)) " [Toàn cầu]" else ""
        btnSelect.text = "$baseName$globalSuffix (${doc.entries.size})"
        btnSelect.contentDescription = "Chọn sổ tay: $baseName$globalSuffix, ${doc.entries.size} quy tắc"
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
    ) : ListAdapter<LorebookEntry, LorebookEntryAdapter.Holder>(DIFF) {

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val toggle: MaterialSwitch = view.findViewById(R.id.lore_entry_switch)
            val title: TextView = view.findViewById(R.id.lore_entry_title)
            val content: TextView = view.findViewById(R.id.lore_entry_content)
            val constantBtn: Button = view.findViewById(R.id.btn_lore_entry_constant)
            var boundEntry: LorebookEntry? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_lorebook_entry, parent, false)
            val holder = Holder(view)
            ViewCompat.setAccessibilityHeading(holder.title, true)
            ViewCompat.addAccessibilityAction(holder.title, "Tùy chọn quy tắc") { _, _ ->
                holder.boundEntry?.let { onOpenActions(it) }
                true
            }
            return holder
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = getItem(position)
            holder.boundEntry = item
            val ctx = holder.itemView.context
            val titleText = item.comment.ifBlank { item.keys.firstOrNull() ?: "Không có tiêu đề" }
            val enabled = !item.disabled

            holder.toggle.setOnCheckedChangeListener(null)
            holder.toggle.isChecked = enabled
            holder.toggle.contentDescription = if (enabled) "Đã chọn" else "Chưa chọn"
            holder.toggle.setOnCheckedChangeListener { _, isChecked ->
                onToggleEnabled(item, isChecked)
            }

            holder.title.text = titleText
            holder.title.setTextColor(
                ctx.getColor(if (enabled) R.color.cs_text_primary else R.color.cs_text_secondary)
            )
            holder.title.contentDescription = titleText
            holder.title.setOnClickListener { onEdit(item) }
            holder.title.setOnLongClickListener {
                onOpenActions(item)
                true
            }

            holder.content.text = item.content.ifBlank { "(Trống)" }
            holder.content.setTextColor(
                ctx.getColor(if (item.content.isNotBlank()) R.color.cs_text_primary else R.color.cs_text_secondary)
            )

            holder.constantBtn.text = if (item.constant) "Hằng số: BẬT" else "Hằng số: TẮT"
            holder.constantBtn.setTextColor(
                ctx.getColor(if (item.constant) R.color.cs_accent_sky else R.color.cs_text_secondary)
            )
            holder.constantBtn.contentDescription = if (item.constant) "Hằng số: BẬT" else "Hằng số: TẮT"
            holder.constantBtn.setOnClickListener { onToggleConstant(item) }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<LorebookEntry>() {
                override fun areItemsTheSame(oldItem: LorebookEntry, newItem: LorebookEntry): Boolean {
                    return oldItem.uid == newItem.uid
                }

                override fun areContentsTheSame(oldItem: LorebookEntry, newItem: LorebookEntry): Boolean {
                    return oldItem == newItem
                }
            }
        }
    }
}
