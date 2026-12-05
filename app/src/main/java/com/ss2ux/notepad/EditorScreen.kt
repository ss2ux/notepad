package com.ss2ux.notepad

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.view.inputmethod.BaseInputConnection
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SaveAs
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.ExitToApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 파일 선택기: 읽기뿐 아니라 쓰기 권한(덮어쓰기용)도 요청하는 OpenDocument */
class OpenDocumentRw : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        ).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload")
        )
}

// ---- 보조 상태/함수 ------------------------------------------------------------

private const val MAX_MATCHES = 10_000       // 검색 결과 개수 상한(표시/이동용)
private const val MAX_HIGHLIGHTS = 1_500     // 한 번에 칠하는 결과 수 상한(화면에 보이는 부분만 칠한다)

/** 스크롤바가 읽는 값. EditText 가 바뀔 때마다 갱신한다. */
private class ScrollMetrics {
    var scrollY by mutableIntStateOf(0)
    var maxScroll by mutableIntStateOf(0)
}

private fun NotepadEditText.readMetrics(m: ScrollMetrics) {
    m.scrollY = scrollY
    m.maxScroll = maxScrollY()
}

/** 상태가 아닌 단순 보관용 */
private class EditorRefs {
    var loading = false          // 파일 내용을 채워 넣는 중이면 "사용자가 고쳤다"로 치지 않는다
    var applying = false         // 뒤로/앞으로를 적용하는 중: 고친 것으로는 치되, 새 기록으로 남기지는 않는다
    var pendingPaste = false     // 한 번에 여러 글자가 들어왔다(붙여넣기)
    var recStart = -1            // 바뀌기 직전의 글 조각(되돌리기 기록용). -1 이면 기록하지 않는 변경
    var recBefore = ""
    val spans = ArrayList<MatchSpan>()
    var jumpJob: Job? = null
}

private class Matches(val starts: List<Int>, val len: Int)
private val NO_MATCHES = Matches(emptyList(), 0)

private data class HlKey(val found: Matches, val selStart: Int, val selEnd: Int, val scrollY: Int)

/** q 가 나오는 모든 위치(겹치지 않게, 대소문자 구분 없이). 너무 많으면 MAX_MATCHES 개에서 멈춘다. */
private fun findAll(text: String, q: String): List<Int> {
    if (q.isEmpty()) return emptyList()
    val out = ArrayList<Int>()
    var from = 0
    while (out.size < MAX_MATCHES) {
        val i = text.indexOf(q, from, ignoreCase = true)
        if (i < 0) break
        out.add(i)
        from = i + q.length
    }
    return out
}

/** q 가 모두 몇 번 나오는지(개수 제한 없이) */
private fun countAll(text: String, q: String): Int {
    if (q.isEmpty()) return 0
    var n = 0
    var from = 0
    while (true) {
        val i = text.indexOf(q, from, ignoreCase = true)
        if (i < 0) return n
        n++
        from = i + q.length
    }
}

private fun replaceAllText(t: String, q: String, with: String): Pair<String, Int> {
    if (q.isEmpty()) return t to 0
    val sb = StringBuilder(t.length)
    var from = 0
    var n = 0
    while (true) {
        val i = t.indexOf(q, from, ignoreCase = true)
        if (i < 0) break
        sb.append(t, from, i).append(with)
        from = i + q.length
        n++
    }
    if (n == 0) return t to 0
    sb.append(t, from, t.length)
    return sb.toString() to n
}

/** 정렬된 list 에서 v 이상인 첫 위치 */
private fun lowerBound(list: List<Int>, v: Int): Int {
    var lo = 0
    var hi = list.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (list[mid] < v) lo = mid + 1 else hi = mid
    }
    return lo
}

/**
 * 검색 결과 중 "지금 화면에 보이는 부분"에 있는 것만 배경색을 칠한다(전체를 칠하면 긴 글에서 느려진다).
 * 현재 선택된 결과는 진한 색으로 칠한다.
 */
private fun applyHighlights(
    edit: NotepadEditText,
    spans: ArrayList<MatchSpan>,
    found: Matches,
    curStart: Int,
    curEnd: Int,
    normal: Int,
    strong: Int
) {
    val text = edit.text
    for (sp in spans) text.removeSpan(sp)
    spans.clear()
    val l = edit.layout ?: return
    if (found.starts.isEmpty() || found.len <= 0 || l.lineCount == 0) return
    val topLine = l.getLineForVertical(edit.scrollY)
    val botLine = l.getLineForVertical(edit.scrollY + edit.height)
    val from = (l.getLineStart(topLine) - found.len).coerceAtLeast(0)
    val to = l.getLineEnd(botLine)
    var i = lowerBound(found.starts, from)
    var n = 0
    while (i < found.starts.size && n < MAX_HIGHLIGHTS) {
        val s = found.starts[i]
        if (s >= to) break
        val e = s + found.len
        if (e <= text.length) {
            val sp = MatchSpan(if (s == curStart && e == curEnd) strong else normal)
            text.setSpan(sp, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            spans.add(sp)
        }
        i++
        n++
    }
}

// ---- 화면 -----------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorVm, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val edit = remember(context) { NotepadEditText(context) }
    val refs = remember { EditorRefs() }
    val metrics = remember { ScrollMetrics() }
    var textVersion by remember { mutableIntStateOf(0) }
    var selStart by remember { mutableIntStateOf(0) }
    var selEnd by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf(NO_MATCHES) }
    var trackPx by remember { mutableFloatStateOf(0f) }
    var pendingDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }

    val searchFocus = remember { FocusRequester() }
    var searchOpen by remember { mutableStateOf(false) }
    var searchValue by remember { mutableStateOf(TextFieldValue("")) }
    var replaceOpen by remember { mutableStateOf(false) }
    var lineSelectOpen by remember { mutableStateOf(false) }
    var lineRemoveOpen by remember { mutableStateOf(false) }
    var applyRulesOpen by remember { mutableStateOf(false) }
    var rulesManageOpen by remember { mutableStateOf(false) }
    var lineStartStr by remember { mutableStateOf("1") }
    var lineEndStr by remember { mutableStateOf("1") }
    var replaceValue by remember { mutableStateOf(TextFieldValue("")) }
    var pendingReplaceAll by remember { mutableStateOf<Int?>(null) }
    var reloadDialog by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var fileMenuOpen by remember { mutableStateOf(false) }
    var editMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    val prefs = remember { Prefs(context) }
    var wordWrap by remember { mutableStateOf(prefs.wordWrap) }
    var autoIndent by remember { mutableStateOf(prefs.autoIndent) }
    var sessionResume by remember { mutableStateOf(prefs.sessionResume) }
    var showLineNumbers by remember { mutableStateOf(prefs.showLineNumbers) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val query = searchValue.text

    // 설정 적용
    LaunchedEffect(wordWrap, showLineNumbers) {
        edit.setWordWrapEnabled(wordWrap)
        edit.setShowLineNumbers(showLineNumbers)
    }

    // ---- DeepL / Google 번역 (선택 메뉴) ----
    // 1) PROCESS_TEXT 결과  2) 복사 후 복귀 시 클립보드
    // 클립보드는 번역 시작 전 스냅샷과 다를 때만 사용 (예전 복사본 오반영 방지)
    var translateRange by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var translateSource by remember { mutableStateOf<String?>(null) }
    var clipboardAtLaunch by remember { mutableStateOf<String?>(null) }

    fun readClipboard(): String? {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /** 선택 구간에 번역문 넣고 커서 이동. 성공하면 true */
    fun applyTranslation(out: String, range: Pair<Int, Int>): Boolean {
        if (out.isBlank()) return false
        val len = edit.text.length
        val a = range.first.coerceIn(0, len)
        val b = range.second.coerceIn(a, len)
        edit.text.replace(a, b, out)
        val newEnd = (a + out.length).coerceAtMost(edit.text.length)
        edit.setSelection(newEnd)
        edit.revealOffset(newEnd, 0.7f)
        return true
    }

    /**
     * 번역 앱에서 돌아온 뒤 반영 시도.
     * PROCESS_TEXT 결과 → 없으면 클립보드(원문·시작 전 클립보드와 모두 다를 때만).
     */
    fun tryApplyTranslation(processTextResult: String?) {
        val range = translateRange ?: return
        val src = translateSource
        val snap = clipboardAtLaunch
        val fromResult = processTextResult?.takeIf { it.isNotBlank() }
        val fromClip = readClipboard()
        val out = when {
            !fromResult.isNullOrBlank() -> fromResult
            !fromClip.isNullOrBlank() && fromClip != src && fromClip != snap -> fromClip
            else -> null
        }
        if (out != null && applyTranslation(out, range)) {
            Toast.makeText(context, "번역문을 반영했어요", Toast.LENGTH_SHORT).show()
            translateRange = null
            translateSource = null
            clipboardAtLaunch = null
        }
        // 복사 없이 나오면 아무것도 안 함
    }

    val translateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val out = result.data?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        // RESULT_OK 가 아니어도 DeepL에서 복사만 하고 돌아온 경우가 많음
        tryApplyTranslation(out)
        // 반영 못했으면 range 유지 (아래에서 resume 시 클립보드 재시도)
        if (translateRange != null && out.isNullOrBlank()) {
            // 한 번 더 클립보드만 확인
            tryApplyTranslation(null)
        }
    }

    fun startTranslate(engine: TranslateEngine, src: String, start: Int, end: Int) {
        if (src.isBlank()) {
            Toast.makeText(context, "번역할 글자가 없어요", Toast.LENGTH_SHORT).show()
            return
        }
        val pm = context.packageManager
        fun matches(ri: android.content.pm.ResolveInfo): Boolean {
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString()
            return when (engine) {
                TranslateEngine.DEEPL ->
                    pkg.contains("deepl", true) || label.contains("deepl", true)
                TranslateEngine.GOOGLE ->
                    pkg.contains("google.android.apps.translate", true) ||
                        pkg.contains("google.translate", true) ||
                        (label.contains("Google", true) && label.contains("번역", true)) ||
                        (label.contains("Google", true) && label.contains("Translate", true)) ||
                        label.equals("Translate", true)
            }
        }
        val engineName = when (engine) {
            TranslateEngine.DEEPL -> "DeepL"
            TranslateEngine.GOOGLE -> "Google 번역"
        }
        try {
            translateRange = start to end
            translateSource = src
            clipboardAtLaunch = readClipboard() // 예전 복사본 스냅샷
            // 1순위: PROCESS_TEXT
            val pt = pm.queryIntentActivities(
                Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain"),
                PackageManager.MATCH_DEFAULT_ONLY
            ).firstOrNull { matches(it) }
            if (pt != null) {
                translateLauncher.launch(
                    Intent(Intent.ACTION_PROCESS_TEXT)
                        .setClassName(pt.activityInfo.packageName, pt.activityInfo.name)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_PROCESS_TEXT, src)
                        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
                )
                Toast.makeText(
                    context,
                    "번역 후 복사하거나 삽입하면 이 앱으로 돌아와 반영돼요",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            // 2순위: 공유(SEND) — 돌아와 클립보드로 반영
            val sd = pm.queryIntentActivities(
                Intent(Intent.ACTION_SEND).setType("text/plain"),
                PackageManager.MATCH_DEFAULT_ONLY
            ).firstOrNull { matches(it) }
            if (sd != null) {
                context.startActivity(
                    Intent(Intent.ACTION_SEND)
                        .setClassName(sd.activityInfo.packageName, sd.activityInfo.name)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, src)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                Toast.makeText(
                    context,
                    "번역문을 복사한 뒤 이 앱으로 돌아오면 자동으로 반영해요",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            translateRange = null
            translateSource = null
            clipboardAtLaunch = null
            Toast.makeText(
                context,
                "$engineName 앱을 찾지 못했어요. 설치되어 있는지 확인해 주세요",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            translateRange = null
            translateSource = null
            clipboardAtLaunch = null
            Toast.makeText(context, "$engineName 을(를) 열지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }

    // 최신 startTranslate 를 선택 메뉴 콜백에 연결 (Composable 재구성 후에도 최신 상태 사용)
    val translateHandler = rememberUpdatedState { engine: TranslateEngine, src: String, a: Int, b: Int ->
        startTranslate(engine, src, a, b)
    }

    // EditText 와 연결: 고쳤는지 알아채고, 스크롤바/선택 위치를 갱신하고, 화면이 사라질 때 글을 맡겨 둔다
    DisposableEffect(edit) {
        edit.onMetrics = { edit.readMetrics(metrics) }
        edit.onSelection = { s, e -> selStart = s; selEnd = e }
        edit.onTranslate = { engine, src, a, b -> translateHandler.value(engine, src, a, b) }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                // 파일을 채우는 중이거나 뒤로/앞으로를 적용하는 중에는 기록하지 않는다(큰 글을 복사하지 않도록 먼저 거른다)
                refs.recStart = -1
                if (refs.loading || refs.applying || s == null) return
                refs.recStart = start
                refs.recBefore = s.subSequence(start, start + count).toString()
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // 한 번에 2글자 이상 들어오면 붙여넣기(또는 단어 자동완성)로 본다
                if (!refs.loading && !refs.applying && count >= 2) refs.pendingPaste = true
                if (refs.recStart == start && s != null) {
                    vm.history.record(start, refs.recBefore, s.subSequence(start, start + count).toString())
                }
                refs.recStart = -1
                refs.recBefore = ""
            }
            override fun afterTextChanged(s: Editable?) {
                if (refs.loading) return
                vm.markEdited()
                textVersion++
                edit.post {
                    edit.readMetrics(metrics)
                    // 붙여넣은 글의 끝(커서)이 화면 가장자리거나 밖이면 그쪽으로 화면을 옮긴다
                    if (refs.pendingPaste) {
                        refs.pendingPaste = false
                        edit.revealOffset(edit.selectionEnd, 0.7f)
                    }
                }
            }
        }
        edit.addTextChangedListener(watcher)
        onDispose {
            edit.removeTextChangedListener(watcher)
            edit.onMetrics = null
            edit.onSelection = null
            edit.onTranslate = null
            vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
        }
    }

    // 파일을 새로 읽었거나 화면이 새로 만들어졌을 때 EditText 에 글을 채운다
    LaunchedEffect(vm.docVersion) {
        refs.loading = true
        // 글을 채우고 커서를 복원하는 동안, 안드로이드가 커서 쪽으로 화면을 끌고 가지 못하게 막는다
        edit.holdScrollPosition(true)
        edit.setText(vm.docText)
        refs.loading = false
        val len = edit.text.length
        edit.setSelection(vm.docSelStart.coerceIn(0, len), vm.docSelEnd.coerceIn(0, len))
        val y = vm.docScrollY
        edit.doOnLayout {
            edit.scrollToY(y)
            edit.readMetrics(metrics)
            // 이번 화면 그리기가 끝난 뒤에 막았던 것을 푼다
            edit.post { edit.post { edit.holdScrollPosition(false) } }
        }
    }

    // 안내 문구는 토스트로 한 번만 보여 준다
    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.message = null
        }
    }

    // 파일 관리자(다른 탐색기)에서 열기: Activity 가 URI 만 넘기므로
    // 여기서 현재 탭 EditText 를 stash 한 뒤 새 탭으로 연다. 다른 탭은 건드리지 않음.
    LaunchedEffect(vm.pendingOpenUri) {
        if (vm.pendingOpenUri != null) {
            vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
            vm.consumePendingOpen()
        }
    }

    val openLauncher = rememberLauncherForActivityResult(OpenDocumentRw()) { u ->
        if (u != null) scope.launch {
            // 현재 탭 상태 보존 후 새 탭으로 연다
            vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
            vm.open(u, newTab = true)
        }
    }
    // octet-stream 으로 만들어야 "이름.vtt" 뒤에 ".txt" 가 따라 붙지 않는다
    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { u ->
        if (u != null) scope.launch { vm.saveTo(u, true, edit.text.toString()) }
    }

    fun saveAs() {
        saveAsLauncher.launch(vm.name)
    }

    fun save() {
        val target = vm.uri
        if (target == null) {
            saveAs()
            return
        }
        scope.launch {
            // 읽기 전용으로 열린 파일처럼 바로 쓸 수 없으면 안내 문구 없이 "다른 이름으로 저장" 창을 연다
            if (vm.saveTo(target, false, edit.text.toString()) == SaveResult.DENIED) saveAs()
        }
    }

    fun guardDiscard(action: () -> Unit) {
        if (vm.dirty) pendingDiscard = action else action()
    }

    /** 뒤로(undo=true) / 앞으로(undo=false). 기록에 남은 변경 한 덩어리를 거꾸로/그대로 적용한다. */
    fun applyHistory(undo: Boolean) {
        if (vm.busy) return
        val op = (if (undo) vm.history.takeUndo() else vm.history.takeRedo()) ?: return
        val removeLen = if (undo) op.after.length else op.before.length
        val insert = if (undo) op.before else op.after
        val t = edit.text
        if (op.start < 0 || op.start + removeLen > t.length) {
            // 기록과 글이 어긋난 경우(생기면 안 된다): 잘못 고치지 않도록 기록을 비우고 멈춘다
            vm.history.clear()
            vm.message = "기록이 맞지 않아 되돌리기 기록을 지웠어요"
            return
        }
        BaseInputConnection.removeComposingSpans(t)   // 한글 등 조합 중이던 글자를 확정
        refs.applying = true
        try {
            t.replace(op.start, op.start + removeLen, insert)
        } finally {
            refs.applying = false
        }
        val caret = (op.start + insert.length).coerceIn(0, edit.text.length)
        edit.requestFocus()
        edit.setSelection(caret)
        edit.post { edit.revealOffset(caret) }
    }

    // 화면 단축키(Ctrl+Z 등)와 길게 누르기 메뉴도 같은 기록을 쓰게 연결
    DisposableEffect(edit) {
        edit.onUndo = { applyHistory(true) }
        edit.onRedo = { applyHistory(false) }
        onDispose {
            edit.onUndo = null
            edit.onRedo = null
        }
    }

    /** 파일에서 다시 읽는다. 보던 위치(커서/스크롤)는 최대한 유지한다. */
    fun reload() {
        val u = vm.uri ?: return
        scope.launch {
            vm.open(
                u,
                edit.selectionStart.coerceAtLeast(0),
                edit.selectionEnd.coerceAtLeast(0),
                edit.scrollY,
                newTab = false,
                forceReload = true
            )
        }
    }

    // 다른 앱에서 파일을 고치고 돌아왔는지 확인 + 번역 앱에서 복사 후 복귀 시 클립보드 반영
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            if (vm.checkExternalChange()) reloadDialog = true
        }
        // DeepL 등에서 복사만 하고 돌아온 경우: 선택 구간에 클립보드 반영
        if (translateRange != null) {
            tryApplyTranslation(null)
        }
    }

    // ---- 검색 -----------------------------------------------------------------

    // 결과 목록(칠하기/개수 표시용)은 글을 고친 뒤 잠깐 쉬었다가 다른 스레드에서 계산한다
    LaunchedEffect(searchOpen, query) {
        if (!searchOpen || query.isEmpty()) {
            found = NO_MATCHES
            return@LaunchedEffect
        }
        val q = query
        snapshotFlow { textVersion }.collectLatest {
            delay(200)
            val snap = edit.text.toString()
            val list = withContext(Dispatchers.Default) { findAll(snap, q) }
            found = Matches(list, q.length)
        }
    }

    // 화면에 보이는 부분의 결과만 칠한다 (스크롤/선택/결과가 바뀌면 잠깐 뒤에 다시)
    val hlNormal = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f).toArgb()
    val hlStrong = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f).toArgb()
    val hlColors by rememberUpdatedState(hlNormal to hlStrong)
    LaunchedEffect(edit) {
        snapshotFlow {
            HlKey(found, min(selStart, selEnd), max(selStart, selEnd), metrics.scrollY)
        }.collectLatest { k ->
            delay(80)
            applyHighlights(edit, refs.spans, k.found, k.selStart, k.selEnd, hlColors.first, hlColors.second)
        }
    }

    // 지금 선택된 부분이 검색 결과 중 몇 번째인지
    val curIdx by remember {
        derivedStateOf {
            val f = found
            val lo = min(selStart, selEnd)
            val hi = max(selStart, selEnd)
            if (f.starts.isNotEmpty() && hi - lo == f.len) {
                val k = lowerBound(f.starts, lo)
                if (k < f.starts.size && f.starts[k] == lo) k else -1
            } else -1
        }
    }

    fun goTo(start: Int, len: Int) {
        val n = edit.text.length
        edit.setSelection(start.coerceIn(0, n), (start + len).coerceIn(0, n))
        edit.revealOffset(start, 0.35f)
    }

    fun step(forward: Boolean) {
        if (query.isEmpty()) return
        val t = edit.text.toString()
        val lo = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
        val hi = max(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
        var i = when {
            forward -> t.indexOf(query, hi, ignoreCase = true)
            lo > 0 -> t.lastIndexOf(query, lo - 1, ignoreCase = true)
            else -> -1
        }
        if (i < 0) {
            i = if (forward) t.indexOf(query, 0, ignoreCase = true)
            else t.lastIndexOf(query, t.length, ignoreCase = true)
        }
        if (i >= 0) goTo(i, query.length)
    }

    fun onQueryChange(v: TextFieldValue) {
        searchValue = v
        refs.jumpJob?.cancel()
        val q = v.text
        if (q.isEmpty()) return
        // 입력이 멈추면 현재 위치 이후의 첫 결과로 이동
        refs.jumpJob = scope.launch {
            delay(150)
            val snap = edit.text.toString()
            val from = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
            val i = withContext(Dispatchers.Default) {
                val k = snap.indexOf(q, from, ignoreCase = true)
                if (k >= 0) k else snap.indexOf(q, 0, ignoreCase = true)
            }
            if (i >= 0) goTo(i, q.length)
        }
    }

    /** 지금 선택된 게 검색 결과면 바꾸고 다음 결과로, 아니면 다음 결과로 이동만 한다 */
    fun replaceOne() {
        if (vm.busy || query.isEmpty()) return
        val lo = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
        val hi = max(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
        val onMatch = hi - lo == query.length &&
            edit.text.subSequence(lo, hi).toString().equals(query, ignoreCase = true)
        if (!onMatch) {
            step(true)
            return
        }
        val repl = replaceValue.text
        vm.history.breakMerge()          // 연속으로 눌러도 바꾼 곳마다 한 칸씩
        edit.text.replace(lo, hi, repl)
        vm.history.breakMerge()
        val after = lo + repl.length
        val t = edit.text.toString()
        var i = t.indexOf(query, after, ignoreCase = true)
        if (i < 0) i = t.indexOf(query, 0, ignoreCase = true)
        if (i >= 0) goTo(i, query.length) else edit.setSelection(after.coerceAtMost(t.length))
    }

    fun requestReplaceAll() {
        if (vm.busy || query.isEmpty()) return
        val q = query
        scope.launch {
            val snap = edit.text.toString()
            val n = withContext(Dispatchers.Default) { countAll(snap, q) }
            if (n == 0) vm.message = "바꿀 글자가 없어요" else pendingReplaceAll = n
        }
    }

    fun doReplaceAll() {
        val q = query
        val r = replaceValue.text
        scope.launch {
            val snap = edit.text.toString()
            val ver = textVersion
            val (nt, n) = withContext(Dispatchers.Default) { replaceAllText(snap, q, r) }
            if (n == 0) {
                vm.message = "바꿀 글자가 없어요"
                return@launch
            }
            if (ver != textVersion) {
                vm.message = "바꾸는 동안 글이 바뀌어 취소했어요"
                return@launch
            }
            val sy = edit.scrollY
            val sel = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
            refs.loading = true
            edit.setText(nt)
            refs.loading = false
            vm.history.record(0, snap, nt, merge = false)   // 모두 바꾸기 전체가 한 칸 (되돌리기 가능)
            edit.setSelection(sel.coerceAtMost(nt.length))
            vm.markEdited()
            textVersion++
            edit.doOnLayout { edit.scrollToY(sy) }
            vm.message = "${n}곳을 바꿨어요"
        }
    }

    /** 기호로 줄 지우기: 새 글로 통째로 바꾸고, 한 번에 되돌릴 수 있게 기록 */
    fun applyLineRemoval(nt: String, n: Int) {
        val snap = edit.text.toString()
        if (nt == snap) return
        val sy = edit.scrollY
        val sel = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
        refs.loading = true
        edit.setText(nt)
        refs.loading = false
        vm.history.record(0, snap, nt, merge = false)
        edit.setSelection(sel.coerceAtMost(nt.length))
        vm.markEdited()
        textVersion++
        edit.doOnLayout { edit.scrollToY(sy) }
        vm.message = "${n}줄을 지웠어요"
    }

    fun openSearch() {
        val lo = min(edit.selectionStart, edit.selectionEnd)
        val hi = max(edit.selectionStart, edit.selectionEnd)
        if (hi - lo in 1..100) {
            val sub = edit.text.subSequence(lo, hi).toString()
            if ('\n' !in sub) searchValue = TextFieldValue(sub, TextRange(sub.length))
        } else if (searchValue.text.isNotEmpty()) {
            searchValue = searchValue.copy(selection = TextRange(0, searchValue.text.length))
        }
        searchOpen = true
    }

    fun closeSearch() {
        searchOpen = false
    }

    LaunchedEffect(searchOpen) {
        if (searchOpen) searchFocus.requestFocus()
    }

    val countLabel = when {
        query.isEmpty() -> ""
        found.starts.isEmpty() -> "결과 없음"
        else -> {
            val total = if (found.starts.size >= MAX_MATCHES) "$MAX_MATCHES+" else "${found.starts.size}"
            if (curIdx >= 0) "${curIdx + 1}/$total" else "${total}개"
        }
    }

    // 슬라이드 메뉴가 열려 있으면 뒤로가기로 닫기 (메뉴 항목을 강제 클릭하지 않아도 됨)
    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = searchOpen) { closeSearch() }
    BackHandler(enabled = vm.dirty) { pendingDiscard = onExit }

    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val accentColor = MaterialTheme.colorScheme.primary.toArgb()

    fun pasteFromClipboard() {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val paste = clip.getItemAt(0).coerceToText(context)?.toString() ?: return
            val start = edit.selectionStart.coerceAtMost(edit.selectionEnd).coerceAtLeast(0)
            val endSel = edit.selectionStart.coerceAtLeast(edit.selectionEnd).coerceAtMost(edit.text.length)
            refs.applying = false
            refs.pendingPaste = true
            edit.text.replace(start, endSel, paste)
            val caret = (start + paste.length).coerceIn(0, edit.text.length)
            edit.setSelection(caret)
            edit.requestFocus()
        } catch (_: Exception) { }
    }

    fun shareText() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, edit.text.toString())
            putExtra(Intent.EXTRA_TITLE, vm.name)
        }
        context.startActivity(Intent.createChooser(send, "공유"))
    }

    fun newFile() {
        guardDiscard {
            vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
            // 현재가 비어 있으면 그대로, 아니면 새 탭
            val empty = vm.uri == null && !vm.dirty && edit.text.isEmpty()
            if (empty) {
                // already blank
            } else {
                vm.newBlankTab()
            }
        }
    }

    fun closeCurrentTab() {
        val idx = vm.activeIdx
        vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
        vm.closeTab(idx)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = false,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
                Text(
                    "메뉴",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp)
                )
                Divider()
                NavigationDrawerItem(
                    icon = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                    label = { Text("내부 저장소") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        openLauncher.launch(arrayOf("*/*"))
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Outlined.History, contentDescription = null) },
                    label = { Text("최근 파일") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        // SAF 최근 문서로 열기 (시스템 파일 선택기)
                        openLauncher.launch(arrayOf("*/*"))
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text("설정") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        settingsOpen = true
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Outlined.ExitToApp, contentDescription = null) },
                    label = { Text("종료") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        if (vm.dirty) pendingDiscard = onExit else onExit()
                    }
                )
            }
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = (if (vm.dirty || vm.externalChange) "* " else "") + vm.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Outlined.Menu, contentDescription = "메뉴")
                        }
                    },
                    actions = {
                        // + 파일 메뉴
                        Box {
                            IconButton(onClick = { fileMenuOpen = true }) {
                                Icon(Icons.Outlined.Add, contentDescription = "파일")
                            }
                            DropdownMenu(expanded = fileMenuOpen, onDismissRequest = { fileMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("새로 만들기") },
                                    onClick = { fileMenuOpen = false; newFile() }
                                )
                                DropdownMenuItem(
                                    text = { Text("열기") },
                                    onClick = {
                                        fileMenuOpen = false
                                        openLauncher.launch(arrayOf("*/*"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("저장") },
                                    onClick = { fileMenuOpen = false; save() }
                                )
                                DropdownMenuItem(
                                    text = { Text("다른 이름으로 저장") },
                                    onClick = { fileMenuOpen = false; saveAs() }
                                )
                                DropdownMenuItem(
                                    text = { Text("다시 로드") },
                                    enabled = vm.uri != null && !vm.busy,
                                    onClick = { fileMenuOpen = false; reloadDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("닫기") },
                                    onClick = { fileMenuOpen = false; closeCurrentTab() }
                                )
                            }
                        }
                        // 연필 편집 메뉴
                        Box {
                            IconButton(onClick = { editMenuOpen = true }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "편집")
                            }
                            DropdownMenu(expanded = editMenuOpen, onDismissRequest = { editMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("되돌리기") },
                                    enabled = vm.history.canUndo,
                                    onClick = { editMenuOpen = false; applyHistory(true) }
                                )
                                DropdownMenuItem(
                                    text = { Text("다시 하기") },
                                    enabled = vm.history.canRedo,
                                    onClick = { editMenuOpen = false; applyHistory(false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("전체 선택") },
                                    onClick = {
                                        editMenuOpen = false
                                        edit.requestFocus()
                                        edit.selectAll()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("부분 선택 (줄 번호)") },
                                    onClick = {
                                        editMenuOpen = false
                                        lineSelectOpen = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("기호로 줄 지우기") },
                                    onClick = {
                                        editMenuOpen = false
                                        lineRemoveOpen = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("규칙으로 치환") },
                                    onClick = {
                                        editMenuOpen = false
                                        applyRulesOpen = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("붙여넣기") },
                                    onClick = { editMenuOpen = false; pasteFromClipboard() }
                                )
                            }
                        }
                        // 점 3개 더보기
                        Box {
                            IconButton(onClick = { moreMenuOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "더보기")
                            }
                            DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("검색") },
                                    onClick = {
                                        moreMenuOpen = false
                                        if (searchOpen) closeSearch() else openSearch()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("공유") },
                                    onClick = { moreMenuOpen = false; shareText() }
                                )
                                DropdownMenuItem(
                                    text = { Text("줄 번호로 이동") },
                                    onClick = { moreMenuOpen = false; lineSelectOpen = true }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("워드 랩", modifier = Modifier.weight(1f))
                                            Checkbox(
                                                checked = wordWrap,
                                                onCheckedChange = null
                                            )
                                        }
                                    },
                                    onClick = {
                                        wordWrap = !wordWrap
                                        prefs.wordWrap = wordWrap
                                        // 메뉴는 유지하지 않고 닫아 상태 반영
                                        moreMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                BottomBar(
                    canUndo = vm.history.canUndo,
                    canRedo = vm.history.canRedo,
                    canPrevTab = vm.activeIdx > 0,
                    canNextTab = vm.activeIdx < vm.tabs.lastIndex,
                    searchOpen = searchOpen,
                    onOpen = { openLauncher.launch(arrayOf("*/*")) },
                    onPaste = { pasteFromClipboard() },
                    onUndo = { applyHistory(true) },
                    onRedo = { applyHistory(false) },
                    onSearch = { if (searchOpen) closeSearch() else openSearch() },
                    onPrevTab = {
                        vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
                        vm.moveActiveTab(-1)
                    },
                    onNextTab = {
                        vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
                        vm.moveActiveTab(1)
                    },
                    onSave = { save() },
                    onCloseTab = { closeCurrentTab() }
                )
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                // 탭이 2개 이상일 때만 표시
                if (vm.tabs.size >= 2) {
                    TabStrip(
                        tabs = vm.tabs,
                        activeIdx = vm.activeIdx,
                        epoch = vm.tabsEpoch,
                        onSelect = { i ->
                            if (i == vm.activeIdx) return@TabStrip
                            vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
                            vm.selectTab(i)
                        },
                        onClose = { i ->
                            val wasActive = i == vm.activeIdx
                            if (wasActive) {
                                vm.stash(edit.text.toString(), edit.selectionStart, edit.selectionEnd, edit.scrollY)
                            }
                            vm.closeTab(i)
                        }
                    )
                }
                if (searchOpen) {
                    SearchBar(
                        value = searchValue,
                        onValueChange = ::onQueryChange,
                        countLabel = countLabel,
                        onPrev = { step(false) },
                        onNext = { step(true) },
                        onClose = { closeSearch() },
                        focus = searchFocus,
                        replaceOpen = replaceOpen,
                        onToggleReplace = { replaceOpen = !replaceOpen },
                        replaceValue = replaceValue,
                        onReplaceChange = { replaceValue = it },
                        canReplace = query.isNotEmpty() && !vm.busy,
                        onReplaceOne = { replaceOne() },
                        onReplaceAll = { requestReplaceAll() }
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { trackPx = it.height.toFloat() }
                ) {
                    AndroidView(
                        factory = {
                            // Compose 가 주는 크기에 맞춰 내부 스크롤 되도록 MATCH_PARENT 고정
                            if (edit.layoutParams == null ||
                                edit.layoutParams.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT ||
                                edit.layoutParams.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            ) {
                                edit.layoutParams = android.view.ViewGroup.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                            edit
                        },
                        update = { v ->
                            v.isEnabled = !vm.busy
                            v.setTextColor(textColor)
                            v.applyAccent(accentColor)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    VerticalScrollbar(metrics, trackPx) { y -> edit.scrollToY(y) }
                }
            }
        }
    }



    if (lineSelectOpen) {
        AlertDialog(
            onDismissRequest = { lineSelectOpen = false },
            title = { Text("줄 번호로 선택") },
            text = {
                Column {
                    Text("시작 줄과 끝 줄을 입력하면 그 구간이 선택돼요.", fontSize = 13.sp)
                    BasicTextField(
                        value = lineStartStr,
                        onValueChange = { lineStartStr = it.filter { c -> c.isDigit() }.take(8) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                        decorationBox = { inner ->
                            if (lineStartStr.isEmpty()) Text("시작 줄", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        }
                    )
                    BasicTextField(
                        value = lineEndStr,
                        onValueChange = { lineEndStr = it.filter { c -> c.isDigit() }.take(8) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                        decorationBox = { inner ->
                            if (lineEndStr.isEmpty()) Text("끝 줄", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val a = lineStartStr.toIntOrNull() ?: 1
                    val b = lineEndStr.toIntOrNull() ?: a
                    lineSelectOpen = false
                    edit.selectLineRange(a, b)
                }) { Text("선택") }
            },
            dismissButton = {
                TextButton(onClick = { lineSelectOpen = false }) { Text("취소") }
            }
        )
    }

    if (lineRemoveOpen) {
        LineRemoveDialog(
            getText = { edit.text.toString() },
            onDismiss = { lineRemoveOpen = false },
            onApply = { nt, n ->
                lineRemoveOpen = false
                applyLineRemoval(nt, n)
            },
            onMessage = { vm.message = it }
        )
    }

    if (applyRulesOpen) {
        ApplyRulesDialog(
            vm = vm,
            getText = { edit.text.toString() },
            fileName = vm.name,
            onApplied = { nt, n ->
                applyRulesOpen = false
                val snap = edit.text.toString()
                if (nt != snap) {
                    val sy = edit.scrollY
                    val sel = min(edit.selectionStart, edit.selectionEnd).coerceAtLeast(0)
                    refs.loading = true
                    edit.setText(nt)
                    refs.loading = false
                    vm.history.record(0, snap, nt, merge = false)
                    edit.setSelection(sel.coerceAtMost(nt.length))
                    vm.markEdited()
                    textVersion++
                    edit.doOnLayout { edit.scrollToY(sy) }
                }
                vm.message = if (n > 0) "${n}개 본문 줄을 치환했어요" else "바뀐 줄이 없어요"
            },
            onDismiss = { applyRulesOpen = false }
        )
    }
    if (rulesManageOpen) {
        RulesManageDialog(
            vm = vm,
            onDismiss = { rulesManageOpen = false }
        )
    }

    pendingReplaceAll?.let { n ->
        AlertDialog(
            onDismissRequest = { pendingReplaceAll = null },
            title = { Text("모두 바꾸기") },
            text = { Text("\"$query\" → \"${replaceValue.text}\"\n${n}곳을 바꿀까요? (저장하기 전까지는 파일에 반영되지 않아요)") },
            confirmButton = {
                TextButton(onClick = {
                    pendingReplaceAll = null
                    doReplaceAll()
                }) { Text("바꾸기") }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplaceAll = null }) { Text("취소") }
            }
        )
    }

    if (settingsOpen) {
        val co = vm.cleanOptions
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("설정") },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    SettingsRow(
                        title = "워드 랩",
                        subtitle = "화면 너비에 맞춰 자동 줄바꿈",
                        checked = wordWrap,
                        onToggle = {
                            wordWrap = it
                            prefs.wordWrap = it
                        }
                    )
                    SettingsRow(
                        title = "자동 들여쓰기",
                        subtitle = "새 줄에서 이전 들여쓰기 유지",
                        checked = autoIndent,
                        onToggle = {
                            autoIndent = it
                            prefs.autoIndent = it
                        }
                    )
                    SettingsRow(
                        title = "세션 재개",
                        subtitle = "다음 실행 시 열린 파일 다시 열기",
                        checked = sessionResume,
                        onToggle = {
                            sessionResume = it
                            prefs.sessionResume = it
                        }
                    )
                    SettingsRow(
                        title = "줄 번호",
                        subtitle = "편집기 왼쪽에 줄 번호 표시",
                        checked = showLineNumbers,
                        onToggle = {
                            showLineNumbers = it
                            prefs.showLineNumbers = it
                        }
                    )

                    Text(
                        "규칙 치환 옵션",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                    )
                    SettingsRow(
                        title = "조사 보정",
                        subtitle = "치환 뒤 조사(이/가, 을/를 등)를 받침에 맞게",
                        checked = co.fixJosa,
                        onToggle = { vm.updateCleanOptions(co.copy(fixJosa = it)) }
                    )
                    SettingsRow(
                        title = "글자 반복 압축",
                        subtitle = "ㅋㅋㅋㅋ → ㅋㅋ",
                        checked = co.compressChars,
                        onToggle = { vm.updateCleanOptions(co.copy(compressChars = it)) }
                    )
                    SettingsRow(
                        title = "단어 반복 압축",
                        subtitle = "같은 단어가 연속되면 줄임",
                        checked = co.compressWords,
                        onToggle = { vm.updateCleanOptions(co.copy(compressWords = it)) }
                    )
                    SettingsRow(
                        title = "유니코드 정규화(NFC)",
                        subtitle = "분리된 한글 자모 등을 합침",
                        checked = co.normalize,
                        onToggle = { vm.updateCleanOptions(co.copy(normalize = it)) }
                    )

                    Text(
                        "치환 규칙",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                    )
                    Text(
                        "규칙 목록·제외 단어 불러오기/내보내기는 여기서 관리합니다.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            settingsOpen = false
                            rulesManageOpen = true
                        },
                        modifier = Modifier.padding(top = 4.dp)
                    ) { Text("치환 규칙 관리") }
                }
            },
            confirmButton = {
                TextButton(onClick = { settingsOpen = false }) { Text("닫기") }
            }
        )
    }


    if (reloadDialog) {
        AlertDialog(
            onDismissRequest = { reloadDialog = false },
            title = { Text(if (vm.externalChange) "다른 앱에서 파일이 수정됐어요" else "파일 새로고침") },
            text = {
                Text(
                    buildString {
                        append(if (vm.externalChange) "변경된 내용을 다시 불러올까요?" else "파일에서 다시 불러올까요?")
                        if (vm.dirty) append("\n저장하지 않은 수정 내용은 사라져요.")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { reloadDialog = false; reload() }) { Text("불러오기") }
            },
            dismissButton = {
                TextButton(onClick = { reloadDialog = false }) { Text("나중에") }
            }
        )
    }

    pendingDiscard?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingDiscard = null },
            title = { Text("저장하지 않은 변경 사항") },
            text = { Text("저장하지 않고 계속하면 수정한 내용이 사라져요.") },
            confirmButton = {
                TextButton(onClick = { pendingDiscard = null; action() }) { Text("버리고 계속") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDiscard = null }) { Text("취소") }
            }
        )
    }
}

/** 하단 도구줄: 뒤로 / 앞으로 / 새로고침 / 검색 / 전체 선택 / 저장 / 다른 이름으로 저장 */
@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Checkbox(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun BottomBar(
    canUndo: Boolean,
    canRedo: Boolean,
    canPrevTab: Boolean,
    canNextTab: Boolean,
    searchOpen: Boolean,
    onOpen: () -> Unit,
    onPaste: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSearch: () -> Unit,
    onPrevTab: () -> Unit,
    onNextTab: () -> Unit,
    onSave: () -> Unit,
    onCloseTab: () -> Unit
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.navigationBarsPadding().fillMaxWidth().height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarButton(Icons.Outlined.FolderOpen, "불러오기", onClick = onOpen)
            BarButton(Icons.Outlined.ContentPaste, "붙여넣기", onClick = onPaste)
            BarButton(Icons.Outlined.Undo, "이전으로", enabled = canUndo, onClick = onUndo)
            BarButton(Icons.Outlined.Redo, "앞으로", enabled = canRedo, onClick = onRedo)
            BarButton(Icons.Outlined.Search, "찾기", accent = searchOpen, onClick = onSearch)
            BarButton(Icons.Outlined.ChevronLeft, "좌 탭 이동", enabled = canPrevTab, onClick = onPrevTab)
            BarButton(Icons.Outlined.ChevronRight, "우 탭 이동", enabled = canNextTab, onClick = onNextTab)
            BarButton(Icons.Outlined.Save, "저장하기", onClick = onSave)
            BarButton(Icons.Outlined.Close, "현재 탭 삭제", onClick = onCloseTab)
        }
    }
}

@Composable
private fun RowScope.BarButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(
                icon,
                contentDescription = description,
                // 꺼진 버튼은 IconButton 이 LocalContentColor 를 흐리게 해 준다
                tint = if (accent && enabled) MaterialTheme.colorScheme.primary else LocalContentColor.current
            )
        }
    }
}

@Composable
private fun SearchBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    countLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    focus: FocusRequester,
    replaceOpen: Boolean,
    onToggleReplace: () -> Unit,
    replaceValue: TextFieldValue,
    onReplaceChange: (TextFieldValue) -> Unit,
    canReplace: Boolean,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit
) {
    val fieldStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleReplace, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Outlined.FindReplace,
                        contentDescription = "바꾸기 열기/닫기",
                        tint = if (replaceOpen) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.text.isEmpty()) {
                        Text("검색", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp)
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = fieldStyle,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onNext() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    )
                }
                if (countLabel.isNotEmpty()) {
                    Text(
                        countLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
                IconButton(onClick = onPrev, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "이전 결과")
                }
                IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "다음 결과")
                }
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "검색 닫기")
                }
            }
            if (replaceOpen) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(start = 48.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                        if (replaceValue.text.isEmpty()) {
                            Text(
                                "바꿀 내용 (비우면 삭제)",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 16.sp
                            )
                        }
                        BasicTextField(
                            value = replaceValue,
                            onValueChange = onReplaceChange,
                            singleLine = true,
                            textStyle = fieldStyle,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TextButton(onClick = onReplaceOne, enabled = canReplace) { Text("바꾸기") }
                    TextButton(onClick = onReplaceAll, enabled = canReplace) { Text("모두 바꾸기") }
                }
            }
        }
    }
}

/**
 * 오른쪽 가장자리 스크롤바. 문서가 화면보다 길 때만 나타난다.
 * 평소엔 흐리게, 스크롤하거나 잡고 끄는 동안엔 진하게 보인다. 막대를 잡고 끌면 빠르게 이동할 수 있다.
 */
@Composable
private fun BoxScope.VerticalScrollbar(m: ScrollMetrics, trackPx: Float, onScrollTo: (Int) -> Unit) {
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    var recentlyScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(m) {
        snapshotFlow { m.scrollY }.collectLatest {
            recentlyScrolled = true
            delay(1200)
            recentlyScrolled = false
        }
    }
    val active = dragging || recentlyScrolled
    val alpha by animateFloatAsState(if (active) 0.8f else 0.3f, label = "scrollbarAlpha")
    val barWidth by animateDpAsState(if (dragging) 10.dp else 5.dp, label = "scrollbarWidth")

    val maxScroll = m.maxScroll
    val minThumb = with(density) { 48.dp.toPx() }
    val thumbH = if (trackPx > 0f) {
        (trackPx * trackPx / (trackPx + maxScroll)).coerceIn(min(minThumb, trackPx), trackPx)
    } else 0f
    val track = trackPx - thumbH
    val maxNow by rememberUpdatedState(maxScroll)
    val trackNow by rememberUpdatedState(track)
    val scrollTo by rememberUpdatedState(onScrollTo)

    if (maxScroll <= 0 || trackPx <= 0f) return

    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset {
                val y = if (maxNow > 0) trackNow * m.scrollY / maxNow else 0f
                IntOffset(0, y.roundToInt())
            }
            .width(24.dp)
            .height(with(density) { thumbH.toDp() })
            .pointerInput(Unit) {
                var startScroll = 0
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        dragging = true
                        startScroll = m.scrollY
                        total = 0f
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false }
                ) { change, dy ->
                    change.consume()
                    total += dy
                    if (trackNow > 0f) scrollTo((startScroll + total * maxNow / trackNow).roundToInt())
                }
            },
        contentAlignment = Alignment.CenterEnd
    ) {
        Box(
            Modifier
                .padding(end = 2.dp)
                .width(barWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
        )
    }
}


@Composable
private fun TabStrip(
    tabs: List<EditorTab>,
    activeIdx: Int,
    epoch: Int,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit
) {
    // epoch 로 리컴포즈 유도
    @Suppress("UNUSED_EXPRESSION")
    epoch
    if (tabs.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEachIndexed { i, tab ->
            val active = i == activeIdx
            Row(
                Modifier
                    .padding(horizontal = 2.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface
                    )
                    .clickable { onSelect(i) }
                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (if (tab.dirty) "* " else "") + tab.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(140.dp)
                )
                IconButton(
                    onClick = { onClose(i) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = "탭 닫기",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
