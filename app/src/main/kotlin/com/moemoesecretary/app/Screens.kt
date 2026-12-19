package com.moemoesecretary.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.moemoesecretary.core.Affinity
import com.moemoesecretary.core.ApiSettings
import com.moemoesecretary.core.ChatProviders
import com.moemoesecretary.core.ChatApiError
import com.moemoesecretary.core.ChatSession
import com.moemoesecretary.core.Notice
import com.moemoesecretary.core.ProgressEditor
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.TimeUtil
import com.moemoesecretary.data.ChatHistoryStore
import com.moemoesecretary.data.ChatbotClient
import com.moemoesecretary.data.CrashLog
import com.moemoesecretary.data.DataPaths
import com.moemoesecretary.data.ShipCache
import com.moemoesecretary.data.SettingsBackup
import com.moemoesecretary.data.SettingsStore
import com.moemoesecretary.overlay.OverlayIntents
import com.moemoesecretary.overlay.OverlayRuntime
import com.moemoesecretary.overlay.OverlayStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Tabs {
    const val HOME = 0
    const val CHARACTER = 1
    const val CHATBOT = 2
    const val VOICE = 3
    const val TOOLS = 4
    const val HISTORY = 5
}

internal val LocalLang = compositionLocalOf { "vi" }

/** Chọn chữ theo ngôn ngữ đang dùng trong Cài đặt (vi / en). */
@Composable
internal fun tr(vi: String, en: String): String = if (LocalLang.current == "en") en else vi

// =============================================================================================== khung chính
@Composable
fun AppRoot(store: SettingsStore, resumeTick: Int, requestedTab: Int, onRouteConsumed: () -> Unit) {
    val settings by store.settings.collectAsState(initial = Settings())
    val runtime by OverlayRuntime.state.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(Tabs.HOME) }
    LaunchedEffect(requestedTab) {
        if (requestedTab >= 0) { tab = requestedTab; onRouteConsumed() }
    }

    fun update(change: (Settings) -> Settings) {
        scope.launch { store.saveNow(change(store.load())) } // luôn sửa trên bản MỚI NHẤT trong DataStore
    }

    CompositionLocalProvider(LocalLang provides settings.language) {
        val titles = listOf(tr("Trang chủ", "Home"), tr("Nhân vật", "Character"), "Chatbot", tr("Giọng & lời thoại", "Voice & quotes"), tr("Công cụ", "Tools"), tr("Lịch sử", "History"))
        Scaffold { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                    titles.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
                }
                when (tab) {
                    Tabs.HOME -> HomeTab(settings, runtime, resumeTick, ::update)
                    Tabs.CHARACTER -> CharacterTab(settings, runtime, store, ::update)
                    Tabs.CHATBOT -> ChatbotTab(settings, ::update)
                    Tabs.VOICE -> VoiceTab(settings, runtime, ::update)
                    Tabs.TOOLS -> ToolsTab(settings, store)
                    Tabs.HISTORY -> HistoryTab(settings, runtime)
                }
            }
        }
    }
}

// =============================================================================================== thành phần dùng chung
@Composable
internal fun Page(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    val moe = LocalMoeColors.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = moe.card, contentColor = MaterialTheme.colorScheme.onSurface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Box(Modifier.width(36.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Brush.horizontalGradient(moe.gradient))) // điểm nhấn
            content()
        }
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: (Float) -> String, onCommit: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column {
        Text("$label: ${display(v)}")
        Slider(value = v, onValueChange = { v = it }, valueRange = range, onValueChangeFinished = { onCommit(v) })
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    password: Boolean = false,
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
internal fun Confirm(text: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onYes) { Text(tr("Đồng ý", "OK")) } },
        dismissButton = { TextButton(onClick = onNo) { Text(tr("Huỷ", "Cancel")) } },
    )
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

// =============================================================================================== Trang chủ
@Composable
private fun HomeTab(settings: Settings, runtime: OverlayRuntime.State, resumeTick: Int, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val overlayPermitted = remember(resumeTick) { OverlayIntents.hasOverlayPermission(context) }
    val notifPermitted = remember(resumeTick) { hasNotificationPermission(context) }

    fun startOverlay() {
        if (!OverlayIntents.hasOverlayPermission(context)) context.startActivity(OverlayIntents.overlayPermissionIntent(context))
        else OverlayIntents.start(context)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { startOverlay() }

    Page {
        Section(tr("Nhân vật nổi", "Floating character")) {
            Text(
                if (runtime.running) tr("Đang chạy: ${runtime.ship.ifEmpty { "…" }}", "Running: ${runtime.ship.ifEmpty { "…" }}")
                else tr("Đang tắt", "Stopped"),
            )
            if (!overlayPermitted) Text(tr("Cần cấp quyền \"Hiển thị trên ứng dụng khác\" để nhân vật nổi lên màn hình.", "The \"Display over other apps\" permission is needed to show the character."), color = MaterialTheme.colorScheme.error)
            if (!notifPermitted) Text(tr("Chưa cấp quyền thông báo: nhân vật vẫn chạy nhưng bạn sẽ không thấy thông báo điều khiển.", "Notification permission missing: the character still runs but you will not see the control notification."))
            if (runtime.running) {
                MoeButton(onClick = { OverlayIntents.stop(context) }, Modifier.fillMaxWidth()) { Text(tr("Tắt nhân vật", "Stop character")) }
            } else {
                MoeButton(
                    onClick = { if (!notifPermitted && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else startOverlay() },
                    Modifier.fillMaxWidth(),
                ) { Text(if (overlayPermitted) tr("Bật nhân vật", "Start character") else tr("Cấp quyền rồi bật", "Grant permission & start")) }
            }
        }
        if (runtime.running) {
            Section(tr("Điều khiển nhanh", "Quick controls")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { OverlayIntents.send(context, OverlayIntents.ACTION_TOGGLE_HOVER) }) {
                        Text(if (runtime.hover) tr("Tắt Hover", "Hover off") else tr("Bật Hover", "Hover on"))
                    }
                    OutlinedButton(onClick = { OverlayIntents.send(context, OverlayIntents.ACTION_TOGGLE_VISIBLE) }) { Text(tr("Ẩn / hiện", "Hide / show")) }
                }
                Text(tr("Hover Mode: chạm xuyên qua nhân vật xuống ứng dụng bên dưới.", "Hover mode: touches pass through the character to the app below."), style = MaterialTheme.typography.bodySmall)
            }
        }
        Section(tr("Màn hình decor", "Decor screen")) {
            Text(
                tr(
                    "Màn hình chờ toàn màn hình (nằm ngang) để đặt trên bàn làm việc: nhân vật ở giữa, đồng hồ, ngày tháng, pin và phụ đề lời thoại. Chạm nhân vật vẫn có lời thoại nhưng không tính điểm. Thoát bằng nút Back, hoặc chạm vùng trống rồi bấm \"Thoát\".",
                    "A fullscreen (landscape) idle screen for your desk: the character in the middle, clock, date, battery and quote subtitles. Touching the character still plays quotes but gives no points. Leave with Back, or tap an empty area and press \"Exit\".",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            MoeButton(onClick = { context.startActivity(Intent(context, DecorActivity::class.java)) }, Modifier.fillMaxWidth()) { Text(tr("Mở màn hình decor", "Open decor screen")) }
        }
        DecorBackgroundSection(settings, update)
        Section(tr("Giao diện", "Appearance")) {
            MoeSegmented(
                listOf("system" to tr("Hệ thống", "System"), "light" to tr("Sáng", "Light"), "dark" to tr("Tối", "Dark")),
                selected = settings.themeMode,
            ) { mode -> update { it.copy(themeMode = mode) } }
        }
        Section(tr("Ngôn ngữ", "Language")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MoeButton(onClick = { update { it.copy(language = "vi") } }, enabled = settings.language != "vi") { Text("Tiếng Việt") }
                MoeButton(onClick = { update { it.copy(language = "en") } }, enabled = settings.language != "en") { Text("English") }
            }
        }
    }
}

// =============================================================================================== Nhân vật
@Composable
private fun CharacterTab(settings: Settings, runtime: OverlayRuntime.State, store: SettingsStore, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ship by remember(settings.shipName) { mutableStateOf(settings.shipName) }
    var confirmReset by remember { mutableStateOf(false) }
    // Khoá điểm = tên tàu trên Wiki (đúng khoá engine dùng): đang chạy lấy từ dịch vụ, đang tắt lấy từ cache theo ô "tên nhân vật"
    val cachedName by produceState<String?>(initialValue = null, settings.shipName, runtime.running) {
        value = withContext(Dispatchers.IO) {
            runCatching { val paths = DataPaths.from(context); ShipCache(paths.shipsRoot, paths.tempDir).find(settings.shipName)?.name }.getOrNull()
        }
    }
    val affinityKey = UiLogic.affinityKey(runtime.running, runtime.ship, cachedName)
    val currentPoints = affinityKey?.let { settings.pointsOf(it) } ?: 0
    var pointsText by remember(affinityKey, currentPoints) { mutableStateOf(currentPoints.toString()) }
    var pointsError by remember { mutableStateOf(false) }
    var pendingPoints by remember { mutableStateOf<Int?>(null) }

    Page {
        Section(tr("Chọn nhân vật", "Pick a character")) {
            Field(tr("Tên nhân vật (theo Azur Lane Wiki)", "Character name (Azur Lane Wiki)"), ship, { ship = it })
            MoeButton(onClick = { update { it.copy(shipName = ship.trim().ifEmpty { it.shipName }) } }, Modifier.fillMaxWidth()) { Text(tr("Tải nhân vật", "Load character")) }
            if (runtime.running) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { OverlayIntents.send(context, OverlayIntents.ACTION_PREV_SKIN) }) { Text(tr("‹ Trang phục", "‹ Skin")) }
                    OutlinedButton(onClick = { OverlayIntents.send(context, OverlayIntents.ACTION_NEXT_SKIN) }) { Text(tr("Trang phục ›", "Skin ›")) }
                }
            }
        }
        Section(tr("Hiển thị", "Appearance")) {
            SliderRow(tr("Kích thước", "Size"), settings.scale.toFloat(), Settings.SCALE_MIN.toFloat()..Settings.SCALE_MAX.toFloat(), { "%.2f×".format(Locale.ROOT, it) }) { v -> update { it.copy(scale = v.toDouble()) } }
            SliderRow(tr("Độ trong suốt", "Opacity"), settings.opacity.toFloat(), Settings.OPACITY_MIN.toFloat()..Settings.OPACITY_MAX.toFloat(), { "${(it * 100).toInt()}%" }) { v -> update { it.copy(opacity = v.toDouble()) } }
            SwitchRow(tr("Lơ lửng nhẹ nhàng", "Gentle floating"), settings.floating) { v -> update { it.copy(floating = v) } }
            SwitchRow(tr("Lật ngang", "Flip horizontally"), settings.flipped) { v -> update { it.copy(flipped = v) } }
            Text(tr("Kéo nhân vật bằng ngón tay để đổi vị trí; vị trí được nhớ theo tỉ lệ màn hình.", "Drag the character with your finger to move it; the position is remembered as a fraction of the screen."), style = MaterialTheme.typography.bodySmall)
        }
        Section(tr("Điểm tương tác (Affinity)", "Affinity points")) {
            if (affinityKey == null) {
                Text(
                    if (runtime.running) tr("Đang nạp nhân vật…", "Loading the character…") else tr("Hãy bật nhân vật hoặc tải nhân vật ít nhất một lần để chỉnh điểm.", "Start the character or load it at least once to edit its points."),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(tr("$affinityKey: $currentPoints điểm, bậc ${Affinity.tierForPoints(currentPoints).displayName}", "$affinityKey: $currentPoints points, tier ${Affinity.tierForPoints(currentPoints).displayName}"))
                Field(tr("Điểm mới (0–${ProgressEditor.MAX_POINTS})", "New points (0–${ProgressEditor.MAX_POINTS})"), pointsText, { pointsText = it; pointsError = false }, keyboard = KeyboardType.Number)
                if (pointsError) Text(tr("Nhập số nguyên từ 0 đến ${ProgressEditor.MAX_POINTS}.", "Enter a whole number from 0 to ${ProgressEditor.MAX_POINTS}."), color = MaterialTheme.colorScheme.error)
                MoeButton(onClick = {
                    val p = UiLogic.parsePoints(pointsText)
                    if (p == null) pointsError = true else pendingPoints = p
                }, Modifier.fillMaxWidth()) { Text(tr("Áp dụng điểm", "Apply points")) }
                Text(
                    tr(
                        "Bậc 50 / 100 / 150 và nhẫn tính theo điểm mới. Hộp quà (mỗi 1000 điểm): mốc đã đạt mà chưa nhận sẽ thành quà chờ, mốc vượt điểm mới bị bỏ. Trạng thái tuyên thệ không đổi (muốn xoá dùng \"Đặt lại\").",
                        "Tiers 50 / 100 / 150 and the ring follow the new points. Gift boxes (every 1000 points): reached but unclaimed milestones become pending, milestones above the new points are dropped. The oath state does not change (use \"Reset\" to clear it).",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (runtime.running) {
            Section(tr("Tiến trình", "Progress")) {
                OutlinedButton(onClick = { confirmReset = true }) { Text(tr("Đặt lại điểm tương tác & quà", "Reset affinity points & gifts")) }
            }
        }
    }
    val applyPoints = pendingPoints
    if (applyPoints != null && affinityKey != null) {
        Confirm(
            tr("Đặt điểm của $affinityKey thành $applyPoints?", "Set the points of $affinityKey to $applyPoints?"),
            onYes = {
                pendingPoints = null
                if (runtime.running) OverlayIntents.sendSetPoints(context, affinityKey, applyPoints) // engine đang giữ tiến trình: để nó tự đổi và ghi
                else scope.launch { store.saveNow(ProgressEditor.withPoints(store.load(), affinityKey, applyPoints)) } // dịch vụ tắt: ghi thẳng, lần bật sau đọc đúng
            },
            onNo = { pendingPoints = null },
        )
    }
    if (confirmReset) {
        Confirm(
            tr("Đặt lại điểm tương tác, quà và trạng thái tuyên thệ của nhân vật hiện tại?", "Reset affinity points, gifts and oath state of the current character?"),
            onYes = { confirmReset = false; OverlayIntents.send(context, OverlayIntents.ACTION_RESET_PROGRESS) },
            onNo = { confirmReset = false },
        )
    }
}

// =============================================================================================== Chatbot
@Composable
private fun providerLabel(id: String): String = when (id) {
    "gemini" -> "Google Gemini"
    "openai" -> "OpenAI"
    "groq" -> "Groq"
    "openrouter" -> "OpenRouter"
    else -> tr("Tuỳ chỉnh (địa chỉ riêng)", "Custom (own address)")
}

@Composable
private fun providerKeyHint(id: String): String = when (id) {
    "gemini" -> tr("Lấy API Key miễn phí tại aistudio.google.com/apikey", "Get a free API key at aistudio.google.com/apikey")
    "openai" -> tr("Lấy API Key tại platform.openai.com/api-keys", "Get an API key at platform.openai.com/api-keys")
    "groq" -> tr("Lấy API Key tại console.groq.com/keys", "Get an API key at console.groq.com/keys")
    "openrouter" -> tr("Lấy API Key tại openrouter.ai/keys", "Get an API key at openrouter.ai/keys")
    else -> tr("Nhập địa chỉ https của một dịch vụ tương thích OpenAI (đến phần /v1).", "Enter the https address of an OpenAI-compatible service (up to /v1).")
}

@Composable
private fun ChatbotTab(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var provider by remember(settings.chatProvider) { mutableStateOf(settings.chatProvider) }
    var providerMenu by remember { mutableStateOf(false) }
    var endpointError by remember { mutableStateOf(false) }
    var endpoint by remember(settings.chatEndpoint) { mutableStateOf(settings.chatEndpoint) }
    var key by remember(settings.chatApiKey) { mutableStateOf(settings.chatApiKey) }
    var model by remember(settings.chatModel) { mutableStateOf(settings.chatModel) }
    var prompt by remember(settings.chatSystemPrompt) { mutableStateOf(settings.chatSystemPrompt) }
    var userName by remember(settings.chatUserName) { mutableStateOf(settings.chatUserName) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val okText = tr("Kết nối thành công.", "Connection OK.") // tr() là @Composable: tính trước, không gọi trong callback

    Page {
        Section("Chatbot") {
            SwitchRow(tr("Bật chế độ Chatbot", "Enable Chatbot mode"), settings.chatbotEnabled) { v -> update { it.copy(chatbotEnabled = v) } }
            Text(tr("Chọn nhà cung cấp rồi dán API Key. Mọi nhà đều dùng giao thức tương thích OpenAI; chỉ \"Tuỳ chỉnh\" mới cho nhập địa chỉ riêng.", "Pick a provider and paste its API key. All providers use the OpenAI-compatible protocol; only \"Custom\" lets you enter your own address."), style = MaterialTheme.typography.bodySmall)
        }
        Section(tr("Kết nối", "Connection")) {
            Box {
                OutlinedButton(onClick = { providerMenu = true }, Modifier.fillMaxWidth()) { Text(tr("Nhà cung cấp: ", "Provider: ") + providerLabel(provider)) }
                DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                    for (id in ChatProviders.IDS) {
                        DropdownMenuItem(
                            text = { Text(providerLabel(id)) },
                            onClick = {
                                providerMenu = false
                                // nhà có sẵn: địa chỉ + model mặc định đi theo; "Tuỳ chỉnh": giữ địa chỉ / model đang có để sửa
                                val next = ChatProviders.switchTo(settings.copy(chatEndpoint = endpoint, chatModel = model), id)
                                provider = next.chatProvider
                                endpoint = next.chatEndpoint
                                model = next.chatModel
                                endpointError = false
                            },
                        )
                    }
                }
            }
            if (provider == ChatProviders.CUSTOM) {
                Field("Base URL (https)", endpoint, { endpoint = it; endpointError = false })
                if (endpointError) Text(tr("Địa chỉ phải bắt đầu bằng https:// và không có khoảng trắng.", "The address must start with https:// and contain no spaces."), color = MaterialTheme.colorScheme.error)
            } else {
                Text(endpoint, style = MaterialTheme.typography.bodySmall)
            }
            Text(providerKeyHint(provider), style = MaterialTheme.typography.bodySmall)
            Field("API Key", key, { key = it }, password = true)
            Field("Model", model, { model = it })
            Field(tr("Tên bạn (nhân vật gọi bạn là)", "Your name (what the character calls you)"), userName, { userName = it })
        }
        Section(tr("Tính cách & ngữ cảnh", "Persona & context")) {
            Field(tr("Chỉ dẫn / persona riêng (tuỳ chọn)", "Custom instructions / persona (optional)"), prompt, { prompt = it }, singleLine = false)
            SliderRow("Temperature", settings.chatTemperature.toFloat(), Settings.CHAT_TEMPERATURE_MIN.toFloat()..Settings.CHAT_TEMPERATURE_MAX.toFloat(), { "%.2f".format(Locale.ROOT, it) }) { v -> update { it.copy(chatTemperature = v.toDouble()) } }
            SliderRow(tr("Số tin nhắn ngữ cảnh tối đa", "Max context messages"), settings.chatHistoryLimit.toFloat(), Settings.CHAT_HISTORY_MIN.toFloat()..Settings.CHAT_HISTORY_MAX.toFloat(), { it.toInt().toString() }) { v -> update { it.copy(chatHistoryLimit = v.toInt()) } }
        }
        MoeButton(
            onClick = {
                if (provider == ChatProviders.CUSTOM && !ChatProviders.isValidEndpoint(endpoint)) {
                    endpointError = true // báo lỗi thay vì lặng lẽ quay về mặc định
                } else {
                    // đi qua bộ làm sạch: model sai... bị đưa về giá trị hợp lệ trước khi lưu
                    update { Settings.decodeLenient(Settings.encode(it.copy(chatProvider = provider, chatEndpoint = endpoint, chatApiKey = key, chatModel = model, chatSystemPrompt = prompt, chatUserName = userName))) }
                }
            },
            Modifier.fillMaxWidth(),
        ) { Text(tr("Lưu cài đặt Chatbot", "Save Chatbot settings")) }
        Section(tr("Kiểm tra kết nối API", "Test the API connection")) {
            MoeButton(
                enabled = !testing,
                onClick = {
                  if (provider == ChatProviders.CUSTOM && !ChatProviders.isValidEndpoint(endpoint)) {
                    endpointError = true
                  } else {
                    testing = true
                    result = null
                    val api = ApiSettings.from(Settings.decodeLenient(Settings.encode(settings.copy(chatProvider = provider, chatEndpoint = endpoint, chatApiKey = key, chatModel = model))))
                    scope.launch {
                        result = try {
                            ChatbotClient().checkConnection(api)
                            "✔ $okText"
                        } catch (e: ChatApiError) {
                            "✘ " + OverlayStrings.chatError(Notice.ChatError(e.kind, e.status, e.model.ifEmpty { api.model }), settings.language)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) { // lỗi bất ngờ: hiện ra thay vì làm sập ứng dụng, và ghi vào nhật ký lỗi
                            CrashLog.record(context.filesDir, "kiểm tra kết nối", e)
                            "✘ " + (e.message ?: e::class.java.simpleName)
                        } finally {
                            testing = false
                        }
                    }
                  }
                },
            ) { Text(if (testing) tr("Đang kiểm tra…", "Testing…") else tr("Kiểm tra kết nối", "Test connection")) }
            result?.let { Text(it) }
        }
    }
}

// =============================================================================================== Giọng & lời thoại (+ rảnh)
@Composable
private fun VoiceTab(settings: Settings, runtime: OverlayRuntime.State, update: ((Settings) -> Settings) -> Unit) {
    val (display, unit) = remember(settings.idleVoiceInterval, settings.idleVoiceUnit) { UiLogic.idleDisplay(settings.idleVoiceInterval, settings.idleVoiceUnit) }
    var idle by remember(display) { mutableStateOf(display) }
    var idleUnit by remember(unit) { mutableStateOf(unit) }
    var idleError by remember { mutableStateOf(false) }

    Page {
        QuoteLanguageSections(settings, runtime, update)
        Section(tr("Âm thanh", "Audio")) {
            SliderRow(tr("Âm lượng giọng nói", "Voice volume"), settings.audioVolume.toFloat(), 0f..100f, { "${it.toInt()}%" }) { v -> update { it.copy(audioVolume = v.toInt()) } }
            SwitchRow(tr("Phát giọng riêng của trang phục khi đổi đồ", "Play the skin's own voice when switching skins"), settings.skinVoice) { v -> update { it.copy(skinVoice = v) } }
        }
        Section(tr("Thoại khi rảnh", "Idle voice")) {
            Text(tr("Nhân vật tự nói một câu (nhiệm vụ, thư, ủy thác) sau khoảng thời gian không tương tác. Nhập 0 để tắt.", "The character says a line (tasks, mail, commissions) after a while without interaction. Enter 0 to turn it off."), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Field(tr("Khoảng thời gian", "Interval"), idle, { idle = it; idleError = false }, Modifier.width(140.dp), keyboard = KeyboardType.Number)
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { idleUnit = if (idleUnit == "min") "sec" else "min" }) { Text(if (idleUnit == "min") tr("phút", "min") else tr("giây", "sec")) }
            }
            if (idleError) Text(tr("Hãy nhập một số nguyên không âm.", "Enter a non-negative whole number."), color = MaterialTheme.colorScheme.error)
            MoeButton(onClick = {
                val secs = UiLogic.idleSeconds(idle, idleUnit)
                if (secs == null) idleError = true else update { it.copy(idleVoiceInterval = secs, idleVoiceUnit = idleUnit) }
            }) { Text(tr("Lưu", "Save")) }
        }
    }
}

// =============================================================================================== Công cụ: Focus + sao lưu
@Composable
private fun ToolsTab(settings: Settings, store: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (h0, m0, s0) = remember(settings.focusLastSeconds) { UiLogic.hmsFields(settings.focusLastSeconds) }
    var h by remember(h0) { mutableStateOf(h0) }
    var m by remember(m0) { mutableStateOf(m0) }
    var s by remember(s0) { mutableStateOf(s0) }
    var focusError by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var crash by remember { mutableStateOf(CrashLog.read(context.filesDir)) }
    val running by OverlayRuntime.state.collectAsState()
    val exportedText = tr("Đã xuất cài đặt (không gồm API Key).", "Settings exported (API key not included).")
    val writeFailText = tr("Không ghi được tệp.", "Could not write the file.")
    val readFailText = tr("Không đọc được tệp.", "Could not read the file.")
    val importedText = tr("Đã nhập cài đặt, gồm cả điểm tương tác, quà và tuyên thệ.", "Settings imported, including affinity points, gifts and oath state.")

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val text = SettingsBackup.toJson(store.load())
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess }
            message = if (ok) exportedText else writeFailText
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val current = store.load()
            val text = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull() }
            if (text == null) message = readFailText
            else {
                // Nhập = thay TOÀN BỘ, kể cả điểm / quà / tuyên thệ. Chỉ sửa điểm trong file thì quà tự đối soát theo điểm mới (ProgressEditor.reconcileImport).
                val imported = ProgressEditor.reconcileImport(current, SettingsBackup.fromJson(text, keepApiKeyFrom = current))
                store.saveNow(imported) // dịch vụ tắt: lần bật sau đọc đúng bản này
                if (running.running) OverlayIntents.sendImport(context, SettingsBackup.toJson(imported, includeApiKey = true)) // dịch vụ chạy: engine thay toàn bộ và ghi lại ngay
                message = importedText
            }
        }
    }

    Page {
        crash?.let { text ->
            Section(tr("Nhật ký lỗi", "Error log")) {
                Text(tr("Lần chạy trước có lỗi. Hãy sao chép nội dung dưới đây để gửi cho người hỗ trợ.", "The last run hit an error. Copy the text below to send it to whoever is helping you."), style = MaterialTheme.typography.bodySmall)
                Text(text.take(1500), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoeButton(onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("moe-crash", text))
                    }) { Text(tr("Sao chép", "Copy")) }
                    OutlinedButton(onClick = { CrashLog.clear(context.filesDir); crash = null }) { Text(tr("Xoá", "Clear")) }
                }
            }
        }
        Section("Focus Mode") {
            Text(tr("Đếm ngược tập trung: nhân vật im lặng, chạm xuyên qua (Hover Mode bị khoá) và báo khi xong.", "Focus countdown: the character stays quiet, touches pass through (Hover mode locked) and it tells you when done."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(tr("Giờ", "Hours"), h, { h = it; focusError = false }, Modifier.weight(1f), keyboard = KeyboardType.Number)
                Field(tr("Phút", "Min"), m, { m = it; focusError = false }, Modifier.weight(1f), keyboard = KeyboardType.Number)
                Field(tr("Giây", "Sec"), s, { s = it; focusError = false }, Modifier.weight(1f), keyboard = KeyboardType.Number)
            }
            if (focusError) Text(tr("Nhập thời gian hợp lệ, tối đa ${TimeUtil.formatHms(TimeUtil.FOCUS_MAX.toLong())}.", "Enter a valid time, at most ${TimeUtil.formatHms(TimeUtil.FOCUS_MAX.toLong())}."), color = MaterialTheme.colorScheme.error)
            if (!running.running) Text(tr("Bật nhân vật ở Trang chủ trước.", "Start the character on the Home tab first."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MoeButton(enabled = running.running && !running.focus, onClick = {
                    val secs = UiLogic.focusSeconds(h, m, s)
                    if (secs == 0) focusError = true else OverlayIntents.send(context, OverlayIntents.ACTION_START_FOCUS, secs)
                }) { Text(tr("Bắt đầu", "Start")) }
                OutlinedButton(enabled = running.focus, onClick = { confirmCancel = true }) { Text(tr("Huỷ", "Cancel")) }
            }
        }
        Section(tr("Sao lưu cài đặt", "Backup settings")) {
            Text(tr("File JSON giữ nguyên tên khoá như bản Windows. API Key không được xuất.", "The JSON file keeps the same key names as the Windows version. The API key is not exported."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MoeButton(onClick = { exportLauncher.launch(UiLogic.BACKUP_FILE_NAME) }) { Text(tr("Xuất", "Export")) }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text(tr("Nhập", "Import")) }
            }
            message?.let { Text(it) }
        }
    }
    if (confirmCancel) {
        Confirm(tr("Huỷ phiên Focus đang chạy?", "Cancel the running focus session?"), onYes = { confirmCancel = false; OverlayIntents.send(context, OverlayIntents.ACTION_CANCEL_FOCUS) }, onNo = { confirmCancel = false })
    }
}

// =============================================================================================== Lịch sử chat
@Composable
private fun HistoryTab(settings: Settings, runtime: OverlayRuntime.State) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ship = runtime.ship.ifEmpty { settings.shipName }
    val store = remember { DataPaths.from(context).let { ChatHistoryStore(it.shipsRoot, it.tempDir) } }
    var session by remember(ship) { mutableStateOf<ChatSession?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch { session = withContext(Dispatchers.IO) { store.load(ship) } }
    }
    LaunchedEffect(ship) { reload() }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Lịch sử trò chuyện với $ship", "Chat history with $ship"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { reload() }) { Text(tr("Làm mới", "Refresh")) }
            OutlinedButton(enabled = session?.isEmpty() == false, onClick = {
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                val text = session?.exportText(settings.chatUserName) { fmt.format(Date(it)) }.orEmpty()
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }) { Text(tr("Xuất văn bản", "Export text")) }
            OutlinedButton(enabled = session?.isEmpty() == false, onClick = { confirmClear = true }) { Text(tr("Xoá", "Clear")) }
        }
        val messages = session?.messages.orEmpty()
        if (messages.isEmpty()) Text(tr("Chưa có tin nhắn nào.", "No messages yet."))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(messages.takeLast(300)) { m ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(if (m.role == "user") settings.chatUserName else m.shipName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(2.dp))
                        Text(m.content)
                    }
                }
            }
        }
    }
    if (confirmClear) {
        Confirm(
            tr("Xoá toàn bộ lịch sử trò chuyện với $ship?", "Delete the whole chat history with $ship?"),
            onYes = {
                confirmClear = false
                scope.launch {
                    withContext(Dispatchers.IO) { store.delete(ship) }
                    OverlayIntents.send(context, OverlayIntents.ACTION_HISTORY_CLEARED)
                    session = ChatSession(ship)
                }
            },
            onNo = { confirmClear = false },
        )
    }
}
