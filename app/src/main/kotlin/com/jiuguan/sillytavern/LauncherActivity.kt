package com.jiuguan.sillytavern

import android.annotation.SuppressLint
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import kotlinx.coroutines.*
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Startup Activity. Supports two modes:
 *
 * V2 (Built-in):  Extract assets → Start NodeService → Wait → Open WebView
 * V1 (Termux):    Check Termux server → Open WebView (fallback)
 */
class LauncherActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "LauncherActivity"
        private const val MAX_SERVER_CHECKS = 120 // 120 × 1s = 2min timeout (first run copies presets)
    }

    private var currentState = State.HOME

    private fun showStartupDiagnostics() {
        val saved = try { org.json.JSONArray(DiagnosticStore.snapshot(applicationContext)) }
                    catch (_: Exception) { org.json.JSONArray() }
        val items = mutableListOf<String>()
        for (index in maxOf(0, saved.length() - 35) until saved.length()) {
            val item = saved.optJSONObject(index) ?: continue
            if (item.optString("level") !in listOf("error", "warn")) continue
            val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date(item.optLong("timestamp")))
            items.add("[" + at + "] [" + item.optString("source") + "] " +
                item.optString("message") +
                (if (item.optString("location").isNotBlank()) "\n" + item.optString("location") else ""))
        }
        val report = if (items.isEmpty()) "Chưa có nhật ký lỗi được ghi nhận."
                     else items.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle("Nhật ký lỗi SillyTavern")
            .setMessage(report)
            .setPositiveButton("Sao chép") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Nhật ký lỗi SillyTavern", report))
                Toast.makeText(this, "Đã sao chép nhật ký lỗi.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var nodeManager: NodeManager
    private lateinit var statusText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnStart: Button
    private lateinit var btnTermux: Button
    private lateinit var btnSettings: Button
    private lateinit var btnRetry: Button
    private lateinit var btnExport: Button
    private lateinit var btnImport: Button
    private lateinit var btnCheckUpdate: Button
    private var pendingUpdateApk: File? = null
    private var checkingUpdate = false

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())

    /** Launcher for picking a zip file to import */
    private val importFileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.data?.let { uri -> importUserData(uri) }
        }
    }

    private var serverUrl: String = "http://127.0.0.1:8000"
    private var checkAttempts = 0

    /** True if V2 mode: node binary in jniLibs + sillytavern.zip in assets */
    private val isV2Mode: Boolean
        get() = nodeManager.isNodeInstalled() && hasAsset("sillytavern.zip")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_launcher)

        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        nodeManager = NodeManager(applicationContext)

        statusText = findViewById(R.id.text_status)
        subtitleText = findViewById(R.id.text_subtitle)
        progressBar = findViewById(R.id.progress_bar)
        btnStart = findViewById(R.id.btn_start)
        btnTermux = findViewById(R.id.btn_open_termux)
        btnSettings = findViewById(R.id.btn_settings)
        btnRetry = findViewById(R.id.btn_retry)

        btnStart.setOnClickListener {
            if (isV2Mode) startV2() else attemptStartTermux()
        }
        btnTermux.setOnClickListener { openTermux() }
        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnExport = findViewById(R.id.btn_export)
        btnImport = findViewById(R.id.btn_import)
        btnCheckUpdate = findViewById(R.id.btn_check_update)

        btnRetry.setOnClickListener {
            if (currentState == State.ERROR) {
                showStartupDiagnostics()
            } else {
                checkAttempts = 0
                if (isV2Mode) startV2() else startServerCheck()
            }
        }
        btnExport.setOnClickListener { exportUserData() }
        btnImport.setOnClickListener { pickImportFile() }
        btnCheckUpdate.setOnClickListener { checkForAppUpdate() }

        // Show home screen, don't auto-start
        if (isV2Mode) {
            Log.i(TAG, "V2 mode: built-in Node.js")
            serverUrl = nodeManager.serverUrl
            showState(State.HOME)
        } else {
            Log.i(TAG, "V1 mode: Termux fallback")
            serverUrl = prefs.getString("server_url", "http://127.0.0.1:8000")
                ?: "http://127.0.0.1:8000"
            showState(State.HOME)
        }
    }

    override fun onResume() {
        super.onResume()
        val apk = pendingUpdateApk
        if (apk != null && apk.exists() && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && packageManager.canRequestPackageInstalls()) {
            pendingUpdateApk = null
            AppUpdater.installApk(this, apk)
        }
        if (!isV2Mode) {
            serverUrl = prefs.getString("server_url", "http://127.0.0.1:8000")
                ?: "http://127.0.0.1:8000"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    // ========================= V2: Built-in Mode =========================

    private fun startV2() {
        scope.launch {
            try {
                // Step 1: Check if already running
                if (NodeService.isRunning && nodeManager.isServerReachable()) {
                    showState(State.CONNECTED)
                    delay(300)
                    openMain()
                    return@launch
                }

                // Step 2: Extract node libs + SillyTavern if needed
                val needsExtract = !nodeManager.areNodeLibsInstalled() ||
                    !nodeManager.isSillyTavernInstalled() || !nodeManager.isUpToDate()

                if (needsExtract) {
                    showState(State.EXTRACTING)

                    if (!nodeManager.areNodeLibsInstalled()) {
                        nodeManager.extractNodeLibs { msg ->
                            runOnUiThread { subtitleText.text = msg }
                        }
                    }

                    if (!nodeManager.isSillyTavernInstalled() || !nodeManager.isUpToDate()) {
                        nodeManager.extractSillyTavern { msg ->
                            runOnUiThread { subtitleText.text = msg }
                        }
                    }
                }

                // Step 3: Test node binary
                showState(State.STARTING)
                val testResult = withContext(Dispatchers.IO) {
                    nodeManager.testNodeBinary()
                }
                if (testResult.startsWith("EXIT") || testResult.startsWith("ERROR")) {
                    showState(State.ERROR)
                    runOnUiThread {
                        subtitleText.text = "Node.js 无法运行:\n$testResult"
                    }
                    return@launch
                }
                runOnUiThread {
                    subtitleText.text = "Node.js $testResult 就绪，正在启动酒馆..."
                }

                // Step 4: Prepare config + fix data entries + start server
                withContext(Dispatchers.IO) {
                    nodeManager.ensureConfig()
                    nodeManager.fixCorruptedDataDir()
                }
                // Start Node.js in a foreground service, not in this Activity.
                // The service keeps the server alive after the Activity closes
                // and its watchdog can restart the process if it crashes.
                NodeService.start(this@LauncherActivity)

                // Step 5: Wait for server to be ready
                showState(State.CHECKING)
                checkAttempts = 0
                waitForServer()

            } catch (e: Exception) {
                Log.e(TAG, "V2 startup failed", e)
                DiagnosticStore.record(applicationContext, "error", "launcher",
                    e.message ?: e.javaClass.simpleName)
                showState(State.ERROR)
                runOnUiThread {
                    subtitleText.text = "启动失败: ${e.message}"
                }
            }
        }
    }

    private suspend fun waitForServer() {
        while (checkAttempts < MAX_SERVER_CHECKS) {
            if (nodeManager.isServerReachable()) {
                showState(State.CONNECTED)
                delay(300)
                openMain()
                return
            }

            // The service owns the process and exposes startup failures.
            val failure = NodeService.lastStartError
            if (failure != null) {
                showState(State.ERROR)
                subtitleText.text = "Không thể khởi động máy chủ:\n$failure"
                return
            }
            if (!NodeService.isStarting && !NodeService.isRunning && checkAttempts > 10) {
                break
            }
            checkAttempts++
            delay(1000)
        }
        showState(State.NOT_RUNNING)
        subtitleText.text = "Máy chủ SillyTavern chưa phản hồi. Hãy thử khởi động lại."
    }

    // ========================= V1: Termux Mode =========================

    private fun startServerCheck() {
        showState(State.CHECKING)
        checkAttempts = 0
        checkServerV1()
    }

    private fun checkServerV1() {
        scope.launch {
            val reachable = withContext(Dispatchers.IO) { isServerReachableV1() }
            if (reachable) {
                showState(State.CONNECTED)
                delay(400)
                openMain()
            } else {
                checkAttempts++
                if (checkAttempts < 15) {
                    delay(2000)
                    checkServerV1()
                } else {
                    showState(State.NOT_RUNNING)
                }
            }
        }
    }

    private fun isServerReachableV1(): Boolean {
        return try {
            val url = java.net.URL(serverUrl)
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 2000
            conn.readTimeout = 2000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        } catch (e: Exception) {
            false
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    private fun attemptStartTermux() {
        showState(State.STARTING)
        try {
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            intent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", "cd ~/SillyTavern && bash start.sh"))
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            startService(intent)
        } catch (e: Exception) {
            openTermux()
        }
        checkAttempts = 0
        handler.postDelayed({ startServerCheck() }, 3000)
    }

    private fun openTermux() {
        try {
            val intent = packageManager.getLaunchIntentForPackage("com.termux")
            if (intent != null) {
                startActivity(intent)
            } else {
                statusText.text = "未找到 Termux"
                subtitleText.text = "请先安装 Termux 并在其中运行 SillyTavern"
                subtitleText.visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            statusText.text = "无法打开 Termux"
            subtitleText.text = e.message
            subtitleText.visibility = View.VISIBLE
        }
    }

    // ========================= Common =========================

    private fun checkForAppUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "Đang kiểm tra..."
        subtitleText.visibility = View.VISIBLE
        subtitleText.text = "Đang kiểm tra phiên bản mới từ GitHub Releases..."
        scope.launch {
            val result = AppUpdater.checkLatestRelease(applicationContext)
            checkingUpdate = false
            btnCheckUpdate.isEnabled = true
            btnCheckUpdate.text = "Cập nhật"
            result.onSuccess { info ->
                val current = AppUpdater.currentVersionName(applicationContext)
                val updatedNote = if (info.apkUpdatedAtDisplay.isNotBlank()) " (cập nhật ${info.apkUpdatedAtDisplay})" else ""
                if (!info.isNewer) {
                    subtitleText.text = "Bạn đang dùng phiên bản mới nhất ($current)."
                    AlertDialog.Builder(this@LauncherActivity)
                        .setTitle("Đã là bản mới nhất")
                        .setMessage("Phiên bản hiện tại: $current\nBản phát hành mới nhất: ${info.tagName}$updatedNote")
                        .setPositiveButton("Tải lại & cài") { _, _ -> startDownloadAndInstall(info) }
                        .setNegativeButton("Đóng", null)
                        .show()
                } else {
                    val sizeMb = if (info.apkSizeBytes > 0L) String.format("%.1f MB", info.apkSizeBytes / 1048576.0) else "không rõ dung lượng"
                    val notes = if (info.releaseNotes.isNotBlank()) "\n\nThay đổi:\n${info.releaseNotes.take(800)}" else ""
                    subtitleText.text = "Đã có bản cập nhật mới: ${info.tagName}$updatedNote"
                    AlertDialog.Builder(this@LauncherActivity)
                        .setTitle("Có bản cập nhật mới: ${info.tagName}")
                        .setMessage("Hiện tại: $current\nMới nhất: ${info.tagName}$updatedNote ($sizeMb)$notes")
                        .setPositiveButton("Cập nhật ngay") { _, _ -> startDownloadAndInstall(info) }
                        .setNegativeButton("Để sau", null)
                        .show()
                }
            }.onFailure { err ->
                val msg = err.message ?: "Không rõ lỗi"
                subtitleText.text = msg
                Toast.makeText(this@LauncherActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startDownloadAndInstall(release: AppReleaseInfo) {
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "Đang tải..."
        progressBar.visibility = View.VISIBLE
        subtitleText.visibility = View.VISIBLE
        subtitleText.text = "Đang tải ${release.apkName}..."
        scope.launch {
            val res = AppUpdater.downloadApk(applicationContext, release) { percent, downloaded, total ->
                runOnUiThread {
                    if (percent >= 0) {
                        btnCheckUpdate.text = "Đang tải $percent%"
                        subtitleText.text = "Đang tải bản cập nhật: $percent% (${downloaded / 1048576} / ${total / 1048576} MB)"
                    } else {
                        subtitleText.text = "Đang tải bản cập nhật: ${downloaded / 1048576} MB"
                    }
                }
            }
            progressBar.visibility = View.GONE
            btnCheckUpdate.isEnabled = true
            btnCheckUpdate.text = "Cập nhật"
            res.onSuccess { apkFile ->
                val launched = AppUpdater.installApk(this@LauncherActivity, apkFile)
                if (!launched) {
                    pendingUpdateApk = apkFile
                    subtitleText.text = "Hãy bật quyền cài ứng dụng không rõ nguồn gốc rồi quay lại."
                    Toast.makeText(this@LauncherActivity, "Hãy cấp quyền cài đặt để tiếp tục cập nhật.", Toast.LENGTH_LONG).show()
                } else {
                    subtitleText.text = "Đã mở trình cài đặt bản ${release.tagName}."
                }
            }.onFailure { err ->
                val msg = err.message ?: "Tải bản cập nhật thất bại."
                subtitleText.text = msg
                Toast.makeText(this@LauncherActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openMain() {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("server_url", serverUrl)
        startActivity(intent)
        finish()
    }

    private fun hasAsset(name: String): Boolean {
        return try {
            assets.open(name).use { true }
        } catch (e: Exception) {
            false
        }
    }

    // ========================= Data Export/Import =========================

    private fun exportUserData() {
        scope.launch {
            val dataDir = nodeManager.stDataDir
            if (!dataDir.exists() || (dataDir.list()?.isEmpty() != false)) {
                Toast.makeText(this@LauncherActivity, "没有用户数据可导出", Toast.LENGTH_SHORT).show()
                return@launch
            }

            showState(State.EXTRACTING)
            subtitleText.text = "正在导出用户数据..."

            try {
                val exportFile = withContext(Dispatchers.IO) {
                    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val outFile = File(downloadsDir, "SillyTavern_backup_${System.currentTimeMillis() / 1000}.zip")
                    ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                        var count = 0
                        dataDir.walkTopDown().forEach { file ->
                            if (file.isFile) {
                                val entryName = "data/" + file.relativeTo(dataDir).path.replace('\\', '/')
                                zos.putNextEntry(ZipEntry(entryName))
                                file.inputStream().use { it.copyTo(zos, 8192) }
                                zos.closeEntry()
                                count++
                            }
                        }
                        Log.i(TAG, "Exported $count files to ${outFile.absolutePath}")
                    }
                    outFile
                }

                val sizeMb = String.format("%.1f", exportFile.length().toDouble() / 1024 / 1024)
                showState(State.HOME)
                Toast.makeText(
                    this@LauncherActivity,
                    "已导出到下载目录:\n${exportFile.name} ($sizeMb MB)",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                showState(State.HOME)
                Toast.makeText(this@LauncherActivity, "导出失败: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickImportFile() {
        AlertDialog.Builder(this)
            .setTitle("恢复数据")
            .setMessage("将从备份 zip 文件恢复用户数据（角色卡、聊天记录、设置等）。\n\n当前数据将被覆盖，确定继续？")
            .setPositiveButton("选择文件") { _, _ ->
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/zip"
                }
                importFileLauncher.launch(intent)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun importUserData(uri: Uri) {
        scope.launch {
            showState(State.EXTRACTING)
            subtitleText.text = "正在恢复用户数据..."

            try {
                withContext(Dispatchers.IO) {
                    val dataDir = nodeManager.stDataDir
                    dataDir.mkdirs()

                    contentResolver.openInputStream(uri)?.use { input ->
                        ZipInputStream(BufferedInputStream(input)).use { zis ->
                            var entry = zis.nextEntry
                            var count = 0
                            while (entry != null) {
                                val name = entry.name.replace('\\', '/')
                                // Entries should start with "data/"
                                val relativePath = if (name.startsWith("data/")) {
                                    name.removePrefix("data/")
                                } else {
                                    name
                                }

                                if (relativePath.isNotEmpty()) {
                                    val outFile = File(dataDir, relativePath)
                                    // Reject ZIP entries that escape the user-data directory.
                                    val canonicalRootPrefix = dataDir.canonicalPath + File.separator
                                    if (!outFile.canonicalPath.startsWith(canonicalRootPrefix)) {
                                        throw IOException("Unsafe backup path: ${entry.name}")
                                    }
                                    if (entry.isDirectory) {
                                        outFile.mkdirs()
                                    } else {
                                        outFile.parentFile?.mkdirs()
                                        FileOutputStream(outFile).use { fos ->
                                            zis.copyTo(fos, 8192)
                                        }
                                        count++
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                            Log.i(TAG, "Imported $count files to ${dataDir.absolutePath}")
                        }
                    } ?: throw IOException("无法读取文件")
                }

                showState(State.HOME)
                Toast.makeText(this@LauncherActivity, "数据恢复成功！", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                showState(State.HOME)
                Toast.makeText(this@LauncherActivity, "恢复失败: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ========================= UI State =========================

    private enum class State {
        HOME, EXTRACTING, CHECKING, STARTING, CONNECTED, NOT_RUNNING, ERROR
    }

    private fun showState(state: State) {
        runOnUiThread {
            currentState = state
            when (state) {
                State.HOME -> {
                    statusText.text = "准备就绪"
                    subtitleText.text = ""
                    subtitleText.visibility = View.GONE
                    progressBar.visibility = View.GONE
                    btnStart.text = "启动酒馆"
                    btnStart.visibility = View.VISIBLE
                    btnExport.visibility = View.VISIBLE
                    btnImport.visibility = View.VISIBLE
                    btnCheckUpdate.visibility = View.VISIBLE
                    btnTermux.visibility = View.GONE
                    btnRetry.visibility = View.GONE
                    btnSettings.visibility = View.VISIBLE
                }
                State.EXTRACTING -> {
                    statusText.text = "首次启动，正在准备..."
                    subtitleText.text = "解压 SillyTavern 运行环境"
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.VISIBLE
                    btnStart.visibility = View.GONE
                    btnExport.visibility = View.GONE
                    btnImport.visibility = View.GONE
                    btnCheckUpdate.visibility = View.GONE
                    btnTermux.visibility = View.GONE
                    btnRetry.visibility = View.GONE
                    btnSettings.visibility = View.GONE
                }
                State.CHECKING -> {
                    statusText.text = "正在连接酒馆..."
                    subtitleText.text = "等待服务就绪"
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.VISIBLE
                    btnStart.visibility = View.GONE
                    btnExport.visibility = View.GONE
                    btnImport.visibility = View.GONE
                    btnCheckUpdate.visibility = View.GONE
                    btnTermux.visibility = View.GONE
                    btnRetry.visibility = View.GONE
                    btnSettings.visibility = View.GONE
                }
                State.STARTING -> {
                    statusText.text = "正在启动酒馆..."
                    subtitleText.text = "请稍等"
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.VISIBLE
                    btnStart.visibility = View.GONE
                    btnExport.visibility = View.GONE
                    btnImport.visibility = View.GONE
                    btnCheckUpdate.visibility = View.GONE
                    btnTermux.visibility = View.GONE
                    btnRetry.visibility = View.GONE
                    btnSettings.visibility = View.GONE
                }
                State.CONNECTED -> {
                    statusText.text = "已连接！"
                    subtitleText.text = "正在打开酒馆..."
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.GONE
                    btnStart.visibility = View.GONE
                    btnExport.visibility = View.GONE
                    btnImport.visibility = View.GONE
                    btnCheckUpdate.visibility = View.GONE
                    btnTermux.visibility = View.GONE
                    btnRetry.visibility = View.GONE
                    btnSettings.visibility = View.GONE
                }
                State.NOT_RUNNING -> {
                    btnRetry.text = "Thử lại"
                    btnRetry.contentDescription = "Thử lại"
                    statusText.text = "酒馆未启动"
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.GONE
                    btnRetry.visibility = View.VISIBLE
                    btnSettings.visibility = View.VISIBLE
                    btnExport.visibility = View.VISIBLE
                    btnImport.visibility = View.VISIBLE
                    btnCheckUpdate.visibility = View.VISIBLE
                    if (isV2Mode) {
                        subtitleText.text = "内置服务启动失败，请重试"
                        btnStart.text = "重新启动"
                        btnStart.visibility = View.VISIBLE
                        btnTermux.visibility = View.GONE
                    } else {
                        subtitleText.text = "请先在 Termux 中启动 SillyTavern\n输入: cd ~/SillyTavern && bash start.sh"
                        btnStart.text = "启动酒馆"
                        btnStart.visibility = View.VISIBLE
                        btnTermux.visibility = View.VISIBLE
                    }
                }
                State.ERROR -> {
                    statusText.text = "Không thể khởi động SillyTavern"
                    subtitleText.visibility = View.VISIBLE
                    progressBar.visibility = View.GONE
                    btnStart.text = "重试"
                    btnStart.visibility = View.VISIBLE
                    btnExport.visibility = View.VISIBLE
                    btnImport.visibility = View.VISIBLE
                    btnCheckUpdate.visibility = View.VISIBLE
                    btnRetry.visibility = View.VISIBLE
                    btnRetry.text = "Xem nhật ký lỗi"
                    btnRetry.contentDescription = "Xem nhật ký lỗi"
                    btnTermux.visibility = View.GONE
                    btnSettings.visibility = View.VISIBLE
                }
            }
            // The visible text changes between Start, Restart and Retry.
            // Keep TalkBack's name synchronized with the actual action.
            btnStart.contentDescription = when (state) {
                State.ERROR -> "Thử lại khởi động SillyTavern"
                State.NOT_RUNNING -> if (isV2Mode)
                    "Khởi động lại máy chủ SillyTavern" else "Mở SillyTavern"
                else -> "Khởi động SillyTavern"
            }
        }
    }
}
