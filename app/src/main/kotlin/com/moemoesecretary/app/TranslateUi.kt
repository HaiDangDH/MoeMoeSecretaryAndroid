package com.moemoesecretary.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.moemoesecretary.core.Pronouns
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.TranslateMode
import com.moemoesecretary.core.TranslateScope
import com.moemoesecretary.core.TranslateState
import com.moemoesecretary.core.TranslationStatus
import com.moemoesecretary.data.DataPaths
import com.moemoesecretary.data.ShipCache
import com.moemoesecretary.overlay.OverlayIntents
import com.moemoesecretary.overlay.OverlayRuntime
import com.moemoesecretary.overlay.OverlayStrings
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tab "Giọng & lời thoại": ngôn ngữ chữ lời thoại (Anh / Việt / Nhật), xưng hô khi dịch (chung + riêng từng tàu) và dịch lời thoại bằng AI.
 * Logic thuần ở [UiLogic] / [Pronouns] / [OverlayStrings.translation]; ở đây chỉ là Compose. Việc dịch chạy trong engine của dịch vụ nổi
 * (nên cần bật nhân vật): :app chỉ gửi lệnh qua [OverlayIntents] và đọc tiến độ từ [OverlayRuntime.translation].
 */
@Composable
internal fun QuoteLanguageSections(settings: Settings, runtime: OverlayRuntime.State, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val translation by OverlayRuntime.translation.collectAsState()
    // Khoá tàu = tên tàu trên Wiki (như khoá điểm): đang chạy lấy từ dịch vụ, đang tắt lấy từ cache theo ô "tên nhân vật"
    val cachedName by produceState<String?>(initialValue = null, settings.shipName, runtime.running) {
        value = withContext(Dispatchers.IO) {
            runCatching { val paths = DataPaths.from(context); ShipCache(paths.shipsRoot, paths.tempDir).find(settings.shipName)?.name }.getOrNull()
        }
    }
    val shipKey = UiLogic.affinityKey(runtime.running, runtime.ship, cachedName)

    QuoteLanguageSection(settings, update)
    PronounSection(settings, update)
    ShipPronounSection(settings, shipKey, update)
    TranslateSection(settings, runtime, shipKey, translation)
}

// =============================================================================================== ngôn ngữ chữ lời thoại
@Composable
private fun QuoteLanguageSection(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    Section(tr("Ngôn ngữ lời thoại", "Quote language")) {
        Text(
            tr("Chữ hiện trên bong bóng khi nhân vật nói. Giọng nói vẫn là tiếng Nhật; lịch sử chat không đổi.", "The text shown in the speech bubble. The voice stays Japanese; chat history is unchanged."),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val options = listOf("en" to tr("Anh", "English"), "vi" to tr("Việt", "Vietnamese"), "ja" to tr("Nhật", "Japanese"))
            for ((code, label) in options) {
                if (settings.quoteLanguage == code) MoeButton(onClick = {}, Modifier.weight(1f)) { Text(label) }
                else OutlinedButton(onClick = { update { it.copy(quoteLanguage = code) } }, Modifier.weight(1f)) { Text(label) }
            }
        }
        val note = when (settings.quoteLanguage) {
            "vi" -> tr(
                "Bản dịch tiếng Việt do AI dịch từ chữ Nhật (cần API Key ở tab Chatbot). Dòng chưa dịch tạm hiện tiếng Anh. Khi chọn Việt, trang phục đang mặc được dịch tự động nếu đã có API Key.",
                "Vietnamese is translated by AI from the Japanese text (needs the API key from the Chatbot tab). Lines not translated yet show English. With Vietnamese selected, the worn outfit is translated automatically once an API key is set.",
            )
            "ja" -> tr("Hiện chữ Nhật gốc của Wiki (tải thêm một lần cho nhân vật cũ). Dòng không có chữ Nhật hiện tiếng Anh.", "Shows the Wiki's original Japanese text (fetched once for older characters). Lines without Japanese show English.")
            else -> tr("Hiện tiếng Anh từ Wiki (mặc định).", "Shows the Wiki's English text (default).")
        }
        Text(note, style = MaterialTheme.typography.bodySmall)
    }
}

// =============================================================================================== xưng hô chung
@Composable
private fun PresetRow(presets: List<String>, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in presets) OutlinedButton(onClick = { onPick(p) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(p) }
    }
}

@Composable
private fun PronounSection(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    var self by remember(settings.translateSelfPronoun) { mutableStateOf(settings.translateSelfPronoun) }
    var user by remember(settings.translateUserPronoun) { mutableStateOf(settings.translateUserPronoun) }
    Section(tr("Xưng hô khi dịch", "Pronouns for translation")) {
        Text(
            tr(
                "Cách các tàu xưng hô trong bản dịch tiếng Việt. Đổi xưng hô KHÔNG tự dịch lại các dòng đã dịch: ứng dụng sẽ hỏi bạn có muốn dịch lại không.",
                "How ships address themselves and you in the Vietnamese translation. Changing them does NOT retranslate finished lines by itself: the app asks first.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Field(tr("Tàu tự xưng", "The ship calls itself"), self, { self = it })
        PresetRow(Pronouns.SELF_PRESETS) { self = it }
        Field(tr("Tàu gọi bạn là (để trống = tên ở tab Chatbot: ${settings.chatUserName})", "The ship calls you (empty = the Chatbot-tab name: ${settings.chatUserName})"), user, { user = it })
        PresetRow(Pronouns.USER_PRESETS) { user = it }
        MoeButton(onClick = {
            val (s, u) = UiLogic.generalPronouns(self, user)
            update { it.copy(translateSelfPronoun = s, translateUserPronoun = u) }
        }) { Text(tr("Lưu xưng hô", "Save pronouns")) }
    }
}

// =============================================================================================== xưng hô riêng cho tàu đang chọn
@Composable
private fun ShipPronounSection(settings: Settings, shipKey: String?, update: ((Settings) -> Settings) -> Unit) {
    Section(tr("Xưng hô riêng cho tàu này", "Pronouns just for this ship")) {
        if (shipKey == null) {
            Text(tr("Chưa biết tàu nào: hãy bật nhân vật hoặc tải nhân vật ở tab Nhân vật trước.", "No ship known yet: start the character or load one in the Character tab first."), style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        val override = Pronouns.overrideFor(settings, shipKey)
        var enabled by remember(shipKey, override != null) { mutableStateOf(override != null) }
        var self by remember(shipKey, override) { mutableStateOf(override?.self.orEmpty()) }
        var user by remember(shipKey, override) { mutableStateOf(override?.user.orEmpty()) }
        val effective = Pronouns.resolve(settings, shipKey)
        Text(tr("Ghi đè xưng hô chung chỉ cho $shipKey. Trường để trống sẽ dùng xưng hô chung.", "Overrides the general pronouns for $shipKey only. An empty field uses the general one."), style = MaterialTheme.typography.bodySmall)
        SwitchRow(tr("Dùng xưng hô riêng cho $shipKey", "Use special pronouns for $shipKey"), enabled) { on ->
            enabled = on
            if (!on && override != null) update { Pronouns.withOverride(it, shipKey, null) }
        }
        if (enabled) {
            Field(tr("Tàu tự xưng", "The ship calls itself"), self, { self = it })
            PresetRow(Pronouns.SELF_PRESETS) { self = it }
            Field(tr("Tàu gọi bạn là", "The ship calls you"), user, { user = it })
            PresetRow(Pronouns.USER_PRESETS) { user = it }
            MoeButton(onClick = {
                val o = UiLogic.shipOverride(self, user)
                update { Pronouns.withOverride(it, shipKey, o) }
            }) { Text(tr("Lưu cho $shipKey", "Save for $shipKey")) }
        }
        Text(
            tr("Đang hiệu lực: tự xưng “${effective.self}”, gọi bạn là “${effective.user}”.", "In effect: calls itself “${effective.self}”, calls you “${effective.user}”."),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (override != null) {
            OutlinedButton(onClick = {
                enabled = false; self = ""; user = ""
                update { Pronouns.withOverride(it, shipKey, null) }
            }) { Text(tr("Xoá ghi đè", "Remove override")) }
        }
    }
}

// =============================================================================================== dịch lời thoại
@Composable
private fun TranslateSection(settings: Settings, runtime: OverlayRuntime.State, shipKey: String?, translation: TranslationStatus) {
    val context = LocalContext.current
    var confirmRedo by remember { mutableStateOf(false) }
    var dismissedStale by remember { mutableStateOf<TranslationStatus?>(null) }
    val availability = UiLogic.translateAvailability(runtime.running, settings.chatApiKey)
    val canStart = UiLogic.canStartTranslation(availability, translation)
    val pair = Pronouns.resolve(settings, if (runtime.running) runtime.ship else shipKey.orEmpty())
    val running = translation.state == TranslateState.RUNNING

    Section(tr("Dịch lời thoại sang tiếng Việt", "Translate quotes to Vietnamese")) {
        Text(
            tr(
                "Dịch bằng AI từ chữ Nhật, dùng API Key và hạn mức của nhà cung cấp đã chọn ở tab Chatbot: tốn hạn mức, và lời thoại của tàu sẽ được GỬI tới nhà cung cấp đó. Bản dịch lưu trên máy, mỗi dòng chỉ dịch một lần. Lời thoại chỉ hiện tiếng Việt khi bạn chọn “Việt” ở trên.",
                "Translates the Japanese text with AI using the API key and quota of the provider chosen in the Chatbot tab: it uses quota, and the ship's quotes are SENT to that provider. Translations are stored on the device, once per line. Quotes only show in Vietnamese when “Vietnamese” is selected above.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        when (availability) {
            UiLogic.TranslateAvailability.NEED_SERVICE -> Text(
                tr("Hãy bật nhân vật ở tab Trang chủ để dịch (việc dịch chạy trong dịch vụ nền cùng nhân vật).", "Start the character on the Home tab to translate (translation runs in the character's background service)."),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            UiLogic.TranslateAvailability.NEED_KEY -> Text(
                tr("Chưa có API Key: dán key ở tab Chatbot rồi quay lại.", "No API key yet: paste one in the Chatbot tab, then come back."),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            UiLogic.TranslateAvailability.OK -> {}
        }
        Text(tr("Xưng hô sẽ dùng: tự xưng “${pair.self}”, gọi bạn là “${pair.user}”.", "Pronouns used: calls itself “${pair.self}”, calls you “${pair.user}”."), style = MaterialTheme.typography.bodyMedium)

        MoeButton(
            onClick = { OverlayIntents.sendTranslate(context, TranslateScope.CURRENT_SKIN, TranslateMode.NORMAL, pair) },
            Modifier.fillMaxWidth(), enabled = canStart,
        ) { Text(tr("Dịch lời thoại của trang phục hiện tại", "Translate the current outfit's quotes")) }
        MoeButton(
            onClick = { OverlayIntents.sendTranslate(context, TranslateScope.WHOLE_SHIP, TranslateMode.NORMAL, pair) },
            Modifier.fillMaxWidth(), enabled = canStart,
        ) { Text(tr("Dịch cả tàu", "Translate the whole ship")) }
        OutlinedButton(onClick = { confirmRedo = true }, Modifier.fillMaxWidth(), enabled = canStart) { Text(tr("Dịch lại…", "Retranslate…")) }

        // ---- tiến độ / kết quả / lỗi
        val statusText = OverlayStrings.translation(translation, settings.language)
        if (running) LinearProgressIndicator(progress = { UiLogic.progressFraction(translation) }, Modifier.fillMaxWidth())
        if (statusText.isNotEmpty()) {
            Text(
                statusText, style = MaterialTheme.typography.bodyMedium,
                color = if (translation.state == TranslateState.FAILED) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
        if (running) OutlinedButton(onClick = { OverlayIntents.sendCancelTranslate(context) }) { Text(tr("Huỷ dịch", "Cancel translation")) }
        if (UiLogic.showStalePrompt(translation, dismissedStale)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // KHÔNG tự dịch lại: chỉ khi người dùng đồng ý. Phạm vi để trống = đúng phạm vi của lượt vừa rồi (engine nhớ)
                MoeButton(onClick = { OverlayIntents.sendTranslate(context, null, TranslateMode.REDO_STALE, pair) }, enabled = canStart) { Text(tr("Dịch lại", "Retranslate")) }
                OutlinedButton(onClick = { dismissedStale = translation }) { Text(tr("Giữ bản dịch cũ", "Keep old translation")) }
            }
        }
    }

    if (confirmRedo) {
        AlertDialog(
            onDismissRequest = { confirmRedo = false },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Dịch lại TOÀN BỘ dòng trong phạm vi chọn, kể cả dòng đã dịch tốt? Việc này tốn hạn mức API.", "Retranslate EVERY line in the chosen scope, including lines already translated well? This uses API quota."))
                    OutlinedButton(onClick = {
                        confirmRedo = false
                        OverlayIntents.sendTranslate(context, TranslateScope.CURRENT_SKIN, TranslateMode.REDO_ALL, pair)
                    }, Modifier.fillMaxWidth()) { Text(tr("Trang phục hiện tại", "Current outfit")) }
                    OutlinedButton(onClick = {
                        confirmRedo = false
                        OverlayIntents.sendTranslate(context, TranslateScope.WHOLE_SHIP, TranslateMode.REDO_ALL, pair)
                    }, Modifier.fillMaxWidth()) { Text(tr("Cả tàu", "Whole ship")) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { confirmRedo = false }) { Text(tr("Huỷ", "Cancel")) } },
        )
    }
}
