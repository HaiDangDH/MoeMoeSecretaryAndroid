package com.moemoesecretary.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** JVM nhận vài cú pháp regex mà Android (ICU) từ chối: test thường vẫn xanh trong khi máy thật sập. */
class AndroidRegexTest {
    @Test
    fun mainSourcesAvoidRegexFlagsAndroidRejects() {
        // Gradle chạy test với thư mục làm việc = module (android/core)
        val sources = File("..").walkTopDown().onEnter { it.name != "build" }
            .filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }.toList()
        assertTrue(sources.size > 20, "không tìm thấy mã nguồn từ ${File("..").absolutePath}")
        val banned = listOf("(?U)", "(?u)", "UNICODE_CHARACTER_CLASS", "CANON_EQ")
        val bad = sources.filter { f -> f.readText().let { text -> banned.any { it in text } } }.map { it.name }
        assertEquals(emptyList(), bad)
    }
}
