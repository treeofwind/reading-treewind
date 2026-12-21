package com.windtree.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.windtree.app.BuildConfig
import com.windtree.app.data.bilibili.BilibiliAccountStatus
import com.windtree.app.data.bilibili.BilibiliAuthManager
import com.windtree.app.data.bilibili.BilibiliQrSession
import com.windtree.app.data.bilibili.BilibiliWbiSigner
import com.windtree.app.data.bilibili.QrPollResult
import com.windtree.app.data.local.AppSettings
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.model.AsrEngineMode
import com.windtree.app.data.model.TtsEngineType
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.updater.AppUpdater
import com.windtree.app.updater.UpdateState
import com.windtree.app.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val EDGE_VOICES = listOf(
    "zh-CN-XiaoxiaoNeural" to "晓晓（女·温暖自然）",
    "zh-CN-YunxiNeural" to "云希（男·沉稳旁白）",
    "zh-CN-YunjianNeural" to "云健（男·说书激情）",
    "zh-CN-XiaoyiNeural" to "晓伊（女·轻快柔和）",
    "zh-CN-YunyangNeural" to "云扬（男·新闻播音）",
    "zh-CN-liaoning-XiaobeiNeural" to "晓北（女·东北风趣）"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    libraryRepository: LibraryRepository,
    bilibiliAuthManager: BilibiliAuthManager,
    bilibiliWbiSigner: BilibiliWbiSigner,
    appUpdater: AppUpdater,
    onOpenCacheManager: () -> Unit = {}
) {
    val settings by settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val updateState by appUpdater.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var cookieInput by remember(settings.bilibiliCookie) { mutableStateOf(settings.bilibiliCookie) }
    var accountStatus by remember { mutableStateOf<BilibiliAccountStatus?>(null) }
    var checkingLogin by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    var asrMode by remember(settings.asrEngineMode) { mutableStateOf(settings.asrEngineMode) }
    var whisperBaseUrl by remember(settings.whisperBaseUrl) { mutableStateOf(settings.whisperBaseUrl) }
    var whisperApiKey by remember(settings.whisperApiKey) { mutableStateOf(settings.whisperApiKey) }
    var whisperModel by remember(settings.whisperModel) { mutableStateOf(settings.whisperModel) }
    var geminiApiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var geminiModel by remember(settings.geminiModel) { mutableStateOf(settings.geminiModel) }

    var ttsEngine by remember(settings.ttsEngineType) { mutableStateOf(settings.ttsEngineType) }
    var edgeVoice by remember(settings.edgeTtsVoice) { mutableStateOf(settings.edgeTtsVoice) }
    var customTtsUrl by remember(settings.customTtsUrl) { mutableStateOf(settings.customTtsUrl) }
    var customTtsKey by remember(settings.customTtsApiKey) { mutableStateOf(settings.customTtsApiKey) }
    var customTtsModel by remember(settings.customTtsModel) { mutableStateOf(settings.customTtsModel) }
    var customTtsVoice by remember(settings.customTtsVoice) { mutableStateOf(settings.customTtsVoice) }
    var ttsSpeed by remember(settings.ttsSpeed) { mutableFloatStateOf(settings.ttsSpeed) }
    var ttsPitch by remember(settings.ttsPitch) { mutableFloatStateOf(settings.ttsPitch) }

    var githubRepo by remember(settings.githubUpdateRepo) { mutableStateOf(settings.githubUpdateRepo) }
    var githubProxy by remember(settings.githubDownloadProxy) { mutableStateOf(settings.githubDownloadProxy) }
    var githubToken by remember(settings.githubToken) { mutableStateOf(settings.githubToken) }
    var autoCheckUpdate by remember(settings.autoCheckUpdateOnLaunch) { mutableStateOf(settings.autoCheckUpdateOnLaunch) }

    var cachedBytes by remember { mutableLongStateOf(0L) }

    fun verifyBilibiliLogin(cookieToCheck: String) {
        scope.launch {
            checkingLogin = true
            accountStatus = bilibiliAuthManager.checkLoginStatus(cookieToCheck)
            checkingLogin = false
        }
    }

    LaunchedEffect(Unit) {
        cachedBytes = libraryRepository.getTotalCachedBytes()
    }

    LaunchedEffect(settings.bilibiliCookie) {
        if (settings.bilibiliCookie.isNotBlank()) {
            accountStatus = bilibiliAuthManager.checkLoginStatus(settings.bilibiliCookie)
        } else {
            accountStatus = null
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("设置") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Bilibili Account & QR Login
            item {
                SettingsSectionCard(title = "B站账号与音质（支持扫码登录）") {
                    Text(
                        "推荐使用下方「B站扫码登录」一键获取完整登录态（用于解锁高音质与 B站 AI 字幕；注：部分无字幕的有声书仍需配置下方免费 AI 语音转文字）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    // Live login status pill
                    if (accountStatus != null) {
                        val st = accountStatus!!
                        Surface(
                            color = if (st.isLoggedIn) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (st.isLoggedIn) Icons.Default.CheckCircle else Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = if (st.isLoggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = st.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (st.isLoggedIn) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showQrDialog = true }) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("B站扫码登录")
                        }
                        OutlinedButton(
                            enabled = !checkingLogin && cookieInput.isNotBlank(),
                            onClick = { verifyBilibiliLogin(cookieInput) }
                        ) {
                            if (checkingLogin) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("验证登录状态")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = { cookieInput = it },
                        label = { Text("手动填写 SESSDATA 或完整 Cookie（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                bilibiliWbiSigner.invalidateCache()
                                settingsRepository.updateBilibiliCookie(cookieInput)
                                val st = bilibiliAuthManager.checkLoginStatus(cookieInput)
                                accountStatus = st
                                snackbarHostState.showSnackbar(st.message)
                            }
                        }) {
                            Text("保存并验证 Cookie")
                        }
                        if (settings.bilibiliCookie.isNotBlank()) {
                            TextButton(onClick = {
                                scope.launch {
                                    cookieInput = ""
                                    bilibiliWbiSigner.invalidateCache()
                                    settingsRepository.updateBilibiliCookie("")
                                    accountStatus = null
                                    snackbarHostState.showSnackbar("已退出 B站登录")
                                }
                            }) {
                                Text("清除登录")
                            }
                        }
                    }
                }
            }

            // 2. ASR Settings with One-Tap Free Presets + Gemini Support
            item {
                SettingsSectionCard(title = "有声书语音转文字 (ASR)") {
                    Text(
                        "推荐「智能优先」：有 B站字幕时秒出，无字幕时自动调用下方 AI 引擎转写并本地永久缓存。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Text("一键填入免费接口预设：", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AssistChip(
                            onClick = {
                                asrMode = AsrEngineMode.AUTO_SUBTITLE_FIRST
                                whisperBaseUrl = "https://api.siliconflow.cn/v1"
                                whisperModel = "FunAudioLLM/SenseVoiceSmall"
                                scope.launch { snackbarHostState.showSnackbar("已填入硅基流动免费预设，请粘贴 API Key 后保存") }
                            },
                            label = { Text("硅基流动 (国内免费)") }
                        )
                        AssistChip(
                            onClick = {
                                asrMode = AsrEngineMode.AUTO_SUBTITLE_FIRST
                                whisperBaseUrl = "https://api.groq.com/openai/v1"
                                whisperModel = "whisper-large-v3-turbo"
                                scope.launch { snackbarHostState.showSnackbar("已填入 Groq 极速免费预设，请粘贴 API Key 后保存") }
                            },
                            label = { Text("Groq (免费精准时间轴)") }
                        )
                        AssistChip(
                            onClick = {
                                asrMode = AsrEngineMode.GEMINI_API
                                geminiModel = "gemini-2.5-flash"
                                scope.launch { snackbarHostState.showSnackbar("已切换 Google Gemini 预设，请粘贴 AI Studio Key 后保存") }
                            },
                            label = { Text("Google Gemini (AI Studio免费)") }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AsrEngineMode.entries.forEach { mode ->
                            FilterChip(
                                selected = asrMode == mode,
                                onClick = { asrMode = mode },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    if (asrMode == AsrEngineMode.GEMINI_API) {
                        Text(
                            "前往 aistudio.google.com 使用 Google 账号即可免费创建 Gemini API Key。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = geminiApiKey,
                            onValueChange = { geminiApiKey = it },
                            label = { Text("Google Gemini API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = geminiModel,
                            onValueChange = { geminiModel = it },
                            label = { Text("Gemini 模型（推荐 gemini-2.5-flash）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    } else {
                        OutlinedTextField(
                            value = whisperBaseUrl,
                            onValueChange = { whisperBaseUrl = it },
                            label = { Text("Whisper 兼容 Base URL") },
                            placeholder = { Text("https://api.siliconflow.cn/v1") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = whisperApiKey,
                            onValueChange = { whisperApiKey = it },
                            label = { Text("Whisper / 硅基流动 / Groq API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = whisperModel,
                            onValueChange = { whisperModel = it },
                            label = { Text("模型名称（如 FunAudioLLM/SenseVoiceSmall）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = geminiApiKey,
                            onValueChange = { geminiApiKey = it },
                            label = { Text("备用 Google Gemini API Key（可选）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = {
                        scope.launch {
                            settingsRepository.updateAsrConfig(
                                mode = asrMode,
                                baseUrl = whisperBaseUrl,
                                apiKey = whisperApiKey,
                                model = whisperModel,
                                geminiApiKey = geminiApiKey,
                                geminiModel = geminiModel
                            )
                            snackbarHostState.showSnackbar("已保存语音转文字配置")
                        }
                    }) {
                        Text("保存 ASR 配置")
                    }
                }
            }

            // 3. TTS Settings
            item {
                SettingsSectionCard(title = "电子书朗读引擎 (TTS)") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TtsEngineType.entries.forEach { engine ->
                            FilterChip(
                                selected = ttsEngine == engine,
                                onClick = { ttsEngine = engine },
                                label = { Text(engine.label) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        ttsEngine.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (ttsEngine == TtsEngineType.EDGE_TTS) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("选择主播音色", style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            EDGE_VOICES.forEach { (id, label) ->
                                FilterChip(
                                    selected = edgeVoice == id,
                                    onClick = { edgeVoice = id },
                                    label = { Text(label) }
                                )
                            }
                        }
                    } else if (ttsEngine == TtsEngineType.CUSTOM_API) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customTtsUrl,
                            onValueChange = { customTtsUrl = it },
                            label = { Text("TTS API 地址") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = customTtsKey,
                            onValueChange = { customTtsKey = it },
                            label = { Text("API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customTtsModel,
                                onValueChange = { customTtsModel = it },
                                label = { Text("模型") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = customTtsVoice,
                                onValueChange = { customTtsVoice = it },
                                label = { Text("音色") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("默认语速：${String.format(Locale.US, "%.2fx", ttsSpeed)}")
                    Slider(
                        value = ttsSpeed,
                        onValueChange = { ttsSpeed = it },
                        valueRange = 0.5f..2.2f
                    )
                    Text("音调：${String.format(Locale.US, "%.2f", ttsPitch)}")
                    Slider(
                        value = ttsPitch,
                        onValueChange = { ttsPitch = it },
                        valueRange = 0.6f..1.6f
                    )
                    Button(onClick = {
                        scope.launch {
                            settingsRepository.updateTtsConfig(
                                engineType = ttsEngine,
                                edgeVoice = edgeVoice,
                                systemVoice = settings.systemTtsVoice,
                                speed = ttsSpeed,
                                pitch = ttsPitch,
                                customUrl = customTtsUrl,
                                customApiKey = customTtsKey,
                                customModel = customTtsModel,
                                customVoice = customTtsVoice
                            )
                            snackbarHostState.showSnackbar("已保存 TTS 朗读配置")
                        }
                    }) {
                        Text("保存 TTS 配置")
                    }
                }
            }

            // 4. Appearance & Cache
            item {
                SettingsSectionCard(title = "外观与离线缓存") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("深色模式跟随系统")
                        Switch(
                            checked = settings.darkModeFollowSystem,
                            onCheckedChange = { follow ->
                                scope.launch {
                                    settingsRepository.updateAppTheme(follow, settings.forceDarkMode)
                                }
                            }
                        )
                    }
                    if (!settings.darkModeFollowSystem) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("开启深色模式")
                            Switch(
                                checked = settings.forceDarkMode,
                                onCheckedChange = { dark ->
                                    scope.launch {
                                        settingsRepository.updateAppTheme(false, dark)
                                    }
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("离线音频缓存：${Formatters.formatFileSize(cachedBytes)}")
                            Text(
                                "可按作品/分集查看、重试下载或精细清理",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(onClick = onOpenCacheManager) {
                            Text("缓存管理")
                        }
                    }
                }
            }

            // 5. In-App Auto Update via GitHub Releases
            item {
                SettingsSectionCard(title = "版本与软件内更新 (GitHub Releases)") {
                    Text(
                        text = "当前版本：风树 v${BuildConfig.VERSION_NAME}（build ${BuildConfig.VERSION_CODE}）",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("启动时自动检查新版本")
                        Switch(
                            checked = autoCheckUpdate,
                            onCheckedChange = { checked ->
                                autoCheckUpdate = checked
                                scope.launch {
                                    settingsRepository.updateGithubUpdateConfig(
                                        repo = githubRepo,
                                        proxy = githubProxy,
                                        token = githubToken,
                                        autoCheck = checked
                                    )
                                }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = githubRepo,
                        onValueChange = { githubRepo = it },
                        label = { Text("GitHub 仓库（owner/repo）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = githubProxy,
                        onValueChange = { githubProxy = it },
                        label = { Text("下载加速镜像前缀（可选，如 https://gh-proxy.com/）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = githubToken,
                        onValueChange = { githubToken = it },
                        label = { Text("GitHub Token（私有仓库才需要填写）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
                            onClick = {
                                scope.launch {
                                    settingsRepository.updateGithubUpdateConfig(
                                        repo = githubRepo,
                                        proxy = githubProxy,
                                        token = githubToken,
                                        autoCheck = autoCheckUpdate
                                    )
                                    when (val res = appUpdater.checkForUpdate(silent = false)) {
                                        is UpdateState.UpToDate ->
                                            snackbarHostState.showSnackbar("当前已是最新版本 v${BuildConfig.VERSION_NAME}")
                                        is UpdateState.Error ->
                                            snackbarHostState.showSnackbar(res.message)
                                        else -> Unit
                                    }
                                }
                            }
                        ) {
                            if (updateState is UpdateState.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("检查中...")
                            } else {
                                Text("检查新版本")
                            }
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                settingsRepository.updateGithubUpdateConfig(
                                    repo = githubRepo,
                                    proxy = githubProxy,
                                    token = githubToken,
                                    autoCheck = autoCheckUpdate
                                )
                                snackbarHostState.showSnackbar("已保存更新源配置")
                            }
                        }) {
                            Text("保存配置")
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }

    if (showQrDialog) {
        BilibiliQrLoginDialog(
            authManager = bilibiliAuthManager,
            onDismiss = { showQrDialog = false },
            onCopyUrl = { url ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("B站扫码登录链接", url))
                scope.launch { snackbarHostState.showSnackbar("已复制登录链接") }
            },
            onLoginSuccess = { fullCookie ->
                showQrDialog = false
                cookieInput = fullCookie
                scope.launch {
                    settingsRepository.updateBilibiliCookie(fullCookie)
                    val st = bilibiliAuthManager.checkLoginStatus(fullCookie)
                    accountStatus = st
                    snackbarHostState.showSnackbar("扫码登录成功！${st.message}")
                }
            }
        )
    }
}

@Composable
private fun BilibiliQrLoginDialog(
    authManager: BilibiliAuthManager,
    onDismiss: () -> Unit,
    onCopyUrl: (String) -> Unit,
    onLoginSuccess: (String) -> Unit
) {
    var session by remember { mutableStateOf<BilibiliQrSession?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("正在生成登录二维码...") }
    var isExpiredOrError by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTrigger) {
        isExpiredOrError = false
        statusText = "正在生成登录二维码..."
        session = null
        qrBitmap = null

        val generated = runCatching { authManager.generateQrCode() }.getOrElse { err ->
            statusText = "获取二维码失败：${err.message}"
            isExpiredOrError = true
            return@LaunchedEffect
        }
        session = generated
        qrBitmap = generateQrBitmap(generated.url, 512)
        statusText = "请使用 B站 App 扫码（单机使用可截屏后在 B站扫一扫→相册识别）"

        while (true) {
            delay(2000L)
            when (val res = authManager.pollQrCode(generated.qrcodeKey)) {
                is QrPollResult.WaitingScan -> Unit
                is QrPollResult.ScannedWaitingConfirm -> {
                    statusText = "已扫码，请在 B站 App 中点击「确认登录」"
                }
                is QrPollResult.Expired -> {
                    statusText = "二维码已过期，请点击刷新"
                    isExpiredOrError = true
                    break
                }
                is QrPollResult.Error -> {
                    statusText = "登录异常：${res.message}"
                    isExpiredOrError = true
                    break
                }
                is QrPollResult.Success -> {
                    onLoginSuccess(res.fullCookie)
                    break
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("B站官方扫码登录") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(216.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "B站登录二维码",
                            modifier = Modifier
                                .size(200.dp)
                                .padding(4.dp)
                        )
                    } else if (!isExpiredOrError) {
                        CircularProgressIndicator()
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isExpiredOrError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { refreshTrigger++ }) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("刷新二维码")
                    }
                    session?.url?.let { url ->
                        TextButton(onClick = { onCopyUrl(url) }) {
                            Text("复制链接")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
        }
    }
    return bmp
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}
