package com.moemoesecretary.app

import android.app.Application
import com.moemoesecretary.data.CrashLog

class MoeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this) // mọi lỗi làm sập tiến trình (kể cả trong dịch vụ nổi) được ghi lại để xem ở tab Công cụ
    }
}
