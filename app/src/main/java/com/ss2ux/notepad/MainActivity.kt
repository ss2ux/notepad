package com.ss2ux.notepad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

class MainActivity : ComponentActivity() {
    private val vm: EditorVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 파일을 눌러서 들어온 경우 바로 연다 (화면 회전 등으로 다시 만들어질 때는 다시 열지 않는다)
        if (savedInstanceState == null) {
            handleOpenIntent(intent)
        }

        setContent {
            AppTheme { EditorScreen(vm = vm, onExit = { finish() }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 이미 앱이 떠 있는 상태에서 파일 관리자로 다른 파일을 열면 새 탭으로
        handleOpenIntent(intent)
    }

    private fun handleOpenIntent(i: Intent?) {
        if (i == null) return
        val act = i.action
        if (act == Intent.ACTION_VIEW || act == Intent.ACTION_EDIT) {
            i.data?.let { vm.openFromIntent(it) }
        }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        content = content
    )
}
