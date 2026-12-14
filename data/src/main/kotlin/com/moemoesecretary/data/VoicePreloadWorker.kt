package com.moemoesecretary.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tải trước trọn bộ giọng nói của một nhóm thoại ở nền (WorkManager): chỉ chạy khi có mạng không tính phí và pin không yếu;
 * mất mạng / bị dừng giữa chừng thì tự thử lại, phần đã tải không tải lại.
 */
class VoicePreloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val title = inputData.getString(KEY_SHIP) ?: return@withContext Result.failure()
        val group = inputData.getString(KEY_GROUP) ?: return@withContext Result.failure()
        val paths = DataPaths.from(applicationContext)
        val cache = ShipCache(paths.shipsRoot, paths.tempDir)
        val ship = cache.findByTitle(title) ?: return@withContext Result.failure()
        val urls = ShipCache.voiceUrlsFor(ship.quotes, group)
        if (urls.isEmpty()) return@withContext Result.success()

        val scraper = WikiScraper(DataHttp.wikiClient(), paths.tempDir)
        val result = cache.preloadVoices(ship, group, urls, scraper, shouldContinue = { !isStopped })
        if (result.complete) Result.success() else Result.retry() // chưa trọn bộ (mất mạng / bị dừng) -> thử lại sau
    }

    companion object {
        const val KEY_SHIP = "ship_wiki_title"
        const val KEY_GROUP = "group"

        /** Hẹn tải trước bộ thoại [group] của tàu [wikiTitle]. Gọi lại nhiều lần vẫn chỉ có MỘT việc cho mỗi (tàu, nhóm). */
        fun enqueue(context: Context, wikiTitle: String, group: String) {
            val request = OneTimeWorkRequestBuilder<VoicePreloadWorker>()
                .setInputData(workDataOf(KEY_SHIP to wikiTitle, KEY_GROUP to group))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("voices:$wikiTitle:$group", ExistingWorkPolicy.KEEP, request)
        }
    }
}
