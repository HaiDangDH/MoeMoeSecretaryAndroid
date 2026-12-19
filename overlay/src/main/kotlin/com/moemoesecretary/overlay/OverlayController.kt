package com.moemoesecretary.overlay

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.moemoesecretary.core.ChatApiError
import com.moemoesecretary.core.ChatCall
import com.moemoesecretary.core.SummaryCall
import com.moemoesecretary.core.CharacterContext
import com.moemoesecretary.core.ChatSession
import com.moemoesecretary.core.Effect
import com.moemoesecretary.core.IconKind
import com.moemoesecretary.core.InteractionConstants
import com.moemoesecretary.core.InteractionEngine
import com.moemoesecretary.core.LayoutMath
import com.moemoesecretary.core.Notice
import com.moemoesecretary.core.Pronouns
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.TranslateCall
import com.moemoesecretary.core.TranslationCache
import com.moemoesecretary.core.TranslationStatus
import com.moemoesecretary.core.SkinMatch
import com.moemoesecretary.core.needsJapaneseRefresh
import com.moemoesecretary.core.norm
import com.moemoesecretary.data.AccessBlocked
import com.moemoesecretary.data.ChatHistoryStore
import com.moemoesecretary.data.ChatbotClient
import com.moemoesecretary.data.CrashLog
import com.moemoesecretary.data.DataHttp
import com.moemoesecretary.data.DataPaths
import com.moemoesecretary.data.NetworkError
import com.moemoesecretary.data.NoImageError
import com.moemoesecretary.data.SettingsStore
import com.moemoesecretary.data.ShipCache
import com.moemoesecretary.data.ShipNotFound
import com.moemoesecretary.data.SkinImages
import com.moemoesecretary.data.TranslationStore
import com.moemoesecretary.data.VoicePreloadWorker
import com.moemoesecretary.data.WikiScraper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Keo dán của lớp nổi: giữ engine tương tác (thuần), các cửa sổ (nhân vật, bong bóng, ô chat, hiệu ứng), lưu trữ và mạng, rồi thực thi
 * mọi [Effect] của engine. Mọi hàm gọi trên luồng chính; việc nặng (mạng, đĩa, giải mã ảnh) chạy ở Dispatchers.IO.
 */
internal class OverlayController(
    private val service: Service,
    parentScope: CoroutineScope,
    private val onStateChanged: () -> Unit,
) : OverlayHost, CharacterView.Callback, ChatInputOverlay.Callback, DecorBridge.Host {
    // Phạm vi riêng của controller: destroy() huỷ MỌI việc còn dở (đổi trang phục, nạp tàu, chat, giọng...) nên không còn việc nào
    // tự thêm cửa sổ nổi / gọi engine sau khi đã tắt. Việc GHI cài đặt không nằm ở đây (xem SettingsStore: phạm vi toàn tiến trình).
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    // Lỗi coroutine chưa bắt (ví dụ ghi lịch sử) chỉ được GHI LẠI, không làm sập cả ứng dụng
    private val errorHandler = CoroutineExceptionHandler { _, e -> reportError("coroutine", e) }
    private val scope = CoroutineScope(parentScope.coroutineContext + job + errorHandler)
    private var destroyed = false
    private val context: Context = service
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    // ---- dữ liệu
    private val paths = DataPaths.from(context)
    private val cache = ShipCache(paths.shipsRoot, paths.tempDir)
    private val http = DataHttp.baseClient()
    private val scraper = WikiScraper(DataHttp.wikiClient(http), paths.tempDir)
    private val loader = ShipLoader(cache, scraper, SkinImages(cache, scraper, paths.tempDir))
    private val historyStore = ChatHistoryStore(paths.shipsRoot, paths.tempDir)
    private val translationStore = TranslationStore(paths.shipsRoot, paths.tempDir)
    private val chatClient = ChatbotClient(http)
    private val settingsStore = SettingsStore.shared(context) // cùng bản với :app: một bộ gộp ghi, một mutex
    private val sessions = HashMap<String, ChatSession>()
    private val chatJobs = HashMap<Int, Job>()
    private val translations = HashMap<String, TranslationCache>() // MỘT đối tượng cho mỗi tàu (engine ghi vào chính nó)
    private var translateJob: Job? = null
    private var japaneseJob: Job? = null // đang tải chữ Nhật (trang Quotes) cho tàu đang nạp
    private var japaneseThen: (() -> Unit)? = null // việc làm tiếp khi chữ Nhật về xong (nút "Dịch" bấm lúc ship.json còn lược đồ cũ)
    private val japaneseFailed = HashSet<String>() // tàu đã tải chữ Nhật lỗi: không tự thử lại cho tới khi người dùng đổi ngôn ngữ / bấm Dịch

    // ---- engine + cửa sổ
    private lateinit var engine: InteractionEngine
    private val dispatcher = EffectDispatcher(this)
    private lateinit var characterView: CharacterView
    private lateinit var characterParams: WindowManager.LayoutParams
    private lateinit var bubble: SubtitleBubble
    private lateinit var voicePlayer: VoicePlayer
    private var chatInput: ChatInputOverlay? = null
    private var fxView: FxView? = null
    private var fxFoot: Pair<Float, Float>? = null // điểm chân nhân vật lần đồng bộ hiệu ứng gần nhất: lệch so với [foot] = nhân vật đã dời

    // ---- trạng thái hiển thị
    private var loaded: LoadedShip? = null
    private var skinIndex = 0
    private var sprite: Bitmap? = null
    private var giftOn = false
    private var ringOn = false
    private var chatOn = false
    private var countdown: String? = null
    private var focusEndsAtWall: Long? = null
    private var hover = false
    private var paused = false
    private var reducedFx = false
    private var visible = true
    private var decorOn = false // màn hình decor đang mở: nhân vật nổi / bong bóng / hiệu ứng tạm ẩn, chữ đi qua DecorBridge (không đụng [visible])
    private var decorSeq = 0L
    private var decorToken = 0L // câu thoại đang hiện ở phụ đề decor (0 = thông báo, không có token)
    private var voiceBubbleToken = 0L // câu có giọng đang được giữ chữ tới khi giọng phát hết (0 = không giữ); xem say / onVoiceReport
    private var voiceBubbleReadMs = 0L // thời gian đọc thường lệ của chữ đó (BubbleMath.displayMillis)
    private var voiceBubbleShownAt = 0L // SystemClock.uptimeMillis() lúc chữ hiện
    private var foot: Pair<Float, Float>? = null // điểm chân (px màn hình); null = lấy từ tỉ lệ đã lưu
    private val recentWrites = ArrayDeque<Settings>() // các bản do chính engine ghi: DataStore phát lại chúng theo đúng thứ tự, đừng coi là thay đổi từ ngoài
    private var loadJob: Job? = null
    private var started = false

    val language: String get() = if (started) engine.settings.language else "vi"
    val shipName: String get() = loaded?.ship?.name.orEmpty()
    val hoverOn: Boolean get() = hover
    val focusEndsAtWallMs: Long? get() = focusEndsAtWall

    private fun now(): Long = SystemClock.elapsedRealtime()

    private fun screenArea(): Bounds {
        val dm = context.resources.displayMetrics
        return Bounds(0f, 0f, dm.widthPixels.toFloat(), dm.heightPixels.toFloat())
    }

    // ============================================================================================ khởi động
    /** Thêm cửa sổ nhân vật (rỗng) NGAY, để Android 15 thấy service có cửa sổ nổi trước khi gọi startForeground. */
    fun attachCharacterWindow() {
        characterView = CharacterView(context, density).apply {
            callback = this@OverlayController
            machine.screen = screenArea()
        }
        characterParams = overlayParams(1, 1, touchable = true)
        wm.addView(characterView, characterParams)
    }

    suspend fun start() {
        val settings = settingsStore.load()
        remember(settings)
        engine = InteractionEngine(
            settings, Random.Default, { System.currentTimeMillis() },
            translationsFor = { name -> translations.getOrPut(name) { TranslationCache() } },
        ) { name -> sessions.getOrPut(name) { ChatSession(name) } }
        bubble = SubtitleBubble(context, wm, density, anchor = { characterView.spriteOnScreen() }, area = { screenArea() })
        voicePlayer = VoicePlayer(context, scope, cache, scraper) { token, seconds ->
            onVoiceReport(token, seconds)
            run(engine.onVoiceStarted(token, seconds, now()))
        }
        started = true // chỉ sau khi mọi thành phần đã sẵn sàng: cảm ứng đến sớm sẽ bị bỏ qua thay vì làm sập
        registerReceivers()
        applyVisualSettings()
        // thay đổi từ giao diện Cài đặt (:app) đi qua DataStore: bỏ giá trị đầu (chính là bản vừa nạp) và các bản do chính engine ghi
        scope.launch {
            settingsStore.settings.drop(1).collect { s ->
                if (s == engine.settings || s in recentWrites) return@collect
                onExternalSettings(s)
            }
        }
        DecorBridge.attach(this) // màn decor đã yêu cầu từ trước thì vào chế độ decor ngay (xem decorSet)
        loadCharacter(settings.shipName)
    }

    private fun onExternalSettings(external: Settings) {
        val old = engine.settings
        // Điểm, quà, nhẫn, vị trí là của ENGINE (có thể còn bản mới chưa kịp ghi): bản ghi từ :app không được ghi đè chúng
        val s = external.copy(
            interactionCounts = old.interactionCounts, pendingGifts = old.pendingGifts, claimedGifts = old.claimedGifts,
            oathedCharacters = old.oathedCharacters, overlayPosition = old.overlayPosition,
        )
        run(engine.applySettings(s, now()))
        afterSettingsApplied(old, s)
    }

    /** NHẬP file JSON: thay TOÀN BỘ (kể cả điểm / quà / nhẫn / vị trí). Chỉ đi qua lệnh ACTION_IMPORT_SETTINGS, không đi qua DataStore thường. */
    private fun applyImported(imported: Settings) {
        val old = engine.settings
        run(engine.importSettings(imported, now())) // có Effect.Save(immediate) -> ghi xuống ngay
        afterSettingsApplied(old, imported)
    }

    private fun afterSettingsApplied(old: Settings, s: Settings) {
        applyVisualSettings()
        if (old.quoteLanguage != s.quoteLanguage) { // chọn Việt / Nhật: ship.json lược đồ cũ cần chữ Nhật (tải một lần); thử lại cả khi lần trước lỗi
            japaneseFailed.clear()
            if (engine.needsJapanese()) fetchJapanese(force = true)
        }
        val shipChanged = norm(s.shipName) != norm(loaded?.ship?.name.orEmpty())
        if (shipChanged) {
            loadCharacter(s.shipName)
        } else {
            if (old.overlayPosition != s.overlayPosition) foot = null // vị trí nhập vào: tính lại từ tỉ lệ màn hình
            if (old.scale != s.scale || old.flipped != s.flipped || old.floating != s.floating || old.overlayPosition != s.overlayPosition) applyLayout()
        }
    }

    // ============================================================================================ nạp nhân vật
    private fun noticeFor(e: Exception, name: String): Notice = when (e) {
        is ShipNotFound -> Notice.ShipNotFound
        is AccessBlocked -> Notice.AccessDenied
        is NetworkError -> Notice.NetworkProblem
        is NoImageError -> Notice.NoImage(name)
        else -> Notice.NetworkProblem
    }

    private fun showNotice(n: Notice) {
        if (destroyed) return
        val text = OverlayStrings.text(n, language)
        if (decorOn) showDecorSubtitle("", text, persist = false, token = 0, seconds = null, hasVoice = false)
        else bubble.show("", text, persist = false, token = 0, seconds = null)
    }

    private fun loadCharacter(query: String) {
        loadJob?.cancel()
        loadJob = scope.launch {
            showNotice(Notice.LoadingShip(query))
            val l = try {
                loader.load(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice(noticeFor(e, query)); return@launch
            }
            val wanted = norm(engine.settings.skinName)
            val byName = l.ship.skins.indexOfFirst { norm(it.name) == wanted }
            val idx = if (byName >= 0) byName else l.ship.skins.indexOfFirst { SkinMatch.isDefault(it.name) }.coerceAtLeast(0)
            val bmp = try {
                loader.bitmap(l.ship, l.ship.skins[idx], density)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice(noticeFor(e, l.ship.name)); return@launch
            }
            val history = withContext(Dispatchers.IO) { historyStore.load(l.ship.name) }
            sessions[l.ship.name] = history
            translations[l.ship.name] = withContext(Dispatchers.IO) { translationStore.load(l.ship.name) } // tệp thiếu / hỏng -> trống
            loaded = l
            skinIndex = idx
            sprite = bmp
            publishDecor()
            run(engine.setCharacter(CharacterContext(l.ship, idx, l.groups), l.labels[idx], now()))
            OverlayRuntime.updateTranslation(engine.translationStatus) // setCharacter đặt lại trạng thái dịch mà không phát Effect
            applyLayout()
            preloadVoices(l, idx)
            run(engine.greet(now())) // Login / Self Introduction / Acquisition (có giọng thì phát); không có thì "đã sẵn sàng"
            onStateChanged()
            if (engine.needsJapanese()) fetchJapanese(force = false) // đang chọn Việt / Nhật mà ship.json còn lược đồ cũ
        }
    }

    /**
     * Tải chữ Nhật cho tàu đang nạp (ship.json lược đồ < 3): MỘT yêu cầu tới trang `<Tàu>/Quotes`, không tải lại ảnh / giọng nói; rồi đưa bản mới vào engine
     * ([InteractionEngine.updateShip], đang chọn Việt thì dịch lười tiếp). [force] = bỏ qua dấu "đã lỗi" của tàu này (người dùng vừa chủ động).
     * [then] chạy sau khi xong (hoặc ngay nếu không cần tải); lỗi thì [then] bị bỏ và hiện thông báo mạng / Wiki.
     */
    private fun fetchJapanese(force: Boolean, then: (() -> Unit)? = null) {
        val l = loaded
        if (destroyed || l == null || !l.ship.needsJapaneseRefresh()) { then?.invoke(); return }
        if (then != null) japaneseThen = then
        if (japaneseJob?.isActive == true) return
        if (!force && l.ship.name in japaneseFailed) { japaneseThen = null; return }
        japaneseJob = scope.launch {
            val updated = try {
                withContext(Dispatchers.IO) { cache.ensureJapanese(l.ship) { title -> scraper.fetchQuoteGroups(title) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                japaneseFailed.add(l.ship.name)
                japaneseThen = null
                showNotice(noticeFor(e, l.ship.name))
                return@launch
            }
            val next = japaneseThen
            japaneseThen = null
            if (norm(loaded?.ship?.name.orEmpty()) != norm(l.ship.name)) return@launch // trong lúc chờ đã đổi tàu
            loaded = LoadedShip(updated, l.groups, l.labels) // nhóm thoại / nhãn trang phục không đổi: chỉ thêm chữ Nhật vào câu
            run(engine.updateShip(updated))
            next?.invoke()
        }
    }

    /** Lệnh dịch từ :app: cần chữ Nhật trước (tàu lược đồ cũ thì tải trước), rồi engine dịch theo phạm vi + cặp xưng hô + chế độ của lệnh. */
    private fun startTranslationFrom(intent: Intent) {
        val req = TranslateRequest.parse(
            intent.getStringExtra(OverlayIntents.EXTRA_TRANSLATE_SCOPE), intent.getStringExtra(OverlayIntents.EXTRA_TRANSLATE_MODE),
            intent.getStringExtra(OverlayIntents.EXTRA_SELF_PRONOUN), intent.getStringExtra(OverlayIntents.EXTRA_USER_PRONOUN),
        )
        val translateScope = req.scope ?: engine.translateScope // "Dịch lại?" của trạng thái STALE: đúng phạm vi của lượt vừa rồi
        fetchJapanese(force = true) {
            val pair = req.pairOr(Pronouns.resolve(engine.settings, shipName))
            run(engine.startTranslation(translateScope, pair.self, pair.user, req.mode))
        }
    }

    private fun preloadVoices(l: LoadedShip, idx: Int) {
        l.groups.getOrNull(idx)?.let { VoicePreloadWorker.enqueue(context, l.ship.wikiTitle, it) }
        // thoại mặc định cũng được dùng làm dự phòng
        l.ship.skins.indices.firstOrNull { SkinMatch.isDefault(l.ship.skins[it].name) }?.let { d ->
            l.groups.getOrNull(d)?.takeIf { d != idx }?.let { VoicePreloadWorker.enqueue(context, l.ship.wikiTitle, it) }
        }
    }

    private fun changeSkin(delta: Int) {
        val l = loaded ?: return
        if (l.ship.skins.size <= 1) { showNotice(Notice.SingleSkin); return }
        applySkin(((skinIndex + delta) % l.ship.skins.size + l.ship.skins.size) % l.ship.skins.size)
    }

    /** Đổi sang trang phục [idx] (tải ảnh nếu cần). Dùng chung cho nút thông báo (kế / trước) và màn decor (kế / chọn trong danh sách). */
    private fun applySkin(idx: Int) {
        val l = loaded ?: return
        if (idx !in l.ship.skins.indices) return
        scope.launch {
            val bmp = try {
                loader.bitmap(l.ship, l.ship.skins[idx], density)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice(noticeFor(e, l.ship.name)); return@launch
            }
            skinIndex = idx
            sprite = bmp
            publishDecor()
            run(engine.onSkinApplied(idx, l.labels[idx], now()))
            applyLayout()
            preloadVoices(l, idx)
        }
    }

    // ============================================================================================ bố cục + vị trí
    private fun applyVisualSettings() {
        val s = engine.settings
        characterParams.alpha = if (hover) minOf(s.opacity.toFloat(), SubtitleBubble.PASS_THROUGH_ALPHA) else s.opacity.toFloat()
        characterView.flipped = s.flipped
        if (characterView.parent != null) wm.updateViewLayout(characterView, characterParams)
    }

    private fun applyLayout() {
        val bmp = sprite ?: return
        val s = engine.settings
        val hDp = InteractionConstants.BASE_HEIGHT_DP * s.scale
        val wDp = hDp * bmp.width / bmp.height
        val amp = LayoutMath.floatAmplitude(hDp)
        val icons = buildList {
            if (giftOn) add(IconKind.GIFT)
            if (ringOn) add(IconKind.RING)
            if (chatOn) add(IconKind.CHAT)
        }
        val layout = LayoutMath.computeLayout(wDp, hDp, amp, icons, countdown != null)
        val area = screenArea()
        val f = foot ?: PositionMath.footFor(s.overlayPosition, area)
        val (ox, oy) = PositionMath.originForFoot(layout, density, f.first, f.second, area)
        val (w, h) = PositionMath.windowSizePx(layout, density)
        characterParams.width = w
        characterParams.height = h
        characterParams.x = ox.toInt()
        characterParams.y = oy.toInt()
        characterView.sprite = bmp
        characterView.layoutSpec = layout
        characterView.machine.screen = area
        wm.updateViewLayout(characterView, characterParams)
        foot = PositionMath.footOfOrigin(layout, density, characterParams.x.toFloat(), characterParams.y.toFloat())
        followFx()
        applyFloating(amp)
        characterView.refreshAnimation(paused)
        bubble.reposition()
    }

    private fun applyFloating(ampDp: Double = LayoutMath.floatAmplitude(InteractionConstants.BASE_HEIGHT_DP * engine.settings.scale)) {
        val enabled = engine.settings.floating && !paused && !reducedFx && !hover
        characterView.setFloating(enabled, (ampDp * density).toFloat())
    }

    private fun dragTo(x: Float, y: Float) {
        val layout = characterView.layoutSpec ?: return
        val (w, h) = PositionMath.windowSizePx(layout, density)
        val (cx, cy) = PositionMath.clampOrigin(x, y, w.toFloat(), h.toFloat(), screenArea())
        characterParams.x = cx.toInt()
        characterParams.y = cy.toInt()
        wm.updateViewLayout(characterView, characterParams)
        foot = PositionMath.footOfOrigin(layout, density, cx, cy)
        followFx()
        bubble.reposition()
    }

    /** Hiệu ứng (cánh hoa, hào quang...) nằm ở cửa sổ riêng toàn màn hình nên không tự đi theo nhân vật: dời đúng độ lệch của điểm chân. */
    private fun followFx() {
        val v = fxView ?: return
        val f = foot ?: return
        val last = fxFoot
        fxFoot = f
        if (last != null) v.shiftEffects(f.first - last.first, f.second - last.second)
    }

    private fun onDragEnd() {
        val f = foot ?: return
        run(engine.setOverlayPosition(PositionMath.fractionOf(f.first, f.second, screenArea()), now()))
    }

    // ============================================================================================ CharacterView.Callback
    override fun onTouch(outputs: List<TouchOutput>) {
        if (!started) return
        for (o in outputs) {
            when (o) {
                TouchOutput.Interacted -> showDots()
                TouchOutput.Tap -> run(engine.onTap(now()))
                TouchOutput.LongPress -> run(engine.onLongPress(now()))
                is TouchOutput.DragMove -> dragTo(o.windowX, o.windowY)
                TouchOutput.DragEnd -> onDragEnd()
                TouchOutput.GiftClick -> run(engine.onGiftClicked(now()))
                is TouchOutput.ButtonClick -> onButton(o.button)
                is TouchOutput.RingGrab -> {
                    characterView.ringHeldElsewhere = true
                    ensureFx().grabRing(o.x, o.y)
                }
                is TouchOutput.RingMove -> fxView?.moveRing(o.x, o.y, o.trail && !reducedFx)
                is TouchOutput.RingDrop -> {
                    val effects = engine.onRingDropped(now())
                    if (effects.isEmpty()) {
                        onTouch(characterView.machine.beginRingReturn(o.x, o.y)) // bị từ chối: nhẫn bay về
                    } else {
                        fxView?.dropRing()
                        characterView.ringHeldElsewhere = false
                        run(effects)
                    }
                }
                is TouchOutput.RingReturn -> returnRing(o.fromX, o.fromY)
                TouchOutput.Cancelled -> Unit
            }
        }
        val st = characterView.machine.state
        engine.pressed = st != TouchStateMachine.State.Idle && st != TouchStateMachine.State.RingReturning
    }

    override fun windowOrigin(): Pair<Float, Float> = characterParams.x.toFloat() to characterParams.y.toFloat()
    override fun nowMs(): Long = now()

    private val hideDots = Runnable { characterView.dotsVisible = false; characterView.refreshAnimation(paused) }

    private fun showDots() {
        if (hover) return
        characterView.dotsVisible = true
        characterView.refreshAnimation(paused)
        handler.removeCallbacks(hideDots)
        handler.postDelayed(hideDots, 3000)
    }

    private fun onButton(button: Button) {
        when (button) {
            Button.CHAT -> openChat("")
            Button.DOTS -> if (engine.settings.chatbotEnabled) openChat("") else openApp(OverlayLauncher.ROUTE_SETTINGS)
        }
    }

    private fun openApp(route: String) {
        OverlayLauncher.intentFor(context, route, shipName.ifEmpty { null })?.let { context.startActivity(it) }
    }

    private fun returnRing(fromX: Float, fromY: Float) {
        val anchor = characterView.ringAnchorOnScreen()
        if (anchor == null) {
            characterView.ringHeldElsewhere = false
            characterView.machine.ringReturnFinished()
            fxView?.dropRing()
            return
        }
        ensureFx().returnRing(fromX to fromY, anchor) {
            characterView.ringHeldElsewhere = false
            characterView.machine.ringReturnFinished()
        }
    }

    // ============================================================================================ cửa sổ hiệu ứng
    private fun ensureFx(): FxView {
        fxView?.let { return it }
        val v = FxView(context, density) { handler.post { removeFx() } }
        val p = overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, touchable = false).apply {
            alpha = SubtitleBubble.PASS_THROUGH_ALPHA
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(v, p)
        fxView = v
        return v
    }

    private fun removeFx() {
        val v = fxView ?: return
        fxView = null
        fxFoot = null
        v.clear()
        if (v.parent != null) wm.removeView(v)
    }

    // ============================================================================================ OverlayHost
    /** Ghi lỗi đã bắt vào Logcat (thẻ MoeOverlay) và nhật ký lỗi trong ứng dụng (tab Công cụ). */
    private fun reportError(where: String, e: Throwable) {
        Log.e("MoeOverlay", "Lỗi ở $where", e)
        CrashLog.record(context.filesDir, where, e)
    }

    private fun run(effects: List<Effect>) {
        if (destroyed) return
        try {
            dispatcher.dispatch(effects)
        } catch (e: Exception) { // một hiệu ứng lỗi không được kéo sập cả dịch vụ nổi
            reportError("hiệu ứng", e)
        }
        scheduleTick()
    }

    private val tick = Runnable { run(engine.onTick(now())) }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        val next = engine.nextWakeupMs() ?: return
        if (paused && !engine.focusActive) return // màn hình tắt: dừng nói chuyện, chỉ giữ đồng hồ Focus
        handler.postDelayed(tick, maxOf(0L, next - now()))
    }

    override fun say(quote: Quote?, notices: List<Notice>, persist: Boolean, token: Long) {
        // chữ theo quote_language (en / vi: bản dịch / ja); thời gian hiện tính theo chính chữ này (xem BubbleMath.readLength)
        val text = quote?.let { engine.displayText(it) }.orEmpty()
        val notice = notices.joinToString("\n") { OverlayStrings.text(it, language) }
        val speaks = quote != null && !quote.audioUrl.isNullOrEmpty() && engine.settings.audioVolume > 0
        // Câu CÓ giọng: chữ ở lại tới khi giọng phát hết (onVoiceReport hẹn giờ tắt), không biến mất giữa chừng. Engine đã tự giữ (persist) cho
        // lễ trao nhẫn thì để nguyên. Hồi đáp của Chatbot đi qua showReply nên không bị ảnh hưởng.
        val holdForVoice = speaks && !persist && token != 0L && loaded != null
        beginVoiceBubbleHold(if (holdForVoice) token else 0L, text, notice)
        val keep = persist || holdForVoice
        if (decorOn) { // decor: chữ đi qua phụ đề của màn decor, không dùng bong bóng nổi
            showDecorSubtitle(text, notice, keep, token, null, speaks)
        } else {
            if (!visible) return
            bubble.show(text, notice, keep, token, null)
        }
        if (holdForVoice) hideBubbleAfter(BubbleMath.VOICE_GUARD_MS, token) // chốt chặn phòng giọng không báo về
    }

    private fun beginVoiceBubbleHold(token: Long, text: String, notice: String) {
        voiceBubbleToken = token
        if (token == 0L) return
        voiceBubbleReadMs = BubbleMath.displayMillis(BubbleMath.readLength(text), notice.length, null, persist = false) ?: 0L
        voiceBubbleShownAt = SystemClock.uptimeMillis()
    }

    /** VoicePlayer báo giọng của [token] đã bắt đầu phát ([seconds] = độ dài) hoặc không phát được (null): hẹn giờ tắt chữ đang được giữ. */
    private fun onVoiceReport(token: Long, seconds: Double?) {
        if (token == 0L || token != voiceBubbleToken) return // câu thường, hoặc đã có câu mới thay thế
        voiceBubbleToken = 0L
        val elapsed = SystemClock.uptimeMillis() - voiceBubbleShownAt
        hideBubbleAfter(BubbleMath.voiceBubbleRemainingMs(seconds, voiceBubbleReadMs, elapsed), token)
    }

    override fun showReply(text: String, seconds: Double) {
        if (decorOn) showDecorSubtitle(text, "", persist = false, token = 0, seconds = seconds, hasVoice = false)
        else if (visible) bubble.show(text, "", persist = false, token = 0, seconds = seconds)
    }

    override fun playAudio(quote: Quote, token: Long, volume: Int) {
        val l = loaded
        if (l == null) {
            onVoiceReport(token, null)
            run(engine.onVoiceStarted(token, null, now()))
        } else {
            voicePlayer.play(l.ship, quote, token, volume)
        }
    }

    override fun stopAudio() {
        if (started) voicePlayer.stop()
    }

    override fun hideBubble() {
        bubble.hide()
        if (decorOn) clearDecorSubtitle()
    }

    override fun hideBubbleAfter(delayMs: Long, token: Long) {
        bubble.hideAfter(delayMs, token)
        if (decorOn && token == decorToken && DecorBridge.ui.value.subtitle != null) {
            handler.removeCallbacks(decorHide)
            handler.postDelayed(decorHide, delayMs)
        }
    }

    override fun setIcons(gift: Boolean, ring: Boolean, chat: Boolean) {
        val changed = gift != giftOn || ring != ringOn || chat != chatOn
        giftOn = gift; ringOn = ring; chatOn = chat
        characterView.giftVisible = gift
        characterView.ringVisible = ring
        characterView.chatVisible = chat
        if (!ring) {
            characterView.machine.ringHidden()
            fxView?.dropRing()
            characterView.ringHeldElsewhere = false
        }
        if (changed) applyLayout() else characterView.refreshAnimation(paused)
    }

    override fun startCeremony() {
        if (reducedFx || !visible || decorOn) return
        val area = characterView.spriteOnScreen() ?: return
        ensureFx().ceremony(area, area.centerX to (area.top + area.height * 0.35f))
        fxFoot = foot // từ đây mọi lần nhân vật dời đều kéo hiệu ứng theo
    }

    override fun holdCeremony(on: Boolean) {
        fxView?.hold(on)
    }

    override fun setCountdown(text: String?) {
        val had = countdown != null
        countdown = text
        characterView.countdownText = text
        if (text == null) focusEndsAtWall = null
        else if (focusEndsAtWall == null) focusEndsAtWall = System.currentTimeMillis() + engine.focusRemainingSeconds * 1000L
        if (had != (text != null)) { applyLayout(); onStateChanged() } else characterView.invalidate()
    }

    override fun flashCountdown() = characterView.flashCountdown()

    override fun setHover(on: Boolean) {
        hover = on
        characterParams.flags = if (on) characterParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else characterParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        characterParams.alpha = if (on) minOf(engine.settings.opacity.toFloat(), SubtitleBubble.PASS_THROUGH_ALPHA) else engine.settings.opacity.toFloat()
        onTouch(characterView.machine.setHover(on)) // huỷ thao tác đang dở (nhẫn bay về...)
        chatInput?.close()
        characterView.dotsVisible = false
        if (characterView.parent != null) wm.updateViewLayout(characterView, characterParams)
        applyFloating()
        onStateChanged()
    }

    private fun remember(settings: Settings) {
        recentWrites.addLast(settings)
        while (recentWrites.size > 16) recentWrites.removeFirst()
    }

    override fun save(settings: Settings, immediate: Boolean) {
        remember(settings)
        // KHÔNG chặn luồng chính và không gắn với scope của service: lần ghi cuối khi tắt vẫn chạy xong sau khi service đã dừng
        if (immediate) settingsStore.saveNowAsync(settings) else settingsStore.save(settings)
    }

    override fun saveChat(shipName: String) {
        val snapshot = sessions[shipName]?.snapshot() ?: return
        scope.launch(Dispatchers.IO) {
            try {
                historyStore.save(snapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError("lưu lịch sử chat", e)
            }
        }
    }

    override fun callChat(call: ChatCall) {
        chatJobs[call.requestId] = scope.launch {
            try {
                val text = chatClient.send(call)
                run(engine.onChatReply(call.requestId, text, now()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChatApiError) {
                run(engine.onChatError(call.requestId, e, now()))
            } catch (e: Exception) {
                run(engine.onChatError(call.requestId, ChatApiError("network", e.message.orEmpty()), now()))
            } finally {
                chatJobs.remove(call.requestId)
            }
        }
    }

    /** Tóm tắt nền vào ký ức dài hạn: lỗi chỉ làm engine hoãn thử lại, không hiện gì cho người dùng. */
    override fun callSummary(call: SummaryCall) {
        scope.launch {
            try {
                val text = chatClient.summarize(call)
                run(engine.onSummaryReply(call.requestId, text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                run(engine.onSummaryError(call.requestId))
            }
        }
    }

    /** Một lô dịch lời thoại: chờ lùi nhịp rồi gọi API ở luồng nền; lỗi đã phân loại đưa về engine (engine quyết định thử lại / bỏ dòng / dừng). */
    override fun callTranslate(call: TranslateCall) {
        translateJob = scope.launch {
            try {
                val text = chatClient.translate(call)
                run(engine.onTranslateReply(call.requestId, text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChatApiError) {
                run(engine.onTranslateError(call.requestId, e))
            } catch (e: Exception) {
                run(engine.onTranslateError(call.requestId, ChatApiError("network", e.message.orEmpty())))
            }
        }
    }

    override fun cancelTranslate() {
        translateJob?.cancel()
        translateJob = null
    }

    /** Chụp JSON ngay ở luồng engine (bản chụp nhất quán), ghi ở luồng IO; bản chụp cũ hơn bản đã ghi bị bỏ trong [TranslationStore]. */
    override fun saveTranslations(shipName: String) {
        val cache = translations[shipName] ?: return
        val revision = cache.revision
        val json = cache.toJson()
        scope.launch(Dispatchers.IO) {
            try {
                translationStore.save(shipName, revision, json)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError("lưu bản dịch", e)
            }
        }
    }

    override fun translateProgress(status: TranslationStatus) {
        OverlayRuntime.updateTranslation(status) // :app đọc để hiện tiến độ / lỗi / hỏi "Dịch lại?"
        onStateChanged()
    }

    override fun setChatBusy(busy: Boolean) {
        characterView.chatBusy = busy
    }

    override fun restoreChatInput(text: String) = openChat(text)

    override fun refreshUi() = onStateChanged()

    // ============================================================================================ ô chat
    private fun openChat(initial: String) {
        if (!started || hover || decorOn || !engine.settings.chatbotEnabled) return
        val input = chatInput ?: ChatInputOverlay(context, wm, density, this).also { chatInput = it }
        engine.dialogOpen = true
        input.show(
            initial, OverlayStrings.chatPlaceholder(shipName.ifEmpty { "..." }, language),
            OverlayStrings.chatSend(language), OverlayStrings.chatHistory(language),
        )
    }

    /**
     * Nút Chat ở thông báo. Giống nút ⋯ trên nhân vật: Chatbot bật thì mở ô nhập, tắt thì mở app (Cài đặt). Khi không mở được thì nói rõ lý do
     * (trước đây [openChat] lặng lẽ bỏ qua nên nút trông như hỏng). Trong decor bỏ qua: màn decor không dùng ô nhập nổi.
     */
    private fun openChatFromAction() {
        if (decorOn) return
        when {
            hover -> Toast.makeText(context, OverlayStrings.chatBlockedByHover(language), Toast.LENGTH_LONG).show()
            !engine.settings.chatbotEnabled -> {
                Toast.makeText(context, OverlayStrings.chatNeedsChatbot(language), Toast.LENGTH_LONG).show()
                runCatching { openApp(OverlayLauncher.ROUTE_SETTINGS) } // từ thông báo, Android có thể chặn mở màn hình: đã có Toast hướng dẫn
            }
            else -> openChat("")
        }
    }

    override fun onSend(text: String) {
        try {
            run(engine.onChatSubmit(text, now()))
        } catch (e: Exception) {
            reportError("gửi tin chat", e)
            showNotice(Notice.ChatError("generic"))
        }
    }
    override fun onHistory() = openApp(OverlayLauncher.ROUTE_HISTORY)
    override fun onClosed() { engine.dialogOpen = false }

    // ============================================================================================ lệnh từ thông báo / tile / :app
    fun handleAction(action: String, intent: Intent?) {
        if (!started) return
        try {
            dispatchAction(action, intent)
        } catch (e: Exception) {
            reportError("lệnh $action", e)
        }
    }

    private fun dispatchAction(action: String, intent: Intent?) {
        when (action) {
            OverlayIntents.ACTION_TOGGLE_HOVER -> run(engine.setHover(!hover, notify = true, now = now()))
            OverlayIntents.ACTION_OPEN_CHAT -> openChatFromAction()
            OverlayIntents.ACTION_NEXT_SKIN -> changeSkin(+1)
            OverlayIntents.ACTION_PREV_SKIN -> changeSkin(-1)
            OverlayIntents.ACTION_TOGGLE_VISIBLE -> setVisible(!visible)
            OverlayIntents.ACTION_START_FOCUS ->
                run(engine.startFocus(intent?.getIntExtra(OverlayIntents.EXTRA_SECONDS, engine.settings.focusLastSeconds) ?: engine.settings.focusLastSeconds, now()))
            OverlayIntents.ACTION_CANCEL_FOCUS -> run(engine.cancelFocus(now()))
            OverlayIntents.ACTION_RELOAD_SHIP -> loadCharacter(engine.settings.shipName)
            OverlayIntents.ACTION_RESET_PROGRESS -> run(engine.resetCharacterProgress())
            OverlayIntents.ACTION_SET_POINTS -> {
                val ship = intent?.getStringExtra(OverlayIntents.EXTRA_SHIP_NAME).orEmpty()
                // :app nhắm tới nhân vật nó đang thấy; nếu giữa chừng đã đổi nhân vật thì bỏ qua thay vì sửa nhầm người khác
                if (ship.isEmpty() || norm(ship) == norm(shipName)) run(engine.setPoints(intent?.getIntExtra(OverlayIntents.EXTRA_POINTS, 0) ?: 0))
            }
            OverlayIntents.ACTION_IMPORT_SETTINGS ->
                intent?.getStringExtra(OverlayIntents.EXTRA_SETTINGS_JSON)?.let { applyImported(Settings.decodeLenient(it)) }
            OverlayIntents.ACTION_TRANSLATE -> intent?.let { startTranslationFrom(it) }
            OverlayIntents.ACTION_CANCEL_TRANSLATE -> run(engine.cancelTranslation())
            OverlayIntents.ACTION_HISTORY_CLEARED -> {
                sessions[shipName]?.clear() // :app vừa xoá tệp lịch sử: bỏ luôn bản trong bộ nhớ và việc chờ trả lời đang dở
                run(engine.onChatHistoryCleared())
            }
        }
    }

    private fun setVisible(on: Boolean) {
        visible = on
        applyCharacterVisibility()
        if (!on) { bubble.hide(); removeFx() }
    }

    /** Nhân vật nổi chỉ hiện khi người dùng không ẩn nó VÀ màn decor không mở (hai lý do ẩn độc lập: thoát decor trả đúng trạng thái người dùng đã chọn). */
    private fun applyCharacterVisibility() {
        characterView.visibility = if (visible && !decorOn) View.VISIBLE else View.GONE
    }

    // ============================================================================================ màn hình decor (DecorBridge.Host)
    private val decorHide = Runnable { clearDecorSubtitle() }

    override fun decorSet(on: Boolean) {
        if (destroyed || !started || on == decorOn) return
        decorOn = on
        engine.decor = on // decor: không điểm / quà / nhẫn / thông báo mốc (xem InteractionEngine.decor)
        if (on) {
            handler.removeCallbacks(hideDots)
            characterView.dotsVisible = false
            runCatching { chatInput?.takeIf { it.isShowing }?.close() }
            bubble.hide()
            removeFx()
        } else {
            handler.removeCallbacks(decorHide)
        }
        applyCharacterVisibility()
        publishDecor()
    }

    override fun decorTap() = decorGuard("chạm decor") { run(engine.onTap(now())) }
    override fun decorLongPress() = decorGuard("nhấn giữ decor") { run(engine.onLongPress(now())) }
    override fun decorNextSkin() = decorGuard("đổi trang phục decor") { changeSkin(+1) }
    override fun decorSelectSkin(index: Int) = decorGuard("chọn trang phục decor") { if (index != skinIndex) applySkin(index) }

    private inline fun decorGuard(where: String, block: () -> Unit) {
        if (!started || !decorOn || destroyed) return
        try {
            block()
        } catch (e: Exception) { // một thao tác decor lỗi không được kéo sập dịch vụ nổi
            reportError(where, e)
        }
    }

    /** Đẩy trạng thái hiện tại (ảnh, tên, danh sách trang phục) sang giao diện decor; ngoài chế độ decor thì xoá hết (không giữ ảnh). */
    private fun publishDecor() {
        if (!decorOn) {
            DecorBridge.publish { DecorBridge.Ui() }
            return
        }
        DecorBridge.publish { it.copy(active = true, ship = shipName, skinIndex = skinIndex, skinLabels = loaded?.labels.orEmpty(), sprite = sprite) }
    }

    private fun showDecorSubtitle(text: String, notice: String, persist: Boolean, token: Long, seconds: Double?, hasVoice: Boolean) {
        handler.removeCallbacks(decorHide)
        if (text.isEmpty() && notice.isEmpty()) { clearDecorSubtitle(); return }
        decorToken = token
        decorSeq++
        val seq = decorSeq
        DecorBridge.publish { it.copy(subtitle = DecorBridge.Subtitle(text, notice, hasVoice, seq)) }
        // cùng thời gian hiện với bong bóng (BubbleMath.displayMillis); persist = ở lại tới khi bị thay thế / có lệnh hẹn tắt
        BubbleMath.displayMillis(BubbleMath.readLength(text), notice.length, seconds, persist)?.let { handler.postDelayed(decorHide, it) }
    }

    private fun clearDecorSubtitle() {
        handler.removeCallbacks(decorHide)
        decorToken = 0L
        DecorBridge.publish { it.copy(subtitle = null) }
    }

    // ============================================================================================ màn hình tắt, tiết kiệm pin, xoay màn hình
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> setPaused(true)
                Intent.ACTION_SCREEN_ON -> setPaused(false)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> updateReducedFx()
            }
        }
    }

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            handler.post {
                foot = null // vị trí luôn lấy lại từ TỈ LỆ đã lưu: xoay / gập màn hình vẫn đúng chỗ
                if (started) applyLayout()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    private fun registerReceivers() {
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        service.registerComponentCallbacks(configCallbacks)
        updateReducedFx()
    }

    private fun updateReducedFx() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        reducedFx = pm.isPowerSaveMode || (Build.VERSION.SDK_INT >= 29 && pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
        if (started) { applyFloating(); if (reducedFx) removeFx() }
    }

    private fun setPaused(p: Boolean) {
        paused = p
        applyFloating()
        characterView.refreshAnimation(p)
        if (p) {
            handler.removeCallbacks(tick)
            removeFx()
        } else {
            run(engine.applySettings(engine.settings, now())) // thoại khi rảnh tính lại từ lúc bật màn hình
        }
        if (p) scheduleTick()
    }

    // ============================================================================================ dọn dẹp
    /**
     * Tắt nhân vật. TUYỆT ĐỐI không chặn luồng chính (không runBlocking): DataStore chạy khối ghi trong ngữ cảnh người gọi, và
     * engine.shutdown() đã phát Save(immediate) -> [save] -> saveNowAsync chạy ở phạm vi toàn tiến trình, sống lâu hơn service.
     */
    fun destroy() {
        if (destroyed) return
        if (started) {
            dispatcher.dispatch(engine.shutdown()) // dừng âm thanh + yêu cầu ghi cuối (bất đồng bộ)
        }
        destroyed = true // từ đây run() / showNotice() là no-op
        DecorBridge.detach(this) // màn decor (nếu đang mở) thấy dịch vụ tắt và tự đóng
        job.cancel() // huỷ nạp tàu, đổi trang phục, chat, giọng, bộ lắng nghe cài đặt, tải chữ Nhật, lượt dịch
        japaneseThen = null
        OverlayRuntime.updateTranslation(TranslationStatus()) // dịch vụ tắt: lượt dịch (nếu có) đã bị huỷ, phần đã dịch đã được ghi
        handler.removeCallbacksAndMessages(null)
        chatJobs.clear()
        if (started) voicePlayer.stop()
        runCatching { chatInput?.takeIf { it.isShowing }?.close() }
        removeFx()
        if (started) runCatching { bubble.hide() }
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { service.unregisterComponentCallbacks(configCallbacks) }
        if (::characterView.isInitialized) runCatching { if (characterView.parent != null) wm.removeView(characterView) }
    }
}
