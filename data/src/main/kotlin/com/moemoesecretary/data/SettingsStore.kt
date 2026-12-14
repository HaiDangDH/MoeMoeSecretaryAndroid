package com.moemoesecretary.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.moemoesecretary.core.Settings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Phạm vi sống suốt tiến trình cho việc GHI dữ liệu: không gắn với Activity / Service nên lần ghi cuối khi thoát không bị huỷ,
 * và (quan trọng) không chạy trên luồng chính.
 */
object ProcessScopes {
    val io: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

/**
 * Cài đặt lưu bằng DataStore (một chuỗi JSON, khoá giữ nguyên như config.yaml của bản Python). Đọc luôn qua
 * [Settings.sanitize] nên dữ liệu hỏng / thiếu khoá không bao giờ làm ứng dụng lỗi.
 *
 * Mọi lần ghi chạy trên [ioDispatcher]: DataStore chạy khối `edit { }` trong NGỮ CẢNH CỦA NGƯỜI GỌI, nên nếu người gọi là luồng
 * chính đang bị chặn (như `runBlocking` lúc tắt nhân vật) thì lần ghi sẽ không bao giờ xong -> treo cả ứng dụng. Không được đổi.
 */
class SettingsStore(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope,
    debounceMs: Long = 1500,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    onError: (Exception) -> Unit = { Log.w(TAG, "Ghi cài đặt lỗi", it) },
) {
    constructor(context: Context, scope: CoroutineScope) : this(context.applicationContext.settingsDataStore, scope)

    private val saver = DebouncedSaver<Settings>(scope, debounceMs, onError) { value ->
        withContext(ioDispatcher) { dataStore.edit { it[KEY] = Settings.encode(value) } }
    }

    val settings: Flow<Settings> = dataStore.data.map { Settings.decodeLenient(it[KEY] ?: "{}") }

    suspend fun load(): Settings = settings.first()

    /** Lưu có gộp (1,5 giây): dùng cho thay đổi liên tục như điểm tương tác. */
    fun save(settings: Settings) = saver.submit(settings)

    /** Lưu ngay: dùng cho sự kiện một lần (trao nhẫn, đổi tàu...). */
    suspend fun saveNow(settings: Settings) = saver.saveNow(settings)

    /** Lưu ngay nhưng KHÔNG chặn người gọi (an toàn trên luồng chính, kể cả khi dịch vụ đang tắt). Thứ tự gọi được giữ. */
    fun saveNowAsync(settings: Settings): Job = saver.saveNowAsync(settings)

    /** Xả giá trị đang chờ (thoát / chuyển nền). */
    suspend fun flush() = saver.flush()

    companion object {
        private const val TAG = "MoeSettings"
        private val KEY = stringPreferencesKey("settings_json")

        @Volatile
        private var instance: SettingsStore? = null

        /** Một bản DUY NHẤT cho cả :app và dịch vụ nổi (cùng bộ gộp ghi, cùng mutex): hai bản riêng dễ ghi đè nhau. */
        fun shared(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext, ProcessScopes.io).also { instance = it }
            }
    }
}

/** Sao lưu / khôi phục cài đặt thành JSON. Mặc định KHÔNG gồm API Key để file chia sẻ được. */
object SettingsBackup {
    fun toJson(settings: Settings, includeApiKey: Boolean = false): String =
        Settings.encode(if (includeApiKey) settings else settings.copy(chatApiKey = ""))

    /** Nhập từ JSON: mọi giá trị được làm sạch; [keepApiKeyFrom] giữ lại API Key hiện tại nếu file nhập không có. */
    fun fromJson(text: String, keepApiKeyFrom: Settings? = null): Settings {
        val parsed = Settings.decodeLenient(text)
        return if (parsed.chatApiKey.isEmpty() && keepApiKeyFrom != null) parsed.copy(chatApiKey = keepApiKeyFrom.chatApiKey) else parsed
    }
}
