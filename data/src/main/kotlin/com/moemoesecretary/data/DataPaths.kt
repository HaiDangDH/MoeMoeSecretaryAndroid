package com.moemoesecretary.data

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** Vị trí lưu dữ liệu: `filesDir/ships` (bền vững) và `cacheDir/downloads` (tệp tạm `.part`, hệ thống có thể dọn). */
class DataPaths(val filesDir: File, val cacheDir: File) {
    val shipsRoot: File get() = File(filesDir, "ships")
    val tempDir: File get() = File(cacheDir, "downloads")

    companion object {
        fun from(context: Context): DataPaths = DataPaths(context.filesDir, context.cacheDir)
    }
}

/** OkHttpClient dùng chung (một bộ kết nối cho cả Wiki lẫn chat). */
object DataHttp {
    fun baseClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Wiki: theo chuyển hướng (như trình duyệt), timeout 20 giây. */
    fun wikiClient(base: OkHttpClient = baseClient()): OkHttpClient = base.newBuilder().followRedirects(true).build()
}
