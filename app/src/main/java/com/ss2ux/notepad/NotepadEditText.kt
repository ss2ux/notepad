package com.ss2ux.notepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.text.TextPaint
import android.util.TypedValue
import android.view.ActionMode
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.OverScroller
import kotlin.math.min
import kotlin.math.roundToInt

enum class TranslateEngine { DEEPL, GOOGLE }

/**
 * 긴 글용 EditText.
 * - 플링 스크롤, 커서 보이기
 * - 선택 드래그가 화면 가장자리로 가면 자동 스크롤
 * - 왼쪽 줄 번호
 */
class NotepadEditText(context: Context) : EditText(context) {

    var onMetrics: (() -> Unit)? = null
    var onSelection: ((Int, Int) -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null
    var onTranslate: ((TranslateEngine, String, Int, Int) -> Unit)? = null

    private var accent = 0
    private val scroller = OverScroller(context)
    private val flingStep = object : Runnable {
        override fun run() {
            if (scroller.computeScrollOffset()) {
                val y = scroller.currY.coerceIn(0, maxScrollY())
                if (y != scrollY) scrollTo(0, y)
                postOnAnimation(this)
            }
        }
    }
    private val flingDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            // 선택 중에는 플링하지 않음 (선택 드래그와 충돌 방지)
            if (selectionStart != selectionEnd) return false
            val range = maxScrollY()
            if (range <= 0) return false
            scroller.fling(0, scrollY, 0, (-velocityY).roundToInt(), 0, 0, 0, range)
            postOnAnimation(flingStep)
            return true
        }
    })

    // 선택 드래그 가장자리 자동 스크롤
    private var edgeDir = 0 // -1 up, +1 down, 0 stop
    private var touchSelecting = false // 손가락으로 선택 범위를 드래그 중인지
    private val edgeScroll = object : Runnable {
        override fun run() {
            if (edgeDir == 0) return
            val step = (dp(14f) * edgeDir)
            val next = (scrollY + step).coerceIn(0, maxScrollY())
            if (next != scrollY) {
                scrollTo(0, next)
            }
            postOnAnimation(this)
        }
    }

    // 줄 번호
    private val gutterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.MONOSPACE
        color = 0xFF888888.toInt()
    }
    private val gutterBgPaint = Paint().apply { color = 0x14888888 }
    private var gutterW = 0
    private var showLineNumbers = true
    private var wordWrap = true

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        lineHeight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 24f, resources.displayMetrics
        ).roundToInt()
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isSaveEnabled = false
        setHorizontallyScrolling(false)
        updateGutterPadding()
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(0, ID_DEEPL, 50, "DeepL 번역").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, ID_GOOGLE, 51, "Google 번역").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (menu.findItem(ID_DEEPL) == null) {
                    menu.add(0, ID_DEEPL, 50, "DeepL 번역").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                if (menu.findItem(ID_GOOGLE) == null) {
                    menu.add(0, ID_GOOGLE, 51, "Google 번역").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val engine = when (item.itemId) {
                    ID_DEEPL -> TranslateEngine.DEEPL
                    ID_GOOGLE -> TranslateEngine.GOOGLE
                    else -> return false
                }
                val a = selectionStart.coerceAtMost(selectionEnd).coerceAtLeast(0)
                val b = selectionStart.coerceAtLeast(selectionEnd).coerceAtMost(text.length)
                if (a >= b) {
                    mode.finish()
                    return true
                }
                onTranslate?.invoke(engine, text.subSequence(a, b).toString(), a, b)
                mode.finish()
                return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {}
        }
    }

    private companion object {
        const val ID_DEEPL = 0x5E2D01
        const val ID_GOOGLE = 0x5E2D02
    }

    fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).roundToInt()

    fun applyAccent(color: Int) {
        if (accent == color) return
        accent = color
        val cursor = GradientDrawable().apply {
            setColor(color)
            setSize(dp(2f), -1)
        }
        setTextCursorDrawable(cursor)
        highlightColor = (color and 0x00FFFFFF) or 0x59000000
    }

    fun setShowLineNumbers(show: Boolean) {
        if (showLineNumbers == show) return
        showLineNumbers = show
        updateGutterPadding()
        invalidate()
    }

    fun setWordWrapEnabled(enabled: Boolean) {
        if (wordWrap == enabled) return
        wordWrap = enabled
        // false = 가로 스크롤 허용(줄바꿈 안 함), true = 화면 너비에 맞춤
        setHorizontallyScrolling(!enabled)
        // 레이아웃 다시 잡기
        requestLayout()
        invalidate()
    }

    fun maxScrollY(): Int {
        val l = layout ?: return 0
        val viewH = height - totalPaddingTop - totalPaddingBottom
        return (l.getLineTop(l.lineCount) - viewH).coerceAtLeast(0)
    }

    fun stopFling() {
        scroller.forceFinished(true)
        removeCallbacks(flingStep)
    }

    fun scrollToY(y: Int) {
        stopFling()
        val t = y.coerceIn(0, maxScrollY())
        if (t != scrollY) scrollTo(0, t)
    }

    fun revealOffset(offset: Int, anchor: Float? = null) {
        val l = layout ?: return
        val o = offset.coerceIn(0, text.length)
        val line = l.getLineForOffset(o)
        val top = l.getLineTop(line)
        val bottom = l.getLineBottom(line)
        val viewH = height - totalPaddingTop - totalPaddingBottom
        if (viewH <= 0) return
        val margin = min(dp(48f), viewH / 4)
        val vTop = scrollY
        val vBottom = scrollY + viewH
        if (top >= vTop + margin && bottom <= vBottom - margin) return
        val target = when {
            anchor != null -> (top - viewH * anchor).roundToInt()
            top < vTop + margin -> top - margin
            else -> bottom - viewH + margin
        }
        scrollToY(target)
    }

    /**
     * 1-based 줄 번호로 구간 선택. end 포함.
     * 예: selectLineRange(10, 25) → 10~25줄
     */
    fun selectLineRange(startLine1: Int, endLine1: Int) {
        val l = layout ?: return
        if (l.lineCount <= 0) return
        val a = (startLine1.coerceAtMost(endLine1) - 1).coerceIn(0, l.lineCount - 1)
        val b = (startLine1.coerceAtLeast(endLine1) - 1).coerceIn(0, l.lineCount - 1)
        val s = l.getLineStart(a)
        var e = l.getLineEnd(b)
        // 줄 끝 개행은 선택에서 빼서 보기 좋게
        if (e > s && e <= text.length) {
            val ch = text[e - 1]
            if (ch == '\n' || ch == '\r') e--
        }
        requestFocus()
        setSelection(s, e.coerceAtLeast(s))
        revealOffset(s, 0.2f)
    }

    fun lineCountSafe(): Int = layout?.lineCount ?: text.toString().count { it == '\n' } + 1

    private fun updateGutterPadding() {
        gutterPaint.textSize = textSize * 0.85f
        val digits = when {
            !showLineNumbers -> 0
            else -> lineCountSafe().toString().length.coerceAtLeast(2)
        }
        gutterW = if (digits == 0) 0 else {
            val w = gutterPaint.measureText("9".repeat(digits))
            (w + dp(12f)).roundToInt()
        }
        val right = dp(16f)
        val top = dp(8f)
        val bottom = dp(8f)
        val left = if (showLineNumbers) gutterW + dp(6f) else dp(16f)
        setPadding(left, top, right, bottom)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (showLineNumbers) updateGutterPadding()
    }

    override fun onDraw(canvas: Canvas) {
        if (showLineNumbers && gutterW > 0) {
            val l = layout
            if (l != null && l.lineCount > 0) {
                val scrollY = scrollY
                val topVis = scrollY
                val botVis = scrollY + height
                val first = l.getLineForVertical(topVis)
                val last = l.getLineForVertical(botVis).coerceAtMost(l.lineCount - 1)
                // 거터 배경
                canvas.drawRect(
                    scrollX.toFloat(),
                    topVis.toFloat(),
                    (scrollX + gutterW).toFloat(),
                    botVis.toFloat(),
                    gutterBgPaint
                )
                val x = (scrollX + gutterW - dp(6f)).toFloat()
                val baselineShift = 0
                for (i in first..last) {
                    val baseline = l.getLineBaseline(i) + baselineShift
                    val num = (i + 1).toString()
                    canvas.drawText(num, x, baseline.toFloat(), gutterPaint)
                }
            }
        }
        super.onDraw(canvas)
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_Z && event.hasModifiers(KeyEvent.META_CTRL_ON)) {
            onUndo?.invoke(); return true
        }
        if ((keyCode == KeyEvent.KEYCODE_Z &&
                event.hasModifiers(KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)) ||
            (keyCode == KeyEvent.KEYCODE_Y && event.hasModifiers(KeyEvent.META_CTRL_ON))
        ) {
            onRedo?.invoke(); return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        android.R.id.undo -> { onUndo?.invoke(); true }
        android.R.id.redo -> { onRedo?.invoke(); true }
        else -> super.onTextContextMenuItem(id)
    }

    private fun stopEdgeScroll() {
        edgeDir = 0
        removeCallbacks(edgeScroll)
    }

    private fun startEdgeScroll(dir: Int) {
        if (edgeDir == dir) return
        edgeDir = dir
        removeCallbacks(edgeScroll)
        postOnAnimation(edgeScroll)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            stopFling()
            // 이미 선택이 있으면 핸들 드래그, 없으면 이후 길게 눌러 선택할 수 있음
            touchSelecting = selectionStart != selectionEnd
        }

        flingDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                // 선택 범위가 있거나, 드래그로 선택이 시작된 경우만 가장자리 자동 스크롤
                val hasSelection = selectionStart != selectionEnd
                if (hasSelection) touchSelecting = true
                if (touchSelecting && hasSelection && height > 0) {
                    val edge = dp(64f).toFloat()
                    val y = event.y
                    when {
                        y < edge -> startEdgeScroll(-1)
                        y > height - edge -> startEdgeScroll(1)
                        else -> stopEdgeScroll()
                    }
                } else {
                    stopEdgeScroll()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                stopEdgeScroll()
                touchSelecting = false
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        onMetrics?.invoke()
        // 스크롤 중에도 줄 번호 다시 그리기
        if (showLineNumbers) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onMetrics?.invoke()
        if (h != oldh && oldh > 0 && hasFocus()) post { revealOffset(selectionEnd) }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
    }
}

class MatchSpan(private val color: Int) : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) {
        tp.bgColor = color
    }
}
