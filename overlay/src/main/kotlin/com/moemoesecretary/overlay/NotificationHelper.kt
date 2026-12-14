package com.moemoesecretary.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat

/** Thông báo của dịch vụ nền. Android chỉ hiện tối đa 3 nút trên một thông báo: Chat, Hover, Thoát. Các lệnh còn lại vẫn nhận được qua [OverlayIntents]. */
internal object NotificationHelper {
    const val CHANNEL_ID = "moe_overlay"
    const val NOTIFICATION_ID = 1001
    const val PERMISSION_NOTIFICATION_ID = 1002

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Moe Moe Secretary", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
    }

    private fun servicePending(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(context, requestCode, OverlayIntents.intent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun openAppPending(context: Context, route: String): PendingIntent? =
        OverlayLauncher.intentFor(context, route)?.let { PendingIntent.getActivity(context, 10, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }

    /** [focusEndsAtWallMs] != null: đang Focus, hiện đồng hồ đếm ngược ngay trên thông báo (hệ thống tự đếm, không cần cập nhật mỗi giây). */
    fun build(context: Context, ship: String, language: String, hover: Boolean, focusEndsAtWallMs: Long?): Notification {
        val b = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(OverlayStrings.notificationTitle(ship, language))
            .setContentText(OverlayStrings.notificationText(hover, language))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending(context, OverlayLauncher.ROUTE_SETTINGS))
            .addAction(0, OverlayStrings.actionChat(language), servicePending(context, OverlayIntents.ACTION_OPEN_CHAT, 1))
            .addAction(0, OverlayStrings.actionHover(hover, language), servicePending(context, OverlayIntents.ACTION_TOGGLE_HOVER, 2))
            .addAction(0, OverlayStrings.actionQuit(language), servicePending(context, OverlayIntents.ACTION_STOP, 3))
        if (focusEndsAtWallMs != null) {
            b.setContentText(OverlayStrings.focusRunning(language))
            b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(focusEndsAtWallMs).setShowWhen(true)
        }
        return b.build()
    }

    /** Thiếu quyền "Hiển thị trên ứng dụng khác": hướng dẫn cấp lại, chạm vào để mở đúng màn hình cài đặt. */
    fun buildPermission(context: Context, language: String): Notification {
        val open = PendingIntent.getActivity(context, 11, OverlayIntents.overlayPermissionIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(OverlayStrings.permissionTitle(language))
            .setContentText(OverlayStrings.permissionText(language))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }
}
