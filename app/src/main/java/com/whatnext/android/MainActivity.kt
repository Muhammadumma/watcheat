package com.whatnext.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import com.whatnext.android.data.WhatNextRepository
import com.whatnext.android.model.MainTab
import com.whatnext.android.privacy.SecurityVaultManager
import com.whatnext.android.ui.screens.AppLockScreen
import com.whatnext.android.ui.screens.ConnectScreen
import com.whatnext.android.ui.screens.MainShell
import com.whatnext.android.ui.theme.ThemeMode
import com.whatnext.android.ui.theme.WhatNextTheme

class MainActivity : FragmentActivity() {
    private val repo by lazy { (application as WhatNextApp).repository }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
                        onBiometricClick = if (state.settings.biometricLockEnabled && SecurityVaultManager.isBiometricAvailable(this@MainActivity)) {
                            {
                                SecurityVaultManager.promptBiometric(
                                    activity = this@MainActivity,
                                    onSuccess = { repo.unlockAppWithBiometric() },
                                    onError = { repo.showToast(it) },
                                )
                            }
                        } else null,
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

    override fun onStop() {
        super.onStop()
        repo.onAppBackgrounded()
    }

    override fun onResume() {
        super.onResume()
        repo.checkAutoLockOnResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent, repo)
    }

    private fun handleDeepLink(intent: Intent?, repo: WhatNextRepository) {
        val uri = intent?.data ?: return
        if (uri.scheme.equals("whatNext", ignoreCase = true) || uri.scheme.equals("plife", ignoreCase = true)) {
            when (uri.host?.lowercase()) {
                "calls" -> repo.setTab(MainTab.CALLS)
                "updates", "status", "channels" -> repo.setTab(MainTab.UPDATES)
                "communities" -> repo.setTab(MainTab.COMMUNITIES)
                "studio", "editor" -> repo.setTab(MainTab.STUDIO)
                "tools" -> repo.setTab(MainTab.TOOLS)
                else -> repo.setTab(MainTab.CHATS)
            }
        }
    }
}
