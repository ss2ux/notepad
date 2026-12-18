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
 * 규칙으로 치환: 말투만 고르고 바로 적용.
 * 조사 보정·압축·정규화·제외 단어·규칙 목록은 설정 / 치환 규칙 관리에서 다룬다.
 * 타임스탬프·번호·헤더는 SubtitleDoc 파싱으로 보호한다.
 */

@Composable
fun ApplyRulesDialog(
    vm: EditorVm,
    getText: () -> String,
    fileName: String,
    onApplied: (newText: String, changedLines: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var speech by remember { mutableStateOf(vm.cleanOptions.speech) }
    var error by remember { mutableStateOf<String?>(null) }

    val enabled = vm.rules.count { it.enabled && !it.polish }
    val matching = vm.rules.count {
        it.enabled && !it.polish &&
            (it.speech == Speech.ALL || it.speech == speech)
    }

    fun runApply() {
        if (working) return
        scope.launch {
            working = true
            error = null
            val opts = vm.cleanOptions.copy(speech = speech)
            vm.updateCleanOptions(opts)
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
            } else {
                onApplied(r.first, r.second)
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
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "켜진 규칙 $enabled 개 · 지금 말투에 해당 $matching 개\n" +
                        "자막(srt/vtt/lrc)이면 타임스탬프·번호·헤더는 건드리지 않아요.\n" +
                        "조사 보정·압축·제외 단어는 설정·치환 규칙 관리에서 바꿉니다.",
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
                            selected = speech == s,
                            onClick = { speech = s },
                            label = { Text(s.ruleLabel) }
                        )
                    }
                }

                if (error != null) {
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !working && matching > 0,
                onClick = { runApply() }
            ) { Text(if (working) "적용 중…" else "적용") }
        },
        dismissButton = {
            TextButton(enabled = !working, onClick = onDismiss) { Text("취소") }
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
    var tabName by remember { mutableStateOf("") }
    var addingTab by remember { mutableStateOf(false) }
    var protectInput by remember { mutableStateOf("") }
    var showProtect by remember { mutableStateOf(false) }
    var showChainList by remember { mutableStateOf(false) }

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
    val importProtectLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return@rememberLauncherForActivityResult
            val n = vm.importProtect(text, merge = true)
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
            val body = vm.exportProtectText()
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            }
            vm.message = "제외 단어 ${vm.cleanOptions.protect.size}개를 내보냈어요"
        } catch (e: Exception) {
            vm.message = "제외 단어를 내보내지 못했어요: ${e.message}"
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
                Text(
                    "치환 규칙",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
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
                    .padding(top = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { adding = true }) { Text("규칙 추가") }
                TextButton(onClick = {
                    importLauncher.launch(arrayOf("text/*", "text/tab-separated-values", "*/*"))
                }) { Text("가져오기") }
                TextButton(onClick = { exportLauncher.launch("치환규칙.tsv") }) { Text("내보내기") }
                FilterChip(
                    selected = vm.cleanOptions.chainReplace,
                    onClick = {
                        vm.updateCleanOptions(
                            vm.cleanOptions.copy(chainReplace = !vm.cleanOptions.chainReplace)
                        )
                    },
                    label = {
                        Text(if (vm.cleanOptions.chainReplace) "연쇄 치환 ON" else "연쇄 치환 OFF")
                    }
                )
            }

            // ---- 제외 단어 (치환에서 보호할 말) ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clickable { showProtect = !showProtect },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "제외 단어 (${vm.cleanOptions.protect.size})",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (showProtect) "접기" else "펼치기",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (showProtect) {
                Text(
                    "여기 넣은 말 자체만 치환·압축에서 빼 둡니다. 줄 전체가 아니라 그 단어 구간만 지킵니다. 여러 개는 쉼표(,)로 넣을 수 있어요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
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
                    TextButton(onClick = {
                        val add = protectInput.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                        if (add.isNotEmpty()) {
                            val next = vm.cleanOptions.copy(
                                protect = (vm.cleanOptions.protect + add).distinct()
                            )
                            vm.updateCleanOptions(next)
                            protectInput = ""
                        }
                    }) { Text("추가") }
                }
                Row(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        importProtectLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                    }) { Text("불러오기") }
                    TextButton(
                        enabled = vm.cleanOptions.protect.isNotEmpty(),
                        onClick = { exportProtectLauncher.launch("protect-words.txt") }
                    ) { Text("내보내기") }
                }
                if (vm.cleanOptions.protect.isEmpty()) {
                    Text(
                        "제외 단어가 없어요",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())) {
                        for (w in vm.cleanOptions.protect) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(w, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                TextButton(onClick = {
                                    vm.updateCleanOptions(
                                        vm.cleanOptions.copy(protect = vm.cleanOptions.protect - w)
                                    )
                                }) { Text("지우기") }
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }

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
                        label = { Text(label, maxLines = 1, softWrap = false) }
                    )
                }
                TextButton(onClick = { addingTab = true }) { Text("+ 탭", maxLines = 1, softWrap = false) }
            }

            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { showChainList = true }) { Text("연쇄 치환 목록") }
                TextButton(onClick = { showProtect = true }) {
                    Text(if (vm.cleanOptions.protect.isEmpty()) "제외 단어" else "제외 단어 ${vm.cleanOptions.protect.size}")
                }
            }

            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "규칙 ${vm.rules.size}개 (켜짐 ${vm.rules.count { it.enabled }}개) · 표시 ${shown.size}개",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

    if (showChainList) {
        NotepadChainListDialog(
            rules = vm.rules,
            chainEnabled = vm.cleanOptions.chainReplace,
            onToggleChain = { vm.updateCleanOptions(vm.cleanOptions.copy(chainReplace = it)) },
            onToggleRule = { r, on -> vm.updateRule(r.copy(enabled = on)) },
            onEditRule = { r -> showChainList = false; editing = r },
            onClose = { showChainList = false }
        )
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
                Text(
                    rule.find,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    color = MaterialTheme.colorScheme.onSurface
                )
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

@Composable
private fun NotepadChainListDialog(
    rules: List<Rule>,
    chainEnabled: Boolean,
    onToggleChain: (Boolean) -> Unit,
    onToggleRule: (Rule, Boolean) -> Unit,
    onEditRule: (Rule) -> Unit,
    onClose: () -> Unit
) {
    val chains = remember(rules) { buildNotepadChainGroups(rules) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.85f)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "연쇄 치환 목록",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClose) { Text("닫기") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("연쇄 치환", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        if (chainEnabled) "A→B→C 가 한 번에 이어져요 (최대 ${Cleaner.MAX_PASSES}패스)"
                        else "한 패스만 적용해요 (A→B 만)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = chainEnabled, onCheckedChange = onToggleChain)
            }
            HorizontalDivider()
            Text(
                if (chains.isEmpty()) "이어지는 규칙이 없어요."
                else "바꿀 말이 다음 규칙의 찾을 말로 이어지는 그룹이에요. 스위치로 연쇄를 끊을 수 있어요.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chains, key = { it.joinToString(",") { r -> r.id.toString() } }) { group ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            group.joinToString(" → ") { it.find } + " → " + group.last().replace.ifEmpty { "(삭제)" },
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        for (r in group) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            ) {
                                Switch(checked = r.enabled, onCheckedChange = { onToggleRule(r, it) })
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clickable { onEditRule(r) }
                                        .padding(start = 8.dp)
                                ) {
                                    Text(
                                        "${r.find} → ${r.replace.ifEmpty { "(삭제)" }}",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildNotepadChainGroups(rules: List<Rule>): List<List<Rule>> {
    val plain = rules.filter { !it.regex && it.find.isNotEmpty() && it.replace.isNotEmpty() }
    val byFind = plain.groupBy { it.find }
    val involved = HashSet<Long>()
    val groups = ArrayList<List<Rule>>()
    for (start in plain) {
        if (start.id in involved) continue
        if (byFind[start.replace].isNullOrEmpty()) continue
        val chain = ArrayList<Rule>()
        var cur: Rule? = start
        val seen = HashSet<Long>()
        while (cur != null && cur.id !in seen) {
            seen.add(cur.id)
            chain.add(cur)
            cur = byFind[cur.replace].orEmpty().firstOrNull { it.id !in seen }
        }
        if (chain.size >= 2) {
            chain.forEach { involved.add(it.id) }
            groups.add(chain)
        }
    }
    return groups
}
