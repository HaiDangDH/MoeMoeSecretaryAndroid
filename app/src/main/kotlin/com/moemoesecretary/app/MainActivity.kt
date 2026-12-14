package com.moemoesecretary.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.moemoesecretary.core.Settings
import kotlinx.coroutines.flow.map
import com.moemoesecretary.data.SettingsStore
import com.moemoesecretary.overlay.OverlayLauncher

class MainActivity : ComponentActivity() {
    /** Tăng mỗi lần quay lại ứng dụng: các màn hình đọc lại trạng thái quyền (người dùng vừa cấp xong ở Cài đặt hệ thống). */
    private val resumeTick = mutableIntStateOf(0)

    /** Tab được yêu cầu từ lớp nổi (Cài đặt / Lịch sử); -1 = không có. */
    private val routeTab = mutableIntStateOf(-1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleRoute(intent)
        val store = SettingsStore.shared(applicationContext) // cùng bản với dịch vụ nổi (xem SettingsStore.shared)
        setContent {
            val theme by remember { store.settings.map<Settings, String?> { it.themeMode } }.collectAsState(initial = null)
            MoeTheme(theme) {
                AppRoot(store = store, resumeTick = resumeTick.intValue, requestedTab = routeTab.intValue, onRouteConsumed = { routeTab.intValue = -1 })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRoute(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    private fun handleRoute(i: Intent?) {
        routeTab.intValue = when (i?.getStringExtra(OverlayLauncher.EXTRA_ROUTE)) {
            OverlayLauncher.ROUTE_SETTINGS -> Tabs.CHARACTER
            OverlayLauncher.ROUTE_HISTORY -> Tabs.HISTORY
            else -> -1
        }
    }
}
