package com.ss2ux.notepad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "특정 기호로 시작하거나 끝나는 줄 지우기" 기능의 계산 부분.
 * 줄 맨 앞/맨 뒤의 공백(스페이스, 탭, 전각 공백)은 무시하고 기호를 본다.
 */
object LineRemover {

    /** 시작 기호 빠른 입력 버튼 */
    val START_PRESETS = listOf(
        "(", "（", "[", "［", "{", "｛", "<", "<<", "＜", "≪", "《", "〈", "「", "『", "【", "〔",
        "◆", "◇", "■", "□", "●", "○", "▶", "※", "#", "*"
    )

    /** 끝 기호 빠른 입력 버튼 */
    val END_PRESETS = listOf(
        ")", "）", "]", "］", "}", "｝", ">", ">>", "＞", "≫", "》", "〉", "」", "』", "】", "〕"
    )

    /** 공백으로 나눈 기호 목록 ("( ◆ <<" -> ["(", "◆", "<<"]) */
    fun parse(input: String): List<String> =
        input.split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()

    fun isTarget(line: String, starts: List<String>, ends: List<String>): Boolean {
        if (starts.isNotEmpty()) {
            val head = line.trimStart()
            if (head.isNotEmpty() && starts.any { head.startsWith(it) }) return true
        }
        if (ends.isNotEmpty()) {
            val tail = line.trimEnd()
            if (tail.isNotEmpty() && ends.any { tail.endsWith(it) }) return true
        }
        return false
    }

    class Scan(val count: Int, val samples: List<String>)

    /** 해당하는 줄이 몇 개인지, 그리고 앞쪽 몇 개의 예시 */
    fun scan(text: String, starts: List<String>, ends: List<String>): Scan {
        var n = 0
        var lineNo = 0
        val samples = ArrayList<String>()
        for (line in text.split('\n')) {
            lineNo++
            if (isTarget(line, starts, ends)) {
                n++
                if (samples.size < 3) {
                    val t = line.trim()
                    samples.add("${lineNo}줄: " + (if (t.length > 40) t.take(40) + "…" else t))
                }
            }
        }
        return Scan(n, samples)
    }

    /** 해당하는 줄을 지운 새 글. keepEmpty 가 true 이면 줄은 남기고 내용만 비운다. */
    fun remove(text: String, starts: List<String>, ends: List<String>, keepEmpty: Boolean): String {
        val out = ArrayList<String>()
        for (line in text.split('\n')) {
            if (isTarget(line, starts, ends)) {
                if (keepEmpty) out.add("")
            } else {
                out.add(line)
            }
        }
        return out.joinToString("\n")
    }

    /** 이미 들어 있으면 빼고, 없으면 뒤에 붙인다 */
    fun toggle(current: String, symbol: String): String {
        val list = parse(current).toMutableList()
        if (!list.remove(symbol)) list.add(symbol)
        return list.joinToString(" ")
    }
}

// 앱을 켜 둔 동안만 마지막 입력을 기억 (다음에 열면 그대로 남아 있게)
private var lastStarts = ""
private var lastEnds = ""
private var lastKeepEmpty = false

@Composable
private fun PresetEditDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("기호 편집") },
        text = {
            Column {
                Text(
                    "이 자리의 빠른 입력 기호를 바꿉니다. 비우면 버튼이 빠집니다.",
                    fontSize = 13.sp
                )
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) Text("기호 입력", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(draft.trim()) }) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SymbolChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 16.sp)
    }
}

/**
 * 1단계: 기호 입력 -> [확인]
 * 2단계: "N줄 발견, 지울까요?" -> [지우기]
 * 실제 글 바꾸기는 onApply 로 넘겨서 화면(EditorScreen)이 한다.
 */
@Composable
fun LineRemoveDialog(
    getText: () -> String,
    onDismiss: () -> Unit,
    onApply: (newText: String, removed: Int) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var startsStr by remember { mutableStateOf(lastStarts) }
    var endsStr by remember { mutableStateOf(lastEnds) }
    var keepEmpty by remember { mutableStateOf(lastKeepEmpty) }
    var scan by remember { mutableStateOf<LineRemover.Scan?>(null) }
    var working by remember { mutableStateOf(false) }
    // 프리셋은 앱 세션 동안 유지. 길게 눌러 사용자가 다른 기호로 바꿀 수 있음
    var startPresets by remember { mutableStateOf(LineRemover.START_PRESETS.toList()) }
    var endPresets by remember { mutableStateOf(LineRemover.END_PRESETS.toList()) }
    // 편집 중인 프리셋: which=true 시작 / false 끝, index, 현재 값
    var editingPreset by remember { mutableStateOf<Triple<Boolean, Int, String>?>(null) }

    val starts = LineRemover.parse(startsStr)
    val ends = LineRemover.parse(endsStr)
    val found = scan

    // 프리셋 기호 편집 다이얼로그 (길게 누르기)
    val editTarget = editingPreset
    if (editTarget != null) {
        val (isStart, idx, current) = editTarget
        PresetEditDialog(
            initial = current,
            onDismiss = { editingPreset = null },
            onConfirm = { next ->
                if (isStart) {
                    val list = startPresets.toMutableList()
                    if (idx in list.indices) {
                        if (next.isEmpty()) list.removeAt(idx) else list[idx] = next
                        startPresets = list
                    }
                } else {
                    val list = endPresets.toMutableList()
                    if (idx in list.indices) {
                        if (next.isEmpty()) list.removeAt(idx) else list[idx] = next
                        endPresets = list
                    }
                }
                editingPreset = null
            }
        )
    }

    if (found != null) {
        // ---- 2단계: 확인 ----
        AlertDialog(
            onDismissRequest = { scan = null },
            title = { Text("줄 지우기") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("해당하는 줄을 ${found.count}개 발견했어요.\n지울까요?")
                    Text(
                        "예)\n" + found.samples.joinToString("\n"),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    Text(
                        if (keepEmpty) "줄은 남기고 내용만 비워요." else "줄 자체가 없어져요.",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    Text(
                        "저장하기 전까지는 파일에 반영되지 않고, '되돌리기'로 되살릴 수 있어요.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !working,
                    onClick = {
                        val snap = getText()
                        val s = starts
                        val e = ends
                        val keep = keepEmpty
                        val n = found.count
                        scope.launch {
                            working = true
                            val nt = withContext(Dispatchers.Default) {
                                LineRemover.remove(snap, s, e, keep)
                            }
                            working = false
                            onApply(nt, n)
                        }
                    }
                ) { Text("지우기") }
            },
            dismissButton = {
                TextButton(onClick = { scan = null }) { Text("취소") }
            }
        )
    } else {
    // ---- 1단계: 기호 입력 ----
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("기호로 줄 지우기") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "기호는 띄어쓰기로 여러 개 쓸 수 있어요. (예: ( ◆ <<)\n아래 버튼을 누르면 입력돼요. 한 번 더 누르면 빠져요.",
                    fontSize = 13.sp
                )

                Text("이 기호로 시작하는 줄", fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                BasicTextField(
                    value = startsStr,
                    onValueChange = { startsStr = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    decorationBox = { inner ->
                        if (startsStr.isEmpty()) Text("예: (", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                )
                Text(
                    "버튼을 짧게 누르면 넣고 빼고, 길게 누르면 기호를 바꿀 수 있어요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState())
                ) {
                    startPresets.forEachIndexed { i, sym ->
                        SymbolChip(
                            label = sym,
                            selected = sym in starts,
                            onClick = { startsStr = LineRemover.toggle(startsStr, sym) },
                            onLongClick = { editingPreset = Triple(true, i, sym) }
                        )
                    }
                }

                Text("이 기호로 끝나는 줄", fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp))
                BasicTextField(
                    value = endsStr,
                    onValueChange = { endsStr = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    decorationBox = { inner ->
                        if (endsStr.isEmpty()) Text("예: )", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                )
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState())
                ) {
                    endPresets.forEachIndexed { i, sym ->
                        SymbolChip(
                            label = sym,
                            selected = sym in ends,
                            onClick = { endsStr = LineRemover.toggle(endsStr, sym) },
                            onLongClick = { editingPreset = Triple(false, i, sym) }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .clickable { keepEmpty = !keepEmpty }
                ) {
                    Checkbox(checked = keepEmpty, onCheckedChange = { keepEmpty = it })
                    Text("줄은 남기고 내용만 지우기 (빈 줄로 남김)", fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = (starts.isNotEmpty() || ends.isNotEmpty()) && !working,
                onClick = {
                    lastStarts = startsStr
                    lastEnds = endsStr
                    lastKeepEmpty = keepEmpty
                    val snap = getText()
                    val s = starts
                    val e = ends
                    scope.launch {
                        working = true
                        val r = withContext(Dispatchers.Default) { LineRemover.scan(snap, s, e) }
                        working = false
                        if (r.count == 0) onMessage("해당하는 줄이 없어요") else scan = r
                    }
                }
            ) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
    }
}
