package com.ss2ux.notepad

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.CRC32

enum class SaveResult { OK, DENIED, FAILED }

/** 탭 하나(파일 하나)의 상태 */
class EditorTab(val id: String = UUID.randomUUID().toString()) {
    var uri: Uri? = null
    var name: String = EditorVm.UNTITLED
    var dirty: Boolean = false
    var externalChange: Boolean = false
    var docText: String = ""
    var docSelStart: Int = 0
    var docSelEnd: Int = 0
    var docScrollY: Int = 0
    var docVersion: Int = 0
    val history = EditHistory()
    var editSeq: Int = 0
    var diskSig: Long = 0L
    var charset: Charset = Charsets.UTF_8
    var bom: Boolean = false
    var eol: Eol = Eol.LF
}

/**
 * 여러 탭을 들고, 활성 탭의 필드를 화면이 쓰던 이름(uri, name, dirty…)으로 노출한다.
 * 찾기/바꾸기 문구는 화면에 두어 탭을 바꿔도 유지된다.
 */
class EditorVm(app: Application) : AndroidViewModel(app) {

    private val tabList = mutableListOf(EditorTab())
    /** 탭 목록이 바뀌면 화면이 다시 그리도록 버전 */
    var tabsEpoch by mutableIntStateOf(0)
        private set
    var activeIdx by mutableIntStateOf(0)
        private set

    val tabs: List<EditorTab> get() = tabList
    private fun cur() = tabList[activeIdx.coerceIn(0, tabList.lastIndex)]

    var uri by mutableStateOf<Uri?>(null)
        private set
    var name by mutableStateOf(UNTITLED)
        private set
    var dirty by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var externalChange by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var docText: String = ""
        private set
    var docSelStart = 0
        private set
    var docSelEnd = 0
        private set
    var docScrollY = 0
        private set
    var docVersion by mutableIntStateOf(0)
        private set

    val history: EditHistory get() = cur().history

    // ---- 치환 규칙 (자막다듬기와 같은 엔진) ---------------------------------
    private val ruleStore = RuleStore(app)
    private val prefs = Prefs(app)
    private val loadedRules = ruleStore.load()
    private val dedupedRules = RuleStore.dedupe(loadedRules)
    var rules by mutableStateOf(dedupedRules)
        private set
    var ruleTabs by mutableStateOf(
        (prefs.ruleTabs + dedupedRules.map { it.tab }.filter { it.isNotEmpty() }).distinct()
    )
        private set
    var ruleSort by mutableStateOf(prefs.ruleSort)
        private set
    var cleanOptions by mutableStateOf(prefs.loadCleanOptions())
        private set
    private var nextRuleId = (dedupedRules.maxOfOrNull { it.id } ?: 0L) + 1L

    init {
        if (dedupedRules.size != loadedRules.size) {
            viewModelScope.launch(Dispatchers.IO) { ruleStore.save(dedupedRules) }
        }
    }

    private fun persistRules() {
        val snapshot = rules
        viewModelScope.launch(Dispatchers.IO) { ruleStore.save(snapshot) }
    }

    fun updateCleanOptions(o: CleanOptions) {
        cleanOptions = o
        prefs.saveCleanOptions(o)
    }

    fun changeRuleSort(i: Int) {
        ruleSort = i.coerceIn(0, 2)
        prefs.ruleSort = ruleSort
    }

    fun addRuleTab(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || n in ruleTabs) return false
        ruleTabs = ruleTabs + n
        prefs.ruleTabs = ruleTabs
        return true
    }

    fun removeRuleTab(name: String) {
        ruleTabs = ruleTabs.filter { it != name }
        prefs.ruleTabs = ruleTabs
        // 해당 탭을 쓰던 규칙은 탭 없음으로
        val changed = rules.map { if (it.tab == name) it.copy(tab = "") else it }
        if (changed != rules) {
            rules = changed
            persistRules()
        }
    }

    fun addRule(
        find: String,
        replace: String,
        regex: Boolean,
        speech: Speech,
        polish: Boolean,
        tab: String
    ) {
        val f = find
        if (f.isEmpty()) return
        if (rules.any { RuleStore.sameRule(it, f, replace, regex, speech) }) return
        val r = Rule(nextRuleId++, f, replace, regex, true, speech, polish, tab.trim())
        rules = rules + r
        if (r.tab.isNotEmpty() && r.tab !in ruleTabs) {
            ruleTabs = ruleTabs + r.tab
            prefs.ruleTabs = ruleTabs
        }
        persistRules()
    }

    fun updateRule(r: Rule) {
        rules = rules.map { if (it.id == r.id) r else it }
        if (r.tab.isNotEmpty() && r.tab !in ruleTabs) {
            ruleTabs = ruleTabs + r.tab
            prefs.ruleTabs = ruleTabs
        }
        persistRules()
    }

    fun deleteRule(r: Rule) {
        rules = rules.filter { it.id != r.id }
        persistRules()
    }

    fun sortedRules(list: List<Rule> = rules): List<Rule> = when (ruleSort) {
        1 -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.find })
        2 -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.replace })
        else -> list
    }

    /**
     * 현재 문서에 규칙을 적용한다.
     * 자막(srt/vtt/lrc)이면 타임스탬프·번호·헤더 줄은 건드리지 않고 본문만 치환한다.
     * @return Pair(새 텍스트, 바뀐 본문 줄 수)
     */
    fun applyRulesToText(text: String, fileName: String, options: CleanOptions = cleanOptions): Pair<String, Int> {
        val active = rules.filter {
            it.enabled && !it.polish && (it.speech == Speech.ALL || it.speech == options.speech)
        }
        if (active.isEmpty()) return text to 0
        val doc = Doc.parse(fileName.ifBlank { name }, text)
        val cleaner = Cleaner(active, options)
        val commonCleaner = if (options.speech == Speech.ALL) cleaner
        else Cleaner(active.filter { it.speech == Speech.ALL }, options)
        val monologue = Regex("""\.\.|…""")
        val bodies = ArrayList<String>(doc.lines.size)
        var changed = 0
        for (ln in doc.lines) {
            if (!ln.editable) {
                bodies.add(ln.body)
            } else {
                val after = (if (monologue.containsMatchIn(ln.body)) commonCleaner else cleaner).clean(ln.body)
                bodies.add(after)
                if (after != ln.body) changed++
            }
        }
        return doc.render(bodies) to changed
    }

    fun importRulesFromTsv(text: String): Int {
        val incoming = RuleStore.fromTsv(text, nextRuleId)
        if (incoming.isEmpty()) return 0
        nextRuleId = (incoming.maxOfOrNull { it.id } ?: nextRuleId) + 1
        val merged = RuleStore.dedupe(rules + incoming)
        val added = merged.size - rules.size
        rules = merged
        val tabs = (ruleTabs + incoming.map { it.tab }.filter { it.isNotEmpty() }).distinct()
        if (tabs != ruleTabs) {
            ruleTabs = tabs
            prefs.ruleTabs = tabs
        }
        persistRules()
        return added
    }

    fun exportRulesTsv(regexOnly: Boolean = false): String {
        val list = if (regexOnly) rules.filter { it.regex } else rules
        return RuleStore.toTsv(list)
    }

    /** 제외 단어 파일: 한 줄에 하나. # 주석·빈 줄 무시. 쉼표로도 나눔. 자막다듬기와 동일 형식. */
    fun exportProtectText(list: List<String> = cleanOptions.protect): String =
        list.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

    fun parseProtectText(text: String): List<String> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .flatMap { line -> line.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
            .distinct()
            .toList()

    /**
     * 제외 단어 가져오기.
     * @param merge true 이면 기존 목록에 합침, false 이면 파일 내용으로 교체
     * @return 결과 목록 크기 (메시징용)
     */
    fun importProtect(text: String, merge: Boolean = true): Int {
        val incoming = parseProtectText(text)
        if (incoming.isEmpty()) return 0
        val next = if (merge) (cleanOptions.protect + incoming).distinct() else incoming
        updateCleanOptions(cleanOptions.copy(protect = next))
        return next.size
    }

    private var saving = false
    private val resolver get() = getApplication<Application>().contentResolver

    private fun publishFrom(t: EditorTab) {
        uri = t.uri
        name = t.name
        dirty = t.dirty
        externalChange = t.externalChange
        docText = t.docText
        docSelStart = t.docSelStart
        docSelEnd = t.docSelEnd
        docScrollY = t.docScrollY
    }

    /** EditText 본문을 다시 채워야 할 때마다 전역으로 증가 (탭별 버전 충돌 방지) */
    private fun bumpDocVersion(t: EditorTab) {
        t.docVersion++
        docVersion++
    }

    private fun takePersistable(u: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(u, flags)
        } catch (_: Exception) { }
    }

    fun markEdited() {
        val t = cur()
        t.editSeq++
        if (!t.dirty) {
            t.dirty = true
            dirty = true
        }
    }

    fun stash(text: String, selStart: Int, selEnd: Int, scrollY: Int) {
        val t = cur()
        t.docText = text
        t.docSelStart = selStart
        t.docSelEnd = selEnd
        t.docScrollY = scrollY
        docText = text
        docSelStart = selStart
        docSelEnd = selEnd
        docScrollY = scrollY
    }

    /** 다른 탭으로 전환. 호출 전에 화면이 stash 해 두는 것이 좋다 */
    fun selectTab(index: Int) {
        if (index !in tabList.indices || index == activeIdx) return
        activeIdx = index
        val t = cur()
        publishFrom(t)
        bumpDocVersion(t)
        tabsEpoch++
    }

    fun closeTab(index: Int) {
        if (tabList.size <= 1) {
            // 마지막 탭은 비우기
            val t = tabList[0]
            t.uri = null
            t.name = UNTITLED
            t.dirty = false
            t.externalChange = false
            t.docText = ""
            t.docSelStart = 0
            t.docSelEnd = 0
            t.docScrollY = 0
            t.history.clear()
            t.editSeq++
            activeIdx = 0
            publishFrom(t)
            bumpDocVersion(t)
            tabsEpoch++
            return
        }
        if (index !in tabList.indices) return
        tabList.removeAt(index)
        if (activeIdx > index) activeIdx--
        else if (activeIdx >= tabList.size) activeIdx = tabList.lastIndex
        else if (activeIdx == index) {
            // 닫은 탭이 활성 → 같은 자리(또는 마지막) 탭으로
            activeIdx = activeIdx.coerceAtMost(tabList.lastIndex)
        }
        publishFrom(cur())
        bumpDocVersion(cur())
        tabsEpoch++
    }

    /** 빈 새 탭을 만들고 그쪽으로 전환 */
    fun newBlankTab() {
        val nt = EditorTab()
        tabList.add(nt)
        activeIdx = tabList.lastIndex
        publishFrom(nt)
        bumpDocVersion(nt)
        tabsEpoch++
    }

    /** 활성 탭을 좌/우로 이동 (delta = -1 또는 +1) */
    fun moveActiveTab(delta: Int) {
        val target = activeIdx + delta
        if (target !in tabList.indices) return
        activeIdx = target
        val t = cur()
        publishFrom(t)
        bumpDocVersion(t)
        tabsEpoch++
    }

    /**
     * 파일 관리자 등에서 들어온 열기 요청.
     * Activity 가 바로 open 하면 화면의 EditText 내용이 아직 탭에 안 담긴 채
     * 새 탭으로 넘어가 이전 탭 내용이 예전 캐시로 덮일 수 있다.
     * 그래서 URI 만 남겨 두고, 화면이 stash 한 뒤 consumePendingOpen 으로 연다.
     */
    var pendingOpenUri by mutableStateOf<Uri?>(null)
        private set

    fun openFromIntent(u: Uri) {
        pendingOpenUri = u
    }

    /** 화면이 현재 탭을 stash 한 뒤 호출. pending 이 있으면 새 탭으로 연다. */
    fun consumePendingOpen() {
        val u = pendingOpenUri ?: return
        pendingOpenUri = null
        viewModelScope.launch { open(u, newTab = true) }
    }

    private fun readCapped(u: Uri): ByteArray {
        val stream = resolver.openInputStream(u) ?: throw IOException("파일을 열 수 없어요")
        return stream.use { s ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) throw IOException("파일이 너무 커요 (8MB 이하만 열 수 있어요)")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    private fun sig(bytes: ByteArray): Long {
        val c = CRC32()
        c.update(bytes, 0, bytes.size)
        return c.value xor (bytes.size.toLong() shl 32)
    }

    /**
     * 파일 열기.
     * newTab=true 이면 새 탭(이미 같은 URI 탭이 있으면 그쪽으로 이동).
     * false 이면 현재 탭을 덮어씀.
     */
    suspend fun open(
        u: Uri,
        selStart: Int = 0,
        selEnd: Int = 0,
        scrollY: Int = 0,
        newTab: Boolean = true,
        forceReload: Boolean = false
    ) {
        busy = true
        try {
            // 같은 파일이 이미 탭에 있으면 그 탭으로 (forceReload 가 아니면 내용 다시 읽지 않음)
            val existing = tabList.indexOfFirst { it.uri == u }
            if (existing >= 0 && !forceReload) {
                activeIdx = existing
                publishFrom(cur())
                bumpDocVersion(cur())
                tabsEpoch++
                return
            }

            val (d, newSig) = withContext(Dispatchers.IO) {
                val bytes = readCapped(u)
                TextCodec.decode(bytes) to sig(bytes)
            }

            val t = if (existing >= 0) {
                activeIdx = existing
                tabList[existing]
            } else if (newTab) {
                // 현재가 빈 제목없음이고 안 고쳤으면 그 탭 재사용
                val empty = cur().uri == null && !cur().dirty && cur().docText.isEmpty()
                if (empty) cur() else {
                    val nt = EditorTab()
                    tabList.add(nt)
                    activeIdx = tabList.lastIndex
                    nt
                }
            } else cur()

            t.charset = d.charset
            t.bom = d.bom
            t.eol = d.eol
            t.docText = d.text
            t.docSelStart = selStart
            t.docSelEnd = selEnd
            t.docScrollY = scrollY
            t.history.clear()
            t.editSeq++
            t.dirty = false
            t.diskSig = newSig
            t.externalChange = false
            t.uri = u
            t.name = queryName(u) ?: UNTITLED
            takePersistable(u)
            publishFrom(t)
            bumpDocVersion(t)
            tabsEpoch++
        } catch (e: Exception) {
            message = "열지 못했어요: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            busy = false
        }
    }

    suspend fun checkExternalChange(): Boolean {
        val t = cur()
        val u = t.uri ?: return false
        if (busy || saving || t.externalChange) return false
        val now = try {
            withContext(Dispatchers.IO) { sig(readCapped(u)) }
        } catch (e: Exception) {
            return false
        }
        if (saving || now == t.diskSig) return false
        t.externalChange = true
        externalChange = true
        return true
    }

    suspend fun saveTo(target: Uri, makeCurrent: Boolean, text: String): SaveResult {
        val t = cur()
        val seq = t.editSeq
        saving = true
        val cs = t.charset
        val useBom = t.bom
        val e = t.eol
        val enc: Encoded
        val newSig: Long
        try {
            enc = withContext(Dispatchers.Default) { TextCodec.encode(text, e, cs, useBom) }
            newSig = withContext(Dispatchers.IO) {
                val out = resolver.openOutputStream(target, "wt") ?: throw IOException("파일을 열 수 없어요")
                out.use { it.write(enc.bytes) }
                sig(enc.bytes)
            }
        } catch (ex: SecurityException) {
            saving = false
            return SaveResult.DENIED
        } catch (ex: Exception) {
            saving = false
            val m = ex.message ?: ""
            if (ex is java.io.FileNotFoundException &&
                (m.contains("EACCES") || m.contains("EPERM") || m.contains("Permission denied", ignoreCase = true))
            ) {
                return SaveResult.DENIED
            }
            message = "저장하지 못했어요: ${ex.message ?: ex.javaClass.simpleName}"
            return SaveResult.FAILED
        }
        saving = false
        t.diskSig = newSig
        t.externalChange = false
        externalChange = false
        val wasUtf8 = cs == Charsets.UTF_8
        t.charset = enc.charset
        t.bom = enc.bom
        if (makeCurrent) {
            t.uri = target
            t.name = queryName(target) ?: t.name
            uri = t.uri
            name = t.name
            takePersistable(target)
        }
        if (seq == t.editSeq) {
            t.dirty = false
            dirty = false
        }
        message = if (enc.fellBack && !wasUtf8) "저장했어요 (글자가 맞지 않아 UTF-8로 저장)" else "저장했어요"
        tabsEpoch++
        return SaveResult.OK
    }

    private fun queryName(u: Uri): String? {
        var result: String? = null
        if (u.scheme == "content") {
            try {
                resolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) result = c.getString(idx)
                }
            } catch (_: Exception) { }
        }
        return result ?: u.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        const val UNTITLED = "제목 없음.txt"
        private const val MAX_BYTES = 8 * 1024 * 1024
    }
}
