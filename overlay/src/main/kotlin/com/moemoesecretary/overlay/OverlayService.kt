package com.moemoesecretary.overlay

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Dịch vụ nền loại specialUse giữ nhân vật nổi sống khi ứng dụng bị đóng. Thứ tự BẮT BUỘC của Android 15: thêm cửa sổ nổi TRƯỚC khi
 * gọi startForeground. Thiếu quyền "Hiển thị trên ứng dụng khác" thì vẫn phải gọi startForeground (nếu không hệ thống kill ứng dụng vì
 * ForegroundServiceDidNotStartInTime), rồi tách thông báo hướng dẫn ra và dừng sạch.
 */
class OverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: OverlayController? = null
    private var lastNotificationKey: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (val action = intent?.action ?: OverlayIntents.ACTION_START) {
            OverlayIntents.ACTION_START -> startOverlay()
            OverlayIntents.ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }
            else -> controller?.handleAction(action, intent)
        }
        return START_STICKY
    }

    private fun startOverlay() {
        val existing = controller
        if (existing != null) { // đã chạy: chỉ cần bảo đảm vẫn ở foreground (lệnh startForegroundService nào cũng đòi startForeground)
            promote(NotificationHelper.build(this, existing.shipName, existing.language, existing.hoverOn, existing.focusEndsAtWallMs))
            return
        }
        if (!OverlayIntents.hasOverlayPermission(this)) {
            val language = if (Locale.getDefault().language == "vi") "vi" else "en"
            promote(NotificationHelper.buildPermission(this, language), NotificationHelper.PERMISSION_NOTIFICATION_ID)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) // giữ lại thông báo hướng dẫn sau khi dịch vụ dừng
            stopSelf()
            return
        }
        val c = OverlayController(this, scope) { refreshNotification() }
        c.attachCharacterWindow() // addView TRƯỚC startForeground
        controller = c
        promote(NotificationHelper.build(this, "", "vi", hover = false, focusEndsAtWallMs = null))
        OverlayRuntime.update { it.copy(running = true) }
        scope.launch { c.start() }
    }

    private fun promote(notification: android.app.Notification, id: Int = NotificationHelper.NOTIFICATION_ID) {
        val type = if (android.os.Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, id, notification, type)
    }

    /** Cập nhật thông báo khi tên tàu / Hover / Focus đổi (bỏ qua nếu nội dung không đổi: engine báo làm mới mỗi lần chạm). */
    private fun refreshNotification() {
        val c = controller ?: return
        val key = "${c.shipName}|${c.hoverOn}|${c.focusEndsAtWallMs}|${c.language}"
        OverlayRuntime.update { it.copy(hover = c.hoverOn, focus = c.focusEndsAtWallMs != null, ship = c.shipName) }
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        val n = NotificationHelper.build(this, c.shipName, c.language, c.hoverOn, c.focusEndsAtWallMs)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NotificationHelper.NOTIFICATION_ID, n)
    }

    private fun shutdown() {
        controller?.destroy()
        controller = null
        OverlayRuntime.update { OverlayRuntime.State() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        controller?.destroy()
        controller = null
        OverlayRuntime.update { OverlayRuntime.State() }
        scope.cancel()
        super.onDestroy()
    }
}
