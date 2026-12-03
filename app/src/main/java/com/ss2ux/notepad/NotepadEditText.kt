package com.ss2ux.notepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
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
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class TranslateEngine { DEEPL, GOOGLE }

/**
 * 긴 글용 EditText.
 * - 스크롤과 탭(커서)을 분리: 스크롤 중에는 커서/키보드가 끼어들지 않음
 * - 선택 드래그 가장자리 자동 스크롤
 * - 줄 번호는 본문 글꼴 크기·베이스라인에 맞춤, 현재 줄 하이라이트
 */
class NotepadEditText(context: Context) : EditText(context) {

    var onMetrics: (() -> Unit)? = null
    var onSelection: ((Int, Int) -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null
    var onTranslate: ((TranslateEngine, String, Int, Int) -> Unit)? = null

    private var accent = 0xFF6750A4.toInt()
    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    // 스크롤 vs 선택 드래그 판정을 조금 더 관대하게 (실수 선택 드래그 감소)
    private val scrollSlop = (touchSlop * 1.6f).toInt().coerceAtLeast(touchSlop + 4)

    private val flingStep = object : Runnable {
        override fun run() {
            if (scroller.computeScrollOffset()) {
                val y = scroller.currY.coerceIn(0, maxScrollY())
                if (y != scrollY) {
                    scrollTo(0, y)
                    onMetrics?.invoke()
                    if (showLineNumbers) invalidate()
                }
                postOnAnimation(this)
            } else {
                userScrolling = false
                if (freezeSelection) {
                    restoreFrozenSelection()
                    freezeSelection = false
                    didDragScroll = false
                }
            }
        }
    }

    private val flingDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            // 세로 스크롤 의도가 분명하면 선택 드래그보다 우선
            // (기존: 선택이 있으면 무조건 스크롤 제스처를 무시해서 오작동이 잦았음)
            val primarilyVertical = abs(distanceY) > abs(distanceX) * 1.1f
            if (touchSelecting && selectionStart != selectionEnd && !primarilyVertical && !didDragScroll) {
                return false
            }
            val range = maxScrollY()
            if (range <= 0) return false
            // 손가락이 살짝 흔들린 정도(= 그냥 탭)는 스크롤로 보지 않는다.
            // 흔들린 만큼은 모아 두었다가, 진짜 스크롤이 시작되면 한 번에 반영한다.
            if (!didDragScroll) {
                val mdx = e2.x - downX
                val mdy = e2.y - downY
                if (mdx * mdx + mdy * mdy <= scrollSlop.toFloat() * scrollSlop) {
                    pendingScrollDy += distanceY
                    return false
                }
            }
            val dyTotal = distanceY + pendingScrollDy
            pendingScrollDy = 0f
            // 기본 편집기에는 "터치가 취소됐다"고 알려서 눌림/롱프레스 상태가 남지 않게 한다
            cancelSuperTouch(e2)
            userScrolling = true
            didDragScroll = true
            freezeSelection = true
            touchSelecting = false
            val next = (scrollY + dyTotal.roundToInt()).coerceIn(0, range)
            if (next != scrollY) {
                scrollTo(0, next)
                onMetrics?.invoke()
                if (showLineNumbers) invalidate()
            }
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            val primarilyVertical = abs(velocityY) > abs(velocityX) * 1.1f
            if (touchSelecting && selectionStart != selectionEnd && !primarilyVertical && !didDragScroll) {
                return false
            }
            val range = maxScrollY()
            if (range <= 0) return false
            // 살짝 흔들린 탭은 플링으로 보지 않는다
            if (!didDragScroll) {
                val mdx = e2.x - downX
                val mdy = e2.y - downY
                if (mdx * mdx + mdy * mdy <= scrollSlop.toFloat() * scrollSlop) return false
            }
            cancelSuperTouch(e2)
            userScrolling = true
            didDragScroll = true
            freezeSelection = true
            touchSelecting = false
            scroller.fling(
                0, scrollY,
                0, (-velocityY).roundToInt(),
                0, 0,
                0, range
            )
            postOnAnimation(flingStep)
            return true
        }
    })

    // 선택 드래그 가장자리 자동 스크롤
    private var edgeDir = 0
    private var touchSelecting = false
    private var userScrolling = false
    private var fingerDown = false
    private var didDragScroll = false
    private var downX = 0f
    private var downY = 0f
    private var pendingScrollDy = 0f

    // 기본 편집기(EditText)에 이미 "취소"를 알려 줬는지
    private var superCancelled = false

    /**
     * 스크롤로 넘어가면 이 뷰는 더 이상 기본 편집기에 터치를 넘기지 않는다.
     * 그러면 기본 편집기는 "아직 손가락이 눌려 있다"고 착각해서, 잠시 뒤
     * 예전에 눌렀던 위치에서 길게 누르기/더블탭 창을 띄우거나 다음 탭을 더블탭으로 오인한다.
     * 그래서 스크롤로 넘어가는 순간 한 번만 ACTION_CANCEL 을 보내 상태를 깨끗이 정리한다.
     */
    private fun cancelSuperTouch(src: MotionEvent) {
        if (superCancelled) return
        superCancelled = true
        val c = MotionEvent.obtain(src)
        c.action = MotionEvent.ACTION_CANCEL
        try {
            super.onTouchEvent(c)
        } catch (_: Exception) {
        } finally {
            c.recycle()
        }
    }

    /** 스크롤 중에 뒤늦게 롱프레스(선택 메뉴)가 터지는 것을 막는다 */
    override fun performLongClick(): Boolean {
        if (didDragScroll || userScrolling || freezeSelection) return false
        return super.performLongClick()
    }

    private val edgeScroll = object : Runnable {
        override fun run() {
            if (edgeDir == 0) return
            val step = dp(16f) * edgeDir
            val next = (scrollY + step).coerceIn(0, maxScrollY())
            if (next != scrollY) {
                scrollTo(0, next)
                onMetrics?.invoke()
                if (showLineNumbers) invalidate()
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
    private val gutterCurrentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.MONOSPACE
        color = 0xFF444444.toInt()
    }
    private val gutterBgPaint = Paint().apply { color = 0x14888888 }
    private val gutterCurrentBgPaint = Paint()
    private var gutterW = 0
    private var showLineNumbers = true
    private var wordWrap = true

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        // 기본 줄 간격 유지 (레이아웃 베이스라인과 줄 번호 정렬)
        setLineSpacing(0f, 1f)
        includeFontPadding = true
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isSaveEnabled = false
        isScrollContainer = true
        setHorizontallyScrolling(false)
        updateGutterPadding()
        syncGutterTextSize()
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
        gutterCurrentBgPaint.color = (color and 0x00FFFFFF) or 0x28000000
        gutterCurrentPaint.color = color
        if (showLineNumbers) invalidate()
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
        setHorizontallyScrolling(!enabled)
        requestLayout()
        invalidate()
    }

    fun maxScrollY(): Int {
        val l = layout ?: return 0
        val viewH = height - totalPaddingTop - totalPaddingBottom
        if (viewH <= 0) return 0
        return (l.height - viewH).coerceAtLeast(0)
    }

    fun stopFling() {
        scroller.forceFinished(true)
        removeCallbacks(flingStep)
    }

    fun scrollToY(y: Int) {
        stopFling()
        val t = y.coerceIn(0, maxScrollY())
        if (t != scrollY) {
            scrollTo(0, t)
            onMetrics?.invoke()
            if (showLineNumbers) invalidate()
        }
    }

    fun revealOffset(offset: Int, anchor: Float? = null) {
        if (userScrolling || fingerDown || didDragScroll) return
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

    fun selectLineRange(startLine1: Int, endLine1: Int) {
        val l = layout ?: return
        if (l.lineCount <= 0) return
        val a = (startLine1.coerceAtMost(endLine1) - 1).coerceIn(0, l.lineCount - 1)
        val b = (startLine1.coerceAtLeast(endLine1) - 1).coerceIn(0, l.lineCount - 1)
        val s = l.getLineStart(a)
        var e = l.getLineEnd(b)
        if (e > s && e <= text.length) {
            val ch = text[e - 1]
            if (ch == '\n' || ch == '\r') e--
        }
        requestFocus()
        setSelection(s, e.coerceAtLeast(s))
        revealOffset(s, 0.2f)
    }

    fun lineCountSafe(): Int = layout?.lineCount ?: text.toString().count { it == '\n' } + 1

    private fun syncGutterTextSize() {
        // 본문과 동일한 textSize 로 줄 번호 그려 베이스라인 정렬
        val size = textSize
        gutterPaint.textSize = size
        gutterCurrentPaint.textSize = size
    }

    private fun updateGutterPadding() {
        syncGutterTextSize()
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

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        if (gutterPaint != null) {
            updateGutterPadding()
            invalidate()
        }
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (showLineNumbers) updateGutterPadding()
    }

    override fun onDraw(canvas: Canvas) {
        if (showLineNumbers && gutterW > 0) {
            val l = layout
            if (l != null && l.lineCount > 0) {
                syncGutterTextSize()
                val sy = scrollY
                val topVis = sy
                val botVis = sy + height
                // 본문은 위쪽 여백(extendedPaddingTop)만큼 내려서 그려진다.
                // 줄 번호도 같은 만큼 내려야 글자와 줄이 맞는다.
                val off = extendedPaddingTop
                val first = l.getLineForVertical((topVis - off).coerceAtLeast(0))
                val last = l.getLineForVertical((botVis - off).coerceAtLeast(0))
                    .coerceAtMost(l.lineCount - 1)

                // 거터 배경
                canvas.drawRect(
                    scrollX.toFloat(),
                    topVis.toFloat(),
                    (scrollX + gutterW).toFloat(),
                    botVis.toFloat(),
                    gutterBgPaint
                )

                // 현재 커서 줄 하이라이트
                val caret = selectionStart.coerceIn(0, text.length)
                val curLine = l.getLineForOffset(caret)
                if (curLine in first..last) {
                    val lineTop = (l.getLineTop(curLine) + off).toFloat()
                    val lineBot = (l.getLineBottom(curLine) + off).toFloat()
                    canvas.drawRect(
                        scrollX.toFloat(),
                        lineTop,
                        (scrollX + gutterW).toFloat(),
                        lineBot,
                        gutterCurrentBgPaint
                    )
                }

                val x = (scrollX + gutterW - dp(6f)).toFloat()
                for (i in first..last) {
                    // 본문과 같은 베이스라인 → 글자와 줄 번호 수평 정렬
                    val baseline = (l.getLineBaseline(i) + off).toFloat()
                    val num = (i + 1).toString()
                    val paint = if (i == curLine) gutterCurrentPaint else gutterPaint
                    canvas.drawText(num, x, baseline, paint)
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

    private fun hideIme() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(windowToken, 0)
        } catch (_: Exception) { }
    }

    /** 스크롤 제스처 시작 시점의 커서/선택을 기억하고, 끝날 때까지 강제로 유지 */
    private var freezeSelection = false
    private var frozenStart = 0
    private var frozenEnd = 0
    private var restoringSelection = false

    private fun captureSelection() {
        frozenStart = selectionStart
        frozenEnd = selectionEnd
    }

    private fun restoreFrozenSelection() {
        if (restoringSelection) return
        val a = frozenStart.coerceIn(0, text.length)
        val b = frozenEnd.coerceIn(0, text.length)
        if (selectionStart == a && selectionEnd == b) return
        restoringSelection = true
        try {
            setSelection(a, b)
        } catch (_: Exception) {
        } finally {
            restoringSelection = false
        }
    }

    /**
     * 탭 전환 등으로 글을 새로 채우는 동안 true.
     * 안드로이드는 글을 채운 직후 "커서가 보이게" 화면을 자동으로 옮기는데,
     * 그러면 저장해 둔 스크롤 위치가 덮어써지므로 복원이 끝날 때까지 막는다.
     */
    private var scrollHeld = false

    fun holdScrollPosition(on: Boolean) {
        scrollHeld = on
    }

    /** 스크롤 중에는 커서 위치 보정 금지 */
    override fun bringPointIntoView(offset: Int): Boolean {
        if (scrollHeld || freezeSelection || userScrolling || didDragScroll) return false
        return super.bringPointIntoView(offset)
    }

    override fun requestRectangleOnScreen(rectangle: Rect?, immediate: Boolean): Boolean {
        if (scrollHeld || freezeSelection || userScrolling || didDragScroll) return false
        return super.requestRectangleOnScreen(rectangle, immediate)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopFling()
                fingerDown = true
                userScrolling = false
                didDragScroll = false
                freezeSelection = false
                downX = event.x
                downY = event.y
                pendingScrollDy = 0f
                superCancelled = false
                scrollHeld = false
                captureSelection()
                // 선택이 있어도 세로 스크롤 의도가 우선되도록,
                // 선택 확장 모드는 "확정된 선택 드래그"에서만 유지한다.
                touchSelecting = selectionStart != selectionEnd
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = abs(event.y - downY)
                val dx = abs(event.x - downX)
                val hasSelection = selectionStart != selectionEnd

                // 핵심: 세로 움직임이 뚜렷하면 무조건 스크롤 모드로 전환
                // (기존 선택이 있어도 선택 드래그로 오인하지 않음)
                if (!didDragScroll && dy > scrollSlop && dy > dx * 1.15f) {
                    cancelSuperTouch(event)
                    didDragScroll = true
                    userScrolling = true
                    freezeSelection = true
                    touchSelecting = false // 선택 확장 모드 해제
                    captureSelection()
                    stopEdgeScroll()
                    restoreFrozenSelection()
                }

                // 선택 확장(가장자리 자동 스크롤)은 스크롤 모드가 아닐 때만
                if (!didDragScroll && touchSelecting && hasSelection) {
                    if (height > 0) {
                        val edge = dp(64f).toFloat()
                        val y = event.y
                        when {
                            y < edge -> startEdgeScroll(-1)
                            y > height - edge -> startEdgeScroll(1)
                            else -> stopEdgeScroll()
                        }
                    }
                }

                if (didDragScroll || userScrolling) {
                    restoreFrozenSelection()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                stopEdgeScroll()
                fingerDown = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (didDragScroll || userScrolling || freezeSelection) {
                    cancelSuperTouch(event)
                    flingDetector.onTouchEvent(event)
                    restoreFrozenSelection()
                    hideIme()
                    // 플링이 이어질 수 있으므로, 플링 종료 전까지 freeze 유지
                    if (scroller.isFinished) {
                        userScrolling = false
                        freezeSelection = false
                        didDragScroll = false
                    } else {
                        // 플링 중에도 커서 고정
                        freezeSelection = true
                    }
                    return true
                }
            }
        }

        // 스크롤 모드: GestureDetector 로 스크롤/플링, super 호출 안 함
        if (didDragScroll || userScrolling || freezeSelection) {
            flingDetector.onTouchEvent(event)
            restoreFrozenSelection()
            return true
        }

        // 선택 확장 중이면 기본 처리 (핸들 드래그 등)
        if (touchSelecting && selectionStart != selectionEnd && !didDragScroll) {
            return super.onTouchEvent(event)
        }

        // 아직 탭/스크롤 판정 전: GestureDetector 에 넘기고, 스크롤로 바뀌면 super 금지
        flingDetector.onTouchEvent(event)
        if (didDragScroll || userScrolling) {
            freezeSelection = true
            touchSelecting = false
            restoreFrozenSelection()
            return true
        }

        // 순수 탭/롱프레스/선택: 기본 EditText
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        onMetrics?.invoke()
        if (showLineNumbers) invalidate()
        // 스크롤 위치만 바뀌고 커서는 그대로
        if (freezeSelection || didDragScroll || userScrolling) {
            restoreFrozenSelection()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onMetrics?.invoke()
        if (h != oldh && oldh > 0 && hasFocus() && !userScrolling && !fingerDown && !didDragScroll && !freezeSelection) {
            post { revealOffset(selectionEnd) }
        }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        if (restoringSelection) {
            super.onSelectionChanged(selStart, selEnd)
            return
        }
        // 스크롤 중 시스템이 커서를 옮기면 즉시 되돌림
        if (freezeSelection || didDragScroll || userScrolling) {
            if (selStart != frozenStart || selEnd != frozenEnd) {
                restoreFrozenSelection()
                return
            }
        }
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
        if (showLineNumbers) invalidate()
    }
}

class MatchSpan(private val color: Int) : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) {
        tp.bgColor = color
    }
}
