package com.moemoesecretary.app

import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.moemoesecretary.core.Settings
import com.moemoesecretary.data.SettingsStore
import com.moemoesecretary.overlay.DecorBridge
import com.moemoesecretary.overlay.OverlayIntents
import com.moemoesecretary.overlay.OverlayRuntime

/**
 * Màn hình decor: toàn màn hình, giữ sáng, ẩn thanh hệ thống, khoá xoay ngang (xem manifest). Activity này CHỦ của trạng thái "đang decor":
 * mở ra thì yêu cầu [DecorBridge.request] (true) (và bật dịch vụ nổi nếu chưa chạy); đóng thì trả về false, controller khôi phục nhân vật nổi.
 * Trạng thái "đang decor" chỉ tồn tại lúc chạy, không lưu vào cài đặt: mở lại ứng dụng không tự vào decor.
 */
class DecorActivity : ComponentActivity() {
    private val permitted = mutableStateOf(true)
    private var begun = false
    private var startedService = false // dịch vụ nổi do chính màn decor bật: thoát decor thì tắt lại, trả về đúng trạng thái trước đó

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        val store = SettingsStore.shared(applicationContext)
        setContent {
            val loaded by store.settings.collectAsState(initial = null) // null = chưa đọc xong cài đặt
            val settings = loaded ?: Settings()
            val ui by DecorBridge.ui.collectAsState()
            val runtime by OverlayRuntime.state.collectAsState()
            var wasRunning by remember { mutableStateOf(false) }
            LaunchedEffect(runtime.running) { // dịch vụ nổi bị tắt (nút Thoát ở thông báo, hệ thống kill...): màn decor không còn gì để vẽ
                if (runtime.running) wasRunning = true else if (wasRunning) finish()
            }
            MoeTheme("dark") {
                CompositionLocalProvider(LocalLang provides settings.language) {
                    if (permitted.value) DecorScreen(ui, backgroundChoice = loaded?.decorBackground, onExit = { finish() })
                    else DecorPermissionScreen(onOpenSettings = { startActivity(OverlayIntents.overlayPermissionIntent(this@DecorActivity)) }, onBack = { finish() })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val ok = OverlayIntents.hasOverlayPermission(this) // người dùng có thể vừa cấp quyền ở Cài đặt hệ thống rồi quay lại
        permitted.value = ok
        if (ok && !begun) {
            begun = true
            startedService = !OverlayRuntime.state.value.running
            DecorBridge.request(true)
            if (startedService) {
                try {
                    OverlayIntents.start(this)
                } catch (e: Exception) {
                    // hệ thống không cho khởi động dịch vụ nền lúc này: màn decor giữ trạng thái "đang nạp"; người dùng thoát và bật nhân vật từ Trang chủ
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Rời màn hình khi máy đang sáng (Home, đa nhiệm, ứng dụng khác): kết thúc decor để nhân vật nổi quay lại.
        // Tắt màn hình bằng nút nguồn thì giữ nguyên: bật lại vẫn là màn decor.
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!isChangingConfigurations && !isFinishing && pm.isInteractive) finish()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            DecorBridge.request(false)
            if (startedService) OverlayIntents.stop(this)
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() // thanh hệ thống vừa kéo ra tạm thời: ẩn lại
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
