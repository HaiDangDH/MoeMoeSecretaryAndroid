package com.moemoesecretary.overlay

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager

/** Tham số cửa sổ nổi chuẩn: gốc toạ độ ở góc trên-trái MÀN HÌNH, cho phép đặt sát / tràn mép. */
internal fun overlayParams(width: Int, height: Int, touchable: Boolean, focusable: Boolean = false): WindowManager.LayoutParams {
    var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    return WindowManager.LayoutParams(width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
    }
}
