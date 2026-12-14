package com.moemoesecretary.data

import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.Skin
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShipCacheTest {
    private lateinit var dir: File
    private lateinit var cache: ShipCache

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("cache-test").toFile()
        cache = ShipCache(File(dir, "ships"), File(dir, "tmp"))
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun ship(name: String = "New Jersey") = ShipData(
        name = name, wikiTitle = name.replace(" ", "_"),
        skins = listOf(Skin("Default", "https://x/images/a/ab/Default.png"), Skin("Wedding", "https://x/images/b/bc/Wedding.png", listOf("Oath"))),
        quotes = listOf(
            Quote("Login", "Hi", "Default", "https://x/images/a/Login.ogg"), Quote("Touch", "Hey", "Default", "wikifile:Touch.ogg"),
            Quote("Touch", "Oath touch", "Wedding", "https://x/images/a/OathTouch.ogg?x=1"), Quote("Mail", "No audio", "Default", null),
        ),
    )

    /** Nguồn tải giả: ghi lại các lần gọi, có thể cấu hình lỗi theo từng URL. */
    private class FakeSource(
        val missing: Set<String> = emptySet(),
        val failures: Map<String, Exception> = emptyMap(),
        val resolveFailure: Exception? = null,
    ) : AssetSource {
        val resolved = ArrayList<List<String>>()
        val downloads = ArrayList<Pair<String, File>>()

        override fun resolveAudioUrls(urls: List<String>): Map<String, String> {
            resolved.add(urls)
            resolveFailure?.let { throw it }
            return urls.filter { it !in missing }.associateWith { "real:$it" }
        }

        override fun download(url: String, dest: File) {
            downloads.add(url to dest)
            failures[url.removePrefix("real:")]?.let { throw it }
            dest.parentFile!!.mkdirs()
            dest.writeText("audio")
        }
    }

    // ------------------------------------------------------------------------------------------ ship.json + index
    @Test
    fun storeThenFindByAnyNameTheUserMightType() {
        val s = ship()
        cache.store("new jersey", s)
        for (q in listOf("new jersey", " New  Jersey ".replace("  ", " ").trim(), "NEW_JERSEY", "New Jersey")) {
            assertEquals(s, cache.find(q), "find('$q')")
        }
        assertEquals(s, cache.findByTitle("New_Jersey"))
        assertNull(cache.find("Enterprise"))
        assertTrue(File(dir, "ships/New_Jersey/ship.json").isFile)
    }

    @Test
    fun aCorruptCacheIsTreatedAsMissing() {
        cache.store("x", ship())
        File(dir, "ships/New_Jersey/ship.json").writeText("{not json")
        assertNull(cache.find("x"))
        File(dir, "ships/index.json").writeText("[1,2,3]")
        assertNull(cache.find("x"))
    }

    @Test
    fun storingASecondShipKeepsTheFirst() {
        cache.store("a", ship("Enterprise"))
        cache.store("b", ship("New Jersey"))
        assertEquals("Enterprise", cache.find("a")?.name)
        assertEquals("New Jersey", cache.find("b")?.name)
        assertTrue(File(dir, "tmp").listFiles().orEmpty().isEmpty(), "không để lại tệp tạm")
    }

    // ------------------------------------------------------------------------------------------ đường dẫn
    @Test
    fun pathsAreStablePerUrl() {
        val s = ship()
        val skin = s.skins[0]
        assertTrue(cache.skinPath(s, skin).path.replace('\\', '/').endsWith("New_Jersey/skins/skin_${ShipPaths.shortHash(skin.imageUrl)}.webp"))
        assertEquals(cache.skinPath(s, skin), cache.skinPath(s, skin.copy(name = "other name, same image")))
        assertTrue(cache.rawPath(s, skin).name.endsWith(".raw"))
        assertTrue(cache.audioPath(s, "https://x/a.OGG?x=1").name.endsWith(".ogg"))
        assertTrue(cache.audioPath(s, "https://x/a.mp3").name.endsWith(".mp3"))
        assertTrue(cache.audioPath(s, "https://x/noext").name.endsWith(".ogg"))
        assertTrue(cache.audioPath(s, "https://x/a.verylongext").name.endsWith(".ogg"))
        assertTrue(cache.audioPath(s, "wikifile:Touch.ogg").name.endsWith(".ogg"))
        assertFalse(cache.audioReady(s, "https://x/a.ogg"))
    }

    @Test
    fun voiceUrlsOfAGroupAreDistinctAndOrdered() {
        val s = ship()
        assertEquals(listOf("https://x/images/a/Login.ogg", "wikifile:Touch.ogg"), ShipCache.voiceUrlsFor(s.quotes, "Default"))
        assertEquals(listOf("https://x/images/a/OathTouch.ogg?x=1"), ShipCache.voiceUrlsFor(s.quotes, "Wedding"))
        assertTrue(ShipCache.voiceUrlsFor(s.quotes, "Nope").isEmpty())
    }

    // ------------------------------------------------------------------------------------------ tải trước giọng nói
    @Test
    fun preloadDownloadsOnlyWhatIsMissingThenSkipsEverythingNextTime() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        cache.audioPath(s, urls[0]).apply { parentFile!!.mkdirs(); writeText("already") } // có sẵn trên ổ
        val src = FakeSource()
        val pauses = ArrayList<Long>()

        val first = cache.preloadVoices(s, "Default", urls, src, pauseMs = 120, sleep = { pauses.add(it) })
        assertTrue(first.complete)
        assertEquals(PreloadResult(total = 2, downloaded = 1, cached = 1, complete = true), first)
        assertEquals(listOf(listOf(urls[1])), src.resolved, "chỉ hỏi Wiki phần còn thiếu, theo lô")
        assertEquals(listOf(urls[1] to cache.audioPath(s, urls[1])).map { "real:${it.first}" to it.second }, src.downloads)
        assertEquals(listOf(120L), pauses, "nghỉ giữa các lần tải")
        assertEquals("already", cache.audioPath(s, urls[0]).readText(), "không tải đè file đã có")
        assertTrue(cache.voicesPreloaded(s, "Default", urls))

        val again = FakeSource()
        val second = cache.preloadVoices(s, "Default", urls, again)
        assertTrue(second.complete && second.cached == 2)
        assertTrue(again.resolved.isEmpty() && again.downloads.isEmpty(), "đã có dấu mốc: không đụng tới mạng")
    }

    @Test
    fun aNewUrlInvalidatesTheMarker() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        cache.preloadVoices(s, "Default", urls, FakeSource(), sleep = {})
        assertTrue(cache.voicesPreloaded(s, "Default", urls))
        val more = urls + "https://x/images/a/New.ogg"
        assertFalse(cache.voicesPreloaded(s, "Default", more))
        val src = FakeSource()
        val r = cache.preloadVoices(s, "Default", more, src, sleep = {})
        assertEquals(1, r.downloaded)
        assertEquals(listOf(listOf("https://x/images/a/New.ogg")), src.resolved)
    }

    @Test
    fun missingFilesDoNotPreventTheMarker() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        val r = cache.preloadVoices(s, "Default", urls, FakeSource(missing = setOf(urls[1])), sleep = {})
        assertEquals(1, r.missing)
        assertEquals(1, r.downloaded)
        assertTrue(r.complete)
    }

    @Test
    fun anIndividualBrokenFileCountsAsFailedButStillCompletes() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        val r = cache.preloadVoices(s, "Default", urls, FakeSource(failures = mapOf(urls[0] to ScraperError("hỏng"))), sleep = {})
        assertEquals(1, r.failed)
        assertEquals(1, r.downloaded)
        assertTrue(r.complete)
    }

    @Test
    fun accessBlockedStopsAtOnceWithoutAMarker() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        val src = FakeSource(failures = mapOf(urls[0] to AccessBlocked("403")))
        val r = cache.preloadVoices(s, "Default", urls, src, sleep = {})
        assertTrue(r.networkError && !r.complete)
        assertEquals(1, src.downloads.size, "không thử file kế tiếp")
        assertFalse(cache.voicesPreloaded(s, "Default", urls))
        val blockedResolve = cache.preloadVoices(s, "Default", urls, FakeSource(resolveFailure = AccessBlocked("403")), sleep = {})
        assertTrue(blockedResolve.networkError && !blockedResolve.complete)
    }

    @Test
    fun threeConsecutiveNetworkErrorsGiveUp() {
        val s = ship()
        val urls = (1..6).map { "https://x/images/a/V$it.ogg" }
        val failures = urls.associateWith<String, Exception> { NetworkError("mất mạng") }
        val src = FakeSource(failures = failures)
        val r = cache.preloadVoices(s, "Default", urls, src, sleep = {})
        assertTrue(r.networkError && !r.complete)
        assertEquals(3, r.failed)
        assertEquals(3, src.downloads.size, "ngừng gõ cửa Wiki sau 3 lỗi mạng liên tiếp")
    }

    @Test
    fun aSuccessResetsTheConsecutiveErrorCount() {
        val s = ship()
        val urls = (1..6).map { "https://x/images/a/V$it.ogg" }
        val failing = setOf(urls[0], urls[1], urls[3], urls[4]) // 2 lỗi, 1 thành công, 2 lỗi, 1 thành công: không bao giờ đủ 3 liên tiếp
        val src = FakeSource(failures = failing.associateWith<String, Exception> { NetworkError("x") })
        val r = cache.preloadVoices(s, "Default", urls, src, sleep = {})
        assertFalse(r.networkError)
        assertEquals(4, r.failed)
        assertEquals(2, r.downloaded)
        assertTrue(r.complete)
    }

    @Test
    fun stoppingEarlyWritesNoMarker() {
        val s = ship()
        val urls = ShipCache.voiceUrlsFor(s.quotes, "Default")
        var calls = 0
        val r = cache.preloadVoices(s, "Default", urls, FakeSource(), shouldContinue = { ++calls < 2 }, sleep = {})
        assertTrue(r.stopped && !r.complete)
        assertFalse(cache.voicesPreloaded(s, "Default", urls))
        val immediately = cache.preloadVoices(s, "Default", urls, FakeSource(), shouldContinue = { false }, sleep = {})
        assertTrue(immediately.stopped)
    }

    @Test
    fun noSourceAndMissingFilesMeansNetworkError() {
        val s = ship()
        val r = cache.preloadVoices(s, "Default", ShipCache.voiceUrlsFor(s.quotes, "Default"), null)
        assertTrue(r.networkError && !r.complete)
        assertNotNull(r)
    }

    @Test
    fun markersAreKeyedByQuoteGroupNotByImage() {
        val s = ship()
        val default = ShipCache.voiceUrlsFor(s.quotes, "Default")
        cache.preloadVoices(s, "Default", default, FakeSource(), sleep = {})
        assertTrue(cache.voicesPreloaded(s, "Default", default))
        assertFalse(cache.voicesPreloaded(s, "Wedding", ShipCache.voiceUrlsFor(s.quotes, "Wedding")))
    }

    @Test
    fun oldCacheWithRepeatedGroupNamesIsReadInCanonicalForm() {
        val old = ShipData(
            name = "Nagato", wikiTitle = "Nagato",
            skins = listOf(Skin("Default", "https://x/images/a/ab/Nagato.png")),
            quotes = listOf(
                Quote("Pledge", "p", "Default Skin Default Skin", "https://x/images/a/Pledge.ogg"),
                Quote("Task", "t", "Great Fox's Respite Great Fox's Respite", null),
                Quote("Login", "l", "Default", null),
            ),
        )
        cache.store("nagato", old)
        val read = cache.findByTitle("Nagato")!!
        assertEquals(listOf("Default", "Great Fox's Respite", "Default"), read.quotes.map { it.skin })
        assertEquals(old.quotes.map { it.text to it.audioUrl }, read.quotes.map { it.text to it.audioUrl }, "chỉ đổi tên nhóm")
    }
}
