package com.whatnext.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.whatnext.android.data.WhatNextRepository
import com.whatnext.android.model.MainTab
import com.whatnext.android.ui.screens.AppLockScreen
import com.whatnext.android.ui.screens.ConnectScreen
import com.whatnext.android.ui.screens.MainShell
import com.whatnext.android.ui.theme.ThemeMode
import com.whatnext.android.ui.theme.WhatNextTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = (application as WhatNextApp).repository
        handleDeepLink(intent, repo)

        setContent {
            val state by repo.state.collectAsState()

            LaunchedEffect(Unit) {
                if (!state.isDemo && !state.isLocalOnly) {
                    repo.ensureLiveSessionStarted(connectQr = !state.hasSavedSession)
                }
            }

            WhatNextTheme(
                themeMode = state.settings.themeMode,
                customTheme = state.settings.customTheme,
            ) {
                when {
                    state.isAppLocked -> AppLockScreen(
                        onVerifyOrSubmit = { pin -> repo.verifyAppLock(pin) },
                    )
                    !state.isLinked -> ConnectScreen(
                        state = state,
                        onRequestQr = { repo.startLiveSession(connectQr = true) },
                        onRequestPairCode = { phone -> repo.requestPairCode(phone) },
                        onCompletePhoneSignup = { phone, name, about -> repo.completePhoneSignup(phone, name, about) },
                        onConfirmPasskey = { repo.confirmPasskeyLink() },
                        onEnterDemo = { repo.enterDemoMode() },
                        onToggleTheme = {
                            repo.updateSettings {
                                it.copy(themeMode = if (it.themeMode == ThemeMode.LIGHT) ThemeMode.DARK else ThemeMode.LIGHT)
                            }
                        },
                        onResetSavedSession = { repo.resetAndStartFreshPairing() },
                    )
                    else -> MainShell(repo = repo, state = state)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent, (application as WhatNextApp).repository)
    }

    private fun handleDeepLink(intent: Intent?, repo: WhatNextRepository) {
        val uri = intent?.data ?: return
        if (uri.scheme.equals("whatNext", ignoreCase = true) || uri.scheme.equals("plife", ignoreCase = true)) {
            when (uri.host?.lowercase()) {
                "calls" -> repo.setTab(MainTab.CALLS)
                "updates", "status", "channels" -> repo.setTab(MainTab.UPDATES)
                "communities" -> repo.setTab(MainTab.COMMUNITIES)
                else -> repo.setTab(MainTab.CHATS)
            }
        }
    }
}
