package com.moemoesecretary.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Trạng thái toàn tiến trình của lớp nổi: Quick Settings tile và giao diện :app đọc từ đây. */
object OverlayRuntime {
    data class State(val running: Boolean = false, val hover: Boolean = false, val focus: Boolean = false, val ship: String = "")

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> get() = mutable

    internal fun update(change: (State) -> State) {
        mutable.value = change(mutable.value)
    }
}

/** Các lệnh gửi tới [OverlayService] (từ thông báo, tile, :app). */
object OverlayIntents {
    const val ACTION_START = "com.moemoesecretary.overlay.START"
    const val ACTION_STOP = "com.moemoesecretary.overlay.STOP"
    const val ACTION_TOGGLE_HOVER = "com.moemoesecretary.overlay.TOGGLE_HOVER"
    const val ACTION_OPEN_CHAT = "com.moemoesecretary.overlay.OPEN_CHAT"
    const val ACTION_NEXT_SKIN = "com.moemoesecretary.overlay.NEXT_SKIN"
    const val ACTION_PREV_SKIN = "com.moemoesecretary.overlay.PREV_SKIN"
    const val ACTION_TOGGLE_VISIBLE = "com.moemoesecretary.overlay.TOGGLE_VISIBLE"
    const val ACTION_START_FOCUS = "com.moemoesecretary.overlay.START_FOCUS"
    const val ACTION_CANCEL_FOCUS = "com.moemoesecretary.overlay.CANCEL_FOCUS"
    const val ACTION_RELOAD_SHIP = "com.moemoesecretary.overlay.RELOAD_SHIP"
    const val ACTION_RESET_PROGRESS = "com.moemoesecretary.overlay.RESET_PROGRESS"
    const val ACTION_HISTORY_CLEARED = "com.moemoesecretary.overlay.HISTORY_CLEARED"
    const val ACTION_SET_POINTS = "com.moemoesecretary.overlay.SET_POINTS"
    const val ACTION_IMPORT_SETTINGS = "com.moemoesecretary.overlay.IMPORT_SETTINGS"
    const val EXTRA_SECONDS = "seconds"
    const val EXTRA_POINTS = "points"
    const val EXTRA_SHIP_NAME = "ship_name"
    const val EXTRA_SETTINGS_JSON = "settings_json"

    internal fun intent(context: Context, action: String): Intent = Intent(context, OverlayService::class.java).setAction(action)

    /** Bật nhân vật nổi (gọi từ giao diện, khi ứng dụng đang ở trước màn hình). */
    fun start(context: Context) {
        ContextCompat.startForegroundService(context, intent(context, ACTION_START))
    }

    /** Gửi một lệnh tới service đang chạy (không khởi động service mới). */
    fun send(context: Context, action: String, seconds: Int? = null) {
        val i = intent(context, action)
        if (seconds != null) i.putExtra(EXTRA_SECONDS, seconds)
        deliver(context, i)
    }

    /** Đặt điểm tương tác của [ship] (nhân vật đang hiển thị) = [points]. Chỉ gọi khi dịch vụ đang chạy; khi tắt thì :app tự ghi DataStore. */
    fun sendSetPoints(context: Context, ship: String, points: Int) =
        deliver(context, intent(context, ACTION_SET_POINTS).putExtra(EXTRA_SHIP_NAME, ship).putExtra(EXTRA_POINTS, points))

    /** NHẬP cài đặt: dịch vụ thay toàn bộ, kể cả điểm / quà / nhẫn (đường tường minh duy nhất được phép ghi đè tiến trình). */
    fun sendImport(context: Context, settingsJson: String) =
        deliver(context, intent(context, ACTION_IMPORT_SETTINGS).putExtra(EXTRA_SETTINGS_JSON, settingsJson))

    private fun deliver(context: Context, i: Intent) {
        try {
            context.startService(i)
        } catch (e: Exception) {
            // service chưa chạy và ứng dụng đang ở nền: bỏ qua
        }
    }

    fun stop(context: Context) = send(context, ACTION_STOP)

    fun hasOverlayPermission(context: Context): Boolean = android.provider.Settings.canDrawOverlays(context)

    /** Mở màn hình "Hiển thị trên ứng dụng khác" của chính ứng dụng. */
    fun overlayPermissionIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Mở màn hình của :app từ lớp nổi (Cài đặt, Lịch sử chat). :app đọc [EXTRA_ROUTE] trong intent khởi chạy. */
object OverlayLauncher {
    const val EXTRA_ROUTE = "route"
    const val EXTRA_SHIP = "ship"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_HISTORY = "history"

    fun intentFor(context: Context, route: String, ship: String? = null): Intent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            putExtra(EXTRA_ROUTE, route)
            if (ship != null) putExtra(EXTRA_SHIP, ship)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
}
