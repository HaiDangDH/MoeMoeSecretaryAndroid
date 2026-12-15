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
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.SkinMatch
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
) : OverlayHost, CharacterView.Callback, ChatInputOverlay.Callback {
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
    private val chatClient = ChatbotClient(http)
    private val settingsStore = SettingsStore.shared(context) // cùng bản với :app: một bộ gộp ghi, một mutex
    private val sessions = HashMap<String, ChatSession>()
    private val chatJobs = HashMap<Int, Job>()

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
        engine = InteractionEngine(settings, Random.Default, { System.currentTimeMillis() }) { name -> sessions.getOrPut(name) { ChatSession(name) } }
        bubble = SubtitleBubble(context, wm, density, anchor = { characterView.spriteOnScreen() }, area = { screenArea() })
        voicePlayer = VoicePlayer(context, scope, cache, scraper) { token, seconds -> run(engine.onVoiceStarted(token, seconds, now())) }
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
        bubble.show("", OverlayStrings.text(n, language), persist = false, token = 0, seconds = null)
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
            loaded = l
            skinIndex = idx
            sprite = bmp
            run(engine.setCharacter(CharacterContext(l.ship, idx, l.groups), l.labels[idx], now()))
            applyLayout()
            preloadVoices(l, idx)
            run(engine.greet(now())) // Login / Self Introduction / Acquisition (có giọng thì phát); không có thì "đã sẵn sàng"
            onStateChanged()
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
        val idx = ((skinIndex + delta) % l.ship.skins.size + l.ship.skins.size) % l.ship.skins.size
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
        if (!visible) return
        bubble.show(quote?.text.orEmpty(), notices.joinToString("\n") { OverlayStrings.text(it, language) }, persist, token, null)
    }

    override fun showReply(text: String, seconds: Double) {
        if (visible) bubble.show(text, "", persist = false, token = 0, seconds = seconds)
    }

    override fun playAudio(quote: Quote, token: Long, volume: Int) {
        val l = loaded
        if (l == null) run(engine.onVoiceStarted(token, null, now())) else voicePlayer.play(l.ship, quote, token, volume)
    }

    override fun stopAudio() {
        if (started) voicePlayer.stop()
    }

    override fun hideBubble() = bubble.hide()
    override fun hideBubbleAfter(delayMs: Long, token: Long) = bubble.hideAfter(delayMs, token)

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
        if (reducedFx || !visible) return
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

    override fun setChatBusy(busy: Boolean) {
        characterView.chatBusy = busy
    }

    override fun restoreChatInput(text: String) = openChat(text)

    override fun refreshUi() = onStateChanged()

    // ============================================================================================ ô chat
    private fun openChat(initial: String) {
        if (!started || hover || !engine.settings.chatbotEnabled) return
        val input = chatInput ?: ChatInputOverlay(context, wm, density, this).also { chatInput = it }
        engine.dialogOpen = true
        input.show(
            initial, OverlayStrings.chatPlaceholder(shipName.ifEmpty { "..." }, language),
            OverlayStrings.chatSend(language), OverlayStrings.chatHistory(language),
        )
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
            OverlayIntents.ACTION_OPEN_CHAT -> openChat("")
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
            OverlayIntents.ACTION_HISTORY_CLEARED -> {
                sessions[shipName]?.clear() // :app vừa xoá tệp lịch sử: bỏ luôn bản trong bộ nhớ và việc chờ trả lời đang dở
                run(engine.onChatHistoryCleared())
            }
        }
    }

    private fun setVisible(on: Boolean) {
        visible = on
        characterView.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) { bubble.hide(); removeFx() }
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
        job.cancel() // huỷ nạp tàu, đổi trang phục, chat, giọng, bộ lắng nghe cài đặt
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
