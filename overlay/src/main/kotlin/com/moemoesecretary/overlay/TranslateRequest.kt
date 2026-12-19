package com.moemoesecretary.overlay

import com.moemoesecretary.core.PronounPair
import com.moemoesecretary.core.Pronouns
import com.moemoesecretary.core.TranslateMode
import com.moemoesecretary.core.TranslateScope

/**
 * Lệnh "dịch lời thoại" từ :app gửi tới dịch vụ nổi (Kotlin thuần để kiểm thử trên JVM). Trường thiếu / sai thì mang giá trị an toàn:
 * [scope] null = dùng phạm vi của lượt gần nhất; [mode] sai -> NORMAL; xưng hô rỗng -> lấy từ cài đặt hiện hành của dịch vụ ([pairOr]).
 */
data class TranslateRequest(val scope: TranslateScope?, val mode: TranslateMode, val selfPronoun: String, val userPronoun: String) {
    /** Cặp xưng hô sẽ dùng: từng trường lấy từ lệnh (đã làm sạch) nếu có, không thì từ [base] (thường là `Pronouns.resolve(settings, tàu)`). */
    fun pairOr(base: PronounPair): PronounPair =
        PronounPair(Pronouns.clean(selfPronoun).ifEmpty { base.self }, Pronouns.clean(userPronoun).ifEmpty { base.user })

    companion object {
        fun parse(scope: String?, mode: String?, selfPronoun: String?, userPronoun: String?): TranslateRequest = TranslateRequest(
            scope = TranslateScope.entries.firstOrNull { it.name == scope },
            mode = TranslateMode.entries.firstOrNull { it.name == mode } ?: TranslateMode.NORMAL,
            selfPronoun = selfPronoun.orEmpty(),
            userPronoun = userPronoun.orEmpty(),
        )
    }
}
