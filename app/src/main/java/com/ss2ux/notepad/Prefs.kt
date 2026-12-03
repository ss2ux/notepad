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

    companion object {
        private const val KEY_WORD_WRAP = "word_wrap"
        private const val KEY_AUTO_INDENT = "auto_indent"
        private const val KEY_SESSION_RESUME = "session_resume"
        private const val KEY_LINE_NUMBERS = "line_numbers"
    }
}
