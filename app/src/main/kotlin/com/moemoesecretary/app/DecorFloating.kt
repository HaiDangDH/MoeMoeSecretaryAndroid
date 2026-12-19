package com.moemoesecretary.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Chuyển động "lơ lửng" của nhân vật trên màn decor: nhích lên xuống nhẹ, êm (chậm ở hai đầu), lặp mãi.
 * Phần số liệu để riêng cho dễ chỉnh và test; muốn nhân vật bay mạnh / yếu / nhanh / chậm hơn thì đổi hai hằng số dưới đây.
 */
internal object DecorFloating {
    /** Biên độ = tỉ lệ chiều cao nhân vật: nhích lên và xuống mỗi bên chừng đó (tổng dao động gấp đôi). */
    const val AMPLITUDE_FRACTION = 0.02f

    /** Thời gian đi từ điểm thấp nhất lên điểm cao nhất (nửa chu kỳ); cả chu kỳ dài gấp đôi. */
    const val HALF_PERIOD_MS = 2200

    /** Biên độ (px) cho nhân vật cao [characterHeightPx] px; chưa có kích thước (<= 0) thì không nhích. */
    fun amplitudePx(characterHeightPx: Float): Float = if (characterHeightPx > 0f) characterHeightPx * AMPLITUDE_FRACTION else 0f
}

/**
 * Làm phần tử nhích lên xuống như đang lơ lửng. Đặt TRƯỚC `pointerInput` để vùng chạm đi theo nhân vật.
 * Vị trí chỉ đọc lúc vẽ (trong `graphicsLayer`) nên không làm vẽ lại cả màn hình mỗi khung hình; tự dừng khi người dùng tắt hiệu ứng
 * động của hệ thống.
 */
@Composable
internal fun Modifier.decorHover(): Modifier {
    val transition = rememberInfiniteTransition(label = "decorHover")
    val phase by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(DecorFloating.HALF_PERIOD_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "decorHoverPhase",
    )
    return this.graphicsLayer { translationY = phase * DecorFloating.amplitudePx(size.height) }
}
