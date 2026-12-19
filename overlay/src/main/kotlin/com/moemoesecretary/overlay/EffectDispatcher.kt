package com.moemoesecretary.overlay

import com.moemoesecretary.core.ChatCall
import com.moemoesecretary.core.SummaryCall
import com.moemoesecretary.core.Effect
import com.moemoesecretary.core.Notice
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.TranslateCall
import com.moemoesecretary.core.TranslationStatus

/** Mọi việc engine có thể yêu cầu. Bản thật là [OverlayController]; kiểm thử dùng bản giả ghi lại lời gọi. */
interface OverlayHost {
    fun say(quote: Quote?, notices: List<Notice>, persist: Boolean, token: Long)
    fun showReply(text: String, seconds: Double)
    fun playAudio(quote: Quote, token: Long, volume: Int)
    fun stopAudio()
    fun hideBubble()
    fun hideBubbleAfter(delayMs: Long, token: Long)
    fun setIcons(gift: Boolean, ring: Boolean, chat: Boolean)
    fun startCeremony()
    fun holdCeremony(on: Boolean)
    fun setCountdown(text: String?)
    fun flashCountdown()
    fun setHover(on: Boolean)
    fun save(settings: Settings, immediate: Boolean)
    fun saveChat(shipName: String)
    fun callChat(call: ChatCall)
    fun callSummary(call: SummaryCall)
    fun callTranslate(call: TranslateCall)
    fun cancelTranslate()
    fun saveTranslations(shipName: String)
    fun translateProgress(status: TranslationStatus)
    fun setChatBusy(busy: Boolean)
    fun restoreChatInput(text: String)
    fun refreshUi()
}

/** Chuyển danh sách [Effect] của engine thành lời gọi [OverlayHost], theo đúng thứ tự. `when` đầy đủ: thêm Effect mới mà quên xử lý sẽ không biên dịch được. */
class EffectDispatcher(private val host: OverlayHost) {
    fun dispatch(effects: List<Effect>) {
        for (effect in effects) {
            when (effect) {
                is Effect.Say -> host.say(effect.quote, effect.notices, effect.persist, effect.token)
                is Effect.ShowReply -> host.showReply(effect.text, effect.seconds)
                is Effect.PlayAudio -> host.playAudio(effect.quote, effect.token, effect.volume)
                Effect.StopAudio -> host.stopAudio()
                Effect.HideBubble -> host.hideBubble()
                is Effect.HideBubbleAfter -> host.hideBubbleAfter(effect.delayMs, effect.token)
                is Effect.SetIcons -> host.setIcons(effect.gift, effect.ring, effect.chat)
                Effect.StartCeremony -> host.startCeremony()
                is Effect.HoldCeremony -> host.holdCeremony(effect.on)
                is Effect.SetCountdown -> host.setCountdown(effect.text)
                Effect.FlashCountdown -> host.flashCountdown()
                is Effect.SetHover -> host.setHover(effect.on)
                is Effect.Save -> host.save(effect.settings, effect.immediate)
                is Effect.SaveChat -> host.saveChat(effect.shipName)
                is Effect.CallChat -> host.callChat(effect.call)
                is Effect.CallSummary -> host.callSummary(effect.call)
                is Effect.CallTranslate -> host.callTranslate(effect.call)
                Effect.CancelTranslate -> host.cancelTranslate()
                is Effect.SaveTranslations -> host.saveTranslations(effect.shipName)
                is Effect.TranslateProgress -> host.translateProgress(effect.status)
                is Effect.ChatBusy -> host.setChatBusy(effect.busy)
                is Effect.RestoreChatInput -> host.restoreChatInput(effect.text)
                Effect.RefreshUi -> host.refreshUi()
            }
        }
    }
}
