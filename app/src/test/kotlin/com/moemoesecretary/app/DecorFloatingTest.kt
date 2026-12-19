package com.moemoesecretary.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** Số liệu của chuyển động lơ lửng (phần dựng chuyển động nằm ở Compose nên kiểm tay). Kỳ vọng tính từ hằng số để chỉnh được mà test không hỏng. */
class DecorFloatingTest {
    @Test
    fun amplitudeIsAFractionOfTheCharacterHeight() {
        assertEquals(1000f * DecorFloating.AMPLITUDE_FRACTION, DecorFloating.amplitudePx(1000f), 0.001f)
        assertEquals(2f * DecorFloating.amplitudePx(500f), DecorFloating.amplitudePx(1000f), 0.001f, "tỉ lệ thuận với chiều cao nhân vật")
    }

    @Test
    fun noSizeMeansNoMotion() {
        assertEquals(0f, DecorFloating.amplitudePx(0f))
        assertEquals(0f, DecorFloating.amplitudePx(-10f))
    }
}
