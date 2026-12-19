package com.moemoesecretary.data

import com.moemoesecretary.core.ApiSettings
import com.moemoesecretary.core.ChatApiError
import com.moemoesecretary.core.ChatCall
import com.moemoesecretary.core.ChatLimits
import com.moemoesecretary.core.ChatProtocol
import com.moemoesecretary.core.ChatTransport
import com.moemoesecretary.core.HttpReply
import com.moemoesecretary.core.SummaryCall
import com.moemoesecretary.core.TranslateCall
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Hạn chờ (ms): kết nối 6 s, đọc 20 s như bản Python; tổng một lệnh gọi tối đa 45 s. */
data class ChatTimeouts(
    val connectMs: Long = (ChatLimits.CONNECT_TIMEOUT_S * 1000).toLong(),
    val readMs: Long = (ChatLimits.READ_TIMEOUT_S * 1000).toLong(),
    val callMs: Long = 45_000,
)

/** Theo dõi lệnh gọi đang chạy để huỷ ngay giữa chừng (đóng khung chat / đổi nhân vật / dừng service). */
class CallTracker {
    @Volatile var cancelled: Boolean = false
        private set
    @Volatile private var current: Call? = null

    fun track(call: Call) {
        current = call
        if (cancelled) call.cancel()
    }

    fun cancel() {
        cancelled = true
        current?.cancel()
    }
}

/**
 * Cài [ChatTransport] bằng OkHttp. Lỗi truyền tải được phân loại: timeout -> "timeout", còn lại -> "network".
 * KHÔNG theo chuyển hướng: khoá API không bao giờ được gửi sang địa chỉ khác ngoài ý người dùng.
 */
class OkHttpChatTransport(
    client: OkHttpClient,
    private val tracker: CallTracker? = null,
    timeouts: ChatTimeouts = ChatTimeouts(),
) : ChatTransport {
    private val client: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(timeouts.connectMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeouts.readMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeouts.callMs, TimeUnit.MILLISECONDS)
        .build()

    override fun post(url: String, headers: Map<String, String>, body: String): HttpReply {
        val httpUrl = try {
            url.toHttpUrl()
        } catch (e: IllegalArgumentException) {
            throw ChatApiError("endpoint", "địa chỉ không hợp lệ")
        }
        val request = try {
            Request.Builder().url(httpUrl).apply { headers.forEach { (k, v) -> header(k, v) } }
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        } catch (e: IllegalArgumentException) {
            // OkHttp từ chối ký tự ngoài ASCII in được / xuống dòng trong giá trị header (thường là API Key dán thừa ký tự)
            throw ChatApiError("bad_key", "API Key chứa ký tự không hợp lệ (xuống dòng, khoảng trắng lạ hoặc chữ có dấu)")
        }
        val call = client.newCall(request)
        tracker?.track(call)
        val reply = try {
            call.execute().use { resp -> HttpReply(resp.code, resp.body?.string() ?: "") }
        } catch (e: IOException) {
            if (call.isCanceled()) throw ChatApiError("network", "đã huỷ")
            if (e is InterruptedIOException) throw ChatApiError("timeout", e.message.orEmpty()) // gồm cả SocketTimeoutException
            throw ChatApiError("network", e.message.orEmpty())
        }
        return reply
    }
}

/**
 * Máy khách chat (chuẩn OpenAI `/chat/completions`). Mọi hàm là `suspend`, chạy ở Dispatchers.IO và HUỶ ĐƯỢC: huỷ coroutine
 * thì lệnh gọi OkHttp đang chờ bị cắt ngay (không đợi hết timeout).
 */
class ChatbotClient(
    private val client: OkHttpClient = DataHttp.baseClient(),
    private val sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    private val timeouts: ChatTimeouts = ChatTimeouts(),
) {
    /** Gửi một lượt chat. Trả về văn bản thô của AI; lỗi -> [ChatApiError]. */
    suspend fun send(call: ChatCall): String =
        execute { transport, cancelled ->
            ChatProtocol.generate(call.settings, listOf(call.systemPrompt), call.turns, transport, cancel = cancelled, sleepMs = sleepMs)
        }

    /** Tóm tắt nền cho bộ nhớ dài hạn (nhiệt độ thấp, nhiều token hơn một lượt chat). Trả về văn bản thô; lỗi -> [ChatApiError]. */
    suspend fun summarize(call: SummaryCall): String =
        execute { transport, cancelled ->
            ChatProtocol.generate(
                call.settings, listOf(call.systemPrompt), call.turns, transport,
                maxTokens = ChatLimits.SUMMARY_TOKENS, temperature = ChatLimits.SUMMARY_TEMPERATURE, cancel = cancelled, sleepMs = sleepMs,
            )
        }

    /**
     * Một lô dịch lời thoại: chờ [TranslateCall.delayMs] (lùi nhịp do engine quyết định; huỷ coroutine là dừng chờ ngay) rồi gọi API với
     * [TranslateCall.maxTokens] / [TranslateCall.temperature]. Trả về văn bản thô (mảng JSON do model sinh); lỗi -> [ChatApiError].
     */
    suspend fun translate(call: TranslateCall): String {
        if (call.delayMs > 0) delay(call.delayMs)
        return execute { transport, cancelled ->
            ChatProtocol.generate(
                call.settings, listOf(call.systemPrompt), call.turns, transport,
                maxTokens = call.maxTokens, temperature = call.temperature, cancel = cancelled, sleepMs = sleepMs,
            )
        }
    }

    /** Nút "Kiểm tra kết nối API". Thành công = trả về bình thường; lỗi -> [ChatApiError]. */
    suspend fun checkConnection(settings: ApiSettings) {
        execute { transport, cancelled -> ChatProtocol.checkConnection(settings, transport, cancelled, sleepMs) }
    }

    private suspend fun <T> execute(block: (ChatTransport, () -> Boolean) -> T): T = coroutineScope {
        val tracker = CallTracker()
        val worker = async(Dispatchers.IO) {
            try {
                block(OkHttpChatTransport(client, tracker, timeouts)) { tracker.cancelled }
            } catch (e: ChatApiError) {
                // Huỷ làm OkHttp ném IOException("Canceled") -> ChatApiError. Nếu để nguyên, lỗi "thật" này thắng CancellationException
                // và lọt lên coroutine cha (làm sập cả scope). Đổi lại thành huỷ để coroutineScope kết thúc êm.
                if (tracker.cancelled) throw CancellationException("đã huỷ", e) else throw e
            }
        }
        try {
            worker.await()
        } catch (e: CancellationException) {
            tracker.cancel() // cắt lệnh gọi đang chờ; coroutineScope sẽ đợi worker kết thúc gần như tức thì
            throw e
        }
    }
}
