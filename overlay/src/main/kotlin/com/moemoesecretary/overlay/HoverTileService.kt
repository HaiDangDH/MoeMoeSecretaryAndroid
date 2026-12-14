package com.moemoesecretary.overlay

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Ô cài đặt nhanh: bật / tắt Hover Mode (chạm xuyên qua nhân vật) mà không cần mở ứng dụng. Chưa chạy nhân vật thì chạm sẽ bật nó. */
class HoverTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onStartListening() {
        job = scope.launch { OverlayRuntime.state.collect { render(it) } }
    }

    override fun onStopListening() {
        job?.cancel()
        job = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        val s = OverlayRuntime.state.value
        try {
            if (!s.running) OverlayIntents.start(this) else OverlayIntents.send(this, OverlayIntents.ACTION_TOGGLE_HOVER)
        } catch (e: Exception) {
            // hệ thống không cho khởi động dịch vụ nền từ ô này: người dùng bật từ ứng dụng
        }
    }

    private fun render(s: OverlayRuntime.State) {
        val tile = qsTile ?: return
        tile.state = if (s.running && s.hover) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_hover)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(if (s.running && s.hover) R.string.tile_subtitle_on else R.string.tile_subtitle_off)
        tile.updateTile()
    }
}
