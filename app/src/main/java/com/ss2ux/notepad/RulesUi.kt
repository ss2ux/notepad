package com.ss2ux.notepad

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 규칙으로 치환 적용 결과 미리보기/확인 + 규칙 관리 화면.
 * 타임스탬프·번호·헤더는 SubtitleDoc 파싱으로 보호한다.
 */

@Composable
fun ApplyRulesDialog(
    vm: EditorVm,
    getText: () -> String,
    fileName: String,
    onApplied: (newText: String, changedLines: Int) -> Unit,
    onDismiss: () -> Unit,
    onManageRules: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var opts by remember { mutableStateOf(vm.cleanOptions) }
    var preview by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var protectInput by remember { mutableStateOf("") }

    val importProtectLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return@rememberLauncherForActivityResult
            val n = vm.importProtect(text, merge = true)
            opts = vm.cleanOptions
            vm.message = if (n > 0) "제외 단어 ${n}개로 맞춰 두었어요" else "가져올 제외 단어가 없어요"
        } catch (e: Exception) {
            vm.message = "제외 단어를 가져오지 못했어요: ${e.message}"
        }
    }
    val exportProtectLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val body = vm.exportProtectText(opts.protect)
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            }
            vm.message = "제외 단어 ${opts.protect.size}개를 내보냈어요"
        } catch (e: Exception) {
            vm.message = "제외 단어를 내보내지 못했어요: ${e.message}"
        }
    }

    fun runPreview() {
        scope.launch {
            working = true
            error = null
            val snap = getText()
            val r = withContext(Dispatchers.Default) {
                try {
                    vm.applyRulesToText(snap, fileName, opts)
                } catch (e: Exception) {
                    "" to -1
                }
            }
            working = false
            if (r.second < 0) {
                error = "적용 중 오류가 났어요"
                preview = null
            } else {
                preview = r
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("규칙으로 치환") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                val enabled = vm.rules.count { it.enabled && !it.polish }
                val matching = vm.rules.count {
                    it.enabled && !it.polish &&
                        (it.speech == Speech.ALL || it.speech == opts.speech)
                }
                Text(
                    "켜진 규칙 $enabled 개 · 지금 말투에 해당 $matching 개\n" +
                        "자막(srt/vtt/lrc)이면 타임스탬프·번호·헤더는 건드리지 않아요.",
                    fontSize = 13.sp
                )

                Text("말투", fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                Row(
                    Modifier
                        .padding(top = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (s in Speech.values()) {
                        FilterChip(
                            selected = opts.speech == s,
                            onClick = { opts = opts.copy(speech = s) },
                            label = { Text(s.ruleLabel) }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable { opts = opts.copy(fixJosa = !opts.fixJosa) }
                ) {
                    Checkbox(checked = opts.fixJosa, onCheckedChange = { opts = opts.copy(fixJosa = it) })
                    Text("조사 보정", fontSize = 14.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { opts = opts.copy(compressChars = !opts.compressChars) }
                ) {
                    Checkbox(
                        checked = opts.compressChars,
                        onCheckedChange = { opts = opts.copy(compressChars = it) }
                    )
                    Text("글자 반복 압축 (ㅋㅋㅋㅋ→ㅋㅋ)", fontSize = 14.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { opts = opts.copy(compressWords = !opts.compressWords) }
                ) {
                    Checkbox(
                        checked = opts.compressWords,
                        onCheckedChange = { opts = opts.copy(compressWords = it) }
                    )
                    Text("단어 반복 압축", fontSize = 14.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { opts = opts.copy(normalize = !opts.normalize) }
                ) {
                    Checkbox(
                        checked = opts.normalize,
                        onCheckedChange = { opts = opts.copy(normalize = it) }
                    )
                    Text("유니코드 정규화(NFC)", fontSize = 14.sp)
                }

                // 제외 단어: 줄 단위가 아니라 단어(부분 문자열)만 보호. 치환·압축보다 우선
                Text(
                    "제외 단어",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Text(
                    "여기 넣은 말 자체만 치환·압축에서 빼 둡니다. 그 말이 들어 있는 줄 전체가 아니라, 그 단어 구간만 지킵니다. 여러 개는 쉼표(,)로 한 번에 넣을 수 있어요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = protectInput,
                        onValueChange = { protectInput = it },
                        label = { Text("제외할 단어") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = TextStyle(fontSize = 14.sp)
                    )
                    TextButton(
                        onClick = {
                            val add = protectInput.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                            if (add.isNotEmpty()) {
                                val next = opts.copy(protect = (opts.protect + add).distinct())
                                opts = next
                                vm.updateCleanOptions(next)
                                protectInput = ""
                            }
                        }
                    ) { Text("추가") }
                }
                Row(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { importProtectLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }) {
                        Text("불러오기")
                    }
                    TextButton(
                        enabled = opts.protect.isNotEmpty(),
                        onClick = { exportProtectLauncher.launch("protect-words.txt") }
                    ) { Text("내보내기") }
                }
                if (opts.protect.isEmpty()) {
                    Text(
                        "제외 단어가 없어요",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    for (w in opts.protect) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(w, modifier = Modifier.weight(1f), fontSize = 14.sp)
                            TextButton(onClick = {
                                val next = opts.copy(protect = opts.protect - w)
                                opts = next
                                vm.updateCleanOptions(next)
                            }) { Text("지우기") }
                        }
                    }
                }

                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp))
                }
                preview?.let { (_, n) ->
                    Text(
                        if (n == 0) "바뀌는 본문 줄이 없어요"
                        else "${n}개 본문 줄이 바뀌어요 (저장하기 전까지는 파일에 반영되지 않아요)",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onManageRules) { Text("규칙 관리") }
                    TextButton(enabled = !working && matching > 0, onClick = { runPreview() }) {
                        Text(if (working) "계산 중…" else "미리보기")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !working && (preview?.second ?: 0) > 0,
                onClick = {
                    val p = preview ?: return@TextButton
                    vm.updateCleanOptions(opts)
                    onApplied(p.first, p.second)
                }
            ) { Text("적용") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@Composable
fun RulesManageDialog(
    vm: EditorVm,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0전체 1공통 2높임1 3높임2 4반말 5정규식 6다듬기 7+탭
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Rule?>(null) }
    var deleting by remember { mutableStateOf<Rule?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var tabName by remember { mutableStateOf("") }
    var addingTab by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return@rememberLauncherForActivityResult
            val n = vm.importRulesFromTsv(text)
            vm.message = if (n > 0) "규칙 ${n}개를 가져왔어요" else "새 규칙이 없어요 (중복이거나 비어 있음)"
        } catch (e: Exception) {
            vm.message = "가져오지 못했어요: ${e.message}"
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/tab-separated-values")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(vm.exportRulesTsv().toByteArray(Charsets.UTF_8))
            }
            vm.message = "규칙을 내보냈어요"
        } catch (e: Exception) {
            vm.message = "내보내지 못했어요: ${e.message}"
        }
    }

    val base = vm.sortedRules()
    val shown = base.filter { r ->
        val q = search.trim()
        if (q.isNotEmpty() && !r.find.contains(q, true) && !r.replace.contains(q, true) &&
            !r.tab.contains(q, true)
        ) return@filter false
        when (filter) {
            1 -> r.speech == Speech.ALL && !r.regex && !r.polish
            2 -> r.speech == Speech.HONORIFIC1
            3 -> r.speech == Speech.HONORIFIC2
            4 -> r.speech == Speech.CASUAL
            5 -> r.regex
            6 -> r.polish
            else -> {
                if (filter >= 7) {
                    val tab = vm.ruleTabs.getOrNull(filter - 7) ?: return@filter false
                    r.tab == tab
                } else true
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("치환 규칙", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { adding = true }) { Text("추가") }
                Box {
                    TextButton(onClick = { moreMenu = true }) { Text("더보기") }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("규칙 가져오기 (TSV)") },
                            onClick = {
                                moreMenu = false
                                importLauncher.launch(arrayOf("text/*", "text/tab-separated-values", "*/*"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("규칙 내보내기 (TSV)") },
                            onClick = {
                                moreMenu = false
                                exportLauncher.launch("치환규칙.tsv")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("탭 추가") },
                            onClick = { moreMenu = false; addingTab = true }
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text("닫기") }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("규칙 검색") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )

            Row(
                Modifier
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val names = listOf("전체", "공통", "높임1", "높임2", "반말", "정규식", "다듬기") + vm.ruleTabs
                names.forEachIndexed { i, label ->
                    FilterChip(
                        selected = filter == i,
                        onClick = { filter = i },
                        label = { Text(label) }
                    )
                }
            }

            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "규칙 ${vm.rules.size}개 (켜짐 ${vm.rules.count { it.enabled }}개) · 표시 ${shown.size}개",
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    TextButton(onClick = { sortMenu = true }) {
                        Text(
                            when (vm.ruleSort) {
                                1 -> "찾을말순"
                                2 -> "바꿀말순"
                                else -> "저장순"
                            }
                        )
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        listOf("저장순", "찾을말순", "바꿀말순").forEachIndexed { i, label ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { vm.changeRuleSort(i); sortMenu = false }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            if (shown.isEmpty()) {
                Text(
                    if (vm.rules.isEmpty()) "아직 규칙이 없어요" else "검색 결과가 없어요",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.id }) { r ->
                        RuleRow(
                            rule = r,
                            onToggle = { vm.updateRule(r.copy(enabled = it)) },
                            onEdit = { editing = r },
                            onDelete = { deleting = r }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (adding) {
        RuleEditDialog(
            initial = null,
            tabs = vm.ruleTabs,
            onDismiss = { adding = false },
            onSave = { f, rep, rx, sp, pl, tb ->
                vm.addRule(f, rep, rx, sp, pl, tb)
                adding = false
            }
        )
    }
    editing?.let { cur ->
        RuleEditDialog(
            initial = cur,
            tabs = vm.ruleTabs,
            onDismiss = { editing = null },
            onSave = { f, rep, rx, sp, pl, tb ->
                vm.updateRule(cur.copy(find = f, replace = rep, regex = rx, speech = sp, polish = pl, tab = tb))
                editing = null
            }
        )
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("규칙 삭제") },
            text = { Text("「${r.find}」 → 「${r.replace}」 규칙을 삭제할까요?") },
            confirmButton = {
                TextButton(onClick = { vm.deleteRule(r); deleting = null }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("취소") }
            }
        )
    }
    if (addingTab) {
        AlertDialog(
            onDismissRequest = { addingTab = false },
            title = { Text("규칙 탭 추가") },
            text = {
                Column {
                    Text("탭은 규칙을 모아서 보는 분류예요. 적용 방식은 바뀌지 않아요.", fontSize = 13.sp)
                    OutlinedTextField(
                        value = tabName,
                        onValueChange = { tabName = it },
                        label = { Text("탭 이름") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (vm.addRuleTab(tabName)) {
                        tabName = ""
                        addingTab = false
                    } else {
                        vm.message = "탭 이름이 비었거나 이미 있어요"
                    }
                }) { Text("추가") }
            },
            dismissButton = {
                TextButton(onClick = { addingTab = false }) { Text("취소") }
            }
        )
    }
}

@Composable
private fun RuleRow(
    rule: Rule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(rule.find, fontWeight = FontWeight.Medium, maxLines = 2)
                Text(
                    "→ ${rule.replace.ifEmpty { "(삭제)" }}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
                val tags = buildList {
                    if (rule.regex) add("정규식")
                    add(rule.speech.ruleLabel)
                    if (rule.polish) add("다듬기")
                    if (rule.tab.isNotEmpty()) add(rule.tab)
                }
                Text(tags.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = onDelete) { Text("삭제") }
        }
    }
}

@Composable
private fun RuleEditDialog(
    initial: Rule?,
    tabs: List<String>,
    onDismiss: () -> Unit,
    onSave: (find: String, replace: String, regex: Boolean, speech: Speech, polish: Boolean, tab: String) -> Unit
) {
    var find by remember { mutableStateOf(initial?.find ?: "") }
    var replace by remember { mutableStateOf(initial?.replace ?: "") }
    var regex by remember { mutableStateOf(initial?.regex ?: false) }
    var speech by remember { mutableStateOf(initial?.speech ?: Speech.ALL) }
    var polish by remember { mutableStateOf(initial?.polish ?: false) }
    var tab by remember { mutableStateOf(initial?.tab ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "규칙 추가" else "규칙 수정") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = find,
                    onValueChange = { find = it },
                    label = { Text("찾을 말") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = replace,
                    onValueChange = { replace = it },
                    label = { Text("바꿀 말 (비우면 삭제)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable { regex = !regex }
                ) {
                    Checkbox(checked = regex, onCheckedChange = { regex = it })
                    Text("정규식", fontSize = 14.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { polish = !polish }
                ) {
                    Checkbox(checked = polish, onCheckedChange = { polish = it })
                    Text("다듬기 전용 (일반 치환에서 제외)", fontSize = 14.sp)
                }
                Text("말투", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (s in Speech.values()) {
                        FilterChip(
                            selected = speech == s,
                            onClick = { speech = s },
                            label = { Text(s.ruleLabel) }
                        )
                    }
                }
                if (tabs.isNotEmpty()) {
                    Text("탭", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = tab.isEmpty(),
                            onClick = { tab = "" },
                            label = { Text("없음") }
                        )
                        for (t in tabs) {
                            FilterChip(
                                selected = tab == t,
                                onClick = { tab = t },
                                label = { Text(t) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = find.isNotEmpty(),
                onClick = { onSave(find, replace, regex, speech, polish, tab) }
            ) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
