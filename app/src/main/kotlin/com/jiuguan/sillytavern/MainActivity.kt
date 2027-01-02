package com.jiuguan.sillytavern

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Base64
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private enum class MainTab(val index: Int, val label: String) {
        CHARACTERS(0, "Nhân vật"),
        PRESET(1, "Preset"),
        LOREBOOKS(2, "Sổ tay Thế giới"),
        CHAT(3, "Trò chuyện"),
        SETTINGS(4, "Cài đặt")
    }

    private enum class NativeImportTarget {
        CHARACTER,
        LOREBOOK,
        CHAT_HISTORY
    }

    private data class PendingChatLaunch(
        val avatar: String,
        val chatFileName: String? = null,
        val startNew: Boolean = false,
        val greetingIndex: Int = -1
    )

    private lateinit var webView: WebView
    private var speechBridge: AndroidSpeechBridge? = null
    private var backgroundGenerationActive = false
    private var activityResumed = false
    private var webViewSuspended = false
    private lateinit var progressBar: ProgressBar
    private lateinit var fullscreenContainer: FrameLayout

    private lateinit var mainTabs: TabLayout
    private lateinit var btnExitRawMode: Button
    private lateinit var webViewHost: LinearLayout
    private lateinit var chatToolbar: LinearLayout
    private lateinit var btnChatBackLobby: Button
    private lateinit var chatActiveCharacter: TextView
    private lateinit var btnChatQuickSwitch: Button
    private lateinit var panelCharacters: View
    private lateinit var panelLorebooks: View
    private lateinit var panelChatLobby: View
    private lateinit var panelSettings: View

    private val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var apiClient: CardStudioApiClient
    private lateinit var characterController: CharacterTabController
    private lateinit var lorebookController: LorebookTabController
    private lateinit var chatLobbyController: ChatLobbyController

    private var currentTab: MainTab = MainTab.CHARACTERS
    private var activeWebViewMode: String = "chat"
    private var chatLobbyActive: Boolean = true
    private var inSettingsWebOverlay: Boolean = false
    private var webBridgeReady: Boolean = false
    private var pendingChatLaunch: PendingChatLaunch? = null
    private var waitingQuickSwitchDialog: Boolean = false
    private var pendingImportTarget: NativeImportTarget? = null

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val data = result.data!!
            val uris = mutableListOf<Uri>()
            val clipData = data.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i).uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            if (uris.isNotEmpty()) {
                fileUploadCallback?.onReceiveValue(uris.toTypedArray())
            } else {
                fileUploadCallback?.onReceiveValue(null)
            }
        } else {
            fileUploadCallback?.onReceiveValue(null)
        }
        fileUploadCallback = null
    }

    private val nativeImportLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pendingImportTarget
        pendingImportTarget = null
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        val fileName = resolveFileName(uri)
        when (target) {
            NativeImportTarget.CHARACTER -> characterController.handleImportedFile(uri, fileName)
            NativeImportTarget.LOREBOOK -> lorebookController.handleImportedFile(uri, fileName)
            NativeImportTarget.CHAT_HISTORY -> chatLobbyController.handleImportedChatFile(uri, fileName)
            null -> {}
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = findViewById(R.id.webview)
        progressBar = findViewById(R.id.progress_bar)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
        mainTabs = findViewById(R.id.cs_main_tabs)
        btnExitRawMode = findViewById(R.id.btn_exit_raw_mode)
        webViewHost = findViewById(R.id.webview_host)
        chatToolbar = findViewById(R.id.chat_toolbar)
        btnChatBackLobby = findViewById(R.id.btn_chat_back_lobby)
        chatActiveCharacter = findViewById(R.id.chat_active_character)
        btnChatQuickSwitch = findViewById(R.id.btn_chat_quick_switch)
        panelCharacters = findViewById(R.id.panel_characters)
        panelLorebooks = findViewById(R.id.panel_lorebooks)
        panelChatLobby = findViewById(R.id.panel_chat_lobby)
        panelSettings = findViewById(R.id.panel_settings)

        val serverUrl = intent.getStringExtra("server_url") ?: "http://127.0.0.1:8001"
        apiClient = CardStudioApiClient(serverUrl)

        setupCardStudioControllers()
        setupCardStudioNavigation()
        ViewCompat.setAccessibilityHeading(findViewById(R.id.cs_brand_title), true)
        ViewCompat.setAccessibilityHeading(chatActiveCharacter, true)
        setupSettingsPanel()
        setupWebView()
        AiStudioOpenAiBridge.attach(this)

        selectMainTab(MainTab.CHARACTERS)
        webView.loadUrl(serverUrl)
    }

    private fun setupCardStudioControllers() {
        characterController = CharacterTabController(
            context = this,
            root = panelCharacters,
            api = apiClient,
            scope = mainScope,
            onRequestImportFile = { launchNativeImport(NativeImportTarget.CHARACTER) },
            onOpenCharacterChat = { avatar, name -> openCharacterInChat(avatar, name) },
            onOpenLorebook = { worldName ->
                selectMainTab(MainTab.LOREBOOKS)
                lorebookController.openBookByName(worldName)
            },
            onCharactersMutated = { callBridge("window.__stCardStudioBridge?.syncCharacters();") },
            onBeforeDeleteCharacter = { avatar ->
                val avJson = JSONObject.quote(avatar)
                callBridge("window.__stCardStudioBridge?.closeChatIfMatching($avJson, '');")
            }
        )

        lorebookController = LorebookTabController(
            context = this,
            root = panelLorebooks,
            api = apiClient,
            scope = mainScope,
            onRequestImportFile = { launchNativeImport(NativeImportTarget.LOREBOOK) },
            onLorebooksMutated = { callBridge("window.__stCardStudioBridge?.syncLorebooks();") }
        )

        chatLobbyController = ChatLobbyController(
            context = this,
            root = panelChatLobby,
            api = apiClient,
            scope = mainScope,
            onRequestImportChat = { launchNativeImport(NativeImportTarget.CHAT_HISTORY) },
            onOpenChat = { avatar, name, chatFileName, startNew, greetingIndex ->
                openCharacterInChat(avatar, name, chatFileName, startNew, greetingIndex)
            },
            onChatDeleted = { avatar, deletedFileName ->
                val avJson = JSONObject.quote(avatar)
                val fileJson = JSONObject.quote(deletedFileName.orEmpty())
                callBridge("window.__stCardStudioBridge?.closeChatIfMatching($avJson, $fileJson);")
            }
        )
    }

    private fun setupCardStudioNavigation() {
        mainTabs.removeAllTabs()
        MainTab.values().forEach { tab ->
            mainTabs.addTab(mainTabs.newTab().setText(tab.label))
        }
        mainTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val target = MainTab.values().getOrNull(tab.position) ?: MainTab.CHARACTERS
                applyMainTab(target)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {
                val target = MainTab.values().getOrNull(tab.position) ?: MainTab.CHARACTERS
                if (target == MainTab.SETTINGS && inSettingsWebOverlay) {
                    applyMainTab(MainTab.SETTINGS)
                } else if (target == MainTab.CHAT && !chatLobbyActive) {
                    showChatLobby(refresh = true)
                }
            }
        })

        btnExitRawMode.setOnClickListener {
            inSettingsWebOverlay = false
            btnExitRawMode.visibility = View.GONE
            mainTabs.visibility = View.VISIBLE
            selectMainTab(MainTab.SETTINGS)
        }

        btnChatBackLobby.setOnClickListener {
            showChatLobby(refresh = true)
        }
        btnChatQuickSwitch.setOnClickListener {
            if (!webBridgeReady) {
                Toast.makeText(this, "Đang tải cấu hình từ SillyTavern...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            waitingQuickSwitchDialog = true
            callBridge("window.__stCardStudioBridge?.requestQuickSwitchState();")
        }
    }

    private fun setupSettingsPanel() {
        ViewCompat.setAccessibilityHeading(panelSettings.findViewById(R.id.settings_screen_heading), true)
        ViewCompat.setAccessibilityHeading(panelSettings.findViewById(R.id.settings_group_st_heading), true)
        ViewCompat.setAccessibilityHeading(panelSettings.findViewById(R.id.settings_group_app_heading), true)
        panelSettings.findViewById<Button>(R.id.btn_setting_persona).setOnClickListener {
            openSettingsWebPanel("persona")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_api).setOnClickListener {
            openSettingsWebPanel("api")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_extensions).setOnClickListener {
            openSettingsWebPanel("extensions")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_formatting).setOnClickListener {
            openSettingsWebPanel("formatting")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_user).setOnClickListener {
            openSettingsWebPanel("user")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_raw_st).setOnClickListener {
            openSettingsWebPanel("raw")
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_android_app).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        panelSettings.findViewById<Button>(R.id.btn_setting_diagnostics).setOnClickListener {
            showDiagnosticsDialog()
        }
    }

    private fun selectMainTab(tab: MainTab) {
        val tabObj = mainTabs.getTabAt(tab.index)
        if (tabObj != null && !tabObj.isSelected) {
            tabObj.select()
        } else {
            applyMainTab(tab)
        }
    }

    private fun applyMainTab(tab: MainTab) {
        currentTab = tab
        inSettingsWebOverlay = false
        btnExitRawMode.visibility = View.GONE
        mainTabs.visibility = View.VISIBLE

        panelCharacters.visibility = if (tab == MainTab.CHARACTERS) View.VISIBLE else View.GONE
        panelLorebooks.visibility = if (tab == MainTab.LOREBOOKS) View.VISIBLE else View.GONE
        panelSettings.visibility = if (tab == MainTab.SETTINGS) View.VISIBLE else View.GONE

        val showLobby = tab == MainTab.CHAT && chatLobbyActive
        panelChatLobby.visibility = if (showLobby) View.VISIBLE else View.GONE

        val showWeb = tab == MainTab.PRESET || (tab == MainTab.CHAT && !chatLobbyActive)
        webViewHost.visibility = if (showWeb) View.VISIBLE else View.GONE
        chatToolbar.visibility = if (tab == MainTab.CHAT && !chatLobbyActive) View.VISIBLE else View.GONE

        when (tab) {
            MainTab.CHARACTERS -> characterController.ensureLoaded()
            MainTab.LOREBOOKS -> lorebookController.ensureLoaded()
            MainTab.PRESET -> setWebViewMode("preset")
            MainTab.CHAT -> {
                if (chatLobbyActive) {
                    chatLobbyController.reloadLobby()
                } else {
                    setWebViewMode("chat")
                }
            }
            MainTab.SETTINGS -> {}
        }
    }

    private fun showChatLobby(refresh: Boolean = true) {
        chatLobbyActive = true
        if (currentTab != MainTab.CHAT) {
            selectMainTab(MainTab.CHAT)
            return
        }
        panelChatLobby.visibility = View.VISIBLE
        webViewHost.visibility = View.GONE
        chatToolbar.visibility = View.GONE
        if (refresh) {
            chatLobbyController.reloadLobby()
        }
    }

    private fun openSettingsWebPanel(mode: String) {
        inSettingsWebOverlay = true
        panelCharacters.visibility = View.GONE
        panelLorebooks.visibility = View.GONE
        panelChatLobby.visibility = View.GONE
        panelSettings.visibility = View.GONE
        webViewHost.visibility = View.VISIBLE
        chatToolbar.visibility = View.GONE
        btnExitRawMode.text = if (mode == "raw") "Quay lại Card Studio" else "Quay lại Cài đặt"
        btnExitRawMode.visibility = View.VISIBLE
        mainTabs.visibility = if (mode == "raw") View.GONE else View.VISIBLE
        setWebViewMode(mode)
    }

    private fun setWebViewMode(mode: String) {
        activeWebViewMode = mode
        callBridge("window.__stCardStudioBridge?.setMode(${JSONObject.quote(mode)});")
    }

    private fun dispatchChatLaunchToBridge(launch: PendingChatLaunch) {
        val opts = JSONObject()
        if (!launch.chatFileName.isNullOrBlank()) {
            opts.put("chatFileName", launch.chatFileName)
        }
        if (launch.startNew) {
            opts.put("startNew", true)
        }
        if (launch.greetingIndex >= 0) {
            opts.put("greetingIndex", launch.greetingIndex)
        }
        callBridge(
            "window.__stCardStudioBridge?.openCharacterChat(${JSONObject.quote(launch.avatar)}, $opts);"
        )
    }

    private fun openCharacterInChat(
        avatar: String,
        name: String,
        chatFileName: String? = null,
        startNew: Boolean = false,
        greetingIndex: Int = -1
    ) {
        chatActiveCharacter.text = name.ifBlank { "Trò chuyện" }
        chatLobbyActive = false
        selectMainTab(MainTab.CHAT)
        val launch = PendingChatLaunch(avatar, chatFileName, startNew, greetingIndex)
        if (webBridgeReady) {
            pendingChatLaunch = null
            dispatchChatLaunchToBridge(launch)
        } else {
            pendingChatLaunch = launch
            Toast.makeText(this, "Đang kết nối phiên trò chuyện...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun callBridge(js: String) {
        if (isFinishing || isDestroyed) return
        webView.evaluateJavascript(js, null)
    }

    private fun launchNativeImport(target: NativeImportTarget) {
        pendingImportTarget = target
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            nativeImportLauncher.launch(Intent.createChooser(intent, "Chọn tệp để nhập"))
        } catch (e: Exception) {
            pendingImportTarget = null
            Toast.makeText(this, "Không thể mở trình chọn tệp: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resolveFileName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "import.json"
    }

    private fun showDiagnosticsDialog() {
        val saved = try { JSONArray(DiagnosticStore.snapshot(applicationContext)) }
        catch (_: Exception) { JSONArray() }
        val items = mutableListOf<String>()
        for (index in maxOf(0, saved.length() - 35) until saved.length()) {
            val item = saved.optJSONObject(index) ?: continue
            if (item.optString("level") !in listOf("error", "warn")) continue
            val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date(item.optLong("timestamp")))
            items.add("[$at] [${item.optString("source")}] ${item.optString("message")}")
        }
        val report = if (items.isEmpty()) "Chưa có nhật ký lỗi được ghi nhận."
        else items.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle("Nhật ký gỡ lỗi")
            .setMessage(report)
            .setPositiveButton("Sao chép") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Nhật ký gỡ lỗi", report))
                Toast.makeText(this, "Đã sao chép nhật ký.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }


    private fun parseOptionPairs(arr: JSONArray?): List<Pair<String, String>> {
        if (arr == null) return emptyList()
        val list = ArrayList<Pair<String, String>>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val value = o.optString("value", "")
            val label = o.optString("label", value).ifBlank { value }
            list.add(value to label)
        }
        return list
    }

    private fun showQuickSwitchDialog(stateJson: String) {
        val state = try { JSONObject(stateJson) } catch (_: Exception) {
            Toast.makeText(this, "Không đọc được trạng thái chuyển nhanh.", Toast.LENGTH_SHORT).show()
            return
        }
        val providerObj = state.optJSONObject("provider") ?: JSONObject()
        val modelObj = state.optJSONObject("model") ?: JSONObject()
        val presetObj = state.optJSONObject("preset") ?: JSONObject()
        val personaObj = state.optJSONObject("persona") ?: JSONObject()

        val providerLabel = providerObj.optString("label", "").ifBlank { "(Chưa chọn)" }
        val modelLabel = modelObj.optString("label", "").ifBlank { "(Chưa chọn)" }
        val presetLabel = presetObj.optString("label", "").ifBlank { "(Mặc định)" }
        val personaLabel = personaObj.optString("currentLabel", "").ifBlank { "(Mặc định)" }

        val rows = arrayOf(
            "Nhà cung cấp: $providerLabel",
            "Mô hình: $modelLabel",
            "Preset: $presetLabel",
            "Hồ sơ nhân vật: $personaLabel"
        )

        AlertDialog.Builder(this)
            .setTitle("Chuyển nhanh cấu hình")
            .setItems(rows) { _, which ->
                when (which) {
                    0 -> showQuickOptionPicker(
                        title = "Chọn nhà cung cấp",
                        options = parseOptionPairs(providerObj.optJSONArray("options")),
                        currentValue = providerObj.optString("value", "")
                    ) { value ->
                        waitingQuickSwitchDialog = true
                        callBridge("window.__stCardStudioBridge?.setQuickProvider(${JSONObject.quote(value)});")
                    }
                    1 -> {
                        val modelOptions = parseOptionPairs(modelObj.optJSONArray("options"))
                        val isInput = modelObj.optBoolean("isInput", false)
                        val curModel = modelObj.optString("value", "")
                        if (isInput || modelOptions.isEmpty()) {
                            promptCustomModelInput(curModel)
                        } else {
                            showQuickModelPicker(modelOptions, curModel)
                        }
                    }
                    2 -> showQuickOptionPicker(
                        title = "Chọn Preset",
                        options = parseOptionPairs(presetObj.optJSONArray("options")),
                        currentValue = presetObj.optString("value", "")
                    ) { value ->
                        waitingQuickSwitchDialog = true
                        callBridge("window.__stCardStudioBridge?.setQuickPreset(${JSONObject.quote(value)});")
                    }
                    3 -> showQuickOptionPicker(
                        title = "Chọn hồ sơ nhân vật (Persona)",
                        options = parseOptionPairs(personaObj.optJSONArray("options")),
                        currentValue = personaObj.optString("currentValue", "")
                    ) { value ->
                        waitingQuickSwitchDialog = true
                        callBridge("window.__stCardStudioBridge?.setQuickPersona(${JSONObject.quote(value)});")
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showQuickOptionPicker(
        title: String,
        options: List<Pair<String, String>>,
        currentValue: String,
        onSelected: (String) -> Unit
    ) {
        if (options.isEmpty()) {
            Toast.makeText(this, "Chưa có mục nào khả dụng.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = options.map { it.second }.toTypedArray()
        val checkedIdx = options.indexOfFirst { it.first == currentValue }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val chosen = options.getOrNull(which)?.first ?: return@setSingleChoiceItems
                dialog.dismiss()
                onSelected(chosen)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showQuickModelPicker(options: List<Pair<String, String>>, currentValue: String) {
        val labels = options.map { it.second }.toTypedArray()
        val checkedIdx = options.indexOfFirst { it.first == currentValue }
        AlertDialog.Builder(this)
            .setTitle("Chọn mô hình")
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val chosen = options.getOrNull(which)?.first ?: return@setSingleChoiceItems
                dialog.dismiss()
                waitingQuickSwitchDialog = true
                callBridge("window.__stCardStudioBridge?.setQuickModel(${JSONObject.quote(chosen)});")
            }
            .setNeutralButton("Nhập tên mô hình") { _, _ ->
                promptCustomModelInput(currentValue)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun promptCustomModelInput(currentValue: String) {
        val input = EditText(this).apply {
            setText(currentValue)
            hint = "Nhập mã mô hình (ví dụ: gemini-2.5-pro)"
            setTextColor(getColor(R.color.cs_text_primary))
            setHintTextColor(getColor(R.color.cs_text_secondary))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Nhập mã mô hình")
            .setView(box)
            .setPositiveButton("Áp dụng") { _, _ ->
                val value = input.text?.toString()?.trim().orEmpty()
                if (value.isNotBlank()) {
                    waitingQuickSwitchDialog = true
                    callBridge("window.__stCardStudioBridge?.setQuickModel(${JSONObject.quote(value)});")
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    inner class CardStudioHostInterface {
        @JavascriptInterface
        fun onWebViewReady() {
            runOnUiThread {
                webBridgeReady = true
                callBridge("window.__stCardStudioBridge?.setMode(${JSONObject.quote(activeWebViewMode)});")
                val pending = pendingChatLaunch
                if (pending != null) {
                    pendingChatLaunch = null
                    dispatchChatLaunchToBridge(pending)
                }
            }
        }

        @JavascriptInterface
        fun onActiveCharacterChanged(name: String, avatar: String) {
            runOnUiThread {
                chatActiveCharacter.text = if (name.isNotBlank()) name else "Trò chuyện"
            }
        }

        @JavascriptInterface
        fun onQuickSwitchSummaryChanged(summary: String) {
            runOnUiThread {
                btnChatQuickSwitch.text = if (summary.isNotBlank()) {
                    summary
                } else {
                    "Chuyển nhanh: Mô hình · Preset · Hồ sơ"
                }
            }
        }

        @JavascriptInterface
        fun onQuickSwitchState(stateJson: String) {
            runOnUiThread {
                if (waitingQuickSwitchDialog) {
                    waitingQuickSwitchDialog = false
                    showQuickSwitchDialog(stateJson)
                }
            }
        }

        @JavascriptInterface
        fun onBridgeResult(action: String, ok: Boolean, detail: String) {
            runOnUiThread {
                if (!ok && detail.isNotBlank()) {
                    Toast.makeText(this@MainActivity, detail, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = false
            useWideViewPort = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            textZoom = 100
            javaScriptCanOpenWindowsAutomatically = true
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
                injectMobileOptimizations(view)
                injectDebugPanel(view)
                injectAndroidAccessibility(view)
                injectBackgroundGeneration(view)
                injectPresetStudio(view)
                injectCharacterStudio(view)
                injectLorebookStudio(view)
                injectExtensionStudio(view)
                injectApiStudio(view)
                injectSettingsStudio(view)
                injectCardStudioBridge(view)
                callBridge("window.__stCardStudioBridge?.setMode(${JSONObject.quote(activeWebViewMode)});")
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                val failedUrl = request?.url?.toString() ?: ""
                val errorCode = error?.errorCode ?: -1
                DiagnosticStore.record(
                    applicationContext, "error", "webview",
                    "Lỗi tải tài nguyên (mã " + errorCode + "): " +
                        (error?.description?.toString() ?: "Không có mô tả từ WebView"),
                    failedUrl,
                    JSONObject()
                        .put("url", failedUrl)
                        .put("method", request?.method ?: "không rõ")
                        .put("errorCode", errorCode)
                        .put("mainFrame", request?.isForMainFrame ?: false)
                        .put("resourceType", resourceTypeFromUrl(failedUrl))
                )
                if (request?.isForMainFrame == true) {
                    view?.loadData(getErrorHtml(), "text/html", "UTF-8")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?, request: WebResourceRequest?, response: WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, response)
                val status = response?.statusCode ?: 0
                if (status >= 400) {
                    val failedUrl = request?.url?.toString() ?: ""
                    DiagnosticStore.record(
                        applicationContext, "warn", "http",
                        "HTTP " + status + " " + (response?.reasonPhrase ?: "Không rõ nguyên nhân"),
                        failedUrl,
                        JSONObject()
                            .put("url", failedUrl)
                            .put("httpStatus", status)
                            .put("method", request?.method ?: "không rõ")
                            .put("mainFrame", request?.isForMainFrame ?: false)
                            .put("resourceType", resourceTypeFromUrl(failedUrl))
                    )
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.contains("127.0.0.1") || url.contains("localhost")) {
                    return false
                }
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                return true
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }
        webView.addJavascriptInterface(DownloadInterface(), "AndroidDownload")
        webView.addJavascriptInterface(AndroidDiagnosticsBridge(applicationContext), "STAndroidDiagnostics")
        webView.addJavascriptInterface(CardStudioHostInterface(), "STCardStudioHost")
        webView.addJavascriptInterface(AndroidGenerationBridge(applicationContext) { active ->
            backgroundGenerationActive = active
            if (!activityResumed) {
                if (active && webViewSuspended) {
                    webView.onResume()
                    webViewSuspended = false
                } else if (!active && !webViewSuspended) {
                    webView.onPause()
                    webViewSuspended = true
                }
            }
        }, "STAndroidGeneration")
        speechBridge = AndroidSpeechBridge(applicationContext) { utteranceId, success, reason ->
            if (!isFinishing && !isDestroyed) {
                val js = "window.__stAndroidTtsComplete?.(" +
                    JSONObject.quote(utteranceId) + "," + success + "," +
                    JSONObject.quote(reason) + ");"
                webView.evaluateJavascript(js, null)
            }
        }.also { bridge ->
            webView.addJavascriptInterface(bridge, "STAndroidTTS")
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            try {
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimetype)
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                request.addRequestHeader("User-Agent", userAgent)
                request.setTitle(fileName)
                request.setDescription("Đang tải xuống...")
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "Đang tải: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Tải thất bại: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                if (message != null) {
                    val level = when (message.messageLevel()) {
                        ConsoleMessage.MessageLevel.ERROR -> "error"
                        ConsoleMessage.MessageLevel.WARNING -> "warn"
                        ConsoleMessage.MessageLevel.DEBUG -> "debug"
                        ConsoleMessage.MessageLevel.LOG -> "log"
                        else -> "info"
                    }
                    DiagnosticStore.record(
                        applicationContext, level, "webview",
                        message.message() ?: "", "${message.sourceId()}:${message.lineNumber()}"
                    )
                }
                return super.onConsoleMessage(message)
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = callback
                try {
                    val contentIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        }
                    }
                    val chooserIntent = Intent.createChooser(contentIntent, "Chọn tệp")
                    fileChooserLauncher.launch(chooserIntent)
                } catch (e: Exception) {
                    try {
                        val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        fileChooserLauncher.launch(Intent.createChooser(fallback, "Chọn tệp"))
                    } catch (e2: Exception) {
                        fileUploadCallback?.onReceiveValue(null)
                        fileUploadCallback = null
                        Toast.makeText(this@MainActivity, "Không thể mở trình chọn tệp", Toast.LENGTH_SHORT).show()
                        return false
                    }
                }
                return true
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
                webView.visibility = View.GONE
            }

            override fun onHideCustomView() {
                fullscreenContainer.removeAllViews()
                fullscreenContainer.visibility = View.GONE
                webView.visibility = View.VISIBLE
                customViewCallback?.onCustomViewHidden()
                customView = null
                customViewCallback = null
            }
        }
    }

    private fun injectCardStudioBridge(view: WebView?) {
        view ?: return
        try {
            val script = assets.open("st-card-studio-bridge.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            view.evaluateJavascript(script, null)
        } catch (error: Exception) {
            android.util.Log.e("CardStudioBridge", "Unable to inject bridge", error)
        }
    }

    private fun injectAndroidAccessibility(view: WebView?) {
        view ?: return
        try {
            val script = assets.open("st-accessibility.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            view.evaluateJavascript(script, null)
        } catch (e: Exception) {
            android.util.Log.e("SillyTavernA11y", "Accessibility script unavailable", e)
        }
    }

    private fun injectBackgroundGeneration(view: WebView?) {
        view ?: return
        try {
            val script = assets.open("st-background-generation.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            view.evaluateJavascript(script, null)
        } catch (error: Exception) {
            android.util.Log.e("BackgroundGeneration", "Unable to install generation bridge", error)
        }
    }

    private fun injectPresetStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-preset-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val script = assets.open("st-preset-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleJs = "(function() {" +
                "if (document.getElementById('st-preset-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-preset-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            val features = assets.open("st-preset-features.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            view.evaluateJavascript(styleJs + "\n" + script + "\n" + features, null)
        } catch (error: Exception) {
            android.util.Log.e("PresetStudio", "Unable to inject Preset Studio", error)
        }
    }

    private fun injectCharacterStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-character-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val js = assets.open("st-character-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleCode = "(function() {" +
                "if (document.getElementById('st-character-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-character-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleCode + "\n" + js, null)
        } catch (error: Exception) {
            android.util.Log.e("CharacterStudio", "Unable to load character studio", error)
        }
    }

    private fun injectLorebookStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-lorebook-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val js = assets.open("st-lorebook-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleCode = "(function() {" +
                "if (document.getElementById('st-lorebook-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-lorebook-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleCode + "\n" + js, null)
        } catch (error: Exception) {
            android.util.Log.e("LorebookStudio", "Unable to load Lorebook Studio", error)
        }
    }

    private fun injectExtensionStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-extension-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val js = assets.open("st-extension-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleCode = "(function() {" +
                "if (document.getElementById('st-extension-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-extension-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleCode + "\n" + js, null)
        } catch (error: Exception) {
            android.util.Log.e("ExtensionStudio", "Unable to load Extension Studio", error)
        }
    }

    private fun injectApiStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-api-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val js = assets.open("st-api-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleCode = "(function() {" +
                "if (document.getElementById('st-api-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-api-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleCode + "\n" + js, null)
        } catch (error: Exception) {
            android.util.Log.e("ApiStudio", "Unable to load API Studio", error)
        }
    }

    private fun injectSettingsStudio(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-settings-studio.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val js = assets.open("st-settings-studio.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleCode = "(function() {" +
                "if (document.getElementById('st-settings-studio-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-settings-studio-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleCode + "\n" + js, null)
        } catch (error: Exception) {
            android.util.Log.e("SettingsStudio", "Unable to load Settings Studio", error)
        }
    }

    private fun injectDebugPanel(view: WebView?) {
        view ?: return
        try {
            val css = assets.open("st-debug-panel.css")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val script = assets.open("st-debug-panel.js")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val styleJs = "(function() {" +
                "if (document.getElementById('st-debug-panel-style')) return;" +
                "var style = document.createElement('style');" +
                "style.id = 'st-debug-panel-style';" +
                "style.textContent = " + JSONObject.quote(css) + ";" +
                "document.head.appendChild(style);" +
                "})();"
            view.evaluateJavascript(styleJs + "\n" + script, null)
        } catch (error: Exception) {
            DiagnosticStore.record(
                applicationContext, "error", "android",
                "Không thể khởi tạo bảng gỡ lỗi: " + (error.message ?: ""), "MainActivity"
            )
            android.util.Log.e("DebugPanel", "Cannot inject debug panel", error)
        }
    }

    private fun resourceTypeFromUrl(url: String): String {
        val path = try { Uri.parse(url).path?.lowercase() ?: "" }
        catch (_: Exception) { "" }
        return when {
            path.endsWith(".js") || path.endsWith(".mjs") -> "JavaScript"
            path.endsWith(".css") -> "CSS"
            path.endsWith(".png") || path.endsWith(".jpg") ||
                path.endsWith(".jpeg") || path.endsWith(".webp") ||
                path.endsWith(".gif") || path.endsWith(".svg") -> "Hình ảnh"
            path.endsWith(".woff") || path.endsWith(".woff2") ||
                path.endsWith(".ttf") -> "Phông chữ"
            path.endsWith(".mp3") || path.endsWith(".wav") ||
                path.endsWith(".ogg") -> "Âm thanh"
            path.endsWith(".mp4") || path.endsWith(".webm") -> "Video"
            else -> "Không xác định (WebView)"
        }
    }

    private fun injectMobileOptimizations(view: WebView?) {
        view ?: return
        val css = """
            html, body {
                overflow-x: hidden !important;
                -webkit-overflow-scrolling: touch !important;
                overscroll-behavior: contain !important;
            }
            #top-bar, .topBar {
                flex-wrap: nowrap !important;
                overflow-x: auto !important;
                -webkit-overflow-scrolling: touch !important;
                gap: 2px !important;
                padding: 4px 8px !important;
            }
            #top-bar .fa-solid, #top-bar .fa-fw,
            #top-settings-holder .fa-solid, #top-settings-holder .fa-fw,
            .topBar i {
                font-size: 16px !important;
            }
            #top-bar button, #top-settings-holder button,
            .topBar button {
                padding: 6px !important;
                min-width: 32px !important;
                min-height: 32px !important;
            }
            #chat {
                max-width: 100% !important;
                padding: 8px !important;
            }
            .mes {
                padding: 10px 12px !important;
                margin: 4px 0 !important;
                border-radius: 12px !important;
            }
            .mes_text {
                font-size: 15px !important;
                line-height: 1.5 !important;
            }
            #send_form, #form_sheld {
                padding: 6px 8px !important;
                gap: 4px !important;
            }
            #send_textarea {
                font-size: 16px !important;
                min-height: 40px !important;
                max-height: 120px !important;
                border-radius: 20px !important;
                padding: 10px 16px !important;
            }
            #send_but, .send_button {
                min-width: 44px !important;
                min-height: 44px !important;
                border-radius: 50% !important;
            }
            #left-nav-panel, #right-nav-panel,
            .drawer-content {
                width: 100vw !important;
                max-width: 100vw !important;
            }
            .character_select, .bogus_folder_select {
                padding: 10px 12px !important;
                min-height: 60px !important;
            }
            .popup, .dialogue_popup, dialog {
                width: 95vw !important;
                max-width: 95vw !important;
                max-height: 90vh !important;
                margin: auto !important;
                border-radius: 16px !important;
            }
            .range-block, .wide100p {
                max-width: 100% !important;
            }
            #version_display_welcome {
                font-size: 14px !important;
            }
            ::-webkit-scrollbar {
                width: 3px !important;
            }
            ::-webkit-scrollbar-thumb {
                background: rgba(255,255,255,0.15) !important;
                border-radius: 2px !important;
            }
            #form_sheld {
                padding-bottom: max(6px, env(safe-area-inset-bottom)) !important;
            }
        """.trimIndent().replace("\n", " ").replace("\"", "\\\"")

        val js = """
            (function() {
                if (document.getElementById('st-mobile-css')) return;
                var style = document.createElement('style');
                style.id = 'st-mobile-css';
                style.textContent = "$css";
                document.head.appendChild(style);
                if (!document.querySelector('meta[name=viewport]')) {
                    var meta = document.createElement('meta');
                    meta.name = 'viewport';
                    meta.content = 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';
                    document.head.appendChild(meta);
                }
                document.body.style.overscrollBehavior = 'contain';
                var chat = document.getElementById('chat');
                if (chat) {
                    chat.style.webkitOverflowScrolling = 'touch';
                    chat.style.overscrollBehavior = 'contain';
                }
            })();
        """.trimIndent()

        view.evaluateJavascript(js, null)
        injectDownloadInterceptor(view)
    }

    private fun injectDownloadInterceptor(view: WebView?) {
        view ?: return
        val downloadJs = """
            (function() {
                if (window._downloadInterceptorInstalled) return;
                window._downloadInterceptorInstalled = true;
                var origCreateElement = document.createElement.bind(document);
                document.createElement = function(tag) {
                    var el = origCreateElement(tag);
                    if (tag.toLowerCase() === 'a') {
                        var origClick = el.click.bind(el);
                        el.click = function() {
                            if (el.href && el.href.startsWith('blob:') && el.download) {
                                var fileName = el.download || 'download';
                                fetch(el.href).then(function(r) { return r.blob(); }).then(function(blob) {
                                    var reader = new FileReader();
                                    reader.onloadend = function() {
                                        var base64 = reader.result.split(',')[1] || '';
                                        if (window.AndroidDownload) {
                                            window.AndroidDownload.saveFile(base64, fileName);
                                        }
                                    };
                                    reader.readAsDataURL(blob);
                                }).catch(function() { origClick(); });
                                return;
                            }
                            origClick();
                        };
                    }
                    return el;
                };
                if (!window._origSaveAs && window.saveAs) {
                    window._origSaveAs = window.saveAs;
                    window.saveAs = function(blob, fileName) {
                        var reader = new FileReader();
                        reader.onloadend = function() {
                            var base64 = reader.result.split(',')[1] || '';
                            if (window.AndroidDownload) {
                                window.AndroidDownload.saveFile(base64, fileName);
                            }
                        };
                        reader.readAsDataURL(blob);
                    };
                }
                var origCreateObjectURL = URL.createObjectURL.bind(URL);
                var blobMap = {};
                URL.createObjectURL = function(blob) {
                    var url = origCreateObjectURL(blob);
                    blobMap[url] = blob;
                    return url;
                };
                document.addEventListener('click', function(e) {
                    var a = e.target.closest('a[download]');
                    if (a && a.href && a.href.startsWith('blob:')) {
                        e.preventDefault();
                        e.stopPropagation();
                        var fileName = a.download || 'download';
                        var blob = blobMap[a.href];
                        var handleBlob = function(b) {
                            var reader = new FileReader();
                            reader.onloadend = function() {
                                var base64 = reader.result.split(',')[1] || '';
                                if (window.AndroidDownload) {
                                    window.AndroidDownload.saveFile(base64, fileName);
                                }
                            };
                            reader.readAsDataURL(b);
                        };
                        if (blob) handleBlob(blob);
                        else fetch(a.href).then(function(r) { return r.blob(); }).then(handleBlob);
                    }
                }, true);
            })();
        """.trimIndent()
        view.evaluateJavascript(downloadJs, null)
    }

    private fun getErrorHtml(): String {
        return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>
                body {
                    font-family: sans-serif;
                    background: #0f172a;
                    color: #f1f5f9;
                    display: flex;
                    flex-direction: column;
                    align-items: center;
                    justify-content: center;
                    min-height: 100vh;
                    margin: 0;
                    padding: 20px;
                    box-sizing: border-box;
                    text-align: center;
                }
                h1 { color: #f87171; font-size: 22px; }
                p { font-size: 15px; line-height: 1.6; color: #94a3b8; }
                button {
                    background: #0284c7;
                    color: #ffffff;
                    border: none;
                    padding: 12px 28px;
                    border-radius: 10px;
                    font-size: 15px;
                    font-weight: bold;
                    margin-top: 16px;
                }
            </style>
        </head>
        <body>
            <h1>Không thể kết nối SillyTavern</h1>
            <p>Máy chủ SillyTavern trong ứng dụng không phản hồi.</p>
            <button onclick="location.reload()">Kết nối lại</button>
        </body>
        </html>
        """.trimIndent()
    }

    inner class DownloadInterface {
        @JavascriptInterface
        fun saveFile(base64Data: String, fileName: String) {
            Thread {
                try {
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    val downloadsDir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "SillyTavern"
                    )
                    if (!downloadsDir.exists()) downloadsDir.mkdirs()

                    var targetFile = File(downloadsDir, fileName)
                    if (targetFile.exists()) {
                        val name = fileName.substringBeforeLast('.', fileName)
                        val ext = if (fileName.contains('.')) ".${fileName.substringAfterLast('.')}" else ""
                        targetFile = File(downloadsDir, "${name}_${System.currentTimeMillis()}${ext}")
                    }

                    FileOutputStream(targetFile).use { it.write(bytes) }

                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            "Đã lưu: ${targetFile.name}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            "Lưu thất bại: ${e.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }.start()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (customView != null) {
                webView.webChromeClient?.onHideCustomView()
                return true
            }
            if (inSettingsWebOverlay) {
                inSettingsWebOverlay = false
                btnExitRawMode.visibility = View.GONE
                mainTabs.visibility = View.VISIBLE
                selectMainTab(MainTab.SETTINGS)
                return true
            }
            if (currentTab == MainTab.CHAT && !chatLobbyActive) {
                showChatLobby(refresh = true)
                return true
            }
            if (currentTab != MainTab.CHARACTERS) {
                selectMainTab(MainTab.CHARACTERS)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        super.onPause()
        activityResumed = false
        NodeService.setAppForeground(applicationContext, false)
        AiStudioOpenAiBridge.onPause()
        val keepAlive = backgroundGenerationActive || AiStudioOpenAiBridge.isGenerating()
        if (keepAlive) {
            webView.onResume()
            webView.resumeTimers()
            webViewSuspended = false
        } else {
            webView.onPause()
            webViewSuspended = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (backgroundGenerationActive || AiStudioOpenAiBridge.isGenerating()) {
            AiStudioOpenAiBridge.onStop()
            webView.onResume()
            webView.resumeTimers()
            webViewSuspended = false
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        NodeService.setAppForeground(applicationContext, true)
        AiStudioOpenAiBridge.onResume()
        webView.onResume()
        webViewSuspended = false
    }

    override fun onDestroy() {
        mainScope.cancel()
        NodeService.setGenerationActive(applicationContext, false, source = "all", completed = false)
        AiStudioOpenAiBridge.onDestroy(this)
        speechBridge?.shutdown()
        webView.destroy()
        super.onDestroy()
    }
}
