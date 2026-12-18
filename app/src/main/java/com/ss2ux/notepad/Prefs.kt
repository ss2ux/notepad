package com.ss2ux.notepad

import android.content.Context
import android.content.SharedPreferences

/** 앱 설정 (SharedPreferences) */
class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.getSharedPreferences("notepad_prefs", Context.MODE_PRIVATE)

    var wordWrap: Boolean
        get() = p.getBoolean(KEY_WORD_WRAP, true)
        set(v) = p.edit().putBoolean(KEY_WORD_WRAP, v).apply()

    var autoIndent: Boolean
        get() = p.getBoolean(KEY_AUTO_INDENT, true)
        set(v) = p.edit().putBoolean(KEY_AUTO_INDENT, v).apply()

    var sessionResume: Boolean
        get() = p.getBoolean(KEY_SESSION_RESUME, true)
        set(v) = p.edit().putBoolean(KEY_SESSION_RESUME, v).apply()

    var showLineNumbers: Boolean
        get() = p.getBoolean(KEY_LINE_NUMBERS, true)
        set(v) = p.edit().putBoolean(KEY_LINE_NUMBERS, v).apply()

    /** 규칙 정렬: 0=저장순, 1=찾을말, 2=바꿀말 */
    var ruleSort: Int
        get() = p.getInt(KEY_RULE_SORT, 0).coerceIn(0, 2)
        set(v) = p.edit().putInt(KEY_RULE_SORT, v.coerceIn(0, 2)).apply()

    var ruleTabs: List<String>
        get() = p.getString(KEY_RULE_TABS, "")!!.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = p.edit().putString(KEY_RULE_TABS, v.joinToString("\n")).apply()

    fun loadCleanOptions(): CleanOptions = CleanOptions(
        threshold = p.getInt(KEY_THRESHOLD, 5).coerceIn(3, 50),
        keep = p.getInt(KEY_KEEP, 2).coerceIn(1, 49),
        normalize = p.getBoolean(KEY_NORMALIZE, true),
        compressChars = p.getBoolean(KEY_COMPRESS_CHARS, true),
        compressWords = p.getBoolean(KEY_COMPRESS_WORDS, true),
        compressUnits = p.getBoolean(KEY_COMPRESS_UNITS, false),
        fixJosa = p.getBoolean(KEY_FIX_JOSA, true),
        chainReplace = p.getBoolean(KEY_CHAIN_REPLACE, true),
        protect = p.getString(KEY_PROTECT, "")!!.split('\n').map { it.trim() }.filter { it.isNotEmpty() },
        polishMode = false,
        polishExclude = emptyList(),
        speech = Speech.fromName(p.getString(KEY_SPEECH, "ALL"))
    )

    fun saveCleanOptions(o: CleanOptions) {
        p.edit()
            .putInt(KEY_THRESHOLD, o.threshold)
            .putInt(KEY_KEEP, o.keep)
            .putBoolean(KEY_NORMALIZE, o.normalize)
            .putBoolean(KEY_COMPRESS_CHARS, o.compressChars)
            .putBoolean(KEY_COMPRESS_WORDS, o.compressWords)
            .putBoolean(KEY_COMPRESS_UNITS, o.compressUnits)
            .putBoolean(KEY_FIX_JOSA, o.fixJosa)
            .putBoolean(KEY_CHAIN_REPLACE, o.chainReplace)
            .putString(KEY_PROTECT, o.protect.joinToString("\n"))
            .putString(KEY_SPEECH, o.speech.name)
            .apply()
    }

    companion object {
        private const val KEY_WORD_WRAP = "word_wrap"
        private const val KEY_AUTO_INDENT = "auto_indent"
        private const val KEY_SESSION_RESUME = "session_resume"
        private const val KEY_LINE_NUMBERS = "line_numbers"
        private const val KEY_RULE_SORT = "rule_sort"
        private const val KEY_RULE_TABS = "rule_tabs"
        private const val KEY_THRESHOLD = "clean_threshold"
        private const val KEY_KEEP = "clean_keep"
        private const val KEY_NORMALIZE = "clean_normalize"
        private const val KEY_COMPRESS_CHARS = "clean_compress_chars"
        private const val KEY_COMPRESS_WORDS = "clean_compress_words"
        private const val KEY_COMPRESS_UNITS = "clean_compress_units"
        private const val KEY_FIX_JOSA = "clean_fix_josa"
        private const val KEY_CHAIN_REPLACE = "clean_chain_replace"
        private const val KEY_PROTECT = "clean_protect"
        private const val KEY_SPEECH = "clean_speech"
    }
}
