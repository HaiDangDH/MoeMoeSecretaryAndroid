package com.moemoesecretary.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import com.moemoesecretary.core.ChatLimits
import com.moemoesecretary.core.normalizeInput

/**
 * Ô nhập chat nổi. Chỉ tồn tại khi đang mở: cửa sổ này NHẬN FOCUS (để gõ phím), nên đóng lại ngay khi gửi / bấm Back / chạm ra ngoài
 * để trả lại cửa sổ không-focus (không chặn phím của ứng dụng bên dưới).
 */
internal class ChatInputOverlay(
    private val context: Context,
    private val wm: WindowManager,
    private val density: Float,
    private val callback: Callback,
) {
    interface Callback {
        fun onSend(text: String)
        fun onHistory()
        fun onClosed()
    }

    private var root: LinearLayout? = null
    private var edit: EditText? = null
    private var focusListener: ViewTreeObserver.OnWindowFocusChangeListener? = null

    val isShowing: Boolean get() = root != null

    private fun dp(v: Int): Int = (v * density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun show(initialText: String, placeholder: String, sendLabel: String, historyLabel: String) {
        if (root != null) { edit?.setText(initialText); return }
        val box = object : LinearLayout(context) {
            // Back khi đang gõ: đóng ô (và bàn phím), không thoát ứng dụng bên dưới
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { close(); return true }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { setColor(0xF5FFFFFF.toInt()); cornerRadius = dp(18).toFloat(); setStroke(dp(2), 0xFFFFB6C9.toInt()) }
            setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) { close(); true } else false }
        }
        val input = EditText(context).apply {
            hint = placeholder
            setTextColor(0xFF3D2C3E.toInt())
            setHintTextColor(0xFF9C8FA0.toInt())
            textSize = 15f
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(ChatLimits.MAX_INPUT_CHARS))
            setText(initialText)
            setSelection(text.length)
        }
        val send = Button(context).apply {
            text = sendLabel
            isAllCaps = false
            setOnClickListener { submit() }
        }
        val history = Button(context).apply {
            text = historyLabel
            isAllCaps = false
            setOnClickListener { callback.onHistory(); close() }
        }
        box.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(send, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(history, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val screenW = context.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            screenW - dp(24), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(16)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        wm.addView(box, params)
        root = box
        edit = input
        input.requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        input.post { imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
        // Mở từ nút Chat ở thông báo: lúc cửa sổ vừa thêm vào, bảng thông báo còn giữ focus nên lệnh hiện bàn phím ở trên bị bỏ qua.
        // Khi bảng thu lại và ô nhập nhận focus thì xin hiện bàn phím lần nữa.
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus && root === box) {
                input.requestFocus()
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        focusListener = listener
        box.viewTreeObserver.addOnWindowFocusChangeListener(listener)
    }

    private fun submit() {
        val text = normalizeInput(edit?.text?.toString())
        if (text.isEmpty()) return
        callback.onSend(text)
        close()
    }

    fun close() {
        val r = root ?: return
        focusListener?.let { if (r.viewTreeObserver.isAlive) r.viewTreeObserver.removeOnWindowFocusChangeListener(it) }
        focusListener = null
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(r.windowToken, 0)
        wm.removeView(r)
        root = null
        edit = null
        callback.onClosed()
    }
}
