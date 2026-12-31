package com.whatnext.android.bridge

import android.util.Log

/** JNI bridge to WhatNext's native Rust core & WhatsApp backend (`libwhatnext_android.so`). */
object NativeBridge {
    private const val TAG = "WhatNextBridge"

    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("whatnext_android")
            nativeInit()
            isLoaded = true
            Log.i(TAG, "Native Rust backend loaded successfully")
        } catch (t: Throwable) {
            isLoaded = false
            Log.e(TAG, "Failed to load native Rust library", t)
        }
    }

    private external fun nativeInit()
    external fun nativeStartSession(
        dataDir: String,
        accountId: String,
        dbKeyHex: String,
        useFake: Boolean,
    ): Long

    external fun nativeSendCommand(sessionId: Long, commandJson: String): String
    external fun nativePollEvents(sessionId: Long, maxEvents: Int): String
    external fun nativeStopSession(sessionId: Long)
    external fun nativeComputeQrMatrix(payload: String): String
    external fun nativeScrubDisplay(text: String): String
    external fun nativeFormatPhoneDigits(raw: String): String
    external fun nativeIsMetaAiJid(jid: String): Boolean

    fun safeScrub(text: String): String =
        if (isLoaded) runCatching { nativeScrubDisplay(text) }.getOrDefault(text) else text
}
